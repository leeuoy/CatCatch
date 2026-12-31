package com.catcatch.ui.components

// padding：给标签内部文字留出呼吸空间
import androidx.compose.foundation.layout.padding
// RoundedCornerShape：标签圆角形状
import androidx.compose.foundation.shape.RoundedCornerShape
// MaterialTheme：读取主题中的字体排版
import androidx.compose.material3.MaterialTheme
// Surface：承载标签背景色的容器，自带裁剪与着色能力
import androidx.compose.material3.Surface
// Text：标签文字
import androidx.compose.material3.Text
// Composable：标记可组合函数
import androidx.compose.runtime.Composable
// Modifier：外部可传入的布局修饰（对齐、间距等）
import androidx.compose.ui.Modifier
// Color：颜色类型，用于成对返回背景色与文字色
import androidx.compose.ui.graphics.Color
// dp：尺寸单位
import androidx.compose.ui.unit.dp
// TaskStatus：任务状态枚举，决定标签的颜色与文案
import com.catcatch.domain.model.TaskStatus
// 状态语义色：来自统一调色板，保证全应用状态色一致
import com.catcatch.ui.theme.StatusCancelled
import com.catcatch.ui.theme.StatusCompleted
import com.catcatch.ui.theme.StatusDownloading
import com.catcatch.ui.theme.StatusFailed
import com.catcatch.ui.theme.StatusMerging
import com.catcatch.ui.theme.StatusPending

/**
 * 任务状态标签（彩色圆角小徽标）
 *
 * 视觉设计：
 * - 背景色 = 状态色的 20% 透明度版本，文字色 = 状态色本身。
 *   这种"同色系淡底 + 饱和文字"的组合能让标签在任何卡片背景上都保持可读，
 *   同时不会像纯色块那样抢占列表项的视觉焦点；
 * - 圆角 8dp：小于应用主形状（12/20/28dp），
 *   因为标签体量小，过大的圆角会让它看起来像胶囊按钮而非状态标识；
 * - 内边距水平 8dp / 垂直 4dp：保证中文两字标签（如"下载中"）不贴边，
 *   同时控制高度不超过一行正文，便于与标题同行排版。
 *
 * 该组件是纯展示组件，不持有任何状态，因此可安全地在列表中大量复用。
 *
 * @param status 任务状态，决定颜色与文案
 * @param modifier 外部布局修饰，用于控制对齐与间距
 */
@Composable
fun StatusChip(
    status: TaskStatus,
    modifier: Modifier = Modifier
) {
    // 解构出背景色与文字色（成对返回，避免两处各写一遍 when 分支）
    val (backgroundColor, textColor) = getStatusColors(status)
    // 状态对应的中文文案
    val text = getStatusText(status)

    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(8.dp),
        color = backgroundColor
    ) {
        Text(
            text = text,
            // 使用最小号标签字体：状态徽标属于辅助信息，不应比标题更抢眼
            style = MaterialTheme.typography.labelSmall,
            color = textColor,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
        )
    }
}

/**
 * 按状态解析标签的（背景色, 文字色）
 *
 * 统一采用「状态色 20% 透明度作底 + 状态色本身作字」的规则，
 * 保证所有状态的视觉权重一致——不会出现某个状态特别显眼的情况。
 *
 * 特殊映射说明：
 * - TRANSCODING（转码中）复用 MERGING（合并中）的琥珀色：
 *   二者同属"下载完成后仍在处理"的阶段，用同一色相能体现阶段连续性，
 *   具体区别由文案承担，不必为每个中间态分配独立色相；
 * - 所有状态都使用统一 alpha，避免因透明度差异导致深浅不一。
 *
 * @param status 任务状态
 * @return Pair(背景色, 文字色)
 */
private fun getStatusColors(status: TaskStatus): Pair<Color, Color> {
    return when (status) {
        // 等待中：灰
        TaskStatus.PENDING -> StatusPending.copy(alpha = 0.2f) to StatusPending
        // 下载中：蓝
        TaskStatus.DOWNLOADING -> StatusDownloading.copy(alpha = 0.2f) to StatusDownloading
        // 合并中：琥珀
        TaskStatus.MERGING -> StatusMerging.copy(alpha = 0.2f) to StatusMerging
        // 转码中：复用琥珀（与合并同属后处理阶段）
        TaskStatus.TRANSCODING -> StatusMerging.copy(alpha = 0.2f) to StatusMerging
        // 已完成：绿
        TaskStatus.COMPLETED -> StatusCompleted.copy(alpha = 0.2f) to StatusCompleted
        // 失败：红
        TaskStatus.FAILED -> StatusFailed.copy(alpha = 0.2f) to StatusFailed
        // 已取消：低饱和灰
        TaskStatus.CANCELLED -> StatusCancelled.copy(alpha = 0.2f) to StatusCancelled
    }
}

/**
 * 按状态解析标签文案
 *
 * 文案长度刻意控制在 2-3 个汉字（"下载中""已完成"），
 * 保证标签在窄屏列表项中也能与标题同行显示而不换行。
 * 使用 when 穷举而非 map 查表，可让编译器在新增状态时提示遗漏。
 *
 * @param status 任务状态
 * @return 中文状态文案
 */
private fun getStatusText(status: TaskStatus): String {
    return when (status) {
        TaskStatus.PENDING -> "等待中"
        TaskStatus.DOWNLOADING -> "下载中"
        TaskStatus.MERGING -> "合并中"
        TaskStatus.TRANSCODING -> "转码中"
        TaskStatus.COMPLETED -> "已完成"
        TaskStatus.FAILED -> "失败"
        TaskStatus.CANCELLED -> "已取消"
    }
}