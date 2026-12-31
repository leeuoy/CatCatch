package com.catcatch.domain.model

import androidx.compose.runtime.Stable

/**
 * 任务裁剪配置的哨兵值：表示该任务未单独指定裁剪时长，实际生效值取全局设置
 */
const val TRIM_FOLLOW_GLOBAL: Int = -1

/**
 * 任务裁剪结束时间的默认值：0 表示不限制结束时间，即保留到视频结尾
 */
const val TRIM_TO_END: Int = 0

/**
 * 下载任务数据模型
 *
 * 这是贯穿整个应用的领域模型，与持久化实体 TaskEntity 字段基本一一对应，
 * 但把 headers 从 JSON 字符串还原为 Map，并额外补充了速度等运行时字段。
 * 该类同时提供大量「派生属性」（displayName、progressText、statusText 等），
 * 供 UI 层直接使用，避免在 Composable 中重复写格式化逻辑。
 *
 * 标注 @Stable 是为了让 Compose 编译器相信该类型的公开属性变化可被正确追踪，
 * 从而减少不必要的重组。
 *
 * @property id 任务主键，0 表示尚未写入数据库的新任务
 * @property url 视频播放列表（m3u8）或直链地址
 * @property outputName 输出文件名（不含后缀），最终后缀由状态决定
 * @property outputDir 输出目录的展示用路径
 * @property headers 请求头，下载时携带（用于 Referer / Cookie 等防盗链校验）
 * @property status 任务当前状态
 * @property progress 下载进度，取值 0f~1f
 * @property downloaded 已下载分片数量
 * @property total 总分片数量
 * @property message 状态附加信息（如失败原因、"转码完成"等）
 * @property createdAt 任务创建时间戳（毫秒）
 * @property completedAt 任务完成时间戳（毫秒），未完成时为 null
 * @property fileSize 文件总字节数，用于展示大小与估算剩余时间
 * @property speed 实时下载速度（字节/秒），仅运行时使用，不落库
 * @property outputPath 合并后的 TS 文件路径
 * @property duration 视频总时长（秒）
 * @property resolution 分辨率文本（如 1920x1080）
 * @property savedPath 文件最终保存路径（DIRECT 为物理路径，SAF 为 content URI）
 * @property saveMode 保存模式：0=DIRECT（物理路径），1=SAF（内容 URI）
 * @property trimStartSeconds 本任务单独指定的裁剪开头秒数，见 TRIM_FOLLOW_GLOBAL
 * @property trimEndSeconds 本任务裁剪后保留的结束秒数，见 TRIM_TO_END
 */
