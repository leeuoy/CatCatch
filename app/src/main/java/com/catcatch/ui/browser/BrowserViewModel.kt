package com.catcatch.ui.browser

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.catcatch.data.local.AppPreferences
import com.catcatch.data.local.BookmarkDao
import com.catcatch.data.local.BookmarkEntity
import com.catcatch.data.local.HistoryDao
import com.catcatch.data.local.HistoryEntity
import com.catcatch.data.remote.M3U8Parser
import com.catcatch.data.repository.DownloadRepository
import com.catcatch.data.repository.SettingsRepository
import com.catcatch.service.DownloadService
import com.catcatch.ui.browser.config.SiteConfigs
import com.catcatch.ui.browser.model.SniffedLink
import com.catcatch.ui.browser.model.SniffSource
import com.catcatch.ui.browser.model.SiteConfig
import com.catcatch.ui.browser.model.Tab
import com.catcatch.ui.browser.model.Variant
import com.catcatch.ui.browser.model.formatDuration
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import javax.inject.Inject

/**
 * 浏览器模式
 *
 * 用于区分当前标签页处于「尚未输入网址的新标签页」还是「正在浏览网页」两种形态，
 * 界面据此在「地址输入/常用站点宫格」与「网页内容区」之间切换。
 */
enum class BrowserMode {
    NEW_TAB,      // 新标签页：展示地址栏、常用站点入口，不加载网页内容
    BROWSING      // 网页浏览：展示 WebView 内容与嗅探面板
}

/**
 * 嗅探模式
 *
 * 不同站点触发媒体请求的方式差异很大，单一策略无法覆盖所有情况，
 * 因此提供多种嗅探手段供用户切换（也可按域名持久化绑定）：
 *
 * - AUTO：先注入 DOM 监听，同时启用网络拦截，兼顾大多数常规站点（默认）；
 * - NETWORK：只依赖 WebView 网络请求拦截，适合 JS 混淆严重但请求可被观测的站点；
 * - DOM：只监听 DOM 中 video/source 标签的变化，适合静态标签页；
 * - DEEP_SCAN：主动遍历页面脚本、iframe 与全局变量，抓取隐藏的播放地址；
 * - DISGUISE：伪装成移动端/简化 UA 并改写部分特征，用于绕过反嗅探检测。
 *
 * @property label 展示给用户的中文名称
 */
enum class SniffMode(val label: String) {
    AUTO("自动"),
    NETWORK("网络拦截"),
    DOM("DOM 监听"),
    DEEP_SCAN("深度扫描"),
    DISGUISE("伪装")
}

/**
 * 嗅探状态
 *
 * 作为「嗅探进度」的状态机驱动嗅探面板的展示：
 * IDLE（还没开始）→ SCANNING（解析中，展示进度条）→ FOUND/EMPTY（出结果）
 * 出错时进入 ERROR 并携带失败原因，便于用户理解「为什么没抓到视频」。
 */
enum class SniffState {
    IDLE,       // 空闲，未嗅探
    SCANNING,   // 正在嗅探中
    FOUND,      // 已发现链接
    EMPTY,      // 嗅探完成但未发现链接
    ERROR       // 嗅探出错
}

/**
 * 浏览器状态
 *
 * 浏览器是整个应用中最复杂的一屏，状态被拆成两层：
 * - 顶层（本类）：标签页集合、当前模式、各个面板的开合、全局提示与日志；
 * - 标签级（[Tab]）：每个标签自己的地址、标题、加载状态、嗅探结果。
 *
 * 这样设计的原因：多标签浏览要求「后台标签」也能保留自己的嗅探结果与前进后退状态，
 * 若把 URL、嗅探结果等平铺在顶层，切换标签时就必须手动搬运与清理，
 * 极易出现「切回旧标签后嗅探结果丢失」这类 bug。
 *
 * 下面的派生属性（activeTab、currentUrl 等）都是「从 activeTabId 查表得出」，
 * 不单独存储，保证不会出现「顶层记录与标签实际状态不一致」的情况。
 *
 * @property tabs 当前打开的全部标签页，至少有一个（关闭最后一个会自动新建）
 * @property activeTabId 当前活跃标签的 ID，界面渲染与大部分操作都以此为准
 * @property mode 当前展示形态（新标签页 / 网页浏览）
 * @property isTabManagerOpen 标签管理面板是否展开
 * @property isBookmarkManagerOpen 书签管理面板是否展开
 * @property isHistoryManagerOpen 历史记录管理面板是否展开
 * @property isSnifferPanelOpen 嗅探结果面板是否展开
 * @property sniffMode 当前使用的嗅探模式
 * @property siteConfig 当前网址命中的站点专属配置（如特定站点的嗅探策略、广告规则）
 * @property sslStrictMode SSL 严格模式，关闭时允许忽略证书错误
 * @property success 一次性成功提示，展示后需调用 clearSuccess 清除
 * @property error 一次性错误提示，展示后需调用 clearError 清除
 * @property linkContextMenuUrl 长按链接后需要弹出上下文菜单的目标地址，null 表示无菜单
 * @property sniffTrimStartSeconds 嗅探弹窗中临时指定的裁剪开头秒数（-1=跟随全局）
 * @property globalTrimStartSeconds 全局裁剪设置值，仅用于在弹窗中展示「跟随全局」的实际值
 */
data class BrowserState(
    val tabs: List<Tab> = listOf(Tab()),
    val activeTabId: String = tabs.firstOrNull()?.id ?: "",
    val mode: BrowserMode = BrowserMode.NEW_TAB,
    val isTabManagerOpen: Boolean = false,
    val isBookmarkManagerOpen: Boolean = false,
    // 历史记录管理面板是否打开
    val isHistoryManagerOpen: Boolean = false,
    val isSnifferPanelOpen: Boolean = false,
    val sniffMode: SniffMode = SniffMode.AUTO,
    val siteConfig: SiteConfig? = null,
    val sslStrictMode: Boolean = true,
    val success: String? = null,
    val error: String? = null,
    val linkContextMenuUrl: String? = null,
    // 嗅探弹窗中临时指定的裁剪开头秒数：-1 表示跟随全局设置，0 表示不裁剪，大于 0 表示裁掉该秒数
    val sniffTrimStartSeconds: Int = com.catcatch.domain.model.TRIM_FOLLOW_GLOBAL,
    // 全局裁剪设置值，用于弹窗中展示"跟随全局（N 秒）"提示
    val globalTrimStartSeconds: Int = 0
) {
    /** 当前活跃标签对象，找不到时返回 null（标签被并发关闭的瞬时状态） */
    val activeTab: Tab?
        get() = tabs.find { it.id == activeTabId }

    /** 标签总数，用于标签管理面板的计数展示 */
    val tabCount: Int
        get() = tabs.size

    /** 当前标签的地址，新标签页状态下为空串 */
    val currentUrl: String
        get() = activeTab?.url ?: ""

    /** 当前标签的页面标题，用于「按页面标题命名」策略 */
    val pageTitle: String
        get() = activeTab?.title ?: ""

    /** 当前标签是否正在加载，驱动顶部进度条与遮罩 */
    val isLoading: Boolean
        get() = activeTab?.isLoading ?: false

    /** 当前标签是否可后退，驱动返回按钮可用状态 */
    val canGoBack: Boolean
        get() = activeTab?.canGoBack ?: false

    /** 当前标签是否可前进，驱动前进按钮可用状态 */
    val canGoForward: Boolean
        get() = activeTab?.canGoForward ?: false

    /** 当前页面是否已被收藏，驱动收藏按钮的选中样式 */
    val isCurrentTabBookmarked: Boolean
        get() = activeTab?.isBookmarked ?: false

    /** 当前标签已嗅探到的媒体链接列表，嗅探面板的数据源 */
    val activeTabSniffedLinks: List<SniffedLink>
        get() = activeTab?.sniffedLinks ?: emptyList()

    // 新增: 嗅探状态（从 activeTab 派生）
    /** 当前标签的嗅探状态，驱动嗅探面板的状态机展示 */
    val sniffState: SniffState
        get() = activeTab?.sniffState ?: SniffState.IDLE

    /** 当前标签的嗅探进度文案（如「正在解析链接...」） */
    val sniffProgress: String
        get() = activeTab?.sniffProgress ?: ""

    // 新增: 是否正在嗅探
    /** 是否处于嗅探中，等价于 sniffState == SCANNING，供 UI 简化判断 */
    val isSniffing: Boolean
        get() = sniffState == SniffState.SCANNING

    /** 嗅探失败的具体原因（如「M3U8 解析失败: timeout」），用于提示用户 */
    val sniffFailureReason: String
        get() = activeTab?.sniffFailureReason ?: ""
}

/**
 * 浏览器 ViewModel
 *
 * 整体职责：
 * 1. 标签页生命周期管理（新建/关闭/切换）并自动持久化，保证杀进程后能恢复；
 * 2. 书签与历史记录的增删改查（历史支持防抖搜索与条数上限裁剪）；
 * 3. 媒体嗅探编排：接收 WebView 注入脚本与网络拦截两条来源的回调，
 *    统一做去重、节流、广告过滤、短视频过滤，再交给 M3U8 解析器产出可下载链接；
 * 4. 把嗅探结果转化为下载任务（单个/批量），并把任务交给前台下载服务执行。
 *
 * 关键设计决策：
 * - 「嗅探入口去重 + 节流」放在 ViewModel 层而不是 JS 层：
 *   JS 注入脚本可能被页面卸载或篡改，网络拦截回调也可能高频重复，
 *   统一在 VM 层用 ConcurrentHashMap 做兜底，可靠性更高；
 * - 捕获地址集合按「标签 ID」隔离（capturedUrls）：
 *   不同标签访问同一站点时各自维护去重集合，避免一个标签的结果污染另一个标签；
 * - WebView 的实际导航动作（back/forward/reload）不在 VM 中直接操作 WebView 实例，
 *   而是通过 [registerWebviewAction] 注入的回调发出字符串指令，
 *   使 VM 不持有 Android View 引用（避免内存泄漏，也便于单元测试）；
 * - 日志采用「缓冲 + 延迟批量刷新」：
 *   嗅探过程中日志产生频率很高，逐条写进 StateFlow 会引发大量重组，
 *   因此积累 150ms 或满 50 条后一次性提交。
 */
