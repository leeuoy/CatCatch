package com.catcatch.ui.settings

// Intent：授予 SAF 目录持久化读写权限时需要携带的 flag
import android.content.Intent
// Uri：SAF 返回的目录地址类型
import android.net.Uri
// DocumentsContract：从 SAF 文档 URI 中解析出真实的文档 ID（用于生成可读路径）
import android.provider.DocumentsContract
// Log：持久化权限获取失败时的错误日志
import android.util.Log
// Toast：设置事件（如"嗅探模式已更新"）的轻量提示
import android.widget.Toast
// rememberLauncherForActivityResult：在 Compose 中注册 Activity 结果回调（目录选择器）
import androidx.activity.compose.rememberLauncherForActivityResult
// ActivityResultContracts：内置的 Activity 结果契约（此处使用目录树选择）
import androidx.activity.result.contract.ActivityResultContracts
// clickable：整行设置项可点击
import androidx.compose.foundation.clickable
// Column：对话框内容与页面的纵向排布
import androidx.compose.foundation.layout.Column
// Row：单行设置项的横向排布（图标 + 文案 + 控件）
import androidx.compose.foundation.layout.Row
// fillMaxSize：页面占满可用空间
import androidx.compose.foundation.layout.fillMaxSize
// fillMaxWidth：设置项与输入框铺满宽度
import androidx.compose.foundation.layout.fillMaxWidth
// padding：各类内边距
import androidx.compose.foundation.layout.padding
// LazyColumn：设置页长列表（分组多、项多，需懒加载）
import androidx.compose.foundation.lazy.LazyColumn
// selectable：单选行的语义化可选状态（同时提供无障碍支持）
import androidx.compose.foundation.selection.selectable
// Icons：图标集入口
import androidx.compose.material.icons.Icons
// CleanHands：全部清除缓存
import androidx.compose.material.icons.filled.CleanHands
// Code：每任务并发分片数
import androidx.compose.material.icons.filled.Code
// ContentCut：视频裁剪起点
import androidx.compose.material.icons.filled.ContentCut
// Folder：下载目录
import androidx.compose.material.icons.filled.Folder
// Info：关于/版本
import androidx.compose.material.icons.filled.Info
// Language：命名策略、URL Scheme、浏览器缓存
import androidx.compose.material.icons.filled.Language
// Palette：深色模式
import androidx.compose.material.icons.filled.Palette
// Speed：并发任务数、最短时长、嗅探超时等"速度/节流"类设置
import androidx.compose.material.icons.filled.Speed
// Timer：嗅探超时
import androidx.compose.material.icons.filled.Timer
// VideoSettings：转码模式
import androidx.compose.material.icons.filled.VideoSettings
// VisibilityOff：隐藏媒体扫描、静默添加
import androidx.compose.material.icons.filled.VisibilityOff
// Lock：SSL 严格模式
import androidx.compose.material.icons.filled.Lock
// Block：广告拦截
import androidx.compose.material.icons.filled.Block
// DeleteForever：删除任务时删除文件
import androidx.compose.material.icons.filled.DeleteForever
// DeleteSweep：清空嗅探结果、下载缓存
import androidx.compose.material.icons.filled.DeleteSweep
// Radar：默认嗅探模式
import androidx.compose.material.icons.filled.Radar
// AlertDialog：所有单选/输入类设置项的弹窗容器
import androidx.compose.material3.AlertDialog
// Card：设置项的卡片容器
import androidx.compose.material3.Card
// Icon：设置项左侧图标
import androidx.compose.material3.Icon
// MaterialTheme：读取字体与配色
import androidx.compose.material3.MaterialTheme
// OutlinedTextField：弹窗内的输入框与只读展示框
import androidx.compose.material3.OutlinedTextField
// RadioButton：单选项控件
import androidx.compose.material3.RadioButton
// Switch：开关类设置项
import androidx.compose.material3.Switch
// Text：各类文本
import androidx.compose.material3.Text
// TextButton：弹窗的确认/取消/复制按钮
import androidx.compose.material3.TextButton
// Composable：标记可组合函数
import androidx.compose.runtime.Composable
// LaunchedEffect：收集 ViewModel 事件的副作用
import androidx.compose.runtime.LaunchedEffect
// collectAsState：把 Flow 转为 Compose 状态
import androidx.compose.runtime.collectAsState
// getValue/setValue：委托属性读写
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
// remember：在重组间保持状态（弹窗开关、临时输入值）
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
// Alignment：对齐方式
import androidx.compose.ui.Alignment
// Modifier：布局修饰
import androidx.compose.ui.Modifier
// ImageVector：设置项图标的类型
import androidx.compose.ui.graphics.vector.ImageVector
// LocalClipboardManager：URL Scheme 模板的一键复制
import androidx.compose.ui.platform.LocalClipboardManager
// LocalContext：Toast 与 contentResolver 的上下文来源
import androidx.compose.ui.platform.LocalContext
// AnnotatedString：剪贴板写入需要 AnnotatedString 包装
import androidx.compose.ui.text.AnnotatedString
// TextOverflow：长路径的省略号截断
import androidx.compose.ui.text.style.TextOverflow
// dp：尺寸单位
import androidx.compose.ui.unit.dp
// hiltViewModel：默认参数注入 ViewModel
import androidx.hilt.navigation.compose.hiltViewModel
// BuildConfig：读取应用版本号
import com.catcatch.BuildConfig
// AppPreferences：读取各设置项的默认值（输入非法时回退使用）
import com.catcatch.data.local.AppPreferences
// CatCatchTopAppBar：应用统一标题栏
import com.catcatch.ui.components.CatCatchTopAppBar
// CacheManager：缓存大小格式化与清理
import com.catcatch.util.CacheManager