@Stable
data class DownloadTask(
    /** 任务主键，0 表示尚未入库 */
    val id: Long = 0,
    /** 视频地址（m3u8 播放列表或直链） */
    val url: String,
    /** 输出文件名（不含后缀） */
    val outputName: String,
    /** 输出目录路径 */
    val outputDir: String,
    /** 请求头集合，用于防盗链（Referer、Cookie、User-Agent 等） */
    val headers: Map<String, String> = emptyMap(),
    /** 任务状态 */
    val status: TaskStatus = TaskStatus.PENDING,
    /** 下载进度（0f~1f） */
    val progress: Float = 0f,
    /** 已下载分片数 */
    val downloaded: Int = 0,
    /** 总分片数 */
    val total: Int = 0,
    /** 状态附加说明文本 */
    val message: String = "",
    /** 创建时间戳（毫秒） */
    val createdAt: Long = System.currentTimeMillis(),
    /** 完成时间戳（毫秒），未完成时为 null */
    val completedAt: Long? = null,
    /** 文件大小（字节） */
    val fileSize: Long = 0,
    /** 实时下载速度（字节/秒） */
    val speed: Long = 0, // bytes per second
    /** 合并后的 TS 文件路径 */
    val outputPath: String = "",
    /** 视频时长（秒） */
    val duration: Double = 0.0,
    /** 分辨率文本，如 1920x1080 */
    val resolution: String = "",
    /** 文件实际保存路径（物理路径或 content URI） */
    val savedPath: String = "",  // 文件实际保存路径
    /** 保存模式: 0=DIRECT(物理路径), 1=SAF(内容URI) */
    val saveMode: Int = 0,  // 保存模式: 0=DIRECT(物理路径), 1=SAF(内容URI)
    // 本任务单独指定的裁剪开头秒数：-1 表示跟随全局设置，0 表示本任务不裁剪，大于 0 表示本任务裁掉该秒数
    val trimStartSeconds: Int = TRIM_FOLLOW_GLOBAL,
    // 本任务裁剪后保留的结束秒数：0 表示保留到结尾（仅裁头），大于 0 表示只保留 [trimStartSeconds, trimEndSeconds] 区间
    val trimEndSeconds: Int = TRIM_TO_END
) {
    /**
     * 是否对视频做过区间裁剪（保留结束位置），用于列表与详情展示
     * 仅当 trimEndSeconds > 0（即明确指定了结束位置）时才认为做了区间裁剪
     */
    val hasRangeTrim: Boolean
        get() = trimEndSeconds > 0

    /**
     * 显示的文件名（带后缀）
     * 根据任务状态和文件类型自动添加后缀：
     * - 若已知实际保存路径，直接从路径中取文件名（最准确）
     * - 否则按状态推断：已完成且已转码为 .mp4，其余情况为中间产物 .ts
     */
    val displayName: String
        get() {
            // 如果有 savedPath，从路径中提取文件名（包含后缀）
            if (savedPath.isNotEmpty()) {
                // 取最后一个斜杠之后的部分作为文件名
                val rawFileName = savedPath.substringAfterLast("/")
                if (rawFileName.isNotEmpty()) {
                    // SAF 模式下 content URI 的文件名可能是 URL 编码的，需要解码
                    return if (saveMode == 1) {
                        // 解码失败时回退为原始文件名，避免因个别字符异常导致崩溃
                        try { java.net.URLDecoder.decode(rawFileName, "UTF-8") } catch (_: Exception) { rawFileName }
                    } else {
                        rawFileName
                    }
                }
            }

            // 根据状态判断后缀
            val suffix = when (status) {
                TaskStatus.COMPLETED -> {
                    // 已完成状态，检查是否转码成功（通过 message 判断）
                    if (message.contains("转码完成")) ".mp4" else ".ts"
                }
                TaskStatus.TRANSCODING -> ".mp4"  // 转码中，最终会是 mp4
                else -> ".ts"  // 其他状态，当前是 ts 文件
            }
            return "$outputName$suffix"
        }

    /**
     * 进度百分比文本，例如 "42%"
     */
    val progressText: String
        get() = "${(progress * 100).toInt()}%"

    /**
     * 状态描述文本（中文），用于界面直接展示
     */
    val statusText: String
        get() = when (status) {
            TaskStatus.PENDING -> "等待中"
            TaskStatus.DOWNLOADING -> "下载中"
            TaskStatus.MERGING -> "合并中"
            TaskStatus.TRANSCODING -> "转码中"
            TaskStatus.COMPLETED -> "已完成"
            TaskStatus.FAILED -> "已失败"
            TaskStatus.CANCELLED -> "已取消"
        }

    /**
     * 格式化的视频时长
     * 规则：不足 1 小时展示 "分:秒"，超过 1 小时展示 "时:分:秒"；时长未知返回空串
     */
    val durationText: String
        get() {
            // 时长未知或非法时返回空串，界面据此隐藏该字段
            if (duration <= 0) return ""
            // 总秒数取整
            val totalSeconds = duration.toLong()
            // 拆解为时、分、秒
            val hours = totalSeconds / 3600
            val minutes = (totalSeconds % 3600) / 60
            val seconds = totalSeconds % 60
            return if (hours > 0) {
                "%d:%02d:%02d".format(hours, minutes, seconds)
            } else {
                "%d:%02d".format(minutes, seconds)
            }
        }

    /**
     * 格式化的分辨率，直接透传原始文本（如 1920x1080）
     */
    val resolutionText: String
        get() = resolution

    /**
     * 格式化的文件大小（自动换算 B / KB / MB / GB）
     */
    val fileSizeText: String
        get() = formatFileSize(fileSize)

    /**
     * 格式化的下载速度，速度未知时返回空串
     */
    val speedText: String
        get() = if (speed > 0) "${formatFileSize(speed)}/s" else ""

    /**
     * 预估剩余时间
     * 依据「剩余字节数 / 当前速度」粗略计算，并按量级换算为秒/分钟/小时；
     * 速度未知或已下载完成时返回空串，避免展示无意义信息。
     */
    val remainingTimeText: String
        get() {
            // 无速度数据或已完成时无需展示剩余时间
            if (speed <= 0 || progress >= 1f) return ""
            // 剩余字节 = 剩余比例 × 文件总大小
            val remainingBytes = ((1 - progress) * fileSize).toLong()
            // 剩余秒数 = 剩余字节 / 每秒速度
            val remainingSeconds = remainingBytes / speed
            return when {
                remainingSeconds < 60 -> "${remainingSeconds}秒"
                remainingSeconds < 3600 -> "${remainingSeconds / 60}分钟"
                else -> "${remainingSeconds / 3600}小时"
            }
        }

    /**
     * 将字节数格式化为易读文本
     * 采用 1024 进制，KB/MB 保留 1 位小数，GB 保留 2 位小数
     * @param bytes 字节数
     * @return 带单位的可读字符串，如 "12.3MB"
     */
    private fun formatFileSize(bytes: Long): String = when {
        // 小于 1KB 直接以字节展示
        bytes < 1024 -> "${bytes}B"
        // 小于 1MB 以 KB 展示
        bytes < 1024 * 1024 -> "${bytes / 1024}KB"
        // 小于 1GB 以 MB 展示，保留 1 位小数
        bytes < 1024 * 1024 * 1024 -> String.format("%.1fMB", bytes / (1024.0 * 1024.0))
        // 1GB 及以上以 GB 展示，保留 2 位小数
        else -> String.format("%.2fGB", bytes / (1024.0 * 1024.0 * 1024.0))
    }
}