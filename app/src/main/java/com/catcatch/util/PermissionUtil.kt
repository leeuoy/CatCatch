package com.catcatch.util

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat

/**
 * 权限工具类（全局单例）
 *
 * 职责：统一封装运行时权限的「检查」与「按版本裁剪请求列表」逻辑，
 * 避免各页面各自判断 Build.VERSION.SDK_INT 造成版本适配遗漏。
 *
 * 本应用的权限模型说明：
 * - 通知权限（POST_NOTIFICATIONS）：仅 Android 13（API 33，Tiramisu）及以上需要动态申请，
 *   更低版本的通知权限在安装时即隐式授予，无需申请；
 * - 存储权限：本应用不走「申请存储权限 + 物理路径写入」的传统方案，
 *   而是通过 SAF（目录选择器）获取用户授权的目录树，因此不需要在清单中申请
 *   READ/WRITE_EXTERNAL_STORAGE；这是 Android 10+ 分区存储下最稳妥的做法。
 *
 * 设计要点：所有方法都只做「只读检查」，不发起请求——
 * 真正的权限请求必须由 Activity/Fragment 通过 ActivityResultContracts 发起，
 * 工具类若自行请求会丢失宿主生命周期，无法正确处理回调。
 */
object PermissionUtil {

    /**
     * 检查单个权限是否已授予
     *
     * @param context 上下文
     * @param permission 权限常量字符串（如 Manifest.permission.POST_NOTIFICATIONS）
     * @return true 表示已授予
     */
    fun hasPermission(context: Context, permission: String): Boolean {
        return ContextCompat.checkSelfPermission(
            context, permission
        ) == PackageManager.PERMISSION_GRANTED
    }

    /**
     * 获取未授予的权限列表
     *
     * 用于在发起权限请求前先过滤掉已授予项，避免重复弹窗打扰用户。
     *
     * @param context 上下文
     * @param permissions 待检查的权限列表
     * @return 其中尚未授予的权限（已全部授予时返回空列表）
     */
    fun getDeniedPermissions(context: Context, permissions: List<String>): List<String> {
        return permissions.filterNot { hasPermission(context, it) }
    }

    /**
     * 检查通知权限是否可用
     *
     * Android 13 及以上需要检查 POST_NOTIFICATIONS 运行时权限；
     * 更低版本直接返回 true（通知能力在安装时已隐式授予）。
     *
     * 注意：本方法仅判断「权限是否授予」，不代表通知渠道已开启——
     * 用户仍可能在系统设置中单独关闭本应用的通知渠道，那属于业务侧无法感知的状态。
     *
     * @param context 上下文
     * @return true 表示可以发送通知
     */
    fun hasNotificationPermission(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            hasPermission(context, Manifest.permission.POST_NOTIFICATIONS)
        } else {
            true
        }
    }

    /**
     * 获取当前系统版本下需要动态申请的权限列表
     *
     * 目前只有 Android 13+ 的 POST_NOTIFICATIONS 需要动态申请：
     * 下载服务依赖前台服务通知，没有该权限时前台服务会启动失败或通知不展示。
     *
     * @return 需要请求的权限列表（当前版本无需申请时返回空列表）
     */
    fun getRequiredPermissions(): List<String> {
        val permissions = mutableListOf<String>()

        // Android 13（API 33）起通知权限变为运行时权限，必须动态申请
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            permissions.add(Manifest.permission.POST_NOTIFICATIONS)
        }

        return permissions
    }
}