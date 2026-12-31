package com.catcatch.data.local

import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey

/**
 * DataStore 配置键与默认值定义
 *
 * 应用的全部用户可配置项都以键值对形式保存在 Preferences DataStore 中。
 * 该对象集中声明所有键与默认值，避免各处硬编码字符串键造成不一致。
 * 命名约定：键名使用小写下划线风格，与设置项语义一一对应。
 */
object AppPreferences {
    /** 下载目录的展示路径（DIRECT 模式下用于拼装文件路径） */
    val DOWNLOAD_DIR = stringPreferencesKey("download_dir")
    /** SAF 模式下用户通过系统目录选择器授权的 content URI 树地址 */
    val DOWNLOAD_DIR_URI = stringPreferencesKey("download_dir_uri")
    /** 是否使用系统目录选择器（SAF）保存文件；false 则直接写物理路径 */
    val USE_DIR_PICKER = booleanPreferencesKey("use_dir_picker")
    /** 最大并发任务数：同时下载的任务上限 */
    val MAX_CONCURRENT_TASKS = intPreferencesKey("max_concurrent_tasks")
    /** 单任务内最大并发分片数：每个任务同时拉取的分片上限 */
    val MAX_CONCURRENT_SEGMENTS = intPreferencesKey("max_concurrent_segments")
    /** 主题模式：0=跟随系统, 1=浅色, 2=深色 */
    val DARK_MODE = intPreferencesKey("dark_mode")  // 0=跟随系统, 1=浅色, 2=深色
    /** 转码方案：0=自动, 1=FFmpeg-kit, 2=系统原生 */
    val TRANSCODE_MODE = intPreferencesKey("transcode_mode")  // 0=自动, 1=FFmpeg-kit, 2=系统原生
    /** 静默模式开关：开启后从浏览器嗅探到的视频直接入队下载，不再弹出确认表单 */
    val SILENT_MODE = booleanPreferencesKey("silent_mode")  // 静默添加模式
    /** 浏览器标签页持久化数据（JSON 序列化后的标签列表） */
    val BROWSER_TABS = stringPreferencesKey("browser_tabs")  // 浏览器标签页 JSON
    /** SSL 严格模式开关：关闭时忽略证书错误，便于访问自签名站点 */
    val BROWSER_SSL_STRICT = booleanPreferencesKey("browser_ssl_strict")  // SSL 严格模式
    /** 最短视频时长过滤（秒）：嗅探结果中时长小于该值的视频不展示 */
    val MIN_VIDEO_DURATION = intPreferencesKey("min_video_duration")  // 最短视频时长过滤（秒）
    /** 广告拦截开关 */
    val AD_BLOCK_ENABLED = booleanPreferencesKey("ad_block_enabled")  // 广告拦截开关
    /** 嗅探超时（秒）：页面加载后等待视频请求出现的最长时间 */
    val SNIFF_TIMEOUT = intPreferencesKey("sniff_timeout")  // 嗅探超时（秒）
    /** 是否使用页面标题作为输出文件名 */
    val NAME_BY_PAGE_TITLE = booleanPreferencesKey("name_by_page_title")  // 是否按页面标题命名文件
    /** 全局裁剪秒数：转码时统一裁掉视频开头的秒数 */
    val TRIM_START_SECONDS = intPreferencesKey("trim_start_seconds")  // 转码时裁掉视频开头的秒数
    /** 删除任务时是否同时物理删除磁盘文件 */
    val DELETE_FILE_ON_REMOVE = booleanPreferencesKey("delete_file_on_remove")  // 删除任务时是否同时物理删除磁盘文件
    // 是否在下载目录创建 .nomedia 文件（创建后视频不会被相册/媒体库扫描收录）
    val CREATE_NOMEDIA = booleanPreferencesKey("create_nomedia")
    // 是否在每次页面加载前清空上一次的嗅探结果（勾选后每次新页面开始加载时清空，不勾选则保留历史结果）
    val CLEAR_SNIFF_ON_PAGE_LOAD = booleanPreferencesKey("clear_sniff_on_page_load")

    // ==================== 默认值 ====================

    /** 默认下载目录：外部存储 Download/CatCatch */
    const val DEFAULT_DOWNLOAD_DIR = "/storage/emulated/0/Download/CatCatch"
    /** 默认启用系统目录选择器（SAF），兼容 Android 10+ 的分区存储限制 */
    const val DEFAULT_USE_DIR_PICKER = true
    /** 默认同时下载 3 个任务 */
    const val DEFAULT_MAX_CONCURRENT_TASKS = 3
    /** 默认单任务内并发 8 个分片 */
    const val DEFAULT_MAX_CONCURRENT_SEGMENTS = 8
    // 默认使用深色主题（用户明确要求默认黑色风格，浅色风格仍可在设置中切换）
    const val DEFAULT_DARK_MODE = 2
    /** 默认转码方案为 FFmpeg-kit（兼容性与稳定性最好） */
    const val DEFAULT_TRANSCODE_MODE = 1
    /** 默认关闭静默添加，保留用户确认环节 */
    const val DEFAULT_SILENT_MODE = false
    const val DEFAULT_BROWSER_SSL_STRICT = false  // 默认忽略证书错误
    const val DEFAULT_MIN_VIDEO_DURATION = 60  // 默认最短视频时长（秒）
    const val DEFAULT_AD_BLOCK_ENABLED = true  // 默认开启广告拦截
    const val DEFAULT_SNIFF_TIMEOUT = 30  // 默认嗅探超时（秒）
    const val DEFAULT_NAME_BY_PAGE_TITLE = true  // 默认按页面标题命名（更友好）
    const val DEFAULT_TRIM_START_SECONDS = 0  // 默认不裁剪（保留完整视频）
    // 默认开启：删除任务时同时从磁盘物理删除视频文件（用户明确要求删除要真实落地）
    const val DEFAULT_DELETE_FILE_ON_REMOVE = true
    // 默认关闭：不创建 .nomedia 文件，视频仍可被相册/媒体库正常收录
    const val DEFAULT_CREATE_NOMEDIA = false
    // 默认关闭：保持现有行为，页面加载时不主动清空上一次的嗅探结果
    const val DEFAULT_CLEAR_SNIFF_ON_PAGE_LOAD = false
}