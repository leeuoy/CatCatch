package com.catcatch.ui.download

import android.content.Intent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Checklist
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.catcatch.domain.model.DownloadTask
import com.catcatch.domain.model.TaskStatus
import com.catcatch.ui.components.CatCatchTopAppBar
import com.catcatch.ui.home.HomeViewModel
import com.catcatch.ui.task.TaskItem
import com.catcatch.ui.theme.StatusCompleted
import com.catcatch.ui.theme.StatusDownloading
import com.catcatch.ui.theme.StatusFailed
import java.io.File

/**
 * 下载列表页面
 * 支持多选模式和批量操作
 */
@Composable
fun DownloadScreen(
    viewModel: HomeViewModel
) {
    val taskListState by viewModel.taskListState.collectAsState()
    val tasks = taskListState.tasks

    // 多选模式状态
    var isSelectionMode by rememberSaveable { mutableStateOf(false) }
    var selectedIds by rememberSaveable { mutableStateOf(setOf<Long>()) }

    // 完成任务详情弹窗
    var selectedCompletedTask by remember { mutableStateOf<DownloadTask?>(null) }

    // 退出多选模式
    fun exitSelectionMode() {
        isSelectionMode = false
        selectedIds = emptySet()
    }

    // 切换选中状态
    fun toggleSelection(taskId: Long) {
        selectedIds = if (taskId in selectedIds) {
            selectedIds - taskId
        } else {
            selectedIds + taskId
        }
        // 如果没有选中项，退出多选模式
        if (selectedIds.isEmpty()) {
            isSelectionMode = false
        }
    }

    // 全选/取消全选
    fun toggleSelectAll() {
        selectedIds = if (selectedIds.size == tasks.size) {
            emptySet()
        } else {
            tasks.map { it.id }.toSet()
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        // 顶部标题栏 - 始终保持同一布局
        CatCatchTopAppBar(
            title = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("下载管理")
                    if (tasks.isNotEmpty()) {
                        Spacer(modifier = Modifier.width(8.dp))
                        CompactStats(tasks)
                    }
                }
            },
            actions = {
                if (isSelectionMode) {
                    // 多选模式下的按钮
                    TextButton(onClick = ::toggleSelectAll) {
                        Icon(
                            imageVector = Icons.Default.SelectAll,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(if (selectedIds.size == tasks.size) "取消全选" else "全选")
                    }
                    IconButton(onClick = ::exitSelectionMode) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "退出多选"
                        )
                    }
                } else {
                    // 普通模式下的按钮
                    if (tasks.isNotEmpty()) {
                        IconButton(onClick = { isSelectionMode = true }) {
                            Icon(
                                imageVector = Icons.Default.Checklist,
                                contentDescription = "多选"
                            )
                        }
                    }
                    IconButton(onClick = { viewModel.clearFinished() }) {
                        Icon(
                            imageVector = Icons.Default.DeleteSweep,
                            contentDescription = "清除已完成任务"
                        )
                    }
                }
            }
        )

        if (tasks.isEmpty()) {
            EmptyState()
        } else {
            // 主内容区
            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                item { Spacer(modifier = Modifier.height(2.dp)) }
                items(
                    items = tasks,
                    key = { it.id }
                ) { task ->
                    TaskItem(
                        task = task,
                        isSelectionMode = isSelectionMode,
                        isSelected = task.id in selectedIds,
                        onDelete = { viewModel.deleteTask(task.id) },
                        onCancel = { viewModel.cancelTask(task.id) },
                        onRetry = { viewModel.retryTask(task.id) },
                        onLongClick = {
                            if (!isSelectionMode) {
                                isSelectionMode = true
                                selectedIds = setOf(task.id)
                            }
                        },
                        onClick = {
                            if (isSelectionMode) {
                                toggleSelection(task.id)
                            } else if (task.status == TaskStatus.COMPLETED) {
                                selectedCompletedTask = task
                            }
                        }
                    )
                }
                item { Spacer(modifier = Modifier.height(4.dp)) }
            }
        }

        // 底部批量操作栏（多选模式下始终显示，未选中时提示用户选择）
        AnimatedVisibility(
            visible = isSelectionMode,
            enter = slideInVertically(initialOffsetY = { it }),
            exit = slideOutVertically(targetOffsetY = { it })
        ) {
            BatchActionBar(
                selectedTasks = tasks.filter { it.id in selectedIds },
                onBatchRetry = {
                    viewModel.batchRetry(selectedIds)
                    exitSelectionMode()
                },
                onBatchDelete = {
                    viewModel.batchDelete(selectedIds)
                    exitSelectionMode()
                }
            )
        }
    }

    // 完成任务详情弹窗
    selectedCompletedTask?.let { task ->
        CompletedTaskDialog(
            task = task,
            onDismiss = { selectedCompletedTask = null }
        )
    }
}

