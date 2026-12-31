package com.catcatch.ui.browser

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.net.http.SslError
import android.view.View
import android.view.ViewGroup
import android.webkit.JsPromptResult
import android.webkit.JsResult
import android.webkit.PermissionRequest
import android.webkit.SslErrorHandler
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCut
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.StarOutline
import coil.compose.AsyncImage
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Snackbar
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.hilt.navigation.compose.hiltViewModel
import com.catcatch.data.local.BookmarkEntity
import com.catcatch.data.local.HistoryEntity
import com.catcatch.ui.browser.config.SiteConfigs
import com.catcatch.ui.browser.model.SniffSource
import com.catcatch.ui.browser.model.Tab
import com.catcatch.util.PermissionUtil

/**
 * 浏览器页面
 */
private const val DESKTOP_USER_AGENT =
    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

/**
 * 早期 XHR/fetch 拦截脚本（onPageStarted 注入）
 * 在页面脚本执行前 hook 网络请求，确保 HLS.js 等播放器的 M3U8 请求不被遗漏
 * 记录所有 XHR/fetch 响应的 URL + Content-Type，供后续 sniffer.js 完整过滤
 */
private val EARLY_INTERCEPTOR_SCRIPT = """
(function(){
    if (window._catcatchEarlyHooked) return;
    window._catcatchEarlyHooked = true;
    // 记录所有 XHR/fetch 响应（URL + Content-Type + 状态码），供 sniffer.js 后续检查
    window._catcatchEarlyResponses = [];

    var origOpen = XMLHttpRequest.prototype.open;
    XMLHttpRequest.prototype.open = function(method, url) {
        this._ccUrl = url;
        this.addEventListener('load', function() {
            try {
                var u = String(this._ccUrl || '');
                var ct = '';
                try { ct = this.getResponseHeader('content-type') || ''; } catch(e) {}
                window._catcatchEarlyResponses.push({url: u, status: this.status, ct: ct});
            } catch(e) {}
        });
        return origOpen.apply(this, arguments);
    };
    var origFetch = window.fetch;
    window.fetch = function(input, init) {
        var url = (input && input.url) || String(input);
        return origFetch.apply(this, arguments).then(function(resp) {
            try {
                var ct = resp.headers.get('content-type') || '';
                window._catcatchEarlyResponses.push({url: url, status: resp.status, ct: ct});
            } catch(e) {}
            return resp;
        });
    };
})();
""".trimIndent()

