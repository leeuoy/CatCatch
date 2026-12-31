package com.catcatch.util

import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.content.FileProvider
import com.catcatch.CatCatchApp
import com.catcatch.R
import com.catcatch.ui.MainActivity
import java.io.File

/**
 * 通知工具类（全局单例）
 *
 * 职责：集中构造本应用的两类系统通知，保证通知渠道、图标与点击行为在全应用内一致。
 *
 * 通知类型：
 * 1. 「下载完成」通知：任务转码/保存结束后弹出，点击可直达视频文件（DIRECT 模式）
 *    或跳回应用（SAF 模式，因为 content URI 无法直接拼出可播放的 Intent）；
 * 2. 「前台服务」通知：下载服务运行期间的常驻通知，展示整体进度，点击回到应用主界面。
 *
 * 设计要点：
 * - 前台服务通知必须 `setOngoing(true)`：这是 Android 前台服务的硬性要求，
 *   同时避免用户误滑掉通知导致服务被系统判定为「用户主动结束」；
 * - 完成通知的点击意图全部使用 `FLAG_IMMUTABLE`：Android 12+ 强制要求显式可变性声明；
 * - 所有 PendingIntent 都用 `FLAG_UPDATE_CURRENT`：避免相同 requestCode 复用时
 *   携带的 Intent 数据仍是旧值；
 * - 完成通知的跳转构造过程整体包在 try/catch：FileProvider 配置异常、
 *   路径不在授权范围内等情况都会抛异常，此时必须优雅降级为「打开应用」，
 *   绝不能因为通知构造失败而影响下载任务的收尾流程。
 */
object NotificationUtil {

    /** 下载完成通知的固定 ID：同一 ID 会覆盖旧通知，避免通知栏堆积 */
    private const val COMPLETE_NOTIFICATION_ID = 1002

    /**
     * 显示下载完成通知
     *
     * 点击行为分三种情况：
     * 1. 文件存在且为物理路径 → 通过 FileProvider 生成 content URI，直接调起系统播放器；
     * 2. 文件不存在（SAF 模式，savedPath 是 content URI 而非物理路径）→ 跳回应用；
     * 3. 构造过程中出现任何异常（FileProvider 未授权该路径等）→ 同样跳回应用。
     *
     * @param context 上下文
     * @param fileName 文件名，用于通知正文展示
     * @param filePath 文件路径或 content URI 字符串，用于判断能否直接打开文件
     */
    fun showDownloadComplete(
        context: Context,
        fileName: String,
        filePath: String
    ) {
        // 获取系统通知服务，用于最终发送通知
        val notificationManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        // 尝试创建「直接打开视频文件」的 PendingIntent；任何异常都降级为「打开应用」
        val pendingIntent = try {
            val file = File(filePath)
            // 只有物理路径存在时才能用 FileProvider 生成可分享的 URI
            if (file.exists()) {
                // authority 必须与 AndroidManifest 中 FileProvider 的声明完全一致
                val uri = FileProvider.getUriForFile(
                    context,
                    "${context.packageName}.fileprovider",
                    file
                )
                val intent = Intent(Intent.ACTION_VIEW).apply {
                    // 指定视频类型，让系统弹出可播放的应用选择列表
                    setDataAndType(uri, "video/*")
                    // NEW_TASK：从通知启动必须带此标志；GRANT_READ_URI_PERMISSION：授予播放器读取权限
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION
                }
                PendingIntent.getActivity(
                    context, 0, intent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
            } else {
                // 文件不存在（使用 SAF 的情况，savedPath 是 content URI），打开应用
                createAppPendingIntent(context)
            }
        } catch (e: Exception) {
            // 出错时打开应用（例如路径不在 FileProvider 授权范围内）
            createAppPendingIntent(context)
        }

        val notification = NotificationCompat.Builder(context, CatCatchApp.DOWNLOAD_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_check)
            .setContentTitle("下载完成")
            // 正文同时展示文件名与路径，方便用户知道文件落在哪里
            .setContentText("$fileName - $filePath")
            // 点击后自动消失，避免通知栏堆积历史完成记录
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .build()

        notificationManager.notify(COMPLETE_NOTIFICATION_ID, notification)
    }

    /**
     * 创建「打开应用主界面」的 PendingIntent
     *
     * 用于完成通知的降级跳转，也用于前台服务通知的点击行为。
     * `CLEAR_TASK` 会清空任务栈后重建，确保用户点通知时总是回到应用首页，
     * 而不是停留在之前浏览的深层页面。
     *
     * @param context 上下文
     * @return 指向 MainActivity 的 PendingIntent
     */
    private fun createAppPendingIntent(context: Context): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
        }
        return PendingIntent.getActivity(
            context, 0, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    /**
     * 创建前台服务通知
     *
     * 该通知由 DownloadService 在 startForeground 时传入，并随进度变化反复调用 notify 更新。
     *
     * 关键点：
     * - `setOngoing(true)`：前台服务通知不可被用户滑动清除，防止服务被误杀；
     * - `PRIORITY_LOW`：前台服务是「持续后台工作」类通知，降低打扰优先级，
     *   避免每次进度刷新都触发声音或横幅；
     * - 通知 ID 由调用方（DownloadService）管理，本方法只负责构造内容。
     *
     * @param context 上下文
     * @param title 通知标题（通常为「正在下载 N 个任务」之类的汇总文案）
     * @param message 通知正文（通常为当前任务的进度描述）
     * @return 构造好的 Notification，由调用方传给 startForeground / notify
     */
    fun createForegroundNotification(
        context: Context,
        title: String,
        message: String
    ): android.app.Notification {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
        }
        val pendingIntent = PendingIntent.getActivity(
            context, 0, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(context, CatCatchApp.DOWNLOAD_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_download)
            .setContentTitle(title)
            .setContentText(message)
            // 常驻通知：前台服务的硬性要求，同时防止用户误清除
            .setOngoing(true)
            .setContentIntent(pendingIntent)
            // 低优先级：持续后台任务的进度刷新不应打扰用户
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
    }
}