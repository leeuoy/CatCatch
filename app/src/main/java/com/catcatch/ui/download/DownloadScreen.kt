package com.catcatch.ui.download

// Intent：调用外部播放器/文件管理器时的意图构造
import android.content.Intent
// AnimatedVisibility：批量操作栏的滑入滑出动画容器
import androidx.compose.animation.AnimatedVisibility
// slideInVertically / slideOutVertically：批量操作栏从底部滑入、向下滑出
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
// background：状态小圆点的填充色
import androidx.compose.foundation.background
// Arrangement：列表项间距、按钮行间距与对齐
import androidx.compose.foundation.layout.Arrangement
// Box：状态小圆点的绘制容器
import androidx.compose.foundation.layout.Box
// Column：页面纵向排布与弹窗内容排布
import androidx.compose.foundation.layout.Column
// Row：标题栏、按钮行、设置行的横向排布
import androidx.compose.foundation.layout.Row
// Spacer：组件之间的留白
import androidx.compose.foundation.layout.Spacer
// fillMaxSize：页面与空态占满可用空间
import androidx.compose.foundation.layout.fillMaxSize
// fillMaxWidth：搜索框、按钮行铺满宽度
import androidx.compose.foundation.layout.fillMaxWidth
// height：Spacer 的高度
import androidx.compose.foundation.layout.height
// padding：各类内边距
import androidx.compose.foundation.layout.padding
// size：图标与状态点尺寸
import androidx.compose.foundation.layout.size
// width：Spacer 的宽度
import androidx.compose.foundation.layout.width
// LazyColumn：任务列表（数量不可预估，必须懒加载）
import androidx.compose.foundation.lazy.LazyColumn
// items：按任务列表批量生成列表项
import androidx.compose.foundation.lazy.items
// CircleShape：状态小圆点的圆形裁剪
import androidx.compose.foundation.shape.CircleShape
// RoundedCornerShape：搜索框、按钮、弹窗的圆角
import androidx.compose.foundation.shape.RoundedCornerShape
// Icons：图标集入口
import androidx.compose.material.icons.Icons
// Checklist：进入多选模式
import androidx.compose.material.icons.filled.Checklist
// Close：退出多选、清空搜索关键字
import androidx.compose.material.icons.filled.Close
// ContentCut：裁剪入口按钮
import androidx.compose.material.icons.filled.ContentCut
// Delete：批量删除
import androidx.compose.material.icons.filled.Delete
// DeleteSweep：清空下载列表
import androidx.compose.material.icons.filled.DeleteSweep
// Download：空态图标
import androidx.compose.material.icons.filled.Download
// DriveFileRenameOutline：批量重命名
import androidx.compose.material.icons.filled.DriveFileRenameOutline
// Edit：单条重命名
import androidx.compose.material.icons.filled.Edit
// FolderOpen：打开文件所在目录
import androidx.compose.material.icons.filled.FolderOpen
// PlayArrow：播放、批量开始
import androidx.compose.material.icons.filled.PlayArrow
// Search：搜索入口与空态图标
import androidx.compose.material.icons.filled.Search
// SelectAll：全选/取消全选
import androidx.compose.material.icons.filled.SelectAll
// AlertDialog：删除确认、详情、重命名、裁剪等所有弹窗
import androidx.compose.material3.AlertDialog
// Icon：图标绘制
import androidx.compose.material3.Icon
// IconButton：标题栏操作按钮
import androidx.compose.material3.IconButton
// MaterialTheme：读取字体与配色
import androidx.compose.material3.MaterialTheme
// OutlinedButton：弹窗内等宽操作按钮、模式切换未选中态
import androidx.compose.material3.OutlinedButton
// OutlinedTextField：搜索框、重命名与裁剪的输入框
import androidx.compose.material3.OutlinedTextField
// SnackbarDuration：提示条展示时长
import androidx.compose.material3.SnackbarDuration
// SnackbarHost：提示条宿主
import androidx.compose.material3.SnackbarHost
// SnackbarHostState：提示条状态控制器
import androidx.compose.material3.SnackbarHostState
// Surface：批量操作栏的背景容器（带 tonalElevation 分层）
import androidx.compose.material3.Surface
// Switch：正则表达式开关
import androidx.compose.material3.Switch
// Text：各类文本
import androidx.compose.material3.Text
// TextButton：弹窗按钮与批量操作文字按钮
import androidx.compose.material3.TextButton
// KeyboardOptions：裁剪输入框指定数字键盘
import androidx.compose.foundation.text.KeyboardOptions
// KeyboardType：键盘类型枚举
import androidx.compose.ui.text.input.KeyboardType
// Composable：标记可组合函数
import androidx.compose.runtime.Composable
// LaunchedEffect：一次性事件转提示条
import androidx.compose.runtime.LaunchedEffect
// collectAsState：Flow 转 Compose 状态
import androidx.compose.runtime.collectAsState
// getValue/setValue：委托属性读写
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
// remember：在重组间保持状态
import androidx.compose.runtime.remember
// rememberSaveable：需要跨配置变更（旋转屏幕）保留的状态
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
// Alignment：对齐方式
import androidx.compose.ui.Alignment
// Modifier：布局修饰
import androidx.compose.ui.Modifier
// clip：状态小圆点的圆形裁剪
import androidx.compose.ui.draw.clip
// ImageVector：操作按钮图标的类型
import androidx.compose.ui.graphics.vector.ImageVector
// LocalContext：外部跳转、Toast 的上下文来源
import androidx.compose.ui.platform.LocalContext
// TextOverflow：长文件名与长路径的省略号截断
import androidx.compose.ui.text.style.TextOverflow
// dp：尺寸单位
import androidx.compose.ui.unit.dp
// FileProvider：把私有目录文件转成可被外部应用读取的 content:// URI
import androidx.core.content.FileProvider
// DownloadTask：任务领域模型（列表渲染与弹窗操作的数据载体）
import com.catcatch.domain.model.DownloadTask
// TaskStatus：任务状态枚举，决定可用操作与文件是否存在
import com.catcatch.domain.model.TaskStatus
// CatCatchTopAppBar：应用统一标题栏（支持自定义标题与操作区）
import com.catcatch.ui.components.CatCatchTopAppBar
// HomeViewModel：任务列表、删除/重试/重命名等操作的提供者
import com.catcatch.ui.home.HomeViewModel
// TaskItem：单个任务卡片组件
import com.catcatch.ui.task.TaskItem
// 状态色常量：统计小圆点使用与任务卡一致的颜色语义
import com.catcatch.ui.theme.StatusCompleted
import com.catcatch.ui.theme.StatusDownloading
import com.catcatch.ui.theme.StatusFailed
// TaskFileOps：文件名净化与关键字替换工具（批量重命名预览使用）
import com.catcatch.util.TaskFileOps
// File：本地文件存在性检查与路径拼接
import java.io.File

/**
 * 下载列表页面
 * 支持多选模式和批量操作
 *
 * 页面职责：
 * 1. 展示全部下载任务（含进行中、已完成、失败、取消）；
 * 2. 提供单任务的取消/重试/删除/查看详情（播放、打开目录、重命名、裁剪）；
 * 3. 提供多选模式下的批量重试、批量重命名、批量删除；
 * 4. 提供文件名搜索与"清空已完成列表"。
 *
 * 布局结构（自上而下）：
 * 标题栏（含状态统计与操作按钮）→ 搜索框（可折叠）→ 任务列表（可滚动）
 * → 批量操作栏（多选时滑入）→ Snackbar。
 *
 * 状态管理的关键取舍：
 * - isSelectionMode / selectedIds / isSearchActive / searchQuery 使用 rememberSaveable：
 *   这些是"用户正在进行的操作上下文"，旋转屏幕后若被重置，
 *   用户会突然丢失选中项与搜索条件，体验上非常突兀；
 * - 弹窗相关的临时状态（pendingDeleteTask、各 showXxxConfirm）使用 remember：
 *   弹窗本身是瞬时交互，配置变更时让系统重建弹窗反而是更安全的行为
 *   （避免弹窗在旋转后带着过期数据重新出现）；
 * - visibleTasks 用 remember(tasks, searchQuery) 缓存过滤结果：
 *   避免每次重组都重新遍历列表做字符串匹配，任务多时这是明显的浪费。
 *
 * 删除类操作一律走"二次确认"：
 * 删除是不可逆操作，尤其当「删除任务时删除文件」开启时，
 * 误删意味着用户辛苦下载的视频彻底消失。因此所有删除入口都先弹确认，
 * 并在确认文案中明确说明"是否连带删除磁盘文件"，把决策权交给用户。
 *
 * @param viewModel 主页 ViewModel（由 MainScreen 提升作用域后与主页共享）
 */
