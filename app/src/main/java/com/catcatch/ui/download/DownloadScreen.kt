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
import androidx.compose.material.icons.filled.ContentCut
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.DriveFileRenameOutline
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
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
import com.catcatch.util.TaskFileOps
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
    // 「删除任务时删除文件」开关状态，用于删除确认弹窗提示是否会连带删除磁盘文件
    val deleteFileOnRemove by viewModel.deleteFileOnRemove.collectAsState()

    // 多选模式状态
    var isSelectionMode by rememberSaveable { mutableStateOf(false) }
    var selectedIds by rememberSaveable { mutableStateOf(setOf<Long>()) }

    // 完成任务详情弹窗
    var selectedCompletedTask by remember { mutableStateOf<DownloadTask?>(null) }

    // 待确认删除的任务（单条删除时记录，用于弹出二次确认）
    var pendingDeleteTask by remember { mutableStateOf<DownloadTask?>(null) }
    // 批量删除的二次确认开关
    var showBatchDeleteConfirm by remember { mutableStateOf(false) }
    // 「清空下载列表（清除已完成/失败/取消任务）」的二次确认开关
    var showClearFinishedConfirm by remember { mutableStateOf(false) }
    // 批量重命名 / 批量替换关键字的弹窗开关
    var showBatchRenameDialog by remember { mutableStateOf(false) }

    // 搜索相关状态：搜索框是否展开、当前搜索关键字（按文件名模糊匹配）
    var isSearchActive by rememberSaveable { mutableStateOf(false) }
    var searchQuery by rememberSaveable { mutableStateOf("") }

    // 按搜索关键字过滤后的任务列表：未搜索时等价于全部任务
    val visibleTasks = remember(tasks, searchQuery) {
        val keyword = searchQuery.trim()
        if (keyword.isEmpty()) {
            tasks
        } else {
            // 忽略大小写做文件名模糊匹配，便于快速定位目标视频
            tasks.filter { it.displayName.contains(keyword, ignoreCase = true) }
        }
    }

    // 页面内 Snackbar：用于展示重命名、删除等操作的结果反馈
    val snackbarHostState = remember { SnackbarHostState() }
    val uiEvent by viewModel.uiEventState.collectAsState()

    // 操作失败提示
    LaunchedEffect(uiEvent.error) {
        uiEvent.error?.let { error ->
            snackbarHostState.showSnackbar(error)
            viewModel.clearError()
        }
    }

    // 操作成功提示
    LaunchedEffect(uiEvent.success) {
        uiEvent.success?.let { success ->
            snackbarHostState.showSnackbar(
                message = success,
                duration = SnackbarDuration.Short
            )
            viewModel.clearSuccess()
        }
    }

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

    // 全选/取消全选：以当前可见（已过滤）任务为范围，避免搜索状态下误选到被隐藏的任务
    fun toggleSelectAll() {
        selectedIds = if (selectedIds.size == visibleTasks.size) {
            emptySet()
        } else {
            visibleTasks.map { it.id }.toSet()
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
                        Text(if (selectedIds.size == visibleTasks.size) "取消全选" else "全选")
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
                        // 搜索入口：点击展开/收起文件名搜索框
                        IconButton(
                            onClick = {
                                isSearchActive = !isSearchActive
                                // 收起搜索框时同步清空关键字，恢复完整列表
                                if (!isSearchActive) searchQuery = ""
                            }
                        ) {
                            Icon(
                                imageVector = Icons.Default.Search,
                                contentDescription = if (isSearchActive) "关闭搜索" else "搜索"
                            )
                        }
                        IconButton(onClick = { isSelectionMode = true }) {
                            Icon(
                                imageVector = Icons.Default.Checklist,
                                contentDescription = "多选"
                            )
                        }
                    }
                    // 清空列表入口：先弹二次确认，确认后才真正清除已完成/失败/取消任务
                    IconButton(onClick = { showClearFinishedConfirm = true }) {
                        Icon(
                            imageVector = Icons.Default.DeleteSweep,
                            contentDescription = "清空下载列表"
                        )
                    }
                }
            }
        )

        // 搜索输入区：仅在搜索模式下展开，输入即实时过滤列表
        if (isSearchActive && !isSelectionMode) {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                placeholder = { Text("搜索文件名") },
                leadingIcon = {
                    Icon(imageVector = Icons.Default.Search, contentDescription = null)
                },
                trailingIcon = {
                    // 一键清空关键字，避免反复手动删除
                    if (searchQuery.isNotEmpty()) {
                        IconButton(onClick = { searchQuery = "" }) {
                            Icon(imageVector = Icons.Default.Close, contentDescription = "清空搜索")
                        }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(12.dp)
            )
        }

        if (tasks.isEmpty()) {
            EmptyState()
        } else if (visibleTasks.isEmpty()) {
            // 搜索无结果时的占位提示，避免用户误以为列表被清空
            SearchEmptyState(keyword = searchQuery.trim())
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
                    items = visibleTasks,
                    key = { it.id }
                ) { task ->
                    TaskItem(
                        task = task,
                        isSelectionMode = isSelectionMode,
                        isSelected = task.id in selectedIds,
                        // 删除前先记录待确认任务，弹出确认弹窗后再真正删除
                        onDelete = { pendingDeleteTask = task },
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
                // 批量重命名入口：仅对已完成任务有意义，弹窗内再校验选中项
                onBatchRename = { showBatchRenameDialog = true },
                onBatchDelete = {
                    // 批量删除同样需要二次确认，避免误删已完成视频
                    showBatchDeleteConfirm = true
                }
            )
        }

        // 底部提示条：展示重命名、删除等操作的结果（无消息时高度为 0，不占位）
        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier.padding(horizontal = 16.dp)
        )
    }

    // 完成任务详情弹窗
    selectedCompletedTask?.let { task ->
        CompletedTaskDialog(
            task = task,
            onDismiss = { selectedCompletedTask = null },
            // 裁剪确认后提交给 ViewModel，由前台服务在后台执行实际裁剪
            onTrim = { startSeconds, endSeconds ->
                viewModel.trimCompletedTask(task.id, startSeconds, endSeconds)
                selectedCompletedTask = null
            },
            // 删除区间确认后提交给 ViewModel，由前台服务挖掉该区间并拼接剩余内容
            onCutOut = { cutStartSeconds, cutEndSeconds ->
                viewModel.cutOutCompletedTask(task.id, cutStartSeconds, cutEndSeconds)
                selectedCompletedTask = null
            },
            // 重命名确认后交给 ViewModel 执行磁盘改名并回写任务记录
            onRename = { newName ->
                viewModel.renameCompletedTask(task.id, newName)
                selectedCompletedTask = null
            }
        )
    }

    // 单条删除二次确认弹窗：明确告知用户是否会连带删除磁盘文件
    pendingDeleteTask?.let { task ->
        DeleteTaskConfirmDialog(
            task = task,
            deleteFile = deleteFileOnRemove,
            onDismiss = { pendingDeleteTask = null },
            onConfirm = {
                viewModel.deleteTask(task.id)
                pendingDeleteTask = null
            }
        )
    }

    // 批量删除二次确认弹窗：统计选中项数量并提示文件删除影响范围
    if (showBatchDeleteConfirm) {
        val selectedTasks = tasks.filter { it.id in selectedIds }
        // 仅已完成任务才有实体文件，其余状态删除不会影响磁盘
        val completedCount = selectedTasks.count { it.status == TaskStatus.COMPLETED }
        AlertDialog(
            onDismissRequest = { showBatchDeleteConfirm = false },
            title = { Text("删除 ${selectedTasks.size} 个任务？") },
            text = {
                Text(
                    text = if (deleteFileOnRemove && completedCount > 0) {
                        "其中 $completedCount 个已完成的视频文件将从磁盘彻底删除，无法恢复。"
                    } else {
                        "将仅从下载列表移除这些任务记录，磁盘上的视频文件会保留。"
                    },
                    style = MaterialTheme.typography.bodyMedium
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.batchDelete(selectedIds)
                        showBatchDeleteConfirm = false
                        exitSelectionMode()
                    },
                    colors = androidx.compose.material3.ButtonDefaults.textButtonColors(
                        contentColor = MaterialTheme.colorScheme.error
                    )
                ) {
                    Text("删除")
                }
            },
            dismissButton = {
                TextButton(onClick = { showBatchDeleteConfirm = false }) { Text("取消") }
            },
            shape = RoundedCornerShape(16.dp)
        )
    }

    // 清空下载列表二次确认弹窗：统计将被清除的任务数量并提示文件删除影响
    if (showClearFinishedConfirm) {
        // 会被 clearFinished 清除的状态集合：已完成 / 已失败 / 已取消
        val clearableTasks = tasks.filter {
            it.status == TaskStatus.COMPLETED ||
                it.status == TaskStatus.FAILED ||
                it.status == TaskStatus.CANCELLED
        }
        // 仅已完成任务持有实体文件，其余状态删除不影响磁盘
        val completedCount = clearableTasks.count { it.status == TaskStatus.COMPLETED }
        AlertDialog(
            onDismissRequest = { showClearFinishedConfirm = false },
            title = { Text("清空下载列表？") },
            text = {
                Column {
                    Text(
                        text = if (clearableTasks.isEmpty()) {
                            "当前没有已完成、失败或取消的任务可以清空。"
                        } else {
                            "将移除 ${clearableTasks.size} 个已完成、失败或取消的任务记录，正在下载的任务不受影响。"
                        },
                        style = MaterialTheme.typography.bodyMedium
                    )
                    if (deleteFileOnRemove && completedCount > 0) {
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = "其中 $completedCount 个已完成的视频文件将从磁盘彻底删除，无法恢复。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.clearFinished()
                        showClearFinishedConfirm = false
                        // 清空后可能残留选中项，直接退出多选模式保持一致
                        exitSelectionMode()
                    },
                    enabled = clearableTasks.isNotEmpty(),
                    colors = androidx.compose.material3.ButtonDefaults.textButtonColors(
                        contentColor = MaterialTheme.colorScheme.error
                    )
                ) {
                    Text("清空")
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearFinishedConfirm = false }) { Text("取消") }
            },
            shape = RoundedCornerShape(16.dp)
        )
    }

    // 批量重命名 / 批量替换关键字弹窗：只对选中的已完成任务生效
    if (showBatchRenameDialog) {
        BatchRenameDialog(
            selectedTasks = tasks.filter { it.id in selectedIds },
            onDismiss = { showBatchRenameDialog = false },
            // 关键字替换：把文件名中的关键字批量替换为指定内容（留空即删除关键字）
            onConfirmReplace = { findText, replaceText, useRegex ->
                viewModel.batchRenameByReplace(selectedIds, findText, replaceText, useRegex)
                showBatchRenameDialog = false
                exitSelectionMode()
            },
            // 统一重命名：按「前缀 + 递增序号」重排文件名
            onConfirmSequential = { prefix ->
                viewModel.batchRenameSequential(selectedIds, prefix)
                showBatchRenameDialog = false
                exitSelectionMode()
            }
        )
    }
}