/**
 * 完成任务详情弹窗
 */
@Composable
private fun CompletedTaskDialog(
    task: DownloadTask,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current

    // 显示文件存储路径
    val displayPath = when {
        task.savedPath.startsWith("content://") -> task.savedPath
        task.savedPath.isNotEmpty() -> task.savedPath
        else -> "${task.outputDir}/${task.displayName}"
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = task.displayName,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        },
        text = {
            Column {
                // 文件信息
                val infoParts = mutableListOf<String>()
                if (task.resolutionText.isNotEmpty()) infoParts.add(task.resolutionText)
                if (task.durationText.isNotEmpty()) infoParts.add(task.durationText)
                if (task.fileSize > 0) infoParts.add(task.fileSizeText)
                if (infoParts.isNotEmpty()) {
                    Text(
                        text = infoParts.joinToString(" · "),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                }

                // 存储路径
                Text(
                    text = "存储路径",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = displayPath,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.outline,
                    maxLines = 4,
                    overflow = TextOverflow.Ellipsis
                )
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(onClick = {
                    openVideoFile(context, task)
                    onDismiss()
                }) {
                    Icon(
                        Icons.Default.PlayArrow,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("播放视频")
                }
                TextButton(onClick = {
                    openFileDirectory(context, task)
                    onDismiss()
                }) {
                    Icon(
                        Icons.Default.FolderOpen,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("打开目录")
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("关闭")
            }
        },
        shape = RoundedCornerShape(16.dp)
    )
}

private const val TAG = "TaskAction"

/**
 * 打开视频文件（交给外部应用播放）
 */
private fun openVideoFile(context: android.content.Context, task: DownloadTask) {
    try {
        val uri = resolveFileUri(context, task)
        if (uri == null) {
            android.util.Log.w(TAG, "播放失败: 无法解析文件URI, savedPath=${task.savedPath}, outputDir=${task.outputDir}")
            return
        }
        val mimeType = if (task.displayName.endsWith(".mp4", ignoreCase = true)) "video/mp4" else "video/*"
        android.util.Log.i(TAG, "播放视频: uri=$uri, mimeType=$mimeType")
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, mimeType)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION
        }
        context.startActivity(intent)
        android.util.Log.i(TAG, "播放 Intent 已发送")
    } catch (e: Exception) {
        android.util.Log.e(TAG, "播放失败: ${e.javaClass.simpleName}: ${e.message}", e)
        android.widget.Toast.makeText(context, "无法打开文件: ${e.message}", android.widget.Toast.LENGTH_SHORT).show()
    }
}

/**
 * 打开文件所在目录（交给外部文件管理器）
 */
private fun openFileDirectory(context: android.content.Context, task: DownloadTask) {
    val fileUri = resolveFileUri(context, task)
    android.util.Log.i(TAG, "打开目录: savedPath=${task.savedPath}, outputDir=${task.outputDir}, resolved=$fileUri")
    try {
        if (fileUri == null) return

        // 常见文件管理器包名列表
        val fileManagerPackages = listOf(
            "bin.mt.plus",                    // MT 管理器
            "me.zhanghai.android.files",      // 质感文件 (Material Files)
            "com.estrongs.android.pop",       // ES 文件管理器
            "pl.solidexplorer2",              // Solid Explorer
            "com.mixplorer.silver",           // MiXplorer
            "com.amaze.filemanager",          // Amaze
            "com.google.android.documentsui", // 系统文件管理
            "com.android.documentsui"         // 系统文件管理（旧版）
        )

        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(fileUri, "resource/folder")
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION
        }

        // 找出已安装的文件管理器
        val pm = context.packageManager
        val resolvers = pm.queryIntentActivities(intent, 0)
            .map { it.activityInfo.packageName }
        val installed = fileManagerPackages.filter { it in resolvers }
        android.util.Log.d(TAG, "已安装的文件管理器: $installed")

        if (installed.size == 1) {
            // 只有一个，直接启动
            intent.setPackage(installed.first())
            context.startActivity(intent)
        } else if (installed.size > 1) {
            // 多个，弹出选择器
            context.startActivity(Intent.createChooser(intent, "打开目录"))
        } else {
            // 没有匹配的文件管理器，尝试用文件 URI 直接打开
            android.util.Log.w(TAG, "未找到文件管理器，回退到默认 ACTION_VIEW")
            val fallbackIntent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(fileUri, "*/*")
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION
            }
            context.startActivity(Intent.createChooser(fallbackIntent, "打开目录"))
        }
        android.util.Log.i(TAG, "打开目录 Intent 已发送: $fileUri")
    } catch (e: Exception) {
        android.util.Log.e(TAG, "打开目录失败: ${e.javaClass.simpleName}: ${e.message}", e)
        android.widget.Toast.makeText(context, "无法打开目录: ${e.message}", android.widget.Toast.LENGTH_SHORT).show()
    }
}

