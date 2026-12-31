package com.catcatch.service

import android.util.Log
import com.catcatch.domain.model.Segment
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.ConcurrentHashMap
import javax.crypto.Cipher
import javax.crypto.CipherInputStream
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlin.coroutines.coroutineContext

/**
 * 分片下载异常
 *
 * 相比普通 Exception，额外携带 HTTP 状态码，便于上层区分
 * 「4xx 资源不存在（无需重试）」与「5xx/超时（可重试）」两类错误。
 *
 * @param message 异常描述信息
 * @param httpCode HTTP 状态码，-1 表示非 HTTP 层错误（如 IO 异常、校验失败）
 */
class DownloadException(
    message: String,
    val httpCode: Int = -1
) : Exception(message)

/**
 * 分片下载器
 *
 * 负责把 M3U8 中的单个 TS/媒体分片下载到本地临时文件，核心能力包括：
 * - 单分片下载：支持自定义请求头（防盗链 Referer / Cookie）；
 * - 断点续传式跳过：目标文件已存在且非空时直接视为完成，避免重复拉取；
 * - 流式解密：对 AES-128-CBC 加密分片使用 CipherInputStream 边下边解，
 *   全程内存占用恒定（仅一个缓冲区大小），不会把整个分片读入内存；
 * - 密钥缓存：同一 keyUri 的密钥只下载一次，多个分片共享；
 * - 取消支持：循环中调用 ensureActive()，协程取消后能及时中断传输；
 * - 重试机制：指数退避重试，应对偶发的网络抖动。
 *
 * @param client 全局共享的 OkHttpClient（复用连接池）
 */
class SegmentDownloader(private val client: OkHttpClient) {

    companion object {
        /** 日志标签 */
        private const val TAG = "SegmentDownloader"

        /** 读写缓冲区大小：8KB，兼顾内存占用与磁盘 IO 效率 */
        private const val BUFFER_SIZE = 8192
    }

    // 密钥缓存：keyUri -> 16 字节密钥（多协程并发访问，使用 ConcurrentHashMap）
    private val keyCache = ConcurrentHashMap<String, ByteArray>()