/**
 * 单条删除二次确认弹窗
 * 依据「删除任务时删除文件」开关动态提示后果，防止误删已完成视频
 */
@Composable
private fun DeleteTaskConfirmDialog(
    task: DownloadTask,
    deleteFile: Boolean,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    // 只有已完成任务才真正持有磁盘文件
    val willDeleteFile = deleteFile && task.status == TaskStatus.COMPLETED

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("删除任务？") },
        text = {
            Column {
                Text(
                    text = task.displayName,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = if (willDeleteFile) {
                        "该视频文件将从磁盘彻底删除，无法恢复。"
                    } else if (task.status == TaskStatus.COMPLETED) {
                        "将仅移除列表记录，磁盘上的视频文件会保留。"
                    } else {
                        "将移除该任务并终止正在进行的下载。"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = if (willDeleteFile) MaterialTheme.colorScheme.error
                    else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = onConfirm,
                colors = androidx.compose.material3.ButtonDefaults.textButtonColors(
                    contentColor = MaterialTheme.colorScheme.error
                )
            ) {
                Text("删除")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        },
        shape = RoundedCornerShape(16.dp)
    )
}

/**
 * 完成任务详情弹窗
 * 支持播放、打开目录、重命名，以及对已下载视频进行二次裁剪（裁头 / 截取区间 / 删除区间）
 * 注意：操作按钮全部放在正文区域并分两行排列，
 * 因为 AlertDialog 的 confirmButton 区域横向空间有限，四个带图标按钮会被挤出可视范围
 */
@Composable
private fun CompletedTaskDialog(
    task: DownloadTask,
    onDismiss: () -> Unit,
    onTrim: (startSeconds: Int, endSeconds: Int) -> Unit,
    onCutOut: (cutStartSeconds: Int, cutEndSeconds: Int) -> Unit,
    onRename: (newName: String) -> Unit
) {
    val context = LocalContext.current
    // 控制裁剪配置弹窗的显示
    var showTrimDialog by remember { mutableStateOf(false) }
    // 控制重命名输入弹窗的显示
    var showRenameDialog by remember { mutableStateOf(false) }

    // 显示文件存储路径
    val displayPath = when {
        task.savedPath.startsWith("content://") -> task.savedPath
        task.savedPath.isNotEmpty() -> task.savedPath
        task.saveMode == 1 -> task.outputDir  // SAF 模式：显示 tree URI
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

                // 已应用的裁剪配置提示
                if (task.trimStartSeconds > 0 || task.trimEndSeconds > 0) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = "当前裁剪区间: " +
                            if (task.trimEndSeconds > 0) "${task.trimStartSeconds}s - ${task.trimEndSeconds}s"
                            else "裁掉开头 ${task.trimStartSeconds}s",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }

                // ---------- 操作按钮区 ----------
                // 分两行等宽排布，保证在窄屏设备上四个按钮都能完整显示、不会被挤出弹窗
                Spacer(modifier = Modifier.height(16.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    // 播放：交给外部播放器打开
                    OutlinedActionButton(
                        text = "播放",
                        icon = Icons.Default.PlayArrow,
                        modifier = Modifier.weight(1f),
                        onClick = {
                            openVideoFile(context, task)
                            onDismiss()
                        }
                    )
                    // 目录：交给外部文件管理器定位
                    OutlinedActionButton(
                        text = "目录",
                        icon = Icons.Default.FolderOpen,
                        modifier = Modifier.weight(1f),
                        onClick = {
                            openFileDirectory(context, task)
                            onDismiss()
                        }
                    )
                }
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    // 重命名入口：修改已完成视频的文件名（磁盘文件同步改名）
                    OutlinedActionButton(
                        text = "重命名",
                        icon = Icons.Default.Edit,
                        modifier = Modifier.weight(1f),
                        onClick = { showRenameDialog = true }
                    )
                    // 裁剪入口：对已完成文件重新裁头、截取区间或删除区间
                    OutlinedActionButton(
                        text = "裁剪",
                        icon = Icons.Default.ContentCut,
                        modifier = Modifier.weight(1f),
                        onClick = { showTrimDialog = true }
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("关闭")
            }
        },
        shape = RoundedCornerShape(16.dp)
    )

    // 裁剪参数配置弹窗
    if (showTrimDialog) {
        TrimTaskDialog(
            task = task,
            onDismiss = { showTrimDialog = false },
            onConfirm = { startSeconds, endSeconds ->
                showTrimDialog = false
                onTrim(startSeconds, endSeconds)
            },
            onCutOutConfirm = { cutStartSeconds, cutEndSeconds ->
                showTrimDialog = false
                onCutOut(cutStartSeconds, cutEndSeconds)
            }
        )
    }

    // 重命名输入弹窗
    if (showRenameDialog) {
        RenameTaskDialog(
            task = task,
            onDismiss = { showRenameDialog = false },
            onConfirm = { newName ->
                showRenameDialog = false
                onRename(newName)
            }
        )
    }
}

