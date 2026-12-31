package com.catcatch.ui.navigation

// Arrangement：Column 内导航项的间距与排列方式
import androidx.compose.foundation.layout.Arrangement
// Column：NavigationRail 内部需要纵向排布并整体撑满高度
import androidx.compose.foundation.layout.Column
// Spacer：顶部留白
import androidx.compose.foundation.layout.Spacer
// fillMaxHeight：让内部 Column 撑满侧栏高度
import androidx.compose.foundation.layout.fillMaxHeight
// height：Spacer 高度
import androidx.compose.foundation.layout.height
// padding：侧栏整体顶部内边距
import androidx.compose.foundation.layout.padding
// Badge：任务数徽标
import androidx.compose.material3.Badge
// BadgedBox：图标叠加徽标的容器
import androidx.compose.material3.BadgedBox
// Icon：导航项图标
import androidx.compose.material3.Icon
// MaterialTheme：读取侧栏容器色与前景色
import androidx.compose.material3.MaterialTheme
// NavigationRail：Material3 侧边导航栏容器
import androidx.compose.material3.NavigationRail
// NavigationRailItem：单个侧栏导航项
import androidx.compose.material3.NavigationRailItem
// Text：导航项标签与徽标数字
import androidx.compose.material3.Text
// Composable：标记可组合函数
import androidx.compose.runtime.Composable
// Alignment：Column 内水平居中
import androidx.compose.ui.Alignment
// Modifier：布局修饰
import androidx.compose.ui.Modifier
// dp：尺寸单位
import androidx.compose.ui.unit.dp
// hierarchy：层级链路扩展属性，用于嵌套路由下的选中判断
import androidx.navigation.NavDestination.Companion.hierarchy
// NavHostController：导航控制器
import androidx.navigation.NavHostController
// currentBackStackEntryAsState：以状态形式观察当前栈顶页面
import androidx.navigation.compose.currentBackStackEntryAsState
// Screen：一级导航 Tab 定义
import com.catcatch.ui.navigation.Screen

/**
 * 侧边导航栏内容组件（Medium 宽度 600-840dp 时使用）
 *
 * 为什么这个宽度区间要用侧栏而不是底部栏：
 * 平板竖屏 / 折叠屏展开态 / 手机横屏都落在 Medium 区间，
 * 这些形态的共同点是"垂直空间被压缩、水平空间变宽"，
 * 底部栏会进一步侵占本就紧张的垂直空间，
 * 而侧栏只占约 80dp 宽度，正好利用富余的水平空间。
 *
 * 与底部栏的差异设计：
 * - 内部额外包了一层 Column 并 fillMaxHeight：
 *   目的是让导航项从顶部开始依次排列，而不是像默认行为那样垂直居中分布；
 *   侧栏若居中分布，顶部会留下大片空白，视觉上像是"漏排了内容"；
 * - 顶部 padding 16dp + Spacer 8dp：
 *   避开状态栏/窗口装饰的遮挡，同时给第一项一点呼吸空间；
 * - 导航项间距 8dp：
 *   侧栏项通常带文字标签，垂直方向比底部栏更紧凑，8dp 间距既能分组又不显松散。
 *
 * 选中判断、徽标规则、单实例入栈等逻辑与底部栏完全一致，
 * 保证两种形态切换时行为无差异。
 *
 * @param navController 导航控制器
 * @param tabs 一级导航项列表
 * @param activeTaskCount 进行中的任务数（用于下载项的徽标）
 * @param modifier 外部布局修饰（由自适应容器控制宽度）
 */
@Composable
fun NavigationRailContent(
    navController: NavHostController,
    tabs: List<Screen>,
    activeTaskCount: Int,
    modifier: Modifier = Modifier
) {
    // 观察当前栈顶页面，栈变化时自动重组以刷新选中态
    val navBackStackEntry = navController.currentBackStackEntryAsState()
    val currentDestination = navBackStackEntry.value?.destination

    NavigationRail(
        // 顶部内边距：避开窗口装饰并给首个导航项留出呼吸空间
        modifier = modifier.padding(top = 16.dp),
        // 侧栏容器色与页面表面色一致，使其看起来是页面的延伸而非独立浮层
        containerColor = MaterialTheme.colorScheme.surface,
        contentColor = MaterialTheme.colorScheme.onSurface
    ) {
        // 内部纵向容器：撑满高度并从顶部开始排列，避免默认的垂直居中
        Column(
            modifier = Modifier.fillMaxHeight(),
            // 导航项之间 8dp 间距，形成清晰的分组感
            verticalArrangement = Arrangement.spacedBy(8.dp),
            // 水平居中：侧栏宽度窄，居中能让图标与文字标签视觉平衡
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Spacer(modifier = Modifier.height(8.dp))

            tabs.forEach { screen ->
                // 用层级链路判断选中：子页面时父 Tab 仍保持高亮
                val selected = currentDestination?.hierarchy?.any { it.route == screen.route } == true

                NavigationRailItem(
                    icon = {
                        // 仅下载项且存在进行中任务时叠加数量徽标
                        if (screen == Screen.Downloads && activeTaskCount > 0) {
                            BadgedBox(
                                badge = {
                                    Badge {
                                        // 超过 99 显示 "99+"，避免徽标过宽
                                        Text(text = if (activeTaskCount > 99) "99+" else "$activeTaskCount")
                                    }
                                }
                            ) {
                                Icon(screen.icon, contentDescription = screen.title)
                            }
                        } else {
                            Icon(screen.icon, contentDescription = screen.title)
                        }
                    },
                    label = { Text(screen.title) },
                    selected = selected,
                    onClick = {
                        navController.navigate(screen.route) {
                            // 单实例入栈：避免重复点击导致回退栈堆叠
                            launchSingleTop = true
                        }
                    }
                )
            }
        }
    }
}