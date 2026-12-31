package com.catcatch.ui.settings

import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.util.Log
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.selection.selectable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CleanHands
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.ContentCut
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.VideoSettings
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Radar
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.catcatch.BuildConfig
import com.catcatch.data.local.AppPreferences
import com.catcatch.ui.components.CatCatchTopAppBar
import com.catcatch.util.CacheManager

/**
 * 从 SAF URI 提取显示路径
 */
private fun getDisplayPathFromUri(uri: Uri): String {
    val docId = DocumentsContract.getTreeDocumentId(uri)
    if (docId.startsWith("primary:")) {
        return "/storage/emulated/0/${docId.removePrefix("primary:")}"
    }
    if (docId.contains(":")) {
        val parts = docId.split(":")
        if (parts.size == 2) {
            return "/storage/${parts[0]}/${parts[1]}"
        }
    }
    return uri.path ?: uri.toString()
}

/**
 * 设置页面
 */
@Composable
fun SettingsScreen(
    viewModel: SettingsViewModel = hiltViewModel()
) {
    val state by viewModel.state.collectAsState()
    val context = LocalContext.current

    var showDirInputDialog by remember { mutableStateOf(false) }
    var showConcurrentTasksDialog by remember { mutableStateOf(false) }
    var showConcurrentSegmentsDialog by remember { mutableStateOf(false) }
    var showDarkModeDialog by remember { mutableStateOf(false) }
    var showTranscodeModeDialog by remember { mutableStateOf(false) }
    var showMinDurationDialog by remember { mutableStateOf(false) }
    var showSniffTimeoutDialog by remember { mutableStateOf(false) }
    var showTrimStartDialog by remember { mutableStateOf(false) }
    var showUrlSchemeDialog by remember { mutableStateOf(false) }
    var showSniffModeSettings by remember { mutableStateOf(false) }
    val clipboardManager = LocalClipboardManager.current

    // 监听事件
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
        uri?.let {
            // 获取持久化权限
            try {
                val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or
                    Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                context.contentResolver.takePersistableUriPermission(it, flags)
            } catch (e: Exception) {
                android.util.Log.e("SettingsScreen", "获取持久化权限失败", e)
            }
            val displayPath = getDisplayPathFromUri(it)
            viewModel.updateDownloadDirFromSaf(displayPath, it.toString())
        }
    }

    if (showSniffModeSettings) {
        SniffModeSettingsScreen(
            viewModel = viewModel,
            onBack = { showSniffModeSettings = false }
        )
        return
    }

    Column(modifier = Modifier.fillMaxSize()) {
        CatCatchTopAppBar(title = "设置")

        LazyColumn(modifier = Modifier.fillMaxSize()) {
            // 下载设置
            item {
                SettingsSection(title = "下载设置") {
                    // 下载目录
                    SettingsItem(
                        icon = Icons.Default.Folder,
                        title = "下载目录",
                        subtitle = state.downloadDir,
                        onClick = { showDirInputDialog = true }
                    )
                    SettingsItem(
                        icon = Icons.Default.Speed,
                        title = "最大并发任务数",
                        subtitle = "${state.maxConcurrentTasks}",
                        onClick = { showConcurrentTasksDialog = true }
                    )
                    SettingsItem(
                        icon = Icons.Default.Code,
                        title = "每任务并发分片数",
                        subtitle = "${state.maxConcurrentSegments}",
                        onClick = { showConcurrentSegmentsDialog = true }
                    )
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
                        subtitle = if (state.trimStartSeconds > 0) "默认裁掉开头 ${state.trimStartSeconds} 秒（任务可单独覆盖）" else "默认不裁剪（任务可单独指定）",
                        onClick = { showTrimStartDialog = true }
                    )
                    // 删除任务时是否同时物理删除磁盘文件（默认开启）
                    SwitchSettingsItem(
                        icon = Icons.Default.DeleteForever,
                        title = "删除任务时删除文件",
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
                    SettingsItem(
                        icon = Icons.Default.Language,
                        title = "URL Scheme",
                        subtitle = "catcatch://add",
                        onClick = { showUrlSchemeDialog = true }
                    )
                    SettingsItem(
                        icon = Icons.Default.Radar,
                        title = "默认嗅探模式",
                        subtitle = "按域名配置嗅探模式",
                        onClick = { showSniffModeSettings = true }
                    )
                    SwitchSettingsItem(
                        icon = Icons.Default.VisibilityOff,
                        title = "静默添加模式",
                        subtitle = if (state.silentMode) "Deep Link 自动添加任务，跳过确认" else "Deep Link 填充表单，手动确认",
                        checked = state.silentMode,
                        onCheckedChange = { viewModel.updateSilentMode(it) }
                    )
                    SwitchSettingsItem(
                        icon = Icons.Default.Lock,
                        title = "SSL 严格模式",
                        subtitle = if (state.sslStrictMode) "严格验证证书（推荐）" else "忽略证书错误，允许访问证书异常的网站",
                        checked = state.sslStrictMode,
                        onCheckedChange = { viewModel.updateSslStrictMode(it) }
                    )
                    SwitchSettingsItem(
                        icon = Icons.Default.Block,
                        title = "广告拦截",
                        subtitle = if (state.adBlockEnabled) "已开启，自动过滤广告请求" else "已关闭",
                        checked = state.adBlockEnabled,
                        onCheckedChange = { viewModel.updateAdBlockEnabled(it) }
                    )
                    SettingsItem(
                        icon = Icons.Default.Speed,
                        title = "最短视频时长",
                        subtitle = if (state.minVideoDuration > 0) "低于 ${state.minVideoDuration} 秒的视频自动过滤" else "不过滤短视频",
                        onClick = { showMinDurationDialog = true }
                    )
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
                    SettingsItem(
                        icon = Icons.Default.Language,
                        title = "浏览器缓存",
                        subtitle = CacheManager.formatSize(state.browserCacheSize),
                        onClick = { viewModel.clearBrowserCache() }
                    )
                    SettingsItem(
                        icon = Icons.Default.DeleteSweep,
                        title = "下载缓存",
                        subtitle = CacheManager.formatSize(state.downloadCacheSize),
                        onClick = { viewModel.clearDownloadCache() }
                    )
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
                    SettingsItem(
                        icon = Icons.Default.Info,
                        title = "版本",
                        subtitle = BuildConfig.VERSION_NAME,
                        onClick = { }
                    )
                }
            }
        }
    }

    // 下载目录对话框（手动输入 + 目录选择器）
    if (showDirInputDialog) {
        var dirText by remember { mutableStateOf(state.downloadDir) }
        var pathError by remember { mutableStateOf<String?>(null) }

        AlertDialog(
            onDismissRequest = { showDirInputDialog = false },
            title = { Text("下载目录") },
            text = {
                Column {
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
                            pathError = null
                        },
                        label = { Text("手动输入路径") },
                        placeholder = { Text("/storage/emulated/0/Download/CatCatch") },
                        singleLine = true,
                        isError = pathError != null,
                        supportingText = pathError?.let { { Text(it) } },
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 16.dp)
                    )

                    TextButton(
                        onClick = {
                            showDirInputDialog = false
                            dirPickerLauncher.launch(null)
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Folder,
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
        val options = listOf(1, 2, 3, 5)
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
        var inputText by remember { mutableStateOf(state.sniffTimeout.toString()) }
        AlertDialog(
            onDismissRequest = { showSniffTimeoutDialog = false },
            title = { Text("嗅探超时") },
            text = {
                Column {
                    Text(
                        "页面嗅探等待时间（秒），范围 5-120。",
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
                    OutlinedTextField(
                        value = schemeText,
                        onValueChange = {},
                        readOnly = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 12.dp),
                        textStyle = MaterialTheme.typography.bodySmall
                    )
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

private fun darkModeLabel(mode: Int): String = when (mode) {
    1 -> "浅色"
    2 -> "深色"
    else -> "跟随系统"
}

private fun transcodeModeLabel(mode: Int): String = when (mode) {
    1 -> "FFmpeg-kit（推荐）"
    2 -> "系统原生"
    else -> "自动"
}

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
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary
            )
            Column(
                modifier = Modifier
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
            Switch(
                checked = checked,
                onCheckedChange = onCheckedChange
            )
        }
    }
}