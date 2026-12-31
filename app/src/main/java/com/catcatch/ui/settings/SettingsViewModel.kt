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
 * 设置页界面状态
 *
 * 一次性承载设置页需要的全部数据：所有配置项 + 四类缓存的体积统计。
 * 之所以做成「单一状态对象」而不是十几个独立 Flow：
 * 设置页控件数量多且彼此关联（例如「使用目录选择器」会决定目录路径输入框是否可用），
 * 合并成一个 StateFlow 可以让 Compose 只订阅一次，避免多次状态变更导致的重组碎片化。
 *
 * 每个字段的默认值都直接取自 [AppPreferences] 的默认常量，
 * 保证「DataStore 尚未就绪」的初始时刻界面展示的就是产品设计的默认值。
 */
data class SettingsState(
    /** 下载目录的展示路径（DIRECT 模式下用于拼装文件路径） */
    val downloadDir: String = AppPreferences.DEFAULT_DOWNLOAD_DIR,
    /** SAF 授权的目录树 URI，null 表示尚未授权 */
    val downloadDirUri: String? = null,
    /** 是否使用系统目录选择器（SAF）保存文件 */
    val useDirPicker: Boolean = AppPreferences.DEFAULT_USE_DIR_PICKER,
    /** 最大并发任务数（同时下载的任务上限） */
    val maxConcurrentTasks: Int = AppPreferences.DEFAULT_MAX_CONCURRENT_TASKS,
    /** 单任务内最大并发分片数 */
    val maxConcurrentSegments: Int = AppPreferences.DEFAULT_MAX_CONCURRENT_SEGMENTS,
    /** 主题模式：0=跟随系统, 1=浅色, 2=深色 */
    val darkMode: Int = AppPreferences.DEFAULT_DARK_MODE,
    /** 转码方案：0=自动, 1=FFmpeg-kit, 2=系统原生 */
    val transcodeMode: Int = AppPreferences.DEFAULT_TRANSCODE_MODE,
    /** 静默模式：嗅探到的视频直接入队，不再弹确认表单 */
    val silentMode: Boolean = AppPreferences.DEFAULT_SILENT_MODE,
    /** SSL 严格模式：关闭时忽略证书错误 */
    val sslStrictMode: Boolean = AppPreferences.DEFAULT_BROWSER_SSL_STRICT,
    /** 最短视频时长过滤（秒） */
    val minVideoDuration: Int = AppPreferences.DEFAULT_MIN_VIDEO_DURATION,
    /** 广告拦截开关 */
    val adBlockEnabled: Boolean = AppPreferences.DEFAULT_AD_BLOCK_ENABLED,
    /** 嗅探超时（秒） */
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
    /** 总缓存体积（字节），等于下面三项之和 */
    val cacheSize: Long = 0,
    /** 浏览器缓存体积（字节） */
    val browserCacheSize: Long = 0,
    /** 下载/转码临时文件体积（字节） */
    val downloadCacheSize: Long = 0,
    /** APP 缓存体积（字节，当前恒为 0，预留给后续扩展） */
    val appCacheSize: Long = 0
)

/**
 * 设置页事件（一次性提示）
 *
 * 设置页的操作结果（目录已更新、缓存已清除、.nomedia 创建失败等）
 * 需要以「瞬时提示」的形式展示，不适合放进 [SettingsState]——
 * 状态里的字段会一直存在，导致提示反复显示。
 * 因此用 SharedFlow 承载事件流，UI 收集一次即消费完毕。
 */
sealed interface SettingsEvent {
    /** 展示一条提示消息（Snackbar / Toast） */
    data class ShowMessage(val message: String) : SettingsEvent
}

/**
 * 设置页 ViewModel
 *
 * 职责范围：
 * 1. 把所有配置项（DataStore）汇聚成一个 [SettingsState]，驱动设置页渲染；
 * 2. 提供每个配置项的写入口，统一走 [SettingsRepository] 持久化；
 * 3. 缓存的统计与清理（委托 [CacheManager]）；
 * 4. 书签按域名聚合，供「按域名配置嗅探模式」功能使用。
 *
 * 设计要点：
 * - 配置项用 combine 合并成单个 Flow 后统一 collect，而不是给每个字段开一个
 *   collect 块：后者会导致设置页在初始化时触发 N 次重组，且各字段的更新时间不一致；
 * - 数值型配置在写入前统一做 `coerceIn` 约束：UI 层的输入框可能被用户
 *   随意输入，把边界校验收在 ViewModel 一处，避免非法值流入业务层；
 * - 有副作用的开关（如 .nomedia）采用「先落库、再执行、最后提示」的顺序：
 *   即使即时执行失败，配置也已保存，下次下载时会重新尝试生效。
 */
