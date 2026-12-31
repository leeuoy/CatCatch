package com.catcatch.util

import android.content.Context
import android.util.Log
import java.io.File

/**
 * 缓存管理器（全局单例工具类）
 *
 * 职责：统一统计与清理本应用产生的各类缓存，避免缓存无限制增长占用用户存储空间。
 *
 * 本应用涉及的缓存来源共三类：
 * 1. 浏览器缓存：`context.cacheDir` 下除 `downloads` 以外的内容
 *    （WebView 的 HTTP 缓存、图片缓存、缩略图、临时解压文件等）；
 * 2. 下载缓存：`getExternalFilesDir("transcode")` 下的分片/合并/转码中间文件，
 *    以及 `cacheDir/downloads` 下的兜底下载目录；
 * 3. APP 缓存：预留分类（当前无额外缓存源），便于后续新增缓存类型时无需改动调用方。
 *
 * 设计要点：
 * - 所有方法都是无状态的纯工具方法，直接以 Context 入参，不持有引用，避免内存泄漏；
 * - 统计与清理严格分离：统计只读、清理只删，便于 UI 先展示体积再让用户确认；
 * - `downloads` 目录被特意排除在「浏览器缓存」之外，由「下载缓存」单独负责，
 *   这样清理浏览器缓存不会误删用户正在进行的下载任务分片。
 */
object CacheManager {

    /** 日志标签：统一过滤缓存相关日志 */
    private const val TAG = "CacheManager"

    /** 下载临时目录的目录名（位于 cacheDir 下，SAF 模式不可用时的兜底位置） */
    private const val DOWNLOAD_DIR_NAME = "downloads"

    /** 转码临时目录的目录名（位于应用专属外部目录下） */
    private const val TRANSCODE_DIR_NAME = "transcode"

    /**
     * 计算总缓存大小（字节）
     *
     * 汇总三个分类的体积，用于设置页「清理缓存」条目右侧展示的总占用。
     *
     * @param context 上下文，用于定位各类缓存目录
     * @return 总缓存体积（字节）
     */
    fun getCacheSize(context: Context): Long {
        // 三类缓存体积相加：浏览器缓存 + 下载缓存 + APP 缓存
        return getBrowserCacheSize(context) +
            getDownloadCacheSize(context) +
            getAppCacheSize(context)
    }

    /**
     * 统计浏览器缓存大小
     *
     * 统计范围是 `cacheDir` 下除 `downloads` 以外的所有条目：
     * 排除 `downloads` 是为了让下载任务的分片不会被计入「浏览器缓存」，
     * 从而避免用户清理浏览器缓存时意外中断正在进行的下载。
     *
     * @param context 上下文
     * @return 浏览器缓存体积（字节）
     */
    fun getBrowserCacheSize(context: Context): Long {
        val cacheDir = context.cacheDir ?: return 0L
        var size = 0L
        cacheDir.listFiles()?.forEach { item ->
            // 跳过下载目录：它属于「下载缓存」分类，由 getDownloadCacheSize 统计
            if (item.name != DOWNLOAD_DIR_NAME) {
                // 目录需要递归求和，普通文件直接取长度
                size += if (item.isDirectory) dirSize(item) else item.length()
            }
        }
        return size
    }

    /**
     * 统计下载缓存大小
     *
     * 覆盖两个位置：
     * - 应用专属外部目录下的 `transcode`：存放 HLS 分片、合并后的 TS、转码产物；
     * - 内部缓存目录下的 `downloads`：外部目录不可用时的兜底下载位置。
     *
     * @param context 上下文
     * @return 下载缓存体积（字节）
     */
    fun getDownloadCacheSize(context: Context): Long {
        var size = 0L
        // 转码/分片临时目录（外部专属目录，容量大，通常是占用最多的一处）
        size += dirSize(context.getExternalFilesDir(TRANSCODE_DIR_NAME))
        // 兜底下载目录（内部缓存，仅外部目录不可用时才会用到）
        size += dirSize(File(context.cacheDir, DOWNLOAD_DIR_NAME))
        return size
    }

    /**
     * 统计 APP 缓存大小
     *
     * 预留分类：当前没有独立于上面两类之外的缓存来源，因此恒为 0。
     * 保留该入口是为了让「总缓存 = 浏览器 + 下载 + APP」的公式保持稳定，
     * 后续新增缓存类型时只需实现本方法，无需改动调用方与 UI。
     *
     * @param context 上下文
     * @return APP 缓存体积（字节），当前恒为 0
     */
    fun getAppCacheSize(context: Context): Long {
        return 0L
    }

    /**
     * 格式化缓存大小为人类可读字符串
     *
     * 采用逐级降档策略：B → KB → MB → GB，只在 MB/GB 级别保留小数，
     * 避免出现「1024KB」这类不直观的展示。
     *
     * @param bytes 字节数
     * @return 形如 "512B" / "128KB" / "12.3MB" / "1.25GB" 的字符串
     */
    fun formatSize(bytes: Long): String = when {
        // 小于 1KB：直接展示字节数
        bytes < 1024 -> "${bytes}B"
        // 小于 1MB：取整到 KB
        bytes < 1024 * 1024 -> "${bytes / 1024}KB"
        // 小于 1GB：保留 1 位小数的 MB
        bytes < 1024 * 1024 * 1024 -> String.format("%.1fMB", bytes / (1024.0 * 1024.0))
        // 1GB 及以上：保留 2 位小数的 GB
        else -> String.format("%.2fGB", bytes / (1024.0 * 1024.0 * 1024.0))
    }

