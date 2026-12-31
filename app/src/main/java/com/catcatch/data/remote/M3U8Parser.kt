package com.catcatch.data.remote

import android.util.Log
import com.catcatch.domain.model.M3U8Data
import com.catcatch.domain.model.Segment
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URI
import java.nio.charset.Charset

/**
 * M3U8 播放列表解析器
 *
 * 负责把远端的 m3u8 文本解析为可直接下载的分片列表，核心能力：
 * 1. 自动区分「主播放列表（Master Playlist）」与「媒体播放列表（Media Playlist）」，
 *    若是主列表则挑选带宽最高的子流后递归解析；
 * 2. 自动检测文本编码（UTF-8 / BIG5 / GBK / GB2312），兼容部分站点非标准编码；
 * 3. 解析 #EXT-X-KEY 加密信息，支持 AES-128-CBC 加密分片；
 * 4. 把相对分片地址统一转换为绝对地址，避免下载阶段再次拼接出错。
 *
 * 解析结果用 Result 包装：网络异常、格式非法、加密不受支持等情况都会以失败结果返回，
 * 由调用方决定如何向用户提示，而不是抛出异常中断协程。
 *
 * @param client 复用的 OkHttpClient，用于拉取播放列表文本（共享连接池与超时配置）
 */
class M3U8Parser(private val client: OkHttpClient) {

    companion object {
        /** 日志 TAG，便于在 Logcat 中过滤解析过程 */
        private const val TAG = "M3U8Parser"
        /** 最大递归深度：防止主列表互相引用导致无限递归 */
        private const val MAX_RECURSION_DEPTH = 5
        /** 编码探测候选顺序：优先 UTF-8，其次繁体中文、简体中文常用编码 */
        private val CHARSET_CANDIDATES = listOf(
            Charsets.UTF_8,
            Charset.forName("big5"),
            Charset.forName("gbk"),
            Charset.forName("gb2312")
        )
    }

    /**
     * 解析指定地址的 M3U8 播放列表
     *
     * 流程：拉取文本 -> 判断是否主列表 -> 主列表则选最优子流递归解析，否则直接解析分片。
     * 整个解析在 IO 线程执行，避免阻塞主线程。
     *
     * @param url 播放列表地址（http/https）
     * @param headers 请求头（Referer、Cookie、User-Agent 等防盗链参数）
     * @param depth 当前递归深度，内部使用，外部调用保持默认 0
     * @return 成功时包含 M3U8Data（分片列表 + 总时长），失败时包含异常信息
     */
    suspend fun parse(
        url: String,
        headers: Map<String, String> = emptyMap(),
        depth: Int = 0
    ): Result<M3U8Data> = withContext(Dispatchers.IO) {
        // runCatching 统一捕获过程中的任何异常并封装为 Result.failure
        runCatching {
            // 递归层数超限说明播放列表存在循环引用，直接终止避免栈溢出
            if (depth > MAX_RECURSION_DEPTH) {
                throw Exception("M3U8 嵌套层级过深（超过 $MAX_RECURSION_DEPTH 层）")
            }

            // 拉取播放列表原始文本（已处理编码探测）
            val content = fetchM3U8Content(url, headers)

            if (isMasterPlaylist(content)) {
                // 主列表：先挑选码率最高的子流地址，再递归解析该子流
                val streamUrl = selectBestStream(content, url)
                val result = parse(streamUrl, headers, depth + 1)
                // 递归失败时直接把异常抛出，交由最外层 Result 封装
                result.getOrThrow()
            } else {
                // 媒体列表：直接解析出分片集合
                val segments = parseM3U8Content(content, url, headers)
                M3U8Data(url = url, segments = segments)
            }
        }
    }

    /**
     * 拉取 M3U8 文本内容
     *
     * 逐条附加调用方提供的请求头（用于绕过 Referer / Cookie 防盗链），
     * 随后读取响应字节并按候选编码尝试解码。
     *
     * @param url 播放列表地址
     * @param headers 需要附加的请求头
     * @return 解码后的播放列表文本
     */
    private fun fetchM3U8Content(url: String, headers: Map<String, String> = emptyMap()): String {
        // 构造请求并逐个添加自定义请求头
        val requestBuilder = Request.Builder().url(url)
        headers.forEach { (key, value) -> requestBuilder.addHeader(key, value) }
        val request = requestBuilder.build()

        // 同步执行请求（当前已在 IO 线程，无需再切线程）
        val response = client.newCall(request).execute()
        try {
            // 非 2xx 响应视为失败，附带状态码与描述便于排查
            if (!response.isSuccessful) {
                throw Exception("HTTP ${response.code}: ${response.message}")
            }
            // 读取响应体字节；为空说明服务端未返回内容
            val bytes = response.body?.bytes() ?: throw Exception("响应内容为空")
            return tryDecodeContent(bytes)
        } finally {
            // 无论成功失败都必须关闭响应，释放连接
            response.close()
        }
    }

