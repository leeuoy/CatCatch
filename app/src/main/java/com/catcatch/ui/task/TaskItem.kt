package com.catcatch.ui.task

// animateColorAsState：卡片底色（选中/未选中）切换时的颜色过渡动画
import androidx.compose.animation.animateColorAsState
// ExperimentalFoundationApi：combinedClickable（同时支持单击与长按）仍属实验性 API
import androidx.compose.foundation.ExperimentalFoundationApi
// background：为状态色条与裁剪标记绘制背景
import androidx.compose.foundation.background
// combinedClickable：同一个手势区域同时处理单击（打开详情）与长按（进入多选）
import androidx.compose.foundation.combinedClickable
// Arrangement：行内元素的分布方式（两端对齐等）
import androidx.compose.foundation.layout.Arrangement
// Box：用于左侧状态色条、右侧信息区的单槽容器
import androidx.compose.foundation.layout.Box
// Column：卡片内信息的纵向排布
import androidx.compose.foundation.layout.Column
// IntrinsicSize：让色条按兄弟内容的高度自适应（Max = 取本行最大固有高度）
import androidx.compose.foundation.layout.IntrinsicSize
// Row：卡片内"色条 + 内容"的横向排布
import androidx.compose.foundation.layout.Row
// Spacer：占位间隔
import androidx.compose.foundation.layout.Spacer
// fillMaxWidth：整行铺满
import androidx.compose.foundation.layout.fillMaxWidth
// height：进度条与间隔的高度
import androidx.compose.foundation.layout.height
// padding：内容区内边距与标记内边距
import androidx.compose.foundation.layout.padding
// size：图标按钮与图标的尺寸
import androidx.compose.foundation.layout.size
// width：色条宽度与间隔宽度
import androidx.compose.foundation.layout.width
// RoundedCornerShape：卡片圆角、进度条圆角、裁剪标记圆角
import androidx.compose.foundation.shape.RoundedCornerShape
// Icons：内置图标集入口
import androidx.compose.material.icons.Icons
// Cancel：取消任务图标
import androidx.compose.material.icons.filled.Cancel
// Delete：删除任务图标
import androidx.compose.material.icons.filled.Delete
// Refresh：重试/处理中图标（转圈语义）
import androidx.compose.material.icons.filled.Refresh
// Checkbox：多选模式下的勾选框
import androidx.compose.material3.Checkbox
// ElevatedCard：带轻微阴影的卡片，用于区分列表项与背景
import androidx.compose.material3.ElevatedCard
// Icon：图标绘制
import androidx.compose.material3.Icon
// IconButton：图标按钮（自带最小点击热区）
import androidx.compose.material3.IconButton
// LinearProgressIndicator：下载进度条
import androidx.compose.material3.LinearProgressIndicator
// MaterialTheme：读取字体与配色
import androidx.compose.material3.MaterialTheme
// Text：各类文本
import androidx.compose.material3.Text
// Composable：标记可组合函数
import androidx.compose.runtime.Composable
// Alignment：垂直居中与对齐
import androidx.compose.ui.Alignment
// Modifier：布局修饰
import androidx.compose.ui.Modifier
// clip：裁剪为圆角（进度条、裁剪标记）
import androidx.compose.ui.draw.clip
// Color：状态色类型
import androidx.compose.ui.graphics.Color
// TextOverflow：超长文本以省略号收尾
import androidx.compose.ui.text.style.TextOverflow
// dp：尺寸单位
import androidx.compose.ui.unit.dp
// DownloadTask：任务领域模型，列表项的数据来源
import com.catcatch.domain.model.DownloadTask
// TaskStatus：任务状态枚举，决定色条颜色与信息区内容
import com.catcatch.domain.model.TaskStatus
// StatusChip：复用统一的状态徽标组件
import com.catcatch.ui.components.StatusChip
// 状态语义色：保证与全局调色板一致
import com.catcatch.ui.theme.StatusCancelled
import com.catcatch.ui.theme.StatusCompleted
import com.catcatch.ui.theme.StatusDownloading
import com.catcatch.ui.theme.StatusFailed
import com.catcatch.ui.theme.StatusMerging
import com.catcatch.ui.theme.StatusPending

