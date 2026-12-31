package com.catcatch.service

import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.util.Log
import com.arthenica.ffmpegkit.FFmpegKit
import com.arthenica.ffmpegkit.ReturnCode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * 视频转码服务
 *
 * 负责把下载得到的 TS 分片合集（或直链视频）转换为可播放的 MP4，并提供
 * 已完成视频的二次裁剪 / 剪辑能力。内部实现了三条转码后端，按兼容性从低到高排列：
 *
 * 1. MediaExtractor + MediaMuxer：Android 系统原生方案，速度最快，
 *    但依赖系统媒体服务，遇到异常 TS 时可能解析失败；
 * 2. FFmpeg-kit：调用 ffmpeg 命令行，兼容性最好（几乎所有畸形 TS 都能处理），
 *    但需要额外打包 so 库，包体积较大；
 * 3. 手写 TS→MP4 muxer：纯 Java 字节级解析，完全不依赖 MediaExtractor 与 mediaserver，
 *    自己解析 TS 包、提取 PTS/DTS、构建 MP4 盒子结构，是最后的兜底手段。
 *
 * 转码模式 (transcodeMode) 对应上层设置项：
 * - 0 = 自动：系统原生优先，失败后自动降级到 FFmpeg-kit；
 * - 1 = FFmpeg-kit：仅使用 FFmpeg-kit；
 * - 2 = 系统原生：仅使用 MediaExtractor + 手写 muxer。
 */
class FFmpegConverter {

    companion object {
        /** 日志标签（沿用 VideoConverter 名称，便于日志过滤） */
        private const val TAG = "VideoConverter"

        /** 合法 TS 文件的最小体积：小于 1KB 基本可以判定为无效文件 */
        private const val MIN_VALID_TS_SIZE = 1024L

        /** 读取样本数据时的缓冲区上限：1MB，足够容纳单个超大关键帧 */
        private const val MAX_BUFFER_SIZE = 1024 * 1024

        /** MediaExtractor 初始化最大重试次数（应对文件被其他进程短暂占用的场景） */
        private const val EXTRACTOR_MAX_RETRIES = 2

        /** MediaExtractor 每次重试前的等待时间（毫秒） */
        private const val EXTRACTOR_RETRY_DELAY_MS = 1000L

        /** MP4 默认时间刻度：90000，与 MPEG-TS 的 PTS 时钟一致，避免单位换算损失精度 */
        private const val DEFAULT_TIMESCALE = 90000L

        /** 默认单帧时长（以 90000 时间刻度计）：3000 即 30fps（90000/30） */
        private const val DEFAULT_FRAME_DURATION = 3000L // 30fps: 90000/30
    }

    /**
     * 检查指定模式的转码是否可用
     *
     * 通过反射探测所需类是否存在，避免在未打包 FFmpeg-kit 的变体上
     * 直接引用其类导致 NoClassDefFoundError。
     *
     * @param transcodeMode 转码模式：0=自动，1=FFmpeg-kit，2=系统原生
     * @return true 表示该模式下至少存在一种可用后端
     */
    fun isAvailable(transcodeMode: Int = 0): Boolean {
        return when (transcodeMode) {
            // 仅 FFmpeg-kit 模式：只探测 ffmpeg 类
            1 -> isFFmpegKitAvailable()
            // 仅系统原生模式：只探测 MediaExtractor / MediaMuxer
            2 -> isMediaExtractorAvailable()
            // 自动模式：任一后端可用即可
            else -> isMediaExtractorAvailable() || isFFmpegKitAvailable()
        }
    }

    /**
     * 探测系统原生媒体组件是否可用
     * 通过反射加载类，避免在低版本系统上直接引用导致崩溃
     * @return true 表示 MediaExtractor 与 MediaMuxer 均存在
     */
    private fun isMediaExtractorAvailable(): Boolean {
        return try {
            // 逐个加载，任一缺失即判定不可用
            Class.forName("android.media.MediaExtractor")
            Class.forName("android.media.MediaMuxer")
            true
        } catch (e: ClassNotFoundException) {
            false
        }
    }

    /**
     * 探测 FFmpeg-kit 是否可用
     * 未在依赖中引入 ffmpeg-kit 时，该类的加载会抛异常，此处统一转为 false
     * @return true 表示 FFmpegKit 类存在
     */
    private fun isFFmpegKitAvailable(): Boolean {
        return try {
            Class.forName("com.arthenica.ffmpegkit.FFmpegKit")
            true
        } catch (e: ClassNotFoundException) {
            false
        }
    }

    /**
     * 视频元信息
     *
     * 用于在任务详情中展示分辨率与时长；字段全部给出默认值，
     * 提取失败时可直接构造空对象而不影响调用方。
     *
     * @param width 视频宽度（像素），0 表示未知
     * @param height 视频高度（像素），0 表示未知
     * @param durationUs 视频时长（微秒），0 表示未知
     */
    data class VideoInfo(
        val width: Int = 0,
        val height: Int = 0,
        val durationUs: Long = 0
    ) {
        /**
         * 分辨率文本，如 "1920x1080"
         * 宽高任一为 0 时返回空串，避免界面出现 "0x0" 这类无意义展示
         */
        val resolution: String
            get() = if (width > 0 && height > 0) "${width}x${height}" else ""
    }

    /**
     * 提取视频文件的元信息（分辨率、时长）
     *
     * 实现要点：遍历所有轨道，只取第一条 video/ 开头的轨道信息。
     * 任何异常都被吞掉并返回空信息，保证「展示元信息」这一辅助功能
     * 永远不会阻塞下载主流程。
     *
     * @param file 待解析的视频文件
     * @return 解析得到的元信息；文件不存在或解析失败时返回全 0 的空对象
     */
    fun extractVideoInfo(file: File): VideoInfo {
        return try {
            // 文件不存在时直接返回空信息
            if (!file.exists()) return VideoInfo()
            val extractor = MediaExtractor()
            try {
                extractor.setDataSource(file.absolutePath)
                // 遍历轨道，找第一条视频轨道
                for (i in 0 until extractor.trackCount) {
                    val format = extractor.getTrackFormat(i)
                    val mime = format.getString(MediaFormat.KEY_MIME) ?: ""
                    if (mime.startsWith("video/")) {
                        // 宽高与时长可能缺失，使用带默认值的读取方法
                        val width = format.getIntegerOrDefault(MediaFormat.KEY_WIDTH, 0)
                        val height = format.getIntegerOrDefault(MediaFormat.KEY_HEIGHT, 0)
                        val durationUs = format.getLongOrDefault(MediaFormat.KEY_DURATION, 0L)
                        Log.i(TAG, "视频元信息: ${width}x${height}, 时长=${durationUs}us")
                        return VideoInfo(width, height, durationUs)
                    }
                }
                // 没有视频轨道，返回空信息
                VideoInfo()
            } finally {
                // 必须释放，否则底层资源泄漏
                extractor.release()
            }
        } catch (e: Exception) {
            Log.w(TAG, "提取视频元信息失败: ${e.message}")
            VideoInfo()
        }
    }

    /**
     * 安全读取 MediaFormat 的整型字段
     * @param name 字段键名
     * @param default 字段缺失或类型不符时返回的默认值
     * @return 字段值或默认值
     */
    private fun MediaFormat.getIntegerOrDefault(name: String, default: Int): Int {
        return try { if (containsKey(name)) getInteger(name) else default } catch (_: Exception) { default }
    }

    /**
     * 安全读取 MediaFormat 的长整型字段
     * @param name 字段键名
     * @param default 字段缺失或类型不符时返回的默认值
     * @return 字段值或默认值
     */
    private fun MediaFormat.getLongOrDefault(name: String, default: Long): Long {
        return try { if (containsKey(name)) getLong(name) else default } catch (_: Exception) { default }
    }

