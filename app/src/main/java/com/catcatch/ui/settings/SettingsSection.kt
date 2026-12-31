package com.catcatch.ui.settings

// Column：纵向排列"分组标题 + 分组内容"
import androidx.compose.foundation.layout.Column
// ColumnScope：content 槽位的作用域，使分组内的设置项可使用 Column 的布局修饰
import androidx.compose.foundation.layout.ColumnScope
// fillMaxWidth：分组整体铺满宽度，保证标题与内容左对齐
import androidx.compose.foundation.layout.fillMaxWidth
// padding：标题四周的内边距
import androidx.compose.foundation.layout.padding
// MaterialTheme：读取字体与配色
import androidx.compose.material3.MaterialTheme
// Text：分组标题文字
import androidx.compose.material3.Text
// Composable：标记可组合函数
import androidx.compose.runtime.Composable
// Modifier：布局修饰
import androidx.compose.ui.Modifier
// dp：尺寸单位
import androidx.compose.ui.unit.dp

/**
 * 设置分组标题组件
 *
 * 用途：把设置页按语义分组（如"下载""存储""外观""嗅探"），
 * 每组用一行小标题分隔，让长列表具备可扫描的结构。
 *
 * 为什么用 @Composable ColumnScope 作为内容槽位：
 * 1. 传入 ColumnScope 而非无作用域的 lambda，
 *    让分组内的设置项可以直接使用 weight / align 等 Column 专属修饰，
 *    调用方无需再套一层 Column；
 * 2. 内容由调用方决定，组件本身只负责"标题 + 容器"，
 *    因此同一种分组样式可以承载开关项、滑块、点击项等任意组合，
 *    避免为每种设置类型各写一个分组组件。
 *
 * 视觉设计说明：
 * - 标题用 labelLarge + 主色：
 *    小字号 + 品牌色形成"弱化体积、强化识别"的效果，
 *    既能作为分组标识，又不会像正文章节标题那样压迫内容；
 * - 水平内边距 16dp 与设置项保持一致，保证标题与下方控件左边缘对齐；
 * - 垂直内边距 12dp：比水平略小，让标题在纵向显得紧凑，
 *    避免分组之间出现大片空白导致页面显得断裂。
 *
 * @param title 分组标题文本
 * @param modifier 外部布局修饰
 * @param content 分组内容（接收 ColumnScope，便于内部使用列布局修饰）
 */
@Composable
fun SettingsSection(
    title: String,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    Column(
        modifier = modifier.fillMaxWidth()
    ) {
        Text(
            text = title,
            // 小号字体：分组标题属于导航性信息，不应与设置项正文争抢注意力
            style = MaterialTheme.typography.labelLarge,
            // 主色：用品牌色标识"这是一个分组起点"，形成稳定的视觉锚点
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)
        )
        // 分组内容：由调用方提供的设置项依次排布
        content()
    }
}