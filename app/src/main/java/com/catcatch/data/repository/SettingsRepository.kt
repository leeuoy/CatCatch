package com.catcatch.data.repository

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import com.catcatch.data.local.AppPreferences
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/**
 * 配置持久化仓库
 *
 * 封装 Preferences DataStore 的读写，向业务层暴露两类 API：
 * - 只读属性（Flow<T>）：每个配置项对应一个 Flow，订阅即可实时感知配置变化，
 *   读取时若键不存在则回退到 AppPreferences 中声明的默认值；
 * - 写入方法（setXxx，suspend）：以协程安全的方式修改单个键，DataStore 内部保证原子写入。
 *
 * 之所以全部以 Flow 暴露，是为了让界面（尤其是设置页与下载调度器）在用户修改配置后
 * 无需手动刷新即可自动响应最新取值。
 *
 * @param dataStore 由 DI 提供的 Preferences DataStore 实例
 */
class SettingsRepository(
    private val dataStore: DataStore<Preferences>
) {
    /**
     * 下载目录展示路径；未配置时回退到默认目录
     */
    val downloadDir: Flow<String> = dataStore.data.map {
        it[AppPreferences.DOWNLOAD_DIR] ?: AppPreferences.DEFAULT_DOWNLOAD_DIR
    }

    /**
     * SAF 授权的目录 URI；未授权时为 null（此时若启用 SAF 需引导用户重新授权）
     */
    val downloadDirUri: Flow<String?> = dataStore.data.map {
        it[AppPreferences.DOWNLOAD_DIR_URI]
    }

    /**
     * 是否使用系统目录选择器（SAF）保存文件
     */
    val useDirPicker: Flow<Boolean> = dataStore.data.map {
        it[AppPreferences.USE_DIR_PICKER] ?: AppPreferences.DEFAULT_USE_DIR_PICKER
    }

    /**
     * 最大并发任务数
     */
    val maxConcurrentTasks: Flow<Int> = dataStore.data.map {
        it[AppPreferences.MAX_CONCURRENT_TASKS] ?: AppPreferences.DEFAULT_MAX_CONCURRENT_TASKS
    }

    /**
     * 单任务内最大并发分片数
     */
    val maxConcurrentSegments: Flow<Int> = dataStore.data.map {
        it[AppPreferences.MAX_CONCURRENT_SEGMENTS] ?: AppPreferences.DEFAULT_MAX_CONCURRENT_SEGMENTS
    }

    /**
     * 主题模式：0=跟随系统，1=浅色，2=深色
     */
    val darkMode: Flow<Int> = dataStore.data.map {
        it[AppPreferences.DARK_MODE] ?: AppPreferences.DEFAULT_DARK_MODE
    }

    /**
     * 转码方案：0=自动，1=FFmpeg-kit，2=系统原生
     */
    val transcodeMode: Flow<Int> = dataStore.data.map {
        it[AppPreferences.TRANSCODE_MODE] ?: AppPreferences.DEFAULT_TRANSCODE_MODE
    }

    /**
     * 静默添加模式：开启后嗅探到的视频直接入队，不弹确认框
     */
    val silentMode: Flow<Boolean> = dataStore.data.map {
        it[AppPreferences.SILENT_MODE] ?: AppPreferences.DEFAULT_SILENT_MODE
    }

    /**
     * 浏览器标签页的持久化 JSON；未保存过时为 null
     */
    val browserTabs: Flow<String?> = dataStore.data.map {
        it[AppPreferences.BROWSER_TABS]
    }

    /**
     * SSL 严格模式：关闭时忽略证书错误
     */
    val browserSslStrict: Flow<Boolean> = dataStore.data.map {
        it[AppPreferences.BROWSER_SSL_STRICT] ?: AppPreferences.DEFAULT_BROWSER_SSL_STRICT
    }

    /**
     * 最短视频时长过滤（秒）
     */
    val minVideoDuration: Flow<Int> = dataStore.data.map {
        it[AppPreferences.MIN_VIDEO_DURATION] ?: AppPreferences.DEFAULT_MIN_VIDEO_DURATION
    }

    /**
     * 广告拦截开关
     */
    val adBlockEnabled: Flow<Boolean> = dataStore.data.map {
        it[AppPreferences.AD_BLOCK_ENABLED] ?: AppPreferences.DEFAULT_AD_BLOCK_ENABLED
    }

    /**
     * 嗅探超时（秒）
     */
    val sniffTimeout: Flow<Int> = dataStore.data.map {
        it[AppPreferences.SNIFF_TIMEOUT] ?: AppPreferences.DEFAULT_SNIFF_TIMEOUT
    }

    /**
     * 是否按页面标题命名下载文件（false 时回退到 M3U8 文件名）
     */
    val nameByPageTitle: Flow<Boolean> = dataStore.data.map {
        it[AppPreferences.NAME_BY_PAGE_TITLE] ?: AppPreferences.DEFAULT_NAME_BY_PAGE_TITLE
    }

    /**
     * 转码后裁掉视频开头的秒数（0 表示不裁剪）
     */
    val trimStartSeconds: Flow<Int> = dataStore.data.map {
        it[AppPreferences.TRIM_START_SECONDS] ?: AppPreferences.DEFAULT_TRIM_START_SECONDS
    }

    /**
     * 删除任务时是否同时从磁盘物理删除视频文件
     * true = 连文件一起删除；false = 仅移除列表记录，文件保留在下载目录
     */
    val deleteFileOnRemove: Flow<Boolean> = dataStore.data.map {
        it[AppPreferences.DELETE_FILE_ON_REMOVE] ?: AppPreferences.DEFAULT_DELETE_FILE_ON_REMOVE
    }

    /**
     * 是否在下载目录创建 .nomedia 文件
     * true = 创建 .nomedia，使该目录下的视频不被相册/媒体库扫描收录
     * false = 不创建，视频可正常出现在相册与媒体库
     */
    val createNoMedia: Flow<Boolean> = dataStore.data.map {
        it[AppPreferences.CREATE_NOMEDIA] ?: AppPreferences.DEFAULT_CREATE_NOMEDIA
    }

    /**
     * 是否在每次页面加载前清空上一次的嗅探结果
     * true = 每次页面开始加载时清空当前标签的嗅探列表（避免新旧结果混在一起）
     * false = 保持现有行为，页面加载不影响已嗅探到的结果
     */
    val clearSniffOnPageLoad: Flow<Boolean> = dataStore.data.map {
        it[AppPreferences.CLEAR_SNIFF_ON_PAGE_LOAD] ?: AppPreferences.DEFAULT_CLEAR_SNIFF_ON_PAGE_LOAD
    }

    /**
     * 写入下载目录展示路径
     * @param value 新的目录路径
     */
    suspend fun setDownloadDir(value: String) {
        dataStore.edit { it[AppPreferences.DOWNLOAD_DIR] = value }
    }

    /**
     * 写入 SAF 目录 URI
     * @param value 目录 URI；传 null 表示清除已保存的授权（下次需重新选择目录）
     */
    suspend fun setDownloadDirUri(value: String?) {
        dataStore.edit {
            if (value != null) {
                // 有值则写入
                it[AppPreferences.DOWNLOAD_DIR_URI] = value
            } else {
                // 无值则删除该键，表示未授权
                it.remove(AppPreferences.DOWNLOAD_DIR_URI)
            }
        }
    }

    /**
     * 设置是否使用系统目录选择器（SAF）
     * @param value true 表示使用 SAF 保存，false 表示使用物理路径
     */
    suspend fun setUseDirPicker(value: Boolean) {
        dataStore.edit { it[AppPreferences.USE_DIR_PICKER] = value }
    }

    /**
     * 设置最大并发任务数
     * @param value 同时下载的任务数量上限
     */
    suspend fun setMaxConcurrentTasks(value: Int) {
        dataStore.edit { it[AppPreferences.MAX_CONCURRENT_TASKS] = value }
    }

    /**
     * 设置单任务内最大并发分片数
     * @param value 每个任务同时拉取的分片数量上限
     */
    suspend fun setMaxConcurrentSegments(value: Int) {
        dataStore.edit { it[AppPreferences.MAX_CONCURRENT_SEGMENTS] = value }
    }

    /**
     * 设置主题模式
     * @param value 0=跟随系统，1=浅色，2=深色
     */
    suspend fun setDarkMode(value: Int) {
        dataStore.edit { it[AppPreferences.DARK_MODE] = value }
    }

    /**
     * 设置转码方案
     * @param value 0=自动，1=FFmpeg-kit，2=系统原生
     */
    suspend fun setTranscodeMode(value: Int) {
        dataStore.edit { it[AppPreferences.TRANSCODE_MODE] = value }
    }

    /**
     * 设置静默添加模式
     * @param value true 表示嗅探后直接下载，false 表示弹确认表单
     */
    suspend fun setSilentMode(value: Boolean) {
        dataStore.edit { it[AppPreferences.SILENT_MODE] = value }
    }

    /**
     * 保存浏览器标签页 JSON
     * @param value 序列化后的标签页数据；传 null 表示清空已保存的标签
     */
    suspend fun setBrowserTabs(value: String?) {
        dataStore.edit {
            if (value != null) {
                it[AppPreferences.BROWSER_TABS] = value
            } else {
                it.remove(AppPreferences.BROWSER_TABS)
            }
        }
    }

    /**
     * 设置 SSL 严格模式
     * @param value true 表示严格校验证书，false 表示忽略证书错误
     */
    suspend fun setBrowserSslStrict(value: Boolean) {
        dataStore.edit { it[AppPreferences.BROWSER_SSL_STRICT] = value }
    }

    /**
     * 设置最短视频时长过滤
     * @param value 过滤阈值（秒），短于该时长的视频不展示
     */
    suspend fun setMinVideoDuration(value: Int) {
        dataStore.edit { it[AppPreferences.MIN_VIDEO_DURATION] = value }
    }

    /**
     * 设置广告拦截开关
     * @param value true 表示启用广告拦截
     */
    suspend fun setAdBlockEnabled(value: Boolean) {
        dataStore.edit { it[AppPreferences.AD_BLOCK_ENABLED] = value }
    }

    /**
     * 设置嗅探超时
     * @param value 等待视频请求出现的最长秒数
     */
    suspend fun setSniffTimeout(value: Int) {
        dataStore.edit { it[AppPreferences.SNIFF_TIMEOUT] = value }
    }

    /**
     * 设置是否按页面标题命名下载文件
     * @param value true 表示用页面标题命名，false 表示回退到 M3U8 文件名
     */
    suspend fun setNameByPageTitle(value: Boolean) {
        dataStore.edit { it[AppPreferences.NAME_BY_PAGE_TITLE] = value }
    }

    /**
     * 设置转码时裁掉视频开头的秒数（0 表示不裁剪）
     * @param value 裁剪秒数
     */
    suspend fun setTrimStartSeconds(value: Int) {
        dataStore.edit { it[AppPreferences.TRIM_START_SECONDS] = value }
    }

    /**
     * 设置删除任务时是否同时物理删除磁盘文件
     * @param value true 表示删除任务时连文件一起删除，false 表示只移除列表记录
     */
    suspend fun setDeleteFileOnRemove(value: Boolean) {
        dataStore.edit { it[AppPreferences.DELETE_FILE_ON_REMOVE] = value }
    }

    /**
     * 设置是否在下载目录创建 .nomedia 文件
     * @param value true 表示创建 .nomedia（隐藏于相册/媒体库），false 表示不创建
     */
    suspend fun setCreateNoMedia(value: Boolean) {
        dataStore.edit { it[AppPreferences.CREATE_NOMEDIA] = value }
    }

    /**
     * 设置「页面加载前清空上一次嗅探结果」开关
     * @param value true 表示每次页面开始加载时清空嗅探列表，false 表示保留
     */
    suspend fun setClearSniffOnPageLoad(value: Boolean) {
        dataStore.edit { it[AppPreferences.CLEAR_SNIFF_ON_PAGE_LOAD] = value }
    }
}