package com.catcatch.ui.navigation

// Box：内容承载容器（此处仅用于应用内边距，不需要额外对齐能力）
import androidx.compose.foundation.layout.Box
// fillMaxSize：内容区铺满可用空间
import androidx.compose.foundation.layout.fillMaxSize
// padding：应用 Scaffold 给出的内边距（为底部栏让位）
import androidx.compose.foundation.layout.padding
// Scaffold：提供"内容 + 底部栏"的标准页面骨架
import androidx.compose.material3.Scaffold
// WindowSizeClass：窗口尺寸分级（Compact/Medium/Expanded）
import androidx.compose.material3.windowsizeclass.WindowSizeClass
// Composable：标记可组合函数
import androidx.compose.runtime.Composable
// Modifier：布局修饰
import androidx.compose.ui.Modifier
// NavHostController：导航控制器
import androidx.navigation.NavHostController

/**
 * 自适应导航外壳
 *
 * 当前策略：始终使用底部 NavigationBar。
 *
 * 为什么保留 WindowSizeClass 参数而不使用：
 * 这是为后续"按窗口宽度切换导航形态"预留的扩展点。
 * 目前产品只面向手机竖屏使用场景（浏览器 + 下载列表都是纵向为主），
 * 底部栏在该形态下体验最佳，因此暂不启用侧栏分支；
 * 但外壳的签名已按自适应形态设计好，未来只需在内部增加
 * "Compact → BottomNavBar / Medium 及以上 → NavigationRailContent"的分支即可，
 * 调用方（MainScreen）无需改动。
 *
 * 职责边界：
 * 本组件只负责"导航外壳骨架"（底部栏 + 内容内边距），
 * 不关心具体页面内容与路由注册——这些由 MainScreen 通过 content 槽位传入，
 * 从而让外壳可以独立演进而不影响业务页面。
 *
 * 内边距处理说明：
 * Scaffold 会通过 innerPadding 告知底部栏占用的高度，
 * 必须把它应用到内容区，否则列表最后几项会被底部栏遮挡
 * （这是 Compose 中 Scaffold 使用最常见的疏漏点）。
 *
 * @param windowSizeClass 窗口尺寸分级（当前保留未用，为自适应扩展预留）
 * @param navController 导航控制器
 * @param tabs 一级导航项列表
 * @param activeTaskCount 进行中的任务数（用于下载项徽标）
 * @param content 页面内容槽位（通常为 NavHost）
 */
@Composable
fun AdaptiveNavigation(
    windowSizeClass: WindowSizeClass,
    navController: NavHostController,
    tabs: List<Screen>,
    activeTaskCount: Int,
    content: @Composable () -> Unit
) {
    Scaffold(
        bottomBar = {
            // 底部导航栏：由外壳统一挂载，保证所有页面共享同一份导航状态
            BottomNavBar(
                navController = navController,
                tabs = tabs,
                activeTaskCount = activeTaskCount
            )
        }
    ) { innerPadding ->
        // 内容区：铺满可用空间并让出底部栏高度，避免内容被遮挡
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            content()
        }
    }
}