/**
 * 解析文件 URI，按优先级尝试多种路径回退策略
 *
 * 路径来源优先级：
 * 1. savedPath（SAF content:// URI 或物理绝对路径）
 * 2. outputDir + displayName（非 SAF 直接下载场景）
 * 3. 内部缓存目录（SAF 中转文件可能残留）
 */
private fun resolveFileUri(context: android.content.Context, task: DownloadTask): android.net.Uri? {
    val savedPath = task.savedPath
    val displayName = task.displayName
    val outputDir = task.outputDir
    android.util.Log.d(TAG, "resolveFileUri: savedPath=$savedPath, outputDir=$outputDir, displayName=$displayName")

    // 1. SAF content:// URI（新版本 savedPath 存储完整 URI）
    if (savedPath.startsWith("content://")) {
        val uri = android.net.Uri.parse(savedPath)
        android.util.Log.d(TAG, "SAF content URI: $uri")
        return uri
    }

    // 2. savedPath 为物理绝对路径
    if (savedPath.startsWith("/")) {
        val file = File(savedPath)
        android.util.Log.d(TAG, "savedPath 绝对路径: ${file.absolutePath}, exists=${file.exists()}")
        if (file.exists()) {
            return fileToUri(context, file, "savedPath")
        }
    }

    // 3. outputDir + displayName（非 SAF 直接下载，savedPath 为空或异常时回退）
    val outputFile = File(outputDir, displayName)
    android.util.Log.d(TAG, "outputDir+displayName: ${outputFile.absolutePath}, exists=${outputFile.exists()}")
    if (outputFile.exists()) {
        return fileToUri(context, outputFile, "outputDir+displayName")
    }

    // 3b. /mnt/media_rw 回退（部分设备 SD 卡的 FUSE 底层路径）
    val mntPath = outputDir.replace("/storage/", "/mnt/media_rw/")
    if (mntPath != outputDir) {
        val mntFile = File(mntPath, displayName)
        android.util.Log.d(TAG, "mnt/media_rw: ${mntFile.absolutePath}, exists=${mntFile.exists()}")
        if (mntFile.exists()) {
            return fileToUri(context, mntFile, "mnt/media_rw")
        }
    }

    // 4. 从 SAF 树目录按文件名搜索（兼容旧任务 savedPath 仅文件名的情况）
    val safResult = searchFileInSafTree(context, outputDir, displayName)
    if (safResult != null) {
        android.util.Log.i(TAG, "SAF 搜索找到: $safResult")
        return safResult
    }

    // 5. 内部缓存目录（SAF 模式下载时的中转目录，可能未被清理）
    val cacheDirs = listOfNotNull(
        context.getExternalFilesDir("transcode"),
        File(context.cacheDir, "downloads")
    )
    for (cacheDir in cacheDirs) {
        val cachedFile = File(cacheDir, displayName)
        android.util.Log.d(TAG, "缓存目录: ${cachedFile.absolutePath}, exists=${cachedFile.exists()}")
        if (cachedFile.exists()) {
            return fileToUri(context, cachedFile, "cache")
        }
    }

    android.util.Log.w(TAG, "文件不存在: savedPath=$savedPath, outputDir=$outputDir, displayName=$displayName")
    android.widget.Toast.makeText(context, "文件不存在", android.widget.Toast.LENGTH_SHORT).show()
    return null
}

