package com.catcatch.ui

// Intent：接收外部唤起的意图（Deep Link / 分享）
import android.content.Intent
// Bundle：Activity 生命周期回调的保存状态容器
import android.os.Bundle
// ComponentActivity：Compose 推荐的 Activity 基类
import androidx.activity.ComponentActivity
// setContent：把 Compose 内容挂载到 Activity
import androidx.activity.compose.setContent
// enableEdgeToEdge：启用边到边显示，让内容延伸到系统栏后方
import androidx.activity.enableEdgeToEdge
// isSystemInDarkTheme：读取系统深色模式状态（跟随系统时使用）
import androidx.compose.foundation.isSystemInDarkTheme
// fillMaxSize：根 Surface 铺满屏幕
import androidx.compose.foundation.layout.fillMaxSize
// MaterialTheme：读取主题背景色
import androidx.compose.material3.MaterialTheme
// Surface：根容器，提供统一背景色避免首帧透出窗口底色
import androidx.compose.material3.Surface
// ExperimentalMaterial3WindowSizeClassApi：窗口尺寸分级 API 仍属实验性
import androidx.compose.material3.windowsizeclass.ExperimentalMaterial3WindowSizeClassApi
// calculateWindowSizeClass：根据当前窗口计算尺寸分级
import androidx.compose.material3.windowsizeclass.calculateWindowSizeClass
// collectAsState：把配置 Flow 转为 Compose 状态
import androidx.compose.runtime.collectAsState
// getValue：委托属性读取状态
import androidx.compose.runtime.getValue
// Modifier：布局修饰
import androidx.compose.ui.Modifier
// CatCatchApp：Application 实例，用于暂存待处理的 Deep Link 数据
import com.catcatch.CatCatchApp
// DeepLinkData：Deep Link 解析后的标准化数据结构
import com.catcatch.DeepLinkData
// SettingsRepository：读取深色模式配置
import com.catcatch.data.repository.SettingsRepository
// MainScreen：主界面容器
import com.catcatch.ui.navigation.MainScreen
// CatCatchTheme：应用主题
import com.catcatch.ui.theme.CatCatchTheme
// AndroidEntryPoint：让 Hilt 向本 Activity 注入依赖
import dagger.hilt.android.AndroidEntryPoint
// JSONObject：解析 Deep Link 携带的 headers JSON
import org.json.JSONObject
// Inject：标记注入字段
import javax.inject.Inject

/**
 * 主 Activity（应用唯一入口）
 *
 * 承担的职责：
 * 1. 处理三类外部唤起（自定义 scheme Deep Link、m3u8 直链、系统分享）；
 * 2. 计算窗口尺寸分级并传给主界面，供自适应布局使用；
 * 3. 读取深色模式配置并构建主题，然后挂载 MainScreen。
 *
 * 为什么 Deep Link 数据先存到 Application 而不是直接传给 MainScreen：
 * 外部唤起发生时 Compose 树可能尚未建立（冷启动场景），
 * 此时没有任何可用的接收方；把数据暂存在 Application 的 pendingDeepLink，
 * 等界面就绪后由 ViewModel 主动取走并消费，可同时覆盖"冷启动"与"热启动"两种时机。
 *
 * 安全设计（见 [ALLOWED_HEADERS] 与 [parseHeadersJson]）：
 * Deep Link 属于外部可控输入，若不限制请求头，
 * 恶意链接可借应用身份携带任意请求头访问任意站点（SSRF 风险），
 * 或通过自定义头泄露设备信息。因此这里采用白名单策略：
 * 只放行媒体请求真正需要的少量标准头，其余一律丢弃。
 */