@Composable
fun BrowserScreen(
    viewModel: BrowserViewModel = hiltViewModel()
) {
    val state by viewModel.state.collectAsState()
    val bookmarks by viewModel.bookmarks.collectAsState()
    // 历史记录列表与搜索关键字（用于历史记录管理面板）
    val historyList by viewModel.history.collectAsState()
    val historyQuery by viewModel.historyQuery.collectAsState()
    val focusManager = LocalFocusManager.current
    val context = LocalContext.current

    // 同步加载 JS 脚本（避免 LaunchedEffect 异步导致首次页面加载时脚本为空）
    val snifferScript = remember {
        try {
            val script = context.assets.open("sniffer.js").bufferedReader().use { it.readText() }
            android.util.Log.d("CatCatch", "sniffer.js 同步加载成功, 长度=${script.length}")
            script
        } catch (e: Exception) {
            android.util.Log.e("CatCatch", "sniffer.js 加载失败", e)
            ""
        }
    }

    // WebChromeClient 所需的状态
    val activity = context as? ComponentActivity
    var pendingFileCallback by remember { mutableStateOf<ValueCallback<Array<Uri>>?>(null) }
    var pendingPermissionRequest by remember { mutableStateOf<PendingBrowserPermissionRequest?>(null) }
    var fullScreenContent by remember { mutableStateOf<BrowserFullScreenContent?>(null) }

    val fileChooserLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val callback = pendingFileCallback
        pendingFileCallback = null
        callback?.onReceiveValue(
            if (result.resultCode == Activity.RESULT_OK) extractSelectedUris(result.data) else null
        )
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { grantResults ->
        val pending = pendingPermissionRequest ?: return@rememberLauncherForActivityResult
        pendingPermissionRequest = null
        val grantable = filterGrantableWebResources(pending.request.resources, context, grantResults)
        if (grantable.isNotEmpty()) {
            pending.request.grant(grantable)
            viewModel.addLog("[权限] 已授予网页权限: ${grantable.joinToString()}")
        } else {
            pending.request.deny()
            viewModel.addLog("[权限] 网页权限请求被拒绝")
        }
    }

    val chromeHandlers = BrowserChromeHandlers(
        showFileChooser = { callback, params ->
            pendingFileCallback?.onReceiveValue(null)
            pendingFileCallback = callback
            try {
                fileChooserLauncher.launch(buildFileChooserIntent(params))
                true
            } catch (e: Exception) {
                pendingFileCallback = null
                callback.onReceiveValue(null)
                viewModel.addLog("[文件选择] 打开失败: ${e.message}")
                false
            }
        },
        requestWebPermissions = { request ->
            val androidPerms = getAndroidPermissionsForWebResources(request.resources)
            val missing = PermissionUtil.getDeniedPermissions(context, androidPerms)
            if (missing.isEmpty()) {
                val grantable = filterGrantableWebResources(request.resources, context)
                if (grantable.isNotEmpty()) {
                    request.grant(grantable)
                    viewModel.addLog("[权限] 已授予网页权限: ${grantable.joinToString()}")
                } else {
                    request.deny()
                }
            } else if (activity != null) {
                pendingPermissionRequest = PendingBrowserPermissionRequest(request)
                permissionLauncher.launch(missing.toTypedArray())
            } else {
                request.deny()
                viewModel.addLog("[权限] 当前上下文不支持系统权限请求")
            }
        },
        showCustomView = { view, callback ->
            fullScreenContent?.callback?.onCustomViewHidden()
            fullScreenContent = BrowserFullScreenContent(view, callback)
            viewModel.addLog("[浏览器] 进入全屏视频模式")
        },
        hideCustomView = {
            fullScreenContent?.callback?.onCustomViewHidden()
            fullScreenContent = null
        }
    )

    // 成功/错误消息自动清除
    LaunchedEffect(state.success) {
        if (state.success != null) {
            kotlinx.coroutines.delay(2000)
            viewModel.clearSuccess()
        }
    }

    LaunchedEffect(state.error) {
        if (state.error != null) {
            kotlinx.coroutines.delay(3000)
            viewModel.clearError()
        }
    }

    // 返回键处理：优先关闭覆盖层，再处理浏览器导航
    BackHandler(enabled = true) {
        when {
            state.isSnifferPanelOpen -> viewModel.closeSnifferPanel()
            state.linkContextMenuUrl != null -> viewModel.dismissLinkContextMenu()
            state.isBookmarkManagerOpen -> viewModel.closeBookmarkManager()
            // 历史记录面板优先级高于标签面板，保证返回键先关闭最上层的覆盖层
            state.isHistoryManagerOpen -> viewModel.closeHistoryManager()
            state.isTabManagerOpen -> viewModel.closeTabManager()
            state.mode == BrowserMode.BROWSING && state.canGoBack -> viewModel.goBack()
            state.mode == BrowserMode.BROWSING -> viewModel.goHome()
            else -> Toast.makeText(context, "没有上一页了", Toast.LENGTH_SHORT).show()
        }
    }

    // 本地 URL 输入状态
    var localUrl by remember { mutableStateOf(state.currentUrl) }
    var isEditing by remember { mutableStateOf(false) }
    // 嗅探结果「一键清空」的二次确认弹窗显隐状态
    var showClearSniffConfirm by remember { mutableStateOf(false) }
    LaunchedEffect(state.currentUrl) {
        if (!isEditing && localUrl != state.currentUrl) {
            localUrl = state.currentUrl
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        Column(modifier = Modifier.fillMaxSize()) {
            // 顶部地址栏
            AddressBar(
                tabCount = state.tabCount,
                url = localUrl,
                isLoading = state.isLoading,
                canGoBack = state.canGoBack,
                canGoForward = state.canGoForward,
                isNewTab = state.mode == BrowserMode.NEW_TAB,
                isBookmarked = state.isCurrentTabBookmarked,
                onUrlChange = { newUrl ->
                    isEditing = true
                    localUrl = newUrl
                },
                onLoad = {
                    isEditing = false
                    focusManager.clearFocus()
                    viewModel.loadUrl(localUrl)
                },
                onHome = {
                    localUrl = ""
                    viewModel.goHome()
                },
                onBack = { viewModel.goBack() },
                onForward = { viewModel.goForward() },
                onRefresh = { viewModel.loadUrl(localUrl) },
                onTabManager = viewModel::toggleTabManager,
                onBookmark = { viewModel.toggleBookmark() },
                onBookmarkManager = { viewModel.toggleBookmarkManager() },
                // 历史记录管理按钮入口
                onHistoryManager = { viewModel.toggleHistoryManager() }
            )

            // 加载进度条
            if (state.isLoading && state.mode == BrowserMode.BROWSING) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }

            // 嗅探结果提示条（动态显示进度）
            if (state.isSniffing || state.activeTabSniffedLinks.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            if (state.isSniffing) MaterialTheme.colorScheme.tertiaryContainer
                            else MaterialTheme.colorScheme.primaryContainer
                        )
                        .clickable(enabled = state.activeTabSniffedLinks.isNotEmpty()) {
                            viewModel.toggleSnifferPanel()
                        }
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (state.isSniffing) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onTertiaryContainer
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                        }
                        Text(
                            text = if (state.isSniffing) {
                                state.sniffProgress.ifEmpty { "正在嗅探..." }
                            } else if (state.activeTabSniffedLinks.isNotEmpty()) {
                                "发现 ${state.activeTabSniffedLinks.size} 个媒体链接"
                            } else if (state.sniffFailureReason.isNotEmpty()) {
                                state.sniffFailureReason
                            } else {
                                "未发现媒体链接"
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (state.isSniffing) {
                                MaterialTheme.colorScheme.onTertiaryContainer
                            } else if (state.sniffFailureReason.isNotEmpty()) {
                                MaterialTheme.colorScheme.error
                            } else {
                                MaterialTheme.colorScheme.onPrimaryContainer
                            }
                        )
                    }
                    if (state.activeTabSniffedLinks.isNotEmpty()) {
                        Text(
                            "点击查看详情",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.7f)
                        )
                    }
                }
            }

            // 内容区
            Box(modifier = Modifier.weight(1f)) {
                CatCatchWebView(
                    tabs = state.tabs,
                    activeTabId = state.activeTabId,
                    snifferScript = snifferScript,
                    viewModel = viewModel,
                    chromeHandlers = chromeHandlers,
                    siteConfig = state.siteConfig
                )

                // 新标签页遮罩 + WebView 加载占位
                if (state.mode != BrowserMode.BROWSING) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(MaterialTheme.colorScheme.surface)
                    ) {
                        NewTabContent(
                            bookmarks = bookmarks,
                            onBookmarkClick = { url -> viewModel.loadUrl(url) },
                            onBookmarkDelete = { url -> viewModel.removeBookmark(url) }
                        )
                    }
                } else if (state.isLoading) {
                    // WebView 加载中时显示占位，避免白屏
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(MaterialTheme.colorScheme.surface),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            CircularProgressIndicator()
                            Spacer(modifier = Modifier.height(16.dp))
                            Text(
                                text = "页面加载中...",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }

        // 悬浮嗅探按钮
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(16.dp),
            contentAlignment = Alignment.BottomEnd
        ) {
            FloatingActionButton(
                onClick = { viewModel.toggleSnifferPanel() },  // 始终打开面板
                containerColor = when {
                    state.isSniffing -> MaterialTheme.colorScheme.tertiary
                    state.activeTabSniffedLinks.isNotEmpty() -> MaterialTheme.colorScheme.primary
                    else -> MaterialTheme.colorScheme.surfaceVariant
                }
            ) {
                if (state.isSniffing) {
                    // 嗅探中：显示旋转动画
                    CircularProgressIndicator(
                        modifier = Modifier.size(24.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onTertiary
                    )
                } else {
                    Icon(
                        Icons.Default.Search,
                        contentDescription = "嗅探",
                        tint = if (state.activeTabSniffedLinks.isNotEmpty()) {
                            MaterialTheme.colorScheme.onPrimary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        }
                    )
                }
            }
        }

        // 标签管理器覆盖层
        AnimatedVisibility(
            visible = state.isTabManagerOpen,
            enter = fadeIn() + slideInHorizontally(initialOffsetX = { -it / 3 }),
            exit = fadeOut() + slideOutHorizontally(targetOffsetX = { -it / 3 })
        ) {
            Box(modifier = Modifier.fillMaxSize()) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.5f))
                        .clickable { viewModel.closeTabManager() }
                )

                Row(modifier = Modifier.fillMaxSize()) {
                    Column(
                        modifier = Modifier
                            .fillMaxHeight()
                            .fillMaxWidth(0.33f)
                            .background(MaterialTheme.colorScheme.surface)
                            .padding(12.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                "标签",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Row {
                                IconButton(onClick = { viewModel.closeAllTabs() }) {
                                    Icon(Icons.Default.DeleteSweep, "清除所有标签")
                                }
                                IconButton(onClick = { viewModel.newTab() }) {
                                    Icon(Icons.Default.Add, "新建标签")
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(16.dp))

                        LazyColumn(modifier = Modifier.weight(1f)) {
                            items(state.tabs, key = { it.id }) { tab ->
                                TabItem(
                                    tab = tab,
                                    isActive = tab.id == state.activeTabId,
                                    onClick = { viewModel.switchTab(tab.id) },
                                    onClose = { viewModel.closeTab(tab.id) }
                                )
                            }
                        }
                    }

                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .clickable(
                                onClick = { viewModel.closeTabManager() },
                                indication = null,
                                interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
                            )
                    )
                }
            }
        }

        // 书签管理器覆盖层
        AnimatedVisibility(
            visible = state.isBookmarkManagerOpen,
            enter = fadeIn() + slideInHorizontally(initialOffsetX = { it / 3 }),
            exit = fadeOut() + slideOutHorizontally(targetOffsetX = { it / 3 })
        ) {
            Box(modifier = Modifier.fillMaxSize()) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.5f))
                        .clickable { viewModel.closeBookmarkManager() }
                )

                Row(modifier = Modifier.fillMaxSize(), horizontalArrangement = Arrangement.End) {
                    // 右侧空白（点击关闭）
                    Box(
                        modifier = Modifier
                            .fillMaxHeight()
                            .weight(1f)
                            .clickable(
                                onClick = { viewModel.closeBookmarkManager() },
                                indication = null,
                                interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
                            )
                    )

                    // 右侧面板（宽度 50%）
                    BookmarkManagerPanel(
                        bookmarks = bookmarks,
                        onClose = { viewModel.closeBookmarkManager() },
                        onBookmarkClick = { url -> viewModel.loadBookmark(url) },
                        onBookmarkDelete = { id -> viewModel.removeBookmarkById(id) },
                        onBookmarksDelete = { ids -> viewModel.deleteSelectedBookmarks(ids) },
                        onBookmarkAdd = { title, url -> viewModel.addBookmark(title, url) },
                        onBookmarkOpenInNewTab = { url -> viewModel.openLinkInNewTab(url) }
                    )
                }
            }
        }

        // 历史记录管理覆盖层：结构与书签面板一致，右侧滑入半屏面板
        AnimatedVisibility(
            visible = state.isHistoryManagerOpen,
            enter = fadeIn() + slideInHorizontally(initialOffsetX = { it / 3 }),
            exit = fadeOut() + slideOutHorizontally(targetOffsetX = { it / 3 })
        ) {
            Box(modifier = Modifier.fillMaxSize()) {
                // 半透明遮罩，点击空白处关闭面板
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.5f))
                        .clickable { viewModel.closeHistoryManager() }
                )

                Row(modifier = Modifier.fillMaxSize(), horizontalArrangement = Arrangement.End) {
                    // 右侧空白区域（点击关闭）
                    Box(
                        modifier = Modifier
                            .fillMaxHeight()
                            .weight(1f)
                            .clickable(
                                onClick = { viewModel.closeHistoryManager() },
                                indication = null,
                                interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
                            )
                    )

                    // 右侧历史记录面板（宽度 50%）
                    HistoryManagerPanel(
                        history = historyList,
                        query = historyQuery,
                        onQueryChange = { viewModel.setHistoryQuery(it) },
                        onClose = { viewModel.closeHistoryManager() },
                        onItemClick = { url -> viewModel.openHistoryInCurrentTab(url) },
                        onItemDelete = { id -> viewModel.deleteHistory(id) },
                        onItemsDelete = { ids -> viewModel.deleteSelectedHistory(ids) },
                        onClearAll = { viewModel.clearHistory() },
                        onOpenInNewTab = { url -> viewModel.openHistoryInNewTab(url) }
                    )
                }
            }
        }

        // 嗅探结果弹窗
        if (state.isSnifferPanelOpen) {
            AlertDialog(
                onDismissRequest = { viewModel.closeSnifferPanel() },
                title = {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("嗅探结果")
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            // 一键清空：带二次确认，避免误触丢失全部嗅探结果
                            TextButton(
                                onClick = { showClearSniffConfirm = true },
                                enabled = state.activeTabSniffedLinks.isNotEmpty()
                            ) {
                                Text("清空", color = MaterialTheme.colorScheme.error)
                            }
                            TextButton(onClick = { viewModel.addAllTasks() }) {
                                Text("全部添加")
                            }
                        }
                    }
                },
                text = {
                    SnifferPanelContent(
                        links = state.activeTabSniffedLinks,
                        sniffMode = state.sniffMode,
                        isSniffing = state.isSniffing,
                        trimStartSeconds = state.sniffTrimStartSeconds,
                        globalTrimStartSeconds = state.globalTrimStartSeconds,
                        onSelectVariant = { url, index -> viewModel.selectVariant(url, index) },
                        onAddTask = { link -> viewModel.addTask(link) },
                        onRemoveLink = { url -> viewModel.removeSniffedLink(url) },
                        onSniffModeChange = { mode -> viewModel.setSniffMode(mode) },
                        onTrimStartChange = { seconds -> viewModel.setSniffTrimStartSeconds(seconds) },
                        onReSniff = { viewModel.reSniff() },
                        onStopSniffing = { viewModel.stopSniffing() },
                        onSaveAsDomainDefault = { mode -> viewModel.setSniffMode(mode, persistForDomain = true) }
                    )
                },
                confirmButton = {
                    TextButton(onClick = { viewModel.closeSnifferPanel() }) {
                        Text("关闭")
                    }
                },
                shape = RoundedCornerShape(16.dp)
            )
        }

        // 嗅探结果一键清空的二次确认弹窗
        if (showClearSniffConfirm) {
            AlertDialog(
                onDismissRequest = { showClearSniffConfirm = false },
                title = { Text("清空嗅探结果") },
                text = {
                    Text("确定清空本次嗅探到的 ${state.activeTabSniffedLinks.size} 个链接？此操作不可撤销。")
                },
                confirmButton = {
                    TextButton(onClick = {
                        // 执行清空并关闭确认框，嗅探面板保持打开便于继续重新嗅探
                        viewModel.clearSniffedLinks()
                        showClearSniffConfirm = false
                    }) {
                        Text("清空", color = MaterialTheme.colorScheme.error)
                    }
                },
                dismissButton = {
                    TextButton(onClick = { showClearSniffConfirm = false }) {
                        Text("取消")
                    }
                }
            )
        }

        // 消息提示
        state.success?.let { message ->
            Snackbar(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(16.dp),
                containerColor = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer
            ) {
                Text(message)
            }
        }

        state.error?.let { message ->
            Snackbar(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(16.dp),
                containerColor = MaterialTheme.colorScheme.errorContainer,
                contentColor = MaterialTheme.colorScheme.onErrorContainer
            ) {
                Text(message)
            }
        }

        // 长按链接上下文菜单
        state.linkContextMenuUrl?.let { url ->
            AlertDialog(
                onDismissRequest = { viewModel.dismissLinkContextMenu() },
                title = {
                    Text(
                        url,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                text = {
                    Column {
                        // 在新标签页中打开
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .clickable { viewModel.openLinkInNewTab(url) }
                                .padding(vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                Icons.Default.Add,
                                contentDescription = null,
                                modifier = Modifier.size(20.dp),
                                tint = MaterialTheme.colorScheme.primary
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Text("在新标签页中打开", style = MaterialTheme.typography.bodyLarge)
                        }
                        // 复制链接
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .clickable {
                                    val clipboard = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                                    clipboard.setPrimaryClip(android.content.ClipData.newPlainText("link", url))
                                    viewModel.dismissLinkContextMenu()
                                }
                                .padding(vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                Icons.Default.FileDownload,
                                contentDescription = null,
                                modifier = Modifier.size(20.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Text("复制链接", style = MaterialTheme.typography.bodyLarge)
                        }
                    }
                },
                confirmButton = {},
                dismissButton = {},
                shape = RoundedCornerShape(16.dp)
            )
        }

        // 全屏视频覆盖层
        fullScreenContent?.let { content ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(androidx.compose.ui.graphics.Color.Black)
            ) {
                AndroidView(
                    factory = { ctx ->
                        FrameLayout(ctx).apply {
                            layoutParams = FrameLayout.LayoutParams(
                                FrameLayout.LayoutParams.MATCH_PARENT,
                                FrameLayout.LayoutParams.MATCH_PARENT
                            )
                        }
                    },
                    modifier = Modifier.fillMaxSize(),
                    update = { container ->
                        val customView = content.view
                        if (customView.parent !== container) {
                            (customView.parent as? ViewGroup)?.removeView(customView)
                            container.removeAllViews()
                            container.addView(
                                customView,
                                FrameLayout.LayoutParams(
                                    FrameLayout.LayoutParams.MATCH_PARENT,
                                    FrameLayout.LayoutParams.MATCH_PARENT
                                )
                            )
                        }
                    }
                )
                IconButton(
                    onClick = {
                        val callback = content.callback
                        fullScreenContent = null
                        callback.onCustomViewHidden()
                    },
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(16.dp)
                ) {
                    Icon(
                        Icons.Default.Close,
                        contentDescription = "退出全屏",
                        tint = androidx.compose.ui.graphics.Color.White
                    )
                }
            }
        }
    }
}