/**
 * 弹窗内使用的等宽操作按钮（图标 + 文字）
 * 相比 TextButton 有可见边框与固定高度，等宽排布时点击区域更明确，也不会因文字长度不同而参差
 * @param text 按钮文字
 * @param icon 按钮图标
 * @param modifier 布局修饰符（调用方通常传入 weight 以实现等宽）
 * @param onClick 点击回调
 */
@Composable
private fun OutlinedActionButton(
    text: String,
    icon: ImageVector,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    OutlinedButton(
        onClick = onClick,
        modifier = modifier,
        shape = RoundedCornerShape(12.dp),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(
            horizontal = 8.dp,
            vertical = 8.dp
        )
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            modifier = Modifier.size(18.dp)
        )
        Spacer(modifier = Modifier.width(4.dp))
        // 按钮文字单行显示，超长时省略，避免撑破等宽布局
        Text(
            text = text,
            style = MaterialTheme.typography.labelLarge,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/**
 * 已下载视频重命名弹窗
 * 只让用户编辑「主文件名」，扩展名保持原样，避免改坏文件类型
 */
@Composable
private fun RenameTaskDialog(
    task: DownloadTask,
    onDismiss: () -> Unit,
    onConfirm: (newName: String) -> Unit
) {
    // 原文件名与扩展名拆分：.mp4 / .mkv 等后缀不参与编辑
    val originalName = task.outputName.ifEmpty { task.displayName }
    val dotIndex = originalName.lastIndexOf('.')
    val extension = if (dotIndex > 0) originalName.substring(dotIndex) else ""
    val baseName = if (dotIndex > 0) originalName.substring(0, dotIndex) else originalName

    // 用户输入的主文件名，初始值取当前名称
    var inputText by remember { mutableStateOf(baseName) }
    val trimmed = inputText.trim()
    // 校验：不能为空，且不能与原名完全相同（没有改动就不必执行磁盘操作）
    val isEmpty = trimmed.isEmpty()
    val unchanged = trimmed == baseName

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("重命名视频") },
        text = {
            Column {
                OutlinedTextField(
                    value = inputText,
                    onValueChange = { value ->
                        // 限制长度，避免生成超出文件系统限制的文件名
                        inputText = value.take(120)
                    },
                    label = { Text("文件名") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    isError = isEmpty,
                    shape = RoundedCornerShape(12.dp),
                    // 扩展名固定展示在输入框右侧，明确告知用户后缀不会被修改
                    suffix = if (extension.isNotEmpty()) {
                        { Text(extension, style = MaterialTheme.typography.bodySmall) }
                    } else null
                )
                if (isEmpty) {
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "文件名不能为空",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "非法字符（< > : \" / \\ | ? *）会被自动替换为下划线；若目标名称已存在会自动追加序号。",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(trimmed) },
                enabled = !isEmpty && !unchanged
            ) {
                Text("确定")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        },
        shape = RoundedCornerShape(16.dp)
    )
}

/**
 * 批量重命名 / 批量关键字替换弹窗
 * 提供两种批量处理方式：
 * 1. 关键字替换：把选中文件名中的某个关键字批量替换为指定内容（替换内容留空即为删除该关键字）
 * 2. 统一重命名：把选中文件按「前缀 + 递增序号」重新命名，适合把同一批剧集整理成连续命名
 * 注意：只有已完成的任务持有实体文件，其余状态的任务会被自动跳过
 */
@Composable
private fun BatchRenameDialog(
    selectedTasks: List<DownloadTask>,
    onDismiss: () -> Unit,
    onConfirmReplace: (findText: String, replaceText: String, useRegex: Boolean) -> Unit,
    onConfirmSequential: (prefix: String) -> Unit
) {
    // 只有已完成的任务才能改名，弹窗内所有统计与预览均以它们为范围
    val completedTasks = selectedTasks.filter { it.status == TaskStatus.COMPLETED }

    // 当前模式：false = 关键字替换，true = 统一重命名
    var sequentialMode by remember { mutableStateOf(false) }
    // 关键字替换模式下的输入：查找内容、替换内容（空表示删除关键字）、是否按正则匹配
    var findText by remember { mutableStateOf("") }
    var replaceText by remember { mutableStateOf("") }
    var useRegex by remember { mutableStateOf(false) }
    // 统一重命名模式下的前缀输入
    var prefixText by remember { mutableStateOf("") }

    // 正则表达式合法性校验：非法正则直接禁用确认按钮并提示
    val regexInvalid = useRegex && findText.isNotEmpty() &&
        runCatching { Regex(findText) }.isFailure

    // 关键字替换预览：用第一个已完成任务演示替换效果，让用户提交前能确认结果
    val firstTask = completedTasks.firstOrNull()
    val replacePreview = if (firstTask != null && findText.isNotEmpty() && !regexInvalid) {
        TaskFileOps.replaceInBaseName(
            baseName = firstTask.outputName,
            findText = findText,
            replaceText = replaceText,
            useRegex = useRegex
        )
    } else null

    // 统一重命名预览：第一个任务将变成「前缀 + 1」
    val sequentialPreview = if (firstTask != null && prefixText.isNotBlank()) {
        "${prefixText.trim()}1"
    } else null

    // 确认按钮可用性：两种模式各自校验
    val canConfirm = if (sequentialMode) {
        completedTasks.isNotEmpty() && prefixText.isNotBlank()
    } else {
        completedTasks.isNotEmpty() && findText.isNotEmpty() && !regexInvalid
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("批量重命名") },
        text = {
            Column {
                // 范围提示：明确本次操作会命中多少个已完成任务
                Text(
                    text = "已选中 ${selectedTasks.size} 个任务，其中 ${completedTasks.size} 个已完成任务将被重命名。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(12.dp))

                // 模式切换：关键字替换 / 统一重命名
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ModeChip(
                        text = "关键字替换",
                        selected = !sequentialMode,
                        modifier = Modifier.weight(1f),
                        onClick = { sequentialMode = false }
                    )
                    ModeChip(
                        text = "统一重命名",
                        selected = sequentialMode,
                        modifier = Modifier.weight(1f),
                        onClick = { sequentialMode = true }
                    )
                }
                Spacer(modifier = Modifier.height(12.dp))

                if (!sequentialMode) {
                    // ---------- 关键字替换模式 ----------
                    Text(
                        text = "把文件名中的关键字替换为指定内容；替换内容留空即从名字中删除该关键字。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    OutlinedTextField(
                        value = findText,
                        onValueChange = { findText = it.take(120) },
                        label = { Text("查找关键字") },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        isError = regexInvalid,
                        shape = RoundedCornerShape(12.dp)
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    OutlinedTextField(
                        value = replaceText,
                        onValueChange = { replaceText = it.take(120) },
                        label = { Text("替换为（留空表示删除关键字）") },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp)
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    // 正则开关：开启后「查找关键字」按正则表达式解释，便于批量清理复杂命名
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Switch(checked = useRegex, onCheckedChange = { useRegex = it })
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "使用正则表达式",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (regexInvalid) {
                        Text(
                            text = "正则表达式不合法",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                    // 替换预览
                    if (replacePreview != null) {
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "示例：${firstTask?.outputName} → ${replacePreview.ifEmpty { "（空）" }}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                } else {
                    // ---------- 统一重命名模式 ----------
                    Text(
                        text = "把选中文件按「前缀 + 递增序号」重新命名，序号从 1 开始自动排列。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    OutlinedTextField(
                        value = prefixText,
                        onValueChange = { prefixText = it.take(120) },
                        label = { Text("新名称前缀") },
                        placeholder = { Text("例如：第01集_") },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        isError = prefixText.isNotBlank() && TaskFileOps.sanitizeBaseName(prefixText).isEmpty(),
                        shape = RoundedCornerShape(12.dp)
                    )
                    if (prefixText.isNotBlank() && TaskFileOps.sanitizeBaseName(prefixText).isEmpty()) {
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "前缀不能只包含非法字符",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                    if (sequentialPreview != null) {
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "示例：${firstTask?.outputName} → $sequentialPreview",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "非法字符（< > : \" / \\ | ? *）会被自动替换为下划线；若目标名称已存在会自动追加序号。",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    if (sequentialMode) {
                        onConfirmSequential(prefixText.trim())
                    } else {
                        onConfirmReplace(findText, replaceText, useRegex)
                    }
                },
                enabled = canConfirm
            ) {
                Text("确定")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        },
        shape = RoundedCornerShape(16.dp)
    )
}

/**
 * 已下载视频裁剪 / 剪辑配置弹窗
 * 支持两种操作模式：
 * 1. 保留区间（裁剪）：只保留 [起始, 结束] 区间的内容，其余全部丢弃
 * 2. 删除区间（剪辑）：删除 [起始, 结束] 区间的内容，把前面与后面剩余部分拼接起来
 *    （例如删除 50s-100s，最终视频 = 0-49s + 101s 到结尾）
 */
@Composable
private fun TrimTaskDialog(
    task: DownloadTask,
    onDismiss: () -> Unit,
    onConfirm: (startSeconds: Int, endSeconds: Int) -> Unit,
    onCutOutConfirm: (cutStartSeconds: Int, cutEndSeconds: Int) -> Unit
) {
    // 当前操作模式：false = 保留区间（裁剪），true = 删除区间（剪辑）
    var cutOutMode by remember { mutableStateOf(false) }
    // 起始秒数输入（空表示从 0 开始）
    var startText by remember { mutableStateOf(if (task.trimStartSeconds > 0) task.trimStartSeconds.toString() else "") }
    // 结束秒数输入（空表示到结尾）
    var endText by remember { mutableStateOf(if (task.trimEndSeconds > 0) task.trimEndSeconds.toString() else "") }

    // 解析输入并做基础校验
    val startSeconds = startText.trim().toIntOrNull() ?: 0
    val endSeconds = endText.trim().toIntOrNull() ?: 0
    // 结束时间若填写则必须大于起始时间（两种模式都要求区间非空）
    val endInvalid = endText.trim().isNotEmpty() && (endSeconds <= 0 || endSeconds <= startSeconds)
    // 起止都为空表示没有任何操作
    val noChange = startText.trim().isEmpty() && endText.trim().isEmpty()
    // 视频总时长（秒），用于提示有效取值范围
    val durationSec = task.duration.toInt()
    // 删除区间模式下必须显式给出结束时间，否则无法确定要删到哪里
    val cutOutMissingEnd = cutOutMode && endText.trim().isEmpty()

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (cutOutMode) "剪辑视频" else "裁剪视频") },
        text = {
            Column {
                // 模式切换：两个互斥的选项按钮，点击即切换当前操作语义
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ModeChip(
                        text = "保留区间",
                        selected = !cutOutMode,
                        modifier = Modifier.weight(1f),
                        onClick = { cutOutMode = false }
                    )
                    ModeChip(
                        text = "删除区间",
                        selected = cutOutMode,
                        modifier = Modifier.weight(1f),
                        onClick = { cutOutMode = true }
                    )
                }
                Spacer(modifier = Modifier.height(12.dp))

                Text(
                    text = if (cutOutMode) {
                        "删除该区间内的画面，并把区间之前与之后的内容拼接成一个完整视频。"
                    } else {
                        "起始时间之前的画面将被裁掉；填写结束时间则只保留该区间内的内容。"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(12.dp))

                OutlinedTextField(
                    value = startText,
                    onValueChange = { value ->
                        // 仅允许数字输入，并限制最大位数，避免异常数值
                        startText = value.filter { it.isDigit() }.take(6)
                    },
                    label = { Text(if (cutOutMode) "删除起点（秒）" else "起始时间（秒）") },
                    placeholder = { Text("0") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    shape = RoundedCornerShape(12.dp)
                )
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedTextField(
                    value = endText,
                    onValueChange = { value ->
                        endText = value.filter { it.isDigit() }.take(6)
                    },
                    label = {
                        Text(
                            if (cutOutMode) "删除终点（秒）" else "结束时间（秒，留空表示到结尾）"
                        )
                    },
                    placeholder = { Text(if (durationSec > 0) "最大 $durationSec" else "留空") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    isError = endInvalid || cutOutMissingEnd,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    shape = RoundedCornerShape(12.dp)
                )

                // 校验提示
                if (endInvalid) {
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "结束时间必须大于起始时间",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error
                    )
                } else if (cutOutMissingEnd) {
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "删除区间必须填写终点时间",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }

                // 快捷选项：保留区间模式下一键裁掉常见时长的开头
                if (!cutOutMode) {
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(
                        text = "快捷裁剪开头",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(5, 10, 30, 60).forEach { seconds ->
                            TextButton(onClick = {
                                startText = seconds.toString()
                                endText = ""
                            }) {
                                Text("${seconds}s")
                            }
                        }
                    }
                }

                // 结果预览：按当前模式给出明确的执行结果说明
                if (!noChange && !endInvalid && !cutOutMissingEnd) {
                    Spacer(modifier = Modifier.height(8.dp))
                    val preview = if (cutOutMode) {
                        // 删除区间：说明最终保留的两段内容
                        // 终点超过视频总时长时按「删到结尾」处理，避免预览里出现倒挂的时间区间
                        val clampedEnd = if (durationSec > 0 && endSeconds > durationSec) durationSec else endSeconds
                        val headRange = if (startSeconds > 0) "0s-${startSeconds}s" else "无前段"
                        val hasTail = durationSec <= 0 || clampedEnd < durationSec
                        val tailRange = if (!hasTail) "无后段" else "${clampedEnd}s-${if (durationSec > 0) "${durationSec}s" else "结尾"}"
                        val keepText = if (headRange == "无前段" && tailRange == "无后段") {
                            "该区间覆盖全片"
                        } else {
                            "最终视频 = $headRange + $tailRange"
                        }
                        "将删除 ${startSeconds}s-${clampedEnd}s，$keepText"
                    } else if (endSeconds > 0) {
                        "将保留 ${startSeconds}s - ${endSeconds}s（共 ${endSeconds - startSeconds} 秒）"
                    } else {
                        "将裁掉开头 ${startSeconds}s，保留剩余全部内容"
                    }
                    Text(
                        text = preview,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    if (cutOutMode) {
                        // 删除区间模式：起始 0 表示从视频开头删起
                        onCutOutConfirm(startSeconds, endSeconds)
                    } else {
                        onConfirm(startSeconds, if (endSeconds > 0) endSeconds else 0)
                    }
                },
                enabled = !noChange && !endInvalid && !cutOutMissingEnd
            ) {
                Text(if (cutOutMode) "开始剪辑" else "开始裁剪")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        },
        shape = RoundedCornerShape(16.dp)
    )
}

/**
 * 裁剪弹窗内的模式切换按钮
 * 选中态使用主色填充，未选中态使用描边，视觉上形成互斥的「二选一」效果
 * @param text 按钮文字
 * @param selected 是否为当前选中模式
 * @param modifier 布局修饰符
 * @param onClick 点击回调
 */
@Composable
private fun ModeChip(
    text: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    if (selected) {
        // 选中态：主色实心按钮
        androidx.compose.material3.Button(
            onClick = onClick,
            modifier = modifier,
            shape = RoundedCornerShape(12.dp),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(vertical = 8.dp)
        ) {
            Text(text = text, style = MaterialTheme.typography.labelLarge, maxLines = 1)
        }
    } else {
        // 未选中态：描边按钮
        OutlinedButton(
            onClick = onClick,
            modifier = modifier,
            shape = RoundedCornerShape(12.dp),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(vertical = 8.dp)
        ) {
            Text(text = text, style = MaterialTheme.typography.labelLarge, maxLines = 1)
        }
    }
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
 * 解析文件 URI，根据 saveMode 直接路由
 *
 * SAF 模式（saveMode=1）：savedPath 是 content:// URI，回退搜索 SAF 树
 * DIRECT 模式（saveMode=0）：拼物理路径，回退 savedPath 绝对路径
 */
private fun resolveFileUri(context: android.content.Context, task: DownloadTask): android.net.Uri? {
    val savedPath = task.savedPath
    val outputDir = task.outputDir
    android.util.Log.d(TAG, "resolveFileUri: saveMode=${task.saveMode}, savedPath=$savedPath, outputDir=$outputDir")

    if (task.saveMode == 1) {
        // SAF 模式
        // 1. savedPath 是完整的 content URI（正常路径）
        if (savedPath.startsWith("content://")) {
            val uri = android.net.Uri.parse(savedPath)
            android.util.Log.d(TAG, "SAF content URI: $uri")
            return uri
        }
        // 2. 回退：在 SAF 树中按文件名搜索（savedPath 过期或异常）
        val safResult = searchFileInSafTree(context, outputDir, task.outputName)
        if (safResult != null) {
            android.util.Log.i(TAG, "SAF 搜索回退找到: $safResult")
            return safResult
        }
        // 3. 缓存目录回退（SAF 中转文件可能残留）
        val cacheDirs = listOfNotNull(
            context.getExternalFilesDir("transcode"),
            File(context.cacheDir, "downloads")
        )
        for (cacheDir in cacheDirs) {
            for (ext in listOf(".mp4", ".ts")) {
                val cachedFile = File(cacheDir, "${task.outputName}$ext")
                if (cachedFile.exists()) {
                    android.util.Log.d(TAG, "缓存目录回退: ${cachedFile.absolutePath}")
                    return fileToUri(context, cachedFile, "cache")
                }
            }
        }
    } else {
        // DIRECT 模式
        // 1. 直接拼物理路径（尝试 mp4 和 ts）
        for (ext in listOf(".mp4", ".ts")) {
            val file = File(outputDir, "${task.outputName}$ext")
            if (file.exists()) {
                android.util.Log.d(TAG, "物理路径: ${file.absolutePath}")
                return fileToUri(context, file, "outputDir")
            }
        }
        // 2. savedPath 绝对路径回退
        if (savedPath.startsWith("/")) {
            val file = File(savedPath)
            if (file.exists()) {
                android.util.Log.d(TAG, "savedPath 回退: ${file.absolutePath}")
                return fileToUri(context, file, "savedPath")
            }
        }
    }

    android.util.Log.w(TAG, "文件不存在: saveMode=${task.saveMode}, savedPath=$savedPath, outputDir=$outputDir, outputName=${task.outputName}")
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
    onBatchRename: () -> Unit,
    onBatchDelete: () -> Unit
) {
    // 判断是否所有选中任务都是可重试状态
    val canRetry = selectedTasks.isNotEmpty() && selectedTasks.all {
        it.status in setOf(TaskStatus.FAILED, TaskStatus.CANCELLED, TaskStatus.PENDING)
    }
    // 批量重命名只作用于已完成任务（只有它们才有实体文件可以改名）
    val canRename = selectedTasks.any { it.status == TaskStatus.COMPLETED }
    val hasSelection = selectedTasks.isNotEmpty()

    Surface(
        modifier = Modifier.fillMaxWidth(),
        tonalElevation = 3.dp
    ) {
        // 采用上下两行布局：上行展示选中数量，下行放操作按钮
        // 这样三个按钮在窄屏上也能完整显示，不会因为文字过长被挤出可视区域
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp)
        ) {
            Text(
                text = if (hasSelection) "已选 ${selectedTasks.size} 项" else "请选择任务",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically
            ) {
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

                // 批量重命名 / 批量替换关键字入口，仅当选中项包含已完成任务时可用
                TextButton(
                    onClick = onBatchRename,
                    enabled = canRename
                ) {
                    Icon(
                        imageVector = Icons.Default.DriveFileRenameOutline,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("重命名")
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

/**
 * 搜索无结果的空状态
 * 与「列表为空」区分开，明确提示是关键字没有匹配到任务，而非任务被清空
 * @param keyword 当前搜索关键字
 */
@Composable
private fun SearchEmptyState(keyword: String) {
    Column(
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(
            imageVector = Icons.Default.Search,
            contentDescription = null,
            modifier = Modifier.padding(bottom = 16.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = "没有匹配「$keyword」的任务",
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = "试试更换关键字或清空搜索条件",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}