    /**
     * 清除所有缓存
     *
     * 依次清理浏览器缓存与下载缓存，并汇总实际释放的体积用于提示用户。
     * APP 缓存分类目前为空实现，因此不参与清理。
     *
     * @param context 上下文
     * @return 实际清除的字节数
     */
    fun clearCache(context: Context): Long {
        var cleared = 0L
        // 清理浏览器缓存（保留 downloads 目录）
        cleared += clearBrowserCache(context)
        // 清理下载/转码临时文件
        cleared += clearDownloadCache(context)
        Log.i(TAG, "全部缓存清理完成: ${formatSize(cleared)}")
        return cleared
    }

    /**
     * 清除浏览器缓存
     *
     * 删除 `cacheDir` 下除 `downloads` 以外的所有条目，目录整体删除、文件直接删除。
     * 注意：清理时无法保证应用内其他模块没有正在写入缓存文件，
     * 因此清理本身不抛异常，删除失败的条目会被静默跳过（返回体积仅统计成功释放部分）。
     *
     * @param context 上下文
     * @return 实际清除的字节数
     */
    fun clearBrowserCache(context: Context): Long {
        val cacheDir = context.cacheDir ?: return 0L
        var cleared = 0L
        cacheDir.listFiles()?.forEach { item ->
            // 与统计逻辑保持一致：排除 downloads 目录，避免误删下载分片
            if (item.name != DOWNLOAD_DIR_NAME) {
                cleared += if (item.isDirectory) {
                    // 先统计体积再删除，保证返回值反映真实释放量
                    val s = dirSize(item)
                    item.deleteRecursively()
                    s
                } else {
                    val s = item.length()
                    item.delete()
                    s
                }
            }
        }
        Log.i(TAG, "浏览器缓存清理完成: ${formatSize(cleared)}")
        return cleared
    }

    /**
     * 清除下载缓存
     *
     * 删除转码临时目录与兜底下载目录的「整个目录」：
     * 这些目录下只有中间产物（分片、合并 TS、转码临时文件），删掉不会影响已保存的成品视频
     * （成品已复制到用户目录或 SAF 目录树，与这些临时目录无关）。
     *
     * @param context 上下文
     * @return 实际清除的字节数
     */
    fun clearDownloadCache(context: Context): Long {
        var cleared = 0L
        // 删除外部专属目录下的转码/分片临时目录
        cleared += deleteDir(context.getExternalFilesDir(TRANSCODE_DIR_NAME))
        // 删除内部缓存下的兜底下载目录
        cleared += deleteDir(File(context.cacheDir, DOWNLOAD_DIR_NAME))
        Log.i(TAG, "下载缓存清理完成: ${formatSize(cleared)}")
        return cleared
    }

    /**
     * 清除 APP 缓存
     *
     * 预留分类的空实现：与 getAppCacheSize 对应，当前无内容可清理。
     *
     * @param context 上下文
     * @return 实际清除的字节数，当前恒为 0
     */
    fun clearAppCache(context: Context): Long {
        return 0L
    }

    /**
     * 递归计算目录（或单个文件）的总大小
     *
     * @param dir 目标目录或文件；为 null 或不存在时返回 0
     * @return 总字节数
     */
    private fun dirSize(dir: File?): Long {
        // 空引用或路径不存在：没有内容可统计
        if (dir == null || !dir.exists()) return 0L
        // 传入的是普通文件：直接返回其长度
        if (dir.isFile) return dir.length()
        var size = 0L
        dir.listFiles()?.forEach {
            // 子目录递归累加，普通文件取长度
            size += if (it.isDirectory) dirSize(it) else it.length()
        }
        return size
    }

    /**
     * 删除目录内的所有内容，但保留目录本身
     *
     * 与 [deleteDir] 的区别：这里只清空内容、目录结构保留，
     * 适合「需要继续使用该目录」的场景（例如后续还要往里写新的分片）。
     *
     * @param dir 目标目录
     * @return 实际删除的字节数
     */
    private fun deleteDirContents(dir: File?): Long {
        // 空引用或路径不存在：无需清理
        if (dir == null || !dir.exists()) return 0L
        var deleted = 0L
        dir.listFiles()?.forEach {
            deleted += if (it.isDirectory) {
                // 子目录整体递归删除，删除前先统计体积
                val s = dirSize(it)
                it.deleteRecursively()
                s
            } else {
                val s = it.length()
                it.delete()
                s
            }
        }
        return deleted
    }

    /**
     * 删除整个目录（含目录自身）
     *
     * 适用于「一次性清理临时目录」的场景：清理后目录本身也被移除，
     * 下次需要时会由下载流程重新创建。
     *
     * @param dir 目标目录
     * @return 实际删除的字节数
     */
    private fun deleteDir(dir: File?): Long {
        // 空引用或路径不存在：无需清理
        if (dir == null || !dir.exists()) return 0L
        // 先统计体积（删除后就无法再统计了），再整体递归删除
        val size = dirSize(dir)
        dir.deleteRecursively()
        return size
    }
}