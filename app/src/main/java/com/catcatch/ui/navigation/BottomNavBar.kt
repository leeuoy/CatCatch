package com.catcatch.ui.navigation

// Alignment：内容对齐方式（图标在导航项内居中）
import androidx.compose.ui.Alignment
// background：绘制背景色（底部栏统一底色，避免出现黑色条带）
import androidx.compose.foundation.background
// clickable：点击处理（替代 NavigationBarItem，避免其内置最小高度撑高底栏）
import androidx.compose.foundation.clickable
// RoundedCornerShape：圆角形状（选中态胶囊底色使用胶囊圆角）
import androidx.compose.foundation.shape.RoundedCornerShape
// Box：层叠布局容器（底部栏根容器 / 导航项内的胶囊底与图标叠放）
import androidx.compose.foundation.layout.Box
// Row：水平布局容器（横向排列各个导航项）
import androidx.compose.foundation.layout.Row
// fillMaxHeight：导航项占满底栏内容高度，保证整块区域可点击
import androidx.compose.foundation.layout.fillMaxHeight
// fillMaxWidth：底部栏铺满屏幕宽度
import androidx.compose.foundation.layout.fillMaxWidth
// height：固定高度修饰符（压缩底栏内容区高度）
import androidx.compose.foundation.layout.height
// navigationBarsPadding：为系统手势条/导航栏预留安全区，同时让底色延伸到底部
import androidx.compose.foundation.layout.navigationBarsPadding
// size：固定尺寸（图标尺寸）
import androidx.compose.foundation.layout.size
// width：固定宽度（选中态胶囊宽度）
import androidx.compose.foundation.layout.width
// Badge：数字徽标（用于显示进行中的任务数）
import androidx.compose.material3.Badge
// BadgedBox：为图标叠加徽标的容器
import androidx.compose.material3.BadgedBox
// Icon：导航项图标
import androidx.compose.material3.Icon
// MaterialTheme：读取主题配色（图标着色与底栏底色）
import androidx.compose.material3.MaterialTheme
// Text：徽标数字
import androidx.compose.material3.Text
// Composable：标记可组合函数
import androidx.compose.runtime.Composable
// Modifier：布局修饰
import androidx.compose.ui.Modifier
// Color：颜色类型（未选中态胶囊使用透明色）
import androidx.compose.ui.graphics.Color
// Role：无障碍语义角色（Tab 角色便于读屏识别"标签页"语义）
import androidx.compose.ui.semantics.Role
// dp：尺寸单位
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
 * 底部导航栏组件（紧凑布局版本）
 *
 * 适用场景：
 * 由 AdaptiveNavigation 在窗口宽度为 Compact（手机竖屏）时选用。
 * 手机竖屏垂直空间宝贵，因此这里不使用 Material3 的 NavigationBar，
 * 而是自绘一条更矮的底栏（内容区 40dp）。
 *
 * 为什么不用 NavigationBar：
 * 1. NavigationBar 的容器高度（80dp）与内部 windowInsetsPadding 耦合在一起：
 *    我们上次把总高度压到 56dp 后，系统导航栏/手势条的内边距（通常 24~48dp）
 *    会从这 56dp 里直接扣掉，真正留给图标的只剩很矮的一条，
 *    剩下的内边距区域呈现为大片"黑边"；
 * 2. NavigationBarItem 内部还会施加最小可点击高度约束，进一步阻止压缩。
 *
 * 因此这里改为：
 * - 外层 Box 负责底色与 navigationBarsPadding()：
 *   内边距加在"背景之下"，系统栏区域同样填充底栏底色，不再出现黑色条带；
 * - 内层 Row 固定 height(40.dp)：这是"图标可见区"的真实高度，
 *   不随系统导航方式（手势/三键）变化而被压缩；
 * - 选中态用 44x28dp 胶囊底色 + 主色图标表达，未选中用次要文字色。
 *
 * 其他实现要点：
 * 1. 选中态判断用 destination.hierarchy 而非直接比较 route：
 *    当某个 Tab 内部还有子路由时，hierarchy 会包含整条父链，
 *    从而保证在子页面时父 Tab 仍高亮；
 * 2. 导航时设置 launchSingleTop = true：
 *    避免用户反复点击同一 Tab 时在回退栈中堆叠多个相同页面实例；
 * 3. 徽标只在"下载"Tab 且存在进行中任务时显示；
 * 4. 只显示图标不显示文字：图标语义已足够明确，
 *    文字仍通过 contentDescription 保留给无障碍服务。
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

    // 底部栏根容器：
    // 先铺底色再应用 navigationBarsPadding，保证系统导航栏/手势条区域与底栏同色，
    // 不会出现一条突兀的黑色空白带
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surface)
            .navigationBarsPadding()
    ) {
        // 图标可见区：固定 40dp，只容纳 28dp 选中胶囊与 22dp 图标，
        // 上下各留 6dp 呼吸空间，不再有大量空白/黑边
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(40.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            tabs.forEach { screen ->
                // 用层级链路判断选中：只要当前页面的父链中包含该 Tab 的路由即视为选中
                val selected = currentDestination?.hierarchy?.any { it.route == screen.route } == true
                // 图标着色：选中用主色强调，未选中用次要文字色降低视觉权重
                val iconTint = if (selected) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                }

                // 单个导航项：占满等分宽度与内容高度，整块区域都可点击
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clickable(
                            role = Role.Tab,
                            onClick = {
                                navController.navigate(screen.route) {
                                    // 单实例入栈：防止重复点击同一 Tab 造成回退栈膨胀
                                    launchSingleTop = true
                                }
                            }
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    // 选中态胶囊底色：44x28dp，比默认 64x32dp 更窄更矮，契合 40dp 内容区
                    Box(
                        modifier = Modifier
                            .width(44.dp)
                            .height(28.dp)
                            .background(
                                color = if (selected) {
                                    MaterialTheme.colorScheme.secondaryContainer
                                } else {
                                    // 未选中不绘制底色，保持透明
                                    Color.Transparent
                                },
                                shape = RoundedCornerShape(14.dp)
                            )
                    )

                    // 图标本体（下载 Tab 有进行中任务时叠加数字徽标）
                    if (screen == Screen.Downloads && activeTaskCount > 0) {
                        BadgedBox(
                            badge = {
                                Badge {
                                    // 超过 99 统一显示 "99+"：三位数会撑宽徽标并挤压图标
                                    Text(text = if (activeTaskCount > 99) "99+" else "$activeTaskCount")
                                }
                            }
                        ) {
                            Icon(
                                imageVector = screen.icon,
                                contentDescription = screen.title,
                                modifier = Modifier.size(22.dp),
                                tint = iconTint
                            )
                        }
                    } else {
                        Icon(
                            imageVector = screen.icon,
                            contentDescription = screen.title,
                            modifier = Modifier.size(22.dp),
                            tint = iconTint
                        )
                    }
                }
            }
        }
    }
}