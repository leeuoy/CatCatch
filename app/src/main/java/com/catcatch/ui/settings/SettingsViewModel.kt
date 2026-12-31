package com.catcatch.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import android.content.Context
import com.catcatch.data.local.AppPreferences
import com.catcatch.data.local.BookmarkDao
import com.catcatch.data.repository.SettingsRepository
import com.catcatch.util.CacheManager
import com.catcatch.util.NoMediaHelper
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * 设置页状态
 */
data class SettingsState(
    val downloadDir: String = AppPreferences.DEFAULT_DOWNLOAD_DIR,
    val downloadDirUri: String? = null,
    val useDirPicker: Boolean = AppPreferences.DEFAULT_USE_DIR_PICKER,
    val maxConcurrentTasks: Int = AppPreferences.DEFAULT_MAX_CONCURRENT_TASKS,
    val maxConcurrentSegments: Int = AppPreferences.DEFAULT_MAX_CONCURRENT_SEGMENTS,
    val darkMode: Int = AppPreferences.DEFAULT_DARK_MODE,
    val transcodeMode: Int = AppPreferences.DEFAULT_TRANSCODE_MODE,
    val silentMode: Boolean = AppPreferences.DEFAULT_SILENT_MODE,
    val sslStrictMode: Boolean = AppPreferences.DEFAULT_BROWSER_SSL_STRICT,
    val minVideoDuration: Int = AppPreferences.DEFAULT_MIN_VIDEO_DURATION,
    val adBlockEnabled: Boolean = AppPreferences.DEFAULT_AD_BLOCK_ENABLED,
    val sniffTimeout: Int = AppPreferences.DEFAULT_SNIFF_TIMEOUT,
    // 是否按页面标题命名下载文件（勾选后使用页面标题，否则使用 m3u8 文件名）
    val nameByPageTitle: Boolean = AppPreferences.DEFAULT_NAME_BY_PAGE_TITLE,
    // 转码时裁掉视频开头的秒数（0 表示不裁剪）
    val trimStartSeconds: Int = AppPreferences.DEFAULT_TRIM_START_SECONDS,
    // 删除任务时是否同时物理删除磁盘文件（默认开启，删除任务即删除文件）
    val deleteFileOnRemove: Boolean = AppPreferences.DEFAULT_DELETE_FILE_ON_REMOVE,
    // 是否在下载目录创建 .nomedia 文件（勾选后视频不会被相册/媒体库扫描收录）
    val createNoMedia: Boolean = AppPreferences.DEFAULT_CREATE_NOMEDIA,
    // 是否在每次页面加载前清空上一次的嗅探结果（勾选后每次新页面加载时清空列表）
    val clearSniffOnPageLoad: Boolean = AppPreferences.DEFAULT_CLEAR_SNIFF_ON_PAGE_LOAD,
    val cacheSize: Long = 0,
    val browserCacheSize: Long = 0,
    val downloadCacheSize: Long = 0,
    val appCacheSize: Long = 0
)

/**
 * 设置页事件
 */
sealed interface SettingsEvent {
    data class ShowMessage(val message: String) : SettingsEvent
}

/**
 * 设置页 ViewModel
 */