// debounce 与 flatMapLatest 属于实验性 API，需显式声明以支持历史记录搜索的防抖查询
@OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
@HiltViewModel
class BrowserViewModel @Inject constructor(
    private val repository: DownloadRepository,
    private val settingsRepository: SettingsRepository,
    private val bookmarkDao: BookmarkDao,
    private val historyDao: HistoryDao,
    private val okHttpClient: OkHttpClient,
    @ApplicationContext private val context: Context
) : ViewModel() {

    /** 浏览器主状态（对外只读） */
    private val _state = MutableStateFlow(BrowserState())
    val state: StateFlow<BrowserState> = _state.asStateFlow()

    /**
     * 调试日志流（与主状态分离）
     *
     * 日志的产生频率远高于其他状态（嗅探期间每秒可能数十条），
     * 单独成流后，日志更新不会让订阅 [state] 的浏览器主界面发生重组，
     * 只有真正需要展示日志的界面（如日志面板）才会因日志变化而刷新。
     */
    private val _logs = MutableStateFlow<List<String>>(emptyList())
    val logs: StateFlow<List<String>> = _logs.asStateFlow()

    /** 书签列表：由 DAO 的 Flow 直接驱动，保证数据库变更能实时反映到界面 */
    private val _bookmarks = MutableStateFlow<List<BookmarkEntity>>(emptyList())
    val bookmarks: StateFlow<List<BookmarkEntity>> = _bookmarks.asStateFlow()

    // 历史记录列表（全部记录，供历史管理面板展示）
    /** 历史记录列表：受搜索关键字影响，可能是全量也可能是搜索结果 */
    private val _history = MutableStateFlow<List<HistoryEntity>>(emptyList())
    val history: StateFlow<List<HistoryEntity>> = _history.asStateFlow()

    // 历史记录搜索关键字：空字符串表示不过滤，非空时按标题/地址模糊匹配
    /** 历史记录搜索关键字，写入后经防抖触发查询 */
    private val _historyQuery = MutableStateFlow("")
    val historyQuery: StateFlow<String> = _historyQuery.asStateFlow()

    /** M3U8 解析器实例：复用同一个 OkHttpClient，共享连接池与 TLS 会话 */
    private val m3u8Parser = M3U8Parser(okHttpClient)
    /** 最短视频时长阈值（秒），0 表示不过滤；由设置页实时同步 */
    private var minVideoDuration = AppPreferences.DEFAULT_MIN_VIDEO_DURATION
    // 是否按页面标题命名下载文件（由设置页开关控制，默认开启）
    /** 是否按页面标题命名下载文件，由设置页开关实时同步 */
    private var nameByPageTitle = AppPreferences.DEFAULT_NAME_BY_PAGE_TITLE
    // 是否在每次页面加载前清空上一次嗅探结果（由设置页开关控制，默认关闭即保持现状）
    /** 是否在每次页面加载前清空上一轮嗅探结果，由设置页开关实时同步 */
    private var clearSniffOnPageLoad = AppPreferences.DEFAULT_CLEAR_SNIFF_ON_PAGE_LOAD
    /**
     * 已捕获 URL 集合，按标签 ID 分组
     *
     * 作用是对同一个标签内重复上报的地址做去重：
     * 同一段视频可能被 DOM 监听与网络拦截同时上报，也可能因页面重绘被重复上报，
     * 若不去重会在嗅探结果列表里出现多条完全相同的条目。
     * 使用 ConcurrentHashMap 是因为写入可能来自 WebView 的回调线程。
     */
    private val capturedUrls = java.util.concurrent.ConcurrentHashMap<String, MutableSet<String>>()
    // 防止 shouldInterceptRequest 高频调用导致主线程过载
    /**
     * 嗅探节流表：记录每个 URL 最近一次被处理的时间戳
     *
     * shouldInterceptRequest 在一次页面加载中可能被调用成百上千次（含静态资源），
     * 若每次都对 M3U8 做一次网络解析，会迅速打满连接池并卡顿界面。
     * 因此对同一 URL 设置 [SNIFF_THROTTLE_MS] 的冷却窗口。
     */
    private val sniffThrottle = java.util.concurrent.ConcurrentHashMap<String, Long>()

    /**
     * 加载看门狗协程表：按标签 ID 记录当前的超时定时任务
     *
     * 作用是在 WebView 回调缺失（onPageFinished 未触发）时兜底解除加载态，
     * 避免界面永久停留在「页面加载中」的转圈状态。
     * 每个标签同时最多只保留一个定时任务，新加载周期会覆盖旧任务。
     */
    private val loadingWatchdogJobs = java.util.concurrent.ConcurrentHashMap<String, kotlinx.coroutines.Job>()

    /**
     * 判断某个 URL 当前是否允许进入嗅探流程（节流判定）
     *
     * @param url 待判定的资源地址
     * @return true 表示允许处理；false 表示处于冷却窗口内，直接丢弃
     */
    private fun shouldProcessSniff(url: String): Boolean {
        val now = System.currentTimeMillis()
        val lastTime = sniffThrottle[url]
        // 冷却窗口内重复上报，直接丢弃
        if (lastTime != null && now - lastTime < SNIFF_THROTTLE_MS) return false
        sniffThrottle[url] = now
        // 清理过期条目（避免内存泄漏，最多保留 200 条）
        if (sniffThrottle.size > 200) {
            // 只保留「两个冷却窗口内」的活跃记录，其余全部清掉，防止长期浏览导致 Map 无限增长
            val expireTime = now - SNIFF_THROTTLE_MS * 2
            sniffThrottle.entries.removeIf { it.value < expireTime }
        }
        return true
    }

    /**
     * 获取指定标签的「已捕获 URL 集合」，不存在则创建
     *
     * 使用 synchronizedSet 包装：写入可能来自多个 WebView 回调线程，
     * 必须保证 add/remove/clear 的线程安全。
     *
     * @param tabId 目标标签 ID，null 时取当前活跃标签
     * @return 该标签对应的可变集合（tabId 与活跃标签均缺失时返回一个临时空集合，不参与去重）
     */
    private fun getCapturedUrls(tabId: String?): MutableSet<String> {
        val id = tabId ?: _state.value.activeTabId ?: return mutableSetOf()
        return capturedUrls.getOrPut(id) { java.util.Collections.synchronizedSet(mutableSetOf()) }
    }

    /** 注入的 JS 执行器：由 UI 层把「在 WebView 中执行脚本」的能力交给 VM */
    private var jsExecutor: ((String) -> Unit)? = null
    /** 注入的 WebView 动作执行器：接收 back/forward/reload 等字符串指令 */
    private var webviewAction: ((String) -> Unit)? = null

    /**
     * 注册 JS 执行器
     *
     * 采用「回调注入」而不是直接持有 WebView，使 VM 与 Android View 解耦：
     * VM 只负责决定「何时执行哪段脚本」，具体执行由 UI 层提供。
     * 传入 null 可用于在界面销毁时断开引用，防止内存泄漏。
     *
     * @param executor 执行单条 JS 代码的回调，null 表示解除注册
     */
    fun registerJsExecutor(executor: ((String) -> Unit)?) {
        jsExecutor = executor
    }

    /**
     * 注册 WebView 动作执行器
     *
     * @param action 接收 "back"/"forward"/"reload" 等指令的回调，null 表示解除注册
     */
    fun registerWebviewAction(action: ((String) -> Unit)?) {
        webviewAction = action
    }

    /** 后退一页：仅发出指令，实际导航由 UI 层的 WebView 执行 */
    fun goBack() {
        webviewAction?.invoke("back")
    }

    /** 前进一页：仅发出指令，实际导航由 UI 层的 WebView 执行 */
    fun goForward() {
        webviewAction?.invoke("forward")
    }

    /**
     * 重新加载当前页面（下拉刷新 / 刷新按钮 / 重复输入同一地址的统一入口）
     *
     * 为什么不直接复用 [loadUrl]：
     * loadUrl 会把标签的 url 改成目标地址，而界面侧是依据「activeTabId + url」这个 key
     * 去驱动 WebView 加载的。当地址与当前页面完全一致时 key 没有变化，
     * WebView 收不到任何加载指令，但 loadUrl 已经把 isLoading 置为 true，
     * 结果就是进度条与遮罩一直挂着，直到看门狗 15 秒超时才恢复 —— 也就是用户看到的「一直转圈」。
     * 因此这里改为直接向 WebView 下发 reload 指令，由 WebView 自己产生 onPageStarted 回调，
     * 加载态与看门狗都由正常回调链路来收敛。
     */
    fun reloadCurrentPage() {
        // 新标签页没有真实页面，刷新无意义
        if (_state.value.currentUrl.isBlank()) return
        // 先进入加载态并启动看门狗：reload 同样可能因为页面挂起而不回调 onPageFinished
        updateActiveTab { tab -> if (tab.isLoading) tab else tab.copy(isLoading = true) }
        startLoadingWatchdog()
        webviewAction?.invoke("reload")
    }

    init {
        // 加载书签：直接订阅 DAO 的 Flow，任何增删改都会自动推送到界面
        viewModelScope.launch {
            bookmarkDao.getAll().collect { list ->
                _bookmarks.value = list
            }
        }
        // 修复旧书签的 Google S2 favicon URL（迁移至 DuckDuckGo）
        // Google 的 S2 图标服务在部分网络环境下不可用，历史版本曾使用该地址，
        // 这里在启动时一次性做数据迁移，把旧记录统一改写为 DuckDuckGo 图标源
        viewModelScope.launch {
            val bookmarks = bookmarkDao.getAllOnce()
            for (bm in bookmarks) {
                if (bm.faviconUrl.contains("googleusercontent.com/s2/favicons")) {
                    val newUrl = generateFaviconUrl(bm.url)
                    if (newUrl.isNotEmpty()) {
                        bookmarkDao.updateFavicon(bm.id, newUrl)
                    }
                }
            }
        }
        // 加载 SSL 严格模式配置：写入 State 而非局部变量，因为界面需要据此展示当前状态
        viewModelScope.launch {
            settingsRepository.browserSslStrict.collect { strict ->
                _state.update { it.copy(sslStrictMode = strict) }
            }
        }
        // 加载最短视频时长过滤配置
        // 该值被嗅探流程高频读取，因此缓存到成员变量，避免每次嗅探都去读 DataStore
        viewModelScope.launch {
            settingsRepository.minVideoDuration.collect { duration ->
                minVideoDuration = duration
            }
        }
        // 加载"按页面标题命名"配置，控制文件名生成策略
        viewModelScope.launch {
            settingsRepository.nameByPageTitle.collect { enabled ->
                nameByPageTitle = enabled
            }
        }
        // 订阅「页面加载前清空嗅探结果」开关，供 onPageStarted 决定是否清空上一轮结果
        viewModelScope.launch {
            settingsRepository.clearSniffOnPageLoad.collect { enabled ->
                clearSniffOnPageLoad = enabled
            }
        }
        // 历史记录列表订阅：关键字为空时展示全部，非空时按标题/地址模糊匹配
        // 使用防抖避免每输入一个字符就触发一次数据库查询
        // flatMapLatest 保证「新关键字到来时取消上一次尚未完成的查询」，避免旧结果覆盖新结果
        viewModelScope.launch {
            _historyQuery
                .debounce(HISTORY_SEARCH_DEBOUNCE_MS)
                .flatMapLatest { keyword ->
                    val trimmed = keyword.trim()
                    if (trimmed.isEmpty()) {
                        // 空关键字 → 展示全量历史
                        historyDao.getAll()
                    } else {
                        // 非空 → LIKE 模糊匹配（DAO 内部同时匹配标题与地址）
                        historyDao.search("%$trimmed%")
                    }
                }
                .collect { list ->
                    _history.value = list
                }
        }
        // 订阅全局裁剪设置，供嗅探弹窗展示"跟随全局"的实际生效值
        viewModelScope.launch {
            settingsRepository.trimStartSeconds.collect { seconds ->
                _state.update { it.copy(globalTrimStartSeconds = seconds) }
            }
        }
        // 恢复标签页：应用启动时从 DataStore 读取上次序列化的标签快照
        viewModelScope.launch {
            val json = settingsRepository.browserTabs.firstOrNull()
            if (json != null) {
                val restored = deserializeTabs(json)
                if (restored != null) {
                    // 反序列化成功：还原标签列表与活跃标签，并根据活跃标签是否为空白页决定初始模式
                    _state.update {
                        it.copy(
                            tabs = restored.first,
                            activeTabId = restored.second,
                            mode = if (restored.first.find { t -> t.id == restored.second }?.isNewTab != false) {
                                BrowserMode.NEW_TAB
                            } else {
                                BrowserMode.BROWSING
                            }
                        )
                    }
                }
            }
        }
        // 标签页变化时自动持久化
        // 用 lastSavedTabsJson 做「内容级」去重：State 中很多字段（日志、加载状态）与标签无关，
        // 若无条件写入 DataStore 会在每次加载状态变化时都触发一次磁盘写入
        var lastSavedTabsJson: String? = null
        viewModelScope.launch {
            _state.collect { state ->
                val json = serializeTabs(state.tabs, state.activeTabId)
                if (json != lastSavedTabsJson) {
                    lastSavedTabsJson = json
                    settingsRepository.setBrowserTabs(json)
                }
            }
        }
    }

    // ==================== 标签页管理 ====================

    /**
     * 新建标签页并立即切换到该标签
     *
     * 新标签页初始状态为空白页（mode = NEW_TAB），不加载任何网址，
     * 由用户在地址栏输入或点击常用站点后才进入 BROWSING 模式。
     */
    fun newTab() {
        val newTab = Tab()
        _state.update {
            it.copy(
                tabs = it.tabs + newTab,
                activeTabId = newTab.id,
                mode = BrowserMode.NEW_TAB
            )
        }
    }

    /**
     * 关闭指定标签页
     *
     * 处理逻辑：
     * 1. 关闭的是最后一个标签 → 自动新建一个空白标签，保证界面始终有内容可展示；
     * 2. 关闭的是当前活跃标签 → 优先切换到左侧相邻标签（左侧没有则取第一个），
     *    这与主流浏览器「关闭后停留在原位置」的交互习惯一致；
     * 3. 关闭的是后台标签 → 保持当前活跃标签不变，面板开合状态也不变。
     *
     * 关闭后同步清除该标签的去重集合（capturedUrls），
     * 避免标签 ID 复用或长期运行导致集合不断堆积。
     *
     * @param tabId 要关闭的标签 ID
     */
    fun closeTab(tabId: String) {
        _state.update { state ->
            val newTabs = state.tabs.filter { it.id != tabId }
            val isActiveTab = tabId == state.activeTabId

            if (newTabs.isEmpty()) {
                // 最后一个标签被关闭：补一个空白标签，避免出现「无标签可展示」的空状态
                val newTab = Tab()
                state.copy(
                    tabs = listOf(newTab),
                    activeTabId = newTab.id,
                    mode = BrowserMode.NEW_TAB,
                    isTabManagerOpen = false
                )
            } else {
                // 计算关闭后的新活跃标签
                val newActiveTabId = if (isActiveTab) {
                    val index = state.tabs.indexOfFirst { it.id == tabId }
                    // 优先回到左侧相邻标签（index-1），若关闭的是第一个则回到新列表的首个
                    val newIndex = if (index > 0) index - 1 else 0
                    newTabs[newIndex].id
                } else {
                    // 关闭的是后台标签，活跃标签不变
                    state.activeTabId
                }

                state.copy(
                    tabs = newTabs,
                    activeTabId = newActiveTabId,
                    // 仅当活跃标签被关闭时才需要重新判定模式；否则沿用原模式
                    mode = if (isActiveTab) {
                        if (newTabs.find { it.id == newActiveTabId }?.isNewTab == true) {
                            BrowserMode.NEW_TAB
                        } else {
                            BrowserMode.BROWSING
                        }
                    } else {
                        state.mode
                    },
                    // 活跃标签被关闭时顺手收起标签管理面板，避免面板中残留已失效的标签项
                    isTabManagerOpen = if (isActiveTab) false else state.isTabManagerOpen
                )
            }
        }
        // 清除该标签的去重集合，防止长期运行后内存中堆积无效条目
        capturedUrls.remove(tabId)
        // 同时取消该标签的加载看门狗：标签已销毁，定时任务再改写状态没有任何意义，
        // 留着只会持续占用一个协程
        loadingWatchdogJobs.remove(tabId)?.cancel()
    }

    /**
     * 关闭全部标签页
     *
     * 与逐个 closeTab 的区别：这里一次性重建为单个空白标签，
     * 同时清空全部去重集合与节流表，语义上等价于「重置浏览器」。
     */
    fun closeAllTabs() {
        val newTab = Tab()
        _state.update {
            it.copy(
                tabs = listOf(newTab),
                activeTabId = newTab.id,
                mode = BrowserMode.NEW_TAB,
                isTabManagerOpen = false
            )
        }
        // 全部标签关闭，去重集合整体失效，直接清空
        capturedUrls.clear()
        // 同步取消全部加载看门狗：所有标签都已销毁，残留的定时任务只会白白唤醒
        loadingWatchdogJobs.values.forEach { it.cancel() }
        loadingWatchdogJobs.clear()
    }

    /**
     * 切换到指定标签页
     *
     * 不再强制把目标标签的 isLoading 置为 true：
     * 早期实现为了「避免切回时看到白屏」而主动进入加载态，但这会引入一个严重问题——
     * 切换标签并不会重新加载页面（WebView 实例与页面内容都还在），
     * 因此不会产生新的 onPageStarted/onPageFinished 回调，
     * 被强制置为 true 的 isLoading 没有任何回调可以把它重置回 false，
     * 界面就会永久停留在「页面加载中」的转圈状态。
     * 现在改为完全依赖标签自身的真实加载状态：
     * - 该标签确实还在加载 → 它自己的 onPageStarted 已经置过 isLoading=true，遮罩照常显示；
     * - 该标签早已加载完成 → 页面内容仍在 WebView 中，直接显示即可，不需要任何遮罩。
     *
     * 同时收起标签管理面板与嗅探面板，因为这两个面板都与「当前标签」强相关，
     * 切换后继续展开会展示旧标签的数据，容易造成误操作。
     *
     * @param tabId 目标标签 ID，不存在时忽略本次切换
     */
    fun switchTab(tabId: String) {
        _state.update { state ->
            val tab = state.tabs.find { it.id == tabId } ?: return@update state
            state.copy(
                activeTabId = tabId,
                // 依据目标标签是否为空白页决定模式
                mode = if (tab.isNewTab) BrowserMode.NEW_TAB else BrowserMode.BROWSING,
                isTabManagerOpen = false,
                isSnifferPanelOpen = false
            )
        }
    }

    /** 切换标签管理面板的展开状态 */
    fun toggleTabManager() {
        _state.update {
            it.copy(isTabManagerOpen = !it.isTabManagerOpen)
        }
    }

    /** 关闭标签管理面板 */
    fun closeTabManager() {
        _state.update {
            it.copy(isTabManagerOpen = false)
        }
    }

    // ==================== 书签管理 ====================

    /** 切换书签管理面板的展开状态 */
    fun toggleBookmarkManager() {
        _state.update {
            it.copy(isBookmarkManagerOpen = !it.isBookmarkManagerOpen)
        }
    }

    /** 关闭书签管理面板 */
    fun closeBookmarkManager() {
        _state.update {
            it.copy(isBookmarkManagerOpen = false)
        }
    }

    /**
     * 收藏/取消收藏当前页面
     *
     * 采用「先查库再判断」的方式而不是依赖 Tab 上的 isBookmarked 字段：
     * 该字段可能与数据库实际状态不同步（例如在别处删除了书签），
     * 以数据库为准可以避免出现「重复插入同一 URL」的情况。
     *
     * 标题取值优先级：页面标题 → 域名 → 完整 URL，
     * 保证收藏项在列表里总有可读的展示名。
     * 标题长度截断到 [MAX_TITLE_LENGTH]，防止超长标题撑坏界面布局与数据库体积。
     */
    fun toggleBookmark() {
        val tab = _state.value.activeTab ?: return
        // 空白页没有可收藏的地址
        if (tab.url.isEmpty()) return

        viewModelScope.launch {
            val isCurrentlyBookmarked = bookmarkDao.existsByUrl(tab.url)
            if (isCurrentlyBookmarked) {
                bookmarkDao.deleteByUrl(tab.url)
            } else {
                // 标题兜底链：页面标题 → host → 完整 URL
                val title = tab.title.ifEmpty {
                    Uri.parse(tab.url).host ?: tab.url
                }
                val faviconUrl = generateFaviconUrl(tab.url)
                bookmarkDao.insert(
                    BookmarkEntity(
                        url = tab.url,
                        title = title.take(MAX_TITLE_LENGTH),
                        faviconUrl = faviconUrl
                    )
                )
            }
            // 数据库操作成功后同步刷新 Tab 上的收藏状态，驱动按钮样式变化
            updateActiveTab { it.copy(isBookmarked = !isCurrentlyBookmarked) }
        }
    }

    /**
     * 按 URL 删除书签
     *
     * 若删除的正是当前页面地址，同步把当前标签的收藏状态置为 false，
     * 否则收藏按钮会一直显示「已收藏」，点击时又变成新增，行为与视觉不一致。
     *
     * @param url 要删除的书签地址
     */
    fun removeBookmark(url: String) {
        viewModelScope.launch {
            bookmarkDao.deleteByUrl(url)
            val currentUrl = _state.value.currentUrl
            if (currentUrl == url) {
                updateActiveTab { it.copy(isBookmarked = false) }
            }
        }
    }

    /**
     * 按主键删除书签（书签管理面板中使用）
     *
     * 与 removeBookmark 的区别：面板中以 ID 定位记录更精确，
     * 可避免同一 URL 存在多条记录时误删全部。
     *
     * @param id 书签主键
     */
    fun removeBookmarkById(id: Long) {
        viewModelScope.launch {
            val bookmark = _bookmarks.value.find { it.id == id }
            bookmark?.let {
                bookmarkDao.deleteById(id)
                val currentUrl = _state.value.currentUrl
                // 删除的是当前页面 → 同步收藏状态
                if (currentUrl == it.url) {
                    updateActiveTab { tab -> tab.copy(isBookmarked = false) }
                }
            }
        }
    }

    /**
     * 编辑书签的标题与地址
     *
     * 采用「按字段差异更新」而不是整行覆盖：
     * 1. 只有标题变化才更新标题，减少不必要的数据库写入；
     * 2. 地址变化时必须同时重算 favicon：
     *    图标源是按 host 拼装的，地址变了图标必然失效，
     *    若不更新会继续显示旧站点的图标，造成视觉误导。
     *
     * @param id 书签主键
     * @param newTitle 新标题
     * @param newUrl 新地址
     */
    fun updateBookmark(id: Long, newTitle: String, newUrl: String) {
        viewModelScope.launch {
            val oldBookmark = _bookmarks.value.find { it.id == id }
            if (oldBookmark != null) {
                if (oldBookmark.title != newTitle) {
                    bookmarkDao.updateTitle(id, newTitle)
                }
                if (oldBookmark.url != newUrl) {
                    bookmarkDao.updateUrl(id, newUrl)
                    // 地址变更 → 重新生成图标地址
                    val faviconUrl = generateFaviconUrl(newUrl)
                    bookmarkDao.updateFavicon(id, faviconUrl)
                }
            }
        }
    }

    /**
     * 手动新增书签
     *
     * 用户输入的地址可能缺少协议头（如直接输入 example.com），
     * 这里统一补全为 https://，避免保存后点击无法打开。
     *
     * @param title 书签标题（过长会被截断）
     * @param url 书签地址（可省略协议头）
     */
    fun addBookmark(title: String, url: String) {
        viewModelScope.launch {
            // 协议头补全：缺少 http/https 时统一按 https 处理
            val finalUrl = if (!url.startsWith("http://") && !url.startsWith("https://")) {
                "https://$url"
            } else {
                url
            }
            val faviconUrl = generateFaviconUrl(finalUrl)
            bookmarkDao.insert(
                BookmarkEntity(
                    url = finalUrl,
                    title = title.take(MAX_TITLE_LENGTH),
                    faviconUrl = faviconUrl
                )
            )
        }
    }

    /**
     * 批量删除选中的书签
     *
     * 逐条删除是为了在删除过程中同步判断「被删的是否是当前页面」，
     * 以便及时更新收藏按钮状态；若用批量 SQL 删除，
     * 就失去了与当前页面地址比对的机会。
     *
     * @param selectedIds 选中的书签主键集合
     */
    fun deleteSelectedBookmarks(selectedIds: Set<Long>) {
        viewModelScope.launch {
            selectedIds.forEach { id ->
                bookmarkDao.deleteById(id)
                val bookmark = _bookmarks.value.find { it.id == id }
                bookmark?.let {
                    val currentUrl = _state.value.currentUrl
                    if (currentUrl == it.url) {
                        updateActiveTab { tab -> tab.copy(isBookmarked = false) }
                    }
                }
            }
        }
    }

    /**
     * 从书签面板点击书签，在当前标签页打开
     *
     * 打开后自动收起书签面板，让用户立刻看到网页内容。
     *
     * @param url 书签地址
     */
    fun loadBookmark(url: String) {
        loadUrl(url)
        closeBookmarkManager()
    }

    // ==================== 历史记录管理 ====================

    /**
     * 打开/关闭历史记录管理面板
     */
    fun toggleHistoryManager() {
        _state.update { it.copy(isHistoryManagerOpen = !it.isHistoryManagerOpen) }
    }

    /**
     * 关闭历史记录管理面板
     */
    fun closeHistoryManager() {
        _state.update { it.copy(isHistoryManagerOpen = false) }
    }

    /**
     * 更新历史记录搜索关键字
     * 关键字会在防抖后触发数据库模糊查询（同时匹配标题与地址）
     * @param keyword 用户输入的搜索内容，空字符串表示恢复展示全部记录
     */
    fun setHistoryQuery(keyword: String) {
        _historyQuery.value = keyword
    }

    /**
     * 记录一次页面访问
     * 仅记录 http/https 地址，同一地址重复访问时更新访问时间与标题（由 REPLACE 策略保证）
     * @param url 页面地址
     * @param title 页面标题，为空时回退展示地址
     */
    fun recordHistory(url: String, title: String) {
        // 过滤非网页地址（about:blank、file:// 等），避免污染历史列表
        if (!url.startsWith("http://") && !url.startsWith("https://")) return
        viewModelScope.launch {
            try {
                // 标题可能为空（页面尚未上报标题），此处保留空字符串，由界面层用地址兜底展示
                historyDao.upsert(
                    HistoryEntity(
                        url = url,
                        title = title.trim().take(MAX_TITLE_LENGTH),
                        visitedAt = System.currentTimeMillis()
                    )
                )
                // 超出上限时裁剪最旧记录，保证历史表体积可控
                if (historyDao.count() > MAX_HISTORY_COUNT) {
                    historyDao.trimTo(MAX_HISTORY_COUNT)
                }
            } catch (_: Exception) {
                // 历史记录写入失败不影响正常浏览，静默忽略
            }
        }
    }

    /**
     * 删除单条历史记录
     * @param id 历史记录主键
     */
    fun deleteHistory(id: Long) {
        viewModelScope.launch { historyDao.deleteById(id) }
    }

    /**
     * 批量删除历史记录
     * @param ids 选中的历史记录主键集合
     */
    fun deleteSelectedHistory(ids: Set<Long>) {
        if (ids.isEmpty()) return
        viewModelScope.launch { historyDao.deleteByIds(ids.toList()) }
    }

    /**
     * 清空全部历史记录
     */
    fun clearHistory() {
        viewModelScope.launch { historyDao.clearAll() }
    }

    /**
     * 在当前标签页打开历史记录
     * @param url 目标地址
     */
    fun openHistoryInCurrentTab(url: String) {
        loadUrl(url)
        closeHistoryManager()
    }

    /**
     * 在新标签页打开历史记录
     * 复用 openLinkInNewTab 的流程：新建标签后加载目标地址
     * @param url 目标地址
     */
    fun openHistoryInNewTab(url: String) {
        newTab()
        loadUrl(url)
        closeHistoryManager()
    }

    // ==================== URL 和导航 ====================

    /**
     * 在当前标签页加载指定地址
     *
     * 这是「进入浏览状态」的唯一入口，做了以下几件事：
     * 1. 协议头补全：用户可能只输入域名，统一补成 https://；
     * 2. 清空该标签的已捕获集合：新页面必然产生新的媒体请求，
     *    若保留旧集合，新页面若引用同一地址会被去重逻辑拦截而漏抓；
     * 3. 重置标签状态：清空 URL/标题/嗅探结果/进度，把嗅探状态拨回 IDLE，
     *    保证界面不会在新页面加载期间还展示上一页的视频列表；
     * 4. 清空日志并匹配站点配置：日志属于「单页」上下文，
     *    站点配置决定了该站点的嗅探策略与广告规则；
     * 5. 异步解析域名绑定的嗅探模式：
     *    优先级为「书签绑定的模式 > 站点内置配置 > 保持全局当前模式」，
     *    让用户在设置页为某域名指定的策略能真正在打开该站点时自动生效。
     *
     * @param url 目标地址，可省略协议头；空白字符串直接忽略
     */
    fun loadUrl(url: String) {
        // 空地址不处理，避免 WebView 加载空白页产生无意义的回调
        if (url.isBlank()) return

        // 协议头补全
        val finalUrl = if (!url.startsWith("http://") && !url.startsWith("https://")) {
            "https://$url"
        } else {
            url
        }

        // 目标地址与当前页面完全一致时，走「重新加载」而不是走「导航」：
        // 导航路径会改写 url 但值不变，驱动 WebView 的 key 也就不会变化，
        // WebView 不会收到加载指令，isLoading 却已被置为 true，界面会一直转圈。
        if (finalUrl == _state.value.currentUrl) {
            reloadCurrentPage()
            return
        }

        // 新页面开始，清空该标签的去重集合，允许新页面重新捕获相同地址
        getCapturedUrls(_state.value.activeTabId).clear()
        // 清空上一页面的调试日志：日志按页面隔离，避免不同页面的记录混在一起
        clearLogs()

        _state.update { state ->
            val updatedTabs = state.tabs.map { tab ->
                if (tab.id == state.activeTabId) {
                    // 重置标签的浏览与嗅探上下文
                    tab.copy(
                        url = finalUrl,
                        isLoading = true,          // 立即进入加载态，显示进度
                        title = "",                // 标题由页面加载后回填
                        sniffedLinks = emptyList(), // 清空上一页的嗅探结果
                        sniffState = SniffState.IDLE,
                        sniffProgress = ""
                    )
                } else {
                    tab
                }
            }
            state.copy(
                tabs = updatedTabs,
                mode = BrowserMode.BROWSING,
                siteConfig = SiteConfigs.getConfig(finalUrl)         // 匹配站点专属配置
            )
        }

        // 主动进入加载态后同样需要看门狗兜底：
        // 若 WebView 因地址非法、被系统拦截等原因完全没有产生回调，
        // 没有看门狗的话这里设置的 isLoading=true 将永远无法被重置
        startLoadingWatchdog()

        // 查找域名对应的嗅探模式绑定
        // 优先级：书签绑定 > 站点配置 > 全局设置（保留当前模式）
        viewModelScope.launch {
            val matchingBookmark = findBookmarkForDomain(finalUrl)
            if (matchingBookmark != null && matchingBookmark.sniffMode.isNotEmpty()) {
                // valueOf 可能因历史数据中出现未知枚举名而抛异常，这里兜底为 null
                val mode = try {
                    SniffMode.valueOf(matchingBookmark.sniffMode)
                } catch (_: Exception) {
                    null
                }
                mode?.let {
                    _state.update { state -> state.copy(sniffMode = it) }
                    addLog("应用书签嗅探模式: ${it.label}")
                }
            } else {
                // 无书签绑定时，尝试站点配置的默认嗅探模式
                val siteMode = _state.value.siteConfig?.sniffMode?.let { name ->
                    try { SniffMode.valueOf(name) } catch (_: Exception) { null }
                }
                if (siteMode != null) {
                    _state.update { state -> state.copy(sniffMode = siteMode) }
                    addLog("应用站点嗅探模式: ${siteMode.label}")
                }
            }
        }
    }

    /**
     * 回到新标签页（主页）
     *
     * 仅重置地址与标题，不清空 tabs 列表，也不重置嗅探结果：
     * 用户点主页后再次回到该站点时，仍能看到之前的嗅探结果，
     * 这一行为符合「主页只是导航入口」的定位。
     */
    fun goHome() {
        // 回主页意味着放弃当前页面的加载流程：
        // 必须取消看门狗并清掉加载态，否则当前页面若正在加载，
        // 被遗留下来的 isLoading=true 会让顶部进度条与遮罩在新标签页上继续存在
        cancelLoadingWatchdog()
        _state.update { state ->
            val updatedTabs = state.tabs.map { tab ->
                if (tab.id == state.activeTabId) {
                    tab.copy(url = "", title = "新标签页", isLoading = false)
                } else {
                    tab
                }
            }
            state.copy(
                tabs = updatedTabs,
                mode = BrowserMode.NEW_TAB
            )
        }
    }

    /**
     * 页面开始加载回调
     * 若设置页开启了「页面加载前清空嗅探结果」，则在新页面开始时清空该标签已有的嗅探列表，
     * 避免上一次页面的结果与新页面的结果混在一起；未开启时保持原有行为不做清空
     * @param url 即将加载的页面地址
     * @param tabId 所属标签页，为空表示当前活跃标签
     */
    fun onPageStarted(url: String, tabId: String? = null) {
        // 按配置决定是否清空上一轮嗅探结果（默认关闭，保持现状）
        if (clearSniffOnPageLoad) {
            clearSniffedLinks(tabId)
        }
        updateActiveTab(tabId) { tab ->
            // 已处于加载态时原样返回：重定向链会连续触发多次 onPageStarted，
            // 若每次都 copy 出新实例，顶部进度条与遮罩会被反复重建
            if (tab.isLoading) tab else tab.copy(isLoading = true)
        }
        // 启动加载看门狗：保证任何异常情况下加载态都能收敛，不会一直转圈
        startLoadingWatchdog(tabId)
    }

    /**
     * 页面内容开始可见回调（onPageCommitVisible 的转发入口）
     *
     * 这是比 onPageFinished 更可靠的「用户已能看到页面」信号：
     * - onPageCommitVisible 在主框架首帧提交绘制时触发，此时页面内容已可见；
     * - onPageFinished 要等所有子资源（含埋点、图片、长时间挂起的请求）都结束才触发，
     *   部分站点（尤其是挂长连接或埋点永不返回的站点）会迟迟不触发，
     *   导致顶部进度条与加载遮罩一直停留在「加载中」。
     * 因此这里把它作为「提前解除加载态」的入口：只要页面已经可见，
     * 就不该再让用户看到整屏加载遮罩，后续的 onPageFinished 仍会照常刷新导航态与历史记录。
     *
     * @param url 已提交显示的页面地址
     * @param tabId 所属标签，null 表示当前活跃标签
     */
    fun onPageCommitVisible(url: String?, tabId: String? = null) {
        updateActiveTab(tabId) { tab ->
            // 仅在仍处于加载态时才改状态，避免无意义的 copy 造成一次无效状态更新
            if (tab.isLoading) tab.copy(isLoading = false) else tab
        }
        // 页面已可见，取消看门狗，避免它稍后再次改写状态
        cancelLoadingWatchdog(tabId)
    }

    /**
     * 页面加载完成回调
     * 刷新加载状态、书签状态，并写入浏览器历史记录
     * @param url 页面地址
     * @param tabId 所属标签页，为空表示当前活跃标签
     */
    fun onPageFinished(url: String, tabId: String? = null) {
        val targetId = tabId ?: _state.value.activeTabId
        // 取该标签当前标题用于历史记录，标题可能由 onPageTitleChanged 先行写入
        // 默认占位标题「新标签页」不视为有效标题，避免历史记录出现无意义的标题
        val title = _state.value.tabs.find { it.id == targetId }?.title
            ?.takeUnless { it.isBlank() || it == DEFAULT_TAB_TITLE }
            .orEmpty()
        updateActiveTab(tabId) { it.copy(isLoading = false, url = url) }
        // 加载已结束，看门狗没有继续存在的意义，及时取消避免多余协程
        cancelLoadingWatchdog(tabId)
        // 写入历史记录（仅 http/https 地址，内部已做过滤）
        recordHistory(url, title)
        viewModelScope.launch {
            val isBookmarked = bookmarkDao.existsByUrl(url)
            updateActiveTab(tabId) { it.copy(isBookmarked = isBookmarked) }
        }
    }

    /**
     * 页面加载失败回调（主框架 onReceivedError 的转发入口）
     *
     * 加载失败时 onPageFinished 在多数机型上仍会触发，但并不保证，
     * 因此这里主动解除加载态：让用户看到的是「失败提示」而不是一直转圈。
     *
     * @param tabId 所属标签，null 表示当前活跃标签
     */
    fun onPageLoadFailed(tabId: String? = null) {
        updateActiveTab(tabId) { tab ->
            if (tab.isLoading) tab.copy(isLoading = false) else tab
        }
        cancelLoadingWatchdog(tabId)
    }

    /**
     * 启动加载看门狗（默认 15 秒）
     *
     * 为什么需要它：isLoading 只在 onPageFinished 中被重置，
     * 而 onPageFinished 在以下场景并不可靠：
     * 1. SPA 站点通过 history.pushState 改变地址，不产生新的页面加载周期；
     * 2. 页面挂起长连接或埋点请求永不返回，加载周期迟迟不结束；
     * 3. 切换标签时我们主动把 isLoading 置为 true，但目标 WebView 可能并未真正重新加载；
     * 4. 重定向链中某一跳被系统取消，onPageFinished 不触发。
     * 上述任一情况都会让界面永久停留在「页面加载中」，也就是用户看到的「一直转圈」。
     * 看门狗到点后无条件把加载态收敛为 false，代价是极端情况下可能提前隐藏遮罩，
     * 但这远好于让用户面对一个永远转圈的界面。
     *
     * @param tabId 目标标签，null 表示当前活跃标签
     */
    private fun startLoadingWatchdog(tabId: String? = null) {
        val targetId = tabId ?: _state.value.activeTabId
        // 同一标签重复进入加载时，先取消上一个看门狗，保证「一个加载周期只有一个定时器」
        loadingWatchdogJobs.remove(targetId)?.cancel()
        loadingWatchdogJobs[targetId] = viewModelScope.launch {
            kotlinx.coroutines.delay(LOADING_WATCHDOG_TIMEOUT_MS)
            val tab = _state.value.tabs.find { it.id == targetId }
            if (tab != null && tab.isLoading) {
                updateActiveTab(targetId) { it.copy(isLoading = false) }
                addLog("加载超时（${LOADING_WATCHDOG_TIMEOUT_MS / 1000}秒），已自动结束加载状态")
            }
            loadingWatchdogJobs.remove(targetId)
        }
    }

    /**
     * 取消指定标签的加载看门狗
     *
     * @param tabId 目标标签，null 表示当前活跃标签
     */
    private fun cancelLoadingWatchdog(tabId: String? = null) {
        val targetId = tabId ?: _state.value.activeTabId
        loadingWatchdogJobs.remove(targetId)?.cancel()
    }

    /**
     * 同步 WebView 的前进/后退能力到状态
     *
     * WebView 每次页面变化都会回调 canGoBack/canGoForward，
     * 这里只做状态镜像，由界面据此启用或禁用对应按钮。
     *
     * @param canGoBack 是否可后退
     * @param canGoForward 是否可前进
     * @param tabId 所属标签，null 表示当前活跃标签
     */
    fun updateNavigationState(canGoBack: Boolean, canGoForward: Boolean, tabId: String? = null) {
        updateActiveTab(tabId) { tab ->
            // 值未变化时原样返回旧实例：避免产生一次「内容相同」的假状态更新，
            // 否则每次 WebView 回调都会触发一次整页重组
            if (tab.canGoBack == canGoBack && tab.canGoForward == canGoForward) tab
            else tab.copy(canGoBack = canGoBack, canGoForward = canGoForward)
        }
    }

    /**
     * 页面标题变化回调
     *
     * 过滤空白标题：部分页面会在加载中先上报空标题，
     * 若直接覆盖会让地址栏标题闪烁；空标题时保留上一次有效标题。
     *
     * @param title 新标题
     * @param tabId 所属标签，null 表示当前活跃标签
     */
    fun onPageTitleChanged(title: String, tabId: String? = null) {
        if (title.isNotBlank()) {
            updateActiveTab(tabId) { tab ->
                // 标题未变化时原样返回：WebView 在页面加载过程中会反复上报同一个标题，
                // 若每次都 copy 出新实例，标签栏与地址栏就会被无意义地反复重组
                if (tab.title == title) tab else tab.copy(title = title)
            }
        }
    }

    /**
     * 对指定标签（默认当前活跃标签）应用一次不可变变换
     *
     * 这是本类修改单个标签状态的统一入口：
     * 内部重新生成 tabs 列表（只替换目标标签，其余保持原引用），
     * 保证 Compose 端能通过引用相等快速跳过未变化项的渲染。
     *
     * @param tabId 目标标签 ID，null 时使用当前活跃标签
     * @param transform 针对目标标签的变换函数
     */
    private fun updateActiveTab(tabId: String? = null, transform: (Tab) -> Tab) {
        _state.update { state ->
            val targetId = tabId ?: state.activeTabId
            val oldTabs = state.tabs
            // 用「引用是否变化」判断本次更新是否真的修改了内容：
            // Tab 是不可变数据类，transform 只在需要修改时用 copy() 产生新实例，
            // 未修改时原样返回旧实例。因此逐项比较引用即可得出结论，
            // 不必走 data class 的深度 equals（后者会逐个字段比较，嗅探列表很长时开销可观）。
            var changed = false
            val updatedTabs = ArrayList<Tab>(oldTabs.size)
            for (tab in oldTabs) {
                val newTab = if (tab.id == targetId) transform(tab) else tab
                if (newTab !== tab) changed = true
                updatedTabs.add(newTab)
            }
            // 没有任何标签发生变化时返回原状态实例：
            // StateFlow 用引用相等判断是否向下游发射，返回同一实例可完全跳过这次重组。
            // 加载看门狗、onPageCommitVisible、书签状态回填等场景会频繁进入本方法，
            // 若每次都无条件 state.copy(tabs = 新列表)，就会产生大量「内容没变」的假更新，
            // 白白触发整条 UI 重组链路，这是此前渲染偏慢的来源之一。
            if (!changed) state else state.copy(tabs = updatedTabs)
        }
    }

    // ==================== 嗅探处理 ====================

    /**
     * 处理来自 JS 注入脚本的 M3U8 嗅探回调（DOM 来源）
     *
     * 完整流程：
     * 1. 节流判定 + 去重判定：避免同一地址被重复解析；
     * 2. 非 M3U8 地址分流：直接创建链接条目，跳过解析器；
     * 3. M3U8 地址：先置为 SCANNING 并启动 20 秒超时监控，
     *    再异步解析（解析过程含网络请求，不能阻塞回调线程）；
     * 4. 解析结束后统一更新嗅探结果状态；
     * 5. 解析异常时不清空已有结果：
     *    若此前已抓到其他链接，仍按 FOUND 处理，避免「一个地址失败导致整页结果消失」。
     *
     * @param url 被嗅探到的媒体地址
     * @param headers 页面侧提供的请求头（referer/origin 等，用于绕过防盗链）
     * @param source 嗅探来源，默认 DOM
     * @param tabId 所属标签，null 表示当前活跃标签
     */
    fun onM3u8Sniffed(url: String, headers: Map<String, String>, source: SniffSource = SniffSource.DOM, tabId: String? = null) {
        // 节流：同一地址在冷却窗口内重复上报直接丢弃
        if (!shouldProcessSniff(url)) return
        val captured = getCapturedUrls(tabId)
        // 去重：该标签已捕获过该地址则跳过
        if (url.isBlank() || url in captured) return
        captured.add(url)

        // 非 M3U8 媒体资源直接创建链接，跳过 M3U8 解析
        if (!url.contains(".m3u8", ignoreCase = true)) {
            addDirectMediaLink(url, headers, source, tabId)
            return
        }

        // 设置嗅探状态为 SCANNING
        updateActiveTab(tabId) { it.copy(sniffState = SniffState.SCANNING, sniffProgress = "正在解析链接...", sniffFailureReason = "") }
        // 启动超时检测：防止解析挂起导致界面一直停留在「正在嗅探」
        startSniffTimeoutCheck(tabId)

        viewModelScope.launch {
            try {
                parseM3u8Link(url, null, headers, source, tabId)
                updateSniffResultState(tabId)
            } catch (e: Exception) {
                addLog("解析失败: ${e.message}")
                updateActiveTab(tabId) { tab ->
                    tab.copy(
                        // 已有结果时保持 FOUND，避免因单个地址失败而让整页结果「变空」
                        sniffState = if (tab.sniffedLinks.isNotEmpty()) SniffState.FOUND else SniffState.EMPTY,
                        sniffProgress = if (tab.sniffedLinks.isEmpty()) "解析失败" else "发现 ${tab.sniffedLinks.size} 个链接",
                        sniffFailureReason = if (tab.sniffedLinks.isEmpty()) "M3U8 解析失败: ${e.message?.take(100)}" else ""
                    )
                }
            }
        }
    }

    /**
     * 处理来自网络拦截（shouldInterceptRequest）的 M3U8 嗅探回调
     *
     * 与 [onM3u8Sniffed] 的区别仅在于两点：
     * 1. 请求头需要从 URL 自行推导（网络层拿不到页面上下文，只能按 URL 拼 referer/origin）；
     * 2. 来源标记为 [SniffSource.NETWORK]，便于界面区分「这条是 JS 报上来的还是网络拦到的」。
     *
     * 其余流程（节流、去重、SCANNING 状态、超时监控、异常降级）完全一致。
     *
     * @param url 被拦截到的媒体地址
     * @param tabId 所属标签，null 表示当前活跃标签
     */
    fun onNetworkM3u8Sniffed(url: String, tabId: String? = null) {
        if (!shouldProcessSniff(url)) return
        val captured = getCapturedUrls(tabId)
        if (url.isBlank() || url in captured) return
        captured.add(url)

        // 网络层没有页面上下文，只能按 URL 推导 referer/origin
        val headers = extractHeadersFromUrl(url)

        // 设置嗅探状态为 SCANNING
        updateActiveTab(tabId) { it.copy(sniffState = SniffState.SCANNING, sniffProgress = "正在解析链接...", sniffFailureReason = "") }
        // 启动超时检测
        startSniffTimeoutCheck(tabId)

        viewModelScope.launch {
            try {
                parseM3u8Link(url, null, headers, SniffSource.NETWORK, tabId)
                updateSniffResultState(tabId)
            } catch (e: Exception) {
                addLog("解析失败: ${e.message}")
                updateActiveTab(tabId) { tab ->
                    tab.copy(
                        sniffState = if (tab.sniffedLinks.isNotEmpty()) SniffState.FOUND else SniffState.EMPTY,
                        sniffProgress = if (tab.sniffedLinks.isEmpty()) "解析失败" else "发现 ${tab.sniffedLinks.size} 个链接",
                        sniffFailureReason = if (tab.sniffedLinks.isEmpty()) "M3U8 解析失败: ${e.message?.take(100)}" else ""
                    )
                }
            }
        }
    }

    /**
     * 网络层拦截到非 M3U8 媒体资源（MPD/MP4/FLV/WebM）的回调
     *
     * 与 M3U8 路径的最大差异在于「时长未知」：
     * M3U8 播放列表的每个分片都带 #EXTINF 时长，可以精确累加得到总时长；
     * 而直链媒体只能靠 Content-Length 估算。
     *
     * 因此这里在创建链接后追加一次 HEAD 请求：
     * 1. 拿到 Content-Length 后按平均码率 2Mbps 估算时长，
     *    用于短视频广告过滤（低于用户阈值则直接从结果中移除）；
     * 2. 估算成功但未触发过滤时，把估算时长回填到链接上，
     *    让用户在嗅探面板中能看到大致时长，便于判断是否为目标视频。
     *
     * HEAD 请求失败（服务器不支持、被限流）不影响嗅探结果，直接忽略。
     *
     * @param url 被拦截到的媒体直链
     * @param pageUrl 触发该请求的页面地址（当前未使用，保留以支持后续按页面过滤）
     * @param tabId 所属标签，null 表示当前活跃标签
     */
    fun onDirectMediaSniffed(url: String, pageUrl: String? = null, tabId: String? = null) {
        if (!shouldProcessSniff(url)) return
        val captured = getCapturedUrls(tabId)
        if (url.isBlank() || url in captured) return

        // 广告 URL 过滤：在嗅探阶段就拦截广告资源，避免显示在结果列表中
        if (SiteConfigs.isAdUrl(url)) {
            addLog("已过滤广告资源: ${url.substringAfterLast('/').take(40)}")
            return
        }

        captured.add(url)
        val headers = extractHeadersFromUrl(url)
        addDirectMediaLink(url, headers, SniffSource.NETWORK, tabId)

        // 异步检查文件大小，估算时长用于短视频过滤
        viewModelScope.launch {
            try {
                val request = okhttp3.Request.Builder()
                    .url(url)
                    .head()
                    .apply { headers.forEach { (k, v) -> addHeader(k, v) } }
                    .build()
                val response = okHttpClient.newCall(request).execute()
                val contentLength = response.header("Content-Length")?.toLongOrNull() ?: 0L
                // 及时关闭响应体，避免连接泄漏占用连接池
                response.close()

                if (contentLength > 0) {
                    // 基于文件大小估算视频时长（假设平均码率 2Mbps）
                    val estimatedDuration = contentLength * 8.0 / 2_000_000
                    if (minVideoDuration > 0 && estimatedDuration > 0 && estimatedDuration < minVideoDuration) {
                        // 更新链接时长，触发短视频过滤：从结果列表中移除该条
                        updateActiveTab(tabId) { tab ->
                            val updatedLinks = tab.sniffedLinks.filterNot { it.url == url }
                            tab.copy(sniffedLinks = updatedLinks)
                        }
                        addLog("已过滤短视频广告 (≈${formatDuration(estimatedDuration)}, ${contentLength / 1024}KB): ${url.substringAfterLast('/').take(40)}")
                    } else if (estimatedDuration > 0) {
                        // 更新链接的时长信息：回填估算值供界面展示
                        updateActiveTab(tabId) { tab ->
                            val updatedLinks = tab.sniffedLinks.map { link ->
                                if (link.url == url) link.copy(duration = estimatedDuration) else link
                            }
                            tab.copy(sniffedLinks = updatedLinks)
                        }
                    }
                }
            } catch (_: Exception) {
                // HEAD 请求失败不影响嗅探结果
            }
        }
    }

    /**
     * 非 M3U8 媒体资源直接创建嗅探链接（无需 M3U8 解析）
     *
     * 直链媒体没有播放列表可解析，因此这里只需：
     * 1. 再次做广告过滤（该函数也可能被 DOM 路径调用，不能依赖调用方已过滤）；
     * 2. 按扩展名识别媒体类型，仅用于日志中的可读提示；
     * 3. 生成文件名与链接对象并加入结果列表。
     *
     * @param url 媒体直链
     * @param headers 请求头（用于下载阶段绕过防盗链）
     * @param source 嗅探来源
     * @param tabId 所属标签，null 表示当前活跃标签
     */
    private fun addDirectMediaLink(url: String, headers: Map<String, String>, source: SniffSource, tabId: String?) {
        // 广告 URL 过滤
        if (SiteConfigs.isAdUrl(url)) {
            addLog("已过滤广告资源: ${url.substringAfterLast('/').take(40)}")
            return
        }

        // 按扩展名归类媒体类型，仅用于日志展示
        val mediaType = when {
            url.contains(".mpd", ignoreCase = true) -> "DASH"
            url.contains(".mp4", ignoreCase = true) -> "MP4"
            url.contains(".flv", ignoreCase = true) -> "FLV"
            url.contains(".webm", ignoreCase = true) -> "WebM"
            else -> "媒体"
        }
        // 以当前已有结果数量作为序号，保证同页面多个链接的文件名不重复
        val currentIndex = _state.value.activeTabSniffedLinks.size
        val link = SniffedLink(
            url = url,
            fileName = generateFileName(url, currentIndex),
            headers = headers,
            source = source
        )
        addSniffedLink(link, tabId)
        addLog("发现 ${mediaType} 资源: ${url.substringAfterLast('/').take(50)}")
        updateSniffResultState(tabId)
    }

    /**
     * 解析 M3U8 链接并生成嗅探条目（含两级降级策略）
     *
     * 第一级（主路径）：交给 [M3U8Parser] 完整解析，
     * 能拿到分片列表、总时长、加密信息与多分辨率子列表；
     * 若解析出的内容是主列表（含 #EXT-X-STREAM-INF），额外解析 variants 供用户选分辨率。
     *
     * 第二级（降级路径）：解析器抛异常时的兜底，
     * 直接用原始文本做轻量判断：
     * - 含 #EXT-X-STREAM-INF → 视为播放列表，只产出分辨率列表（无时长）；
     * - 含 #EXTM3U → 视为媒体列表，只累加 #EXTINF 得到时长；
     * - 都不含 → 判定为非 M3U8 内容，跳过。
     *
     * 这样设计的原因：很多站点的播放列表存在格式不规范（缺少必要标签、
     * 使用非标准换行、分片地址为相对路径且含特殊字符），
     * 严格解析失败的概率不低，但「至少让用户能看到这个链接存在」比直接失败更有价值。
     *
     * @param url M3U8 地址
     * @param content 已获取的播放列表文本（为 null 时函数内部自行下载）
     * @param headers 请求头
     * @param source 嗅探来源
     * @param tabId 所属标签，null 表示当前活跃标签
     */
    private suspend fun parseM3u8Link(
        url: String,
        content: String?,
        headers: Map<String, String>,
        source: SniffSource,
        tabId: String? = null
    ) {
        addLog("开始解析: ${url.substringAfterLast('/')}")

        // 获取当前嗅探结果数量，用于生成序号
        val currentIndex = _state.value.activeTabSniffedLinks.size

        try {
            val result = m3u8Parser.parse(url, headers)
            val m3u8Data = result.getOrThrow()

            // 尝试解析 variants 信息（从原始内容中）
            // 解析器只返回扁平的分片信息，主列表的「多分辨率」需要额外从原文中提取
            val fetchedContent = content ?: fetchContent(url, headers)
            val variants = if (fetchedContent != null && fetchedContent.contains("#EXT-X-STREAM-INF")) {
                parseVariants(fetchedContent, url)
            } else {
                emptyList()
            }

            val link = SniffedLink(
                url = url,
                fileName = generateFileName(url, currentIndex),
                headers = headers,
                // 总时长 = 所有分片时长之和
                duration = m3u8Data.segments.sumOf { it.duration },
                variants = variants,
                // 有 variants 说明这是主列表（播放列表），界面会提供分辨率选择
                isPlaylist = variants.isNotEmpty(),
                source = source
            )

            addSniffedLink(link, tabId)
            addLog("解析成功: ${formatDuration(link.duration)}${if (variants.isNotEmpty()) "，${variants.size} 个分辨率" else ""}")

        } catch (e: Exception) {
            // ===== 降级路径：严格解析失败，改用文本级轻量判断 =====
            try {
                val fetchedContent = content ?: fetchContent(url, headers)
                if (fetchedContent != null && fetchedContent.contains("#EXT-X-STREAM-INF")) {
                    // 主列表：只产出分辨率列表，时长未知（由用户选定分辨率后再解析）
                    val variants = parseVariants(fetchedContent, url)
                    val link = SniffedLink(
                        url = url,
                        fileName = generateFileName(url, currentIndex),
                        headers = headers,
                        variants = variants,
                        isPlaylist = true,
                        source = source
                    )
                    addSniffedLink(link, tabId)
                    addLog("发现播放列表: ${variants.size} 个分辨率")
                } else if (fetchedContent != null && fetchedContent.contains("#EXTM3U")) {
                    // 媒体列表：仅累加 #EXTINF 得到总时长
                    val duration = parseDurationFromContent(fetchedContent)
                    val link = SniffedLink(
                        url = url,
                        fileName = generateFileName(url, currentIndex),
                        headers = headers,
                        duration = duration,
                        source = source
                    )
                    addSniffedLink(link, tabId)
                    addLog("解析成功: ${formatDuration(duration)}")
                } else {
                    addLog("非 M3U8 内容，跳过")
                }
            } catch (e2: Exception) {
                addLog("解析失败: ${e2.message}")
            }
        }
    }

    /**
     * 把嗅探链接加入当前标签的结果列表（含短视频过滤与去重）
     *
     * 过滤顺序：先做短视频过滤（节省后续渲染开销），再做去重。
     * 短视频过滤仅在「时长已知」时生效：直链媒体时长未知（duration = 0），
     * 不能因为拿不到时长就把链接当作短视频丢掉。
     *
     * @param link 待加入的链接
     * @param tabId 所属标签，null 表示当前活跃标签
     */
    private fun addSniffedLink(link: SniffedLink, tabId: String? = null) {
        // 短视频过滤：已知时长且低于阈值的直接跳过
        if (minVideoDuration > 0 && link.duration > 0 && link.duration < minVideoDuration) {
            addLog("已过滤短视频 (${formatDuration(link.duration)}): ${link.url.substringAfterLast('/').take(40)}")
            return
        }
        updateActiveTab(tabId) { tab ->
            // 二次去重：即使上游已去重，这里仍保证列表中不出现重复地址
            if (tab.sniffedLinks.any { it.url == link.url }) tab
            else tab.copy(sniffedLinks = tab.sniffedLinks + link)
        }
    }

    // ==================== 深度扫描 ====================

    /**
     * 触发 JS 层的深度扫描
     *
     * 深度扫描会遍历页面脚本、iframe 与全局变量，主动寻找隐藏的播放地址，
     * 属于「被动监听都失败后」的最后一招。若 WebView 尚未就绪（回调未注册），
     * 仅记录日志提示用户，不抛异常。
     */
    fun triggerDeepScan() {
        jsExecutor?.invoke("CatCatchSniffer.deepScan()") ?: addLog("WebView 未就绪")
        addLog("触发深度扫描...")
    }

    // ==================== 添加任务 ====================

    /**
     * 把嗅探结果转化为下载任务（单个）
     *
     * 关键处理：
     * 1. 实时读取存储模式与目录（见 [getSaveModeAndDir]），避免与设置页的异步写入产生竞态；
     * 2. 文件名去重：同名文件已存在时自动追加 (1)、(2) 后缀，防止覆盖已有视频；
     * 3. Cookie 补全：嗅探阶段可能拿不到 Cookie（CookieManager 是异步写入的），
     *    因此在真正建任务前按最终 URL 再取一次，提高需要登录态的站点成功率；
     * 4. 裁剪时长透传：把嗅探弹窗中用户临时指定的裁剪秒数一并写入任务，
     *    -1 表示跟随全局设置，由转码阶段解析为实际值；
     * 5. 建任务成功后立刻启动前台下载服务，并把 taskId 交给服务端调度。
     *
     * 失败时把异常信息写入 State 的 error 字段，由界面以提示条形式展示。
     *
     * @param link 用户选中的嗅探链接（可能已指定分辨率变体）
     */
    fun addTask(link: SniffedLink) {
        viewModelScope.launch {
            try {
                val (saveMode, effectiveOutputDir) = getSaveModeAndDir()
                // 文件名去重，避免覆盖同目录下已有视频
                val fileName = getUniqueFileName(link.fileName.ifEmpty { generateFileName(link.url) }, effectiveOutputDir)
                // 补充 Cookie：嗅探时可能未携带，添加任务时从 CookieManager 实时提取
                val enrichedHeaders = link.headers.toMutableMap().apply {
                    if (!containsKey("cookie")) {
                        val cookie = android.webkit.CookieManager.getInstance().getCookie(link.selectedUrl)
                        if (!cookie.isNullOrEmpty()) put("cookie", cookie)
                    }
                }

                val taskId = repository.addTask(
                    // selectedUrl 会根据用户选择的分辨率变体返回对应的子列表地址
                    url = link.selectedUrl,
                    outputName = fileName,
                    outputDir = effectiveOutputDir,
                    headers = enrichedHeaders,
                    saveMode = saveMode,
                    // 传递嗅探弹窗中指定的裁剪时长，-1 表示跟随全局设置
                    trimStartSeconds = _state.value.sniffTrimStartSeconds
                )

                // 交给前台服务执行，服务内部负责并发调度与断点续传
                DownloadService.start(context, taskId)

                _state.update {
                    it.copy(success = "任务已添加: $fileName")
                }
            } catch (e: Exception) {
                _state.update {
                    it.copy(error = "添加任务失败: ${e.message}")
                }
            }
        }
    }

    /**
     * 按 URL 添加下载任务
     *
     * 两种路径：
     * 1. 该 URL 已存在于当前标签的嗅探结果中 → 直接复用 [addTask] 的完整逻辑
     *    （可享受已有 headers、文件名与变体选择）；
     * 2. 结果中不存在（例如用户手动粘贴地址）→ 现场推导 headers 并生成文件名。
     *
     * @param url 目标媒体地址
     */
    fun addTask(url: String) {
        val link = _state.value.activeTabSniffedLinks.find { it.url == url }
        if (link != null) {
            // 命中已有嗅探结果，复用完整流程
            addTask(link)
        } else {
            viewModelScope.launch {
                try {
                    val (saveMode, effectiveOutputDir) = getSaveModeAndDir()
                    val fileName = getUniqueFileName(generateFileName(url), effectiveOutputDir)
                    // 无页面上下文，只能按 URL 推导 referer/origin
                    val headers = extractHeadersFromUrl(url)

                    val taskId = repository.addTask(
                        url = url,
                        outputName = fileName,
                        outputDir = effectiveOutputDir,
                        headers = headers,
                        saveMode = saveMode,
                        // 传递嗅探弹窗中指定的裁剪时长，-1 表示跟随全局设置
                        trimStartSeconds = _state.value.sniffTrimStartSeconds
                    )

                    DownloadService.start(context, taskId)

                    _state.update {
                        it.copy(success = "任务已添加: $fileName")
                    }
                } catch (e: Exception) {
                    _state.update {
                        it.copy(error = "添加任务失败: ${e.message}")
                    }
                }
            }
        }
    }

    // ==================== UI 状态 ====================

    /** 切换嗅探结果面板的展开状态 */
    fun toggleSnifferPanel() {
        _state.update { it.copy(isSnifferPanelOpen = !it.isSnifferPanelOpen) }
    }

    /** 关闭嗅探结果面板 */
    fun closeSnifferPanel() {
        _state.update { it.copy(isSnifferPanelOpen = false) }
    }

    /**
     * 更新嗅探弹窗中指定的裁剪开头秒数
     *
     * 负数一律归一化为 [TRIM_FOLLOW_GLOBAL]（跟随全局），
     * 避免界面传入非法负值后被当成「裁剪 0 秒」以外的含义。
     *
     * @param seconds -1 表示跟随全局设置，0 表示不裁剪，大于 0 表示裁掉该秒数
     */
    fun setSniffTrimStartSeconds(seconds: Int) {
        _state.update { it.copy(sniffTrimStartSeconds = if (seconds < 0) com.catcatch.domain.model.TRIM_FOLLOW_GLOBAL else seconds) }
    }

    /**
     * 切换嗅探模式并（可选）把该模式持久化为当前域名的默认策略
     *
     * 切换嗅探模式不是简单改个枚举值：注入到页面里的嗅探脚本已经在运行，
     * 必须「清状态 → 重载页面 → 重新注入对应模式的脚本」才能真正生效。
     * 因此这里的流程是：
     * 1. 更新 State 中的模式；
     * 2. 若要求持久化，把模式写入匹配域名的书签记录（下次打开该域名自动应用）；
     * 3. 清空当前标签的嗅探结果与去重集合，避免新旧模式的结果混杂；
     * 4. 重置为 SCANNING 并启动超时监控，让界面立即显示进度；
     * 5. 通知 JS 清空内部状态；
     * 6. 重新加载页面，延迟 3 秒后注入新模式脚本（等待 DOM 就绪）。
     *
     * 延迟 3 秒是经验值：页面 onPageFinished 之后部分 SPA 站点仍在异步渲染，
     * 过早注入会导致监听绑定到尚未存在的 video 元素。
     *
     * @param mode 目标嗅探模式
     * @param persistForDomain 是否把该模式保存为该域名的默认策略
     */
    fun setSniffMode(mode: SniffMode, persistForDomain: Boolean = false) {
        android.util.Log.d("CatCatch", "setSniffMode: ${mode.name}, persist=$persistForDomain")
        _state.update { it.copy(sniffMode = mode) }

        // 如果需要持久化到域名
        if (persistForDomain) {
            val currentUrl = _state.value.currentUrl
            if (currentUrl.isNotEmpty()) {
                viewModelScope.launch {
                    val bookmarks = bookmarkDao.getAllOnce()
                    // 只更新「已收藏且同域名」的书签：书签是本应用保存域名级配置的载体
                    val matching = bookmarks.find { domainsMatch(it.url, currentUrl) }
                    if (matching != null) {
                        bookmarkDao.updateSniffMode(matching.id, mode.name)
                        addLog("保存站点嗅探模式: ${mode.label}")
                    }
                }
            }
        }

        // 清除旧的嗅探结果和去重集合
        clearSniffedLinks()

        // 重置嗅探状态
        updateActiveTab { it.copy(sniffState = SniffState.SCANNING, sniffProgress = "正在嗅探...") }

        // 启动超时检测
        startSniffTimeoutCheck()

        // 通知 JS 层清除状态
        jsExecutor?.invoke("CatCatchSniffer.clearState()")

        // 重新加载页面以应用新的嗅探模式
        val currentUrl = _state.value.currentUrl
        if (currentUrl.isNotEmpty()) {
            webviewAction?.invoke("reload")
            addLog("重新加载页面以应用新模式: ${currentUrl.take(50)}...")

            // 延迟后重新初始化嗅探（等待页面加载完成）
            viewModelScope.launch {
                kotlinx.coroutines.delay(3000) // 等待 3 秒
                // 按模式选择对应的初始化脚本
                val jsCmd = when (mode) {
                    SniffMode.AUTO -> "CatCatchSniffer.init()"
                    SniffMode.NETWORK -> "CatCatchSniffer.initNetworkOnly()"
                    SniffMode.DOM -> "CatCatchSniffer.initDomOnly()"
                    SniffMode.DEEP_SCAN -> "CatCatchSniffer.deepScan()"
                    SniffMode.DISGUISE -> "CatCatchSniffer.initDisguise()"
                }
                android.util.Log.d("CatCatch", "延迟执行JS: $jsCmd")
                jsExecutor?.invoke(jsCmd)
                addLog("重新初始化嗅探: ${mode.label}")
            }
        }

        addLog("切换嗅探模式: ${mode.label}")
    }

    // 新增: 重新嗅探当前模式（清除旧结果，重新加载页面）
    /**
     * 用当前模式重新嗅探
     *
     * 与 [setSniffMode] 的区别：不改变模式、不写持久化配置，
     * 仅「清结果 + 重载页面 + 重新注入脚本」。
     * 适用于「页面已加载但没抓到视频」时让用户手动重试的场景。
     */
    fun reSniff() {
        // 清除旧结果
        clearSniffedLinks()
        // 通知 JS 层清除状态
        jsExecutor?.invoke("CatCatchSniffer.clearState()")
        // 重新初始化当前模式
        val mode = _state.value.sniffMode
        updateActiveTab { it.copy(sniffState = SniffState.SCANNING, sniffProgress = "正在重新嗅探...") }

        // 启动超时检测
        startSniffTimeoutCheck()

        // 重新加载当前页面
        val currentUrl = _state.value.currentUrl
        if (currentUrl.isNotEmpty()) {
            webviewAction?.invoke("reload")
            addLog("重新加载页面: ${currentUrl.take(50)}...")

            // 延迟后重新初始化嗅探（等待页面加载完成）
            viewModelScope.launch {
                kotlinx.coroutines.delay(3000) // 等待 3 秒
                val jsCmd = when (mode) {
                    SniffMode.AUTO -> "CatCatchSniffer.init()"
                    SniffMode.NETWORK -> "CatCatchSniffer.initNetworkOnly()"
                    SniffMode.DOM -> "CatCatchSniffer.initDomOnly()"
                    SniffMode.DEEP_SCAN -> "CatCatchSniffer.deepScan()"
                    SniffMode.DISGUISE -> "CatCatchSniffer.initDisguise()"
                }
                android.util.Log.d("CatCatch", "延迟执行JS: $jsCmd")
                jsExecutor?.invoke(jsCmd)
                addLog("重新初始化嗅探: ${mode.label}")
            }
        }

        addLog("重新嗅探: ${mode.label}")
    }

    // 新增: 停止嗅探
    /**
     * 手动停止嗅探
     *
     * 仅把状态切回 IDLE 并清空进度文案，不清理已抓到的结果：
     * 用户主动停止往往意味着「结果已经够了」，此时清空反而会让用户丢失已发现的链接。
     */
    fun stopSniffing() {
        updateActiveTab { it.copy(sniffState = SniffState.IDLE, sniffProgress = "") }
        addLog("停止嗅探")
    }

    /**
     * 启动嗅探超时监控（默认 20 秒）
     *
     * 设计意图：嗅探脚本依赖页面真实发起媒体请求，
     * 若页面是纯图文、或媒体请求被拦截/延迟触发，界面会一直停留在 SCANNING，
     * 用户无法判断「是还在嗅探还是已经卡死」。
     * 因此每次进入 SCANNING 都挂一个 20 秒定时器，
     * 到点若状态仍是 SCANNING，就依据当前结果数量自动收敛为 FOUND 或 EMPTY，
     * 并在 EMPTY 时给出可读的超时原因，引导用户切换嗅探模式或手动重试。
     *
     * 注意：这里只判断「状态是否仍为 SCANNING」，
     * 若期间已经嗅探到结果（状态变为 FOUND），定时器到点后不做任何处理。
     *
     * @param tabId 目标标签，null 表示当前活跃标签
     */
    private fun startSniffTimeoutCheck(tabId: String? = null) {
        viewModelScope.launch {
            kotlinx.coroutines.delay(20000) // 20 秒超时
            val currentTab = _state.value.tabs.find { it.id == (tabId ?: _state.value.activeTabId) }
            if (currentTab != null && currentTab.sniffState == SniffState.SCANNING) {
                // 超时且仍在嗅探中，自动停止
                updateActiveTab(tabId) { tab ->
                    tab.copy(
                        sniffState = if (tab.sniffedLinks.isNotEmpty()) SniffState.FOUND else SniffState.EMPTY,
                        sniffProgress = if (tab.sniffedLinks.isNotEmpty()) "发现 ${tab.sniffedLinks.size} 个链接" else "未发现链接",
                        sniffFailureReason = if (tab.sniffedLinks.isEmpty()) "嗅探超时（20秒），页面可能未触发媒体请求" else ""
                    )
                }
                addLog("嗅探超时（20秒），自动停止")
            }
        }
    }

    /**
     * 根据当前结果数量收敛嗅探状态
     *
     * 每批嗅探（解析成功或失败降级后）都会调用一次：
     * - 有结果 → FOUND，进度文案显示数量；
     * - 无结果 → IDLE，清空文案与失败原因。
     *
     * 额外逻辑（AUTO 模式自学习）：
     * AUTO 是「多策略同时启用」的兜底模式，性能开销最大。
     * 若某域名在 AUTO 模式下成功抓到链接，说明该站点本身对嗅探友好，
     * 后续可以直接用更轻量的模式。因此这里把 AUTO 写回该域名书签的 sniffMode，
     * 下次打开同域名站点时自动沿用，避免每次都跑全量策略。
     * 仅在「该域名尚无模式绑定」时才写入，不覆盖用户手动设置的偏好。
     *
     * @param tabId 目标标签，null 表示当前活跃标签
     */
    private fun updateSniffResultState(tabId: String? = null) {
        updateActiveTab(tabId) { tab ->
            val count = tab.sniffedLinks.size
            tab.copy(
                sniffState = if (count > 0) SniffState.FOUND else SniffState.IDLE,
                sniffProgress = if (count > 0) "发现 $count 个链接" else "",
                sniffFailureReason = ""
            )
        }

        // 自动模式嗅探到结果后，自动保存当前模式为站点默认
        val currentMode = _state.value.sniffMode
        if (currentMode == SniffMode.AUTO) {
            val currentUrl = _state.value.currentUrl
            if (currentUrl.isNotEmpty()) {
                val matchingBookmark = findBookmarkForDomain(currentUrl)
                if (matchingBookmark == null) {
                    // 没有绑定，自动保存当前模式为站点默认
                    viewModelScope.launch {
                        val bookmarks = bookmarkDao.getAllOnce()
                        val matching = bookmarks.find { domainsMatch(it.url, currentUrl) }
                        if (matching != null) {
                            bookmarkDao.updateSniffMode(matching.id, currentMode.name)
                            addLog("自动保存站点嗅探模式: ${currentMode.label}")
                        }
                    }
                }
            }
        }
    }

    /**
     * 选择某条链接的分辨率变体
     *
     * 只改 selectedVariantIndex，不动 url 本身：
     * 真正的子列表地址由 [SniffedLink.selectedUrl] 在读取时按索引推导，
     * 这样用户可以在弹窗里反复切换分辨率而不产生额外状态副本。
     *
     * @param linkUrl 目标链接的原始地址（作为匹配键）
     * @param variantIndex 变体下标，-1 表示未选择（默认使用原地址）
     */
    fun selectVariant(linkUrl: String, variantIndex: Int) {
        updateActiveTab { tab ->
            val updatedLinks = tab.sniffedLinks.map { link ->
                if (link.url == linkUrl) link.copy(selectedVariantIndex = variantIndex) else link
            }
            tab.copy(sniffedLinks = updatedLinks)
        }
    }

    /**
     * 把当前标签的全部嗅探结果一次性加入下载队列
     *
     * 与单个 [addTask] 的差异：
     * 1. 循环内逐条容错：单条失败只跳过该条（catch 内静默），不中断整批，
     *    否则一个坏链接会导致后面的正常链接全部丢失；
     * 2. 批量结束后统一弹一次成功提示并关闭嗅探面板，避免逐条弹窗打扰用户；
     * 3. 只提示「成功添加数」，不展示失败明细（批量场景下用户主要关心成功量）。
     *
     * @see addTask(link: SniffedLink)
     */
    fun addAllTasks() {
        val links = _state.value.activeTabSniffedLinks
        if (links.isEmpty()) return

        viewModelScope.launch {
            val (saveMode, effectiveOutputDir) = getSaveModeAndDir()
            var addedCount = 0
            for (link in links) {
                try {
                    val fileName = getUniqueFileName(
                        link.fileName.ifEmpty { generateFileName(link.url) },
                        effectiveOutputDir
                    )
                    // Cookie 补全：与单个添加保持一致，按最终子列表地址实时取 Cookie
                    val enrichedHeaders = link.headers.toMutableMap().apply {
                        if (!containsKey("cookie")) {
                            val cookie = android.webkit.CookieManager.getInstance().getCookie(link.selectedUrl)
                            if (!cookie.isNullOrEmpty()) put("cookie", cookie)
                        }
                    }
                    val taskId = repository.addTask(
                        url = link.selectedUrl,
                        outputName = fileName,
                        outputDir = effectiveOutputDir,
                        headers = enrichedHeaders,
                        saveMode = saveMode,
                        // 全部添加时同样应用弹窗中指定的裁剪时长
                        trimStartSeconds = _state.value.sniffTrimStartSeconds
                    )
                    // 逐个启动前台服务，服务内部并发槽位会自然排队
                    DownloadService.start(context, taskId)
                    addedCount++
                } catch (_: Exception) { }
            }
            _state.update {
                it.copy(
                    success = "已添加 $addedCount 个任务",
                    isSnifferPanelOpen = false
                )
            }
        }
    }

    /**
     * 一键清空当前标签页的全部嗅探结果
     * 同时清空已捕获 URL 集合与嗅探节流记录，保证清空后同一批地址可以立即重新嗅探
     * 并重置嗅探状态与失败提示，避免界面残留上一次的进度或错误信息
     * @param tabId 目标标签页，为空时作用于当前活跃标签
     */
    fun clearSniffedLinks(tabId: String? = null) {
        val targetTabId = tabId ?: _state.value.activeTabId
        // 先取出该标签已捕获的地址，用于同步清理对应的节流时间戳
        val captured = getCapturedUrls(targetTabId)
        val capturedSnapshot = captured.toSet()
        // 清空已捕获集合，否则相同 URL 会被去重逻辑拦截而无法重新嗅探
        captured.clear()
        // 清理这些地址的节流记录，避免 3 秒内不重复处理的限制继续生效
        sniffThrottle.keys.removeAll(capturedSnapshot)
        updateActiveTab(targetTabId) {
            it.copy(
                sniffedLinks = emptyList(),
                sniffState = SniffState.IDLE,
                sniffProgress = "",
                sniffFailureReason = ""
            )
        }
    }

    /**
     * 移除单个嗅探链接，剩余链接重新编号
     *
     * 重新编号的原因：文件名序号（video_1、video_2…）是在生成时按「当前结果数量」算出的，
     * 删除中间某条后若不重排，序号会出现空洞（如 video_1、video_3），
     * 用户批量添加时文件名看起来不连续。
     * 因此这里按「剩余数量」决定命名策略：
     * 多于 1 条时带序号，只剩 1 条时去掉序号（避免单文件被命名为 video_1）。
     *
     * 同时把该地址从去重集合与节流表中移除，允许用户重新嗅探同一地址。
     *
     * @param url 要移除的链接地址
     */
    fun removeSniffedLink(url: String) {
        updateActiveTab { tab ->
            val updatedLinks = tab.sniffedLinks.filterNot { it.url == url }
            // 重新命名：多个链接时添加序号，单个链接不加
            val reindexed = if (updatedLinks.size > 1) {
                updatedLinks.mapIndexed { index, link ->
                    link.copy(fileName = generateFileName(link.url, index))
                }
            } else {
                updatedLinks.map { link ->
                    link.copy(fileName = generateFileName(link.url))
                }
            }
            tab.copy(
                sniffedLinks = reindexed,
                sniffState = if (reindexed.isEmpty()) SniffState.EMPTY else tab.sniffState
            )
        }
        // 从已捕获集合中移除，允许重新嗅探同一 URL
        getCapturedUrls(_state.value.activeTabId).remove(url)
        // 从节流缓存中移除
        sniffThrottle.remove(url)
    }

    // 日志缓冲：减少高频 emit 对主线程的压力
    private val logBuffer = java.util.concurrent.CopyOnWriteArrayList<String>()
    private var logFlushJob: kotlinx.coroutines.Job? = null

    /**
     * 追加一条调试日志（带批量合并）
     *
     * 为什么需要缓冲：嗅探阶段日志产生频率极高（每条被拦截的请求都可能产生一条），
     * 若每条都直接写进 StateFlow 会触发 Compose 高频重组，造成明显卡顿。
     * 因此这里采用「攒批 + 延迟刷写」策略：
     * - 缓冲超过 50 条立即刷写，防止内存无限增长；
     * - 否则启动 150ms 的延迟任务，把这段时间内的日志一次性合并为一次状态更新；
     * - 已有刷写任务在进行中时不再重复创建，保证同一时刻只有一个刷写协程。
     *
     * 日志存放在独立的 [_logs] 流中，而不是 BrowserState 的字段：
     * BrowserState 承载标签、加载态等「渲染相关」状态，任何一次更新都会让整个浏览器界面重组；
     * 日志只用于排查问题，绝大多数时候没有任何界面在观察它，
     * 放进主状态会让「刷一条日志」等于「整页重组一次」，这正是此前渲染慢的主要原因之一。
     *
     * @param message 日志内容
     */
    fun addLog(message: String) {
        logBuffer.add(message)
        // 限制缓冲区大小
        if (logBuffer.size > 50) {
            flushLogs()
        } else if (logFlushJob?.isActive != true) {
            logFlushJob = viewModelScope.launch {
                kotlinx.coroutines.delay(150)
                flushLogs()
            }
        }
    }

    /**
     * 把缓冲区中的日志一次性写入日志流
     *
     * 只保留最近 100 条（takeLast），避免日志无限增长：
     * 日志只是调试辅助信息，历史内容对用户价值有限。
     */
    private fun flushLogs() {
        if (logBuffer.isEmpty()) return
        val batch = logBuffer.toList()
        logBuffer.clear()
        _logs.update { (it + batch).takeLast(100) }
    }

    /**
     * 清空日志（切换页面时调用）
     *
     * 日志属于「单页」上下文：新页面开始时清空，避免不同页面的日志混在一起干扰排查。
     * 仅更新独立的日志流，不会触发浏览器主界面重组。
     */
    private fun clearLogs() {
        logBuffer.clear()
        _logs.value = emptyList()
    }

    /** 消费一次性成功提示（界面展示后需调用，避免重复弹出） */
    fun clearSuccess() {
        _state.update { it.copy(success = null) }
    }

    /** 消费一次性错误提示（界面展示后需调用，避免重复弹出） */
    fun clearError() {
        _state.update { it.copy(error = null) }
    }

    // ==================== 链接上下文菜单 ====================

    /** 记录长按的链接地址，触发上下文菜单展示 */
    fun showLinkContextMenu(url: String) {
        _state.update { it.copy(linkContextMenuUrl = url) }
    }

    /** 关闭链接上下文菜单 */
    fun dismissLinkContextMenu() {
        _state.update { it.copy(linkContextMenuUrl = null) }
    }

    /**
     * 在新标签页中打开链接
     *
     * 先关闭菜单再新建标签，避免菜单遮罩残留在新页面上；
     * 新建标签后调用 loadUrl 让该标签开始加载目标地址。
     *
     * @param url 目标地址
     */
    fun openLinkInNewTab(url: String) {
        dismissLinkContextMenu()
        newTab()
        loadUrl(url)
    }

    // ==================== 辅助函数 ====================

    /**
     * 生成网站图标地址
     *
     * 采用 DuckDuckGo 的图标代理服务而非直接请求站点 /favicon.ico：
     * 1. 很多站点的 favicon 路径不标准，直接请求容易 404；
     * 2. 直接请求站点图标会暴露用户正在访问的站点（DNS 与连接均指向目标站点），
     *    而通过第三方代理只暴露「我在查某个域名的图标」，隐私性更好；
     * 3. 代理服务对缺失图标有默认兜底，不会出现空白占位。
     *
     * @param url 页面地址
     * @return 图标 URL，解析失败时返回空串（界面侧应据此隐藏图标）
     */
    private fun generateFaviconUrl(url: String): String {
        return try {
            val uri = Uri.parse(url)
            val host = uri.host ?: return ""
            "https://icons.duckduckgo.com/ip3/$host.ico"
        } catch (e: Exception) {
            ""
        }
    }

    /**
     * 从 DataStore 实时读取保存模式和目录，避免异步 collect 竞态
     * DataStore 有内存缓存，first() 几乎零开销
     *
     * 为什么不用 State 中缓存的配置：
     * 用户在设置页修改存储位置后可能立刻切回浏览器添加任务，
     * 此时 ViewModel 内的 collect 协程可能还没收到新值，
     * 用缓存值会导致任务被写到旧目录。first() 读取 DataStore 的内存缓存，
     * 既能拿到最新值又不产生磁盘 I/O，是此处的最优选择。
     *
     * @return Pair(保存模式, 目标目录)；模式 1 = SAF 目录（URI），0 = 直接文件路径
     */
    private suspend fun getSaveModeAndDir(): Pair<Int, String> {
        val useDirPicker = settingsRepository.useDirPicker.first()
        val downloadDirUri = settingsRepository.downloadDirUri.first()
        val downloadDir = settingsRepository.downloadDir.first()
        return if (useDirPicker && downloadDirUri != null) {
            // 已选择 SAF 目录：模式 1，目录值为持久化的 content:// URI
            1 to downloadDirUri
        } else {
            // 未选择 SAF 目录：回退到直接路径模式
            0 to downloadDir
        }
    }

    /**
     * 根据 URL 与页面标题生成下载文件名（不含扩展名，扩展名由下载阶段按实际格式决定）
     *
     * 命名策略分两级：
     * 1. 若用户开启「按页面标题命名」且当前页面有标题 → 用页面标题；
     *    其中会剔除文件系统非法字符（<>:"/\|?*）并压缩连续空白为下划线，最后截断到 50 字符，
     *    保证跨平台（尤其是 SAF/FAT 类文件系统）可安全写入；
     * 2. 否则回退到 URL 中的文件名部分：
     *    - 直链媒体（MP4/WebM/FLV/MPD）保留扩展名，因为这些扩展名本身是内容格式的有效信息；
     *    - M3U8 剥离扩展名，因为下载产物是转码后的视频而非播放列表；
     *    - 若文件名是无意义的通用名（index/playlist/master/video/stream），
     *      则从路径中反向查找第一个有意义的路径段作为名称；
     *    - 全都找不到时用时间戳兜底，保证永不返回空文件名。
     *
     * @param url 媒体地址
     * @param index 序号，大于 0 时追加「_序号」，用于同页面多链接区分
     * @return 生成的文件名
     */
    private fun generateFileName(url: String, index: Int = 0): String {
        val pageTitle = _state.value.pageTitle
        // URL 路径解码，避免中文等字符显示为百分号编码
        val decodedUrl = try { java.net.URLDecoder.decode(url, "UTF-8") } catch (_: Exception) { url }
        // 根据设置开关决定命名来源：勾选时优先用页面标题，否则回退到 URL 中的文件名
        val baseName = if (nameByPageTitle && pageTitle.isNotBlank()) {
            pageTitle.replace(Regex("[<>:\"/\\\\|?*]"), "_")
                .replace(Regex("\\s+"), "_")
                .take(50)
        } else {
            val path = decodedUrl.substringBefore("?").substringAfterLast("/")
            // 直链媒体文件（MP4/WebM/FLV/MPD）保留扩展名，M3U8 无需保留
            val isDirectMedia = listOf(".mp4", ".webm", ".flv", ".mpd").any { path.endsWith(it, ignoreCase = true) }
            var name = if (isDirectMedia) {
                path // 保留完整文件名（含扩展名）
            } else {
                path.substringBeforeLast(".") // M3U8 等剥离扩展名
            }.substringAfterLast("/")

            // 通用名兜底：反向遍历路径段，取第一个有意义的段
            if (name.isEmpty() || name in listOf("index", "playlist", "master", "video", "stream")) {
                val pathSegments = decodedUrl.substringBefore("?").substringAfter("://").split("/")
                for (segment in pathSegments.reversed()) {
                    val cleanSegment = segment.substringBeforeLast(".").substringBefore("?")
                    if (cleanSegment.isNotEmpty() && cleanSegment !in listOf("index", "playlist", "master", "video", "stream", "hls", "m3u8")) {
                        name = cleanSegment
                        break
                    }
                }
            }

            // 长度 <= 2 的名称视为无意义（如 "v1"、"a"），改用时间戳
            name.takeIf { it.isNotEmpty() && it.length > 2 } ?: "video_${System.currentTimeMillis() / 1000}"
        }

        // 如果有多个结果，添加序号
        return if (index > 0) "${baseName}_${index + 1}" else baseName
    }

    /**
     * 生成同目录下不冲突的文件名
     *
     * 冲突判定依据是「该输出目录下已有任务的 outputName」，
     * 而不是真实文件系统（因为 SAF 模式下无法低成本枚举目录）。
     * 冲突时追加 (1)、(2)… 后缀，直到不冲突为止。
     *
     * 局限说明：若用户在应用外手动放入了同名文件，本方法无法感知，
     * 这种情况由下载阶段写入时的覆盖策略（SAF 临时名 + 重命名）兜底处理。
     *
     * @param baseName 期望的基础文件名
     * @param outputDir 输出目录（直接路径或 SAF URI）
     * @return 可用的唯一文件名
     */
    private suspend fun getUniqueFileName(baseName: String, outputDir: String): String {
        val existingNames = repository.getTaskOutputNames(outputDir)
        if (baseName !in existingNames) return baseName

        var counter = 1
        var uniqueName: String
        do {
            uniqueName = "$baseName($counter)"
            counter++
        } while (uniqueName in existingNames)

        return uniqueName
    }

    // ==================== 域名匹配工具函数 ====================

    /**
     * 提取域名（去除 www 前缀）
     *
     * 去 www 的原因：同一站点常同时存在 example.com 与 www.example.com，
     * 若不做归一化，用户收藏了 www 版本后，访问非 www 版本时
     * 就无法命中该站点保存的嗅探模式配置。
     *
     * @param url 完整地址
     * @return 归一化后的 host，解析失败返回空串
     */
    private fun extractDomain(url: String): String {
        return try {
            val uri = java.net.URI(url)
            val host = uri.host ?: return ""
            // 去除 www 前缀
            host.removePrefix("www.")
        } catch (_: Exception) {
            ""
        }
    }

    /**
     * 域名匹配（支持子域名）
     *
     * 判定规则：完全相等，或一方是另一方的子域名。
     * 例如 m.example.com 与 example.com 视为同一站点，
     * 这样在子域名下浏览时也能沿用主域名保存的嗅探配置。
     *
     * @param url1 地址一
     * @param url2 地址二
     * @return 是否视为同一站点
     */
    private fun domainsMatch(url1: String, url2: String): Boolean {
        val d1 = extractDomain(url1)
        val d2 = extractDomain(url2)
        if (d1.isEmpty() || d2.isEmpty()) return false
        return d1 == d2 || d1.endsWith(".$d2") || d2.endsWith(".$d1")
    }

    /**
     * 查找域名对应的书签（有嗅探模式绑定）
     *
     * 只有 sniffMode 非空的记录才算「已绑定」：
     * 普通收藏（用户只是想保存网址）不应影响嗅探策略。
     *
     * @param url 当前页面地址
     * @return 命中的书签，未找到返回 null
     */
    private fun findBookmarkForDomain(url: String): BookmarkEntity? {
        return _bookmarks.value.find { bm ->
            domainsMatch(bm.url, url) && bm.sniffMode.isNotEmpty()
        }
    }

    /**
     * 更新书签的嗅探模式绑定
     *
     * 传 null 表示解绑（写入空串），下次访问该域名回退到全局默认模式。
     *
     * @param bookmarkId 书签主键
     * @param sniffMode 目标模式，null 表示清除绑定
     */
    fun updateBookmarkSniffMode(bookmarkId: Long, sniffMode: SniffMode?) {
        viewModelScope.launch {
            bookmarkDao.updateSniffMode(bookmarkId, sniffMode?.name ?: "")
            addLog("更新书签嗅探模式: ${sniffMode?.label ?: "默认"}")
        }
    }

    /**
     * 按 URL 推导请求头（referer / origin）
     *
     * 用于绕过常见防盗链校验：多数站点要求媒体请求携带与页面同源的 Referer。
     * 这里以 scheme + host 作为 origin/referer，
     * 精度略低于真实页面地址，但足以通过绝大多数只校验域名级别的防盗链。
     *
     * 特意不在此处取 Cookie：CookieManager.getCookie 是同步阻塞调用，
     * 在嗅探高频路径上调用会阻塞主线程。Cookie 统一在真正建任务时补全。
     *
     * @param url 媒体地址
     * @return 请求头映射，解析失败时返回空映射
     */
    private fun extractHeadersFromUrl(url: String): Map<String, String> {
        return try {
            val uri = java.net.URI(url)
            val origin = "${uri.scheme}://${uri.host}"
            buildMap {
                put("origin", origin)
                put("referer", origin)
                // Cookie 在添加下载任务时由 addTask/addAllTasks 实时提取，
                // 这里不调用 CookieManager.getCookie() 避免同步 I/O 阻塞主线程
            }
        } catch (e: Exception) {
            emptyMap()
        }
    }

    /**
     * 拉取远程文本内容（用于 M3U8 原文解析）
     *
     * 采用同步 execute 而非 enqueue：调用方均在协程内执行，
     * 同步阻塞只影响该协程线程（Dispatchers.IO），实现更简单且便于顺序控制。
     *
     * @param url 目标地址
     * @param headers 请求头
     * @return 响应正文，任何异常返回 null（由调用方按「非 M3U8」处理）
     */
    private suspend fun fetchContent(url: String, headers: Map<String, String>): String? {
        return try {
            val requestBuilder = okhttp3.Request.Builder().url(url)
            headers.forEach { (key, value) -> requestBuilder.addHeader(key, value) }
            val response = okHttpClient.newCall(requestBuilder.build()).execute()
            response.body?.string()
        } catch (e: Exception) {
            null
        }
    }

    /**
     * 解析主播放列表中的分辨率变体（#EXT-X-STREAM-INF）
     *
     * M3U8 主列表的每一项由「#EXT-X-STREAM-INF 属性行 + 下一行子列表地址」成对出现，
     * 因此解析必须依赖「下一行」：属性行本身不含地址。
     *
     * 提取的属性：
     * - BANDWIDTH：带宽（bps），用于按清晰度排序与展示；
     * - RESOLUTION：分辨率（如 1920x1080），界面上是最直观的选择依据；
     * - CODECS：编码标识，用于判断设备是否支持（如部分设备不支持 hevc）；
     * - FRAME-RATE：帧率，高帧率内容对解码性能要求更高。
     *
     * 子列表地址可能是相对路径，需要基于当前主列表地址拼接；
     * 拼接采用「去掉最后一段路径 + 相对地址」，符合 HLS 相对路径规范。
     *
     * 最终按带宽降序排列，让用户默认看到最高清选项在前。
     *
     * @param content 主列表原文
     * @param baseUrl 主列表地址（用于解析相对路径）
     * @return 变体列表，无变体时返回空列表
     */
    private fun parseVariants(content: String, baseUrl: String): List<Variant> {
        val variants = mutableListOf<Variant>()
        val lines = content.lines()

        for (i in lines.indices) {
            val line = lines[i].trim()
            if (!line.startsWith("#EXT-X-STREAM-INF:")) continue

            // 逐项提取可选属性，缺失时保持默认值而非报错
            val bandwidth = Regex("BANDWIDTH=(\\d+)").find(line)?.groupValues?.get(1)?.toLongOrNull() ?: 0
            val resolution = Regex("RESOLUTION=([\\d]+x[\\d]+)").find(line)?.groupValues?.get(1)
            val codecs = Regex("CODECS=\"([^\"]+)\"").find(line)?.groupValues?.get(1)
            val frameRate = Regex("FRAME-RATE=([\\d.]+)").find(line)?.groupValues?.get(1)?.toDoubleOrNull()

            // 地址在属性行的下一行，且不能是注释行
            val nextLine = lines.getOrNull(i + 1)?.trim()
            if (nextLine != null && !nextLine.startsWith("#")) {
                val variantUrl = if (nextLine.startsWith("http")) {
                    // 绝对地址直接使用
                    nextLine
                } else {
                    // 相对地址：以主列表所在目录为基准拼接
                    baseUrl.substringBeforeLast("/") + "/" + nextLine
                }

                variants.add(
                    Variant(
                        url = variantUrl,
                        bandwidth = bandwidth,
                        resolution = resolution,
                        codecs = codecs,
                        frameRate = frameRate
                    )
                )
            }
        }

        // 按带宽降序，默认把最高清放前面
        return variants.sortedByDescending { it.bandwidth }
    }

    /**
     * 从 M3U8 原文累加总时长（降级路径专用）
     *
     * 逐个匹配 #EXTINF:秒数 并累加。这是最宽松的解析方式：
     * 不校验标签顺序、不校验分片地址，只要文本里有时长标签就能算出结果，
     * 用于严格解析器失败时的兜底。
     *
     * 局限：不支持 #EXT-X-PLAYLIST-TYPE 的窗口型直播列表（其 #EXTINF 只覆盖滑动窗口），
     * 也不处理 #EXT-X-BYTERANGE，因此直播场景下该值仅为近似。
     *
     * @param content 播放列表原文
     * @return 累加得到的总时长（秒）
     */
    private fun parseDurationFromContent(content: String): Double {
        var totalDuration = 0.0
        val regex = Regex("#EXTINF:([\\d.]+)")
        for (line in content.lines()) {
            val matchResult = regex.find(line.trim())
            if (matchResult != null) {
                totalDuration += matchResult.groupValues[1].toDoubleOrNull() ?: 0.0
            }
        }
        return totalDuration
    }

    // ==================== 标签页序列化 ====================

    /**
     * 把标签页列表序列化为 JSON 字符串（用于进程重建后恢复）
     *
     * 只持久化「必要且可重建」的字段：id、url、title、isBookmarked。
     * 刻意不保存 canGoBack/sniffedLinks 等运行时状态：
     * 1. WebView 的浏览历史本身无法跨进程恢复，保存后退标志无意义；
     * 2. 嗅探结果是页面加载的副产物，恢复后应重新嗅探而非展示过期数据。
     *
     * 空白地址的标签会被跳过：这类标签只是尚未导航的占位，
     * 恢复出来对用户没有价值，反而会占用一个空标签位。
     *
     * @param tabs 标签列表
     * @param activeTabId 当前活跃标签 ID
     * @return JSON 字符串
     */
    private fun serializeTabs(tabs: List<Tab>, activeTabId: String): String {
        val root = org.json.JSONObject()
        val arr = org.json.JSONArray()
        for (tab in tabs) {
            if (tab.url.isEmpty()) continue
            val obj = org.json.JSONObject()
            obj.put("id", tab.id)
            obj.put("url", tab.url)
            obj.put("title", tab.title)
            obj.put("isBookmarked", tab.isBookmarked)
            arr.put(obj)
        }
        root.put("tabs", arr)
        root.put("activeTabId", activeTabId)
        return root.toString()
    }

    /**
     * 反序列化标签页 JSON
     *
     * 容错设计：
     * 1. 任何字段缺失/类型异常都走 optXxx 默认值，不让单条脏数据毁掉整份快照；
     * 2. 整体解析异常返回 null，由调用方回退到「新建一个默认标签」；
     * 3. 空列表返回 null（等价于「没有可恢复内容」）；
     * 4. 活跃标签 ID 校验：若快照中的活跃 ID 已不在列表中（例如该标签地址为空被过滤掉了），
     *    自动回退到第一个标签，避免出现「无活跃标签」的非法状态。
     *
     * @param json 序列化字符串
     * @return Pair(标签列表, 活跃标签 ID)，无法恢复时返回 null
     */
    private fun deserializeTabs(json: String): Pair<List<Tab>, String>? {
        return try {
            val root = org.json.JSONObject(json)
            val arr = root.getJSONArray("tabs")
            val activeTabId = root.optString("activeTabId", "")
            val tabs = mutableListOf<Tab>()
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                tabs.add(
                    Tab(
                        id = obj.getString("id"),
                        url = obj.getString("url"),
                        title = obj.optString("title", ""),
                        isBookmarked = obj.optBoolean("isBookmarked", false)
                    )
                )
            }
            if (tabs.isEmpty()) return null
            // 校验活跃标签有效性，失效时回退到第一个
            val validActiveId = if (tabs.any { it.id == activeTabId }) activeTabId else tabs.first().id
            Pair(tabs, validActiveId)
        } catch (e: Exception) {
            null
        }
    }

    companion object {
        /** 标签标题最大长度，超出部分截断，避免标题过长撑破标签栏布局 */
        private const val MAX_TITLE_LENGTH = 50
        private const val SNIFF_THROTTLE_MS = 3000L // 同一 URL 3 秒内不重复处理
        // 历史记录搜索防抖间隔（毫秒），避免每次输入都触发数据库查询
        private const val HISTORY_SEARCH_DEBOUNCE_MS = 300L
        // 加载看门狗超时（毫秒）：WebView 未回调 onPageFinished 时，兜底解除加载态的最大等待时长
        private const val LOADING_WATCHDOG_TIMEOUT_MS = 15000L
        // 历史记录最大保留条数，超出后自动裁剪最旧记录，防止数据库无限膨胀
        private const val MAX_HISTORY_COUNT = 1000
        // 新标签页的默认占位标题，写入历史记录时需过滤
        private const val DEFAULT_TAB_TITLE = "新标签页"
    }
}