/**
 * 从 SAF URI 提取显示路径
 *
 * 存在意义：
 * SAF 选择器返回的是形如 content://com.android.externalstorage.documents/tree/primary%3ADownload
 * 的内容 URI，直接展示给用户几乎无法辨认。
 * 该函数把文档 ID 还原成"看起来像真实文件路径"的字符串，仅用于展示，
 * 不参与任何实际文件读写（真正的读写仍通过 URI 走 SAF，见 TaskFileOps）。
 *
 * 解析规则（覆盖 Android 外部存储的两种文档 ID 格式）：
 * 1. primary:xxx → 主存储（内置存储），映射为 /storage/emulated/0/xxx；
 * 2. volumeId:xxx → 可移动存储（SD 卡/U 盘），映射为 /storage/{volumeId}/xxx；
 * 3. 以上都不匹配 → 退化为 URI 的 path 段，再退化为 URI 原文。
 *
 * 为什么用链式退化而不是直接报错：
 * 该值只用于界面展示，宁可展示一个"不太好看但不为空"的字符串，
 * 也不应在展示环节抛出异常。
 *
 * @param uri SAF 返回的目录 URI
 * @return 用于界面展示的路径字符串
 */
private fun getDisplayPathFromUri(uri: Uri): String {
    // 从 URI 中取出树形文档 ID（形如 "primary:Download/CatCatch" 或 "1A2B-3C4D:Movies"）
    val docId = DocumentsContract.getTreeDocumentId(uri)
    // 主存储特例：Android 约定 primary 即内置共享存储
    if (docId.startsWith("primary:")) {
        return "/storage/emulated/0/${docId.removePrefix("primary:")}"
    }
    // 可移动存储：冒号前为卷 ID（SD 卡的 FAT 序列号等）
    if (docId.contains(":")) {
        val parts = docId.split(":")
        // 仅当恰好一段冒号时才按该规则解析，避免路径本身含冒号导致误判
        if (parts.size == 2) {
            return "/storage/${parts[0]}/${parts[1]}"
        }
    }
    // 兜底：URI path 或 URI 原文
    return uri.path ?: uri.toString()
}

/**
 * 设置页面
 *
 * 页面结构（按语义分组，用 LazyColumn 承载）：
 * 1. 下载设置：目录、并发任务数、并发分片数、转码模式、命名策略、裁剪起点、删除策略、媒体扫描；
 * 2. 浏览器：URL Scheme、默认嗅探模式、静默添加、SSL 严格、广告拦截、最短时长、嗅探超时、清空嗅探；
 * 3. 外观：深色模式；
 * 4. 缓存管理：浏览器缓存、下载缓存、全部清除；
 * 5. 关于：版本。
 *
 * 为什么所有设置项都用"卡片 + 弹窗"而非直接内联控件：
 * 1. 设置项数量多，若把单选组/输入框全部内联，页面会变得极其冗长且难以扫读；
 * 2. 弹窗交互把"浏览"与"修改"两个阶段分开：
 *    列表只负责展示当前值（subtitle），用户点击才进入修改，
 *    降低误触导致的意外变更（尤其是并发数这类影响性能的参数）；
 * 3. 每个弹窗内都持有临时的 selected/inputText 副本，
 *    只有点"确定"才写回 ViewModel，天然实现"取消即放弃修改"。
 *
 * 状态管理要点：
 * - 页面状态 state 来自 ViewModel 的 Flow（DataStore 的持久化配置），
 *   因此任何修改写回后会立即反映到界面，无需手动刷新；
 * - 各弹窗的开关用 remember 保存在组合作用域内，
 *   弹窗内临时值同样用 remember（以弹窗打开为前提，关闭后自然丢弃）；
 * - SniffModeSettingsScreen 是"页中页"：通过 showSniffModeSettings 标记切换，
 *   直接 return 跳过本页渲染，而不是用导航栈——
 *   该子页只依赖本页同一个 ViewModel，用状态切换可避免额外的导航样板代码。
 *
 * SAF 目录选择：
 * 通过 ActivityResultContracts.OpenDocumentTree 唤起系统目录选择器，
 * 选中后必须 takePersistableUriPermission 取得持久化权限，
 * 否则应用重启后将失去该目录的访问权（这是 SAF 最常见的坑）。
 *
 * @param viewModel 设置页 ViewModel（默认由 Hilt 注入）
 */