@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val settingsRepository: SettingsRepository,
    private val bookmarkDao: BookmarkDao,
    @ApplicationContext private val context: Context
) : ViewModel() {

    /** 设置页状态（对外只读） */
    private val _state = MutableStateFlow(SettingsState())
    val state: StateFlow<SettingsState> = _state.asStateFlow()

    /**
     * 设置页事件流
     *
     * `extraBufferCapacity = 1`：允许在没有订阅者时缓存 1 条事件，
     * 避免 emit 挂起（SharedFlow 默认无缓冲且无订阅者时 emit 会挂起）。
     */
    private val _event = MutableSharedFlow<SettingsEvent>(extraBufferCapacity = 1)
    val event: SharedFlow<SettingsEvent> = _event.asSharedFlow()

    init {
        // 首次进入时统计一次缓存体积，让「清理缓存」条目立即显示实际占用
        loadCacheSize()
        viewModelScope.launch {
            // 分组 combine：每 5 个配置项合成一个数组，再由外层逐层合并。
            // 这样做的原因是 Kotlin 的 combine 最多只有 5 个参数重载，
            // 配置项总数超过 5 个时必须用「嵌套 combine + 数组搬运」的方式聚合。
            combine(
                settingsRepository.downloadDir,
                settingsRepository.downloadDirUri,
                settingsRepository.useDirPicker,
                settingsRepository.maxConcurrentTasks,
                settingsRepository.maxConcurrentSegments
            ) { dir, uri, usePicker, maxTasks, maxSegments ->
                arrayOf(dir, uri, usePicker, maxTasks, maxSegments)
            }.combine(
                // 第二组：外观与嗅探相关配置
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
                // 前两组拼成一个 10 元素的数组
                arrayOf(*first, *second)
            }.combine(
                // 第三组：文件命名、裁剪、删除行为相关配置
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
                // 最终合并：把 10 元素数组与第三组数组按固定索引映射到 SettingsState。
                // 使用 as 强转是必要的：数组元素被擦除为 Any?，这里靠索引约定保证类型正确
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
                // 只覆盖配置字段，保留缓存体积等由其他逻辑维护的字段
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
     *
     * 目录选择器同时返回「展示路径」与「授权 URI」，两者都必须保存：
     * - 展示路径用于设置页显示，也是 DIRECT 模式下的写入目标；
     * - 授权 URI 才是 SAF 模式真正可写入的凭据。
     *
     * @param displayPath 用户可见的目录路径（用于展示）
     * @param uri 目录树授权的 content URI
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
     *
     * 手动输入意味着用户放弃了 SAF 授权，因此必须清除旧的授权 URI：
     * 否则保存时仍会优先使用旧的（可能已失效）URI，导致写入到错误位置。
     *
     * @param dir 用户输入的目录路径
     */
    fun updateDownloadDir(dir: String) {
        viewModelScope.launch {
            settingsRepository.setDownloadDir(dir.trim())
            settingsRepository.setDownloadDirUri(null) // 手动输入时清除 URI
            _event.emit(SettingsEvent.ShowMessage("下载目录已更新"))
        }
    }

    /**
     * 更新「使用目录选择器」开关
     *
     * @param value true 表示使用 SAF 授权目录，false 表示使用物理路径
     */
    fun updateUseDirPicker(value: Boolean) {
        viewModelScope.launch { settingsRepository.setUseDirPicker(value) }
    }

    /**
     * 更新最大并发任务数
     *
     * @param value 新的并发任务上限（调度逻辑会按此值控制同时运行的任务数量）
     */
    fun updateMaxConcurrentTasks(value: Int) {
        viewModelScope.launch { settingsRepository.setMaxConcurrentTasks(value) }
    }

    /**
     * 更新单任务内最大并发分片数
     *
     * @param value 新的分片并发上限（分片越多速度越快，但服务器压力与被封风险也越高）
     */
    fun updateMaxConcurrentSegments(value: Int) {
        viewModelScope.launch { settingsRepository.setMaxConcurrentSegments(value) }
    }

    /**
     * 更新主题模式
     *
     * @param value 0=跟随系统, 1=浅色, 2=深色
     */
    fun updateDarkMode(value: Int) {
        viewModelScope.launch { settingsRepository.setDarkMode(value) }
    }

    /**
     * 更新转码方案
     *
     * @param value 0=自动（按可用性选择）, 1=FFmpeg-kit, 2=系统原生 MediaMuxer
     */
    fun updateTranscodeMode(value: Int) {
        viewModelScope.launch { settingsRepository.setTranscodeMode(value) }
    }

    /**
     * 更新静默模式开关
     *
     * @param value true 表示嗅探到的视频直接入队下载，不再弹确认表单
     */
    fun updateSilentMode(value: Boolean) {
        viewModelScope.launch { settingsRepository.setSilentMode(value) }
    }

    /**
     * 更新 SSL 严格模式开关
     *
     * @param value true 表示严格校验证书，false 表示忽略证书错误（便于访问自签名站点）
     */
    fun updateSslStrictMode(value: Boolean) {
        viewModelScope.launch { settingsRepository.setBrowserSslStrict(value) }
    }

    /**
     * 更新最短视频时长过滤
     *
     * 约束到 0-600 秒：小于该时长的视频通常是广告或预告片，
     * 上限 600 秒防止用户误输入过大值导致嗅探结果被全部过滤。
     *
     * @param value 新的最短时长（秒）
     */
    fun updateMinVideoDuration(value: Int) {
        viewModelScope.launch { settingsRepository.setMinVideoDuration(value.coerceIn(0, 600)) }
    }

    /**
     * 更新广告拦截开关
     *
     * @param value true 表示拦截常见广告域名与广告脚本
     */
    fun updateAdBlockEnabled(value: Boolean) {
        viewModelScope.launch { settingsRepository.setAdBlockEnabled(value) }
    }

    /**
     * 更新嗅探超时
     *
     * 约束到 5-120 秒：过短会导致慢速站点来不及捕获视频请求，
     * 过长会让用户误以为页面卡死。
     *
     * @param value 新的超时时长（秒）
     */
    fun updateSniffTimeout(value: Int) {
        viewModelScope.launch { settingsRepository.setSniffTimeout(value.coerceIn(5, 120)) }
    }

    /**
     * 更新"按页面标题命名"开关
     *
     * 开启时下载文件使用页面标题命名，关闭时回退到 m3u8 文件名。
     * 该配置在「新建任务」阶段被读取，用于生成最终文件名，
     * 因此修改后只影响之后新建的任务，不会追溯改名已有任务。
     *
     * @param value true 表示优先使用页面标题
     */
    fun updateNameByPageTitle(value: Boolean) {
        viewModelScope.launch { settingsRepository.setNameByPageTitle(value) }
    }

    /**
     * 更新视频裁剪起点秒数
     *
     * 转码时跳过视频开头该时长，0 表示不裁剪；限制在 0-86400 秒（24 小时）范围内。
     * 上限设为 24 小时是为了防止用户误输入超大数值，
     * 导致转码时把整段视频全部裁掉、产出空文件。
     *
     * @param value 裁剪起点（秒）
     */
    fun updateTrimStartSeconds(value: Int) {
        viewModelScope.launch { settingsRepository.setTrimStartSeconds(value.coerceIn(0, 86400)) }
    }

    /**
     * 更新「删除任务时同时删除文件」开关
     *
     * 开启后删除任务会从磁盘物理删除视频文件，关闭则仅移除列表记录。
     * 这是一个「危险开关」，默认值在 [AppPreferences] 中为 true，
     * 由 ViewModel 统一读写可保证主页删除逻辑与设置页展示永远一致。
     *
     * @param value true 表示删除任务记录时一并删除文件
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

    /**
     * 统计当前三类缓存的占用体积并写入状态
     *
     * 三类缓存分别由 [CacheManager] 独立统计：
     * - 浏览器缓存：WebView 的 HTTP 缓存与脚本缓存，通常可安全清理；
     * - 下载缓存：分片临时目录、转码中间产物，清理不会影响已完成任务；
     * - APP 缓存：应用私有 cache 目录的其余内容。
     *
     * 统计结果同时写入「总量」与「分项」，让设置页既能展示总占用，
     * 也能在分项清理后精确更新对应数字而不必全量重算。
     * 由于目录遍历是 IO 操作，整体放在 viewModelScope 中执行，避免阻塞主线程。
     */
    fun loadCacheSize() {
        viewModelScope.launch {
            // 三类缓存分别统计，便于界面分项展示
            val browserSize = CacheManager.getBrowserCacheSize(context)
            val downloadSize = CacheManager.getDownloadCacheSize(context)
            val appSize = CacheManager.getAppCacheSize(context)
            _state.update { it.copy(
                // 总量 = 三项之和
                cacheSize = browserSize + downloadSize + appSize,
                browserCacheSize = browserSize,
                downloadCacheSize = downloadSize,
                appCacheSize = appSize
            ) }
        }
    }

    /**
     * 清空全部缓存
     *
     * 清理完成后直接把三项体积归零，而不是重新遍历目录统计：
     * 清理动作本身已保证目录被清空，重新统计只会多一次无意义的 IO。
     * 最后通过事件提示用户，形成明确的操作反馈。
     */
    fun clearCache() {
        viewModelScope.launch {
            CacheManager.clearCache(context)
            // 全部清理成功，状态直接归零
            _state.update { it.copy(cacheSize = 0, browserCacheSize = 0, downloadCacheSize = 0, appCacheSize = 0) }
            _event.emit(SettingsEvent.ShowMessage("缓存已清除"))
        }
    }

    /**
     * 仅清空浏览器缓存
     *
     * 只把浏览器项归零，总量需要减去对应体积，
     * 因此这里用「其余两项相加」重算总量，保证界面数字与实际一致。
     */
    fun clearBrowserCache() {
        viewModelScope.launch {
            CacheManager.clearBrowserCache(context)
            _state.update { it.copy(
                browserCacheSize = 0,
                // 总量重算：下载缓存 + APP 缓存（浏览器已清零）
                cacheSize = it.downloadCacheSize + it.appCacheSize
            ) }
            _event.emit(SettingsEvent.ShowMessage("浏览器缓存已清除"))
        }
    }

    /**
     * 仅清空下载缓存
     *
     * 下载缓存包含分片临时文件与转码中间产物，清理不影响已完成任务的文件，
     * 但正在下载中的任务会因分片丢失而需要重新下载，
     * 这一风险由界面在点击前的二次确认提示承担。
     */
    fun clearDownloadCache() {
        viewModelScope.launch {
            CacheManager.clearDownloadCache(context)
            _state.update { it.copy(
                downloadCacheSize = 0,
                // 总量重算：浏览器缓存 + APP 缓存（下载缓存已清零）
                cacheSize = it.browserCacheSize + it.appCacheSize
            ) }
            _event.emit(SettingsEvent.ShowMessage("下载缓存已清除"))
        }
    }

    /**
     * 验证目录路径格式是否有效
     *
     * 仅做「前缀白名单」的粗校验，目的是拦截明显的非法输入
     * （例如用户误填相对路径、URL 或 Windows 风格路径），
     * 真正能否写入仍由实际的文件操作失败来判定。
     * 之所以允许三种前缀：
     * - `/storage/emulated/0/`：主存储的标准路径；
     * - `/storage/`：覆盖外置 SD 卡（如 /storage/XXXX-XXXX/）；
     * - `/sdcard/`：部分 ROM 提供的兼容软链接路径。
     *
     * @param path 待校验的目录路径
     * @return true 表示路径前缀合法
     */
    fun isValidDirPath(path: String): Boolean {
        val validPrefixes = listOf(
            "/storage/emulated/0/", // 主存储根目录
            "/storage/",            // 外置存储 / 其他挂载点
            "/sdcard/"              // 兼容软链接路径
        )
        return validPrefixes.any { path.startsWith(it) }
    }

    /**
     * 获取书签按域名分组，每组包含该域名的嗅探模式
     *
     * 该方法是 suspend 的，因为它直接做一次性数据库查询（非 Flow 观察）：
     * 「按域名配置嗅探模式」是一个低频操作，进入该设置面板时查询一次即可，
     * 不需要持续监听书签变化。
     *
     * 分组逻辑：
     * 1. 用 [extractDomain] 把每个书签 URL 归一化为域名（去掉 www. 前缀）；
     * 2. 过滤掉解析失败的记录（域名为空），避免出现一个「未知域名」分组；
     * 3. 每组的嗅探模式取「第一个非空值」——同一域名下书签可能有的配置过、
     *    有的没配置过，取非空值能最大程度保留用户已有的选择；
     * 4. 按域名升序排列，保证列表展示顺序稳定，不会因数据库返回顺序变化而跳动。
     *
     * 异常时返回空列表而不是抛出：这是纯展示型数据，
     * 查询失败时展示空列表并让用户手动添加，比整页崩溃体验更好。
     *
     * @return 按域名排序的嗅探配置列表
     */
    suspend fun getBookmarkDomains(): List<DomainSniffConfig> {
        return try {
            val bookmarks = bookmarkDao.getAllOnce()
            bookmarks
                // 按归一化后的域名分组
                .groupBy { extractDomain(it.url) }
                // 丢弃无法解析出域名的记录
                .filter { it.key.isNotEmpty() }
                .map { (domain, list) ->
                    DomainSniffConfig(
                        domain = domain,
                        // 组内首个书签标题作为展示名，标题为空时退化为域名
                        sampleTitle = list.first().title.ifEmpty { domain },
                        // 取组内第一个非空嗅探模式，尽量沿用用户已有配置
                        sniffMode = list.firstOrNull { it.sniffMode.isNotEmpty() }?.sniffMode ?: "",
                        // 保存该域名下所有书签 ID，后续批量更新时使用
                        bookmarkIds = list.map { it.id }
                    )
                }
                // 按域名排序，保证展示顺序稳定
                .sortedBy { it.domain }
        } catch (_: Exception) {
            // 查询异常时返回空列表，避免整个设置页崩溃
            emptyList()
        }
    }

    /**
     * 更新某个域名下所有书签的嗅探模式
     *
     * 一次更新该域名对应的全部书签 ID，保证「域名级配置」在下次打开
     * 该域名网页时能被一致地读取，不会出现同域名不同书签行为不一致的问题。
     *
     * @param bookmarkIds 该域名下所有书签的 ID
     * @param sniffMode 新的嗅探模式标识，空字符串表示清除配置
     */
    fun updateDomainSniffMode(bookmarkIds: List<Long>, sniffMode: String) {
        viewModelScope.launch {
            bookmarkDao.updateSniffModeByIds(bookmarkIds, sniffMode)
            _event.emit(SettingsEvent.ShowMessage("嗅探模式已更新"))
        }
    }

    /**
     * 从 URL 中提取归一化域名
     *
     * 使用 java.net.URI 解析而非字符串截取，可正确处理带端口、带路径、
     * 带查询参数的各类 URL。归一化规则：去掉 `www.` 前缀，
     * 使 `www.example.com` 与 `example.com` 被视为同一个域名，
     * 避免用户在不同入口访问同一站点时产生两套配置。
     *
     * 解析失败（非法 URL）时返回空字符串，由调用方过滤掉。
     *
     * @param url 书签 URL
     * @return 归一化后的域名，无法解析时返回空串
     */
    private fun extractDomain(url: String): String {
        return try {
            val uri = java.net.URI(url)
            // host 可能为 null（如 mailto: 之类非层级 URI），此时按空串处理
            uri.host?.removePrefix("www.") ?: ""
        } catch (_: Exception) {
            // URL 格式非法时返回空串，由上层过滤
            ""
        }
    }
}

/**
 * 域名嗅探配置
 *
 * 用于设置页「按域名配置嗅探模式」面板的一行数据：
 * 一个域名可能对应多条书签记录，但嗅探模式是按域名生效的，
 * 因此这里把「域名」作为聚合主体，同时保留书签 ID 列表以便批量更新。
 */
data class DomainSniffConfig(
    /** 归一化后的域名（已去掉 www. 前缀），作为分组唯一标识 */
    val domain: String,
    /** 展示用的样本标题（取自该域名下第一个书签的标题） */
    val sampleTitle: String,
    /** 该域名当前的嗅探模式标识，空串表示未配置 */
    val sniffMode: String,
    /** 该域名下所有书签的 ID，用于批量更新嗅探模式 */
    val bookmarkIds: List<Long>
)