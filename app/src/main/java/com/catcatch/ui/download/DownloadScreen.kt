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
        android.util.Log.i(TAG, "播放视频: uri=$uri, mimeType=$mimeType, savedPath=${task.savedPath}")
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
    val savedPath = task.savedPath
    android.util.Log.i(TAG, "打开目录: savedPath=$savedPath, outputDir=${task.outputDir}")
    try {
        if (savedPath.startsWith("content://")) {
            // SAF 模式：打开 SAF 树目录
            val safUri = android.net.Uri.parse(task.outputDir)
            android.util.Log.i(TAG, "SAF 模式打开目录: safUri=$safUri")
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(safUri, "vnd.android.document/directory")
                flags = Intent.FLAG_ACTIVITY_NEW_TASK
            }
            context.startActivity(intent)
            android.util.Log.i(TAG, "SAF 目录 Intent 已发送")
        } else if (savedPath.isNotEmpty()) {
            // 非 SAF 模式：通过 FileProvider 打开目录
            val dir = File(savedPath).parentFile ?: File(task.outputDir)
            android.util.Log.i(TAG, "FileProvider 模式: dir=${dir.absolutePath}, exists=${dir.exists()}")
            val dirUri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", dir)
            android.util.Log.i(TAG, "FileProvider URI: $dirUri")
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(dirUri, "resource/folder")
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION
            }
            try {
                context.startActivity(intent)
                android.util.Log.i(TAG, "目录 Intent 已发送")
            } catch (e: Exception) {
                // 文件管理器不支持 resource/folder，回退到打开文件本身
                android.util.Log.w(TAG, "resource/folder 失败，回退到文件视图: ${e.message}")
                val fileUri = resolveFileUri(context, task) ?: return
                val fileIntent = Intent(Intent.ACTION_VIEW).apply {
                    setDataAndType(fileUri, "*/*")
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION
                }
                context.startActivity(fileIntent)
                android.util.Log.i(TAG, "回退文件视图 Intent 已发送")
            }
        } else {
            android.util.Log.w(TAG, "打开目录失败: savedPath 为空")
            android.widget.Toast.makeText(context, "文件路径未知", android.widget.Toast.LENGTH_SHORT).show()
        }
    } catch (e: Exception) {
        android.util.Log.e(TAG, "打开目录失败: ${e.javaClass.simpleName}: ${e.message}", e)
        android.widget.Toast.makeText(context, "无法打开目录: ${e.message}", android.widget.Toast.LENGTH_SHORT).show()
    }
}

/**
 * 解析文件 URI：SAF content URI 或 FileProvider URI
 */
private fun resolveFileUri(context: android.content.Context, task: DownloadTask): android.net.Uri? {
    val savedPath = task.savedPath
    android.util.Log.d(TAG, "resolveFileUri: savedPath=$savedPath, outputDir=${task.outputDir}, displayName=${task.displayName}")

    if (savedPath.startsWith("content://")) {
        val uri = android.net.Uri.parse(savedPath)
        android.util.Log.d(TAG, "使用 SAF content URI: $uri")
        return uri
    }
    // 尝试 savedPath 作为文件路径
    if (savedPath.isNotEmpty()) {
        val file = File(savedPath)
        android.util.Log.d(TAG, "检查 savedPath 文件: ${file.absolutePath}, exists=${file.exists()}")
        if (file.exists()) {
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            android.util.Log.d(TAG, "FileProvider URI: $uri")
            return uri
        }
    }
    // 回退：从 outputDir + displayName 构造路径
    val fallbackFile = File(task.outputDir, task.displayName)
    android.util.Log.d(TAG, "回退检查: ${fallbackFile.absolutePath}, exists=${fallbackFile.exists()}")
    if (fallbackFile.exists()) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", fallbackFile)
        android.util.Log.d(TAG, "回退 FileProvider URI: $uri")
        return uri
    }
    android.util.Log.w(TAG, "文件不存在: savedPath=$savedPath, fallback=${fallbackFile.absolutePath}")
    android.widget.Toast.makeText(context, "文件不存在", android.widget.Toast.LENGTH_SHORT).show()
    return null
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