@Composable
fun SettingsScreen(
    viewModel: SettingsViewModel = hiltViewModel()
) {
    // 页面状态快照：包含全部设置项当前值与缓存大小
    val state by viewModel.state.collectAsState()
    // 上下文：用于 Toast 与 contentResolver
    val context = LocalContext.current

    // 各弹窗的开关状态：统一在页面级持有，便于互斥控制（同一时刻只弹一个）
    var showDirInputDialog by remember { mutableStateOf(false) }
    var showConcurrentTasksDialog by remember { mutableStateOf(false) }
    var showConcurrentSegmentsDialog by remember { mutableStateOf(false) }
    var showDarkModeDialog by remember { mutableStateOf(false) }
    var showTranscodeModeDialog by remember { mutableStateOf(false) }
    var showMinDurationDialog by remember { mutableStateOf(false) }
    var showSniffTimeoutDialog by remember { mutableStateOf(false) }
    var showTrimStartDialog by remember { mutableStateOf(false) }
    var showUrlSchemeDialog by remember { mutableStateOf(false) }
    // 子页面开关：true 时整页渲染嗅探模式设置页
    var showSniffModeSettings by remember { mutableStateOf(false) }
    // 剪贴板管理器：复制 URL Scheme 模板
    val clipboardManager = LocalClipboardManager.current

    // 监听事件：ViewModel 通过 Channel/Flow 推送的一次性消息在此转成 Toast
    LaunchedEffect(Unit) {
        viewModel.event.collect { event ->
            when (event) {
                is SettingsEvent.ShowMessage -> {
                    Toast.makeText(context, event.message, Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    // SAF 目录选择器
    val dirPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        // uri 为 null 表示用户取消选择，此时不做任何变更
        uri?.let {
            // 获取持久化权限
            try {
                val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or
                    Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                // 关键一步：不调用该 API 则权限仅在本次会话有效，重启后失效
                context.contentResolver.takePersistableUriPermission(it, flags)
            } catch (e: Exception) {
                // 权限获取失败不阻断流程：仍先保存路径，
                // 用户在下次实际写入时若失败会得到明确错误提示
                android.util.Log.e("SettingsScreen", "获取持久化权限失败", e)
            }
            // 还原为可读路径用于展示，同时保存 URI 字符串供实际读写使用
            val displayPath = getDisplayPathFromUri(it)
            viewModel.updateDownloadDirFromSaf(displayPath, it.toString())
        }
    }

    // 子页面优先渲染：嗅探模式设置页需要独占整屏
    if (showSniffModeSettings) {
        SniffModeSettingsScreen(
            viewModel = viewModel,
            onBack = { showSniffModeSettings = false }
        )
        return
    }

    Column(modifier = Modifier.fillMaxSize()) {
        // 统一标题栏：与其他页面保持一致的视觉与高度
        CatCatchTopAppBar(title = "设置")

        LazyColumn(modifier = Modifier.fillMaxSize()) {
            // 下载设置
            item {
                SettingsSection(title = "下载设置") {
                    // 下载目录：点击弹出"手动输入 + 目录选择器"二合一弹窗
                    SettingsItem(
                        icon = Icons.Default.Folder,
                        title = "下载目录",
                        subtitle = state.downloadDir,
                        onClick = { showDirInputDialog = true }
                    )
                    // 最大并发任务数：控制同时下载的任务个数，直接影响带宽与发热
                    SettingsItem(
                        icon = Icons.Default.Speed,
                        title = "最大并发任务数",
                        subtitle = "${state.maxConcurrentTasks}",
                        onClick = { showConcurrentTasksDialog = true }
                    )
                    // 每任务并发分片数：单个任务内部并行下载的分片数量
                    SettingsItem(
                        icon = Icons.Default.Code,
                        title = "每任务并发分片数",
                        subtitle = "${state.maxConcurrentSegments}",
                        onClick = { showConcurrentSegmentsDialog = true }
                    )
                    // 转码模式：FFmpeg / 自动 / 系统原生三条路径的选择入口
                    SettingsItem(
                        icon = Icons.Default.VideoSettings,
                        title = "转码模式",
                        subtitle = transcodeModeLabel(state.transcodeMode),
                        onClick = { showTranscodeModeDialog = true }
                    )
                    // 按页面标题命名开关：勾选后下载文件使用页面标题，而非 m3u8 文件名
                    SwitchSettingsItem(
                        icon = Icons.Default.Language,
                        title = "按页面标题命名",
                        subtitle = if (state.nameByPageTitle) "使用网页标题作为文件名（更易识别）" else "使用 m3u8 链接中的文件名",
                        checked = state.nameByPageTitle,
                        onCheckedChange = { viewModel.updateNameByPageTitle(it) }
                    )
                    // 视频裁剪起点：转码时裁掉视频开头的指定时长
                    SettingsItem(
                        icon = Icons.Default.ContentCut,
                        title = "视频裁剪起点（全局）",
                        // 副标题直接说明当前生效效果，避免用户需要点进弹窗才能确认
                        subtitle = if (state.trimStartSeconds > 0) "默认裁掉开头 ${state.trimStartSeconds} 秒（任务可单独覆盖）" else "默认不裁剪（任务可单独指定）",
                        onClick = { showTrimStartDialog = true }
                    )
                    // 删除任务时是否同时物理删除磁盘文件（默认开启）
                    SwitchSettingsItem(
                        icon = Icons.Default.DeleteForever,
                        title = "删除任务时删除文件",
                        // 副标题强调"不可恢复"，这是高风险操作的知情提示
                        subtitle = if (state.deleteFileOnRemove) {
                            "从磁盘彻底删除视频文件，不可恢复"
                        } else {
                            "仅移除列表记录，视频文件保留在下载目录"
                        },
                        checked = state.deleteFileOnRemove,
                        onCheckedChange = { viewModel.updateDeleteFileOnRemove(it) }
                    )
                    // 是否在下载目录创建 .nomedia 文件（勾选后视频不进入相册/媒体库）
                    SwitchSettingsItem(
                        icon = Icons.Default.VisibilityOff,
                        title = "下载目录隐藏媒体扫描",
                        subtitle = if (state.createNoMedia) {
                            "已在下载目录创建 .nomedia，视频不会出现在相册/媒体库"
                        } else {
                            "未创建 .nomedia，视频会被相册/媒体库自动收录"
                        },
                        checked = state.createNoMedia,
                        onCheckedChange = { viewModel.updateCreateNoMedia(it) }
                    )
                }
            }

            // 浏览器
            item {
                SettingsSection(title = "浏览器") {
                    // URL Scheme：展示外部唤起格式，支持一键复制给浏览器插件使用
                    SettingsItem(
                        icon = Icons.Default.Language,
                        title = "URL Scheme",
                        subtitle = "catcatch://add",
                        onClick = { showUrlSchemeDialog = true }
                    )
                    // 默认嗅探模式：进入"按域名配置"子页
                    SettingsItem(
                        icon = Icons.Default.Radar,
                        title = "默认嗅探模式",
                        subtitle = "按域名配置嗅探模式",
                        onClick = { showSniffModeSettings = true }
                    )
                    // 静默添加：Deep Link 是否跳过确认直接建任务
                    SwitchSettingsItem(
                        icon = Icons.Default.VisibilityOff,
                        title = "静默添加模式",
                        subtitle = if (state.silentMode) "Deep Link 自动添加任务，跳过确认" else "Deep Link 填充表单，手动确认",
                        checked = state.silentMode,
                        onCheckedChange = { viewModel.updateSilentMode(it) }
                    )
                    // SSL 严格模式：关闭后允许访问证书异常站点（有中间人风险）
                    SwitchSettingsItem(
                        icon = Icons.Default.Lock,
                        title = "SSL 严格模式",
                        subtitle = if (state.sslStrictMode) "严格验证证书（推荐）" else "忽略证书错误，允许访问证书异常的网站",
                        checked = state.sslStrictMode,
                        onCheckedChange = { viewModel.updateSslStrictMode(it) }
                    )
                    // 广告拦截：过滤与视频无关的广告请求，减少误嗅探
                    SwitchSettingsItem(
                        icon = Icons.Default.Block,
                        title = "广告拦截",
                        subtitle = if (state.adBlockEnabled) "已开启，自动过滤广告请求" else "已关闭",
                        checked = state.adBlockEnabled,
                        onCheckedChange = { viewModel.updateAdBlockEnabled(it) }
                    )
                    // 最短视频时长：过滤掉广告贴片等短视频
                    SettingsItem(
                        icon = Icons.Default.Speed,
                        title = "最短视频时长",
                        subtitle = if (state.minVideoDuration > 0) "低于 ${state.minVideoDuration} 秒的视频自动过滤" else "不过滤短视频",
                        onClick = { showMinDurationDialog = true }
                    )
                    // 嗅探超时：等待嗅探结果的最长时间
                    SettingsItem(
                        icon = Icons.Default.Timer,
                        title = "嗅探超时",
                        subtitle = "${state.sniffTimeout} 秒",
                        onClick = { showSniffTimeoutDialog = true }
                    )
                    // 页面加载前清空嗅探结果开关：勾选后每次新页面开始加载即清空上一轮结果
                    SwitchSettingsItem(
                        icon = Icons.Default.DeleteSweep,
                        title = "页面加载前清空嗅探结果",
                        subtitle = if (state.clearSniffOnPageLoad) {
                            "每次页面开始加载时清空上一次的嗅探结果"
                        } else {
                            "保持现状：页面加载不影响已嗅探到的结果"
                        },
                        checked = state.clearSniffOnPageLoad,
                        onCheckedChange = { viewModel.updateClearSniffOnPageLoad(it) }
                    )
                }
            }

            // 外观
            item {
                SettingsSection(title = "外观") {
                    // 深色模式：跟随系统 / 浅色 / 深色 三态
                    SettingsItem(
                        icon = Icons.Default.Palette,
                        title = "深色模式",
                        subtitle = darkModeLabel(state.darkMode),
                        onClick = { showDarkModeDialog = true }
                    )
                }
            }

            // 缓存管理
            item {
                SettingsSection(title = "缓存管理") {
                    // 浏览器缓存：WebView 的 HTTP 缓存与页面数据
                    SettingsItem(
                        icon = Icons.Default.Language,
                        title = "浏览器缓存",
                        subtitle = CacheManager.formatSize(state.browserCacheSize),
                        onClick = { viewModel.clearBrowserCache() }
                    )
                    // 下载缓存：未完成任务的临时分片等
                    SettingsItem(
                        icon = Icons.Default.DeleteSweep,
                        title = "下载缓存",
                        subtitle = CacheManager.formatSize(state.downloadCacheSize),
                        onClick = { viewModel.clearDownloadCache() }
                    )
                    // 全部清除：两项合并清理，副标题展示总占用便于评估收益
                    SettingsItem(
                        icon = Icons.Default.CleanHands,
                        title = "全部清除",
                        subtitle = "总缓存: ${CacheManager.formatSize(state.cacheSize)}",
                        onClick = { viewModel.clearCache() }
                    )
                }
            }

            // 关于
            item {
                SettingsSection(title = "关于") {
                    // 版本号：来自 BuildConfig，随构建自动更新
                    SettingsItem(
                        icon = Icons.Default.Info,
                        title = "版本",
                        subtitle = BuildConfig.VERSION_NAME,
                        // 空实现：纯展示项，无需响应点击
                        onClick = { }
                    )
                }
            }
        }
    }

    // 下载目录对话框（手动输入 + 目录选择器）
    if (showDirInputDialog) {
        // 临时输入值：独立于 state.downloadDir，实现"确定才生效、取消即丢弃"
        var dirText by remember { mutableStateOf(state.downloadDir) }
        // 路径校验错误文案：null 表示无错误
        var pathError by remember { mutableStateOf<String?>(null) }

        AlertDialog(
            onDismissRequest = { showDirInputDialog = false },
            title = { Text("下载目录") },
            text = {
                Column {
                    // 当前生效路径：两行截断，长路径不至于把弹窗撑变形
                    Text(
                        text = "当前: ${state.downloadDir}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )

                    OutlinedTextField(
                        value = dirText,
                        onValueChange = {
                            dirText = it
                            // 输入即清除错误提示，避免用户已修正但仍看到旧错误
                            pathError = null
                        },
                        label = { Text("手动输入路径") },
                        placeholder = { Text("/storage/emulated/0/Download/CatCatch") },
                        singleLine = true,
                        // 由错误状态驱动输入框变红
                        isError = pathError != null,
                        // 仅在存在错误时才展示 supportingText（避免占位抖动）
                        supportingText = pathError?.let { { Text(it) } },
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 16.dp)
                    )

                    // 目录选择器入口：支持 SD 卡等手动输入难以写对的场景
                    TextButton(
                        onClick = {
                            // 先关闭弹窗再唤起选择器，避免弹窗浮在选择器之上
                            showDirInputDialog = false
                            dirPickerLauncher.launch(null)
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Folder,
                            // 按钮有文字，图标仅装饰
                            contentDescription = null,
                            modifier = Modifier.padding(end = 8.dp)
                        )
                        Text("使用目录选择器（支持 SD 卡）")
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val trimmed = dirText.trim()
                    // 两段校验：非空 → 路径格式合法，逐级给出具体错误
                    if (trimmed.isEmpty()) {
                        pathError = "路径不能为空"
                    } else if (!viewModel.isValidDirPath(trimmed)) {
                        pathError = "路径格式无效，仅支持 /storage/emulated/0/"
                    } else {
                        viewModel.updateDownloadDir(trimmed)
                        showDirInputDialog = false
                    }
                }) { Text("确定") }
            },
            dismissButton = {
                TextButton(onClick = { showDirInputDialog = false }) { Text("取消") }
            }
        )
    }

    // 最大并发任务数对话框
    if (showConcurrentTasksDialog) {
        // 选项刻意只给 1/2/3/5：过多并发会互相抢带宽，反而拖慢单任务
        val options = listOf(1, 2, 3, 5)
        // 临时选中值：初值为当前生效值，用户可改后再确认
        var selected by remember { mutableIntStateOf(state.maxConcurrentTasks) }
        AlertDialog(
            onDismissRequest = { showConcurrentTasksDialog = false },
            title = { Text("最大并发任务数") },
            text = {
                Column {
                    options.forEach { value ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                // selectable：整行可点，同时提供单选语义给无障碍服务
                                .selectable(
                                    selected = selected == value,
                                    onClick = { selected = value }
                                )
                                .padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = selected == value,
                                onClick = { selected = value }
                            )
                            Text(
                                text = "$value",
                                style = MaterialTheme.typography.bodyLarge,
                                modifier = Modifier.padding(start = 8.dp)
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.updateMaxConcurrentTasks(selected)
                    showConcurrentTasksDialog = false
                }) { Text("确定") }
            },
            dismissButton = {
                TextButton(onClick = { showConcurrentTasksDialog = false }) { Text("取消") }
            }
        )
    }

    // 每任务并发分片数对话框
    if (showConcurrentSegmentsDialog) {
        // 选项为 2 的幂：与分片调度中的并发窗口对齐，避免奇怪的余数分配
        val options = listOf(4, 8, 16, 32)
        var selected by remember { mutableIntStateOf(state.maxConcurrentSegments) }
        AlertDialog(
            onDismissRequest = { showConcurrentSegmentsDialog = false },
            title = { Text("每任务并发分片数") },
            text = {
                Column {
                    options.forEach { value ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .selectable(
                                    selected = selected == value,
                                    onClick = { selected = value }
                                )
                                .padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = selected == value,
                                onClick = { selected = value }
                            )
                            Text(
                                text = "$value",
                                style = MaterialTheme.typography.bodyLarge,
                                modifier = Modifier.padding(start = 8.dp)
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.updateMaxConcurrentSegments(selected)
                    showConcurrentSegmentsDialog = false
                }) { Text("确定") }
            },
            dismissButton = {
                TextButton(onClick = { showConcurrentSegmentsDialog = false }) { Text("取消") }
            }
        )
    }

    // 转码模式对话框
    if (showTranscodeModeDialog) {
        // 值语义与持久化保持一致：1=FFmpeg，0=自动，2=系统原生
        val options = listOf(
            1 to "FFmpeg-kit（推荐）",
            0 to "自动",
            2 to "系统原生"
        )
        var selected by remember { mutableIntStateOf(state.transcodeMode) }
        AlertDialog(
            onDismissRequest = { showTranscodeModeDialog = false },
            title = { Text("转码模式") },
            text = {
                Column {
                    // 补充说明帮助用户理解"这是 TS→MP4 的转码方式选择"
                    Text(
                        text = "选择 TS→MP4 转码方式",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(bottom = 8.dp)
                    )
                    options.forEach { (value, label) ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .selectable(
                                    selected = selected == value,
                                    onClick = { selected = value }
                                )
                                .padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = selected == value,
                                onClick = { selected = value }
                            )
                            Text(
                                text = label,
                                style = MaterialTheme.typography.bodyLarge,
                                modifier = Modifier.padding(start = 8.dp)
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.updateTranscodeMode(selected)
                    showTranscodeModeDialog = false
                }) { Text("确定") }
            },
            dismissButton = {
                TextButton(onClick = { showTranscodeModeDialog = false }) { Text("取消") }
            }
        )
    }

    // 深色模式对话框
    if (showDarkModeDialog) {
        // 0=跟随系统，1=浅色，2=深色；与 Theme.kt 的取值约定一致
        val options = listOf(0 to "跟随系统", 1 to "浅色", 2 to "深色")
        var selected by remember { mutableIntStateOf(state.darkMode) }
        AlertDialog(
            onDismissRequest = { showDarkModeDialog = false },
            title = { Text("深色模式") },
            text = {
                Column {
                    options.forEach { (value, label) ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .selectable(
                                    selected = selected == value,
                                    onClick = { selected = value }
                                )
                                .padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = selected == value,
                                onClick = { selected = value }
                            )
                            Text(
                                text = label,
                                style = MaterialTheme.typography.bodyLarge,
                                modifier = Modifier.padding(start = 8.dp)
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.updateDarkMode(selected)
                    showDarkModeDialog = false
                }) { Text("确定") }
            },
            dismissButton = {
                TextButton(onClick = { showDarkModeDialog = false }) { Text("取消") }
            }
        )
    }

    // 嗅探超时对话框
    if (showSniffTimeoutDialog) {
        // 以字符串持有输入：便于过滤非数字字符，确认时再转 Int
        var inputText by remember { mutableStateOf(state.sniffTimeout.toString()) }
        AlertDialog(
            onDismissRequest = { showSniffTimeoutDialog = false },
            title = { Text("嗅探超时") },
            text = {
                Column {
                    // 明确给出取值范围，减少用户试错
                    Text(
                        "页面嗅探等待时间（秒），范围 5-120。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = inputText,
                        // 输入过滤：仅保留数字字符，从源头杜绝非法输入
                        onValueChange = { inputText = it.filter { c -> c.isDigit() } },
                        label = { Text("秒数") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 12.dp)
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    // 解析失败（如输入为空）时回退到默认值，保证不会写入脏数据
                    val value = inputText.toIntOrNull() ?: AppPreferences.DEFAULT_SNIFF_TIMEOUT
                    viewModel.updateSniffTimeout(value)
                    showSniffTimeoutDialog = false
                }) { Text("确定") }
            },
            dismissButton = {
                TextButton(onClick = { showSniffTimeoutDialog = false }) { Text("取消") }
            }
        )
    }

    // 最短视频时长过滤对话框
    if (showMinDurationDialog) {
        var inputText by remember { mutableStateOf(state.minVideoDuration.toString()) }
        AlertDialog(
            onDismissRequest = { showMinDurationDialog = false },
            title = { Text("最短视频时长") },
            text = {
                Column {
                    // 说明 0 的特殊语义：表示关闭过滤
                    Text(
                        "低于此时长的嗅探视频将自动过滤（秒）。设为 0 则不过滤。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = inputText,
                        onValueChange = { inputText = it.filter { c -> c.isDigit() } },
                        label = { Text("秒数") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 12.dp)
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val value = inputText.toIntOrNull() ?: AppPreferences.DEFAULT_MIN_VIDEO_DURATION
                    viewModel.updateMinVideoDuration(value)
                    showMinDurationDialog = false
                }) { Text("确定") }
            },
            dismissButton = {
                TextButton(onClick = { showMinDurationDialog = false }) { Text("取消") }
            }
        )
    }

    // 视频裁剪起点对话框
    if (showTrimStartDialog) {
        var inputText by remember { mutableStateOf(state.trimStartSeconds.toString()) }
        AlertDialog(
            onDismissRequest = { showTrimStartDialog = false },
            title = { Text("视频裁剪起点") },
            text = {
                Column {
                    // 三段说明：全局语义、示例、与任务级覆盖的优先级关系
                    Text(
                        "全局默认的裁剪开头秒数：下载并转码时裁掉视频开头指定时长，保留之后的内容。设为 0 则不裁剪。\n例如填 30 表示去掉前 30 秒。\n主页与嗅探弹窗中可单独指定，单独指定的值优先于此处设置。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = inputText,
                        onValueChange = { inputText = it.filter { c -> c.isDigit() } },
                        label = { Text("裁掉开头（秒）") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 12.dp)
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val value = inputText.toIntOrNull() ?: AppPreferences.DEFAULT_TRIM_START_SECONDS
                    viewModel.updateTrimStartSeconds(value)
                    showTrimStartDialog = false
                }) { Text("确定") }
            },
            dismissButton = {
                TextButton(onClick = { showTrimStartDialog = false }) { Text("取消") }
            }
        )
    }

    // URL Scheme 对话框
    if (showUrlSchemeDialog) {
        // 模板示例：展示完整可用的参数组合，用户复制后只需替换值
        val schemeText = """catcatch://add?url=&title=&headers={"origin":"","referer":""}&silent=true"""
        AlertDialog(
            onDismissRequest = { showUrlSchemeDialog = false },
            title = { Text("URL Scheme") },
            text = {
                Column {
                    Text(
                        text = "复制以下格式到浏览器插件或其他应用中使用：",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    // 只读输入框：相比纯 Text 更便于长按选择与复制
                    OutlinedTextField(
                        value = schemeText,
                        // 只读态：onValueChange 为空实现，用户无法编辑模板
                        onValueChange = {},
                        readOnly = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 12.dp),
                        textStyle = MaterialTheme.typography.bodySmall
                    )
                    // 参数逐条说明：降低外部应用接入的理解成本
                    Text(
                        text = "参数说明：\n• url - M3U8 地址（必填）\n• title - 视频标题\n• headers - JSON 请求头\n• silent - 静默模式",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 8.dp)
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    // 写入剪贴板并给出反馈，随后自动关闭弹窗
                    clipboardManager.setText(AnnotatedString(schemeText))
                    Toast.makeText(context, "已复制到剪贴板", Toast.LENGTH_SHORT).show()
                    showUrlSchemeDialog = false
                }) { Text("复制") }
            },
            dismissButton = {
                TextButton(onClick = { showUrlSchemeDialog = false }) { Text("关闭") }
            }
        )
    }
}

/**
 * 深色模式取值的展示文案
 *
 * 之所以单独抽成函数而非内联 when：
 * 该映射在设置项副标题中被使用，抽函数可保证文案与弹窗选项完全一致，
 * 避免两处各写一份导致措辞漂移。
 *
 * @param mode 0=跟随系统，1=浅色，2=深色，其他值一律视为跟随系统
 * @return 展示文案
 */
private fun darkModeLabel(mode: Int): String = when (mode) {
    1 -> "浅色"
    2 -> "深色"
    else -> "跟随系统"
}

/**
 * 转码模式取值的展示文案
 *
 * @param mode 1=FFmpeg-kit，2=系统原生，0/其他=自动
 * @return 展示文案
 */
private fun transcodeModeLabel(mode: Int): String = when (mode) {
    1 -> "FFmpeg-kit（推荐）"
    2 -> "系统原生"
    else -> "自动"
}

/**
 * 通用设置项（点击型）
 *
 * 布局：左侧图标 + 中间"标题/副标题"两行 + 整行可点。
 * 用卡片承载而非裸 Row 的原因：
 * 卡片自带表面色与圆角，能在视觉上把每个设置项切成独立块，
 * 长列表中更容易区分条目边界，也更符合 Material 3 的列表范式。
 *
 * 副标题承担"当前值"与"当前状态说明"的双重职责：
 * 例如"下载目录"项的副标题是实际路径，"删除任务时删除文件"项的副标题是当前行为的解释，
 * 这样用户不点进弹窗也能掌握当前配置的效果。
 *
 * @param icon 左侧图标
 * @param title 标题（主信息）
 * @param subtitle 副标题（当前值或状态说明）
 * @param onClick 点击回调（通常用于打开对应设置弹窗）
 */
@Composable
private fun SettingsItem(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp)
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // 图标统一用主色：形成整页一致的视觉节奏，也暗示"可操作"
            Icon(
                imageVector = icon,
                // 纯装饰：语义由标题文本表达，避免无障碍重复播报
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary
            )
            Column(
                modifier = Modifier
                    // weight(1f)：占满中间空间，保证长副标题有足够宽度换行
                    .weight(1f)
                    .padding(start = 16.dp, end = 8.dp)
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

/**
 * 开关型设置项
 *
 * 与 [SettingsItem] 的差异：
 * 1. 整行可点且点击即切换开关（而非打开弹窗）：
 *    开关类设置通常即时生效、无需二次确认，整行可点显著扩大热区；
 * 2. 右侧固定展示 Switch，作为当前状态的可视化反馈；
 * 3. 点击回调传入取反值：避免调用方自己写 !checked，减少出错可能。
 *
 * 注意：Switch 自身的 onCheckedChange 与整行 clickable 各自独立触发，
 * 但两者最终都走同一回调，因此不存在状态不一致问题。
 *
 * @param icon 左侧图标
 * @param title 标题
 * @param subtitle 副标题（说明开关打开/关闭后的具体行为差异）
 * @param checked 当前开关状态
 * @param onCheckedChange 状态变更回调（参数为变更后的新值）
 */
@Composable
private fun SwitchSettingsItem(
    icon: ImageVector,
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp)
            // 整行点击 = 取反当前值，让点击行为与 Switch 拨动语义一致
            .clickable { onCheckedChange(!checked) }
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary
            )
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 16.dp)
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            // 开关本体：提供明确的状态视觉与直接拖拽操作
            Switch(
                checked = checked,
                onCheckedChange = onCheckedChange
            )
        }
    }
}