package com.catcatch.ui.navigation

// Icons：Compose 内置图标集合的入口对象
import androidx.compose.material.icons.Icons
// 四个填充风格图标：分别对应主页、浏览器、下载、设置
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Settings
// ImageVector：矢量图标类型，导航项用它承载图标资源
import androidx.compose.ui.graphics.vector.ImageVector

/**
 * 底部导航 Tab 定义（应用一级导航目的地）
 *
 * 采用 sealed class + data object 而非 enum 的原因：
 * 1. 每个导航项需要携带三个不同类型的信息（路由、显示名、图标），
 *    enum 的构造函数虽也能携带，但 enum 常量在序列化与反射场景下更受限；
 * 2. sealed class 的 data object 具备稳定的 equals/hashCode，
 *    在 Compose 中比较导航项时不会出现意外的不相等；
 * 3. sealed 约束保证所有导航目的地都在本文件内穷举，
 *    后续若新增页面，when 分支编译期即可提示遗漏。
 *
 * 路由命名统一使用小写短名（home/browser/downloads/settings），
 * 与 Navigation 组件的 route 字符串直接对应，避免维护额外的映射表。
 *
 * @param route 导航路由唯一标识，用于 Navigation 组件跳转
 * @param title 底部导航栏显示的文案
 * @param icon 底部导航栏显示的图标
 */
sealed class Screen(val route: String, val title: String, val icon: ImageVector) {
    /** 主页：任务列表、新建任务入口，是应用的核心工作区 */
    data object Home : Screen("home", "主页", Icons.Filled.Home)
    /** 浏览器：内置 WebView 与媒体嗅探入口，用于抓取网页中的视频地址 */
    data object Browser : Screen("browser", "窗口", Icons.Filled.Public)
    /** 下载：下载任务管理页（列表、进度、批量操作） */
    data object Downloads : Screen("downloads", "下载", Icons.Filled.Download)
    /** 设置：全局配置、存储位置、嗅探策略、缓存清理等 */
    data object Settings : Screen("settings", "设置", Icons.Filled.Settings)
}