@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val settingsRepository: SettingsRepository,
    private val bookmarkDao: BookmarkDao,
    @ApplicationContext private val context: Context
) : ViewModel() {

    private val _state = MutableStateFlow(SettingsState())
    val state: StateFlow<SettingsState> = _state.asStateFlow()

    private val _event = MutableSharedFlow<SettingsEvent>(extraBufferCapacity = 1)
    val event: SharedFlow<SettingsEvent> = _event.asSharedFlow()

    init {
        loadCacheSize()
        viewModelScope.launch {
            combine(
                settingsRepository.downloadDir,
                settingsRepository.downloadDirUri,
                settingsRepository.useDirPicker,
                settingsRepository.maxConcurrentTasks,
                settingsRepository.maxConcurrentSegments
            ) { dir, uri, usePicker, maxTasks, maxSegments ->
                arrayOf(dir, uri, usePicker, maxTasks, maxSegments)
            }.combine(
                combine(
                    settingsRepository.darkMode,
                    settingsRepository.transcodeMode,
                    settingsRepository.silentMode,
                    settingsRepository.browserSslStrict,
                    settingsRepository.minVideoDuration
                ) { dark, transcode, silent, sslStrict, minDuration ->
                    arrayOf(dark, transcode, silent, sslStrict, minDuration)
                }
            ) { first, second ->
                arrayOf(*first, *second)
            }.combine(
                combine(
                    settingsRepository.adBlockEnabled,
                    settingsRepository.sniffTimeout,
                    settingsRepository.nameByPageTitle,
                    settingsRepository.trimStartSeconds,
                    settingsRepository.deleteFileOnRemove
                ) { adBlock, timeout, nameByTitle, trimSeconds, deleteFile ->
                    arrayOf(adBlock, timeout, nameByTitle, trimSeconds, deleteFile)
                }.combine(
                    settingsRepository.createNoMedia
                ) { third, createNoMedia ->
                    // 把 .nomedia 开关追加到第三组末尾，统一交给最终合并处理
                    arrayOf(*third, createNoMedia)
                }.combine(
                    // 追加「页面加载前清空嗅探结果」开关，避免继续嵌套 combine 造成层级过深
                    settingsRepository.clearSniffOnPageLoad
                ) { thirdGroup, clearSniff ->
                    // 把新增开关追加到末尾，最终合并时按索引取值
                    arrayOf(*thirdGroup, clearSniff)
                }
            ) { firstTwo, third ->
                SettingsState(
                    downloadDir = firstTwo[0] as String,
                    downloadDirUri = firstTwo[1] as String?,
                    useDirPicker = firstTwo[2] as Boolean,
                    maxConcurrentTasks = firstTwo[3] as Int,
                    maxConcurrentSegments = firstTwo[4] as Int,
                    darkMode = firstTwo[5] as Int,
                    transcodeMode = firstTwo[6] as Int,
                    silentMode = firstTwo[7] as Boolean,
                    sslStrictMode = firstTwo[8] as Boolean,
                    minVideoDuration = firstTwo[9] as Int,
                    adBlockEnabled = third[0] as Boolean,
                    sniffTimeout = third[1] as Int,
                    nameByPageTitle = third[2] as Boolean,
                    trimStartSeconds = third[3] as Int,
                    // 删除任务时是否物理删除文件
                    deleteFileOnRemove = third[4] as Boolean,
                    // 是否在下载目录创建 .nomedia 文件
                    createNoMedia = third[5] as Boolean,
                    // 是否在每次页面加载前清空上一次嗅探结果
                    clearSniffOnPageLoad = third[6] as Boolean
                )
            }.collect { newState ->
                _state.update { it.copy(
                    downloadDir = newState.downloadDir,
                    downloadDirUri = newState.downloadDirUri,
                    useDirPicker = newState.useDirPicker,
                    maxConcurrentTasks = newState.maxConcurrentTasks,
                    maxConcurrentSegments = newState.maxConcurrentSegments,
                    darkMode = newState.darkMode,
                    transcodeMode = newState.transcodeMode,
                    silentMode = newState.silentMode,
                    sslStrictMode = newState.sslStrictMode,
                    minVideoDuration = newState.minVideoDuration,
                    adBlockEnabled = newState.adBlockEnabled,
                    sniffTimeout = newState.sniffTimeout,
                    nameByPageTitle = newState.nameByPageTitle,
                    trimStartSeconds = newState.trimStartSeconds,
                    deleteFileOnRemove = newState.deleteFileOnRemove,
                    // 同步 .nomedia 开关到界面状态
                    createNoMedia = newState.createNoMedia,
                    // 同步「页面加载前清空嗅探结果」开关到界面状态
                    clearSniffOnPageLoad = newState.clearSniffOnPageLoad
                ) }
            }
        }
    }

    /**
     * 通过 SAF 选择器更新下载目录
     */
    fun updateDownloadDirFromSaf(displayPath: String, uri: String) {
        viewModelScope.launch {
            settingsRepository.setDownloadDir(displayPath)
            settingsRepository.setDownloadDirUri(uri)
            _event.emit(SettingsEvent.ShowMessage("下载目录已更新"))
        }
    }

    /**
     * 手动输入路径更新下载目录
     */
    fun updateDownloadDir(dir: String) {
        viewModelScope.launch {
            settingsRepository.setDownloadDir(dir.trim())
            settingsRepository.setDownloadDirUri(null) // 手动输入时清除 URI
            _event.emit(SettingsEvent.ShowMessage("下载目录已更新"))
        }
    }

    fun updateUseDirPicker(value: Boolean) {
        viewModelScope.launch { settingsRepository.setUseDirPicker(value) }
    }

    fun updateMaxConcurrentTasks(value: Int) {
        viewModelScope.launch { settingsRepository.setMaxConcurrentTasks(value) }
    }

    fun updateMaxConcurrentSegments(value: Int) {
        viewModelScope.launch { settingsRepository.setMaxConcurrentSegments(value) }
    }

    fun updateDarkMode(value: Int) {
        viewModelScope.launch { settingsRepository.setDarkMode(value) }
    }

    fun updateTranscodeMode(value: Int) {
        viewModelScope.launch { settingsRepository.setTranscodeMode(value) }
    }

    fun updateSilentMode(value: Boolean) {
        viewModelScope.launch { settingsRepository.setSilentMode(value) }
    }

    fun updateSslStrictMode(value: Boolean) {
        viewModelScope.launch { settingsRepository.setBrowserSslStrict(value) }
    }

    fun updateMinVideoDuration(value: Int) {
        viewModelScope.launch { settingsRepository.setMinVideoDuration(value.coerceIn(0, 600)) }
    }

    fun updateAdBlockEnabled(value: Boolean) {
        viewModelScope.launch { settingsRepository.setAdBlockEnabled(value) }
    }

    fun updateSniffTimeout(value: Int) {
        viewModelScope.launch { settingsRepository.setSniffTimeout(value.coerceIn(5, 120)) }
    }

    /**
     * 更新"按页面标题命名"开关
     * 开启时下载文件使用页面标题命名，关闭时回退到 m3u8 文件名
     */
    fun updateNameByPageTitle(value: Boolean) {
        viewModelScope.launch { settingsRepository.setNameByPageTitle(value) }
    }

    /**
     * 更新视频裁剪起点秒数
     * 转码时跳过视频开头该时长，0 表示不裁剪；限制在 0-86400 秒（24 小时）范围内
     */
    fun updateTrimStartSeconds(value: Int) {
        viewModelScope.launch { settingsRepository.setTrimStartSeconds(value.coerceIn(0, 86400)) }
    }

    /**
     * 更新「删除任务时同时删除文件」开关
     * 开启后删除任务会从磁盘物理删除视频文件，关闭则仅移除列表记录
     */
    fun updateDeleteFileOnRemove(value: Boolean) {
        viewModelScope.launch { settingsRepository.setDeleteFileOnRemove(value) }
    }

    /**
     * 更新「在下载目录创建 .nomedia」开关
     * 开启时立即在当前下载目录写入 .nomedia 文件，关闭时尝试移除已存在的 .nomedia
     * 同时支持两种存储模式：DIRECT 物理路径与 SAF 授权目录树
     * 即时操作的结果会通过事件提示用户，避免出现「勾选了却没有任何反馈」的情况
     * @param value true 表示创建 .nomedia，false 表示移除
     */
    fun updateCreateNoMedia(value: Boolean) {
        viewModelScope.launch {
            // 先持久化开关，保证后续下载流程能读到最新配置
            settingsRepository.setCreateNoMedia(value)
            // 读取当前下载目录的物理路径与授权目录树 URI，立即生效无需等待下一次下载
            val dirPath = settingsRepository.downloadDir.first()
            val dirUri = settingsRepository.downloadDirUri.first()
            // 交给统一工具类按存储模式处理，避免这里再重复实现判断逻辑
            val result = NoMediaHelper.apply(context, dirUri, dirPath, value)
            // 失败时明确告知用户原因（例如 Android 11+ 公共目录无写入权限）
            _event.emit(
                SettingsEvent.ShowMessage(
                    if (result.success) {
                        if (value) "已在下载目录创建 .nomedia" else "已移除 .nomedia"
                    } else {
                        result.message
                    }
                )
            )
        }
    }

    /**
     * 更新「页面加载前清空上一次嗅探结果」开关
     * 开启后浏览器每次开始加载新页面时会清空当前标签已有的嗅探列表，避免新旧结果混在一起
     * 关闭时保持现有行为，页面加载不影响已嗅探到的结果
     * @param value true 表示清空，false 表示保留
     */
    fun updateClearSniffOnPageLoad(value: Boolean) {
        viewModelScope.launch { settingsRepository.setClearSniffOnPageLoad(value) }
    }

    fun loadCacheSize() {
        viewModelScope.launch {
            val browserSize = CacheManager.getBrowserCacheSize(context)
            val downloadSize = CacheManager.getDownloadCacheSize(context)
            val appSize = CacheManager.getAppCacheSize(context)
            _state.update { it.copy(
                cacheSize = browserSize + downloadSize + appSize,
                browserCacheSize = browserSize,
                downloadCacheSize = downloadSize,
                appCacheSize = appSize
            ) }
        }
    }

    fun clearCache() {
        viewModelScope.launch {
            CacheManager.clearCache(context)
            _state.update { it.copy(cacheSize = 0, browserCacheSize = 0, downloadCacheSize = 0, appCacheSize = 0) }
            _event.emit(SettingsEvent.ShowMessage("缓存已清除"))
        }
    }

    fun clearBrowserCache() {
        viewModelScope.launch {
            CacheManager.clearBrowserCache(context)
            _state.update { it.copy(
                browserCacheSize = 0,
                cacheSize = it.downloadCacheSize + it.appCacheSize
            ) }
            _event.emit(SettingsEvent.ShowMessage("浏览器缓存已清除"))
        }
    }

    fun clearDownloadCache() {
        viewModelScope.launch {
            CacheManager.clearDownloadCache(context)
            _state.update { it.copy(
                downloadCacheSize = 0,
                cacheSize = it.browserCacheSize + it.appCacheSize
            ) }
            _event.emit(SettingsEvent.ShowMessage("下载缓存已清除"))
        }
    }

    /**
     * 验证目录路径格式是否有效
     */
    fun isValidDirPath(path: String): Boolean {
        val validPrefixes = listOf(
            "/storage/emulated/0/",
            "/storage/",
            "/sdcard/"
        )
        return validPrefixes.any { path.startsWith(it) }
    }

    /**
     * 获取书签按域名分组，每组包含该域名的嗅探模式
     */
    suspend fun getBookmarkDomains(): List<DomainSniffConfig> {
        return try {
            val bookmarks = bookmarkDao.getAllOnce()
            bookmarks
                .groupBy { extractDomain(it.url) }
                .filter { it.key.isNotEmpty() }
                .map { (domain, list) ->
                    DomainSniffConfig(
                        domain = domain,
                        sampleTitle = list.first().title.ifEmpty { domain },
                        sniffMode = list.firstOrNull { it.sniffMode.isNotEmpty() }?.sniffMode ?: "",
                        bookmarkIds = list.map { it.id }
                    )
                }
                .sortedBy { it.domain }
        } catch (_: Exception) {
            emptyList()
        }
    }

    /**
     * 更新某个域名下所有书签的嗅探模式
     */
    fun updateDomainSniffMode(bookmarkIds: List<Long>, sniffMode: String) {
        viewModelScope.launch {
            bookmarkDao.updateSniffModeByIds(bookmarkIds, sniffMode)
            _event.emit(SettingsEvent.ShowMessage("嗅探模式已更新"))
        }
    }

    private fun extractDomain(url: String): String {
        return try {
            val uri = java.net.URI(url)
            uri.host?.removePrefix("www.") ?: ""
        } catch (_: Exception) {
            ""
        }
    }
}

/**
 * 域名嗅探配置
 */
data class DomainSniffConfig(
    val domain: String,
    val sampleTitle: String,
    val sniffMode: String,
    val bookmarkIds: List<Long>
)