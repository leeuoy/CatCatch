package com.catcatch.ui.navigation

// fillMaxSize：让 NavHost 铺满内容区
import androidx.compose.foundation.layout.fillMaxSize
// WindowSizeClass：窗口尺寸分级，由 Activity 计算后传入
import androidx.compose.material3.windowsizeclass.WindowSizeClass
// Composable：标记可组合函数
import androidx.compose.runtime.Composable
// collectAsState：把 Flow 转为 Compose 状态，触发自动重组
import androidx.compose.runtime.collectAsState
// derivedStateOf：从已有状态派生出新状态，避免不必要的重组
import androidx.compose.runtime.derivedStateOf
// getValue：配合委托属性读取状态值
import androidx.compose.runtime.getValue
// remember：在重组之间保持派生状态实例（key 变化时重建）
import androidx.compose.runtime.remember
// Modifier：布局修饰
import androidx.compose.ui.Modifier
// DisposableEffect：主界面销毁时释放 WebView 仓库
import androidx.compose.runtime.DisposableEffect
// hiltViewModel：从 Hilt 作用域获取 ViewModel 实例
import androidx.hilt.navigation.compose.hiltViewModel
// NavHost：路由宿主，承载各页面
import androidx.navigation.compose.NavHost
// composable：注册单个路由与对应页面
import androidx.navigation.compose.composable
// rememberNavController：创建并记住导航控制器
import androidx.navigation.compose.rememberNavController
// TaskStatus：任务状态枚举，用于统计"进行中"任务数
import com.catcatch.domain.model.TaskStatus
// BrowserScreen：浏览器页
import com.catcatch.ui.browser.BrowserScreen
// BrowserWebViewStore：跨页面保留 WebView 的仓库（切 Tab 回来不刷新页面）
import com.catcatch.ui.browser.BrowserWebViewStore
// BrowserViewModel：浏览器页 ViewModel（在此提升作用域）
import com.catcatch.ui.browser.BrowserViewModel
// DownloadScreen：下载列表页
import com.catcatch.ui.download.DownloadScreen
// HomeScreen：主页
import com.catcatch.ui.home.HomeScreen
// HomeViewModel：主页 ViewModel（在此提升作用域，供主页与下载页共享）
import com.catcatch.ui.home.HomeViewModel
// SettingsScreen：设置页
import com.catcatch.ui.settings.SettingsScreen

/**
 * 主界面容器（应用的一级导航与路由注册中心）
 *
 * 职责：
 * 1. 创建导航控制器并注册四个一级路由；
 * 2. 把跨页面共享的 ViewModel 提升到本层，避免页面切换导致状态丢失；
 * 3. 计算"进行中任务数"并下发给导航外壳，用于下载 Tab 的徽标。
 *
 * ViewModel 作用域提升的关键原因：
 * - HomeViewModel 被 HomeScreen 与 DownloadScreen 共用：
 *   若在各自页面内用 hiltViewModel() 获取，Navigation 会按目的地各自创建实例，
 *   导致"主页提交任务"与"下载页观察任务"操作的是两份互不相通的状态；
 *   在本层获取一次再显式传入，两个页面就能共享同一份任务列表。
 * - BrowserViewModel 在本层获取：
 *   Navigation 在切换 Tab 时默认会销毁离开的页面，
 *   若浏览器状态随页面销毁，用户切到下载页再切回来时所有标签页都会丢失，
 *   这会直接破坏"边浏览边下载"的核心使用流。
 *
 * 徽标计数使用 derivedStateOf 的原因：
 * 任务列表会因下载进度高频更新（每秒多次），
 * 若直接在组合体内 count，每次进度变化都会导致整个 MainScreen 重组；
 * derivedStateOf 只在"计数结果变化"时才通知下游，
 * 从而把高频的进度更新与低频的导航栏重组隔离开。
 *
 * @param windowSizeClass 窗口尺寸分级，透传给导航外壳
 */
@Composable
fun MainScreen(
    windowSizeClass: WindowSizeClass
) {
    // 导航控制器：在重组间保持同一实例
    val navController = rememberNavController()
    // 一级导航项：顺序即底部栏的展示顺序（主页 → 浏览器 → 下载 → 设置）
    val tabs = listOf(Screen.Home, Screen.Browser, Screen.Downloads, Screen.Settings)

    // 共享 ViewModel，避免重复创建导致 Deep Link 数据被多次处理
    val sharedViewModel: HomeViewModel = hiltViewModel()
    // 浏览器 ViewModel，提升到 MainScreen 级别避免切换 tab 时丢失标签状态
    val sharedBrowserViewModel: BrowserViewModel = hiltViewModel()
    // WebView 保留仓库：放在 MainScreen 这一层，使其生命周期与主界面一致。
    // 切到「主页/下载/设置」时浏览器页会被 NavHost 销毁，WebView 实例由本仓库保活；
    // 切回浏览器时直接挂回新容器，不再重新加载页面（避免"每次切回都强制刷新一次"）
    val browserWebViewStore = remember { BrowserWebViewStore() }
    // 主界面离开组合（Activity 销毁 / 配置变更重建）时销毁仓库里全部 WebView：
    // WebView 持有大量原生内存，若不在此释放会造成泄漏；
    // 同时避免新 Activity 复用持有旧 Activity Context 的 WebView
    DisposableEffect(Unit) {
        onDispose { browserWebViewStore.destroyAll() }
    }
    // 订阅任务列表状态：用于统计进行中任务数量
    val taskListState by sharedViewModel.taskListState.collectAsState()
    // 进行中任务计数：派生状态，仅在计数真正变化时才触发导航栏重组
    val activeTaskCount by remember(taskListState) {
        derivedStateOf {
            // 四类"尚未结束且仍在推进"的状态都计入：等待、下载、合并、转码
            taskListState.tasks.count {
                it.status == TaskStatus.DOWNLOADING || it.status == TaskStatus.PENDING ||
                    it.status == TaskStatus.MERGING || it.status == TaskStatus.TRANSCODING
            }
        }
    }

    AdaptiveNavigation(
        windowSizeClass = windowSizeClass,
        navController = navController,
        tabs = tabs,
        activeTaskCount = activeTaskCount
    ) {
        NavHost(
            navController = navController,
            // 启动页：主页（用户打开应用即可提交链接）
            startDestination = Screen.Home.route,
            modifier = Modifier.fillMaxSize()
        ) {
            // 主页：传入共享的 HomeViewModel
            composable(Screen.Home.route) { HomeScreen(viewModel = sharedViewModel) }
            // 浏览器：传入提升作用域的 BrowserViewModel（保证切 Tab 不丢标签）
            // 以及 MainScreen 持有的 WebView 仓库（保证切 Tab 回来不重新加载页面）
            composable(Screen.Browser.route) {
                BrowserScreen(viewModel = sharedBrowserViewModel, webViewStore = browserWebViewStore)
            }
            // 下载列表：复用同一个 HomeViewModel，与主页共享任务数据
            composable(Screen.Downloads.route) { DownloadScreen(viewModel = sharedViewModel) }
            // 设置页：内部自行获取 SettingsViewModel，无需外部传入
            composable(Screen.Settings.route) { SettingsScreen() }
        }
    }
}