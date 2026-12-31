package com.catcatch.data.repository

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import com.catcatch.data.local.AppPreferences
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/**
 * 配置持久化仓库
 */
class SettingsRepository(
    private val dataStore: DataStore<Preferences>
) {
    val downloadDir: Flow<String> = dataStore.data.map {
        it[AppPreferences.DOWNLOAD_DIR] ?: AppPreferences.DEFAULT_DOWNLOAD_DIR
    }

    val downloadDirUri: Flow<String?> = dataStore.data.map {
        it[AppPreferences.DOWNLOAD_DIR_URI]
    }

    val useDirPicker: Flow<Boolean> = dataStore.data.map {
        it[AppPreferences.USE_DIR_PICKER] ?: AppPreferences.DEFAULT_USE_DIR_PICKER
    }

    val maxConcurrentTasks: Flow<Int> = dataStore.data.map {
        it[AppPreferences.MAX_CONCURRENT_TASKS] ?: AppPreferences.DEFAULT_MAX_CONCURRENT_TASKS
    }

    val maxConcurrentSegments: Flow<Int> = dataStore.data.map {
        it[AppPreferences.MAX_CONCURRENT_SEGMENTS] ?: AppPreferences.DEFAULT_MAX_CONCURRENT_SEGMENTS
    }

    val darkMode: Flow<Int> = dataStore.data.map {
        it[AppPreferences.DARK_MODE] ?: AppPreferences.DEFAULT_DARK_MODE
    }

    val transcodeMode: Flow<Int> = dataStore.data.map {
        it[AppPreferences.TRANSCODE_MODE] ?: AppPreferences.DEFAULT_TRANSCODE_MODE
    }

    val silentMode: Flow<Boolean> = dataStore.data.map {
        it[AppPreferences.SILENT_MODE] ?: AppPreferences.DEFAULT_SILENT_MODE
    }

    val browserTabs: Flow<String?> = dataStore.data.map {
        it[AppPreferences.BROWSER_TABS]
    }

    val browserSslStrict: Flow<Boolean> = dataStore.data.map {
        it[AppPreferences.BROWSER_SSL_STRICT] ?: AppPreferences.DEFAULT_BROWSER_SSL_STRICT
    }

    val minVideoDuration: Flow<Int> = dataStore.data.map {
        it[AppPreferences.MIN_VIDEO_DURATION] ?: AppPreferences.DEFAULT_MIN_VIDEO_DURATION
    }

    val adBlockEnabled: Flow<Boolean> = dataStore.data.map {
        it[AppPreferences.AD_BLOCK_ENABLED] ?: AppPreferences.DEFAULT_AD_BLOCK_ENABLED
    }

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

    suspend fun setDownloadDir(value: String) {
        dataStore.edit { it[AppPreferences.DOWNLOAD_DIR] = value }
    }

    suspend fun setDownloadDirUri(value: String?) {
        dataStore.edit {
            if (value != null) {
                it[AppPreferences.DOWNLOAD_DIR_URI] = value
            } else {
                it.remove(AppPreferences.DOWNLOAD_DIR_URI)
            }
        }
    }

    suspend fun setUseDirPicker(value: Boolean) {
        dataStore.edit { it[AppPreferences.USE_DIR_PICKER] = value }
    }

    suspend fun setMaxConcurrentTasks(value: Int) {
        dataStore.edit { it[AppPreferences.MAX_CONCURRENT_TASKS] = value }
    }

    suspend fun setMaxConcurrentSegments(value: Int) {
        dataStore.edit { it[AppPreferences.MAX_CONCURRENT_SEGMENTS] = value }
    }

    suspend fun setDarkMode(value: Int) {
        dataStore.edit { it[AppPreferences.DARK_MODE] = value }
    }

    suspend fun setTranscodeMode(value: Int) {
        dataStore.edit { it[AppPreferences.TRANSCODE_MODE] = value }
    }

    suspend fun setSilentMode(value: Boolean) {
        dataStore.edit { it[AppPreferences.SILENT_MODE] = value }
    }

    suspend fun setBrowserTabs(value: String?) {
        dataStore.edit {
            if (value != null) {
                it[AppPreferences.BROWSER_TABS] = value
            } else {
                it.remove(AppPreferences.BROWSER_TABS)
            }
        }
    }

    suspend fun setBrowserSslStrict(value: Boolean) {
        dataStore.edit { it[AppPreferences.BROWSER_SSL_STRICT] = value }
    }

    suspend fun setMinVideoDuration(value: Int) {
        dataStore.edit { it[AppPreferences.MIN_VIDEO_DURATION] = value }
    }

    suspend fun setAdBlockEnabled(value: Boolean) {
        dataStore.edit { it[AppPreferences.AD_BLOCK_ENABLED] = value }
    }

    suspend fun setSniffTimeout(value: Int) {
        dataStore.edit { it[AppPreferences.SNIFF_TIMEOUT] = value }
    }

    /**
     * 设置是否按页面标题命名下载文件
     */
    suspend fun setNameByPageTitle(value: Boolean) {
        dataStore.edit { it[AppPreferences.NAME_BY_PAGE_TITLE] = value }
    }

    /**
     * 设置转码时裁掉视频开头的秒数（0 表示不裁剪）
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