    /**
     * 将 TS 文件转换为 MP4
     *
     * 这是下载流程中「合并」阶段之后的核心步骤：把所有分片拼成的 TS 文件
     * 重新封装成通用性更好的 MP4，并按需裁掉视频开头若干秒。
     *
     * @param inputTsFile 输入 TS 文件（分片合并结果）
     * @param outputMp4File 输出 MP4 文件
     * @param externalFilesDir 外部私有目录，供系统原生方案「复制后重试」使用
     * @param transcodeMode 转码模式: 0=自动, 1=FFmpeg-kit, 2=系统原生
     * @param trimStartSeconds 裁掉视频开头的秒数（0 表示不裁剪，保留完整视频）
     * @return 成功返回 Result.success，失败返回带异常的 Result.failure
     */
    suspend fun convertTsToMp4(
        inputTsFile: File,
        outputMp4File: File,
        externalFilesDir: File? = null,
        transcodeMode: Int = 0,
        trimStartSeconds: Int = 0
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            // 前置校验：输入文件必须存在且体积合理
            if (!inputTsFile.exists()) throw Exception("输入文件不存在")
            if (inputTsFile.length() < MIN_VALID_TS_SIZE) throw Exception("输入文件过小")

            // 裁剪秒数做安全兜底，避免传入负数导致 ffmpeg 参数异常
            val safeTrimSeconds = trimStartSeconds.coerceAtLeast(0)

            Log.i(TAG, "开始转码: ${inputTsFile.name} (${inputTsFile.length()} bytes), 模式=$transcodeMode, 裁剪开头=${safeTrimSeconds}s")
            // 若上一次遗留了同名输出，先删除以免新结果被旧文件覆盖判断影响
            if (outputMp4File.exists()) outputMp4File.delete()

            // 记录转码起始时间，仅用于耗时日志
            val startTime = System.currentTimeMillis()

            when (transcodeMode) {
                // 模式 1：仅走 FFmpeg-kit
                1 -> {
                    convertWithFFmpegKit(inputTsFile, outputMp4File, safeTrimSeconds)
                }
                // 模式 2：仅走系统原生管线（含手写 muxer 兜底）
                2 -> {
                    convertWithMediaExtractorPipeline(inputTsFile, outputMp4File, externalFilesDir, safeTrimSeconds)
                }
                // 自动: 系统原生优先，降级至 FFmpeg-kit
                else -> {
                    convertWithAutoFallback(inputTsFile, outputMp4File, externalFilesDir, safeTrimSeconds)
                }
            }

            val elapsed = System.currentTimeMillis() - startTime
            Log.i(TAG, "转码完成: ${outputMp4File.length()} bytes, 耗时=${elapsed}ms (${String.format("%.1f", elapsed / 1000.0)}s)")
        }.map { Unit }
    }

    /**
     * 裁剪已有视频文件的任意时间区间（用于已下载完成视频的二次裁剪）
     * 采用输入侧 -ss 快速定位 + 输出侧 -t 限制时长 + -c copy，不重新编码，速度快且画质无损
     * @param inputFile 原始视频文件
     * @param outputFile 裁剪后的输出文件
     * @param startSeconds 保留区间的起始秒数（0 表示从视频开头开始保留）
     * @param endSeconds 保留区间的结束秒数（0 表示保留到视频结尾）
     * @return 成功返回裁剪后的文件，失败抛出异常
     */
    suspend fun trimVideoRange(
        inputFile: File,
        outputFile: File,
        startSeconds: Int,
        endSeconds: Int
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            // 起止都无值等价于不裁剪，直接返回原文件
            val safeStart = startSeconds.coerceAtLeast(0)
            val safeEnd = endSeconds.coerceAtLeast(0)
            if (safeStart <= 0 && safeEnd <= 0) return@runCatching inputFile
            // 结束时间必须大于开始时间，否则区间为空
            if (safeEnd > 0 && safeEnd <= safeStart) throw Exception("结束时间必须大于开始时间")
            if (!inputFile.exists() || inputFile.length() <= 0) throw Exception("输入文件不存在或为空")
            if (!isFFmpegKitAvailable()) throw Exception("FFmpeg-kit 不可用，无法裁剪")

            if (outputFile.exists()) outputFile.delete()
            Log.i(TAG, "开始区间裁剪: ${inputFile.name}, 区间=[${safeStart}s, ${if (safeEnd > 0) "${safeEnd}s" else "结尾"}]")

            // 输入侧 -ss 实现快速 seek；结束位置用输出侧 -t（时长）表达，避免 -to 与 seek 语义混淆
            val seekArg = if (safeStart > 0) "-ss $safeStart " else ""
            val durationArg = if (safeEnd > 0) "-t ${safeEnd - safeStart} " else ""
            // +faststart 仅对 mp4/mov 系封装有效，输出为 ts 等其他容器时必须省略，否则 ffmpeg 报参数错误
            val outputExt = outputFile.name.substringAfterLast('.', "").lowercase()
            val fastStartArg = if (outputExt == "mp4" || outputExt == "mov" || outputExt == "m4v") "-movflags +faststart " else ""
            val cmd = "-y ${seekArg}-i \"" + inputFile.absolutePath + "\" " + durationArg +
                "-c copy " + fastStartArg + "\"" + outputFile.absolutePath + "\""
            val session = FFmpegKit.execute(cmd)
            if (!ReturnCode.isSuccess(session.returnCode)) {
                throw Exception("裁剪失败: " + session.returnCode)
            }
            if (!outputFile.exists() || outputFile.length() < 1024) throw Exception("裁剪输出文件无效")

            Log.i(TAG, "区间裁剪完成: " + outputFile.length() + " bytes")
            outputFile
        }
    }

    /**
     * 剪辑已有视频文件：挖掉指定时间区间，并把剩余的前后两段拼接成一个完整视频
     * 例如删除 50s-100s，则最终文件 = [0s, 50s) + [100s, 结尾) 的拼接结果
     * 实现策略：先用 -c copy 无损抽取前段与后段，再用 concat 分离器无损拼接，
     * 全程不重新编码，速度快且画质无损；只有当剩余片段不足两段时才直接返回单段
     * @param inputFile 原始视频文件
     * @param outputFile 剪辑后的输出文件
     * @param startSeconds 被删除区间的起始秒数（0 表示从视频开头算起）
     * @param endSeconds 被删除区间的结束秒数（0 表示一直删到视频结尾）
     * @return 成功返回剪辑后的文件，失败抛出异常
     */
    suspend fun cutOutVideoRange(
        inputFile: File,
        outputFile: File,
        startSeconds: Int,
        endSeconds: Int
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            // 起止都为 0 表示没有指定要删除的区间，属于无效调用
            val safeStart = startSeconds.coerceAtLeast(0)
            val safeEnd = endSeconds.coerceAtLeast(0)
            if (safeStart <= 0 && safeEnd <= 0) throw Exception("未指定要删除的时间区间")
            // 结束时间必须大于开始时间，否则删除区间为空
            if (safeEnd > 0 && safeEnd <= safeStart) throw Exception("删除区间的结束时间必须大于开始时间")
            if (!inputFile.exists() || inputFile.length() <= 0) throw Exception("输入文件不存在或为空")
            if (!isFFmpegKitAvailable()) throw Exception("FFmpeg-kit 不可用，无法剪辑")

            if (outputFile.exists()) outputFile.delete()
            Log.i(TAG, "开始区间剪辑: ${inputFile.name}, 删除区间=[${safeStart}s, ${if (safeEnd > 0) "${safeEnd}s" else "结尾"}]")

            // 读取视频总时长，用于校验删除区间是否落在有效范围内
            // 解析失败时返回 0，此时跳过越界修正，交由 FFmpeg 自身处理
            val totalDurationSec = extractVideoInfo(inputFile).durationUs / 1_000_000.0
            // 终点允许越过视频结尾：超过总时长时按「一直删到结尾」处理，
            // 否则后段抽取会得到空文件，导致整个剪辑流程失败
            val effectiveEnd = if (safeEnd > 0 && totalDurationSec > 0 && safeEnd > totalDurationSec) {
                totalDurationSec.toInt()
            } else {
                safeEnd
            }
            // 修正后区间仍为空说明起点已在视频结尾之后，没有任何内容可删
            if (effectiveEnd > 0 && effectiveEnd <= safeStart) throw Exception("删除区间超出视频时长范围")

            // 输出扩展名决定是否需要 faststart，沿用输出文件的真实后缀
            val ext = outputFile.name.substringAfterLast('.', "").lowercase().ifEmpty { "mp4" }
            // 分段临时目录：所有中间片段都放在这里，结束后统一清理，避免污染下载目录
            val workDir = File(outputFile.parentFile, "cutout_${System.currentTimeMillis()}").apply {
                if (!exists()) mkdirs()
            }
            try {
                // 收集需要保留的片段：前段 = 删除区间之前，后段 = 删除区间之后
                val parts = mutableListOf<File>()
                if (safeStart > 0) {
                    // 前段：从 0s 开始保留 safeStart 秒
                    val headPart = File(workDir, "part_head.$ext")
                    extractSegment(inputFile, headPart, seekSeconds = 0, durationSeconds = safeStart)
                    parts.add(headPart)
                }
                // 后段是否存在的判断：
                // 已知总时长且终点已到（或越过）结尾时，后段为空，无需抽取；
                // 总时长未知（解析失败）时保守抽取后段，由 FFmpeg 自行决定内容
                val needTail = when {
                    effectiveEnd <= 0 -> false
                    totalDurationSec <= 0 -> true
                    else -> effectiveEnd < totalDurationSec
                }
                if (needTail) {
                    // 后段：从 effectiveEnd 秒开始一直保留到结尾
                    val tailPart = File(workDir, "part_tail.$ext")
                    extractSegment(inputFile, tailPart, seekSeconds = effectiveEnd, durationSeconds = 0)
                    parts.add(tailPart)
                }
                when (parts.size) {
                    // 前后两段都不存在，说明删除区间覆盖了整段视频，剪辑后没有任何内容可保留
                    0 -> throw Exception("删除区间覆盖全片，没有可保留的内容")
                    // 只剩一段时无需拼接，直接作为输出（如删除 0-100s 只保留后段）
                    1 -> parts.first().copyTo(outputFile, overwrite = true)
                    // 两段都需要保留时执行拼接，得到前后衔接的完整视频
                    else -> concatSegments(parts, outputFile)
                }
            } finally {
                // 无论成功失败都清理临时片段，防止缓存目录无限增长
                workDir.deleteRecursively()
            }

            if (!outputFile.exists() || outputFile.length() < 1024) throw Exception("剪辑输出文件无效")
            Log.i(TAG, "区间剪辑完成: " + outputFile.length() + " bytes")
            outputFile
        }
    }

    /**
     * 无损抽取视频片段（供区间剪辑使用）
     * @param inputFile 源视频文件
     * @param outputFile 片段输出文件
     * @param seekSeconds 片段起始秒数（0 表示从文件开头开始）
     * @param durationSeconds 片段时长（0 表示一直取到文件结尾）
     */
    private fun extractSegment(
        inputFile: File,
        outputFile: File,
        seekSeconds: Int,
        durationSeconds: Int
    ) {
        if (outputFile.exists()) outputFile.delete()
        // 输入侧 -ss 实现快速定位，输出侧 -t 限制时长
        val seekArg = if (seekSeconds > 0) "-ss $seekSeconds " else ""
        val durationArg = if (durationSeconds > 0) "-t $durationSeconds " else ""
        // -avoid_negative_ts make_zero 把时间戳归零，保证后续拼接时首尾时间轴连续
        val cmd = "-y " + seekArg + "-i \"" + inputFile.absolutePath + "\" " + durationArg +
            "-c copy -avoid_negative_ts make_zero \"" + outputFile.absolutePath + "\""
        val session = FFmpegKit.execute(cmd)
        if (!ReturnCode.isSuccess(session.returnCode)) throw Exception("分段提取失败: " + session.returnCode)
        if (!outputFile.exists() || outputFile.length() < 1024) throw Exception("分段输出文件无效")
    }

    /**
     * 用 concat 分离器把多个片段无损拼接为一个文件
     * 片段来自同一源文件，编码参数完全一致，因此可以直接 -c copy 拼接而不重新编码
     * @param parts 按顺序排列的片段文件
     * @param outputFile 拼接输出文件
     */
    private fun concatSegments(parts: List<File>, outputFile: File) {
        if (outputFile.exists()) outputFile.delete()
        // 生成 concat 分离器所需的清单文件，每行描述一个待拼接片段
        val listFile = File(parts.first().parentFile, "concat_list.txt")
        val listContent = parts.joinToString("\n") { part ->
            // 路径中的单引号需按 ffmpeg 规则转义，避免清单解析失败
            "file '" + part.absolutePath.replace("'", "'\\''") + "'"
        }
        listFile.writeText(listContent)

        val outputExt = outputFile.name.substringAfterLast('.', "").lowercase()
        // +faststart 仅对 mp4/mov 系封装有效，其他容器必须省略
        val fastStartArg = if (outputExt == "mp4" || outputExt == "mov" || outputExt == "m4v") "-movflags +faststart " else ""
        // -safe 0 允许清单中使用绝对路径（Android 应用私有目录默认被判定为不安全路径）
        val cmd = "-y -f concat -safe 0 -i \"" + listFile.absolutePath + "\" -c copy " + fastStartArg +
            "\"" + outputFile.absolutePath + "\""
        val session = FFmpegKit.execute(cmd)
        if (!ReturnCode.isSuccess(session.returnCode)) throw Exception("分段拼接失败: " + session.returnCode)
        if (!outputFile.exists() || outputFile.length() < 1024) throw Exception("拼接输出文件无效")
    }

    /**
     * 裁剪已有视频文件的开头（用于直链 MP4/FLV/WebM 等已封装好的文件）
     * 采用输入侧 -ss 配合 -c copy，不重新编码，速度快且画质无损
     * @param inputFile 原始视频文件
     * @param outputFile 裁剪后的输出文件
     * @param trimStartSeconds 裁掉视频开头的秒数（小于等于 0 时直接返回原文件）
     * @return 成功返回裁剪后的文件，失败抛出异常（调用方降级为不裁剪）
     */
    suspend fun trimVideoHead(
        inputFile: File,
        outputFile: File,
        trimStartSeconds: Int
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            // 无需裁剪时直接返回原文件，避免无意义的复制开销
            if (trimStartSeconds <= 0) return@runCatching inputFile
            if (!inputFile.exists() || inputFile.length() <= 0) throw Exception("输入文件不存在或为空")
            if (!isFFmpegKitAvailable()) throw Exception("FFmpeg-kit 不可用，无法裁剪")

            if (outputFile.exists()) outputFile.delete()
            Log.i(TAG, "开始裁剪直链视频: ${inputFile.name}, 裁掉开头 ${trimStartSeconds}s")

            // 输入侧 -ss 快速定位，-c copy 直接复制音视频流实现无损裁剪
            val cmd = "-y -ss $trimStartSeconds -i \"" + inputFile.absolutePath + "\" -c copy -movflags +faststart \"" + outputFile.absolutePath + "\""
            val session = FFmpegKit.execute(cmd)
            if (!ReturnCode.isSuccess(session.returnCode)) {
                throw Exception("裁剪失败: " + session.returnCode)
            }
            if (!outputFile.exists() || outputFile.length() < 1024) throw Exception("裁剪输出文件无效")

            Log.i(TAG, "直链视频裁剪完成: " + outputFile.length() + " bytes")
            outputFile
        }
    }

    /**
     * 自动模式: 系统原生 → FFmpeg-kit
     * @param trimStartSeconds 裁掉视频开头的秒数（0 表示不裁剪）
     */
    private suspend fun convertWithAutoFallback(
        inputTsFile: File,
        outputMp4File: File,
        externalFilesDir: File?,
        trimStartSeconds: Int = 0
    ) {
        // 有裁剪需求且 FFmpeg-kit 可用时优先使用 FFmpeg-kit：
        // 其输入侧 -ss 定位更精确，而系统原生方案只能定位到最近的关键帧，裁剪点会有偏差
        if (trimStartSeconds > 0 && isFFmpegKitAvailable()) {
            Log.i(TAG, "存在裁剪需求，优先使用 FFmpeg-kit 精确裁剪")
            val ffmpegResult = runCatching { convertWithFFmpegKit(inputTsFile, outputMp4File, trimStartSeconds) }
            if (ffmpegResult.isSuccess) return
            Log.w(TAG, "FFmpeg-kit 裁剪转码失败: ${ffmpegResult.exceptionOrNull()?.message}，降级系统原生方案")
            if (outputMp4File.exists()) outputMp4File.delete()
        }

        // 方案 1: 系统原生（MediaExtractor + 手写 muxer）
        val nativeStart = System.currentTimeMillis()
        val nativeResult = runCatching {
            convertWithMediaExtractorPipeline(inputTsFile, outputMp4File, externalFilesDir, trimStartSeconds)
        }
        if (nativeResult.isSuccess) {
            val nativeElapsed = System.currentTimeMillis() - nativeStart
            Log.i(TAG, "系统原生转码成功, 耗时=${nativeElapsed}ms")
            return
        }
        val nativeElapsed = System.currentTimeMillis() - nativeStart
        Log.w(TAG, "系统原生转码失败(${nativeElapsed}ms): ${nativeResult.exceptionOrNull()?.message}")
        if (outputMp4File.exists()) outputMp4File.delete()

        // 方案 2: FFmpeg-kit
        convertWithFFmpegKit(inputTsFile, outputMp4File, trimStartSeconds)
    }

    /**
     * FFmpeg-kit 转码: -c copy 直接复制流，速度快兼容性好
     * @param trimStartSeconds 裁掉视频开头的秒数，>0 时通过 -ss 参数跳过开头内容
     */
    private fun convertWithFFmpegKit(inputTsFile: File, outputMp4File: File, trimStartSeconds: Int = 0) {
        Log.i(TAG, "使用 FFmpeg-kit 转码... 裁剪开头=${trimStartSeconds}s")
        val startTime = System.currentTimeMillis()
        // -ss 放在输入文件之前属于输入侧定位（快速 seek，不重新编码），配合 -c copy 可实现无损裁剪
        val trimArg = if (trimStartSeconds > 0) "-ss $trimStartSeconds " else ""
        val cmd = "-y ${trimArg}-i \"${inputTsFile.absolutePath}\" -c copy -movflags +faststart \"${outputMp4File.absolutePath}\""
        val session = FFmpegKit.execute(cmd)
        val elapsed = System.currentTimeMillis() - startTime

        if (!ReturnCode.isSuccess(session.returnCode)) {
            val logs = session.allLogsAsString
            Log.e(TAG, "FFmpeg-kit 失败(${elapsed}ms): code=${session.returnCode}, logs=$logs")
            throw Exception("FFmpeg-kit 转码失败: ${session.returnCode}")
        }

        if (!outputMp4File.exists() || outputMp4File.length() < 1024) {
            throw Exception("FFmpeg-kit 输出文件无效")
        }
        Log.i(TAG, "FFmpeg-kit 转码完成: ${outputMp4File.length()} bytes, 耗时=${elapsed}ms")
    }

    /**
     * 系统原生转码管线: MediaExtractor → 外部目录重试 → 手写 muxer（支持 PTS 重写）
     * @param trimStartSeconds 裁掉视频开头的秒数（0 表示不裁剪）
     */
    private fun convertWithMediaExtractorPipeline(
        inputTsFile: File,
        outputMp4File: File,
        externalFilesDir: File?,
        trimStartSeconds: Int = 0
    ) {
        // 方案 1: MediaExtractor
        val extractor = createInitializedExtractor(inputTsFile)
        if (extractor != null) {
            try {
                val t = System.currentTimeMillis()
                convertWithExtractor(extractor, inputTsFile, outputMp4File, trimStartSeconds)
                Log.i(TAG, "MediaExtractor 转码成功: ${outputMp4File.length()} bytes, 耗时=${System.currentTimeMillis() - t}ms")
                return
            } catch (e: Exception) {
                Log.e(TAG, "MediaExtractor 转码失败: ${e.message}")
                if (outputMp4File.exists()) outputMp4File.delete()
            } finally {
                extractor.release()
            }
        }

        // 方案 2: 复制到 getExternalFilesDir 再试
        if (externalFilesDir != null && !inputTsFile.absolutePath.startsWith(externalFilesDir.absolutePath)) {
            Log.i(TAG, "尝试复制到 getExternalFilesDir 再转码...")
            val altFile = File(externalFilesDir, inputTsFile.name)
            try {
                if (altFile.parentFile?.exists() != true) altFile.parentFile?.mkdirs()
                inputTsFile.copyTo(altFile, overwrite = true)
                val altExtractor = createInitializedExtractor(altFile)
                if (altExtractor != null) {
                    try {
                        val t = System.currentTimeMillis()
                        convertWithExtractor(altExtractor, altFile, outputMp4File, trimStartSeconds)
                        Log.i(TAG, "外部目录 MediaExtractor 转码成功: ${outputMp4File.length()} bytes, 耗时=${System.currentTimeMillis() - t}ms")
                        return
                    } catch (e: Exception) {
                        Log.e(TAG, "外部目录 MediaExtractor 也失败: ${e.message}")
                        if (outputMp4File.exists()) outputMp4File.delete()
                    } finally {
                        altExtractor.release()
                    }
                }
            } catch (e: Exception) {
                Log.e(TAG, "复制到外部目录失败: ${e.message}")
            } finally {
                altFile.delete()
            }
        }

        // 方案 3: 纯手写 TS→MP4 muxer（支持 PTS 重写）
        Log.i(TAG, "尝试纯手写 TS→MP4 muxer（PTS 重写模式）...")
        val t = System.currentTimeMillis()
        convertWithManualMuxer(inputTsFile, outputMp4File, trimStartSeconds)
        Log.i(TAG, "手写 muxer 转码完成: ${outputMp4File.length()} bytes, 耗时=${System.currentTimeMillis() - t}ms")
    }

    /**
     * 创建并初始化 MediaExtractor（带重试）
     *
     * 某些机型上文件刚写完时仍被系统缓存占用，首次 setDataSource 可能失败，
     * 因此这里做两路尝试：先用文件路径，再用文件描述符（fd），
     * 每种方式各重试 EXTRACTOR_MAX_RETRIES 次，全部失败返回 null。
     *
     * @param file 待解析的媒体文件
     * @return 初始化成功的 MediaExtractor；失败返回 null（由调用方决定后续降级策略）
     */
    private fun createInitializedExtractor(file: File): MediaExtractor? {
        for (attempt in 1..EXTRACTOR_MAX_RETRIES) {
            // 方式一：按文件绝对路径设置数据源
            var e1: MediaExtractor? = null
            try {
                e1 = MediaExtractor()
                e1.setDataSource(file.absolutePath)
                return e1
            } catch (e: Exception) {
                Log.w(TAG, "MediaExtractor 第 $attempt 次失败: ${e.message}")
                // 失败时必须释放，否则会累积底层实例
                try { e1?.release() } catch (_: Exception) {}
                // 非最后一次尝试时等待片刻再重试
                if (attempt < EXTRACTOR_MAX_RETRIES) Thread.sleep(EXTRACTOR_RETRY_DELAY_MS)
            }
            // 方式二：通过文件描述符设置数据源（可绕开部分路径权限问题）
            var e2: MediaExtractor? = null
            try {
                e2 = MediaExtractor()
                FileInputStream(file).use { fis -> e2.setDataSource(fis.fd) }
                return e2
            } catch (e: Exception) {
                Log.w(TAG, "MediaExtractor fd 第 $attempt 次失败: ${e.message}")
                try { e2?.release() } catch (_: Exception) {}
                if (attempt < EXTRACTOR_MAX_RETRIES) Thread.sleep(EXTRACTOR_RETRY_DELAY_MS)
            }
        }
        // 两路尝试全部失败
        return null
    }

    /**
     * 使用 MediaExtractor + MediaMuxer 转码
     *
     * 这是系统原生主路径：直接从 TS 中读出已编码的音视频样本，原样写入 MP4，
     * 全程不重新编码（相当于容器转封装），因此速度极快且画质无损。
     *
     * @param extractor 已初始化的媒体提取器
     * @param inputTsFile 输入 TS 文件（用于 SPS/PPS 兜底提取）
     * @param outputMp4File 输出 MP4 文件
     * @param trimStartSeconds 裁掉视频开头的秒数，>0 时定位到该时间点并重写时间线从 0 开始
     */
    private fun convertWithExtractor(
        extractor: MediaExtractor,
        inputTsFile: File,
        outputMp4File: File,
        trimStartSeconds: Int = 0
    ) {
        var muxer: MediaMuxer? = null
        // 裁剪起点（微秒），用于定位与时间戳平移
        val trimStartUs = trimStartSeconds.toLong() * 1_000_000L
        try {
            val trackCount = extractor.trackCount
            // 没有任何轨道说明文件损坏或格式不受支持
            if (trackCount == 0) throw Exception("未找到媒体轨道")

            muxer = MediaMuxer(outputMp4File.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            // 记录「提取器轨道下标 -> muxer 轨道下标」的映射，写样本时需要
            val trackMap = mutableMapOf<Int, Int>()
            var hasVideo = false

            for (i in 0 until trackCount) {
                var format = extractor.getTrackFormat(i)
                val mime = format.getString(MediaFormat.KEY_MIME) ?: ""
                Log.d(TAG, "轨道 $i: mime=$mime")
                if (mime.startsWith("video/")) {
                    hasVideo = true
                    // csd-0 / csd-1 即 H.264 的 SPS / PPS，缺失会导致播放器无法解码
                    val csd0 = format.getByteBuffer("csd-0")
                    val csd1 = format.getByteBuffer("csd-1")
                    val csd0Size = csd0?.remaining() ?: 0
                    val csd1Size = csd1?.remaining() ?: 0
                    Log.d(TAG, "视频轨道 csd-0: ${csd0Size} bytes, csd-1: ${csd1Size} bytes")
                    if (csd0Size < 4 || csd1Size < 1) {
                        Log.w(TAG, "csd 无效（csd-0=${csd0Size}, csd-1=${csd1Size}），尝试从 TS 文件提取 SPS/PPS")
                        // 优先用 TS 包解析
                        var (sps, pps) = parseH264CodecDataLimited(inputTsFile)
                        // 兜底：原始字节扫描
                        if (sps == null || pps == null) {
                            Log.w(TAG, "TS 包解析未找到 SPS/PPS，尝试原始字节扫描")
                            val raw = scanRawForSpsPps(inputTsFile)
                            sps = sps ?: raw.first
                            pps = pps ?: raw.second
                        }
                        if (sps != null && pps != null) {
                            Log.i(TAG, "提取到 SPS=${sps.size} bytes, PPS=${pps.size} bytes，注入 codec data")
                            // 把提取到的 SPS/PPS 注入轨道格式，供 muxer 生成 avcC 描述
                            format = injectCodecData(format, sps, pps)
                        } else {
                            Log.e(TAG, "未能从 TS 文件提取 SPS/PPS")
                        }
                    }
                }
                // 为每条轨道在 muxer 中登记，并记录映射关系
                trackMap[i] = muxer.addTrack(format)
            }
            // 没有视频轨道则整段转码无意义，直接失败
            if (!hasVideo) throw Exception("未找到视频轨道")

            // 所有轨道登记完成后才能 start
            muxer.start()
            // 复用同一块缓冲区读取样本，避免每帧都分配内存
            val buf = ByteBuffer.allocate(MAX_BUFFER_SIZE)
            val info = MediaCodec.BufferInfo()

            // 逐条轨道搬运样本数据
            for (ti in 0 until trackCount) {
                extractor.selectTrack(ti)
                // 有裁剪需求时定位到最近的同步帧（保证解码起点可播放），否则从头开始
                if (trimStartUs > 0) {
                    extractor.seekTo(trimStartUs, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
                } else {
                    extractor.seekTo(0, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
                }
                while (true) {
                    // readSampleData 返回负数表示已读到文件末尾
                    val sz = extractor.readSampleData(buf, 0)
                    if (sz < 0) break
                    // 裁剪模式下跳过定位点之前残留的样本（同步帧可能早于裁剪点）
                    val sampleTimeUs = extractor.sampleTime
                    if (trimStartUs > 0 && sampleTimeUs >= 0 && sampleTimeUs < trimStartUs) {
                        extractor.advance()
                        continue
                    }
                    info.offset = 0; info.size = sz
                    // 时间戳整体前移裁剪起点，使输出视频时间线从 0 开始
                    info.presentationTimeUs = if (trimStartUs > 0) (sampleTimeUs - trimStartUs).coerceAtLeast(0) else sampleTimeUs
                    info.flags = extractor.sampleFlags
                    // 按 muxer 轨道下标写入样本
                    muxer.writeSampleData(trackMap[ti]!!, buf, info)
                    extractor.advance()
                }
                extractor.unselectTrack(ti)
            }
        } finally {
            // stop 必须在所有样本写完后调用，异常时可能处于未 start 状态，需容忍失败
            try { muxer?.stop() } catch (_: Exception) {}
            try { muxer?.release() } catch (_: Exception) {}
        }
    }

    // ===== 方案 3: 纯手写 TS→MP4 muxer（支持 PTS 重写）=====

    /**
     * 手写 TS→MP4 muxer：直接扫描原始字节找 H.264 NAL，手动构建 MP4 容器
     * 完全不依赖 MediaExtractor / mediaserver
     * 支持从 TS 提取 PTS/DTS 时间戳，重写为连续的 MP4 时间线
     * @param trimStartSeconds 裁掉视频开头的秒数（0 表示不裁剪）
     */
    private fun convertWithManualMuxer(inputTsFile: File, outputMp4File: File, trimStartSeconds: Int = 0) {
        // 第一遍：扫描原始字节提取 SPS/PPS
        val (sps, pps) = scanRawForSpsPps(inputTsFile)
        if (sps == null || pps == null) {
            throw Exception("手写 muxer: 未能提取 SPS/PPS")
        }
        Log.i(TAG, "手写 muxer: SPS=${sps.size} bytes, PPS=${pps.size} bytes")

        // 从 SPS 解析分辨率
        val (width, height) = parseSpsResolution(sps)
        Log.i(TAG, "手写 muxer: 解析分辨率 ${width}x${height}")

        // 第二遍：扫描原始字节提取视频切片 NAL 和 PTS 到临时文件
        val tempFile = File.createTempFile("annexb_", ".h264")
        try {
            val (frames, idrIndices) = extractRawNalWithPts(inputTsFile, tempFile, trimStartSeconds)
            if (frames.isEmpty()) throw Exception("手写 muxer: 未能提取视频帧")
            Log.i(TAG, "手写 muxer: ${frames.size} 帧, ${idrIndices.size} 个 IDR, Annex B: ${tempFile.length()} bytes, 裁剪开头=${trimStartSeconds}s")

            writeMp4(tempFile, frames, idrIndices, sps, pps, outputMp4File, width, height)
        } finally {
            tempFile.delete()
        }
    }

    /**
     * 从 SPS 解析视频分辨率
     * 解析 pic_width_in_mbs_minus1 和 pic_height_in_map_units_minus1
     * 考虑帧裁剪（crop_* 字段）
     *
     * 分辨率按宏块（16x16）为单位编码，因此需要乘以 16；若存在裁剪参数，
     * 还需按 crop_* 字段扣除上下左右的无效像素，得到真实显示尺寸。
     *
     * @param sps 序列参数集（不含 start code）
     * @return Pair(宽度, 高度)；解析失败时回退为 1920x1080
     */
    private fun parseSpsResolution(sps: ByteArray): Pair<Int, Int> {
        try {
            val reader = BitReader(sps)

            // 跳过 forbidden_zero_bit (1) + nal_ref_idc (2) + nal_unit_type (5)
            reader.readBits(8)

            // profile_idc (8)：编码档次，决定后续是否存在高档次扩展字段
            val profileIdc = reader.readBits(8)

            // constraint_set0-5_flag (6) + reserved_zero_2bits (2)
            reader.readBits(8)

            // level_idc (8)：码流级别
            reader.readBits(8)

            // seq_parameter_set_id (ue(v))：SPS 标识
            reader.readExpGolomb()

            // 高 profile 额外解析：色度格式、位深、缩放矩阵等扩展语法
            if (profileIdc == 100 || profileIdc == 110 || profileIdc == 122 ||
                profileIdc == 244 || profileIdc == 44 || profileIdc == 83 ||
                profileIdc == 86 || profileIdc == 118 || profileIdc == 128) {
                val chromaFormatIdc = reader.readExpGolomb()
                if (chromaFormatIdc == 3) {
                    reader.readBits(1) // separate_colour_plane_flag：3 表示色度分量独立编码
                }
                reader.readExpGolomb() // bit_depth_luma_minus8
                reader.readExpGolomb() // bit_depth_chroma_minus8
                reader.readBits(1) // qpprime_y_zero_transform_bypass_flag
                val seqScalingMatrixPresent = reader.readBits(1)
                if (seqScalingMatrixPresent != 0) {
                    // 缩放矩阵：4:2:0 时 8 个列表，4:4:4 时 12 个
                    val limit = if (chromaFormatIdc != 3) 8 else 12
                    for (i in 0 until limit) {
                        if (reader.readBits(1) != 0) {
                            // 前 6 个为 4x4 矩阵（16 项），其余为 8x8 矩阵（64 项）
                            skipScalingList(reader, if (i < 6) 16 else 64)
                        }
                    }
                }
            }

            // log2_max_frame_num_minus4 (ue(v))
            reader.readExpGolomb()

            // pic_order_cnt_type (ue(v))：决定 POC 的编码方式
            val picOrderCntType = reader.readExpGolomb()
            if (picOrderCntType == 0) {
                reader.readExpGolomb() // log2_max_pic_order_cnt_lsb_minus4
            } else if (picOrderCntType == 1) {
                reader.readBits(1) // delta_pic_order_always_zero_flag
                reader.readSignedExpGolomb() // offset_for_non_ref_pic
                reader.readSignedExpGolomb() // offset_for_top_to_bottom_field
                val numRefFrames = reader.readExpGolomb()
                for (i in 0 until numRefFrames) {
                    reader.readSignedExpGolomb() // offset_for_ref_frame
                }
            }

            // max_num_ref_frames (ue(v))：最大参考帧数
            reader.readExpGolomb()

            // gaps_in_frame_num_value_allowed_flag (1)
            reader.readBits(1)

            // pic_width_in_mbs_minus1 (ue(v))：宽度宏块数减 1
            val picWidthInMbs = reader.readExpGolomb() + 1

            // pic_height_in_map_units_minus1 (ue(v))：高度宏块数减 1
            val picHeightInMapUnits = reader.readExpGolomb() + 1

            // frame_mbs_only_flag (1)：0 表示隔行扫描（高度需翻倍）
            val frameMbsOnly = reader.readBits(1)

            // 宏块尺寸 16x16，因此宽高均按 16 倍计算
            val width = picWidthInMbs * 16
            val height = picHeightInMapUnits * 16 * (2 - frameMbsOnly)

            // 帧裁剪：用于对齐非 16 倍数的实际显示尺寸
            var cropLeft = 0; var cropRight = 0; var cropTop = 0; var cropBottom = 0
            val frameCroppingFlag = reader.readBits(1)
            if (frameCroppingFlag != 0) {
                // 4:2:0 色度下裁剪单位是 2 像素，因此乘以 2
                cropLeft = reader.readExpGolomb() * 2
                cropRight = reader.readExpGolomb() * 2
                cropTop = reader.readExpGolomb() * 2
                cropBottom = reader.readExpGolomb() * 2
            }

            // 扣除裁剪区域得到最终显示尺寸
            val finalWidth = width - cropLeft - cropRight
            val finalHeight = height - cropTop - cropBottom

            return Pair(finalWidth, finalHeight)
        } catch (e: Exception) {
            // 解析失败时回退到常见分辨率，保证流程不中断
            Log.w(TAG, "解析 SPS 分辨率失败: ${e.message}，使用默认 1920x1080")
            return Pair(1920, 1080)
        }
    }

    /**
     * 跳过缩放矩阵（scaling_list）语法
     *
     * 缩放矩阵采用差分编码：每一项都是相对上一项的增量，
     * 值为 0 时表示复用上一项，否则累加后再对 256 取模。
     *
     * @param reader 位读取器
     * @param size 列表长度（16 或 64）
     */
    private fun skipScalingList(reader: BitReader, size: Int) {
        var lastScale = 8
        var nextScale = 8
        for (i in 0 until size) {
            if (nextScale != 0) {
                // 读取增量并计算当前缩放值
                val deltaScale = reader.readSignedExpGolomb()
                nextScale = (lastScale + deltaScale + 256) % 256
            }
            // nextScale 为 0 表示沿用 lastScale
            lastScale = if (nextScale == 0) lastScale else nextScale
        }
    }

    /**
     * 简单的位读取器，用于解析 H.264 SPS
     *
     * H.264 的 SPS 是位级打包的，字段长度并非字节对齐，因此需要
     * 逐位读取，并支持指数哥伦布（Exp-Golomb）变长编码的解码。
     */
    private class BitReader(private val data: ByteArray) {
        /** 当前读取位置（以位为单位） */
        private var bitOffset = 0

        /**
         * 读取 n 个位并拼成一个整数（高位在前）
         * @param n 要读取的位数
         * @return 读取到的整数值
         */
        fun readBits(n: Int): Int {
            var result = 0
            for (i in 0 until n) {
                val byteIndex = bitOffset / 8
                val bitIndex = 7 - (bitOffset % 8)
                if (byteIndex < data.size) {
                    result = (result shl 1) or ((data[byteIndex].toInt() shr bitIndex) and 1)
                }
                bitOffset++
            }
            return result
        }

        /**
         * 读取无符号指数哥伦布编码（ue(v)）
         *
         * 编码格式：k 个前导 0 后跟一个 1，再跟 k 位数据，
         * 解码值为 2^k - 1 + 后续 k 位。
         *
         * @return 解码出的非负整数
         */
        fun readExpGolomb(): Int {
            var leadingZeros = 0
            // 数前导零的个数（上限 32 防止死循环）
            while (readBits(1) == 0 && leadingZeros < 32) {
                leadingZeros++
            }
            if (leadingZeros == 0) return 0
            return (1 shl leadingZeros) - 1 + readBits(leadingZeros)
        }

        /**
         * 读取有符号指数哥伦布编码（se(v)）
         *
         * 映射规则：奇数映射为正、偶数映射为负，
         * 即 k=0→0，k=1→1，k=2→-1，k=3→2 ...
         *
         * @return 解码出的有符号整数
         */
        fun readSignedExpGolomb(): Int {
            val code = readExpGolomb()
            return if ((code and 1) != 0) (code + 1) / 2 else -(code / 2)
        }
    }

    /**
     * 直接扫描原始字节找 H.264 NAL start code，提取 SPS/PPS
     * 绕过 TS 包解析，适用于任何包含 H.264 数据的文件
     *
     * 相比按 TS 包解析的方式，这里直接把文件前 50MB 读入内存并逐字节搜索
     * start code，实现简单、兼容性强，代价是需要一次性占用数十 MB 内存。
     *
     * @param file 待扫描的媒体文件
     * @return Pair(SPS, PPS)，未找到的部分为 null
     */
    private fun scanRawForSpsPps(file: File): Pair<ByteArray?, ByteArray?> {
        // 诊断：先分析 TS 文件结构，便于定位异常文件的真实格式
        diagnoseTsFile(file)

        val scanSize = minOf(file.length(), 50 * 1024 * 1024L) // 扫描前 50MB
        var sps: ByteArray? = null
        var pps: ByteArray? = null
        var startCodeCount = 0
        var firstStartCodeOffset = -1L
        val nalTypeCounts = mutableMapOf<Int, Int>()

        RandomAccessFile(file, "r").use { raf ->
            // 一次性读入待扫描区域，后续在内存中做字节级搜索
            val buf = ByteArray(scanSize.toInt())
            raf.readFully(buf)

            var i = 0
            while (i < buf.size - 4) {
                // 识别 start code 长度：4 字节（0x00000001）或 3 字节（0x000001）
                val startCodeLen = when {
                    buf[i].toInt() == 0 && buf[i+1].toInt() == 0 && buf[i+2].toInt() == 0 &&
                    i + 3 < buf.size && buf[i+3].toInt() == 1 -> 4
                    buf[i].toInt() == 0 && buf[i+1].toInt() == 0 && buf[i+2].toInt() == 1 -> 3
                    else -> { i++; continue }
                }

                // NAL 数据紧随 start code 之后
                val nalStart = i + startCodeLen
                if (nalStart >= buf.size) break

                // NAL 类型位于首字节低 5 位
                val nalType = buf[nalStart].toInt() and 0x1F

                if (startCodeCount == 0) {
                    firstStartCodeOffset = i.toLong()
                    Log.d(TAG, "raw scan: 首个 start code at offset $i, NAL type=$nalType")
                }
                startCodeCount++
                nalTypeCounts[nalType] = (nalTypeCounts[nalType] ?: 0) + 1

                // 向后寻找下一个 start code 作为当前 NAL 的结束边界
                var nalEnd = buf.size
                for (j in nalStart + 1 until buf.size - 3) {
                    if (buf[j].toInt() == 0 && buf[j+1].toInt() == 0) {
                        if (buf[j+2].toInt() == 1 ||
                            (j + 3 < buf.size && buf[j+2].toInt() == 0 && buf[j+3].toInt() == 1)) {
                            nalEnd = j
                            break
                        }
                    }
                }

                when (nalType) {
                    7 -> if (sps == null) {
                        // 7 = SPS，只保留第一个（同一段流中 SPS 通常重复出现）
                        sps = buf.copyOfRange(nalStart, nalEnd)
                        Log.d(TAG, "raw scan: 找到 SPS ${sps!!.size} bytes at offset $nalStart")
                    }
                    8 -> if (pps == null) {
                        // 8 = PPS
                        pps = buf.copyOfRange(nalStart, nalEnd)
                        Log.d(TAG, "raw scan: 找到 PPS ${pps!!.size} bytes at offset $nalStart")
                    }
                }

                // 两者齐备即可提前结束扫描
                if (sps != null && pps != null) break
                // 从当前 NAL 结束位置继续扫描下一个 NAL
                i = nalEnd
            }
        }

        Log.i(TAG, "raw scan 完成: 扫描 ${scanSize} bytes, 找到 $startCodeCount 个 start code")
        Log.i(TAG, "raw scan: NAL 类型分布 = $nalTypeCounts")
        if (firstStartCodeOffset >= 0) {
            Log.i(TAG, "raw scan: 首个 start code at offset $firstStartCodeOffset")
        } else {
            Log.w(TAG, "raw scan: 在前 ${scanSize} bytes 中未找到任何 start code!")
        }

        return Pair(sps, pps)
    }

    /**
     * 诊断 TS 文件结构：检查同步字节、PID 分布、可能的视频编码
     *
     * 该方法只做日志输出，不改变任何状态，用于在转码失败时快速判断
     * 输入文件到底是标准 TS、MP4 还是 FLV，以及是否存在非 H.264 编码。
     *
     * @param file 待诊断的文件
     */
    private fun diagnoseTsFile(file: File) {
        Log.i(TAG, "===== TS 文件诊断 =====")
        Log.i(TAG, "文件大小: ${file.length()} bytes (${file.length() / 1024 / 1024} MB)")

        RandomAccessFile(file, "r").use { raf ->
            // 读取前 2 个 TS 包，用于检查同步字节与容器特征
            val header = ByteArray(376) // 2 个 TS 包
            raf.readFully(header)

            // 检查 TS 同步字节
            val hasSyncByte = header[0].toInt() and 0xFF == 0x47
            Log.d(TAG, "首字节: 0x${(header[0].toInt() and 0xFF).toString(16)}, TS同步字节: $hasSyncByte")

            if (hasSyncByte) {
                // 检查连续 TS 包的同步情况，判断是否为标准 TS 封装
                var syncOk = 0
                var syncFail = 0
                val checkCount = 100
                val packet = ByteArray(188)
                raf.seek(0)
                for (p in 0 until checkCount) {
                    if (raf.read(packet) != 188) break
                    if (packet[0].toInt() and 0xFF == 0x47) syncOk++ else syncFail++
                }
                Log.d(TAG, "TS 同步检查 (前 $checkCount 包): 同步=$syncOk, 失败=$syncFail")

                // 分析前 10000 个 TS 包的 PID 分布，识别音视频流所在 PID
                val pidCounts = mutableMapOf<Int, Int>()
                val pesPids = mutableSetOf<Int>()
                raf.seek(0)
                for (p in 0 until 10000) {
                    if (raf.read(packet) != 188) break
                    if (packet[0].toInt() and 0xFF != 0x47) continue
                    val pid = ((packet[1].toInt() and 0x1F) shl 8) or (packet[2].toInt() and 0xFF)
                    pidCounts[pid] = (pidCounts[pid] ?: 0) + 1

                    // 带 PUSI 的 PID 说明承载 PES 起始包，即真实的媒体流
                    val pusi = (packet[1].toInt() and 0x40) != 0
                    if (pusi && pid > 2 && pid != 0x1FFF) pesPids.add(pid)
                }
                Log.d(TAG, "PID 分布 (前 10000 包): $pidCounts")
                Log.d(TAG, "有 PUSI 的 PID: $pesPids")

                // 检查 PAT/PMT 来确定节目信息与视频编码类型
                raf.seek(0)
                var pmtPid = -1
                for (p in 0 until 100) {
                    if (raf.read(packet) != 188) break
                    if (packet[0].toInt() and 0xFF != 0x47) continue
                    val pid = ((packet[1].toInt() and 0x1F) shl 8) or (packet[2].toInt() and 0xFF)
                    if (pid == 0) {
                        // PAT（节目关联表）：解析出 PMT 所在的 PID
                        val payloadStart = if ((packet[1].toInt() and 0x40) != 0) {
                            4 + 1 + (packet[4].toInt() and 0xFF)
                        } else continue
                        if (payloadStart + 11 < 188) {
                            // 简单解析 PAT 找 PMT PID
                            val sectionLen = ((packet[payloadStart + 1].toInt() and 0x0F) shl 8) or
                                    (packet[payloadStart + 2].toInt() and 0xFF)
                            // PAT 条目区长度 = 段长 - 9（去掉头部与 CRC），每条 4 字节
                            val entries = (sectionLen - 9) / 4
                            for (e in 0 until entries) {
                                val off = payloadStart + 8 + e * 4
                                if (off + 3 < 188) {
                                    // 节目号（0 表示 NIT，非普通节目）
                                    val progNum = ((packet[off].toInt() and 0xFF) shl 8) or
                                            (packet[off + 1].toInt() and 0xFF)
                                    // 该节目对应的 PMT PID
                                    val pmPid = ((packet[off + 2].toInt() and 0x1F) shl 8) or
                                            (packet[off + 3].toInt() and 0xFF)
                                    if (progNum != 0) {
                                        pmtPid = pmPid
                                        Log.d(TAG, "PAT: 节目 $progNum, PMT PID=$pmtPid")
                                    }
                                }
                            }
                        }
                    }
                    if (pmtPid > 0 && pid == pmtPid) {
                        // PMT（节目映射表）：解析每个基本流的类型与 PID
                        val payloadStart = if ((packet[1].toInt() and 0x40) != 0) {
                            4 + 1 + (packet[4].toInt() and 0xFF)
                        } else continue
                        if (payloadStart + 12 < 188) {
                            val sectionLen = ((packet[payloadStart + 1].toInt() and 0x0F) shl 8) or
                                    (packet[payloadStart + 2].toInt() and 0xFF)
                            // 节目级描述信息长度，跳过它才是各基本流条目
                            val progInfoLen = ((packet[payloadStart + 10].toInt() and 0x0F) shl 8) or
                                    (packet[payloadStart + 11].toInt() and 0xFF)
                            var off = payloadStart + 12 + progInfoLen
                            while (off + 5 < payloadStart + 3 + sectionLen && off + 5 < 188) {
                                // 流类型（决定编码格式）
                                val streamType = packet[off].toInt() and 0xFF
                                // 该基本流的 PID
                                val esPid = ((packet[off + 1].toInt() and 0x1F) shl 8) or
                                        (packet[off + 2].toInt() and 0xFF)
                                // 基本流级描述信息长度
                                val esInfoLen = ((packet[off + 3].toInt() and 0x0F) shl 8) or
                                        (packet[off + 4].toInt() and 0xFF)
                                // 流类型映射为可读名称，便于排查「非 H.264」导致的失败
                                val typeName = when (streamType) {
                                    0x01 -> "MPEG-1 Video"
                                    0x02 -> "MPEG-2 Video"
                                    0x03 -> "MPEG-1 Audio"
                                    0x04 -> "MPEG-2 Audio"
                                    0x0F -> "AAC Audio"
                                    0x10 -> "MPEG-4 Video"
                                    0x1B -> "H.264 Video"
                                    0x24 -> "H.265/HEVC Video"
                                    0x81 -> "AC-3 Audio"
                                    0x87 -> "E-AC-3 Audio"
                                    else -> "未知(0x${streamType.toString(16)})"
                                }
                                Log.d(TAG, "PMT: stream_type=0x${streamType.toString(16)} ($typeName), PID=$esPid")
                                // 跳过当前条目（5 字节固定部分 + 描述信息）
                                off += 5 + esInfoLen
                            }
                        }
                        break
                    }
                }
            } else {
                // 不是标准 TS，检查是否是其他格式（MP4 / FLV），给出明确提示
                Log.w(TAG, "文件不以 TS 同步字节 0x47 开头")
                Log.d(TAG, "前 32 字节 hex: ${header.take(32).joinToString(" ") { "%02x".format(it.toInt() and 0xFF) }}")

                // 检查是否是 ftyp (MP4)：ftyp 位于偏移 4 处
                if (header[4].toInt().toChar() == 'f' && header[5].toInt().toChar() == 't' &&
                    header[6].toInt().toChar() == 'y' && header[7].toInt().toChar() == 'p') {
                    Log.w(TAG, "文件看起来是 MP4 容器，不是 TS!")
                }
                // 检查是否是 FLV：首 3 字节为 "FLV"
                if (header[0].toInt().toChar() == 'F' && header[1].toInt().toChar() == 'L' &&
                    header[2].toInt().toChar() == 'V') {
                    Log.w(TAG, "文件看起来是 FLV 容器!")
                }
            }
        }
        Log.i(TAG, "===== TS 诊断结束 =====")
    }

    /**
     * 两遍扫描提取 H.264 视频切片 NAL 单元并写入 Annex B 文件
     * 只提取 IDR 帧 (type 5) 和非 IDR 帧 (type 1)，跳过 SPS/PPS/SEI 等
     * 返回 Pair<frames, idrIndices>，idrIndices 记录哪些帧是 IDR（用于构建 stss）
     *
     * 采用两遍扫描的原因：第一遍只需顺序读包即可拿到所有 NAL 的位置与 PTS，
     * 第二遍再按偏移精确读取数据写入文件。这样可以在第一遍就确定裁剪起点，
     * 避免把被裁掉的数据也写入临时文件。
     *
     * @param inputFile 输入 TS 文件
     * @param outputFile Annex B 格式的 H.264 裸流临时文件
     * @param trimStartSeconds 裁掉开头的秒数（0 表示不裁剪）。裁剪时会从该时间点之后的首个 IDR 帧开始保留，
     *                         保证输出视频的第一帧是关键帧，可正常解码播放
     * @return Pair(帧信息列表, IDR 帧的 1-based 序号列表)
     */
    private fun extractRawNalWithPts(
        inputFile: File,
        outputFile: File,
        trimStartSeconds: Int = 0
    ): Pair<List<FrameInfo>, List<Int>> {
        // 第一遍：扫描 TS 包，提取 PES 中的 PTS 和 NAL 位置
        val nalEntries = mutableListOf<NalEntry>()
        val videoPidPtsMap = mutableMapOf<Int, Long>() // PID -> 最近的 PTS
        var videoPid = -1

        RandomAccessFile(inputFile, "r").use { raf ->
            val packet = ByteArray(188)
            val fileSize = inputFile.length()

            // 顺序遍历整个文件的所有 TS 包
            while (raf.filePointer < fileSize) {
                if (raf.read(packet) != 188) break
                // 同步字节校验，非 0x47 的包直接跳过（可能是填充或损坏数据）
                if (packet[0].toInt() and 0xFF != 0x47) continue

                // 解析 PID：跳过 PAT/PMT 与空包
                val pid = ((packet[1].toInt() and 0x1F) shl 8) or (packet[2].toInt() and 0xFF)
                if (pid <= 2 || pid == 0x1FFF) continue

                // PUSI 表示该包为 PES 起始包（携带 PES 头与 PTS）
                val pusi = (packet[1].toInt() and 0x40) != 0
                // 自适应字段控制位
                val afc = (packet[3].toInt() and 0x30) shr 4

                // 计算有效负载起始位置
                var payloadOffset = 4
                if (afc == 0x02) continue
                if (afc == 0x03) {
                    // 自适应字段长度位于第 5 字节，有效负载紧随其后
                    payloadOffset = 5 + (packet[4].toInt() and 0xFF)
                }
                if (payloadOffset >= 188) continue

                // 有 PUSI 标记的包，检查是否是 PES 头
                if (pusi && payloadOffset + 9 < 188) {
                    val pts = extractPtsFromPes(packet, payloadOffset)
                    if (pts != null) {
                        // 记录该 PID 最新的 PTS，供后续 NAL 归属使用
                        videoPidPtsMap[pid] = pts
                        // 首个携带 PTS 的 PID 即视为视频 PID
                        if (videoPid == -1) videoPid = pid
                    }
                }

                // 提取 NAL start code（仅处理已确定的视频 PID 的数据）
                if (videoPid != -1 && pid == videoPid) {
                    val currentPts = videoPidPtsMap[pid]
                    // raf.filePointer 已指向下一包，因此减 188 得到当前包的文件偏移
                    scanNalInPayload(packet, payloadOffset, 188, currentPts, raf.filePointer - 188, nalEntries)
                }
            }
        }

        // 只保留视频切片 NAL（type 1 = non-IDR, type 5 = IDR）
        val videoNals = nalEntries.filter { it.type == 1 || it.type == 5 }
        if (videoNals.isEmpty()) return Pair(emptyList(), emptyList())

        // 计算裁剪起点：从指定秒数之后的第一个 IDR（关键帧）开始保留
        // 这样输出的 MP4 首帧是关键帧，可正常解码播放
        val trimStartTicks = trimStartSeconds.toLong() * DEFAULT_TIMESCALE
        var startIdx = 0
        if (trimStartTicks > 0) {
            // 查找第一个 PTS 超过裁剪点的 IDR 帧
            val idrIdx = videoNals.indexOfFirst { nal ->
                nal.type == 5 && nal.pts != null && nal.pts >= trimStartTicks
            }
            if (idrIdx >= 0) {
                startIdx = idrIdx
                Log.i(TAG, "裁剪: 从第 ${startIdx} 个 NAL 开始保留（PTS=${videoNals[startIdx].pts}）")
            } else {
                // 未找到符合条件的 IDR（可能 PTS 缺失或裁剪点超出视频时长），退化为不裁剪
                Log.w(TAG, "裁剪: 未找到满足条件的 IDR 帧，放弃裁剪")
                startIdx = 0
            }
        }

        // 时间戳基准：裁剪时以首帧 PTS 为 0 点，实现时间线归零
        val basePts = if (startIdx > 0) (videoNals[startIdx].pts ?: 0L) else 0L

        // 第二遍：逐个读取视频 NAL 写入文件
        val frames = mutableListOf<FrameInfo>()
        val idrIndices = mutableListOf<Int>()
        // Annex B 格式要求每个 NAL 前加 4 字节 start code
        val startCode = byteArrayOf(0x00, 0x00, 0x00, 0x01)

        RandomAccessFile(inputFile, "r").use { raf ->
            outputFile.outputStream().use { output ->
                for (idx in startIdx until videoNals.size) {
                    val nalStart = videoNals[idx].offset
                    // 找下一个 NAL 的起始位置
                    val nextNalOffset = findNextNalOffset(nalEntries, nalStart, inputFile.length())

                    // 当前 NAL 的数据长度 = 下一个 NAL 起点 - 当前起点
                    val nalSize = nextNalOffset - nalStart
                    // 过滤异常长度：<=0 说明定位错误，>10MB 说明跨度异常（可能跨到了别的流）
                    if (nalSize > 0 && nalSize < 10 * 1024 * 1024) {
                        output.write(startCode)
                        raf.seek(nalStart)
                        val nalData = ByteArray(nalSize.toInt())
                        raf.readFully(nalData)
                        output.write(nalData)

                        // 裁剪模式下把 PTS 整体前移，使输出时间线从 0 开始
                        val rawPts = videoNals[idx].pts
                        val pts = if (basePts > 0 && rawPts != null) {
                            (rawPts - basePts).coerceAtLeast(0L)
                        } else {
                            rawPts
                        }
                        // 帧大小包含 4 字节 start code
                        frames.add(FrameInfo(startCode.size + nalSize, pts))
                        if (videoNals[idx].type == 5) {
                            // stss 使用 1-based 序号，因此这里记录 frames.size（写入后即当前序号）
                            idrIndices.add(frames.size) // 1-based index for stss
                        }
                    }
                }
            }
        }

        return Pair(frames, idrIndices)
    }

    /**
     * 从 TS 包的有效负载中扫描 NAL start code
     *
     * TS 包的有效负载是若干 NAL 单元拼接而成，每个 NAL 以 0x00000001 或 0x000001
     * 开头（即 start code）。这里逐个识别 start code，记录其后的 NAL 类型与
     * 在原始文件中的绝对偏移，供第二遍精确读取数据。
     *
     * @param packet TS 包字节数组（固定 188 字节）
     * @param start 有效负载起始下标
     * @param end 有效负载结束下标（不含）
     * @param pts 当前 PES 携带的 PTS，会附加到该包内的每个 NAL 条目
     * @param packetFileOffset 当前 TS 包在文件中的起始偏移
     * @param nalEntries 输出列表，收集所有发现的 NAL 条目
     */
    private fun scanNalInPayload(
        packet: ByteArray, start: Int, end: Int,
        pts: Long?, packetFileOffset: Long, nalEntries: MutableList<NalEntry>
    ) {
        var i = start
        while (i < end - 3) {
            // 判断当前位置是否构成 start code（4 字节优先，其次 3 字节）
            val isStartCode = when {
                packet[i].toInt() == 0 && packet[i+1].toInt() == 0 && packet[i+2].toInt() == 0 &&
                i + 3 < end && packet[i+3].toInt() == 1 -> true
                packet[i].toInt() == 0 && packet[i+1].toInt() == 0 && packet[i+2].toInt() == 1 -> true
                else -> false
            }

            if (isStartCode) {
                // 4 字节 start code 判定：前三字节为 0 且第四字节为 1
                val scLen = if (i + 3 < end && packet[i+2].toInt() == 0) 4 else 3
                val nalStart = i + scLen
                if (nalStart < end) {
                    // NAL 类型位于首字节的低 5 位
                    val nalType = packet[nalStart].toInt() and 0x1F
                    // 记录 NAL 数据起始的全局文件偏移
                    nalEntries.add(NalEntry(packetFileOffset + nalStart, nalType, pts))
                }
                i += scLen
            } else {
                i++
            }
        }
    }

    /**
     * 从 PES 头部提取 PTS
     * PES 头部格式：0x000001 + stream_id + packet_length + flags + PTS
     *
     * PTS 是 33 位无符号数，按 MPEG-2 规范分散存放在 5 个字节中，
     * 每个字节的最高位是标记位（需屏蔽），需要按位拼接还原。
     *
     * @param packet TS 包字节数组
     * @param payloadOffset PES 起始偏移
     * @return 解析出的 PTS（以 90000Hz 时钟计）；非视频流或不存在 PTS 时返回 null
     */
    private fun extractPtsFromPes(packet: ByteArray, payloadOffset: Int): Long? {
        // 长度不足，无法容纳 PES 头
        if (payloadOffset + 9 >= packet.size) return null

        // 检查 PES start code: 0x000001
        if (packet[payloadOffset].toInt() != 0 || packet[payloadOffset+1].toInt() != 0 ||
            packet[payloadOffset+2].toInt() != 1) return null

        val streamId = packet[payloadOffset + 3].toInt() and 0xFF
        // 只处理视频流 (0xE0-0xEF)
        if (streamId < 0xE0 || streamId > 0xEF) return null

        // PTS_DTS_flags: 第 7 字节的高 2 位
        val ptsDtsFlags = (packet[payloadOffset + 7].toInt() and 0xC0) shr 6
        if (ptsDtsFlags == 0) return null // 无 PTS

        val ptsStart = payloadOffset + 9
        if (ptsStart + 5 > packet.size) return null

        // 提取 33 位 PTS（跨 5 字节）
        val pts = ((packet[ptsStart].toLong() and 0x0E) shl 29) or
                  ((packet[ptsStart + 1].toLong() and 0xFF) shl 22) or
                  ((packet[ptsStart + 2].toLong() and 0xFE) shl 14) or
                  ((packet[ptsStart + 3].toLong() and 0xFF) shl 7) or
                  ((packet[ptsStart + 4].toLong() and 0xFE) shr 1)
        return pts
    }

    /**
     * 在 nalEntries 中找到给定 offset 之后的下一个 NAL 起始位置
     * 用于确定当前 NAL 的数据范围（当前 NAL 数据的结束点即下一个 NAL 的起点）
     *
     * @param nalEntries 已收集的 NAL 条目列表
     * @param currentOffset 当前 NAL 的起始偏移
     * @param fileSize 文件总大小，用于最后一个 NAL 的结束位置
     * @return 下一个 NAL 的起始偏移；若已是最后一个则返回文件大小
     */
    private fun findNextNalOffset(nalEntries: List<NalEntry>, currentOffset: Long, fileSize: Long): Long {
        for (entry in nalEntries) {
            if (entry.offset > currentOffset) return entry.offset
        }
        return fileSize
    }

    /**
     * 手写 MP4 文件：ftyp + moov + mdat
     * 使用从 TS 提取的真实 PTS 时间戳
     *
     * MP4 结构约定：文件开头放 ftyp（标识品牌）与 moov（元数据索引），
     * 最后放 mdat（真正的帧数据）。由于 moov 中需要记录每帧在文件中的
     * 绝对偏移，因此先按「假设 mdat 紧随其后」计算出 mdat 的起始偏移，
     * 再据此构建 stco 表。
     *
     * @param annexBFile 已写好的 Annex B 格式 H.264 裸流临时文件
     * @param frames 帧信息列表（大小与 PTS）
     * @param idrIndices IDR 帧的 1-based 序号列表（用于构建 stss 同步样本表）
     * @param sps 序列参数集
     * @param pps 图像参数集
     * @param outputMp4File 输出 MP4 文件
     * @param width 视频宽度
     * @param height 视频高度
     */
    private fun writeMp4(
        annexBFile: File, frames: List<FrameInfo>, idrIndices: List<Int>,
        sps: ByteArray, pps: ByteArray, outputMp4File: File,
        width: Int = 1920, height: Int = 1080
    ) {
        val timescale = DEFAULT_TIMESCALE

        // 计算帧数据总大小
        val mdatDataSize = frames.sumOf { it.size }
        // mdat 盒总大小 = 8 字节头 + 实际数据
        val mdatSize = 8 + mdatDataSize

        // 构建 moov 数据（使用 PTS 时间戳）
        val moovData = buildMoov(frames, idrIndices, sps, pps, timescale, mdatSize, width, height)

        // 构建 ftyp 数据
        val ftypData = buildFtyp()

        // 写入文件
        RandomAccessFile(outputMp4File, "rw").use { raf ->
            // ftyp
            raf.write(ftypData)

            // moov
            raf.write(moovData)

            // mdat
            if (mdatSize > Int.MAX_VALUE) {
                // 扩展大小：size=1, 后跟 64 位实际大小（超过 4GB 时标准要求的写法）
                raf.write(intToBytes(1))
                raf.write("mdat".toByteArray())
                raf.write(longToBytes(mdatSize))
            } else {
                // 常规 32 位大小字段
                raf.write(intToBytes(mdatSize.toInt()))
                raf.write("mdat".toByteArray())
            }

            // 写入帧数据：分块拷贝，避免一次性读入整个裸流
            val buffer = ByteArray(64 * 1024)
            FileInputStream(annexBFile).use { input ->
                var remaining = mdatDataSize
                while (remaining > 0) {
                    val toRead = minOf(buffer.size.toLong(), remaining).toInt()
                    val read = input.read(buffer, 0, toRead)
                    if (read <= 0) break
                    raf.write(buffer, 0, read)
                    remaining -= read
                }
            }
        }
    }

    /**
     * 构建 ftyp 盒（File Type Box）
     * 声明主品牌为 isom，并列出若干兼容品牌，提升各播放器的识别成功率
     * @return 序列化后的 ftyp 盒字节数组
     */
    private fun buildFtyp(): ByteArray {
        val brand = "isom"
        // 兼容品牌列表：覆盖 ISO 基础与 H.264 / MP4 v1 常见标识
        val compatibleBrands = listOf("isom", "iso2", "avc1", "mp41")
        val size = 8 + 4 + 4 + compatibleBrands.size * 4
        val buf = ByteBuffer.allocate(size).order(ByteOrder.BIG_ENDIAN)
        buf.putInt(size)
        buf.put("ftyp".toByteArray())
        buf.put(brand.toByteArray())
        buf.putInt(0x200) // minor version
        for (cb in compatibleBrands) buf.put(cb.toByteArray())
        return buf.array()
    }

    /**
     * 构建 moov 盒（Movie Box）
     *
     * moov 是 MP4 的元数据总容器，层级结构为：
     * moov → mvhd（整体信息）+ trak → tkhd / mdia → mdhd + hdlr + minf
     * → vmhd / dinf + stbl → stsd / stts / stss / stsc / stsz / stco。
     *
     * @param frames 帧信息列表
     * @param idrIndices IDR 帧序号列表
     * @param sps 序列参数集
     * @param pps 图像参数集
     * @param timescale 时间刻度
     * @param mdatOffset mdat 数据区起始偏移（用于构建 stco）
     * @param width 视频宽度
     * @param height 视频高度
     * @return 序列化后的 moov 盒字节数组
     */
    private fun buildMoov(
        frames: List<FrameInfo>, idrIndices: List<Int>, sps: ByteArray, pps: ByteArray,
        timescale: Long, mdatOffset: Long, width: Int, height: Int
    ): ByteArray {
        // 各子表：时间表、大小表、偏移表、同步样本表、样本分块表、样本描述表
        val stts = buildSttsFromPts(frames, timescale)
        val stsz = buildStsz(frames)
        val stco = buildStco(frames, mdatOffset)
        val stss = buildStss(idrIndices)
        val stsc = buildStsc(frames.size)
        val stsd = buildStsd(sps, pps, width, height)

        // stbl：样本表容器
        val stblData = buildBox("stbl", concat(stsd, stts, stss, stsc, stsz, stco))
        // dinf：数据引用容器（指向自身文件）
        val dinfData = buildBox("dinf", buildDinf())
        // vmhd：视频媒体头
        val vmhdData = buildVmhd()
        // minf：媒体信息容器
        val minfData = buildBox("minf", concat(vmhdData, dinfData, stblData))

        // hdlr：处理器类型（vide）
        val hdlrData = buildHdlr()
        val totalDuration = calculateTotalDuration(frames, timescale)
        // mdhd：媒体头（含时间刻度与时长）
        val mdhdData = buildMdhd(totalDuration, timescale)
        // mdia：媒体容器
        val mdiaData = buildBox("mdia", concat(mdhdData, hdlrData, minfData))

        // tkhd：轨道头（含时长、宽高与显示矩阵）
        val tkhdData = buildTkhd(totalDuration, width, height)
        // trak：轨道容器
        val trakData = buildBox("trak", concat(tkhdData, mdiaData))

        // mvhd：影片头
        val mvhdData = buildMvhd(totalDuration, timescale)
        return buildBox("moov", concat(mvhdData, trakData))
    }

    /**
     * 使用 PTS 计算总时长
     *
     * 总时长 = 末帧 PTS - 首帧 PTS + 末帧估算时长。末帧时长通过最后两帧的
     * PTS 差值估算；若只有一帧或 PTS 缺失，则退回默认帧时长。
     *
     * @param frames 帧信息列表
     * @param timescale 时间刻度（仅用于注释说明，计算本身使用 PTS 原始单位）
     * @return 总时长（以 timescale 为单位）
     */
    private fun calculateTotalDuration(frames: List<FrameInfo>, timescale: Long): Long {
        // 空列表时长为 0
        if (frames.isEmpty()) return 0L
        val ptsList = frames.mapNotNull { it.pts }
        if (ptsList.isEmpty()) {
            // 无 PTS 信息，使用默认帧时长
            return frames.size * DEFAULT_FRAME_DURATION
        }
        // 总时长 = 最后一个 PTS - 第一个 PTS + 最后一帧的估算时长
        val lastFrameDuration = if (frames.size >= 2) {
            val lastPts = frames.last().pts ?: DEFAULT_FRAME_DURATION
            val prevPts = frames[frames.size - 2].pts ?: 0L
            // 末帧 PTS 必须大于前一帧，否则视为异常并回退默认值
            if (lastPts > prevPts) lastPts - prevPts else DEFAULT_FRAME_DURATION
        } else {
            // 只有一帧时无法估算，直接用默认帧时长
            DEFAULT_FRAME_DURATION
        }
        return (ptsList.last() - ptsList.first()) + lastFrameDuration
    }

    /**
     * 构建 mvhd 盒（Movie Header Box）
     * 记录整段影片的时间刻度、总时长、播放速率、音量与显示矩阵等全局信息
     * @param duration 影片总时长（以 timescale 为单位）
     * @param timescale 时间刻度
     * @return 序列化后的 mvhd 盒
     */
    private fun buildMvhd(duration: Long, timescale: Long): ByteArray {
        // mvhd 固定长度 108 字节（version 0）
        val buf = ByteBuffer.allocate(108).order(ByteOrder.BIG_ENDIAN)
        buf.putInt(108); buf.put("mvhd".toByteArray())
        buf.put(0) // version
        buf.put(byteArrayOf(0, 0, 0)) // flags
        buf.putInt(0) // creation time
        buf.putInt(0) // modification time
        buf.putInt(timescale.toInt())
        buf.putInt(duration.toInt())
        buf.putInt(0x00010000) // rate (1.0)：16.16 定点数表示正常播放速度
        buf.putShort(0x0100) // volume (1.0)：8.8 定点数表示满音量
        buf.put(ByteArray(10)) // reserved
        // matrix (identity)：单位矩阵，表示不做任何旋转/缩放变换
        buf.putInt(0x00010000); buf.putInt(0); buf.putInt(0)
        buf.putInt(0); buf.putInt(0x00010000); buf.putInt(0)
        buf.putInt(0); buf.putInt(0); buf.putInt(0x40000000)
        buf.put(ByteArray(24)) // pre-defined
        buf.putInt(0xFFFFFFFF.toInt()) // next track ID：仅有一条轨道时无实际意义
        return buf.array()
    }

    /**
     * 构建 tkhd 盒（Track Header Box）
     * 描述单条轨道的标识、时长、显示宽高与变换矩阵
     * @param duration 轨道时长
     * @param width 显示宽度（像素）
     * @param height 显示高度（像素）
     * @return 序列化后的 tkhd 盒
     */
    private fun buildTkhd(duration: Long, width: Int, height: Int): ByteArray {
        // tkhd 固定长度 92 字节（version 0）
        val buf = ByteBuffer.allocate(92).order(ByteOrder.BIG_ENDIAN)
        buf.putInt(92); buf.put("tkhd".toByteArray())
        buf.put(0) // version
        buf.put(byteArrayOf(0, 0, 3)) // flags (enabled + in movie)
        buf.putInt(0); buf.putInt(0) // creation/modification time
        buf.putInt(1) // track ID
        buf.putInt(0) // reserved
        buf.putInt(duration.toInt())
        buf.put(ByteArray(8)) // reserved
        buf.putShort(0) // layer
        buf.putShort(0) // alternate group
        buf.putShort(0x0100) // volume
        buf.putShort(0) // reserved
        // matrix (identity)
        buf.putInt(0x00010000); buf.putInt(0); buf.putInt(0)
        buf.putInt(0); buf.putInt(0x00010000); buf.putInt(0)
        buf.putInt(0); buf.putInt(0); buf.putInt(0x40000000)
        // 宽高使用 16.16 定点数：整数部分在高 16 位，因此需左移 16 位
        buf.putInt(width shl 16) // width (16.16 fixed point)
        buf.putInt(height shl 16) // height (16.16 fixed point)
        return buf.array()
    }

    /**
     * 构建 mdhd 盒（Media Header Box）
     * 记录媒体自身的时间刻度与时长，通常与 mvhd 保持一致
     * @param duration 媒体时长
     * @param timescale 时间刻度
     * @return 序列化后的 mdhd 盒
     */
    private fun buildMdhd(duration: Long, timescale: Long): ByteArray {
        val buf = ByteBuffer.allocate(32).order(ByteOrder.BIG_ENDIAN)
        buf.putInt(32); buf.put("mdhd".toByteArray())
        buf.put(0); buf.put(byteArrayOf(0, 0, 0))
        buf.putInt(0); buf.putInt(0)
        buf.putInt(timescale.toInt())
        buf.putInt(duration.toInt())
        buf.putShort(0x55C4) // language (und)：0x55C4 是 ISO-639-2 的 "und"（未指定语言）
        buf.putShort(0) // quality
        return buf.array()
    }

    /**
     * 构建 hdlr 盒（Handler Reference Box）
     * 声明轨道处理器类型为 vide（视频），并给出处理器名称
     * @return 序列化后的 hdlr 盒
     */
    private fun buildHdlr(): ByteArray {
        val name = "VideoHandler"
        // 盒体 = 版本/标志(4) + 预定义(4) + handler type(4) + 保留(12) + 名称 + 终止符
        val size = 8 + 4 + 4 + 4 + 12 + name.length + 1
        val buf = ByteBuffer.allocate(size).order(ByteOrder.BIG_ENDIAN)
        buf.putInt(size); buf.put("hdlr".toByteArray())
        buf.put(0); buf.put(byteArrayOf(0, 0, 0))
        buf.put(ByteArray(4)) // pre-defined
        buf.put("vide".toByteArray()) // handler type
        buf.put(ByteArray(12)) // reserved
        buf.put(name.toByteArray())
        buf.put(0) // null terminator：名称以 0 字节结尾
        return buf.array()
    }

    /**
     * 构建 vmhd 盒（Video Media Header Box）
     * 视频轨道专属的媒体头，声明图形模式与颜色信息
     * @return 序列化后的 vmhd 盒
     */
    private fun buildVmhd(): ByteArray {
        val buf = ByteBuffer.allocate(20).order(ByteOrder.BIG_ENDIAN)
        buf.putInt(20); buf.put("vmhd".toByteArray())
        buf.put(0); buf.put(byteArrayOf(0, 0, 1)) // version + flags：flags=1 表示必须包含 opcolor
        buf.putShort(0) // graphics mode：0 表示 copy，直接覆盖
        buf.put(ByteArray(6)) // opcolor：3 个 16 位 RGB 分量，全 0 表示不使用
        return buf.array()
    }

    /**
     * 构建 dinf 盒（Data Information Box）
     * 内部仅包含 dref，声明样本数据就存放在本文件内（self-contained）
     * @return 序列化后的 dref 盒（即 dinf 的全部内容）
     */
    private fun buildDinf(): ByteArray {
        // url 盒 flags=1 表示数据在同一文件中，无需额外路径
        val urlData = buildBox("url ", byteArrayOf(0, 0, 0, 1)) // self-contained flag
        val drefData = buildBox("dref", concat(
            byteArrayOf(0, 0, 0, 0), // version + flags
            intToBytes(1), // entry count：只有 1 条数据引用
            urlData
        ))
        return drefData
    }

    /**
     * 构建 stsd 盒（Sample Description Box）
     * 声明样本的编码格式，视频轨道使用 avc1（H.264），并内嵌 avcC 参数集
     * @param sps 序列参数集
     * @param pps 图像参数集
     * @param width 视频宽度
     * @param height 视频高度
     * @return 序列化后的 stsd 盒
     */
    private fun buildStsd(sps: ByteArray, pps: ByteArray, width: Int, height: Int): ByteArray {
        // avc1 sample entry
        val avcCData = buildAvcC(sps, pps)
        // avc1 样本条目固定 78 字节头部 + avcC 子盒
        val sampleEntrySize = 8 + 78 + avcCData.size
        val sampleEntry = ByteBuffer.allocate(sampleEntrySize).order(ByteOrder.BIG_ENDIAN)
        sampleEntry.putInt(sampleEntrySize)
        sampleEntry.put("avc1".toByteArray())
        sampleEntry.put(ByteArray(6)) // reserved
        sampleEntry.putShort(1) // data reference index：指向 dref 中的第 1 条引用
        sampleEntry.put(ByteArray(16)) // pre-defined + reserved
        sampleEntry.putShort(width.toShort()) // width
        sampleEntry.putShort(height.toShort()) // height
        sampleEntry.putInt(0x00480000) // horiz resolution (72.0)：72 DPI 的 16.16 表示
        sampleEntry.putInt(0x00480000) // vert resolution (72.0)
        sampleEntry.putInt(0) // reserved
        sampleEntry.putShort(1) // frame count：每样本帧数，视频固定为 1
        sampleEntry.put(ByteArray(32)) // compressor name：压缩器名称，留空即可
        sampleEntry.putShort(0x0018) // depth：颜色深度 24 位
        sampleEntry.putShort((-1).toShort()) // pre-defined：标准要求为 -1
        sampleEntry.put(avcCData)

        val stsdSize = 8 + 4 + sampleEntrySize
        val buf = ByteBuffer.allocate(stsdSize).order(ByteOrder.BIG_ENDIAN)
        buf.putInt(stsdSize); buf.put("stsd".toByteArray())
        buf.put(0); buf.put(byteArrayOf(0, 0, 0))
        buf.putInt(1) // entry count：只有 1 种样本描述（avc1）
        buf.put(sampleEntry.array())
        return buf.array()
    }

    /**
     * 构建 avcC 盒（AVCDecoderConfigurationRecord）
     *
     * 该盒内嵌于 avc1 样本条目中，承载 SPS/PPS 参数集，播放器必须先读到
     * 它才能正确初始化解码器。字段含义：
     * - configurationVersion：固定为 1
     * - profile / compatibility / level：直接取自 SPS 的第 2/3/4 字节
     * - lengthSizeMinus1：样本内 NAL 长度字段所占字节数减 1，此处为 3（即 4 字节）
     * - numOfSPS：SPS 个数（本实现固定 1）
     *
     * @param sps 序列参数集（不含 start code）
     * @param pps 图像参数集（不含 start code）
     * @return 序列化后的 avcC 盒
     */
    private fun buildAvcC(sps: ByteArray, pps: ByteArray): ByteArray {
        // 总长度 = 固定 11 字节头 + SPS + PPS
        val size = 11 + sps.size + pps.size
        val buf = ByteBuffer.allocate(size).order(ByteOrder.BIG_ENDIAN)
        buf.putInt(size)
        buf.put("avcC".toByteArray())
        buf.put(1) // configurationVersion
        buf.put(sps[1]) // profile：编码档次（Baseline/Main/High 等）
        buf.put(sps[2]) // compatibility：兼容性标志
        buf.put(sps[3]) // level：码流级别
        buf.put(0xFF.toByte()) // lengthSizeMinus1 = 3：NAL 长度前缀占 4 字节（高 6 位保留全 1）
        buf.put(0xE1.toByte()) // numOfSPS = 1：高 3 位保留全 1，低 5 位为 SPS 数量
        buf.putShort(sps.size.toShort())
        buf.put(sps)
        buf.put(1) // numOfPPS：PPS 数量
        buf.putShort(pps.size.toShort())
        buf.put(pps)
        return buf.array()
    }

    /**
     * 使用 PTS 差值构建可变帧时长的 stts 表
     * 支持帧率变化和 PTS 不连续的情况
     *
     * stts（Time-to-Sample）描述每个样本的持续时长。这里按相邻 PTS 差值
     * 计算真实帧时长，并把连续相同值压缩成「时长 + 重复次数」的游程编码，
     * 既保证播放时间轴正确，又避免表体过大。
     *
     * @param frames 帧信息列表
     * @param timescale 时间刻度（用于判断异常跳变的阈值）
     * @return 序列化后的 stts 盒
     */
    private fun buildSttsFromPts(frames: List<FrameInfo>, timescale: Long): ByteArray {
        // 提取有效 PTS
        val ptsList = frames.mapNotNull { it.pts }

        if (ptsList.size < 2) {
            // PTS 信息不足，回退到默认帧时长
            Log.w(TAG, "PTS 信息不足（${ptsList.size} 个），使用默认 30fps")
            return buildStts(frames.size, DEFAULT_FRAME_DURATION)
        }

        // 计算相邻帧的 PTS 差值作为帧时长
        val durations = mutableListOf<Long>()
        for (i in 1 until ptsList.size) {
            var diff = ptsList[i] - ptsList[i - 1]
            // 过滤异常值（负值或过大的跳跃）
            if (diff <= 0 || diff > timescale) { // 单帧不应超过 1 秒
                diff = DEFAULT_FRAME_DURATION
            }
            durations.add(diff)
        }

        // 统计连续相同 duration 的 run（压缩 stts 表）
        val entries = mutableListOf<Pair<Long, Int>>() // (duration, count)
        var currentDuration = durations.first()
        var currentCount = 1
        for (i in 1 until durations.size) {
            if (durations[i] == currentDuration) {
                // 与上一段时长相同，累加计数
                currentCount++
            } else {
                // 时长变化，先落盘上一段，再开启新一段
                entries.add(Pair(currentDuration, currentCount))
                currentDuration = durations[i]
                currentCount = 1
            }
        }
        // 收尾：把最后一段写入
        entries.add(Pair(currentDuration, currentCount))

        Log.i(TAG, "stts 表: ${entries.size} 个条目, 帧数=${frames.size}, " +
                "PTS 范围=[${ptsList.first()}, ${ptsList.last()}]")

        // 构建 stts box
        val size = 16 + entries.size * 8
        val buf = ByteBuffer.allocate(size).order(ByteOrder.BIG_ENDIAN)
        buf.putInt(size); buf.put("stts".toByteArray())
        buf.put(0); buf.put(byteArrayOf(0, 0, 0))
        buf.putInt(entries.size)
        for ((duration, count) in entries) {
            buf.putInt(count)          // 该时长重复的样本数
            buf.putInt(duration.toInt()) // 每个样本的持续时长
        }
        return buf.array()
    }

    /**
     * 兼容旧接口：使用固定帧时长构建 stts 表
     * 适用于缺少 PTS 信息、只能假定恒定帧率的场景
     *
     * @param frameCount 帧数量
     * @param frameDuration 每帧固定时长
     * @return 序列化后的 stts 盒
     */
    private fun buildStts(frameCount: Int, frameDuration: Long): ByteArray {
        // 单条目 stts 固定 16 字节
        val buf = ByteBuffer.allocate(16).order(ByteOrder.BIG_ENDIAN)
        buf.putInt(16); buf.put("stts".toByteArray())
        buf.put(0); buf.put(byteArrayOf(0, 0, 0))
        buf.putInt(1) // entry count
        buf.putInt(frameCount)
        buf.putInt(frameDuration.toInt())
        return buf.array()
    }

    /**
     * 构建 stsz 盒（Sample Size Box）
     * 逐帧记录每个样本的字节数，用于定位与校验样本边界
     *
     * @param frames 帧信息列表
     * @return 序列化后的 stsz 盒
     */
    private fun buildStsz(frames: List<FrameInfo>): ByteArray {
        // 头 12 字节 + sample_size(4) + sample_count(4) + 每帧 4 字节
        val size = 12 + 4 + 4 + frames.size * 4
        val buf = ByteBuffer.allocate(size).order(ByteOrder.BIG_ENDIAN)
        buf.putInt(size); buf.put("stsz".toByteArray())
        buf.put(0); buf.put(byteArrayOf(0, 0, 0))
        buf.putInt(0) // sample size (0 = individual sizes)：0 表示逐帧单独记录
        buf.putInt(frames.size)
        for (f in frames) buf.putInt(f.size.toInt())
        return buf.array()
    }

    /**
     * 构建 stco 盒（Chunk Offset Box）
     * 记录每个样本在文件中的绝对偏移。本实现每帧独立成一个 chunk，
     * 因此偏移量逐帧累加，起始点跳过 mdat 的 8 字节头部。
     *
     * @param frames 帧信息列表
     * @param mdatOffset mdat 盒起始的文件偏移
     * @return 序列化后的 stco 盒
     */
    private fun buildStco(frames: List<FrameInfo>, mdatOffset: Long): ByteArray {
        // 头 12 字节 + entry_count(4) + 每帧 4 字节
        val size = 12 + 4 + frames.size * 4
        val buf = ByteBuffer.allocate(size).order(ByteOrder.BIG_ENDIAN)
        buf.putInt(size); buf.put("stco".toByteArray())
        buf.put(0); buf.put(byteArrayOf(0, 0, 0))
        buf.putInt(frames.size)
        var offset = mdatOffset + 8 // skip mdat header：跳过 8 字节盒头
        for (f in frames) {
            buf.putInt(offset.toInt())
            offset += f.size // 下一帧紧随其后
        }
        return buf.array()
    }

    /**
     * 构建 stss 盒（Sync Sample Box）
     * 列出可作为随机访问起点的同步样本（IDR 帧）。缺少该盒时播放器会
     * 认为所有帧都是同步帧，导致拖动进度条后花屏。
     *
     * @param idrIndices IDR 帧的 1-based 序号列表
     * @return 序列化后的 stss 盒
     */
    private fun buildStss(idrIndices: List<Int>): ByteArray {
        // idrIndices 是 1-based 的 IDR 帧索引
        val size = 12 + 4 + idrIndices.size * 4
        val buf = ByteBuffer.allocate(size).order(ByteOrder.BIG_ENDIAN)
        buf.putInt(size); buf.put("stss".toByteArray())
        buf.put(0); buf.put(byteArrayOf(0, 0, 0))
        buf.putInt(idrIndices.size)
        for (idx in idrIndices) buf.putInt(idx)
        return buf.array()
    }

    /**
     * 构建 stsc 盒（Sample To Chunk Box）
     * 描述 chunk 与样本的对应关系。本实现把整条轨道放在单个 chunk 中，
     * 因此只需一条记录：从第 1 个 chunk 起，每个 chunk 含 frameCount 个样本。
     *
     * @param frameCount 单 chunk 内的样本数（即总帧数）
     * @return 序列化后的 stsc 盒
     */
    private fun buildStsc(frameCount: Int): ByteArray {
        // 单条目 stsc 固定 28 字节
        val buf = ByteBuffer.allocate(28).order(ByteOrder.BIG_ENDIAN)
        buf.putInt(28); buf.put("stsc".toByteArray())
        buf.put(0); buf.put(byteArrayOf(0, 0, 0))
        buf.putInt(1) // entry count
        buf.putInt(1) // first chunk：起始 chunk 序号
        buf.putInt(frameCount) // samples per chunk：每个 chunk 的样本数
        buf.putInt(1) // sample description index：引用 stsd 中第 1 条描述
        return buf.array()
    }

    /**
     * 通用盒构建器：按「size + type + data」的通用格式拼装任意盒子
     * @param type 四字符盒类型（如 moov、trak、stbl）
     * @param data 盒体字节
     * @return 完整盒字节
     */
    private fun buildBox(type: String, data: ByteArray): ByteArray {
        val size = 8 + data.size
        val buf = ByteBuffer.allocate(size).order(ByteOrder.BIG_ENDIAN)
        buf.putInt(size)
        buf.put(type.toByteArray())
        buf.put(data)
        return buf.array()
    }

    /**
     * 拼接多个字节数组为一个连续数组
     * @param arrays 待拼接的字节数组（可变参数）
     * @return 拼接后的数组
     */
    private fun concat(vararg arrays: ByteArray): ByteArray {
        val totalSize = arrays.sumOf { it.size }
        val result = ByteArray(totalSize)
        var offset = 0
        for (arr in arrays) {
            arr.copyInto(result, offset)
            offset += arr.size
        }
        return result
    }

    /**
     * 把 Int 转为 4 字节大端序数组
     * @param v 待转换的整数
     * @return 4 字节数组（高位在前）
     */
    private fun intToBytes(v: Int): ByteArray {
        return byteArrayOf(
            (v shr 24).toByte(), (v shr 16).toByte(),
            (v shr 8).toByte(), v.toByte()
        )
    }

    /**
     * 把 Long 转为 8 字节大端序数组
     * @param v 待转换的长整数
     * @return 8 字节数组（高位在前）
     */
    private fun longToBytes(v: Long): ByteArray {
        return byteArrayOf(
            (v shr 56).toByte(), (v shr 48).toByte(),
            (v shr 40).toByte(), (v shr 32).toByte(),
            (v shr 24).toByte(), (v shr 16).toByte(),
            (v shr 8).toByte(), v.toByte()
        )
    }

    /**
     * 向轨道格式注入 SPS/PPS 参数集
     *
     * MediaFormat 要求 csd-0 / csd-1 中携带带 start code 的 NAL 单元，
     * 因此这里在 SPS/PPS 前各补一个 4 字节 start code（0x00000001）。
     *
     * @param format 原始轨道格式（会被原地修改）
     * @param sps 序列参数集
     * @param pps 图像参数集
     * @return 修改后的 format（便于链式调用）
     */
    private fun injectCodecData(format: MediaFormat, sps: ByteArray, pps: ByteArray): MediaFormat {
        // csd-0 存放 SPS：4 字节 start code + SPS 数据
        val csd0 = ByteArray(4 + sps.size)
        csd0[0] = 0x00; csd0[1] = 0x00; csd0[2] = 0x00; csd0[3] = 0x01
        sps.copyInto(csd0, 4)
        // csd-1 存放 PPS：4 字节 start code + PPS 数据
        val csd1 = ByteArray(4 + pps.size)
        csd1[0] = 0x00; csd1[1] = 0x00; csd1[2] = 0x00; csd1[3] = 0x01
        pps.copyInto(csd1, 4)
        format.setByteBuffer("csd-0", ByteBuffer.wrap(csd0))
        format.setByteBuffer("csd-1", ByteBuffer.wrap(csd1))
        Log.i(TAG, "injectCodecData: csd-0=${csd0.size} bytes, csd-1=${csd1.size} bytes, profile=${sps[1].toInt() and 0xFF}, level=${sps[3].toInt() and 0xFF}")
        return format
    }

    /**
     * 限制扫描范围地从 TS 文件中提取 SPS / PPS
     *
     * TS 流中 SPS/PPS 通常在流开头重复出现，因此只需扫描前若干 MB 即可，
     * 避免对超大文件做全量读取。实现方式是逐 188 字节的 TS 包解析 PAT/PMT
     * 定位视频 PID，再把视频 PES 的有效负载缓存起来扫描 NAL。
     *
     * @param file 输入 TS 文件
     * @return Pair(SPS, PPS)，任一缺失对应位置为 null
     */
    private fun parseH264CodecDataLimited(file: File): Pair<ByteArray?, ByteArray?> {
        val maxScan = minOf(file.length(), 50 * 1024 * 1024L) // 扫描前 50MB
        var sps: ByteArray? = null
        var pps: ByteArray? = null
        val pesBuffers = mutableMapOf<Int, java.io.ByteArrayOutputStream>()
        var videoPid = -1

        RandomAccessFile(file, "r").use { raf ->
            // 固定大小的 TS 包缓冲区（TS 包恒为 188 字节）
            val packet = ByteArray(188)
            var syncOffset = 0L
            var bytesRead = 0L

            while (bytesRead < maxScan && raf.read(packet) == 188) {
                bytesRead += 188
                // TS 包必须以 0x47 作为同步字节，否则逐字节向后寻找真正的包起点
                if (packet[0].toInt() and 0xFF != 0x47) {
                    syncOffset++; raf.seek(syncOffset); bytesRead = syncOffset; continue
                }
                syncOffset += 188

                // PID 位于第 2 字节低 5 位 + 第 3 字节
                val pid = ((packet[1].toInt() and 0x1F) shl 8) or (packet[2].toInt() and 0xFF)
                // PUSI（Payload Unit Start Indicator）表示该包是 PES 的起始包
                val pusi = (packet[1].toInt() and 0x40) != 0
                // 自适应字段控制位：决定是否存在自适应字段与有效负载
                val ac = (packet[3].toInt() and 0x30) shr 4
                // 跳过 PAT(0)/PMT(1)/空包(0x1FFF) 等非媒体流
                if (pid <= 2 || pid == 0x1FFF) continue
                var po = 4
                // ac=0x02 表示只有自适应字段无有效负载，直接跳过
                if (ac == 0x02) continue
                // ac=0x03 表示自适应字段与有效负载并存，需按长度跳过自适应字段
                if (ac == 0x03) po = 5 + (packet[4].toInt() and 0xFF)
                if (po >= 188) continue

                if (videoPid == -1) {
                    // 阶段一：尚未确定视频 PID，用「试探法」逐个 PID 缓存数据并尝试解析
                    if (pusi) {
                        // 遇到新的 PES 起点时，检查此前缓存的各 PID 数据能否解析出 SPS
                        for ((pk, buf) in pesBuffers) {
                            if (buf.size() > 100) {
                                val r = parsePesForH264(buf.toByteArray())
                                if (r.first != null) { videoPid = pk; sps = r.first; pps = r.second; break }
                            }
                        }
                        if (videoPid != -1) break
                    }
                    val buf = pesBuffers.getOrPut(pid) { java.io.ByteArrayOutputStream() }
                    buf.write(packet, po, 188 - po)
                    // 单个 PID 缓存超过 2MB 仍未命中，说明不是视频流，清空避免内存膨胀
                    if (buf.size() > 2 * 1024 * 1024) buf.reset()
                } else if (pid == videoPid) {
                    // 阶段二：已锁定视频 PID，只在 PES 边界处解析，凑齐 SPS+PPS 即返回
                    val buf = pesBuffers.getOrPut(pid) { java.io.ByteArrayOutputStream() }
                    if (pusi && buf.size() > 0) {
                        val r = parsePesForH264(buf.toByteArray())
                        if (r.first != null && sps == null) sps = r.first
                        if (r.second != null && pps == null) pps = r.second
                        buf.reset()
                        if (sps != null && pps != null) return Pair(sps, pps)
                    }
                    buf.write(packet, po, 188 - po)
                    // 视频 PES 可能较大，放宽到 5MB 上限
                    if (buf.size() > 5 * 1024 * 1024) buf.reset()
                }
            }
            // 收尾：对剩余缓存再做一次解析尝试（可能最后一段尚未遇到下一个 PES 起点）
            for ((_, buf) in pesBuffers) {
                if (buf.size() > 100 && (sps == null || pps == null)) {
                    val r = parsePesForH264(buf.toByteArray())
                    if (r.first != null && sps == null) sps = r.first
                    if (r.second != null && pps == null) pps = r.second
                }
            }
        }
        return Pair(sps, pps)
    }

    /**
     * 在 PES 有效负载中解析 H.264 的 SPS(7) 与 PPS(8)
     *
     * 处理逻辑：定位每个 NAL 的 start code，记录 NAL 类型，再向后寻找下一个
     * start code 作为该 NAL 的结束边界，截取纯 NAL 数据（不含 start code）。
     *
     * @param data PES 有效负载字节（可能拼接了多个 NAL）
     * @return Pair(SPS, PPS)，未找到的部分为 null
     */
    private fun parsePesForH264(data: ByteArray): Pair<ByteArray?, ByteArray?> {
        var sps: ByteArray? = null
        var pps: ByteArray? = null
        var i = 0
        while (i < data.size - 4) {
            // 识别 start code：优先 4 字节，其次 3 字节；都不匹配则继续后移
            val scl = when {
                i + 3 < data.size && data[i].toInt() == 0 && data[i+1].toInt() == 0 && data[i+2].toInt() == 0 && data[i+3].toInt() == 1 -> 4
                i + 2 < data.size && data[i].toInt() == 0 && data[i+1].toInt() == 0 && data[i+2].toInt() == 1 -> 3
                else -> { i++; continue }
            }
            val ns = i + scl
            if (ns >= data.size) break
            // NAL 类型位于首字节低 5 位：7=SPS，8=PPS
            val nt = data[ns].toInt() and 0x1F
            // 向后寻找下一个 start code 作为当前 NAL 的结束边界
            var ne = data.size
            for (j in ns + 1 until data.size - 3) {
                if (data[j].toInt() == 0 && data[j+1].toInt() == 0) {
                    if (data[j+2].toInt() == 1 || (j+3 < data.size && data[j+2].toInt() == 0 && data[j+3].toInt() == 1)) {
                        ne = j; break
                    }
                }
            }
            // 截取纯 NAL 数据（去掉 start code）
            val nal = data.copyOfRange(ns, ne)
            when (nt) {
                7 -> if (sps == null) sps = nal   // 只取第一个 SPS
                8 -> if (pps == null) pps = nal   // 只取第一个 PPS
            }
            if (sps != null && pps != null) break
            // 从当前 NAL 结束位置继续扫描
            i = ne
        }
        return Pair(sps, pps)
    }
}

/**
 * 帧信息
 *
 * 手写 muxer 在准备阶段收集的每帧元数据，用于后续构建 stsz / stco / stts 表。
 *
 * @param size 该帧（含 start code）占用的字节数
 * @param pts 该帧的显示时间戳（90000Hz 时钟），缺失时为 null
 */
private data class FrameInfo(val size: Long, val pts: Long? = null)

/**
 * NAL 条目
 *
 * 记录在 TS 有效负载中扫描到的一个 NAL 单元的位置与类型。
 *
 * @param offset 该 NAL 数据（不含 start code）在原始文件中的绝对偏移
 * @param type NAL 类型（1=非IDR片，5=IDR片，7=SPS，8=PPS 等）
 * @param pts 所属 PES 的显示时间戳，用于后续帧时间线计算
 */
private data class NalEntry(val offset: Long, val type: Int, val pts: Long? = null)