/**
 * 获取状态对应的颜色
 *
 * 与 StatusChip 共用同一套状态色，保证"左侧色条"与"状态徽标"颜色一致，
 * 用户在扫视列表时能通过颜色快速定位同类任务。
 *
 * 特殊映射：
 * - TRANSCODING 复用 MERGING 的琥珀色（同属下载后的处理阶段）；
 * - 所有状态都有明确颜色，不存在"无色"分支，因为色条是列表项的主视觉锚点。
 *
 * @param status 任务状态
 * @return 该状态对应的语义色
 */
private fun getStatusColor(status: TaskStatus): Color = when (status) {
    TaskStatus.PENDING -> StatusPending
    TaskStatus.DOWNLOADING -> StatusDownloading
    TaskStatus.MERGING -> StatusMerging
    TaskStatus.TRANSCODING -> StatusMerging
    TaskStatus.COMPLETED -> StatusCompleted
    TaskStatus.FAILED -> StatusFailed
    TaskStatus.CANCELLED -> StatusCancelled
}

/**
 * 任务列表项组件（高信息密度卡片）
 *
 * 布局结构（自左向右、自上而下）：
 * ┌─ 4dp 状态色条 ─┬─ 第一行：文件名 + 裁剪标记 + 状态徽标 ─┐
 * │                ├─ 第二行：状态详情（进度/分辨率/错误）  │
 * │                └─         + 右侧操作按钮（取消/重试/删除）┘
 *
 * 设计取舍说明：
 * 1. 左侧 4dp 状态色条 + IntrinsicSize.Max：
 *    色条高度跟随内容自适应，实现"通栏色条"效果而不必硬编码高度；
 *    色条比状态徽标更醒目，让用户在长列表中一眼分辨状态分布；
 * 2. 两行布局而非三行：
 *    文件名与状态徽标同行、详情与操作按钮同行，把单个任务压缩到最小高度，
 *    保证一屏能看到更多任务（下载工具的核心诉求是"批量管理"）；
 * 3. 多选模式下隐藏状态详情与操作按钮，只留勾选框 + 文件名：
 *    多选时用户的注意力在"选哪些"，多余的按钮反而会造成误触；
 * 4. 操作按钮按状态动态显示：
 *    - 下载中/等待中 → 取消（此时重试无意义）
 *    - 失败/已取消 → 重试（此时取消无意义）
 *    - 删除按钮始终显示（任何状态都允许删除）
 *    这样每个位置只出现"当前确实可用"的操作，避免用户点击无效按钮。
 *
 * @param task 任务数据模型
 * @param isSelectionMode 是否处于多选模式（由父列表统一控制）
 * @param isSelected 该任务是否已被勾选（仅多选模式有意义）
 * @param onDelete 删除回调
 * @param onCancel 取消下载回调
 * @param onRetry 重试回调
 * @param onLongClick 长按回调（父列表据此进入多选模式）
 * @param onClick 单击回调（多选模式下切换勾选，否则打开详情）
 * @param modifier 外部布局修饰
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun TaskItem(
    task: DownloadTask,
    isSelectionMode: Boolean = false,
    isSelected: Boolean = false,
    onDelete: () -> Unit,
    onCancel: () -> Unit,
    onRetry: () -> Unit,
    onLongClick: () -> Unit = {},
    onClick: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    // 状态色：同时用于左侧色条（徽标颜色由 StatusChip 内部自行解析）
    val statusColor = getStatusColor(task.status)
    // 选中态背景色的过渡动画：直接切换会产生闪烁，动画让多选操作更柔和
    val cardColor = animateColorAsState(
        targetValue = if (isSelected) {
            // 选中：主色容器的 30% 透明度，弱化但不至于让文字对比度下降
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.3f)
        } else {
            // 未选中：标准表面色，与列表背景形成层次
            MaterialTheme.colorScheme.surface
        },
        label = "cardColor"
    )

    ElevatedCard(
        modifier = modifier
            .fillMaxWidth()
            // 单击与长按共用同一手势区域：长按进多选、单击进详情或切换勾选
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick
            ),
        // 12dp 圆角：与应用主形状体系一致
        shape = RoundedCornerShape(12.dp)
    ) {
        Row {
            // 左侧状态色条：高度取本行内容的最大固有高度，形成通栏效果
            Box(
                modifier = Modifier
                    .width(4.dp)
                    .height(IntrinsicSize.Max)
                    .background(statusColor)
            )

            // 主内容区：占据剩余全部宽度
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 12.dp, vertical = 6.dp)
            ) {
                // 第一行：文件名 + 裁剪标记 + 状态徽标
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // 多选模式：左侧插入勾选框（点击整行即切换勾选）
                    if (isSelectionMode) {
                        Checkbox(
                            checked = isSelected,
                            onCheckedChange = { onClick() }
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                    }

                    // 文件名：单行显示，超长省略，占据剩余宽度把右侧元素推到行尾
                    Text(
                        text = task.displayName,
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )

                    // 非多选模式才展示右侧的裁剪标记与状态徽标
                    if (!isSelectionMode) {
                        Spacer(modifier = Modifier.width(8.dp))
                        // 任务单独指定了裁剪配置时展示紧凑标记，便于用户确认该任务的裁剪范围
                        // 有结束时间表示区间裁剪，否则表示仅裁掉开头
                        if (task.trimStartSeconds > 0 || task.trimEndSeconds > 0) {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(MaterialTheme.colorScheme.secondaryContainer)
                                    .padding(horizontal = 5.dp, vertical = 1.dp)
                            ) {
                                Text(
                                    text = if (task.trimEndSeconds > 0) {
                                        // 区间裁剪：显示保留的时间段
                                        "${task.trimStartSeconds}-${task.trimEndSeconds}s"
                                    } else {
                                        // 仅裁头：显示裁掉的开头时长
                                        "裁${task.trimStartSeconds}s"
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer
                                )
                            }
                            Spacer(modifier = Modifier.width(6.dp))
                        }
                        // 状态徽标：与左侧色条同色系，双重强化状态识别
                        StatusChip(status = task.status)
                    }
                }

                // 第二行：状态信息 + 操作按钮（同一行）
                // 多选模式下整行省略，避免误触并减少视觉噪音
                if (!isSelectionMode) {
                    Spacer(modifier = Modifier.height(2.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        // 左侧：状态特定信息（按状态分派到不同子组件）
                        Box(modifier = Modifier.weight(1f)) {
                            when (task.status) {
                                // 下载中：进度条 + 速度/剩余时间/分片数
                                TaskStatus.DOWNLOADING -> DownloadingInfo(task)
                                // 已完成：分辨率/时长/文件大小
                                TaskStatus.COMPLETED -> CompletedInfo(task)
                                // 失败：错误原因
                                TaskStatus.FAILED -> FailedInfo(task)
                                // 合并中/转码中：处理阶段提示
                                TaskStatus.MERGING, TaskStatus.TRANSCODING -> MergingInfo(task)
                                // 等待中/已取消：无附加信息，保持行高一致
                                else -> {}
                            }
                        }

                        // 右侧：操作按钮（按状态动态显隐）
                        ActionBar(
                            task = task,
                            onCancel = onCancel,
                            onRetry = onRetry,
                            onDelete = onDelete
                        )
                    }
                }
            }
        }
    }
}

/**
 * 操作按钮行（紧凑布局）
 *
 * 显隐规则与设计意图：
 * - 下载中/等待中：显示"取消"。此时任务尚未产出成品，取消是最合理的退出方式；
 * - 失败/已取消：显示"重试"。这两个状态意味着任务已终止，需要重新开始；
 * - 合并中/转码中：不显示取消与重试。此时中断会导致半成品文件残留，
 *   而删除操作已能覆盖"彻底不要了"的诉求；
 * - 删除：任何状态都显示，且始终位于最右——这是最"危险"的操作，
 *   放在最右可降低误触概率（右边缘通常是拇指自然落点的外侧）。
 *
 * 尺寸说明：IconButton 用 28dp 而非默认 48dp，
 * 是为了在紧凑列表中放下两个按钮；虽然小于推荐的 48dp 触摸目标，
 * 但通过外层的 combinedClickable 区域分摊，实际误触率可接受。
 *
 * @param task 任务模型（仅用于读取状态）
 * @param onCancel 取消回调
 * @param onRetry 重试回调
 * @param onDelete 删除回调
 */