    /**
     * 判断是否为主播放列表（Master Playlist）
     * 主列表的标志是包含 #EXT-X-STREAM-INF 标签（描述各子流的码率与分辨率）
     *
     * @param content 播放列表文本
     * @return true 表示是主列表，需要继续解析子流
     */
    private fun isMasterPlaylist(content: String): Boolean {
        return content.contains("#EXT-X-STREAM-INF")
    }

    /**
     * 从主播放列表中选择码率最高的子流地址
     *
     * #EXT-X-STREAM-INF 的下一行即为该子流的播放列表地址（可能为相对路径）。
     * 这里遍历全部子流，取 BANDWIDTH 最大者，以获得最高画质。
     *
     * @param content 主播放列表文本
     * @param baseUrl 主列表地址，用于解析相对路径
     * @return 选中子流的绝对地址
     */
    private fun selectBestStream(content: String, baseUrl: String): String {
        val lines = content.lines()
        // 记录当前遇到的最大带宽与其对应地址
        var bestBandwidth = 0L
        var bestUrl: String? = null

        for (i in lines.indices) {
            val line = lines[i].trim()
            if (line.startsWith("#EXT-X-STREAM-INF:")) {
                // 解析该行声明的带宽
                val bandwidth = parseBandwidth(line)
                // 子流地址位于标签的下一行
                val nextLine = lines.getOrNull(i + 1)?.trim()
                // 下一行存在且不是注释行才认为是有效地址
                if (nextLine != null && !nextLine.startsWith("#")) {
                    if (bandwidth > bestBandwidth) {
                        bestBandwidth = bandwidth
                        bestUrl = resolveUrl(nextLine, baseUrl)
                    }
                }
            }
        }

        // 一个子流都没找到说明主列表格式异常
        return bestUrl ?: throw Exception("未找到可用的子流")
    }

    /**
     * 从 #EXT-X-STREAM-INF 行中解析 BANDWIDTH 数值
     *
     * @param line 标签行，形如 "#EXT-X-STREAM-INF:BANDWIDTH=1280000,RESOLUTION=1280x720"
     * @return 带宽值（bps），解析失败返回 0
     */
    private fun parseBandwidth(line: String): Long {
        // 截取 BANDWIDTH= 之后、下一个逗号之前的部分
        val bandwidthStr = line.substringAfter("BANDWIDTH=").substringBefore(",").trim()
        return bandwidthStr.toLongOrNull() ?: 0L
    }

    /**
     * 尝试按候选编码解码播放列表文本
     *
     * 判断依据：正确解码的内容必然包含 M3U8 文件头标记 #EXTM3U。
     * 若所有候选编码都不满足，则回退为 UTF-8 强制解码，保证至少能返回文本。
     *
     * @param bytes 响应原始字节
     * @return 解码后的文本
     */
    private fun tryDecodeContent(bytes: ByteArray): String {
        for (charset in CHARSET_CANDIDATES) {
            try {
                val content = String(bytes, charset)
                // 命中文件头标记即认为编码正确
                if (content.contains("#EXTM3U")) {
                    return content
                }
            } catch (_: Exception) {
                // 当前编码不支持时继续尝试下一个
                continue
            }
        }
        // 兜底：全部失败时按 UTF-8 解码
        return String(bytes, Charsets.UTF_8)
    }

