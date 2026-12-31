package com.catcatch.ui.components

// RowScope：actions 槽位的作用域，使操作按钮可使用 Row 的布局修饰（如 weight/align）
import androidx.compose.foundation.layout.RowScope
// ExperimentalMaterial3Api：TopAppBar 在 Material3 中仍属实验性 API，需要显式声明
import androidx.compose.material3.ExperimentalMaterial3Api
// MaterialTheme：读取主题字体与配色
import androidx.compose.material3.MaterialTheme
// Text：默认标题文字
import androidx.compose.material3.Text
// TopAppBar：Material3 顶部应用栏
import androidx.compose.material3.TopAppBar
// TopAppBarDefaults：提供标题栏的默认配色工厂
import androidx.compose.material3.TopAppBarDefaults
// Composable：标记可组合函数
import androidx.compose.runtime.Composable
// Modifier：布局修饰
import androidx.compose.ui.Modifier

/**
 * 统一的透明标题栏（纯文字标题版本）
 *
 * 为什么自建一层包装而不直接在业务里用 TopAppBar：
 * 1. 统一视觉：全应用所有页面共用同一套标题字号、背景透明度与前景色，
 *    避免各页面各写一遍 colors 导致风格漂移；
 * 2. 收敛实验性 API：@OptIn(ExperimentalMaterial3Api::class) 只在这里出现一次，
 *    业务代码不必到处标注；
 * 3. 语义化命名：CatCatchTopAppBar 一眼可知是本应用统一标题栏。
 *
 * 视觉设计说明：
 * - containerColor 用 surface 的 90% 透明度：内容滚动到标题栏下方时，
 *   能透出一点点模糊的内容轮廓，形成"毛玻璃"观感而非生硬的分割线；
 *   之所以不用真正的模糊（blur），是因为模糊在低端机上的渲染开销较高，
 *   而 90% 透明度已能达成近似效果；
 * - 标题使用 titleMedium 而非 headline：本应用标题栏主要起"页面定位"作用，
 *   信息主体在下方列表，过大的标题会挤占垂直空间。
 *
 * @param title 标题文本
 * @param modifier 外部布局修饰
 * @param navigationIcon 左侧导航图标槽位（如返回键），默认空实现表示不显示
 * @param actions 右侧操作按钮槽位，默认空实现表示无操作
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CatCatchTopAppBar(
    title: String,
    modifier: Modifier = Modifier,
    navigationIcon: @Composable () -> Unit = {},
    actions: @Composable RowScope.() -> Unit = {}
) {
    TopAppBar(
        title = {
            Text(
                text = title,
                // 中等标题字号：既能标识页面，又不侵占内容区
                style = MaterialTheme.typography.titleMedium
            )
        },
        modifier = modifier,
        navigationIcon = navigationIcon,
        actions = actions,
        // 统一配色：半透明背景 + 标准前景色，保证深浅色模式下都有足够对比度
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.9f),
            titleContentColor = MaterialTheme.colorScheme.onSurface
        )
    )
}

/**
 * 支持自定义标题内容的透明标题栏（重载版本）
 *
 * 存在意义：有些页面标题不只是纯文字，例如：
 * - 浏览器页需要"标题 + 当前域名"双行显示；
 * - 下载页需要"标题 + 任务计数徽标"组合；
 * - 某些页面标题需要可点击（如点击标题回到顶部或切换站点）。
 * 这些场景无法用 String 表达，因此提供接收 @Composable 的重载。
 *
 * 两个重载的取舍：Kotlin 允许按参数类型区分重载（String vs @Composable 函数），
 * 调用方按需选择即可，不必为一个参数差异写两套完全不同名字的 API。
 * 两版的配色逻辑保持一致，确保切换标题形态时视觉不跳变。
 *
 * @param title 自定义标题内容（可组合槽位）
 * @param modifier 外部布局修饰
 * @param navigationIcon 左侧导航图标槽位
 * @param actions 右侧操作按钮槽位
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CatCatchTopAppBar(
    title: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    navigationIcon: @Composable () -> Unit = {},
    actions: @Composable RowScope.() -> Unit = {}
) {
    TopAppBar(
        title = title,
        modifier = modifier,
        navigationIcon = navigationIcon,
        actions = actions,
        // 与纯文字版本保持完全一致的配色，避免两种标题形态看起来像两个组件
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.9f),
            titleContentColor = MaterialTheme.colorScheme.onSurface
        )
    )
}