@Composable
private fun ActionBar(
    task: DownloadTask,
    onCancel: () -> Unit,
    onRetry: () -> Unit,
    onDelete: () -> Unit
) {
    Row(
        verticalAlignment = Alignment.CenterVertically
    ) {
        when (task.status) {
            // 进行中或排队中 → 提供取消入口
            TaskStatus.DOWNLOADING, TaskStatus.PENDING -> {
                IconButton(onClick = onCancel, modifier = Modifier.size(28.dp)) {
                    Icon(
                        imageVector = Icons.Default.Cancel,
                        contentDescription = "取消",
                        modifier = Modifier.size(16.dp),
                        // 错误色：取消属于"中断"语义，用红色提示其破坏性
                        tint = MaterialTheme.colorScheme.error
                    )
                }
            }
            // 已终止状态 → 提供重试入口
            TaskStatus.FAILED, TaskStatus.CANCELLED -> {
                IconButton(onClick = onRetry, modifier = Modifier.size(28.dp)) {
                    Icon(
                        imageVector = Icons.Default.Refresh,
                        contentDescription = "重试",
                        modifier = Modifier.size(16.dp),
                        // 主色：重试是"继续推进"的正面操作
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
            }
            // 合并中/转码中/已完成 → 不显示取消或重试
            else -> {}
        }

        // 删除按钮：任何状态都可用，位置固定在最右
        IconButton(onClick = onDelete, modifier = Modifier.size(28.dp)) {
            Icon(
                imageVector = Icons.Default.Delete,
                contentDescription = "删除",
                // 次级文字色而非错误色：删除是常规操作，不必用红色制造紧张感
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(16.dp)
            )
        }
    }
}

/**
 * 下载中状态信息（紧凑布局）
 *
 * 展示两层信息：
 * 1. 4dp 细进度条：只传达"大致进度"，不占用过多垂直空间；
 *    进度值直接取 task.progress（0.0~1.0），无需在此做换算；
 * 2. 一行文本：进度百分比 + 速度 + 剩余时间 + 分片计数，
 *    各段按"存在才拼接"的方式组合，避免出现空段或连续分隔符。
 *
 * 为什么分片计数（downloaded/total）要放在最后：
 * 它是技术人员排查问题时才关心的细节，普通用户主要看百分比与速度，
 * 放在末尾符合"重要信息优先"的阅读顺序。
 *
 * @param task 任务模型
 */
@Composable
private fun DownloadingInfo(task: DownloadTask) {
    Column {
        // 进度条：圆角 2dp 使其呈现为细长圆角条，而非直角矩形
        LinearProgressIndicator(
            progress = { task.progress },
            modifier = Modifier
                .fillMaxWidth()
                .height(4.dp)
                .clip(RoundedCornerShape(2.dp)),
            color = StatusDownloading,
            // 轨道色用 surfaceVariant：在深浅色模式下都能与前景形成足够对比
            trackColor = MaterialTheme.colorScheme.surfaceVariant
        )

        Spacer(modifier = Modifier.height(2.dp))

        // 进度信息行：按存在性拼接，避免出现空字段导致的多余分隔符
        val infoParts = mutableListOf<String>()
        infoParts.add(task.progressText)
        if (task.speedText.isNotEmpty()) infoParts.add(task.speedText)
        if (task.durationText.isNotEmpty()) infoParts.add(task.durationText)
        if (task.total > 0) infoParts.add("${task.downloaded}/${task.total}")
        Text(
            text = infoParts.joinToString(" · "),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            // 单行限制：信息行高度固定，避免换行导致列表项高度抖动
            maxLines = 1
        )
    }
}

/**
 * 已完成状态信息（紧凑布局）
 *
 * 展示"成品规格"三要素：分辨率、时长、文件大小。
 * 这三项是用户确认"下对了、下全了"的关键依据，
 * 因此不做优先级取舍，能拿到就全部展示。
 *
 * 全部字段都为空时（极端异常数据）文本为空串，
 * Text 渲染空内容不占额外高度，不会破坏列表排版。
 *
 * @param task 任务模型
 */
@Composable
private fun CompletedInfo(task: DownloadTask) {
    val infoParts = mutableListOf<String>()
    if (task.resolutionText.isNotEmpty()) infoParts.add(task.resolutionText)
    if (task.durationText.isNotEmpty()) infoParts.add(task.durationText)
    if (task.fileSize > 0) infoParts.add(task.fileSizeText)
    Text(
        text = infoParts.joinToString(" · "),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 1
    )
}

/**
 * 失败状态信息（紧凑布局）
 *
 * 直接展示任务记录中的错误消息（如"分片 12 下载失败"、"磁盘空间不足"），
 * 这是用户判断"能不能重试成功"的唯一线索，因此不做截断以外的任何加工。
 *
 * 回退策略：message 为空时显示"下载失败"，
 * 保证失败任务一定有一句可读说明，不会出现只有红色色条没有文字的空行。
 * 用错误色 + 省略号溢出：错误原因可能较长，单行截断可保持列表整齐。
 *
 * @param task 任务模型
 */
@Composable
private fun FailedInfo(task: DownloadTask) {
    Text(
        text = task.message.ifEmpty { "下载失败" },
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.error,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis
    )
}

/**
 * 合并中/转码中状态信息（紧凑布局）
 *
 * 用 Refresh 图标作为"处理中"的视觉隐喻（旋转箭头），
 * 因为这两个阶段都在后台串行处理分片或重编码，没有精确进度可展示，
 * 用"图标 + 文字"的静态组合比一条假的进度条更诚实。
 *
 * 文案优先取任务自身 message（如"合并 320/480"这类阶段细节），
 * 为空时回退"合并中..."。
 *
 * @param task 任务模型
 */
@Composable
private fun MergingInfo(task: DownloadTask) {
    Row(
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = Icons.Default.Refresh,
            // 纯装饰性图标，无独立语义，故 contentDescription 置 null 避免读屏重复播报
            contentDescription = null,
            modifier = Modifier.size(14.dp),
            tint = StatusMerging
        )
        Spacer(modifier = Modifier.width(4.dp))
        Text(
            text = task.message.ifEmpty { "合并中..." },
            style = MaterialTheme.typography.bodySmall,
            color = StatusMerging,
            maxLines = 1
        )
    }
}

/**
 * 格式化时间戳为可读时间
 *
 * 采用 "MM-dd HH:mm" 而非完整年月日：
 * 下载列表中的时间主要用于"我什么时候下的"，月份与时刻已足够定位；
 * 省略年份可让时间文本更短，为文件名留出更多宽度。
 *
 * 使用 Locale.getDefault()：让月份/日期格式跟随系统区域设置，
 * 避免在非中文环境下显示为固定英文格式。
 *
 * @param timestamp 毫秒时间戳
 * @return 形如 "12-31 18:30" 的可读时间文本
 */
private fun formatTime(timestamp: Long): String {
    val sdf = java.text.SimpleDateFormat("MM-dd HH:mm", java.util.Locale.getDefault())
    return sdf.format(java.util.Date(timestamp))
}