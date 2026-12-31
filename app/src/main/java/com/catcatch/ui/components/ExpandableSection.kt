package com.catcatch.ui.components

// AnimatedVisibility：折叠内容的显隐动画容器
import androidx.compose.animation.AnimatedVisibility
// expandVertically：展开时纵向撑开的动画规格
import androidx.compose.animation.expandVertically
// shrinkVertically：折叠时纵向收起的动画规格
import androidx.compose.animation.shrinkVertically
// clickable：让标题行整行可点击以切换展开状态
import androidx.compose.foundation.clickable
// Column：纵向排布"标题行 + 折叠内容"
import androidx.compose.foundation.layout.Column
// Row：标题行内的横向排布（文字 + 箭头图标）
import androidx.compose.foundation.layout.Row
// fillMaxWidth：占满可用宽度，保证点击热区覆盖整行
import androidx.compose.foundation.layout.fillMaxWidth
// padding：标题行上下留白
import androidx.compose.foundation.layout.padding
// Icons：系统内置图标集入口
import androidx.compose.material.icons.Icons
// KeyboardArrowDown：折叠态箭头（向下，提示"可展开"）
import androidx.compose.material.icons.filled.KeyboardArrowDown
// KeyboardArrowUp：展开态箭头（向上，提示"可收起"）
import androidx.compose.material.icons.filled.KeyboardArrowUp
// Icon：箭头图标绘制
import androidx.compose.material3.Icon
// MaterialTheme：读取主题字体与配色
import androidx.compose.material3.MaterialTheme
// Text：标题文字
import androidx.compose.material3.Text
// Composable：标记可组合函数
import androidx.compose.runtime.Composable
// getValue：配合委托属性读取 mutableStateOf 的值
import androidx.compose.runtime.getValue
// mutableStateOf：创建可被 Compose 观察的可变状态
import androidx.compose.runtime.mutableStateOf
// rememberSaveable：跨配置变更（旋转/进程重建）保留展开状态
import androidx.compose.runtime.saveable.rememberSaveable
// setValue：配合委托属性写入状态
import androidx.compose.runtime.setValue
// Alignment：Row 内垂直居中对齐
import androidx.compose.ui.Alignment
// Modifier：布局修饰
import androidx.compose.ui.Modifier
// dp：尺寸单位
import androidx.compose.ui.unit.dp

/**
 * 可折叠区域组件
 *
 * 用途：高级选项、错误详情、调试日志等"默认不需要看，但需要时能展开"的内容。
 * 这类内容的共同特征是低频、高信息密度，
 * 直接铺开会让主界面变得冗长，藏进二级弹窗又会让用户找不到，
 * 折叠区块正好是两者之间的平衡点。
 *
 * 实现要点：
 * - 展开状态用 rememberSaveable 而非 remember：
 *   设置页在旋转屏幕或进程被系统回收重建后，用户的展开选择应当保留，
 *   否则用户每次切回来都要重新点开，体验割裂；
 * - 点击热区覆盖整行（fillMaxWidth + clickable），
 *   而不是只让箭头可点——小图标点击精度差，整行可点符合移动端习惯；
 * - 内容区用 AnimatedVisibility + 纵向扩缩动画，
 *   避免内容瞬间出现/消失造成的视觉跳变与布局突兀感。
 *
 * @param title 折叠区块标题（始终可见）
 * @param initiallyExpanded 初始是否展开，默认折叠以保持界面简洁
 * @param modifier 外部布局修饰
 * @param content 展开后显示的内容（仅在该区域可见时才参与组合，天然节省开销）
 */
@Composable
fun ExpandableSection(
    title: String,
    initiallyExpanded: Boolean = false,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    // 展开状态：可跨配置变更保存，初值由调用方指定
    var expanded by rememberSaveable { mutableStateOf(initiallyExpanded) }

    // 外层纵向容器：占满宽度，确保标题行与内容区左对齐一致
    Column(modifier = modifier.fillMaxWidth()) {
        // 标题行：整行可点击，点击即切换展开状态
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { expanded = !expanded }
                .padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                // 使用次级文字色：折叠标题属于辅助信息，不应与主内容争夺注意力
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                // weight(1f) 把箭头推到行尾，形成"标题在左、箭头在右"的经典布局
                modifier = Modifier.weight(1f)
            )
            Icon(
                // 箭头方向随状态翻转，形成直观的开合指示
                imageVector = if (expanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                // 无障碍描述随状态变化，让读屏用户也能知道当前是展开还是折叠
                contentDescription = if (expanded) "折叠" else "展开",
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        // 内容区：仅在展开时参与组合，收起后内容不占布局也不消耗绘制
        AnimatedVisibility(
            visible = expanded,
            enter = expandVertically(),
            exit = shrinkVertically()
        ) {
            content()
        }
    }
}