private fun fileToUri(context: android.content.Context, file: File, source: String): android.net.Uri {
    return try {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        android.util.Log.d(TAG, "[$source] FileProvider URI: $uri")
        uri
    } catch (e: Exception) {
        android.util.Log.w(TAG, "[$source] FileProvider 失败，回退 file:// URI: ${e.message}")
        android.net.Uri.fromFile(file)
    }
}

/**
 * 从 SAF 树目录按文件名搜索文件
 * 用于恢复旧任务中丢失的 SAF 文件 URI
 */
private fun searchFileInSafTree(context: android.content.Context, outputDir: String, fileName: String): android.net.Uri? {
    // 收集所有待搜索的 SAF 树 URI
    val treeUris = mutableListOf<android.net.Uri>()

    // 1. 从 outputDir 构造
    if (outputDir.startsWith("content://")) {
        treeUris.add(android.net.Uri.parse(outputDir))
    } else {
        val volumeInfo = extractVolumeAndPath(outputDir)
        if (volumeInfo != null) {
            val (volumeId, internalPath) = volumeInfo
            val treeDocId = if (internalPath.isEmpty()) volumeId else "$volumeId:$internalPath"
            // 手动构造 tree URI（兼容性优于 DocumentsContract.buildTreeUri）
            val treeUri = android.net.Uri.parse("content://com.android.externalstorage.documents/tree/$treeDocId")
            treeUris.add(treeUri)
            android.util.Log.d(TAG, "SAF tree URI 构造: volumeId=$volumeId, internalPath=$internalPath, treeUri=$treeUri")
        }
    }

    // 2. 从持久化 URI 权限中收集
    try {
        val persistedUris = context.contentResolver.persistedUriPermissions
            .filter { it.isReadPermission }
            .map { it.uri }
        treeUris.addAll(persistedUris)
        android.util.Log.d(TAG, "SAF 持久化 URI: ${persistedUris.size} 个")
    } catch (e: Exception) {
        android.util.Log.w(TAG, "获取持久化 URI 失败: ${e.message}")
    }

    // 搜索每个树
    for (treeUri in treeUris.distinct()) {
        val result = searchInTree(context, treeUri, fileName)
        if (result != null) return result
    }
    return null
}

private fun searchInTree(context: android.content.Context, treeUri: android.net.Uri, fileName: String): android.net.Uri? {
    try {
        // 提取 tree document ID：从 URI path 中获取（兼容手动构造的 tree URI）
        val treeDocId = try {
            android.provider.DocumentsContract.getDocumentId(treeUri)
        } catch (_: Exception) {
            // 手动构造的 tree URI，从 path 提取
            treeUri.path?.substringAfterLast("/tree/")?.substringAfterLast("/")
                ?: treeUri.lastPathSegment
                ?: return null
        }
        val childrenUri = android.provider.DocumentsContract.buildChildDocumentsUriUsingTree(
            treeUri, treeDocId
        )
        android.util.Log.d(TAG, "SAF 搜索: treeUri=$treeUri, treeDocId=$treeDocId, 目标=$fileName")

        val resolver = context.contentResolver
        resolver.query(childrenUri, arrayOf(
            android.provider.DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            android.provider.DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            android.provider.DocumentsContract.Document.COLUMN_MIME_TYPE
        ), null, null, null)?.use { cursor ->
            val idIdx = cursor.getColumnIndex(android.provider.DocumentsContract.Document.COLUMN_DOCUMENT_ID)
            val nameIdx = cursor.getColumnIndex(android.provider.DocumentsContract.Document.COLUMN_DISPLAY_NAME)
            val mimeIdx = cursor.getColumnIndex(android.provider.DocumentsContract.Document.COLUMN_MIME_TYPE)
            while (cursor.moveToNext()) {
                val name = cursor.getString(nameIdx) ?: continue
                val mime = cursor.getString(mimeIdx) ?: ""
                // 跳过子目录，只匹配文件
                if (mime == "vnd.android.document/directory") continue
                if (name == fileName || name == "$fileName.mp4" || name == "$fileName.ts" ||
                    (name.endsWith(".mp4") && name.contains(fileName.removeSuffix(".mp4")))
                ) {
                    val docId = cursor.getString(idIdx)
                    val uri = android.provider.DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
                    android.util.Log.i(TAG, "SAF 搜索匹配: name=$name, uri=$uri")
                    return uri
                }
            }
        }
    } catch (e: Exception) {
        android.util.Log.d(TAG, "SAF 搜索树失败 (${treeUri}): ${e.message}")
    }
    return null
}

