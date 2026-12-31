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
 */
enum class BrowserMode {
    NEW_TAB,      // 新标签页
    BROWSING      // 网页浏览
}

/**
 * 嗅探模式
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
    val logs: List<String> = emptyList(),
    val success: String? = null,
    val error: String? = null,
    val linkContextMenuUrl: String? = null,
    // 嗅探弹窗中临时指定的裁剪开头秒数：-1 表示跟随全局设置，0 表示不裁剪，大于 0 表示裁掉该秒数
    val sniffTrimStartSeconds: Int = com.catcatch.domain.model.TRIM_FOLLOW_GLOBAL,
    // 全局裁剪设置值，用于弹窗中展示"跟随全局（N 秒）"提示
    val globalTrimStartSeconds: Int = 0
) {
    val activeTab: Tab?
        get() = tabs.find { it.id == activeTabId }

    val tabCount: Int
        get() = tabs.size

    val currentUrl: String
        get() = activeTab?.url ?: ""

    val pageTitle: String
        get() = activeTab?.title ?: ""

    val isLoading: Boolean
        get() = activeTab?.isLoading ?: false

    val canGoBack: Boolean
        get() = activeTab?.canGoBack ?: false

    val canGoForward: Boolean
        get() = activeTab?.canGoForward ?: false

    val isCurrentTabBookmarked: Boolean
        get() = activeTab?.isBookmarked ?: false

    val activeTabSniffedLinks: List<SniffedLink>
        get() = activeTab?.sniffedLinks ?: emptyList()

    // 新增: 嗅探状态（从 activeTab 派生）
    val sniffState: SniffState
        get() = activeTab?.sniffState ?: SniffState.IDLE

    val sniffProgress: String
        get() = activeTab?.sniffProgress ?: ""

    // 新增: 是否正在嗅探
    val isSniffing: Boolean
        get() = sniffState == SniffState.SCANNING

    val sniffFailureReason: String
        get() = activeTab?.sniffFailureReason ?: ""
}

/**
 * 浏览器 ViewModel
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

    private val _state = MutableStateFlow(BrowserState())
    val state: StateFlow<BrowserState> = _state.asStateFlow()

    private val _bookmarks = MutableStateFlow<List<BookmarkEntity>>(emptyList())
    val bookmarks: StateFlow<List<BookmarkEntity>> = _bookmarks.asStateFlow()

    // 历史记录列表（全部记录，供历史管理面板展示）
    private val _history = MutableStateFlow<List<HistoryEntity>>(emptyList())
    val history: StateFlow<List<HistoryEntity>> = _history.asStateFlow()

    // 历史记录搜索关键字：空字符串表示不过滤，非空时按标题/地址模糊匹配
    private val _historyQuery = MutableStateFlow("")
    val historyQuery: StateFlow<String> = _historyQuery.asStateFlow()

    private val m3u8Parser = M3U8Parser(okHttpClient)
    private var minVideoDuration = AppPreferences.DEFAULT_MIN_VIDEO_DURATION
    // 是否按页面标题命名下载文件（由设置页开关控制，默认开启）
    private var nameByPageTitle = AppPreferences.DEFAULT_NAME_BY_PAGE_TITLE
    // 是否在每次页面加载前清空上一次嗅探结果（由设置页开关控制，默认关闭即保持现状）
    private var clearSniffOnPageLoad = AppPreferences.DEFAULT_CLEAR_SNIFF_ON_PAGE_LOAD
    private val capturedUrls = java.util.concurrent.ConcurrentHashMap<String, MutableSet<String>>()
    // 防止 shouldInterceptRequest 高频调用导致主线程过载
    private val sniffThrottle = java.util.concurrent.ConcurrentHashMap<String, Long>()
    private fun shouldProcessSniff(url: String): Boolean {
        val now = System.currentTimeMillis()
        val lastTime = sniffThrottle[url]
        if (lastTime != null && now - lastTime < SNIFF_THROTTLE_MS) return false
        sniffThrottle[url] = now
        // 清理过期条目（避免内存泄漏，最多保留 200 条）
        if (sniffThrottle.size > 200) {
            val expireTime = now - SNIFF_THROTTLE_MS * 2
            sniffThrottle.entries.removeIf { it.value < expireTime }
        }
        return true
    }

    private fun getCapturedUrls(tabId: String?): MutableSet<String> {
        val id = tabId ?: _state.value.activeTabId ?: return mutableSetOf()
        return capturedUrls.getOrPut(id) { java.util.Collections.synchronizedSet(mutableSetOf()) }
    }
    private var jsExecutor: ((String) -> Unit)? = null
    private var webviewAction: ((String) -> Unit)? = null

    fun registerJsExecutor(executor: ((String) -> Unit)?) {
        jsExecutor = executor
    }

    fun registerWebviewAction(action: ((String) -> Unit)?) {
        webviewAction = action
    }

    fun goBack() {
        webviewAction?.invoke("back")
    }

    fun goForward() {
        webviewAction?.invoke("forward")
    }

    init {
        // 加载书签
        viewModelScope.launch {
            bookmarkDao.getAll().collect { list ->
                _bookmarks.value = list
            }
        }
        // 修复旧书签的 Google S2 favicon URL（迁移至 DuckDuckGo）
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
        // 加载 SSL 严格模式配置
        viewModelScope.launch {
            settingsRepository.browserSslStrict.collect { strict ->
                _state.update { it.copy(sslStrictMode = strict) }
            }
        }
        // 加载最短视频时长过滤配置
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
        viewModelScope.launch {
            _historyQuery
                .debounce(HISTORY_SEARCH_DEBOUNCE_MS)
                .flatMapLatest { keyword ->
                    val trimmed = keyword.trim()
                    if (trimmed.isEmpty()) {
                        historyDao.getAll()
                    } else {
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
        // 恢复标签页
        viewModelScope.launch {
            val json = settingsRepository.browserTabs.firstOrNull()
            if (json != null) {
                val restored = deserializeTabs(json)
                if (restored != null) {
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

    fun closeTab(tabId: String) {
        _state.update { state ->
            val newTabs = state.tabs.filter { it.id != tabId }
            val isActiveTab = tabId == state.activeTabId

            if (newTabs.isEmpty()) {
                val newTab = Tab()
                state.copy(
                    tabs = listOf(newTab),
                    activeTabId = newTab.id,
                    mode = BrowserMode.NEW_TAB,
                    isTabManagerOpen = false
                )
            } else {
                val newActiveTabId = if (isActiveTab) {
                    val index = state.tabs.indexOfFirst { it.id == tabId }
                    val newIndex = if (index > 0) index - 1 else 0
                    newTabs[newIndex].id
                } else {
                    state.activeTabId
                }

                state.copy(
                    tabs = newTabs,
                    activeTabId = newActiveTabId,
                    mode = if (isActiveTab) {
                        if (newTabs.find { it.id == newActiveTabId }?.isNewTab == true) {
                            BrowserMode.NEW_TAB
                        } else {
                            BrowserMode.BROWSING
                        }
                    } else {
                        state.mode
                    },
                    isTabManagerOpen = if (isActiveTab) false else state.isTabManagerOpen
                )
            }
        }
        capturedUrls.remove(tabId)
    }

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
        capturedUrls.clear()
    }

    fun switchTab(tabId: String) {
        _state.update { state ->
            val tab = state.tabs.find { it.id == tabId } ?: return@update state
            // 切换到浏览标签时标记加载中，确保加载遮罩立即显示，避免白屏
            val updatedTabs = if (!tab.isNewTab && tab.url.isNotEmpty()) {
                state.tabs.map { if (it.id == tabId) it.copy(isLoading = true) else it }
            } else {
                state.tabs
            }
            state.copy(
                tabs = updatedTabs,
                activeTabId = tabId,
                mode = if (tab.isNewTab) BrowserMode.NEW_TAB else BrowserMode.BROWSING,
                isTabManagerOpen = false,
                isSnifferPanelOpen = false
            )
        }
    }

    fun toggleTabManager() {
        _state.update {
            it.copy(isTabManagerOpen = !it.isTabManagerOpen)
        }
    }

    fun closeTabManager() {
        _state.update {
            it.copy(isTabManagerOpen = false)
        }
    }

    // ==================== 书签管理 ====================

    fun toggleBookmarkManager() {
        _state.update {
            it.copy(isBookmarkManagerOpen = !it.isBookmarkManagerOpen)
        }
    }

    fun closeBookmarkManager() {
        _state.update {
            it.copy(isBookmarkManagerOpen = false)
        }
    }

    fun toggleBookmark() {
        val tab = _state.value.activeTab ?: return
        if (tab.url.isEmpty()) return

        viewModelScope.launch {
            val isCurrentlyBookmarked = bookmarkDao.existsByUrl(tab.url)
            if (isCurrentlyBookmarked) {
                bookmarkDao.deleteByUrl(tab.url)
            } else {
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
            updateActiveTab { it.copy(isBookmarked = !isCurrentlyBookmarked) }
        }
    }

    fun removeBookmark(url: String) {
        viewModelScope.launch {
            bookmarkDao.deleteByUrl(url)
            val currentUrl = _state.value.currentUrl
            if (currentUrl == url) {
                updateActiveTab { it.copy(isBookmarked = false) }
            }
        }
    }

    fun removeBookmarkById(id: Long) {
        viewModelScope.launch {
            val bookmark = _bookmarks.value.find { it.id == id }
            bookmark?.let {
                bookmarkDao.deleteById(id)
                val currentUrl = _state.value.currentUrl
                if (currentUrl == it.url) {
                    updateActiveTab { tab -> tab.copy(isBookmarked = false) }
                }
            }
        }
    }

    fun updateBookmark(id: Long, newTitle: String, newUrl: String) {
        viewModelScope.launch {
            val oldBookmark = _bookmarks.value.find { it.id == id }
            if (oldBookmark != null) {
                if (oldBookmark.title != newTitle) {
                    bookmarkDao.updateTitle(id, newTitle)
                }
                if (oldBookmark.url != newUrl) {
                    bookmarkDao.updateUrl(id, newUrl)
                    val faviconUrl = generateFaviconUrl(newUrl)
                    bookmarkDao.updateFavicon(id, faviconUrl)
                }
            }
        }
    }

    fun addBookmark(title: String, url: String) {
        viewModelScope.launch {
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

    fun loadUrl(url: String) {
        if (url.isBlank()) return

        val finalUrl = if (!url.startsWith("http://") && !url.startsWith("https://")) {
            "https://$url"
        } else {
            url
        }

        getCapturedUrls(_state.value.activeTabId).clear()

        _state.update { state ->
            val updatedTabs = state.tabs.map { tab ->
                if (tab.id == state.activeTabId) {
                    tab.copy(
                        url = finalUrl,
                        isLoading = true,
                        title = "",
                        sniffedLinks = emptyList(),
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
                logs = emptyList(),
                siteConfig = SiteConfigs.getConfig(finalUrl)
            )
        }

        // 查找域名对应的嗅探模式绑定
        // 优先级：书签绑定 > 站点配置 > 全局设置（保留当前模式）
        viewModelScope.launch {
            val matchingBookmark = findBookmarkForDomain(finalUrl)
            if (matchingBookmark != null && matchingBookmark.sniffMode.isNotEmpty()) {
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

    fun goHome() {
        _state.update { state ->
            val updatedTabs = state.tabs.map { tab ->
                if (tab.id == state.activeTabId) {
                    tab.copy(url = "", title = "新标签页")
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
        updateActiveTab(tabId) { it.copy(isLoading = true) }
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
        // 写入历史记录（仅 http/https 地址，内部已做过滤）
        recordHistory(url, title)
        viewModelScope.launch {
            val isBookmarked = bookmarkDao.existsByUrl(url)
            updateActiveTab(tabId) { it.copy(isBookmarked = isBookmarked) }
        }
    }

    fun updateNavigationState(canGoBack: Boolean, canGoForward: Boolean, tabId: String? = null) {
        updateActiveTab(tabId) { it.copy(canGoBack = canGoBack, canGoForward = canGoForward) }
    }

    fun onPageTitleChanged(title: String, tabId: String? = null) {
        if (title.isNotBlank()) {
            updateActiveTab(tabId) { it.copy(title = title) }
        }
    }

    private fun updateActiveTab(tabId: String? = null, transform: (Tab) -> Tab) {
        _state.update { state ->
            val targetId = tabId ?: state.activeTabId
            val updatedTabs = state.tabs.map { tab ->
                if (tab.id == targetId) {
                    transform(tab)
                } else {
                    tab
                }
            }
            state.copy(tabs = updatedTabs)
        }
    }

    // ==================== 嗅探处理 ====================

    fun onM3u8Sniffed(url: String, headers: Map<String, String>, source: SniffSource = SniffSource.DOM, tabId: String? = null) {
        if (!shouldProcessSniff(url)) return
        val captured = getCapturedUrls(tabId)
        if (url.isBlank() || url in captured) return
        captured.add(url)

        // 非 M3U8 媒体资源直接创建链接，跳过 M3U8 解析
        if (!url.contains(".m3u8", ignoreCase = true)) {
            addDirectMediaLink(url, headers, source, tabId)
            return
        }

        // 设置嗅探状态为 SCANNING
        updateActiveTab(tabId) { it.copy(sniffState = SniffState.SCANNING, sniffProgress = "正在解析链接...", sniffFailureReason = "") }
        // 启动超时检测
        startSniffTimeoutCheck(tabId)

        viewModelScope.launch {
            try {
                parseM3u8Link(url, null, headers, source, tabId)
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

    fun onNetworkM3u8Sniffed(url: String, tabId: String? = null) {
        if (!shouldProcessSniff(url)) return
        val captured = getCapturedUrls(tabId)
        if (url.isBlank() || url in captured) return
        captured.add(url)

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
     * Kotlin 网络层拦截到非 M3U8 媒体资源（MPD/MP4/FLV/WebM）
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
                response.close()

                if (contentLength > 0) {
                    // 基于文件大小估算视频时长（假设平均码率 2Mbps）
                    val estimatedDuration = contentLength * 8.0 / 2_000_000
                    if (minVideoDuration > 0 && estimatedDuration > 0 && estimatedDuration < minVideoDuration) {
                        // 更新链接时长，触发短视频过滤
                        updateActiveTab(tabId) { tab ->
                            val updatedLinks = tab.sniffedLinks.filterNot { it.url == url }
                            tab.copy(sniffedLinks = updatedLinks)
                        }
                        addLog("已过滤短视频广告 (≈${formatDuration(estimatedDuration)}, ${contentLength / 1024}KB): ${url.substringAfterLast('/').take(40)}")
                    } else if (estimatedDuration > 0) {
                        // 更新链接的时长信息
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
     */
    private fun addDirectMediaLink(url: String, headers: Map<String, String>, source: SniffSource, tabId: String?) {
        // 广告 URL 过滤
        if (SiteConfigs.isAdUrl(url)) {
            addLog("已过滤广告资源: ${url.substringAfterLast('/').take(40)}")
            return
        }

        val mediaType = when {
            url.contains(".mpd", ignoreCase = true) -> "DASH"
            url.contains(".mp4", ignoreCase = true) -> "MP4"
            url.contains(".flv", ignoreCase = true) -> "FLV"
            url.contains(".webm", ignoreCase = true) -> "WebM"
            else -> "媒体"
        }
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
                duration = m3u8Data.segments.sumOf { it.duration },
                variants = variants,
                isPlaylist = variants.isNotEmpty(),
                source = source
            )

            addSniffedLink(link, tabId)
            addLog("解析成功: ${formatDuration(link.duration)}${if (variants.isNotEmpty()) "，${variants.size} 个分辨率" else ""}")

        } catch (e: Exception) {
            try {
                val fetchedContent = content ?: fetchContent(url, headers)
                if (fetchedContent != null && fetchedContent.contains("#EXT-X-STREAM-INF")) {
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

    private fun addSniffedLink(link: SniffedLink, tabId: String? = null) {
        // 短视频过滤：已知时长且低于阈值的直接跳过
        if (minVideoDuration > 0 && link.duration > 0 && link.duration < minVideoDuration) {
            addLog("已过滤短视频 (${formatDuration(link.duration)}): ${link.url.substringAfterLast('/').take(40)}")
            return
        }
        updateActiveTab(tabId) { tab ->
            if (tab.sniffedLinks.any { it.url == link.url }) tab
            else tab.copy(sniffedLinks = tab.sniffedLinks + link)
        }
    }

    // ==================== 深度扫描 ====================

    fun triggerDeepScan() {
        jsExecutor?.invoke("CatCatchSniffer.deepScan()") ?: addLog("WebView 未就绪")
        addLog("触发深度扫描...")
    }

    // ==================== 添加任务 ====================

    fun addTask(link: SniffedLink) {
        viewModelScope.launch {
            try {
                val (saveMode, effectiveOutputDir) = getSaveModeAndDir()
                val fileName = getUniqueFileName(link.fileName.ifEmpty { generateFileName(link.url) }, effectiveOutputDir)
                // 补充 Cookie：嗅探时可能未携带，添加任务时从 CookieManager 实时提取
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

    fun addTask(url: String) {
        val link = _state.value.activeTabSniffedLinks.find { it.url == url }
        if (link != null) {
            addTask(link)
        } else {
            viewModelScope.launch {
                try {
                    val (saveMode, effectiveOutputDir) = getSaveModeAndDir()
                    val fileName = getUniqueFileName(generateFileName(url), effectiveOutputDir)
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

    fun toggleSnifferPanel() {
        _state.update { it.copy(isSnifferPanelOpen = !it.isSnifferPanelOpen) }
    }

    fun closeSnifferPanel() {
        _state.update { it.copy(isSnifferPanelOpen = false) }
    }

    /**
     * 更新嗅探弹窗中指定的裁剪开头秒数
     * @param seconds -1 表示跟随全局设置，0 表示不裁剪，大于 0 表示裁掉该秒数
     */
    fun setSniffTrimStartSeconds(seconds: Int) {
        _state.update { it.copy(sniffTrimStartSeconds = if (seconds < 0) com.catcatch.domain.model.TRIM_FOLLOW_GLOBAL else seconds) }
    }

    fun setSniffMode(mode: SniffMode, persistForDomain: Boolean = false) {
        android.util.Log.d("CatCatch", "setSniffMode: ${mode.name}, persist=$persistForDomain")
        _state.update { it.copy(sniffMode = mode) }

        // 如果需要持久化到域名
        if (persistForDomain) {
            val currentUrl = _state.value.currentUrl
            if (currentUrl.isNotEmpty()) {
                viewModelScope.launch {
                    val bookmarks = bookmarkDao.getAllOnce()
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
    fun stopSniffing() {
        updateActiveTab { it.copy(sniffState = SniffState.IDLE, sniffProgress = "") }
        addLog("停止嗅探")
    }

    // 新增: 启动嗅探超时检测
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

    // 新增: 更新嗅探结果状态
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

    fun selectVariant(linkUrl: String, variantIndex: Int) {
        updateActiveTab { tab ->
            val updatedLinks = tab.sniffedLinks.map { link ->
                if (link.url == linkUrl) link.copy(selectedVariantIndex = variantIndex) else link
            }
            tab.copy(sniffedLinks = updatedLinks)
        }
    }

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

    private fun flushLogs() {
        if (logBuffer.isEmpty()) return
        val batch = logBuffer.toList()
        logBuffer.clear()
        _state.update {
            val newLogs = (it.logs + batch).takeLast(100)
            it.copy(logs = newLogs)
        }
    }

    fun clearSuccess() {
        _state.update { it.copy(success = null) }
    }

    fun clearError() {
        _state.update { it.copy(error = null) }
    }

    // ==================== 链接上下文菜单 ====================

    fun showLinkContextMenu(url: String) {
        _state.update { it.copy(linkContextMenuUrl = url) }
    }

    fun dismissLinkContextMenu() {
        _state.update { it.copy(linkContextMenuUrl = null) }
    }

    fun openLinkInNewTab(url: String) {
        dismissLinkContextMenu()
        newTab()
        loadUrl(url)
    }

    // ==================== 辅助函数 ====================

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
     */
    private suspend fun getSaveModeAndDir(): Pair<Int, String> {
        val useDirPicker = settingsRepository.useDirPicker.first()
        val downloadDirUri = settingsRepository.downloadDirUri.first()
        val downloadDir = settingsRepository.downloadDir.first()
        return if (useDirPicker && downloadDirUri != null) {
            1 to downloadDirUri
        } else {
            0 to downloadDir
        }
    }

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

            name.takeIf { it.isNotEmpty() && it.length > 2 } ?: "video_${System.currentTimeMillis() / 1000}"
        }

        // 如果有多个结果，添加序号
        return if (index > 0) "${baseName}_${index + 1}" else baseName
    }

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
     */
    private fun domainsMatch(url1: String, url2: String): Boolean {
        val d1 = extractDomain(url1)
        val d2 = extractDomain(url2)
        if (d1.isEmpty() || d2.isEmpty()) return false
        return d1 == d2 || d1.endsWith(".$d2") || d2.endsWith(".$d1")
    }

    /**
     * 查找域名对应的书签（有嗅探模式绑定）
     */
    private fun findBookmarkForDomain(url: String): BookmarkEntity? {
        return _bookmarks.value.find { bm ->
            domainsMatch(bm.url, url) && bm.sniffMode.isNotEmpty()
        }
    }

    /**
     * 更新书签的嗅探模式绑定
     */
    fun updateBookmarkSniffMode(bookmarkId: Long, sniffMode: SniffMode?) {
        viewModelScope.launch {
            bookmarkDao.updateSniffMode(bookmarkId, sniffMode?.name ?: "")
            addLog("更新书签嗅探模式: ${sniffMode?.label ?: "默认"}")
        }
    }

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

    private fun parseVariants(content: String, baseUrl: String): List<Variant> {
        val variants = mutableListOf<Variant>()
        val lines = content.lines()

        for (i in lines.indices) {
            val line = lines[i].trim()
            if (!line.startsWith("#EXT-X-STREAM-INF:")) continue

            val bandwidth = Regex("BANDWIDTH=(\\d+)").find(line)?.groupValues?.get(1)?.toLongOrNull() ?: 0
            val resolution = Regex("RESOLUTION=([\\d]+x[\\d]+)").find(line)?.groupValues?.get(1)
            val codecs = Regex("CODECS=\"([^\"]+)\"").find(line)?.groupValues?.get(1)
            val frameRate = Regex("FRAME-RATE=([\\d.]+)").find(line)?.groupValues?.get(1)?.toDoubleOrNull()

            val nextLine = lines.getOrNull(i + 1)?.trim()
            if (nextLine != null && !nextLine.startsWith("#")) {
                val variantUrl = if (nextLine.startsWith("http")) {
                    nextLine
                } else {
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

        return variants.sortedByDescending { it.bandwidth }
    }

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
            val validActiveId = if (tabs.any { it.id == activeTabId }) activeTabId else tabs.first().id
            Pair(tabs, validActiveId)
        } catch (e: Exception) {
            null
        }
    }

    companion object {
        private const val MAX_TITLE_LENGTH = 50
        private const val SNIFF_THROTTLE_MS = 3000L // 同一 URL 3 秒内不重复处理
        // 历史记录搜索防抖间隔（毫秒），避免每次输入都触发数据库查询
        private const val HISTORY_SEARCH_DEBOUNCE_MS = 300L
        // 历史记录最大保留条数，超出后自动裁剪最旧记录，防止数据库无限膨胀
        private const val MAX_HISTORY_COUNT = 1000
        // 新标签页的默认占位标题，写入历史记录时需过滤
        private const val DEFAULT_TAB_TITLE = "新标签页"
    }
}