@Composable
fun DownloadScreen(
    viewModel: HomeViewModel
) {
    // 订阅任务列表状态：由 Room 查询 + 前台服务进度回调共同驱动的 Flow，
    // 下载进度变化时会持续推送新快照，因此这里拿到的是"实时列表"
    val taskListState by viewModel.taskListState.collectAsState()
    // 解构出任务集合，后续多处使用，提取为局部变量减少重复属性访问
    val tasks = taskListState.tasks
    // 「删除任务时删除文件」开关状态，用于删除确认弹窗提示是否会连带删除磁盘文件
    val deleteFileOnRemove by viewModel.deleteFileOnRemove.collectAsState()

    // 多选模式状态
    // isSelectionMode：是否处于多选模式。为 true 时标题栏切换为"全选/退出"，
    // 列表项的点击语义由"打开详情"变为"切换选中"，底部滑入批量操作栏
    var isSelectionMode by rememberSaveable { mutableStateOf(false) }
    // selectedIds：已选中任务的主键集合。用 Set<Long> 而非 List：
    // 选中/取消选中是高频的"增删单个元素"操作，Set 语义天然幂等且去重，
    // 也便于用 in 判断某任务是否选中（列表项重组时逐项调用）
    var selectedIds by rememberSaveable { mutableStateOf(setOf<Long>()) }

    // 完成任务详情弹窗：非空即表示"当前正在查看该已完成任务的详情"
    // 注意保存整个 DownloadTask 快照而非 id：
    // 详情弹窗是只读展示（播放/打开目录/重命名/裁剪入口），用快照足够，
    // 避免每次任务更新（如重命名回写）都要重新按 id 查表
    var selectedCompletedTask by remember { mutableStateOf<DownloadTask?>(null) }

    // 待确认删除的任务（单条删除时记录，用于弹出二次确认）
    // 先记录任务再弹窗，而不是弹窗时再回调删除：
    // 这样用户可能在弹窗展示期间看到最新进度，但确认时删除的仍是同一任务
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
    // remember(tasks, searchQuery) 的 key 设计：
    // 仅当任务列表快照或关键字变化时才重新计算过滤结果；
    // 其他状态（多选、弹窗开关）变化引发的重组不会重复执行字符串匹配
    val visibleTasks = remember(tasks, searchQuery) {
        val keyword = searchQuery.trim()
        if (keyword.isEmpty()) {
            // 空关键字直接复用原列表引用，让下游 LazyColumn 能以引用相等快速判定无需重建
            tasks
        } else {
            // 忽略大小写做文件名模糊匹配，便于快速定位目标视频
            tasks.filter { it.displayName.contains(keyword, ignoreCase = true) }
        }
    }

    // 页面内 Snackbar：用于展示重命名、删除等操作的结果反馈
    // 独立于页面内容承载，避免列表滚动时提示条被挤走
    val snackbarHostState = remember { SnackbarHostState() }
    // 订阅 ViewModel 的一次性 UI 事件（成功/失败消息）
    val uiEvent by viewModel.uiEventState.collectAsState()

    // 操作失败提示
    // 以 uiEvent.error 作为 key：每次错误消息变化都会重新触发一次展示，
    // 展示完成后立刻 clearError，避免重组时重复弹出同一条提示
    LaunchedEffect(uiEvent.error) {
        uiEvent.error?.let { error ->
            snackbarHostState.showSnackbar(error)
            viewModel.clearError()
        }
    }

    // 操作成功提示
    // 与错误提示分开处理：成功提示用 Short 时长，避免长时间遮挡列表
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
    // 同时清空选中集合：否则下次进入多选时会带着上次的选中残留，
    // 用户可能在不经意间对"看不见的选中项"执行批量操作
    fun exitSelectionMode() {
        isSelectionMode = false
        selectedIds = emptySet()
    }

    // 切换选中状态
    // 采用不可变集合重建（selectedIds ± taskId）而非可变集合原地修改：
    // Compose 依赖状态对象的引用变化来触发重组，原地修改不会触发刷新
    fun toggleSelection(taskId: Long) {
        selectedIds = if (taskId in selectedIds) {
            selectedIds - taskId
        } else {
            selectedIds + taskId
        }
        // 如果没有选中项，退出多选模式
        // 这是常见的交互约定：取消最后一个选中项后自动回到普通模式，
        // 省去用户手动点击"退出多选"
        if (selectedIds.isEmpty()) {
            isSelectionMode = false
        }
    }

    // 全选/取消全选：以当前可见（已过滤）任务为范围，避免搜索状态下误选到被隐藏的任务
    // 判断依据用 selectedIds.size == visibleTasks.size：
    // 由于 selectedIds 只可能来自当前可见列表的点击，
    // 数量相等即等价于"全部已选"，无需逐个比对元素
    fun toggleSelectAll() {
        selectedIds = if (selectedIds.size == visibleTasks.size) {
            emptySet()
        } else {
            visibleTasks.map { it.id }.toSet()
        }
    }

    // 整页根容器：自上而下依次为 标题栏 / 搜索框 / 列表（weight 占满剩余空间）/ 批量栏 / Snackbar
    Column(modifier = Modifier.fillMaxSize()) {
        // 顶部标题栏 - 始终保持同一布局
        // 标题栏结构不变、仅 actions 区域内容随模式切换：
        // 这样切换多选模式时标题文字不会跳动，视觉更稳定
        CatCatchTopAppBar(
            title = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("下载管理")
                    // 有任务时才展示统计点：空列表时统计全是 0，展示反而显得杂乱
                    if (tasks.isNotEmpty()) {
                        Spacer(modifier = Modifier.width(8.dp))
                        // 紧凑统计：用三个彩色圆点 + 数字展示"下载中/已完成/失败"的数量
                        CompactStats(tasks)
                    }
                }
            },
            actions = {
                if (isSelectionMode) {
                    // 多选模式下的按钮
                    // 全选按钮的文字与行为随当前选中数量动态切换，避免用户猜测当前状态
                    TextButton(onClick = ::toggleSelectAll) {
                        Icon(
                            imageVector = Icons.Default.SelectAll,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(if (selectedIds.size == visibleTasks.size) "取消全选" else "全选")
                    }
                    // 退出多选：同时清空选中项，回到普通列表浏览模式
                    IconButton(onClick = ::exitSelectionMode) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "退出多选"
                        )
                    }
                } else {
                    // 普通模式下的按钮
                    // 搜索与多选入口仅在列表非空时展示：空列表没有可搜/可选的内容
                    if (tasks.isNotEmpty()) {
                        // 搜索入口：点击展开/收起文件名搜索框
                        IconButton(
                            onClick = {
                                isSearchActive = !isSearchActive
                                // 收起搜索框时同步清空关键字，恢复完整列表
                                // 这是必要的：若保留关键字但隐藏输入框，
                                // 用户会看到列表"莫名少了很多任务"却找不到原因
                                if (!isSearchActive) searchQuery = ""
                            }
                        ) {
                            Icon(
                                imageVector = Icons.Default.Search,
                                contentDescription = if (isSearchActive) "关闭搜索" else "搜索"
                            )
                        }
                        // 进入多选模式：此时尚未选中任何任务，由用户逐项点击选择
                        IconButton(onClick = { isSelectionMode = true }) {
                            Icon(
                                imageVector = Icons.Default.Checklist,
                                contentDescription = "多选"
                            )
                        }
                    }
                    // 清空列表入口：先弹二次确认，确认后才真正清除已完成/失败/取消任务
                    // 该入口不依赖列表是否为空——即使当前为空也允许点击，
                    // 由弹窗内文案告知"没有可清空的任务"，避免按钮时隐时现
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
        // 多选模式下强制不展示：搜索框与多选操作同时出现会让界面过于拥挤，
        // 且多选时用户已经明确目标，再过滤反而容易误操作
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
                    // 仅在有关键字时展示，避免空输入框右侧出现无意义的按钮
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

        // 三种列表展示状态互斥：
        // 1) 任务总数为 0：展示"暂无任务"引导空态；
        // 2) 有任务但过滤结果为空：展示"搜索无结果"空态（与上者文案不同，避免用户误解）；
        // 3) 正常展示任务列表
        if (tasks.isEmpty()) {
            EmptyState()
        } else if (visibleTasks.isEmpty()) {
            // 搜索无结果时的占位提示，避免用户误以为列表被清空
            SearchEmptyState(keyword = searchQuery.trim())
        } else {
            // 主内容区
            LazyColumn(
                modifier = Modifier
                    // weight(1f)：占满标题栏/搜索框/批量栏/Snackbar 之外的剩余高度，
                    // 保证列表自身可滚动，而外层页面不发生整体滚动
                    .weight(1f)
                    .padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                // 首尾各留一点空白，避免卡片紧贴标题栏与批量栏，视觉上更透气
                item { Spacer(modifier = Modifier.height(2.dp)) }
                items(
                    items = visibleTasks,
                    // key 使用任务主键：任务增删或顺序变化时，
                    // Compose 能复用正确的列表项并保持滚动位置稳定
                    key = { it.id }
                ) { task ->
                    TaskItem(
                        task = task,
                        isSelectionMode = isSelectionMode,
                        isSelected = task.id in selectedIds,
                        // 删除前先记录待确认任务，弹出确认弹窗后再真正删除
                        onDelete = { pendingDeleteTask = task },
                        // 取消：交给 ViewModel 通知前台服务中断下载协程
                        onCancel = { viewModel.cancelTask(task.id) },
                        // 重试：把失败/取消的任务重新排入下载队列
                        onRetry = { viewModel.retryTask(task.id) },
                        // 长按进入多选模式并选中当前项：
                        // 这是移动端"批量选择"的通用手势，比先点顶部按钮再逐项勾选更顺手
                        onLongClick = {
                            if (!isSelectionMode) {
                                isSelectionMode = true
                                selectedIds = setOf(task.id)
                            }
                        },
                        onClick = {
                            if (isSelectionMode) {
                                // 多选模式下点击 = 切换选中
                                toggleSelection(task.id)
                            } else if (task.status == TaskStatus.COMPLETED) {
                                // 普通模式下仅已完成任务可打开详情：
                                // 进行中任务没有可播放的文件，失败任务也没有可用操作
                                selectedCompletedTask = task
                            }
                        }
                    )
                }
                item { Spacer(modifier = Modifier.height(4.dp)) }
            }
        }

        // 底部批量操作栏（多选模式下始终显示，未选中时提示用户选择）
        // 用 AnimatedVisibility + 垂直滑动动画：从底部滑入符合"操作栏来自屏幕下方"的直觉，
        // 也让模式切换有明确的视觉反馈
        AnimatedVisibility(
            visible = isSelectionMode,
            enter = slideInVertically(initialOffsetY = { it }),
            exit = slideOutVertically(targetOffsetY = { it })
        ) {
            BatchActionBar(
                // 传入真实任务对象而非仅 id：批量栏需要按状态判断哪些操作可用
                selectedTasks = tasks.filter { it.id in selectedIds },
                onBatchRetry = {
                    // 批量重试后立即退出多选：操作已完成，继续停留在多选模式会让用户困惑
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
    // 用 ?.let 作为"条件渲染"：只有选中了任务（非 null）时才构建弹窗，
    // 弹窗关闭时把状态置回 null 即自动销毁，无需额外的可见性标记
    selectedCompletedTask?.let { task ->
        CompletedTaskDialog(
            task = task,
            onDismiss = { selectedCompletedTask = null },
            // 裁剪确认后提交给 ViewModel，由前台服务在后台执行实际裁剪
            // 这里只负责"发指令 + 关弹窗"：裁剪属于耗时 IO + FFmpeg 处理，
            // 必须放到服务里执行，UI 层同步等待会直接造成界面卡死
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
            // 传入全局"删除文件"开关，弹窗内部再结合任务状态判断是否真的会删文件
            deleteFile = deleteFileOnRemove,
            onDismiss = { pendingDeleteTask = null },
            onConfirm = {
                // 真正执行删除：文件删除与记录删除的顺序由 ViewModel 保证（先文件后记录）
                viewModel.deleteTask(task.id)
                pendingDeleteTask = null
            }
        )
    }

    // 批量删除二次确认弹窗：统计选中项数量并提示文件删除影响范围
    if (showBatchDeleteConfirm) {
        // 用当前最新任务列表重新解析选中项，避免批量栏传参滞后导致统计数字过期
        val selectedTasks = tasks.filter { it.id in selectedIds }
        // 仅已完成任务才有实体文件，其余状态删除不会影响磁盘
        val completedCount = selectedTasks.count { it.status == TaskStatus.COMPLETED }
        AlertDialog(
            onDismissRequest = { showBatchDeleteConfirm = false },
            title = { Text("删除 ${selectedTasks.size} 个任务？") },
            text = {
                // 文案分支精确反映后果：这是用户做出"确认删除"决策的唯一依据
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
                        // 删除后选中项已不存在，退出多选避免残留无效选中
                        exitSelectionMode()
                    },
                    // 破坏性操作用 error 色：从视觉上与普通确认按钮区分，降低误点概率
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
        // 注意进行中（DOWNLOADING/PENDING）任务不在范围内：
        // 清空列表只做"清理历史"，不能打断用户正在进行的下载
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
                    // 无任务可清时给出明确说明，而不是弹出一个空泛的确认框
                    Text(
                        text = if (clearableTasks.isEmpty()) {
                            "当前没有已完成、失败或取消的任务可以清空。"
                        } else {
                            "将移除 ${clearableTasks.size} 个已完成、失败或取消的任务记录，正在下载的任务不受影响。"
                        },
                        style = MaterialTheme.typography.bodyMedium
                    )
                    // 文件会被删除的风险提示单独成段并用 error 色，
                    // 与"仅删记录"的低风险情况形成明显视觉区分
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
                    // 没有可清空的任务时禁用按钮：避免用户点击后毫无反馈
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
            // 传入当前选中任务，弹窗内部会再过滤出已完成的部分（其余状态无法改名）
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
 *
 * 三种文案对应三种后果，覆盖用户可能遇到的全部删除场景：
 * 1. 已完成 + 开关开启 → 文件与记录一起删除（最高风险，用 error 色强提示）；
 * 2. 已完成 + 开关关闭 → 仅删记录，文件保留；
 * 3. 未完成（进行中/失败/取消）→ 删除任务同时会终止下载，但磁盘上本就没有成品文件。
 *
 * 文案必须精确：删除是不可逆操作，用户需要看到"具体会发生什么"才能做出正确判断，
 * 模糊的"确定删除吗"会让用户在不了解后果的情况下误删。
 *
 * @param task 待删除任务（用于展示名称与判断状态）
 * @param deleteFile 全局「删除任务时删除文件」开关当前值
 * @param onDismiss 取消删除的回调
 * @param onConfirm 确认删除的回调
 */
@Composable
private fun DeleteTaskConfirmDialog(
    task: DownloadTask,
    deleteFile: Boolean,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    // 只有已完成任务才真正持有磁盘文件
    // 两个条件必须同时满足：全局开关开启 且 任务状态为已完成，
    // 否则不存在"删文件"这回事，文案也不应恐吓用户
    val willDeleteFile = deleteFile && task.status == TaskStatus.COMPLETED

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("删除任务？") },
        text = {
            Column {
                // 展示待删除文件名，帮助用户确认删除对象是否正确
                // 限制两行并省略：极长文件名会撑高弹窗、把按钮挤出可视区域
                Text(
                    text = task.displayName,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(8.dp))
                // 后果说明：按优先级从高风险到低风险依次判断
                Text(
                    text = if (willDeleteFile) {
                        "该视频文件将从磁盘彻底删除，无法恢复。"
                    } else if (task.status == TaskStatus.COMPLETED) {
                        "将仅移除列表记录，磁盘上的视频文件会保留。"
                    } else {
                        "将移除该任务并终止正在进行的下载。"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    // 会删文件时才使用 error 色；其余情况用次要文字色，避免过度警示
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
 *
 * 信息层级设计（从上到下逐级降低重要性）：
 * 1. 标题：文件名（用户最关心"我在看哪个视频"）；
 * 2. 技术信息行：分辨率 / 时长 / 文件大小（用 · 分隔，一屏读完）；
 * 3. 存储路径：供用户定位文件位置（次要信息，用最浅的 outline 色）；
 * 4. 裁剪区间提示：仅在有裁剪历史时出现，用主色突出"这是被处理过的文件"；
 * 5. 操作按钮区：四个动作按"消费内容（播放/目录）→ 修改内容（重命名/裁剪）"分组。
 *
 * 按钮放在 text 正文槽位而不是 confirmButton 的原因：
 * Material3 的 AlertDialog 会把 confirmButton/dismissButton 挤在同一行右侧，
 * 四个带图标 + 文字的按钮根本放不下，会被裁剪或换行错乱；
 * 放进正文并用 Row + weight(1f) 等宽两行排布，窄屏下也能完整显示。
 *
 * @param task 目标已完成任务
 * @param onDismiss 关闭详情弹窗的回调
 * @param onTrim 保留区间（裁剪）确认回调，参数为起止秒数（结束 0 表示到结尾）
 * @param onCutOut 删除区间（剪辑）确认回调，参数为要删除的起止秒数
 * @param onRename 重命名确认回调，参数为新主文件名（不含扩展名）
 */
@Composable
private fun CompletedTaskDialog(
    task: DownloadTask,
    onDismiss: () -> Unit,
    onTrim: (startSeconds: Int, endSeconds: Int) -> Unit,
    onCutOut: (cutStartSeconds: Int, cutEndSeconds: Int) -> Unit,
    onRename: (newName: String) -> Unit
) {
    // 取当前上下文的 Context：播放与打开目录都要通过 Intent 启动外部应用
    val context = LocalContext.current
    // 控制裁剪配置弹窗的显示
    // 采用"详情弹窗 → 二级弹窗"的嵌套方式，而非替换详情：
    // 这样用户取消裁剪后仍停留在详情页，无需重新点击任务卡片
    var showTrimDialog by remember { mutableStateOf(false) }
    // 控制重命名输入弹窗的显示
    var showRenameDialog by remember { mutableStateOf(false) }

    // 显示文件存储路径
    // 按优先级回退，尽可能展示"用户能真正定位到文件"的路径：
    // 1. savedPath 是 content:// URI（SAF 实际文档地址）→ 直接展示；
    // 2. savedPath 是绝对路径（DIRECT 模式的成品路径）→ 直接展示；
    // 3. savedPath 为空但 saveMode=1 → 只能展示 SAF 树 URI（用户至少知道授权目录）；
    // 4. 都没有 → 用"目录 + 文件名"拼出预期位置，便于用户手动查找
    val displayPath = when {
        task.savedPath.startsWith("content://") -> task.savedPath
        task.savedPath.isNotEmpty() -> task.savedPath
        task.saveMode == 1 -> task.outputDir  // SAF 模式：显示 tree URI
        else -> "${task.outputDir}/${task.displayName}"
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            // 标题限制两行：文件名过长时省略，避免标题区占满整个弹窗
            Text(
                text = task.displayName,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        },
        text = {
            Column {
                // 文件信息
                // 用可变列表逐项收集，只在有值时加入：
                // 避免出现"分辨率:  · 时长:  · 大小:" 这种空值占位的尴尬展示
                val infoParts = mutableListOf<String>()
                if (task.resolutionText.isNotEmpty()) infoParts.add(task.resolutionText)
                if (task.durationText.isNotEmpty()) infoParts.add(task.durationText)
                // 文件大小为 0 通常意味着信息尚未探测到，此时不展示
                if (task.fileSize > 0) infoParts.add(task.fileSizeText)
                if (infoParts.isNotEmpty()) {
                    // 用 · 连接成一行，节省纵向空间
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
                // 路径可能非常长（SAF URI 常含长 document id），
                // 限制 4 行并省略，保证弹窗高度可控、按钮始终可见
                Text(
                    text = displayPath,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.outline,
                    maxLines = 4,
                    overflow = TextOverflow.Ellipsis
                )

                // 已应用的裁剪配置提示
                // 该字段非 0 说明这个文件是裁剪产物或带裁剪历史：
                // 用户再次进入裁剪弹窗时，输入框会以这些值为初始值（便于二次微调）
                if (task.trimStartSeconds > 0 || task.trimEndSeconds > 0) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = "当前裁剪区间: " +
                            // 结束时间 > 0 表示"截取区间"，否则只记录了"裁掉开头 N 秒"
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
                            // 播放跳转后立即关闭详情弹窗，避免用户返回应用时还看到旧弹窗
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
                        // 只打开二级弹窗，不关闭详情：用户取消后仍停留在详情页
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
            // 唯一的常规出口：关闭详情弹窗，不触发任何副作用操作
            TextButton(onClick = onDismiss) {
                Text("关闭")
            }
        },
        shape = RoundedCornerShape(16.dp)
    )

    // 裁剪参数配置弹窗
    // 先关自身再回调：保证弹窗层级不会叠加（详情 → 裁剪 → 结果提示），
    // 也避免裁剪成功后详情弹窗还展示着旧的时长/大小信息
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
 *
 * 与 TextButton 的选择理由：
 * - TextButton 无边框，两个并排时视觉上像"两段文字"而非两个可点按钮；
 * - OutlinedButton 有明确边界，等宽排布时形成规整的按钮矩阵，点击热区一目了然；
 * - contentPadding 统一压到 8dp：弹窗宽度有限，默认内边距会让"重命名"等较长文字被截断。
 *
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
        // 图标固定 18dp：比默认图标略小，为文字留出更多横向空间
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
 *
 * 为什么不让用户编辑扩展名：
 * 扩展名决定了系统与播放器如何解析文件。用户若误把 .mp4 改成 .txt 或直接删掉后缀，
 * 文件内容其实没变，但系统不再认为它是视频，播放器与文件管理器都会"打不开"。
 * 因此这里把扩展名拆出来作为固定后缀展示，只允许改主名。
 *
 * @param task 目标已完成任务
 * @param onDismiss 取消重命名的回调
 * @param onConfirm 确认重命名的回调，参数为新主文件名（不含扩展名）
 */
@Composable
private fun RenameTaskDialog(
    task: DownloadTask,
    onDismiss: () -> Unit,
    onConfirm: (newName: String) -> Unit
) {
    // 原文件名与扩展名拆分：.mp4 / .mkv 等后缀不参与编辑
    // outputName 为空时回退到 displayName：部分早期任务可能只记录了展示名
    val originalName = task.outputName.ifEmpty { task.displayName }
    // 用 lastIndexOf('.') 而非 indexOf：文件名本身可能含点（如 "第1.5集"），
    // 只有最后一段才是扩展名。dotIndex > 0 排除 ".hidden" 这种"整名都是后缀"的情况
    val dotIndex = originalName.lastIndexOf('.')
    val extension = if (dotIndex > 0) originalName.substring(dotIndex) else ""
    val baseName = if (dotIndex > 0) originalName.substring(0, dotIndex) else originalName

    // 用户输入的主文件名，初始值取当前名称
    var inputText by remember { mutableStateOf(baseName) }
    // 提交前统一 trim：避免用户手滑带上首尾空格，生成含空格的文件名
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
                        // 120 字符是留有余量的保守值：多数文件系统的单名上限为 255 字节，
                        // 但中文等多字节字符会按字节计，取 120 个字符可基本避免超限
                        inputText = value.take(120)
                    },
                    label = { Text("文件名") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    // 空文件名直接标红，用户输入时即时反馈，而不是等点了确定才报错
                    isError = isEmpty,
                    shape = RoundedCornerShape(12.dp),
                    // 扩展名固定展示在输入框右侧，明确告知用户后缀不会被修改
                    // 无扩展名的文件（极少见）则不展示，避免出现空的 suffix 区域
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
                // 提前告知"非法字符会被替换、重名会自动追加序号"，
                // 避免用户改完名后发现磁盘上的实际文件名与自己输入的不完全一致而困惑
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
                // 双条件校验：空名无意义，未改动则无需执行磁盘重命名（徒增一次 IO 与失败风险）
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
 *
 * 为什么需要"预览"：
 * 批量操作一旦提交就作用于多个文件，普通用户很难在脑中推演替换结果。
 * 因此这里用"第一个已完成任务"作为样本，实时展示「原名 → 新名」的映射，
 * 用户看到样例符合预期后再点确定，能有效避免整批文件名被改坏。
 *
 * 正则模式的价值：
 * 下载站的文件名常带 "[1080p]""【第01集】"等冗余标记，
 * 用正则可以一次性批量清理这些结构化的垃圾字符，比逐个关键字替换高效得多。
 *
 * @param selectedTasks 当前选中的任务（内部会过滤出已完成部分）
 * @param onDismiss 取消的回调
 * @param onConfirmReplace 关键字替换确认回调（查找、替换、是否正则）
 * @param onConfirmSequential 统一重命名确认回调（前缀）
 */
@Composable
private fun BatchRenameDialog(
    selectedTasks: List<DownloadTask>,
    onDismiss: () -> Unit,
    onConfirmReplace: (findText: String, replaceText: String, useRegex: Boolean) -> Unit,
    onConfirmSequential: (prefix: String) -> Unit
) {
    // 只有已完成的任务才能改名，弹窗内所有统计与预览均以它们为范围
    // 进行中任务的文件还在临时目录、失败任务没有成品，改名对它们既无意义也可能破坏下载流程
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
    // 用 runCatching 包裹构造过程：Regex 对非法模式会抛异常，
    // 在输入过程中用户必然会出现"半个括号"等中间状态，必须能容错
    val regexInvalid = useRegex && findText.isNotEmpty() &&
        runCatching { Regex(findText) }.isFailure

    // 关键字替换预览：用第一个已完成任务演示替换效果，让用户提交前能确认结果
    // 复用 TaskFileOps.replaceInBaseName：与真正执行时的算法完全一致，
    // 保证预览所见即最终所得，不会出现"预览对了实际错了"的偏差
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
    // 序号从 1 开始，与后端批量重命名的编号规则保持一致
    val sequentialPreview = if (firstTask != null && prefixText.isNotBlank()) {
        "${prefixText.trim()}1"
    } else null

    // 确认按钮可用性：两种模式各自校验
    // 统一重命名只需前缀非空；关键字替换则要求查找内容非空且正则合法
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
                // 同时展示"选中总数"与"实际生效数"，让用户明白有部分选中项（未完成）会被跳过
                Text(
                    text = "已选中 ${selectedTasks.size} 个任务，其中 ${completedTasks.size} 个已完成任务将被重命名。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(12.dp))

                // 模式切换：关键字替换 / 统一重命名
                // 两个 ModeChip 互斥，weight(1f) 保证等宽，点击即切换当前输入表单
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
                    // 查找关键字：开启正则后按正则解释，非法时标红并禁用提交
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
                    // 替换内容：允许为空，空即"删除该关键字"，这是清理冗余标记的常用用法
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
                    // 默认关闭：正则对普通用户门槛较高，误用反而可能改坏文件名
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
                    // replacePreview 为空字符串时展示"（空）"，直观表达"该关键字被完全删除"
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
                    // 前缀输入：用 sanitizeBaseName 校验"是否只剩非法字符"，
                    // 因为后端会清洗非法字符，若清洗后为空则新文件名只剩序号，明显不符合用户预期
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
                    // 统一重命名预览：展示第一个文件的最终名字（前缀 + 序号 1）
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
                // 通用说明：无论哪种模式，最终落盘的文件名都会经过清洗与去重，
                // 提前告知可减少"我输入的和实际文件名不一样"的疑惑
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
                    // 按当前模式分发到不同回调：
                    // 统一重命名额外 trim 前缀，避免"第1集 "这类带尾空格的名字
                    if (sequentialMode) {
                        onConfirmSequential(prefixText.trim())
                    } else {
                        // 查找与替换内容保持原样：正则中空格是有语义的，不能随意 trim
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
 *
 * 两种模式的实现差异（与后台服务配合）：
 * - 保留区间：只需一次转码，从起始关键帧开始输出到结束点，实现简单、耗时短；
 * - 删除区间：需要把前后两段分别处理再拼接，若直接二次编码会损失画质，
 *   因此后端采用"首段完整转码 + 后段从关键帧续接"的方式，尽量减少重复编码。
 *
 * 为什么提供"快捷裁剪开头"：
 * 视频下载后最典型的处理诉求就是"片头太长想跳过"，
 * 5/10/30/60 秒四档按钮把最高频的操作从"手动算秒数"简化为"一次点击"。
 *
 * @param task 目标已完成任务（提供已有裁剪值与总时长）
 * @param onDismiss 取消的回调
 * @param onConfirm 保留区间（裁剪）确认回调
 * @param onCutOutConfirm 删除区间（剪辑）确认回调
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
    // 用已有裁剪值做初值：用户对同一文件二次微调时不必重新输入，
    // 也便于用户看清"上一次到底裁了多少"
    var startText by remember { mutableStateOf(if (task.trimStartSeconds > 0) task.trimStartSeconds.toString() else "") }
    // 结束秒数输入（空表示到结尾）
    var endText by remember { mutableStateOf(if (task.trimEndSeconds > 0) task.trimEndSeconds.toString() else "") }

    // 解析输入并做基础校验
    // toIntOrNull() ?: 0 的容错策略：空串或非法输入一律视为 0，
    // 配合下面的 noChange / endInvalid 判断，非法输入不会进入执行路径
    val startSeconds = startText.trim().toIntOrNull() ?: 0
    val endSeconds = endText.trim().toIntOrNull() ?: 0
    // 结束时间若填写则必须大于起始时间（两种模式都要求区间非空）
    // endSeconds <= 0 也判为非法：0 秒终点等于"空区间"，执行后得不到有效视频
    val endInvalid = endText.trim().isNotEmpty() && (endSeconds <= 0 || endSeconds <= startSeconds)
    // 起止都为空表示没有任何操作
    val noChange = startText.trim().isEmpty() && endText.trim().isEmpty()
    // 视频总时长（秒），用于提示有效取值范围
    // duration 是毫秒，向下取整为秒：提示值偏保守，不会给出超过实际时长的建议值
    val durationSec = task.duration.toInt()
    // 删除区间模式下必须显式给出结束时间，否则无法确定要删到哪里
    // 与"保留区间"不同：保留区间留空结束时间等价于"保留到结尾"，语义完整；
    // 而删除区间留空终点则是"从起点一直删到结尾"，虽然也可推断，
    // 但删除场景风险更高，强制用户显式确认终点更稳妥
    val cutOutMissingEnd = cutOutMode && endText.trim().isEmpty()

    AlertDialog(
        onDismissRequest = onDismiss,
        // 标题随模式切换：让用户始终清楚当前在做"裁剪"还是"剪辑"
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

                // 模式说明：用自然语言解释当前模式的行为，
                // 避免用户把"保留"与"删除"的区间语义弄反（这是最容易出错的地方）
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
                        // filter + take(6) 双重限制：既过滤掉粘贴进来的非数字字符，
                        // 又限制上限 999999 秒（约 277 小时），足够覆盖任何视频长度
                        startText = value.filter { it.isDigit() }.take(6)
                    },
                    // 标签随模式变化：明确这个输入在"删除区间"模式下是删除起点
                    label = { Text(if (cutOutMode) "删除起点（秒）" else "起始时间（秒）") },
                    placeholder = { Text("0") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    // 指定数字键盘：减少用户切换到数字的步骤，也天然阻止字母输入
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
                            // 保留区间模式明确说明"留空表示到结尾"，降低用户的理解成本
                            if (cutOutMode) "删除终点（秒）" else "结束时间（秒，留空表示到结尾）"
                        )
                    },
                    // 占位符提示最大可用值：时长已探测到时给出具体数字，否则退回"留空"
                    placeholder = { Text(if (durationSec > 0) "最大 $durationSec" else "留空") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    // 任一校验失败即标红，让错误位置一目了然
                    isError = endInvalid || cutOutMissingEnd,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    shape = RoundedCornerShape(12.dp)
                )

                // 校验提示
                // 两个错误互斥展示（if/else if），避免同时堆叠两条红色提示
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
                // 仅在保留区间模式下展示：删除区间模式的语义是"挖掉中间一段"，
                // 起点为 0 时等于"从开头删到 N 秒"，此时快捷按钮同样有意义但易混淆，故不提供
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
                                // 一键填入起始秒数并清空终点，语义为"裁掉开头 N 秒，保留剩余全部"
                                startText = seconds.toString()
                                endText = ""
                            }) {
                                Text("${seconds}s")
                            }
                        }
                    }
                }

                // 结果预览：按当前模式给出明确的执行结果说明
                // 仅在输入有效时展示，避免预览区出现"将保留 -5s - 0s"这类无意义文本
                if (!noChange && !endInvalid && !cutOutMissingEnd) {
                    Spacer(modifier = Modifier.height(8.dp))
                    val preview = if (cutOutMode) {
                        // 删除区间：说明最终保留的两段内容
                        // 终点超过视频总时长时按「删到结尾」处理，避免预览里出现倒挂的时间区间
                        val clampedEnd = if (durationSec > 0 && endSeconds > durationSec) durationSec else endSeconds
                        // 前段：起点为 0 时说明"没有前段"，避免展示 "0s-0s" 这种零长度区间
                        val headRange = if (startSeconds > 0) "0s-${startSeconds}s" else "无前段"
                        // 后段是否存在：时长未知（<=0）时保守地认为"有后段"，用"结尾"表述
                        val hasTail = durationSec <= 0 || clampedEnd < durationSec
                        val tailRange = if (!hasTail) "无后段" else "${clampedEnd}s-${if (durationSec > 0) "${durationSec}s" else "结尾"}"
                        // 区间覆盖全片是极端情况（删完等于把视频删空），必须单独提示
                        val keepText = if (headRange == "无前段" && tailRange == "无后段") {
                            "该区间覆盖全片"
                        } else {
                            "最终视频 = $headRange + $tailRange"
                        }
                        "将删除 ${startSeconds}s-${clampedEnd}s，$keepText"
                    } else if (endSeconds > 0) {
                        // 保留区间且填了终点：给出区间与总秒数，便于用户核对时长
                        "将保留 ${startSeconds}s - ${endSeconds}s（共 ${endSeconds - startSeconds} 秒）"
                    } else {
                        // 保留区间且未填终点：等价于"裁掉开头"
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
                        // 保留区间模式：终点 0 作为"到结尾"的哨兵值传给后台
                        onConfirm(startSeconds, if (endSeconds > 0) endSeconds else 0)
                    }
                },
                // 三个条件全部通过才允许提交：有实际改动、终点合法、删除模式已填终点
                enabled = !noChange && !endInvalid && !cutOutMissingEnd
            ) {
                // 按钮文字随模式变化，与标题保持一致的语义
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
        // 用实心 vs 描边的差异表达"当前生效的是哪个模式"，
        // 比单纯改变文字颜色更容易在弹窗的小尺寸下被一眼识别
        androidx.compose.material3.Button(
            onClick = onClick,
            modifier = modifier,
            shape = RoundedCornerShape(12.dp),
            // 仅设垂直内边距：横向由 weight 控制，避免按钮内容过宽导致换行
            contentPadding = androidx.compose.foundation.layout.PaddingValues(vertical = 8.dp)
        ) {
            // maxLines = 1：模式名较长时（如"关键字替换"）保持单行，保证两个按钮高度一致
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

/**
 * 外部跳转相关日志的 TAG
 * 播放与打开目录涉及跨应用调用，失败原因往往不在本应用内，
 * 保留完整日志便于用户在反馈问题时定位（如"某播放器不支持该 URI"）
 */
private const val TAG = "TaskAction"

/**
 * 打开视频文件（交给外部应用播放）
 *
 * 设计要点：
 * - 使用 ACTION_VIEW + setDataAndType：让系统按 MIME 类型挑选可处理的应用，
 *   而不是硬编码某个播放器包名（用户设备上未必装有特定播放器）；
 * - FLAG_GRANT_READ_URI_PERMISSION 必不可少：FileProvider 生成的 content:// URI
 *   默认不授予其他应用读取权限，不加这个 flag 播放器会直接报"无法读取"；
 * - FLAG_ACTIVITY_NEW_TASK：从非 Activity 上下文（如弹窗内的 Application context）启动时必须加，
 *   否则会抛 AndroidRuntimeException；
 * - MIME 类型按扩展名区分：.mp4 精确匹配 video/mp4，其余统一用 video 通配类型，
 *   避免把 .ts 这类容器错误标为 mp4 导致播放器解析失败。
 *
 * @param context 用于启动外部应用的上下文
 * @param task 目标已完成任务
 */
private fun openVideoFile(context: android.content.Context, task: DownloadTask) {
    try {
        // 解析出可被外部应用读取的 URI；解析失败时内部已给出提示
        val uri = resolveFileUri(context, task)
        if (uri == null) {
            android.util.Log.w(TAG, "播放失败: 无法解析文件URI, savedPath=${task.savedPath}, outputDir=${task.outputDir}")
            return
        }
        // 精确 MIME：mp4 用标准类型，其余（ts/mkv 等）交给 video/* 让系统匹配
        val mimeType = if (task.displayName.endsWith(".mp4", ignoreCase = true)) "video/mp4" else "video/*"
        android.util.Log.i(TAG, "播放视频: uri=$uri, mimeType=$mimeType")
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, mimeType)
            // NEW_TASK 保证在非 Activity 上下文也能启动；GRANT_READ 授予读取权限
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION
        }
        context.startActivity(intent)
        android.util.Log.i(TAG, "播放 Intent 已发送")
    } catch (e: Exception) {
        // 常见失败：设备上没有任何应用能处理该 MIME 类型（ActivityNotFoundException）
        android.util.Log.e(TAG, "播放失败: ${e.javaClass.simpleName}: ${e.message}", e)
        android.widget.Toast.makeText(context, "无法打开文件: ${e.message}", android.widget.Toast.LENGTH_SHORT).show()
    }
}

/**
 * 打开文件所在目录（交给外部文件管理器）
 *
 * 实现策略（三级降级）：
 * 1. 优先尝试 "resource/folder" 类型：这是文件管理器社区约定俗成的"打开目录"协议，
 *    MT 管理器、质感文件等主流工具都支持；
 * 2. 统计支持该协议的应用数量：只有 1 个则直接启动（省去用户一次选择），
 *    多个则弹系统选择器让用户自己挑；
 * 3. 一个都没有（或都不支持 folder 类型）时，降级为通用通配类型的打开，
 *    交给系统选择器兜底——虽然不能精确跳到目录，至少让用户能打开文件所在位置附近。
 *
 * 为什么需要维护包名白名单：
 * queryIntentActivities 在 Android 11+ 受包可见性限制，
 * 但这里只是"判断某个已知包是否在可解析列表中"，属于本地列表过滤，
 * 不需要在 manifest 声明 queries 也能工作。
 *
 * @param context 用于启动外部应用的上下文
 * @param task 目标已完成任务
 */
private fun openFileDirectory(context: android.content.Context, task: DownloadTask) {
    // 先解析文件 URI：拿不到 URI 就无法定位目录，直接返回
    val fileUri = resolveFileUri(context, task)
    android.util.Log.i(TAG, "打开目录: savedPath=${task.savedPath}, outputDir=${task.outputDir}, resolved=$fileUri")
    try {
        if (fileUri == null) return

        // 常见文件管理器包名列表
        // 覆盖国内外主流文件管理器，按"用户常用程度"排序（MT 管理器在玩机用户中普及度高）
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

        // "resource/folder" 是文件管理器普遍支持的目录打开协议
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(fileUri, "resource/folder")
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION
        }

        // 找出已安装的文件管理器：用系统解析结果过滤白名单，得到"真实可用"的子集
        val pm = context.packageManager
        val resolvers = pm.queryIntentActivities(intent, 0)
            .map { it.activityInfo.packageName }
        val installed = fileManagerPackages.filter { it in resolvers }
        android.util.Log.d(TAG, "已安装的文件管理器: $installed")

        if (installed.size == 1) {
            // 只有一个，直接启动：显式指定包名，避免系统再弹一次选择器
            intent.setPackage(installed.first())
            context.startActivity(intent)
        } else if (installed.size > 1) {
            // 多个，弹出选择器：让用户自行决定用哪个管理器打开
            context.startActivity(Intent.createChooser(intent, "打开目录"))
        } else {
            // 没有匹配的文件管理器，尝试用文件 URI 直接打开
            // 降级为 */* 通用类型：不保证能定位到目录，但至少不中断用户操作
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
 *
 * 为什么需要多级回退：
 * 文件位置在任务的生命周期内会发生变化——
 * - 转码完成后成品从缓存目录搬到最终目录，旧 savedPath 可能失效；
 * - SAF 授权可能被用户在系统设置中撤销，导致原 URI 无法访问；
 * - 用户可能手动移动/重命名了文件。
 * 单一路径查找在真实使用中失败率不低，因此这里按"最可能 → 最不可能"的顺序逐级尝试，
 * 尽最大努力让"播放/打开目录"这两个基础操作可用。
 *
 * @param context 用于查询 SAF 与构造 FileProvider URI
 * @param task 目标已完成任务
 * @return 可访问的文件 URI；全部回退失败时返回 null（并已向用户提示"文件不存在"）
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
        // 按 ext 顺序先找 .mp4（转码成品）再找 .ts（原始分片合并结果），优先给用户可播放的 mp4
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
        // 先 mp4 后 ts 的顺序理由：mp4 是转码后的最终成品，用户期望播放的就是它；
        // ts 只是转码失败时的降级产物，放在后面避免"有 mp4 却打开了 ts"
        for (ext in listOf(".mp4", ".ts")) {
            val file = File(outputDir, "${task.outputName}$ext")
            if (file.exists()) {
                android.util.Log.d(TAG, "物理路径: ${file.absolutePath}")
                return fileToUri(context, file, "outputDir")
            }
        }
        // 2. savedPath 绝对路径回退
        // 用于用户手动改过输出目录、或任务记录与磁盘实际位置不一致的场景
        if (savedPath.startsWith("/")) {
            val file = File(savedPath)
            if (file.exists()) {
                android.util.Log.d(TAG, "savedPath 回退: ${file.absolutePath}")
                return fileToUri(context, file, "savedPath")
            }
        }
    }

    // 所有分支均未命中：文件确实不在了（可能被清理软件删除、或被用户手动移走）
    android.util.Log.w(TAG, "文件不存在: saveMode=${task.saveMode}, savedPath=$savedPath, outputDir=$outputDir, outputName=${task.outputName}")
    android.widget.Toast.makeText(context, "文件不存在", android.widget.Toast.LENGTH_SHORT).show()
    return null
}

/**
 * 将本地 File 转换为可对外共享的 URI
 *
 * 优先走 FileProvider：
 * - Android 7.0（N）起禁止直接暴露 file:// URI（FileUriExposedException），
 *   必须通过 FileProvider 生成 content:// URI 才能交给其他应用；
 * - FileProvider 的 authority 统一为 "${packageName}.fileprovider"，
 *   与 AndroidManifest 中的 provider 声明保持一致；
 * - 极少数情况下 FileProvider 会失败（如文件不在配置的 path 覆盖范围内），
 *   此时降级为 file:// URI：虽然在 Android 7+ 上大概率仍会被拒绝，
 *   但至少能兼容极老的设备或本应用内部使用，好过直接抛异常中断流程。
 *
 * @param context 用于解析 FileProvider
 * @param file 待共享的本地文件
 * @param source 调用来源标记（仅用于日志，便于排查是哪条回退路径生效）
 * @return 可用于 Intent 的 URI
 */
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
 *
 * 背景：SAF 模式下 savedPath 保存的是 content:// URI，但该 URI 可能因以下原因失效：
 * - 应用重装/数据恢复后，持久化权限丢失；
 * - 用户在系统设置中撤销了目录授权；
 * - 任务记录是从备份导入的，其中的 URI 属于旧安装实例。
 * 此时不能直接放弃，而应"按名字去可能的位置找一遍"——文件大概率还在，
 * 只是缺少指向它的那条 URI。
 *
 * 搜索范围（两个来源合并去重）：
 * 1. 由 outputDir 反推出的 tree URI：把物理路径 /storage/emulated/0/Download
 *    换算成 content://.../tree/primary:Download，即使应用从未持久化过权限也可能命中；
 * 2. ContentResolver 中所有已持久化的读权限 URI：覆盖用户授权过的其他目录。
 *
 * @param context 用于查询 ContentResolver
 * @param outputDir 任务记录中的输出目录（可能是物理路径，也可能是 content:// URI）
 * @param fileName 目标文件名（不含扩展名）
 * @return 命中的文件 URI；未找到返回 null
 */
private fun searchFileInSafTree(context: android.content.Context, outputDir: String, fileName: String): android.net.Uri? {
    // 收集所有待搜索的 SAF 树 URI
    val treeUris = mutableListOf<android.net.Uri>()

    // 1. 从 outputDir 构造
    if (outputDir.startsWith("content://")) {
        // outputDir 本身就是 SAF URI，直接作为一棵树来搜索
        treeUris.add(android.net.Uri.parse(outputDir))
    } else {
        // outputDir 是物理路径，换算成 SAF tree URI
        val volumeInfo = extractVolumeAndPath(outputDir)
        if (volumeInfo != null) {
            val (volumeId, internalPath) = volumeInfo
            // 根目录（internalPath 为空）时 docId 只保留 volumeId，否则是 "volumeId:相对路径"
            val treeDocId = if (internalPath.isEmpty()) volumeId else "$volumeId:$internalPath"
            // 手动构造 tree URI（兼容性优于 DocumentsContract.buildTreeUri）
            // 原因：buildTreeUri 需要传入一个已存在的 document URI，
            // 而我们手里只有路径，手工拼接字符串更直接且在各版本行为一致
            val treeUri = android.net.Uri.parse("content://com.android.externalstorage.documents/tree/$treeDocId")
            treeUris.add(treeUri)
            android.util.Log.d(TAG, "SAF tree URI 构造: volumeId=$volumeId, internalPath=$internalPath, treeUri=$treeUri")
        }
    }

    // 2. 从持久化 URI 权限中收集
    // 只取有读权限的：搜索只需读，写权限与否不影响能否列出目录内容
    try {
        val persistedUris = context.contentResolver.persistedUriPermissions
            .filter { it.isReadPermission }
            .map { it.uri }
        treeUris.addAll(persistedUris)
        android.util.Log.d(TAG, "SAF 持久化 URI: ${persistedUris.size} 个")
    } catch (e: Exception) {
        // 某些定制 ROM 上访问 persistedUriPermissions 可能抛异常，失败不应中断主流程
        android.util.Log.w(TAG, "获取持久化 URI 失败: ${e.message}")
    }

    // 搜索每个树
    // distinct() 去重：outputDir 反推的 tree URI 可能与某个持久化 URI 完全相同，
    // 重复搜索同一棵树是纯浪费（每棵树都要走一次 ContentResolver 查询）
    for (treeUri in treeUris.distinct()) {
        val result = searchInTree(context, treeUri, fileName)
        if (result != null) return result
    }
    return null
}

/**
 * 在单个 SAF 树目录下按文件名查找文件
 *
 * 只扫描树的直接子项（不递归）：
 * 本应用的输出文件总是直接写在用户选择的目录下，不存在深层嵌套，
 * 递归搜索会显著增加耗时（每个子目录都要一次 query）却没有收益。
 *
 * @param context 用于查询 ContentResolver
 * @param treeUri 树根 URI
 * @param fileName 目标文件名（不含扩展名）
 * @return 匹配到的文档 URI；未匹配返回 null
 */
private fun searchInTree(context: android.content.Context, treeUri: android.net.Uri, fileName: String): android.net.Uri? {
    try {
        // 提取 tree document ID：从 URI path 中获取（兼容手动构造的 tree URI）
        // DocumentsContract.getDocumentId 只认标准的 document URI，
        // 对 tree URI 会抛 IllegalArgumentException，因此必须捕获后手工解析
        val treeDocId = try {
            android.provider.DocumentsContract.getDocumentId(treeUri)
        } catch (_: Exception) {
            // 手动构造的 tree URI，从 path 提取
            // path 形如 /tree/primary:Download，substringAfterLast("/tree/") 得到 primary:Download，
            // 再按 "/" 截断是为了容忍带子路径的写法
            treeUri.path?.substringAfterLast("/tree/")?.substringAfterLast("/")
                ?: treeUri.lastPathSegment
                ?: return null
        }
        // 构造"列出该目录子项"的 URI，这是 SAF 的标准查询方式
        val childrenUri = android.provider.DocumentsContract.buildChildDocumentsUriUsingTree(
            treeUri, treeDocId
        )
        android.util.Log.d(TAG, "SAF 搜索: treeUri=$treeUri, treeDocId=$treeDocId, 目标=$fileName")

        val resolver = context.contentResolver
        // 只查询必要的三列：documentId（构造结果 URI）、displayName（匹配文件名）、mimeType（跳过目录）
        // 少查列可以显著降低 IPC 数据量，目录项多时差别明显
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
                // 宽松匹配策略：以下任一命中即算找到
                // - 文件名完全一致（任务记录里的名字与实际写入名一致）
                // - 名字是 "fileName.mp4" / "fileName.ts"（保存时自动补了扩展名）
                // - 是 mp4 且包含去掉扩展名后的主名（容忍系统自动加 (1)、(2) 这类重名后缀）
                if (name == fileName || name == "$fileName.mp4" || name == "$fileName.ts" ||
                    (name.endsWith(".mp4") && name.contains(fileName.removeSuffix(".mp4")))
                ) {
                    val docId = cursor.getString(idIdx)
                    // 用 tree + docId 构造出可长期访问的文档 URI
                    val uri = android.provider.DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
                    android.util.Log.i(TAG, "SAF 搜索匹配: name=$name, uri=$uri")
                    return uri
                }
            }
        }
    } catch (e: Exception) {
        // 单棵树的失败（权限被撤销、provider 异常等）不应影响其他树的搜索
        android.util.Log.d(TAG, "SAF 搜索树失败 (${treeUri}): ${e.message}")
    }
    return null
}

/**
 * 从物理路径提取 SAF volumeId 和内部路径
 * /storage/emulated/0/Download → (primary, Download)
 * /storage/3A43-B30F/522 → (3A43-B30F, 522)
 *
 * 为什么需要这个转换：
 * SAF 的 docId 采用 "volumeId:相对路径" 的格式，其中主存储的 volumeId 是 "primary"
 * 而不是物理路径里的 "emulated/0"。不做这层映射，拼出来的 tree URI 无法被系统识别。
 *
 * @param path 物理文件系统路径
 * @return (volumeId, 卷内相对路径)；路径格式不符合预期时返回 null
 */
private fun extractVolumeAndPath(path: String): Pair<String, String>? {
    // 正则捕获两段：卷标识（不含斜杠）与卷内剩余路径（可空）
    val match = Regex("^/storage/([^/]+)/?(.*)").find(path) ?: return null
    // 主存储的特殊映射：/storage/emulated/0 在 SAF 中叫 primary
    val volumeId = if (match.groupValues[1] == "emulated/0") "primary" else match.groupValues[1]
    val internalPath = match.groupValues[2]
    return Pair(volumeId, internalPath)
}

/**
 * 底部批量操作栏
 *
 * 交互设计：
 * - 只在存在选中项时出现（由调用方控制可见性），避免常驻占用列表空间；
 * - 三个操作按钮各自有独立的可用性判定，不可用的按钮置灰而非隐藏，
 *   保持布局稳定（隐藏会导致按钮位置跳动，用户容易误触）；
 * - 破坏性操作（批量删除）用错误色区分，其余用默认色，
 *   通过颜色预先提示风险等级。
 *
 * @param selectedTasks 当前被选中的任务列表（用于计算各按钮可用性）
 * @param onBatchRetry 批量重试回调
 * @param onBatchRename 批量重命名回调
 * @param onBatchDelete 批量删除回调
 */
@Composable
private fun BatchActionBar(
    selectedTasks: List<DownloadTask>,
    onBatchRetry: () -> Unit,
    onBatchRename: () -> Unit,
    onBatchDelete: () -> Unit
) {
    // 判断是否所有选中任务都是可重试状态
    // 必须 all 而非 any：只要有一个任务正在下载/已完成，批量重试就没有意义
    // （正在下载的不能重试，已完成的重试会覆盖成品）
    val canRetry = selectedTasks.isNotEmpty() && selectedTasks.all {
        it.status in setOf(TaskStatus.FAILED, TaskStatus.CANCELLED, TaskStatus.PENDING)
    }
    // 批量重命名只作用于已完成任务（只有它们才有实体文件可以改名）
    // 这里用 any 而非 all：混合选中时仍允许对其中已完成的部分改名，
    // 具体过滤逻辑由回调内部处理（只改已完成项）
    val canRename = selectedTasks.any { it.status == TaskStatus.COMPLETED }
    val hasSelection = selectedTasks.isNotEmpty()

    Surface(
        modifier = Modifier.fillMaxWidth(),
        // tonalElevation 让操作栏与列表在视觉上分层，暗示它"悬浮"于列表之上
        tonalElevation = 3.dp
    ) {
        // 采用上下两行布局：上行展示选中数量，下行放操作按钮
        // 这样三个按钮在窄屏上也能完整显示，不会因为文字过长被挤出可视区域
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp)
        ) {
            // 选中数量提示：让用户在长列表滚动后仍能确认"到底选了多少个"
            // 未选中时给出引导文案而非空字符串，避免操作栏出现空白行
            Text(
                text = if (hasSelection) "已选 ${selectedTasks.size} 项" else "请选择任务",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                // 右对齐：按钮靠右侧排布，符合"操作区在角落"的常见手势习惯
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically
            ) {
                // 批量开始按钮：整体隐藏而非置灰
                // 原因：可重试场景较少出现，常驻一个灰色按钮会长期占据横向空间，
                // 挤压后两个按钮的宽度（尤其在窄屏上）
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
                // enabled = canRename：不可用时置灰保留位置，避免按钮左右跳动引发误触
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

                // 批量删除：图标与文字都用 error 色，通过颜色提前传达"破坏性操作"的信号
                // enabled = hasSelection：没有选中项时禁用，防止空操作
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
 *
 * 设计意图：在标题栏这类空间紧张的位置，用"彩色圆点 + 数字"代替"文字标签 + 数字"，
 * 颜色语义与列表项的状态色保持一致，用户无需阅读文字即可凭颜色快速判断各状态的数量。
 *
 * 显示规则：
 * - 数量为 0 的分组直接不渲染，避免出现"0 0 0"这种噪音；
 * - 三组之间固定 8dp 间距，保持节奏一致。
 *
 * @param tasks 需要统计的任务列表（通常是过滤后的当前可见列表）
 */
@Composable
private fun CompactStats(tasks: List<DownloadTask>) {
    // 分别统计三种关键状态：进行中、已完成、失败
    // 这里只统计这三类，其余状态（等待/已取消）不展示，避免统计区过长
    val downloading = tasks.count { it.status == TaskStatus.DOWNLOADING }
    val completed = tasks.count { it.status == TaskStatus.COMPLETED }
    val failed = tasks.count { it.status == TaskStatus.FAILED }

    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // 进行中：仅在存在时展示，避免无意义的 "0"
        if (downloading > 0) {
            StatusDot(StatusDownloading)
            Text(
                text = "$downloading",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        // 已完成
        if (completed > 0) {
            StatusDot(StatusCompleted)
            Text(
                text = "$completed",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        // 失败：用户最需要关注的分组，放在最后便于扫视时定位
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
 *
 * 用一个 8dp 的实心圆作为状态色标记：
 * - 尺寸取 8dp：足够被识别为色块，又不会在紧凑的统计行里显得笨重；
 * - clip(CircleShape) 把方块裁成圆形，比直接画圆形更省事且抗缩放；
 * - 颜色由调用方传入，与列表项的状态色共用同一套色值，保证全局语义一致。
 *
 * @param color 圆点填充色（来自状态色常量，如 StatusDownloading / StatusCompleted / StatusFailed）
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
 *
 * 用于"整个列表一条任务都没有"的场景（首次使用、全部删除后）。
 * 与 [SearchEmptyState] 的区别：这里给出的是"如何开始"的引导，
 * 而搜索空态给出的是"如何调整搜索条件"的引导——两者用户处境不同，文案不能混用。
 */
@Composable
private fun EmptyState() {
    Column(
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        // 大图标作为视觉主体：在没有内容时提供视觉锚点，避免大片空白显得像加载失败
        Icon(
            imageVector = Icons.Default.Download,
            contentDescription = null,
            modifier = Modifier.padding(bottom = 16.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant
        )
        // 主文案：陈述当前状态
        Text(
            text = "暂无下载任务",
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        // 次文案：给出下一步操作指引，把空态从"死胡同"变成"入口"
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
 *
 * 为什么必须区分：
 * 如果搜索无结果时复用"暂无下载任务"，用户会误以为任务被误删而惊慌；
 * 明确写出关键字能立刻让用户意识到"是搜索条件的问题"。
 *
 * @param keyword 当前搜索关键字
 */
@Composable
private fun SearchEmptyState(keyword: String) {
    Column(
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        // 用放大镜图标强化"这是搜索结果"的语义
        Icon(
            imageVector = Icons.Default.Search,
            contentDescription = null,
            modifier = Modifier.padding(bottom = 16.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant
        )
        // 把关键字回显出来，让用户确认"我搜的是什么"，也便于发现输入笔误
        Text(
            text = "没有匹配「$keyword」的任务",
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        // 给出两个可执行的下一步动作
        Text(
            text = "试试更换关键字或清空搜索条件",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}