/**
 * 从物理路径提取 SAF volumeId 和内部路径
 * /storage/emulated/0/Download → (primary, Download)
 * /storage/3A43-B30F/522 → (3A43-B30F, 522)
 */
private fun extractVolumeAndPath(path: String): Pair<String, String>? {
    val match = Regex("^/storage/([^/]+)/?(.*)").find(path) ?: return null
    val volumeId = if (match.groupValues[1] == "emulated/0") "primary" else match.groupValues[1]
    val internalPath = match.groupValues[2]
    return Pair(volumeId, internalPath)
}

/**
 * 底部批量操作栏
 */
@Composable
private fun BatchActionBar(
    selectedTasks: List<DownloadTask>,
    onBatchRetry: () -> Unit,
    onBatchDelete: () -> Unit
) {
    // 判断是否所有选中任务都是可重试状态
    val canRetry = selectedTasks.isNotEmpty() && selectedTasks.all {
        it.status in setOf(TaskStatus.FAILED, TaskStatus.CANCELLED, TaskStatus.PENDING)
    }
    val hasSelection = selectedTasks.isNotEmpty()

    Surface(
        modifier = Modifier.fillMaxWidth(),
        tonalElevation = 3.dp
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.End,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = if (hasSelection) "已选 ${selectedTasks.size} 项" else "请选择任务",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f)
            )

            if (canRetry) {
                TextButton(onClick = onBatchRetry) {
                    Icon(
                        imageVector = Icons.Default.PlayArrow,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("批量开始")
                }
            }

            TextButton(
                onClick = onBatchDelete,
                enabled = hasSelection
            ) {
                Icon(
                    imageVector = Icons.Default.Delete,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                    tint = MaterialTheme.colorScheme.error
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    text = "批量删除",
                    color = MaterialTheme.colorScheme.error
                )
            }
        }
    }
}

/**
 * 紧凑统计信息
 */
@Composable
private fun CompactStats(tasks: List<DownloadTask>) {
    val downloading = tasks.count { it.status == TaskStatus.DOWNLOADING }
    val completed = tasks.count { it.status == TaskStatus.COMPLETED }
    val failed = tasks.count { it.status == TaskStatus.FAILED }

    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (downloading > 0) {
            StatusDot(StatusDownloading)
            Text(
                text = "$downloading",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        if (completed > 0) {
            StatusDot(StatusCompleted)
            Text(
                text = "$completed",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        if (failed > 0) {
            StatusDot(StatusFailed)
            Text(
                text = "$failed",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

/**
 * 状态小圆点
 */
@Composable
private fun StatusDot(color: androidx.compose.ui.graphics.Color) {
    Box(
        modifier = Modifier
            .size(8.dp)
            .clip(CircleShape)
            .background(color)
    )
}

/**
 * 空状态
 */
@Composable
private fun EmptyState() {
    Column(
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(
            imageVector = Icons.Default.Download,
            contentDescription = null,
            modifier = Modifier.padding(bottom = 16.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = "暂无下载任务",
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = "在主页添加 M3U8 链接开始下载",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