    /**
     * 解析 M3U8 内容，提取分片 URL 和加密信息
     *
     * 逐行扫描播放列表，维护「当前时长」与「当前加密状态」两个游标：
     * - #EXTINF 声明下一分片的时长；
     * - #EXT-X-KEY 声明的加密参数对后续所有分片生效，直到被新的 KEY 覆盖；
     * - 非 # 开头的行即为分片地址。
     *
     * @param content 媒体播放列表文本
     * @param baseUrl 播放列表地址，用于把相对分片地址转为绝对地址
     * @param headers 预留参数，当前未使用（保留以便后续按分片追加请求头）
     * @return 按播放顺序排列的分片列表
     */
    private fun parseM3U8Content(
        content: String,
        baseUrl: String,
        headers: Map<String, String> = emptyMap()
    ): List<Segment> {
        val lines = content.lines()
        val segments = mutableListOf<Segment>()
        // 分片序号，默认从 0 开始
        var segmentIndex = 0
        // 当前待应用到下一个分片的时长（来自 #EXTINF）
        var currentDuration = 0.0
        // 媒体序列号，用于在未显式声明 IV 时推导默认 IV
        var mediaSequence = 0
        var hasMediaSequence = false

        // 当前加密状态（#EXT-X-KEY 可在任意位置出现，影响后续所有分片）
        var currentMethod: String? = null
        var currentKeyUri: String? = null
        var currentIv: ByteArray? = null

        // 缺少文件头标记说明不是合法的 M3U8，直接报错
        if (!lines.any { it.trim().startsWith("#EXTM3U") }) {
            throw Exception("无效的 M3U8 格式：缺少 #EXTM3U 标记")
        }

        for (line in lines) {
            val trimmedLine = line.trim()

            when {
                // 空行直接跳过
                trimmedLine.isEmpty() -> continue

                // 媒体序列号：决定首个分片的序号，同时影响默认 IV 的推导
                trimmedLine.startsWith("#EXT-X-MEDIA-SEQUENCE:") -> {
                    mediaSequence = trimmedLine.substringAfter(":").trim().toIntOrNull() ?: 0
                    hasMediaSequence = true
                    // 序号从媒体序列号开始递增
                    segmentIndex = mediaSequence
                }

                // 加密信息：解析加密方法、密钥地址与 IV
                trimmedLine.startsWith("#EXT-X-KEY:") -> {
                    // 把 "METHOD=AES-128,URI=\"...\",IV=0x..." 解析为键值对
                    val attrs = parseAttributes(trimmedLine.substringAfter(":"))
                    val method = attrs["METHOD"]

                    when (method) {
                        "NONE" -> {
                            // 显式声明不加密：清空此前的加密状态
                            currentMethod = null
                            currentKeyUri = null
                            currentIv = null
                            Log.d(TAG, "加密已禁用 (METHOD=NONE)")
                        }
                        "AES-128" -> {
                            // 标准 AES-128-CBC 整片加密，本地可解密
                            currentMethod = method
                            // 密钥地址可能带引号，需去掉引号并转为绝对地址
                            currentKeyUri = attrs["URI"]?.let { uri ->
                                val cleanUri = uri.removeSurrounding("\"")
                                resolveUrl(cleanUri, baseUrl)
                            }
                            // IV 为可选参数，未提供时后续按分片序号推导
                            currentIv = attrs["IV"]?.let { parseIv(it) }
                            Log.d(TAG, "检测到 AES-128 加密: keyUri=$currentKeyUri, iv=${currentIv != null}")
                        }
                        "SAMPLE-AES" -> {
                            // 样本级加密需要专用解密器（如 Widevine），当前不支持，直接失败提示
                            throw Exception("不支持 SAMPLE-AES 加密（样本级加密需要专用解密器），请使用普通 AES-128 加密流")
                        }
                        else -> {
                            // 未知方法：记录告警并跳过，按未加密处理
                            Log.w(TAG, "未知加密方法: $method，跳过")
                        }
                    }
                }

                // 分片时长声明：记录待应用到下一个分片 URL 的时长
                trimmedLine.startsWith("#EXTINF:") -> {
                    currentDuration = parseDuration(trimmedLine)
                }

                // 跳过其他 # 标签（如 #EXT-X-TARGETDURATION、#EXT-X-ENDLIST 等）
                trimmedLine.startsWith("#") -> continue

                // 分片 URL
                else -> {
                    // 把相对地址转换为绝对地址
                    val segmentUrl = resolveUrl(trimmedLine, baseUrl)
                    // 如果没有显式 IV，使用媒体序列号作为 IV（HLS 规范）
                    val iv = currentIv ?: if (currentMethod != null) {
                        intToBigEndianBytes(segmentIndex)
                    } else {
                        null
                    }
                    // 加入分片集合，序号自增，时长消费后重置
                    segments.add(
                        Segment(
                            url = segmentUrl,
                            index = segmentIndex++,
                            duration = currentDuration,
                            encryptionMethod = currentMethod,
                            keyUri = currentKeyUri,
                            iv = iv
                        )
                    )
                    currentDuration = 0.0
                }
            }
        }

        // 一个分片都没解析出来说明播放列表为空或格式异常
        if (segments.isEmpty()) {
            throw Exception("未找到任何分片")
        }

        // 记录加密分片数量，便于排查解密相关问题
        val encryptedCount = segments.count { it.isEncrypted }
        if (encryptedCount > 0) {
            Log.i(TAG, "解析完成: ${segments.size} 个分片, 其中 $encryptedCount 个加密")
        }

        return segments
    }

