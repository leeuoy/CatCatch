package com.catcatch.util

import android.content.Context
import android.util.Log
import java.io.File

/**
 * 缓存管理器
 * 清理下载临时文件、转码临时文件、应用缓存
 */
object CacheManager {

    private const val TAG = "CacheManager"

    /**
     * 计算总缓存大小（字节）
     */
    fun getCacheSize(context: Context): Long {
        return getBrowserCacheSize(context) +
            getDownloadCacheSize(context) +
            getAppCacheSize(context)
    }

    /**
     * 浏览器缓存大小
     */
    fun getBrowserCacheSize(context: Context): Long {
        val cacheDir = context.cacheDir ?: return 0L
        var size = 0L
        cacheDir.listFiles()?.forEach { item ->
            if (item.name != "downloads") {
                size += if (item.isDirectory) dirSize(item) else item.length()
            }
        }
        return size
    }

    /**
     * 下载缓存大小（转码临时 + 下载临时）
     */
    fun getDownloadCacheSize(context: Context): Long {
        var size = 0L
        size += dirSize(context.getExternalFilesDir("transcode"))
        size += dirSize(File(context.cacheDir, "downloads"))
        return size
    }

    /**
     * APP 缓存大小（目前无额外缓存源）
     */
    fun getAppCacheSize(context: Context): Long {
        return 0L
    }

    /**
     * 格式化缓存大小
     */
    fun formatSize(bytes: Long): String = when {
        bytes < 1024 -> "${bytes}B"
        bytes < 1024 * 1024 -> "${bytes / 1024}KB"
        bytes < 1024 * 1024 * 1024 -> String.format("%.1fMB", bytes / (1024.0 * 1024.0))
        else -> String.format("%.2fGB", bytes / (1024.0 * 1024.0 * 1024.0))
    }

    /**
     * 清除所有缓存
     * @return 清除的字节数
     */
    fun clearCache(context: Context): Long {
        var cleared = 0L
        cleared += clearBrowserCache(context)
        cleared += clearDownloadCache(context)
        Log.i(TAG, "全部缓存清理完成: ${formatSize(cleared)}")
        return cleared
    }

    /**
     * 清除浏览器缓存
     */
    fun clearBrowserCache(context: Context): Long {
        val cacheDir = context.cacheDir ?: return 0L
        var cleared = 0L
        cacheDir.listFiles()?.forEach { item ->
            if (item.name != "downloads") {
                cleared += if (item.isDirectory) {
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
     */
    fun clearDownloadCache(context: Context): Long {
        var cleared = 0L
        cleared += deleteDir(context.getExternalFilesDir("transcode"))
        cleared += deleteDir(File(context.cacheDir, "downloads"))
        Log.i(TAG, "下载缓存清理完成: ${formatSize(cleared)}")
        return cleared
    }

    /**
     * 清除 APP 缓存
     */
    fun clearAppCache(context: Context): Long {
        return 0L
    }

    /**
     * 计算目录大小
     */
    private fun dirSize(dir: File?): Long {
        if (dir == null || !dir.exists()) return 0L
        if (dir.isFile) return dir.length()
        var size = 0L
        dir.listFiles()?.forEach {
            size += if (it.isDirectory) dirSize(it) else it.length()
        }
        return size
    }

    /**
     * 删除目录内所有文件（保留目录本身）
     */
    private fun deleteDirContents(dir: File?): Long {
        if (dir == null || !dir.exists()) return 0L
        var deleted = 0L
        dir.listFiles()?.forEach {
            deleted += if (it.isDirectory) {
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
     * 删除整个目录
     */
    private fun deleteDir(dir: File?): Long {
        if (dir == null || !dir.exists()) return 0L
        val size = dirSize(dir)
        dir.deleteRecursively()
        return size
    }
}
