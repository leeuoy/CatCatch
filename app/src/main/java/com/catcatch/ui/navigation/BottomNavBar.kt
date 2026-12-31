package com.catcatch.ui.navigation

// height：固定高度修饰符（用于压缩底部栏高度）
import androidx.compose.foundation.layout.height
// Badge：数字徽标（用于显示进行中的任务数）
import androidx.compose.material3.Badge
// BadgedBox：为图标叠加徽标的容器
import androidx.compose.material3.BadgedBox
// Icon：导航项图标
import androidx.compose.material3.Icon
// NavigationBar：Material3 底部导航栏容器
import androidx.compose.material3.NavigationBar
// NavigationBarItem：单个导航项（自带选中指示器与点击涟漪）
import androidx.compose.material3.NavigationBarItem
// Text：导航项标签与徽标数字
import androidx.compose.material3.Text
// Composable：标记可组合函数
import androidx.compose.runtime.Composable
// Modifier：布局修饰（用于压缩底部栏高度）
import androidx.compose.ui.Modifier
// dp：尺寸单位（底部栏高度）
import androidx.compose.ui.unit.dp
// hierarchy：目标页面的层级链路扩展属性，用于嵌套图场景下的选中判断
import androidx.navigation.NavDestination.Companion.hierarchy
// NavHostController：导航控制器，负责路由切换
import androidx.navigation.NavHostController
// currentBackStackEntryAsState：以 Compose 状态形式观察当前栈顶页面
import androidx.navigation.compose.currentBackStackEntryAsState
// Screen：一级导航 Tab 定义（sealed class）
import com.catcatch.ui.navigation.Screen

/**
 * 底部导航栏组件（紧凑宽度布局下使用）
 *
 * 适用场景：
 * 由 AdaptiveNavigation 在窗口宽度为 Compact（手机竖屏）时选用。
 * 手机竖屏的垂直空间相对充裕、水平空间紧张，
 * 底部栏只占用约 80dp 高度却能容纳 3-5 个一级入口，是该尺寸下最合适的导航形态。
 *
 * 关键实现说明：
 * 1. 选中态判断用 destination.hierarchy 而非直接比较 route：
 *    当某个 Tab 内部还有子路由（如 Downloads 下有详情页）时，
 *    hierarchy 会包含整条父链，从而保证在子页面时父 Tab 仍高亮——
 *    这是"导航栏保持上下文"的标准做法；
 * 2. 导航时设置 launchSingleTop = true：
 *    避免用户反复点击同一 Tab 时在回退栈中堆叠多个相同页面实例，
 *    否则按返回键需要连按多次才能退出，属于典型的导航体验缺陷；
 * 3. 徽标只在"下载"Tab 且存在进行中任务时显示：
 *    徽标的意义是"提醒有事情正在发生"，其他 Tab 没有这类持续状态，
 *    无条件显示会稀释徽标的提示价值；
 * 4. 导航项只显示图标、不显示文字标签：
 *    图标本身已有明确语义（主页/下载/浏览器），再配一行文字会让底部栏
 *    占用约 80dp 的垂直空间，挤压网页与列表的可视区域；
 *    因此移除 label 并把 NavigationBar 高度压到 56dp，
 *    同时保留 contentDescription 供无障碍读屏朗读页面名称。
 *
 * @param navController 导航控制器
 * @param tabs 一级导航项列表（由 MainScreen 统一提供，保证底部栏与侧边栏一致）
 * @param activeTaskCount 进行中的任务数（用于下载 Tab 的徽标）
 */
@Composable
fun BottomNavBar(
    navController: NavHostController,
    tabs: List<Screen>,
    activeTaskCount: Int
) {
    // 观察当前栈顶页面：栈变化时本组件自动重组以更新选中态
    val navBackStackEntry = navController.currentBackStackEntryAsState()
    val currentDestination = navBackStackEntry.value?.destination

    // 高度压缩到 56dp：仅图标时 Material3 默认的 80dp 会留下大片空白，
    // 56dp 正好容纳 32dp 选中指示器与 24dp 图标并保留适度上下留白
    NavigationBar(modifier = Modifier.height(56.dp)) {
        tabs.forEach { screen ->
            // 用层级链路判断选中：只要当前页面的父链中包含该 Tab 的路由即视为选中
            val selected = currentDestination?.hierarchy?.any { it.route == screen.route } == true

            NavigationBarItem(
                icon = {
                    // 仅下载 Tab 且确有进行中任务时才叠加徽标
                    if (screen == Screen.Downloads && activeTaskCount > 0) {
                        BadgedBox(
                            badge = {
                                Badge {
                                    // 超过 99 统一显示 "99+"：
                                    // 三位数会撑宽徽标并挤压图标，且精确数值此时已无实际意义
                                    Text(text = if (activeTaskCount > 99) "99+" else "$activeTaskCount")
                                }
                            }
                        ) {
                            Icon(screen.icon, contentDescription = screen.title)
                        }
                    } else {
                        // 常规状态：仅图标
                        Icon(screen.icon, contentDescription = screen.title)
                    }
                },
                // 不传 label：隐藏文字标签以节省垂直空间，
                // 图标语义已足够明确，文字仍通过图标的 contentDescription 保留给无障碍服务
                label = null,
                selected = selected,
                onClick = {
                    navController.navigate(screen.route) {
                        // 单实例入栈：防止重复点击同一 Tab 造成回退栈膨胀
                        launchSingleTop = true
                    }
                }
            )
        }
    }
}