    /**
     * 下载单个分片
     *
     * 完整流程：跳过已下载 → 发起请求 → 判断是否加密 → 明文直写 / 加密流式解密
     * → 校验文件完整性。整个过程在 IO 调度器上执行，不阻塞主线程。
     *
     * @param segment 分片描述（地址、序号、加密信息）
     * @param outputFile 分片本地临时文件
     * @param headers 附加请求头（Referer、Cookie 等）
     * @param onProgress 进度回调：(已下载字节数, 总字节数)
     * @return 成功返回 Result.success；失败返回携带原因的 Result.failure
     */
    suspend fun download(
        segment: Segment,
        outputFile: File,
        headers: Map<String, String> = emptyMap(),
        onProgress: (Long, Long) -> Unit = { _, _ -> }
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            // 快速路径：非空文件直接视为已完成（避免对每个已完成分片发 HTTP 请求导致 CDN 限流）
            if (outputFile.exists() && outputFile.length() > 0) {
                Log.d(TAG, "分片 #${segment.index} 已存在，跳过 (${outputFile.length()} bytes)")
                // 直接以「已完成」状态回调进度，保证上层计数正确
                onProgress(outputFile.length(), outputFile.length())
                return@runCatching
            }

            Log.d(TAG, "分片 #${segment.index} 开始下载: ${segment.url.takeLast(80)}")
            // 记录起始时间，仅用于日志中统计单分片耗时
            val startTime = System.currentTimeMillis()

            // 构建请求并按需附加自定义请求头
            val requestBuilder = Request.Builder().url(segment.url)
            headers.forEach { (key, value) -> requestBuilder.addHeader(key, value) }
            val request = requestBuilder.build()

            val response = client.newCall(request).execute()
            try {
                // 非 2xx 直接抛出带状态码的异常，交由上层决定是否重试
                if (!response.isSuccessful) {
                    throw DownloadException("HTTP ${response.code}", response.code)
                }

                val body = response.body ?: throw Exception("响应内容为空")
                // 服务器返回的 Content-Length，-1 表示未知（此时进度总量不可用）
                val contentLength = body.contentLength()

                if (segment.isEncrypted && segment.keyUri != null) {
                    // 加密分片：走流式解密路径
                    downloadAndDecryptStream(segment, body.byteStream(), outputFile, onProgress, contentLength, headers)
                } else {
                    // 明文分片：直接边读边写
                    body.byteStream().use { inputStream ->
                        FileOutputStream(outputFile).use { outputStream ->
                            val buffer = ByteArray(BUFFER_SIZE)
                            var downloaded = 0L
                            var bytesRead: Int

                            // 循环读取直到流结束；每次循环都检查协程是否被取消
                            while (inputStream.read(buffer).also { bytesRead = it } != -1) {
                                coroutineContext.ensureActive()
                                outputStream.write(buffer, 0, bytesRead)
                                downloaded += bytesRead
                                onProgress(downloaded, contentLength)
                            }
                        }
                    }
                }

                // 下载完成后验证：仅对非加密分片比较大小（加密分片解密后大小不同于原始加密大小）
                if (!segment.isEncrypted) {
                    val expectedSize = contentLength
                    // 服务器声明了长度却与实际不符，说明传输被截断，删除残文件以便重试
                    if (expectedSize > 0 && outputFile.length() != expectedSize) {
                        outputFile.delete()
                        throw Exception("分片大小不匹配: 期望 $expectedSize, 实际 ${outputFile.length()}")
                    }
                } else if (outputFile.length() == 0L) {
                    // 加密分片解密后不应为空
                    outputFile.delete()
                    throw Exception("加密分片解密后文件为空")
                }

                val elapsed = System.currentTimeMillis() - startTime
                Log.d(TAG, "分片 #${segment.index} 下载完成: ${outputFile.length()} bytes, 耗时=${elapsed}ms")
            } finally {
                // 无论成功失败都必须关闭响应，否则连接无法归还连接池
                response.close()
            }
        }
    }

    /**
     * 流式下载加密分片并解密
     *
     * 使用 CipherInputStream 边下载边解密，避免整个分片加载到内存。
     * 解密的输出直接写入目标文件，因此调用方拿到的就是明文内容。
     *
     * @param segment 分片描述（必须包含 keyUri 与 iv）
     * @param encryptedStream 服务端返回的加密字节流
     * @param outputFile 解密后写入的目标文件
     * @param onProgress 进度回调（字节数为解密后的累计长度）
     * @param contentLength 服务器返回的加密内容长度（仅用于进度展示）
     * @param headers 请求头，下载密钥时同样需要携带
     */
    private suspend fun downloadAndDecryptStream(
        segment: Segment,
        encryptedStream: java.io.InputStream,
        outputFile: File,
        onProgress: (Long, Long) -> Unit,
        contentLength: Long,
        headers: Map<String, String> = emptyMap()
    ) {
        val keyUri = segment.keyUri!!
        Log.d(TAG, "下载加密分片 #${segment.index}（流式解密）: keyUri=$keyUri")

        // 获取密钥（带缓存，多个分片共用同一密钥时只请求一次）
        val key = getOrFetchKey(keyUri, headers)

        // AES-128-CBC 解密，PKCS5Padding 自动处理填充
        val iv = segment.iv ?: throw Exception("加密分片缺少 IV")
        val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(iv))

        // CipherInputStream 流式解密：边读取边解密边写入，内存占用恒定
        CipherInputStream(encryptedStream, cipher).use { decryptStream ->
            FileOutputStream(outputFile).use { outputStream ->
                val buffer = ByteArray(BUFFER_SIZE)
                var downloaded = 0L
                var bytesRead: Int

                // 与明文路径一致：循环读取 + 每次检查取消状态
                while (decryptStream.read(buffer).also { bytesRead = it } != -1) {
                    coroutineContext.ensureActive()
                    outputStream.write(buffer, 0, bytesRead)
                    downloaded += bytesRead
                    onProgress(downloaded, contentLength)
                }
            }
        }

        Log.d(TAG, "加密分片 #${segment.index} 流式解密完成")
    }

    /**
     * 获取密钥（带缓存）
     *
     * 先查内存缓存，未命中才发起网络请求；密钥长度必须为 16 字节
     * （AES-128 的固定要求），否则判定为无效密钥并抛出异常。
     *
     * @param keyUri 密钥地址
     * @param headers 请求头（密钥服务器通常也有防盗链校验）
     * @return 16 字节密钥
     */
    private suspend fun getOrFetchKey(keyUri: String, headers: Map<String, String>): ByteArray {
        // 命中缓存直接返回，避免重复网络请求
        keyCache[keyUri]?.let { return it }

        Log.d(TAG, "下载密钥: $keyUri")
        val requestBuilder = Request.Builder().url(keyUri)
        headers.forEach { (key, value) -> requestBuilder.addHeader(key, value) }
        val response = client.newCall(requestBuilder.build()).execute()
        if (!response.isSuccessful) {
            throw Exception("下载密钥失败: HTTP ${response.code}")
        }
        val keyBytes = response.body?.bytes() ?: throw Exception("密钥内容为空")
        // AES-128 密钥长度固定为 16 字节，长度异常说明服务端返回了错误内容
        if (keyBytes.size != 16) {
            throw Exception("密钥长度异常: ${keyBytes.size} bytes (期望 16)")
        }

        // 写入缓存供后续分片复用
        keyCache[keyUri] = keyBytes
        Log.d(TAG, "密钥已缓存: ${keyBytes.size} bytes")
        return keyBytes
    }

    /**
     * 带重试的分片下载
     *
     * 采用指数退避策略（1s、2s、4s…），每次失败后删除残留文件再重试，
     * 避免半截文件被「已存在即跳过」的快速路径误判为已完成。
     *
     * @param segment 分片描述
     * @param outputFile 分片本地临时文件
     * @param headers 附加请求头
     * @param maxRetries 最大尝试次数（含首次）
     * @param onProgress 进度回调
     * @return 成功或最后一次失败的 Result
     */
    suspend fun downloadWithRetry(
        segment: Segment,
        outputFile: File,
        headers: Map<String, String> = emptyMap(),
        maxRetries: Int = 3,
        onProgress: (Long, Long) -> Unit = { _, _ -> }
    ): Result<Unit> {
        // 记录最后一次异常，重试耗尽后作为失败原因返回
        var lastException: Exception? = null
        repeat(maxRetries) { attempt ->
            val result = download(segment, outputFile, headers, onProgress)
            // 成功则立即返回，不再重试
            if (result.isSuccess) return Result.success(Unit)
            lastException = result.exceptionOrNull() as? Exception
            Log.w(TAG, "分片 #${segment.index} 第 ${attempt + 1} 次失败: ${lastException?.message}")
            // 清理可能残留的不完整文件，防止下次被快速路径误判
            if (outputFile.exists()) outputFile.delete()
            // 非最后一次尝试才需要等待退避时间
            if (attempt < maxRetries - 1) {
                // 1 shl attempt：1→2→4…，实现指数退避
                val delayMs = 1000L * (1 shl attempt)
                Log.d(TAG, "分片 #${segment.index} ${delayMs}ms 后重试...")
                delay(delayMs)
            }
        }
        Log.e(TAG, "分片 #${segment.index} 全部 $maxRetries 次重试失败: ${lastException?.message}")
        // 极端情况下 lastException 仍为空（例如异常类型不匹配）时给出兜底信息
        return Result.failure(lastException ?: Exception("下载失败"))
    }
}