    /**
     * 解析 KEY 属性列表，如 METHOD=AES-128,URI="...",IV=0x...
     *
     * 手写状态机逐字符扫描：以逗号分隔属性，等号前为键，等号后为值；
     * 值若被双引号包围则按引号内的内容读取，并支持反斜杠转义。
     * 之所以不简单用 split(',')，是因为引号内的值（如 URI）本身可能包含逗号。
     *
     * @param attrString 冒号之后的属性串
     * @return 属性名到属性值的映射
     */
    private fun parseAttributes(attrString: String): Map<String, String> {
        val result = mutableMapOf<String, String>()
        var i = 0
        while (i < attrString.length) {
            // 跳过空白和逗号
            while (i < attrString.length && (attrString[i] == ' ' || attrString[i] == ',')) i++
            if (i >= attrString.length) break

            // 读取 key（从当前位置直到 '='）
            val keyStart = i
            while (i < attrString.length && attrString[i] != '=') i++
            val key = attrString.substring(keyStart, i).trim()
            // 没有等号说明属性串不完整，终止解析
            if (i >= attrString.length) break
            i++ // 跳过 '='

            // 读取 value（可能被引号包围）
            val value = if (i < attrString.length && attrString[i] == '"') {
                i++ // 跳过开头引号
                val sb = StringBuilder()
                while (i < attrString.length) {
                    if (attrString[i] == '\\' && i + 1 < attrString.length) {
                        // 转义字符：跳过反斜杠，取下一个字符
                        i++
                        sb.append(attrString[i])
                        i++
                    } else if (attrString[i] == '"') {
                        // 遇到结尾引号，值读取结束
                        break
                    } else {
                        // 普通字符直接追加
                        sb.append(attrString[i])
                        i++
                    }
                }
                if (i < attrString.length) i++ // 跳过结尾引号
                sb.toString()
            } else {
                // 未加引号的值：读取到下一个逗号为止
                val valueStart = i
                while (i < attrString.length && attrString[i] != ',') i++
                attrString.substring(valueStart, i).trim()
            }

            result[key] = value
        }
        return result
    }

    /**
     * 解析 IV（16 字节十六进制字符串，通常以 0x 开头）
     *
     * 合法 IV 为 16 字节，即 32 个十六进制字符；长度不符时返回 null，
     * 由调用方回退为「按分片序号推导默认 IV」的策略。
     *
     * @param ivStr IV 原始字符串，如 0x00000000000000000000000000000001
     * @return 16 字节 IV，格式非法时返回 null
     */
    private fun parseIv(ivStr: String): ByteArray? {
        // 去掉引号与 0x 前缀
        val hex = ivStr.removeSurrounding("\"").removePrefix("0x").removePrefix("0X")
        if (hex.length != 32) return null // 16 bytes = 32 hex chars
        return try {
            // 每两个字符解析为一个字节
            ByteArray(16) { i ->
                hex.substring(i * 2, i * 2 + 2).toInt(16).toByte()
            }
        } catch (e: Exception) {
            // 非法十六进制字符时记录告警并返回 null
            Log.w(TAG, "解析 IV 失败: $ivStr", e)
            null
        }
    }

    /**
     * 将整数转为 16 字节大端序（用于默认 IV）
     *
     * HLS 规范要求：当 #EXT-X-KEY 未声明 IV 时，以分片的媒体序列号作为 IV，
     * 且该数值需放在 16 字节大端数组的最低 4 个字节中（即高 12 字节补 0）。
     *
     * @param value 分片序号（媒体序列号）
     * @return 16 字节 IV 数组
     */
    private fun intToBigEndianBytes(value: Int): ByteArray {
        val bytes = ByteArray(16)
        // 只填充最后 4 个字节，按大端序依次写入
        bytes[12] = (value shr 24).toByte()
        bytes[13] = (value shr 16).toByte()
        bytes[14] = (value shr 8).toByte()
        bytes[15] = value.toByte()
        return bytes
    }

    /**
     * 解析 #EXTINF 行中的时长
     *
     * @param line 形如 "#EXTINF:9.009," 的行
     * @return 时长（秒），解析失败返回 0.0
     */
    private fun parseDuration(line: String): Double {
        // 取 #EXTINF: 之后、逗号之前的数值部分
        val durationStr = line.substringAfter("#EXTINF:").substringBefore(",").trim()
        return durationStr.toDoubleOrNull() ?: 0.0
    }

    /**
     * 将可能为相对路径的地址解析为绝对地址
     *
     * 已是 http/https 开头的直接返回；否则基于播放列表地址拼接。
     * 注意会先剥离 baseUrl 的 query 与 fragment，避免相对路径错误地继承父级参数。
     *
     * @param url 待解析地址（相对或绝对）
     * @param baseUrl 播放列表地址
     * @return 绝对地址
     */
    private fun resolveUrl(url: String, baseUrl: String): String {
        // 已是完整地址则原样返回
        if (url.startsWith("http://") || url.startsWith("https://")) {
            return url
        }
        val baseUri = URI(baseUrl)
        // 去除 query 和 fragment，避免将 base URL 的参数附加到相对路径上
        val cleanBase = URI(baseUri.scheme, baseUri.authority, baseUri.path, null, null)
        // 按 RFC 3986 规则基于干净的基础地址解析相对路径
        val resolvedUri = cleanBase.resolve(url)
        return resolvedUri.toString()
    }
}