@Composable
private fun AddressBar(
    tabCount: Int,
    url: String,
    isLoading: Boolean,
    canGoBack: Boolean,
    canGoForward: Boolean,
    isNewTab: Boolean,
    isBookmarked: Boolean,
    onUrlChange: (String) -> Unit,
    onLoad: () -> Unit,
    onHome: () -> Unit,
    onBack: () -> Unit,
    onForward: () -> Unit,
    onRefresh: () -> Unit,
    onTabManager: () -> Unit,
    onBookmark: () -> Unit,
    onBookmarkManager: () -> Unit,
    onHistoryManager: () -> Unit
) {
    val tabButtonSize = 36.dp
    // 导航按钮从 44dp 收紧到 40dp，为新增的历史记录按钮腾出空间，避免挤压地址输入框
    val navButtonSize = 40.dp
    val navIconSize = 22.dp

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .padding(horizontal = 4.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // 标签管理按钮
        Box(
            modifier = Modifier
                .size(tabButtonSize)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.surface)
                .border(
                    width = 1.dp,
                    color = MaterialTheme.colorScheme.outlineVariant,
                    shape = CircleShape
                )
                .clickable { onTabManager() },
            contentAlignment = Alignment.Center
        ) {
            Text(
                "$tabCount",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary
            )
        }

        Spacer(modifier = Modifier.width(6.dp))

        // URL 输入框
        Row(
            modifier = Modifier
                .weight(1f)
                .height(40.dp)
                .clip(RoundedCornerShape(20.dp))
                .background(MaterialTheme.colorScheme.surface)
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            BasicTextField(
                value = url,
                onValueChange = onUrlChange,
                modifier = Modifier.weight(1f),
                singleLine = true,
                textStyle = TextStyle(
                    fontSize = 14.sp,
                    color = MaterialTheme.colorScheme.onSurface
                ),
                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { onLoad() }),
                decorationBox = { innerTextField ->
                    Box {
                        if (url.isEmpty()) {
                            Text(
                                "输入网址",
                                style = TextStyle(
                                    fontSize = 14.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            )
                        }
                        innerTextField()
                    }
                }
            )

            Spacer(modifier = Modifier.width(8.dp))

            // 发送/刷新按钮
            IconButton(
                onClick = if (isNewTab) onLoad else onRefresh,
                modifier = Modifier.size(32.dp)
            ) {
                if (isLoading) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(20.dp),
                        strokeWidth = 2.dp
                    )
                } else {
                    Icon(
                        if (isNewTab) Icons.AutoMirrored.Filled.Send else Icons.Default.Refresh,
                        contentDescription = if (isNewTab) "跳转" else "刷新",
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }

        Spacer(modifier = Modifier.width(6.dp))

        // 后退按钮
        IconButton(
            onClick = onBack,
            enabled = canGoBack,
            modifier = Modifier.size(navButtonSize)
        ) {
            Icon(
                Icons.AutoMirrored.Filled.ArrowBack,
                "后退",
                modifier = Modifier.size(navIconSize)
            )
        }

        // 前进按钮
        IconButton(
            onClick = onForward,
            enabled = canGoForward,
            modifier = Modifier.size(navButtonSize)
        ) {
            Icon(
                Icons.AutoMirrored.Filled.ArrowForward,
                "前进",
                modifier = Modifier.size(navIconSize)
            )
        }

        // 书签按钮（五角星）- 移动到后退按钮左侧
        IconButton(
            onClick = onBookmark,
            modifier = Modifier.size(navButtonSize)
        ) {
            Icon(
                if (isBookmarked) Icons.Default.Star else Icons.Outlined.StarOutline,
                "书签",
                modifier = Modifier.size(navIconSize),
                tint = if (isBookmarked) Color.Black else MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        // 主页按钮
        IconButton(
            onClick = onHome,
            modifier = Modifier.size(navButtonSize)
        ) {
            Icon(
                Icons.Default.Home,
                "主页",
                modifier = Modifier.size(navIconSize)
            )
        }

        // 书签管理按钮（使用 Bookmark 图标）
        IconButton(
            onClick = onBookmarkManager,
            modifier = Modifier.size(navButtonSize)
        ) {
            Icon(
                Icons.Outlined.BookmarkBorder,
                "书签管理",
                modifier = Modifier.size(navIconSize)
            )
        }

        // 历史记录管理按钮：打开历史记录面板（支持搜索、单删、批量删除、清空、重新打开）
        IconButton(
            onClick = onHistoryManager,
            modifier = Modifier.size(navButtonSize)
        ) {
            Icon(
                Icons.Default.History,
                "历史记录",
                modifier = Modifier.size(navIconSize)
            )
        }
    }
}

// ==================== 新标签页内容 ====================

@Composable
private fun NewTabContent(
    bookmarks: List<BookmarkEntity>,
    onBookmarkClick: (String) -> Unit,
    onBookmarkDelete: (String) -> Unit
) {
    var bookmarkToDelete by remember { mutableStateOf<BookmarkEntity?>(null) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp)
    ) {
        if (bookmarks.isNotEmpty()) {
            LazyVerticalGrid(
                columns = GridCells.Fixed(4),
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(bookmarks) { bookmark ->
                    BookmarkGridItem(
                        bookmark = bookmark,
                        onClick = { onBookmarkClick(bookmark.url) },
                        onLongClick = { bookmarkToDelete = bookmark }
                    )
                }
            }
        } else {
            Text(
                "收藏网站后会在这里显示",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.align(Alignment.Center)
            )
        }
    }

    // 删除确认对话框
    bookmarkToDelete?.let { bookmark ->
        AlertDialog(
            onDismissRequest = { bookmarkToDelete = null },
            title = { Text("删除书签") },
            text = { Text("确定删除「${bookmark.title}」？") },
            confirmButton = {
                TextButton(onClick = {
                    onBookmarkDelete(bookmark.url)
                    bookmarkToDelete = null
                }) {
                    Text("删除", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { bookmarkToDelete = null }) {
                    Text("取消")
                }
            }
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun BookmarkGridItem(
    bookmark: BookmarkEntity,
    onClick: () -> Unit,
    onLongClick: () -> Unit
) {
    Column(
        modifier = Modifier
            .clip(RoundedCornerShape(12.dp))
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick
            )
            .padding(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // Favicon 图标
        Box(
            modifier = Modifier
                .size(56.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center
        ) {
            if (bookmark.faviconUrl.isNotEmpty()) {
                AsyncImage(
                    model = bookmark.faviconUrl,
                    contentDescription = bookmark.title,
                    modifier = Modifier
                        .size(48.dp)
                        .clip(RoundedCornerShape(12.dp))
                )
            } else {
                val host = try {
                    android.net.Uri.parse(bookmark.url).host?.take(1)?.uppercase() ?: ""
                } catch (e: Exception) {
                    ""
                }
                if (host.isNotEmpty()) {
                    Text(
                        text = host,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )
                } else {
                    Icon(
                        Icons.Default.Public,
                        contentDescription = bookmark.title,
                        modifier = Modifier.size(32.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(6.dp))

        // 标题
        Text(
            text = bookmark.title,
            style = MaterialTheme.typography.bodySmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.fillMaxWidth()
        )
    }
}

// ==================== 书签管理面板 ====================

@Composable
private fun BookmarkManagerPanel(
    bookmarks: List<BookmarkEntity>,
    onClose: () -> Unit,
    onBookmarkClick: (String) -> Unit,
    onBookmarkDelete: (Long) -> Unit,
    onBookmarksDelete: (Set<Long>) -> Unit,
    onBookmarkAdd: (String, String) -> Unit,
    onBookmarkOpenInNewTab: (String) -> Unit
) {
    var isSelectionMode by remember { mutableStateOf(false) }
    var selectedIds by remember { mutableStateOf(setOf<Long>()) }
    var showAddDialog by remember { mutableStateOf(false) }
    var showDeleteConfirmDialog by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxHeight()
            .fillMaxWidth(0.5f)
            .background(MaterialTheme.colorScheme.surface)
            .padding(12.dp)
    ) {
        // 标题栏
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                "书签管理",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            IconButton(onClick = onClose) {
                Icon(Icons.Default.Close, "关闭")
            }
        }

        // 操作栏（根据模式切换）
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (isSelectionMode) {
                // 多选模式：显示已选数量和操作按钮
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "已选 ${selectedIds.size} 项",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    // 全选/取消全选
                    TextButton(
                        onClick = {
                            selectedIds = if (selectedIds.size == bookmarks.size) {
                                emptySet()
                            } else {
                                bookmarks.map { it.id }.toSet()
                            }
                        }
                    ) {
                        Text(
                            if (selectedIds.size == bookmarks.size) "取消全选" else "全选",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
                Row {
                    TextButton(
                        onClick = {
                            isSelectionMode = false
                            selectedIds = emptySet()
                        }
                    ) {
                        Text("取消")
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    TextButton(
                        onClick = {
                            if (selectedIds.isNotEmpty()) {
                                showDeleteConfirmDialog = true
                            }
                        },
                        enabled = selectedIds.isNotEmpty()
                    ) {
                        Text(
                            "删除",
                            color = if (selectedIds.isNotEmpty()) MaterialTheme.colorScheme.error
                            else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            } else {
                // 普通模式：显示新增和批量管理按钮
                TextButton(onClick = { showAddDialog = true }) {
                    Icon(
                        Icons.Default.Add,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("新增")
                }
                TextButton(onClick = { isSelectionMode = true }) {
                    Icon(
                        Icons.Default.DeleteSweep,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("多选")
                }
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        // 书签列表
        if (bookmarks.isNotEmpty()) {
            LazyColumn(modifier = Modifier.weight(1f)) {
                items(bookmarks, key = { it.id }) { bookmark ->
                    BookmarkItem(
                        bookmark = bookmark,
                        isSelectionMode = isSelectionMode,
                        isSelected = selectedIds.contains(bookmark.id),
                        onClick = {
                            if (isSelectionMode) {
                                selectedIds = if (selectedIds.contains(bookmark.id)) {
                                    selectedIds - bookmark.id
                                } else {
                                    selectedIds + bookmark.id
                                }
                            } else {
                                onBookmarkClick(bookmark.url)
                            }
                        },
                        onDelete = { onBookmarkDelete(bookmark.id) },
                        onOpenInNewTab = { onBookmarkOpenInNewTab(bookmark.url) }
                    )
                }
            }
        } else {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    "暂无书签",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }

    // 新增书签对话框
    if (showAddDialog) {
        AddBookmarkDialog(
            onDismiss = { showAddDialog = false },
            onConfirm = { title, url ->
                onBookmarkAdd(title, url)
                showAddDialog = false
            }
        )
    }

    // 批量删除确认对话框
    if (showDeleteConfirmDialog) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirmDialog = false },
            title = { Text("批量删除书签") },
            text = { Text("确定删除选中的 ${selectedIds.size} 个书签？") },
            confirmButton = {
                TextButton(onClick = {
                    onBookmarksDelete(selectedIds)
                    selectedIds = emptySet()
                    isSelectionMode = false
                    showDeleteConfirmDialog = false
                }) {
                    Text("删除", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirmDialog = false }) {
                    Text("取消")
                }
            }
        )
    }
}

// ==================== 历史记录管理面板 ====================

/**
 * 历史记录管理面板
 * 提供：名称/地址模糊搜索、单条删除、多选批量删除、一键清空、点击打开、长按在新标签页打开
 * @param history 当前展示的历史记录列表（已由 ViewModel 按搜索关键字过滤）
 * @param query 搜索关键字（受控输入框的当前值）
 * @param onQueryChange 搜索关键字变更回调
 * @param onClose 关闭面板回调
 * @param onItemClick 点击某条记录（在当前标签页打开）
 * @param onItemDelete 删除单条记录
 * @param onItemsDelete 批量删除记录
 * @param onClearAll 清空全部记录
 * @param onOpenInNewTab 在新标签页打开记录
 */
@Composable
private fun HistoryManagerPanel(
    history: List<HistoryEntity>,
    query: String,
    onQueryChange: (String) -> Unit,
    onClose: () -> Unit,
    onItemClick: (String) -> Unit,
    onItemDelete: (Long) -> Unit,
    onItemsDelete: (Set<Long>) -> Unit,
    onClearAll: () -> Unit,
    onOpenInNewTab: (String) -> Unit
) {
    // 多选模式开关
    var isSelectionMode by remember { mutableStateOf(false) }
    // 已选中的历史记录 ID 集合
    var selectedIds by remember { mutableStateOf(setOf<Long>()) }
    // 批量删除确认弹窗显隐
    var showBatchDeleteConfirm by remember { mutableStateOf(false) }
    // 清空全部确认弹窗显隐
    var showClearAllConfirm by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxHeight()
            .fillMaxWidth(0.5f)
            .background(MaterialTheme.colorScheme.surface)
            .padding(12.dp)
    ) {
        // 标题栏
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                "历史记录",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            IconButton(onClick = onClose) {
                Icon(Icons.Default.Close, "关闭")
            }
        }

        // 搜索框：同时匹配标题与地址，输入即触发防抖查询
        OutlinedTextField(
            value = query,
            onValueChange = onQueryChange,
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 8.dp),
            singleLine = true,
            placeholder = { Text("搜索名称或地址") },
            leadingIcon = {
                Icon(
                    Icons.Default.Search,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
            },
            trailingIcon = {
                // 有输入内容时提供一键清除关键字的入口
                if (query.isNotEmpty()) {
                    IconButton(onClick = { onQueryChange("") }) {
                        Icon(
                            Icons.Default.Close,
                            contentDescription = "清除搜索",
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        )

        // 操作栏（根据模式切换）
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (isSelectionMode) {
                // 多选模式：显示已选数量与全选操作
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "已选 ${selectedIds.size} 项",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    TextButton(
                        onClick = {
                            // 全部选中 / 取消全部选中
                            selectedIds = if (selectedIds.size == history.size) {
                                emptySet()
                            } else {
                                history.map { it.id }.toSet()
                            }
                        }
                    ) {
                        Text(
                            if (selectedIds.size == history.size && history.isNotEmpty()) "取消全选" else "全选",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
                Row {
                    TextButton(
                        onClick = {
                            isSelectionMode = false
                            selectedIds = emptySet()
                        }
                    ) {
                        Text("取消")
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    TextButton(
                        onClick = { if (selectedIds.isNotEmpty()) showBatchDeleteConfirm = true },
                        enabled = selectedIds.isNotEmpty()
                    ) {
                        Text(
                            "删除",
                            color = if (selectedIds.isNotEmpty()) MaterialTheme.colorScheme.error
                            else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            } else {
                // 普通模式：提供多选与清空全部入口
                TextButton(
                    onClick = { isSelectionMode = true },
                    enabled = history.isNotEmpty()
                ) {
                    Icon(
                        Icons.Default.DeleteSweep,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("多选")
                }
                TextButton(
                    onClick = { showClearAllConfirm = true },
                    enabled = history.isNotEmpty()
                ) {
                    Icon(
                        Icons.Default.DeleteSweep,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        "清空全部",
                        color = if (history.isNotEmpty()) MaterialTheme.colorScheme.error
                        else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(4.dp))

        // 历史记录列表
        if (history.isNotEmpty()) {
            LazyColumn(modifier = Modifier.weight(1f)) {
                items(history, key = { it.id }) { item ->
                    HistoryItem(
                        history = item,
                        isSelectionMode = isSelectionMode,
                        isSelected = selectedIds.contains(item.id),
                        onClick = {
                            if (isSelectionMode) {
                                // 多选模式下点击切换选中状态
                                selectedIds = if (selectedIds.contains(item.id)) {
                                    selectedIds - item.id
                                } else {
                                    selectedIds + item.id
                                }
                            } else {
                                onItemClick(item.url)
                            }
                        },
                        onDelete = { onItemDelete(item.id) },
                        onOpenInNewTab = { onOpenInNewTab(item.url) }
                    )
                }
            }
        } else {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    // 有搜索关键字时提示无匹配结果，否则提示暂无记录
                    if (query.isNotBlank()) "没有匹配的历史记录" else "暂无历史记录",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }

    // 批量删除确认对话框
    if (showBatchDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showBatchDeleteConfirm = false },
            title = { Text("批量删除历史记录") },
            text = { Text("确定删除选中的 ${selectedIds.size} 条历史记录？") },
            confirmButton = {
                TextButton(onClick = {
                    onItemsDelete(selectedIds)
                    // 删除后退出多选模式并清空选中状态
                    selectedIds = emptySet()
                    isSelectionMode = false
                    showBatchDeleteConfirm = false
                }) {
                    Text("删除", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { showBatchDeleteConfirm = false }) { Text("取消") }
            }
        )
    }

    // 清空全部确认对话框
    if (showClearAllConfirm) {
        AlertDialog(
            onDismissRequest = { showClearAllConfirm = false },
            title = { Text("清空历史记录") },
            text = { Text("确定清空全部历史记录？此操作不可撤销。") },
            confirmButton = {
                TextButton(onClick = {
                    onClearAll()
                    selectedIds = emptySet()
                    isSelectionMode = false
                    showClearAllConfirm = false
                }) {
                    Text("清空", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearAllConfirm = false }) { Text("取消") }
            }
        )
    }
}

/**
 * 历史记录列表项
 * @param history 单条历史记录数据
 * @param isSelectionMode 是否处于多选模式（显示复选框）
 * @param isSelected 当前项是否被选中
 * @param onClick 点击回调（普通模式打开页面，多选模式切换选中）
 * @param onDelete 单条删除回调
 * @param onOpenInNewTab 在新标签页打开回调
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun HistoryItem(
    history: HistoryEntity,
    isSelectionMode: Boolean = false,
    isSelected: Boolean = false,
    onClick: () -> Unit,
    onDelete: () -> Unit,
    onOpenInNewTab: () -> Unit
) {
    var showContextMenu by remember { mutableStateOf(false) }

    Box {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 4.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(
                    if (isSelected) MaterialTheme.colorScheme.primaryContainer
                    else MaterialTheme.colorScheme.surfaceVariant
                )
                .combinedClickable(
                    onClick = onClick,
                    onLongClick = { if (!isSelectionMode) showContextMenu = true }
                )
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // 多选模式下显示复选框
            if (isSelectionMode) {
                Checkbox(
                    checked = isSelected,
                    onCheckedChange = { onClick() },
                    modifier = Modifier.padding(end = 8.dp)
                )
            }

            Column(modifier = Modifier.weight(1f)) {
                // 页面标题（为空时直接展示地址，避免出现两条完全相同的文本）
                Text(
                    history.title.ifBlank { history.url },
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    color = if (isSelected) MaterialTheme.colorScheme.onPrimaryContainer
                    else MaterialTheme.colorScheme.onSurface
                )
                // 有标题时才单独展示地址，避免与标题重复
                if (history.title.isNotBlank()) {
                    Text(
                        history.url,
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        color = if (isSelected) MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.7f)
                        else MaterialTheme.colorScheme.outline
                    )
                }
                // 访问时间，便于用户按时间辨认记录
                Text(
                    formatHistoryTime(history.visitedAt),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.outline
                )
            }

            // 单条删除按钮（非多选模式时显示）
            if (!isSelectionMode) {
                IconButton(
                    onClick = onDelete,
                    modifier = Modifier.size(32.dp)
                ) {
                    Icon(
                        Icons.Default.Close,
                        "删除该记录",
                        modifier = Modifier.size(18.dp),
                        tint = MaterialTheme.colorScheme.error
                    )
                }
            }
        }

        // 长按弹出菜单：在新标签页打开
        DropdownMenu(
            expanded = showContextMenu,
            onDismissRequest = { showContextMenu = false }
        ) {
            DropdownMenuItem(
                text = { Text("在新标签页打开") },
                onClick = {
                    showContextMenu = false
                    onOpenInNewTab()
                }
            )
        }
    }
}

/**
 * 把历史记录的访问时间戳格式化为「月-日 时:分」
 * @param timestamp 毫秒时间戳
 */
private fun formatHistoryTime(timestamp: Long): String {
    return try {
        java.text.SimpleDateFormat("MM-dd HH:mm", java.util.Locale.getDefault()).format(timestamp)
    } catch (e: Exception) {
        ""
    }
}

// ==================== 新增书签对话框 ====================

@Composable
private fun AddBookmarkDialog(
    onDismiss: () -> Unit,
    onConfirm: (String, String) -> Unit
) {
    var title by remember { mutableStateOf("") }
    var url by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("新增书签") },
        text = {
            Column {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("标题") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true
                )
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedTextField(
                    value = url,
                    onValueChange = { url = it },
                    label = { Text("网址") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    placeholder = { Text("https://") }
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(title, url) },
                enabled = title.isNotBlank() && url.isNotBlank()
            ) {
                Text("添加")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消")
            }
        }
    )
}

// ==================== 书签管理项 ====================

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun BookmarkItem(
    bookmark: BookmarkEntity,
    isSelectionMode: Boolean = false,
    isSelected: Boolean = false,
    onClick: () -> Unit,
    onDelete: () -> Unit,
    onOpenInNewTab: () -> Unit
) {
    var showContextMenu by remember { mutableStateOf(false) }

    Box {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 8.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(
                    if (isSelected) MaterialTheme.colorScheme.primaryContainer
                    else MaterialTheme.colorScheme.surfaceVariant
                )
                .combinedClickable(
                    onClick = onClick,
                    onLongClick = { if (!isSelectionMode) showContextMenu = true }
                )
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // 多选框（多选模式下显示）
            if (isSelectionMode) {
                Checkbox(
                    checked = isSelected,
                    onCheckedChange = { onClick() },
                    modifier = Modifier.padding(end = 8.dp)
                )
            }

            // Favicon
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(MaterialTheme.colorScheme.surface),
                contentAlignment = Alignment.Center
            ) {
                if (bookmark.faviconUrl.isNotEmpty()) {
                    AsyncImage(
                        model = bookmark.faviconUrl,
                        contentDescription = null,
                        modifier = Modifier
                            .size(32.dp)
                            .clip(RoundedCornerShape(6.dp))
                    )
                } else {
                    val host = try {
                        android.net.Uri.parse(bookmark.url).host?.take(1)?.uppercase() ?: ""
                    } catch (e: Exception) {
                        ""
                    }
                    if (host.isNotEmpty()) {
                        Text(
                            text = host,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        )
                    } else {
                        Icon(
                            Icons.Default.Public,
                            contentDescription = null,
                            modifier = Modifier.size(24.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.width(12.dp))

            // 书签信息
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    bookmark.title,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    color = if (isSelected) MaterialTheme.colorScheme.onPrimaryContainer
                    else MaterialTheme.colorScheme.onSurface
                )
                Text(
                    bookmark.url,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    color = if (isSelected) MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.7f)
                    else MaterialTheme.colorScheme.outline
                )
            }

            // 删除按钮（非选择模式时显示）
            if (!isSelectionMode) {
                IconButton(
                    onClick = onDelete,
                    modifier = Modifier.size(32.dp)
                ) {
                    Icon(
                        Icons.Default.Close,
                        "删除",
                        modifier = Modifier.size(18.dp),
                        tint = MaterialTheme.colorScheme.error
                    )
                }
            }
        }

        // 长按弹出菜单
        DropdownMenu(
            expanded = showContextMenu,
            onDismissRequest = { showContextMenu = false }
        ) {
            DropdownMenuItem(
                text = { Text("在新窗口打开") },
                leadingIcon = {
                    Icon(
                        Icons.Default.Add,
                        contentDescription = null,
                        modifier = Modifier.size(20.dp)
                    )
                },
                onClick = {
                    showContextMenu = false
                    onOpenInNewTab()
                }
            )
        }
    }
}

// ==================== 标签项 ====================

@Composable
private fun TabItem(
    tab: Tab,
    isActive: Boolean,
    onClick: () -> Unit,
    onClose: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(
                if (isActive) MaterialTheme.colorScheme.primaryContainer
                else MaterialTheme.colorScheme.surfaceVariant
            )
            .clickable { onClick() }
            .padding(12.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                tab.displayTitle,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                color = if (isActive) MaterialTheme.colorScheme.onPrimaryContainer
                else MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (!tab.isNewTab) {
                Text(
                    tab.url,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    color = MaterialTheme.colorScheme.outline
                )
            }
        }

        IconButton(
            onClick = onClose,
            modifier = Modifier.size(24.dp)
        ) {
            Icon(
                Icons.Default.Close,
                "关闭",
                modifier = Modifier.size(16.dp)
            )
        }
    }
}

// ==================== 嗅探结果弹窗内容 ====================

@Composable
private fun SnifferPanelContent(
    links: List<com.catcatch.ui.browser.model.SniffedLink>,
    sniffMode: SniffMode,
    isSniffing: Boolean,
    trimStartSeconds: Int,
    globalTrimStartSeconds: Int,
    onSelectVariant: (String, Int) -> Unit,
    onAddTask: (com.catcatch.ui.browser.model.SniffedLink) -> Unit,
    onRemoveLink: (String) -> Unit,
    onSniffModeChange: (SniffMode) -> Unit,
    onTrimStartChange: (Int) -> Unit,
    onReSniff: () -> Unit,
    onStopSniffing: () -> Unit,
    onSaveAsDomainDefault: (SniffMode) -> Unit
) {
    var modeDropdownExpanded by remember { mutableStateOf(false) }
    // 裁剪起点输入对话框的显隐状态
    var showTrimDialog by remember { mutableStateOf(false) }

    Column {
        // 嗅探模式切换 + 重新嗅探按钮
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                "嗅探模式",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                // 重新嗅探按钮（文字按钮）
                TextButton(
                    onClick = if (isSniffing) onStopSniffing else onReSniff
                ) {
                    if (isSniffing) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("停止嗅探", style = MaterialTheme.typography.bodySmall)
                    } else {
                        Icon(
                            Icons.Default.Refresh,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("重新嗅探", style = MaterialTheme.typography.bodySmall)
                    }
                }

                Spacer(modifier = Modifier.width(4.dp))

                // 模式切换
                Box {
                    AssistChip(
                        onClick = { modeDropdownExpanded = true },
                        label = { Text(sniffMode.label) }
                    )
                    DropdownMenu(
                        expanded = modeDropdownExpanded,
                        onDismissRequest = { modeDropdownExpanded = false }
                    ) {
                        SniffMode.entries.forEach { mode ->
                            DropdownMenuItem(
                                text = { Text(mode.label) },
                                onClick = {
                                    onSniffModeChange(mode)
                                    modeDropdownExpanded = false
                                }
                            )
                        }
                    }
                }
            }
        }

        // 保存为站点默认按钮
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End
        ) {
            TextButton(
                onClick = { onSaveAsDomainDefault(sniffMode) },
                enabled = !isSniffing
            ) {
                Icon(Icons.Default.Bookmark, null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(4.dp))
                Text("保存为站点默认", style = MaterialTheme.typography.bodySmall)
            }
        }

        Spacer(modifier = Modifier.height(4.dp))

        // 视频裁剪起点设置：对本弹窗内添加的所有任务生效，默认跟随全局设置
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(8.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
                .clickable { showTrimDialog = true }
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Default.ContentCut,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    "裁剪开头",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            // 显示当前生效描述：跟随全局 / 不裁剪 / 裁掉 N 秒
            Text(
                text = when {
                    trimStartSeconds == com.catcatch.domain.model.TRIM_FOLLOW_GLOBAL ->
                        if (globalTrimStartSeconds > 0) "跟随全局 (${globalTrimStartSeconds}秒)" else "跟随全局 (不裁剪)"
                    trimStartSeconds == 0 -> "不裁剪"
                    else -> "裁掉 ${trimStartSeconds}秒"
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary
            )
        }

        // 裁剪起点输入对话框
        if (showTrimDialog) {
            // 输入框初始值：跟随全局时显示全局值，否则显示当前设定值
            var inputText by remember {
                mutableStateOf(
                    if (trimStartSeconds == com.catcatch.domain.model.TRIM_FOLLOW_GLOBAL) globalTrimStartSeconds.toString()
                    else trimStartSeconds.toString()
                )
            }
            AlertDialog(
                onDismissRequest = { showTrimDialog = false },
                title = { Text("视频裁剪起点") },
                text = {
                    Column {
                        Text(
                            "本次嗅探添加的所有视频都会应用该设置，裁掉视频开头的指定秒数。\n填 0 表示不裁剪，最长 86400 秒。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        OutlinedTextField(
                            value = inputText,
                            onValueChange = { inputText = it.filter { ch -> ch.isDigit() }.take(6) },
                            label = { Text("裁剪开头秒数") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                },
                confirmButton = {
                    TextButton(onClick = {
                        val seconds = inputText.toIntOrNull()?.coerceIn(0, 86400) ?: 0
                        onTrimStartChange(seconds)
                        showTrimDialog = false
                    }) { Text("确定") }
                },
                dismissButton = {
                    Row {
                        // 恢复为跟随全局设置
                        TextButton(onClick = {
                            onTrimStartChange(com.catcatch.domain.model.TRIM_FOLLOW_GLOBAL)
                            showTrimDialog = false
                        }) { Text("跟随全局") }
                        TextButton(onClick = { showTrimDialog = false }) { Text("取消") }
                    }
                }
            )
        }

        Spacer(modifier = Modifier.height(8.dp))

        Text(
            "共 ${links.size} 个链接",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        Spacer(modifier = Modifier.height(8.dp))

        // 可滚动链接列表
        LazyColumn(
            modifier = Modifier.heightIn(max = 400.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(links, key = { it.url }) { link ->
                SniffedLinkItem(
                    link = link,
                    onSelectVariant = { index -> onSelectVariant(link.url, index) },
                    onAdd = { onAddTask(link) },
                    onRemove = { onRemoveLink(link.url) }
                )
            }
        }

        // 空状态显示
        if (links.isEmpty() && !isSniffing) {
            Spacer(modifier = Modifier.height(16.dp))
            Text(
                "未发现 M3U8 链接",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.fillMaxWidth(),
                textAlign = androidx.compose.ui.text.style.TextAlign.Center
            )
            Spacer(modifier = Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center
            ) {
                TextButton(onClick = onReSniff) {
                    Icon(Icons.Default.Refresh, null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("重新嗅探")
                }
            }
        }
    }
}

// ==================== 嗅探链接卡片 ====================

@Composable
private fun SniffedLinkItem(
    link: com.catcatch.ui.browser.model.SniffedLink,
    onSelectVariant: (Int) -> Unit,
    onAdd: () -> Unit,
    onRemove: () -> Unit
) {
    var dropdownExpanded by remember { mutableStateOf(false) }

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp)
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            // 第一行：文件名 + 来源标签
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    link.fileName.ifEmpty { link.url.substringAfterLast("/").take(30) },
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )

                Spacer(modifier = Modifier.width(8.dp))

                // 来源标签
                val sourceColor = when (link.source) {
                    com.catcatch.ui.browser.model.SniffSource.NETWORK -> MaterialTheme.colorScheme.tertiary
                    com.catcatch.ui.browser.model.SniffSource.DOM -> MaterialTheme.colorScheme.primary
                    com.catcatch.ui.browser.model.SniffSource.DEEP_SCAN -> MaterialTheme.colorScheme.secondary
                    com.catcatch.ui.browser.model.SniffSource.PLAYER -> MaterialTheme.colorScheme.tertiaryContainer
                }
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(4.dp))
                        .background(sourceColor.copy(alpha = 0.15f))
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                ) {
                    Text(
                        link.source.label,
                        style = MaterialTheme.typography.labelSmall,
                        color = sourceColor
                    )
                }
            }

            Spacer(modifier = Modifier.height(4.dp))

            // 第二行：时长 + 文件大小 + 编码 + 变体信息
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // 新增: 估算文件大小或时长
                if (link.estimatedSizeText != "未知") {
                    Text(
                        link.estimatedSizeText,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                // 新增: 编码格式
                if (link.selectedCodecDisplay.isNotEmpty()) {
                    Text(
                        link.selectedCodecDisplay,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (link.variants.isNotEmpty()) {
                    Text(
                        "${link.variants.size} 个分辨率",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // 第三行：变体选择
            if (link.hasVariants) {
                Spacer(modifier = Modifier.height(8.dp))

                Box {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant)
                            .clickable { dropdownExpanded = true }
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        val selected = link.variants.getOrElse(link.selectedVariantIndex) { link.variants.first() }
                        Text(
                            "${selected.resolutionText} · ${selected.bandwidthText}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Icon(
                            Icons.Default.Refresh,
                            contentDescription = "选择分辨率",
                            modifier = Modifier.size(16.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    DropdownMenu(
                        expanded = dropdownExpanded,
                        onDismissRequest = { dropdownExpanded = false }
                    ) {
                        link.variants.forEachIndexed { index, variant ->
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        "${variant.resolutionText} · ${variant.codecDisplay} · ${variant.metaText}",
                                        style = MaterialTheme.typography.bodySmall
                                    )
                                },
                                onClick = {
                                    onSelectVariant(index)
                                    dropdownExpanded = false
                                }
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            // 底部：移除 + 添加下载按钮
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                TextButton(onClick = onRemove) {
                    Icon(
                        Icons.Default.Close,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                        tint = MaterialTheme.colorScheme.error
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("移除", color = MaterialTheme.colorScheme.error)
                }
                TextButton(onClick = onAdd) {
                    Icon(
                        Icons.Default.FileDownload,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("添加下载")
                }
            }
        }
    }
}

// ==================== WebView（多实例管理）====================

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun CatCatchWebView(
    tabs: List<Tab>,
    activeTabId: String,
    snifferScript: String,
    viewModel: BrowserViewModel,
    chromeHandlers: BrowserChromeHandlers,
    siteConfig: com.catcatch.ui.browser.model.SiteConfig? = null
) {
    val webViews = remember { mutableMapOf<String, WebView>() }
    val context = LocalContext.current

    // 注册 JS 执行和导航回调
    SideEffect {
        viewModel.registerJsExecutor { script ->
            webViews[activeTabId]?.evaluateJavascript(script, null)
        }
        viewModel.registerWebviewAction { action ->
            when (action) {
                "back" -> webViews[activeTabId]?.goBack()
                "forward" -> webViews[activeTabId]?.goForward()
                "reload" -> webViews[activeTabId]?.reload()
            }
        }
    }

    // 为活跃标签加载 URL
    val currentTab = tabs.find { it.id == activeTabId }
    LaunchedEffect(activeTabId, currentTab?.url) {
        val webView = webViews[activeTabId] ?: return@LaunchedEffect
        val tab = currentTab ?: return@LaunchedEffect
        if (tab.url.isNotEmpty() && webView.url != tab.url) {
            webView.loadUrl(tab.url)
        }
    }

    // 容器 + 子视图管理
    AndroidView(
        factory = { ctx ->
            android.widget.FrameLayout(ctx).apply {
                layoutParams = android.widget.FrameLayout.LayoutParams(
                    android.widget.FrameLayout.LayoutParams.MATCH_PARENT,
                    android.widget.FrameLayout.LayoutParams.MATCH_PARENT
                )
            }
        },
        modifier = Modifier.fillMaxSize(),
        update = { container ->
            val tabIds = tabs.map { it.id }.toSet()

            for (tab in tabs) {
                if (tab.id !in webViews && tab.url.isNotEmpty()) {
                    val webView = createWebView(context, tab.id, snifferScript, viewModel, chromeHandlers, siteConfig)
                    webView.visibility = android.view.View.INVISIBLE  // 先隐藏，加载完成后显示
                    webViews[tab.id] = webView
                    container.addView(webView)
                }
            }

            // 可见性管理：仅当活跃标签或加载状态变化时更新，减少不必要的布局计算
            val activeTab = tabs.find { it.id == activeTabId }
            for ((id, view) in webViews) {
                val desiredVisibility = when {
                    id != activeTabId -> android.view.View.GONE
                    activeTab?.isLoading == true -> android.view.View.INVISIBLE
                    else -> android.view.View.VISIBLE
                }
                if (view.visibility != desiredVisibility) {
                    view.visibility = desiredVisibility
                }
                if (id == activeTabId) {
                    container.bringChildToFront(view)
                }
            }

            val toRemove = webViews.keys.filter { it !in tabIds }
            for (id in toRemove) {
                webViews[id]?.let { webView ->
                    container.removeView(webView)
                    webView.destroy()
                }
                webViews.remove(id)
            }
        }
    )

    // Composable 销毁时清理
    DisposableEffect(Unit) {
        onDispose {
            viewModel.registerJsExecutor(null)
            viewModel.registerWebviewAction(null)
            webViews.values.forEach { webView ->
                try {
                    webView.webViewClient = WebViewClient()
                    (webView.parent as? android.widget.FrameLayout)?.removeView(webView)
                    webView.stopLoading()
                    webView.removeAllViews()
                    webView.destroy()
                } catch (_: Exception) {}
            }
            webViews.clear()
        }
    }
}

private fun createWebView(
    context: android.content.Context,
    tabId: String,
    snifferScript: String,
    viewModel: BrowserViewModel,
    chromeHandlers: BrowserChromeHandlers,
    siteConfig: com.catcatch.ui.browser.model.SiteConfig? = null
): WebView {
    return WebView(context).apply {
        settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            javaScriptCanOpenWindowsAutomatically = true
            allowFileAccess = false
            allowContentAccess = false
            mediaPlaybackRequiresUserGesture = false
            setSupportZoom(true)
            builtInZoomControls = true
            displayZoomControls = false
            useWideViewPort = true
            loadWithOverviewMode = true
            userAgentString = if (siteConfig?.useDesktopUA == true) {
                DESKTOP_USER_AGENT
            } else {
                android.webkit.WebSettings.getDefaultUserAgent(context).replace("; wv)", ")")
            }
        }

        // 启用 Cookie 管理，保持浏览态与下载态一致
        val cookieManager = android.webkit.CookieManager.getInstance()
        cookieManager.setAcceptCookie(true)
        cookieManager.setAcceptThirdPartyCookies(this@apply, true)

        addJavascriptInterface(
            SnifferBridge(
                m3u8FoundCallback = { m3u8Url, headers ->
                    viewModel.onM3u8Sniffed(m3u8Url, headers, SniffSource.DOM, tabId)
                },
                logCallback = { message -> viewModel.addLog("[JS] $message") },
                titleCallback = { title -> viewModel.onPageTitleChanged(title, tabId) }
            ),
            SnifferBridge.BRIDGE_NAME
        )

        setOnLongClickListener {
            val hitTestResult = hitTestResult
            if (hitTestResult.type == WebView.HitTestResult.SRC_ANCHOR_TYPE ||
                hitTestResult.type == WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE
            ) {
                val url = hitTestResult.extra
                if (!url.isNullOrEmpty()) {
                    viewModel.showLinkContextMenu(url)
                    true
                } else false
            } else false
        }

        webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView, newProgress: Int) {
                super.onProgressChanged(view, newProgress)
                if (newProgress >= 100) {
                    viewModel.updateNavigationState(view.canGoBack(), view.canGoForward(), tabId)
                }
            }

            /**
             * 页面标题变化回调
             * 这是系统在 document.title 变化时主动通知的最可靠时机，
             * 可覆盖 SPA 路由切换、异步渲染后标题才更新的场景
             */
            override fun onReceivedTitle(view: WebView?, title: String?) {
                super.onReceivedTitle(view, title)
                // 过滤空白标题与 about:blank 等无效标题，避免覆盖已有有效标题
                if (!title.isNullOrBlank() && !title.startsWith("about:")) {
                    viewModel.onPageTitleChanged(title, tabId)
                }
            }

            override fun onShowFileChooser(
                webView: WebView?,
                filePathCallback: ValueCallback<Array<Uri>>?,
                fileChooserParams: FileChooserParams?
            ): Boolean {
                if (filePathCallback == null || fileChooserParams == null) return false
                return chromeHandlers.showFileChooser(filePathCallback, fileChooserParams)
            }

            override fun onPermissionRequest(request: PermissionRequest) {
                chromeHandlers.requestWebPermissions(request)
            }

            override fun onPermissionRequestCanceled(request: PermissionRequest?) {
                super.onPermissionRequestCanceled(request)
                viewModel.addLog("[权限] 网页权限请求已取消")
            }

            override fun onShowCustomView(view: View, callback: CustomViewCallback) {
                chromeHandlers.showCustomView(view, callback)
            }

            override fun onHideCustomView() {
                chromeHandlers.hideCustomView()
            }

            override fun onJsAlert(
                view: WebView?, url: String?, message: String?, result: JsResult?
            ): Boolean {
                showJsMessageDialog(context, "网页提示", message.orEmpty(), result)
                return true
            }

            override fun onJsConfirm(
                view: WebView?, url: String?, message: String?, result: JsResult?
            ): Boolean {
                showJsMessageDialog(context, "网页确认", message.orEmpty(), result, showCancel = true)
                return true
            }

            override fun onJsPrompt(
                view: WebView?, url: String?, message: String?,
                defaultValue: String?, result: JsPromptResult?
            ): Boolean {
                showJsPromptDialog(context, message.orEmpty(), defaultValue.orEmpty(), result)
                return true
            }
        }

        webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(
                view: WebView, request: WebResourceRequest
            ): WebResourceResponse? {
                val url = request.url.toString()
                // 注意：此回调在 WebView IO 线程执行，不能调用 view.url 等主线程方法
                // 通过 request headers 的 Referer 获取页面 URL
                val pageUrl = request.requestHeaders["Referer"]
                // 原生层广告过滤（在 shouldInterceptRequest 拦截，避免广告 .mp4 进入嗅探列表）
                if (SiteConfigs.isAdUrl(url)) {
                    return super.shouldInterceptRequest(view, request)
                }
                when {
                    url.contains(".m3u8", ignoreCase = true) -> {
                        android.util.Log.d("CatCatch", "[Kotlin] 网络拦截 M3U8: ${url.take(100)}")
                        viewModel.onNetworkM3u8Sniffed(url, tabId)
                    }
                    url.contains(".mpd", ignoreCase = true) ||
                    url.contains(".mp4", ignoreCase = true) ||
                    url.contains(".flv", ignoreCase = true) ||
                    url.contains(".webm", ignoreCase = true) -> {
                        viewModel.onDirectMediaSniffed(url, pageUrl, tabId)
                    }
                }
                return super.shouldInterceptRequest(view, request)
            }

            // 原生兜底：捕获 JS 拦截器遗漏的伪装资源（如 index.jpg 在 JS hook 生效前就被请求）
            override fun onLoadResource(view: WebView, resourceUrl: String?) {
                super.onLoadResource(view, resourceUrl)
                if (resourceUrl.isNullOrEmpty()) return
                val lower = resourceUrl.lowercase()
                // 只匹配 manifest 伪装（index.jpg/index.ts），不匹配分片文件（CLS-000.jpg 等）
                val isDisguised = lower.contains("index.jpg") || lower.contains("index.ts") ||
                    lower.contains("index.jpeg") || lower.contains("index.png")
                if (isDisguised) {
                    android.util.Log.d("CatCatch", "[Kotlin] onLoadResource 发现伪装URL: ${resourceUrl.take(100)}")
                    viewModel.onNetworkM3u8Sniffed(resourceUrl, tabId)
                }
            }

            override fun shouldOverrideUrlLoading(
                view: WebView, request: WebResourceRequest
            ): Boolean {
                val requestUrl = request.url.toString()
                // 根据站点配置决定是否拦截广告（默认拦截）
                if (viewModel.state.value.siteConfig?.blockAds != false && SiteConfigs.isAdUrl(requestUrl)) {
                    viewModel.addLog("拦截广告: ${requestUrl.take(50)}...")
                    return true
                }
                return false
            }

            override fun onReceivedSslError(
                view: WebView, handler: SslErrorHandler, error: SslError
            ) {
                if (viewModel.state.value.sslStrictMode) {
                    viewModel.addLog("[SSL] 证书错误，已拦截: ${error.url?.take(80)}")
                    handler.cancel()
                } else {
                    viewModel.addLog("[SSL] 证书错误，已忽略: ${error.url?.take(80)}")
                    handler.proceed()
                }
            }

            override fun onReceivedError(
                view: WebView, request: WebResourceRequest, error: WebResourceError
            ) {
                if (request.isForMainFrame) {
                    viewModel.addLog("[错误] ${error.errorCode}: ${error.description} | ${request.url?.toString()?.take(80)}")
                }
            }

            override fun onReceivedHttpError(
                view: WebView, request: WebResourceRequest, errorResponse: WebResourceResponse
            ) {
                if (request.isForMainFrame) {
                    viewModel.addLog("[HTTP ${errorResponse.statusCode}] ${request.url?.toString()?.take(80)}")
                }
            }

            override fun onPageStarted(view: WebView, url: String?, favicon: android.graphics.Bitmap?) {
                super.onPageStarted(view, url, favicon)
                url?.let { viewModel.onPageStarted(it, tabId) }

                // 提前注入最小 XHR/fetch 拦截器，在页面脚本执行前 hook 网络请求
                // 解决 HLS.js 的 M3U8 请求在 sniffer.js 完整注入前就已完成的问题
                view.evaluateJavascript(EARLY_INTERCEPTOR_SCRIPT, null)
            }

            override fun onPageFinished(view: WebView, url: String?) {
                super.onPageFinished(view, url)
                // 仅当前活跃标签加载完成后显示，避免后台标签覆盖
                if (tabId == viewModel.state.value.activeTabId) {
                    view.visibility = android.view.View.VISIBLE
                }
                // 先同步页面标题，再回调加载完成：onPageFinished 会用当前标题写入历史记录
                view.title?.let { viewModel.onPageTitleChanged(it, tabId) }
                url?.let { viewModel.onPageFinished(it, tabId) }
                viewModel.updateNavigationState(view.canGoBack(), view.canGoForward(), tabId)
                if (snifferScript.isNotEmpty()) {
                    view.evaluateJavascript(snifferScript, null)
                    val currentMode = viewModel.state.value.sniffMode
                    val initScript = when (currentMode) {
                        com.catcatch.ui.browser.SniffMode.AUTO -> "CatCatchSniffer.init()"
                        com.catcatch.ui.browser.SniffMode.NETWORK -> "CatCatchSniffer.initNetworkOnly()"
                        com.catcatch.ui.browser.SniffMode.DOM -> "CatCatchSniffer.initDomOnly()"
                        com.catcatch.ui.browser.SniffMode.DEEP_SCAN -> "CatCatchSniffer.deepScan()"
                        com.catcatch.ui.browser.SniffMode.DISGUISE -> "CatCatchSniffer.initDisguise()"
                    }
                    android.util.Log.d("CatCatch", "onPageFinished: mode=$currentMode, script=$initScript, snifferLen=${snifferScript.length}")
                    view.evaluateJavascript(initScript, null)

                    // 处理早期拦截器捕获的 URL（在 sniffer.js 注入前就已经被 XHR/fetch 拦截到的请求）
                    view.evaluateJavascript("""
                        (function() {
                            var early = window._catcatchEarlyResponses || [];
                            if (early.length > 0) {
                                console.log('[CatCatch] 早期拦截器发现 ' + early.length + ' 个响应');
                                // 广告关键词（与 SiteConfigs.AD_KEYWORDS / sniffer.js AD_KEYWORDS 一致）
                                var adKeywords = ['/ad/', '/ads/', '/adv/', 'advertisement', 'silent-basis', 'ad-manager', 'ad-tag', 'adserver', 'banner', 'popup', 'sponsor'];
                                function isAdUrl(u) { var l = u.toLowerCase(); return adKeywords.some(function(k) { return l.includes(k); }); }
                                // 完整过滤规则：媒体扩展名 + Content-Type + 伪装模式
                                var mediaExts = /\.(?:m3u8|mpd|mp4|flv|webm)(\?|$)/i;
                                // 伪装模式：仅匹配 manifest 伪装（index.jpg/index.ts 等）
                                var disguiseExts = /index\.(jpg|jpeg|png|gif|bmp|ts|html)(\?|$)/i;
                                early.forEach(function(item) {
                                    var u = item.url || '';
                                    var ct = item.ct || '';
                                    // 跳过 blob:、data: 和广告 URL
                                    if (!u || u.startsWith('blob:') || u.startsWith('data:') || isAdUrl(u)) return;
                                    var isMedia = mediaExts.test(u);
                                    var isM3u8CT = ct.includes('mpegurl') || ct.includes('x-mpegURL');
                                    var isDashCT = ct.includes('dash+xml');
                                    var isVideoCT = ct.includes('video/mp4');
                                    var isDisguise = disguiseExts.test(u);
                                    if (isMedia || isM3u8CT || isDashCT || isVideoCT || isDisguise) {
                                        console.log('[CatCatch] 早期发现媒体: ' + u.substring(0, 100) + ' ct=' + ct);
                                        try {
                                            var headers = JSON.stringify({origin: window.location.origin, referer: window.location.href});
                                            window.Android.onM3u8Found(u, headers);
                                        } catch(e) {}
                                    }
                                });
                                window._catcatchEarlyResponses = [];
                            }
                        })();
                    """.trimIndent(), null)
                } else {
                    android.util.Log.w("CatCatch", "onPageFinished: snifferScript为空! mode=${viewModel.state.value.sniffMode}")
                }
            }
        }
    }
}

// ==================== WebChromeClient 辅助类型 ====================

private data class BrowserChromeHandlers(
    val showFileChooser: (ValueCallback<Array<Uri>>, WebChromeClient.FileChooserParams) -> Boolean,
    val requestWebPermissions: (PermissionRequest) -> Unit,
    val showCustomView: (View, WebChromeClient.CustomViewCallback) -> Unit,
    val hideCustomView: () -> Unit
)

private data class PendingBrowserPermissionRequest(
    val request: PermissionRequest
)

private data class BrowserFullScreenContent(
    val view: View,
    val callback: WebChromeClient.CustomViewCallback
)

// ==================== WebChromeClient 辅助函数 ====================

private fun buildFileChooserIntent(params: WebChromeClient.FileChooserParams): Intent {
    val mimeTypes = params.acceptTypes
        .flatMap { it.split(",") }
        .map { it.trim() }
        .filter { it.isNotEmpty() }
        .distinct()
        .toTypedArray()

    return Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
        addCategory(Intent.CATEGORY_OPENABLE)
        type = if (mimeTypes.size == 1) mimeTypes.first() else "*/*"
        putExtra(Intent.EXTRA_ALLOW_MULTIPLE, params.mode == WebChromeClient.FileChooserParams.MODE_OPEN_MULTIPLE)
        if (mimeTypes.size > 1) {
            putExtra(Intent.EXTRA_MIME_TYPES, mimeTypes)
        }
    }
}

private fun extractSelectedUris(data: Intent?): Array<Uri>? {
    if (data == null) return null
    val uris = mutableListOf<Uri>()
    data.data?.let { uris.add(it) }
    data.clipData?.let { clip ->
        for (i in 0 until clip.itemCount) {
            clip.getItemAt(i).uri?.let { uris.add(it) }
        }
    }
    return uris.distinct().takeIf { it.isNotEmpty() }?.toTypedArray()
}

private fun getAndroidPermissionsForWebResources(resources: Array<String>): List<String> {
    return resources.flatMap { resource ->
        when (resource) {
            PermissionRequest.RESOURCE_VIDEO_CAPTURE -> listOf(android.Manifest.permission.CAMERA)
            PermissionRequest.RESOURCE_AUDIO_CAPTURE -> listOf(android.Manifest.permission.RECORD_AUDIO)
            else -> emptyList()
        }
    }.distinct()
}

private fun filterGrantableWebResources(
    resources: Array<String>,
    context: android.content.Context,
    grantResults: Map<String, Boolean> = emptyMap()
): Array<String> {
    return resources.mapNotNull { resource ->
        when (resource) {
            PermissionRequest.RESOURCE_VIDEO_CAPTURE -> {
                val granted = grantResults[android.Manifest.permission.CAMERA] == true ||
                    PermissionUtil.hasPermission(context, android.Manifest.permission.CAMERA)
                resource.takeIf { granted }
            }
            PermissionRequest.RESOURCE_AUDIO_CAPTURE -> {
                val granted = grantResults[android.Manifest.permission.RECORD_AUDIO] == true ||
                    PermissionUtil.hasPermission(context, android.Manifest.permission.RECORD_AUDIO)
                resource.takeIf { granted }
            }
            PermissionRequest.RESOURCE_PROTECTED_MEDIA_ID -> resource
            else -> null
        }
    }.toTypedArray()
}

private fun showJsMessageDialog(
    context: android.content.Context,
    title: String,
    message: String,
    result: JsResult?,
    showCancel: Boolean = false
) {
    val activity = context as? Activity
    if (activity == null || activity.isFinishing || activity.isDestroyed) {
        result?.cancel()
        return
    }
    android.app.AlertDialog.Builder(context)
        .setTitle(title)
        .setMessage(message)
        .setPositiveButton("确定") { _, _ -> result?.confirm() }
        .apply {
            if (showCancel) setNegativeButton("取消") { _, _ -> result?.cancel() }
        }
        .setOnCancelListener { result?.cancel() }
        .show()
}

private fun showJsPromptDialog(
    context: android.content.Context,
    message: String,
    defaultValue: String,
    result: JsPromptResult?
) {
    val activity = context as? Activity
    if (activity == null || activity.isFinishing || activity.isDestroyed) {
        result?.cancel()
        return
    }
    val input = EditText(context).apply {
        setText(defaultValue)
        setSelection(text.length)
    }
    android.app.AlertDialog.Builder(context)
        .setTitle("网页输入")
        .setMessage(message)
        .setView(input)
        .setPositiveButton("确定") { _, _ -> result?.confirm(input.text?.toString().orEmpty()) }
        .setNegativeButton("取消") { _, _ -> result?.cancel() }
        .setOnCancelListener { result?.cancel() }
        .show()
}