@OptIn(ExperimentalMaterial3WindowSizeClassApi::class)
@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    companion object {
        /**
         * Deep Link 允许传入的 HTTP 请求头白名单
         *
         * 白名单依据：这些头是绕过防盗链与拿到正确媒体内容的最小必要集合——
         * - referer / origin：绝大多数站点校验来源，缺一不可；
         * - user-agent：部分站点按 UA 下发不同清晰度；
         * - accept / accept-language / accept-encoding：内容协商相关；
         * - connection：连接控制，个别老站点需要。
         * 刻意排除 cookie / authorization 等敏感头：
         * 它们携带身份凭证，一旦通过链接传播等同于凭证泄露。
         */
        private val ALLOWED_HEADERS = setOf(
            "referer", "origin", "user-agent",
            "accept", "accept-language", "accept-encoding",
            "connection"
        )
    }

    // 设置仓库：用于读取深色模式配置（配置变化会驱动主题重建）
    @Inject
    lateinit var settingsRepository: SettingsRepository

    /**
     * Activity 创建回调
     *
     * @param savedInstanceState 保存的实例状态（本应用无需恢复额外状态）
     */
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // 启用边到边：让内容延伸到状态栏/导航栏后方，配合主题实现沉浸式观感
        enableEdgeToEdge()

        // 处理 Deep Link（冷启动路径）
        handleDeepLink(intent)

        setContent {
            // 计算当前窗口尺寸分级：随窗口变化自动重算，供自适应导航使用
            val windowSizeClass = calculateWindowSizeClass(this)
            // 初始值取深色模式（2），与 AppPreferences 默认值保持一致，避免首帧闪白
            val darkMode by settingsRepository.darkMode.collectAsState(initial = 2)

            // 配置值到实际主题的映射：
            // 1 = 强制浅色，2 = 强制深色，其他（0）= 跟随系统
            val darkTheme = when (darkMode) {
                1 -> false
                2 -> true
                else -> isSystemInDarkTheme()
            }

            CatCatchTheme(darkTheme = darkTheme) {
                // 根 Surface：用主题背景色兜底，避免首帧透出窗口默认底色
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    MainScreen(windowSizeClass = windowSizeClass)
                }
            }
        }
    }

    /**
     * 新意图回调（热启动路径）
     *
     * 应用已在运行时被外部再次唤起（如从浏览器再次分享）不会走 onCreate，
     * 而是回调这里；若在此不处理，用户会看到应用被切到前台却毫无反应。
     *
     * @param intent 新的意图
     */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleDeepLink(intent)
    }

    /**
     * 处理 Deep Link Intent
     * 支持: catcatch://add?url=...&title=...&headers=...&silent=true
     * 支持: ACTION_SEND（浏览器分享）
     *
     * 三类入口的处理差异：
     * 1. ACTION_SEND：浏览器"分享页面"通常把标题与链接拼在一段文本里，
     *    需要用正则从文本中抽取 URL；标题取 EXTRA_SUBJECT；
     * 2. catcatch://add：结构化参数，字段清晰，但必须校验 URL 协议，
     *    防止 file:// 或 javascript: 之类的危险 scheme 被当作媒体地址；
     * 3. http/https：外部应用直接把 .m3u8 链接丢过来，
     *    这里只接受 m3u8（本应用的核心能力），其他网页链接忽略。
     *
     * 所有分支都只做"解析 + 暂存"，不在此处启动下载：
     * 因为此时界面可能未就绪，业务动作应交给 ViewModel 在合适时机执行。
     *
     * @param intent 待处理的意图，null 时直接返回
     */
    private fun handleDeepLink(intent: Intent?) {
        if (intent == null) return

        // 处理 ACTION_SEND（浏览器分享）
        if (intent.action == Intent.ACTION_SEND && intent.type == "text/plain") {
            val sharedText = intent.getStringExtra(Intent.EXTRA_TEXT) ?: return
            // 从分享文本中抽取链接（文本可能形如"标题 https://..."）
            val url = extractUrl(sharedText)
            // 只接受 http/https：分享文本里也可能出现非网页链接
            if (url != null && (url.startsWith("http://") || url.startsWith("https://"))) {
                val title = intent.getStringExtra(Intent.EXTRA_SUBJECT) ?: ""
                val app = application as CatCatchApp
                // 暂存到 Application，等界面就绪后由 ViewModel 消费
                app.pendingDeepLink = DeepLinkData(url, title, emptyMap(), false)
            }
            return
        }

        // 处理 Deep Link URI：无 data 则不是 URI 唤起
        val uri = intent.data ?: return

        when (uri.scheme) {
            // 自定义 scheme：catcatch://add?...
            "catcatch" -> {
                when (uri.host) {
                    "add" -> {
                        val url = uri.getQueryParameter("url") ?: return
                        // 协议校验：仅允许 http/https，阻断危险 scheme
                        if (!url.startsWith("http://") && !url.startsWith("https://")) return
                        val title = uri.getQueryParameter("title") ?: ""
                        val headersParam = uri.getQueryParameter("headers") ?: ""
                        // 请求头经白名单过滤后才会被采用
                        val headers = parseHeadersJson(headersParam)
                        // silent=true 表示静默提交（不弹界面、不询问，直接建任务）
                        val silent = uri.getQueryParameter("silent") == "true"
                        val app = application as CatCatchApp
                        app.pendingDeepLink = DeepLinkData(url, title, headers, silent)
                    }
                }
            }
            // 外部直接以网页链接唤起：只接受 m3u8 地址
            "http", "https" -> {
                val url = uri.toString()
                // 同时兼容 "xxx.m3u8" 与 "xxx.m3u8?token=..." 两种形态
                if (!url.endsWith(".m3u8", ignoreCase = true) &&
                    !url.contains(".m3u8?", ignoreCase = true)) return
                val app = application as CatCatchApp
                app.pendingDeepLink = DeepLinkData(url, "", emptyMap(), false)
            }
        }
    }

    /**
     * 从分享文本中提取 URL
     * 浏览器分享的内容可能是 "标题 https://example.com/video.m3u8" 或纯 URL
     *
     * 处理策略：
     * 1. 先判断整段文本是否本身就是 URL（最常见情况，可直接返回，避免正则开销）；
     * 2. 否则用非贪婪匹配 \S+ 抽取第一段连续非空白字符作为候选 URL。
     *    选择 \S+ 而非更严格的 URL 正则，是因为媒体链接常带大量查询参数，
     *    严格正则反而容易在第一个特殊字符处提前截断。
     *
     * @param text 分享文本
     * @return 抽取到的 URL，未找到时返回 null
     */
    private fun extractUrl(text: String): String? {
        val trimmed = text.trim()
        if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) {
            return trimmed
        }
        val urlPattern = Regex("https?://\\S+")
        return urlPattern.find(trimmed)?.value
    }

    /**
     * 解析 headers JSON 格式
     * 支持: {"origin":"...","referer":"..."}
     * 仅允许安全的请求头，防止 SSRF/信息泄露
     *
     * 多重校验顺序（先廉价后昂贵）：
     * 1. 空串直接返回；
     * 2. 首尾必须是 { }，快速排除明显非 JSON 的输入；
     * 3. 解析后逐项比对白名单（小写比对，避免大小写绕过）；
     * 4. 过滤空键/空值，防止产生非法请求头。
     *
     * 使用 LinkedHashMap 而非普通 map：
     * 保持调用方传入的键顺序，便于排查问题时日志可读、也避免每次运行顺序随机。
     *
     * @param json 原始 headers JSON 字符串
     * @return 过滤后的安全请求头映射，非法输入返回空映射
     */
    private fun parseHeadersJson(json: String): Map<String, String> {
        if (json.isBlank()) return emptyMap()

        val trimmed = json.trim()
        if (!trimmed.startsWith("{") || !trimmed.endsWith("}")) return emptyMap()

        return try {
            val jsonObject = JSONObject(trimmed)
            val map = LinkedHashMap<String, String>()
            jsonObject.keys().forEach { key ->
                // 白名单校验：转小写后比对，不在名单内的头直接跳过
                val lowerKey = key.lowercase()
                if (lowerKey !in ALLOWED_HEADERS) return@forEach
                val value = jsonObject.optString(key)
                if (key.isNotBlank() && value.isNotBlank()) {
                    map[key] = value
                }
            }
            map
        } catch (e: Exception) {
            // 解析失败视为无请求头：宁可少带头（可能失败重试），也不能因异常崩溃
            emptyMap()
        }
    }
}