package com.catcatch.ui.browser.model

// SniffState：嗅探状态枚举，标签页用它记录当前嗅探进展
import com.catcatch.ui.browser.SniffState
// UUID：用于生成标签页唯一标识
import java.util.UUID

/**
 * 浏览器标签页数据模型（不可变）
 *
 * 设计要点：
 * 1. 采用 data class + 全量默认值，保证任何字段缺失时都能构造出合法的"新标签页"；
 * 2. 所有字段均为 val，配合 copy() 实现不可变更新：
 *    Compose 通过引用相等判断是否重组，未变化的标签页可直接跳过渲染，
 *    在多标签场景下能显著减少无效重组；
 * 3. 嗅探相关状态（sniffedLinks/sniffState/sniffProgress/sniffFailureReason）
 *    放在标签内部而非全局，是因为每个标签的页面内容独立，
 *    用户在标签 A 抓到的链接不应出现在标签 B 的嗅探面板中。
 *
 * @param id 标签页唯一标识，默认随机 UUID（新建标签无需调用方指定）
 * @param url 当前页面地址，空串表示尚未导航（即"新标签页"）
 * @param title 页面标题，由 WebView 回调更新
 * @param isLoading 是否正在加载页面，用于控制进度条与刷新按钮状态
 * @param canGoBack 是否可后退，由 WebView 的 canGoBack 同步而来
 * @param canGoForward 是否可前进，由 WebView 的 canGoForward 同步而来
 * @param isBookmarked 当前页面是否已被收藏，用于星标图标状态
 * @param sniffedLinks 该标签页嗅探到的媒体链接列表
 * @param sniffState 嗅探状态机当前所处状态
 * @param sniffProgress 嗅探进度文案（如"正在解析链接..."、"发现 3 个链接"）
 * @param sniffFailureReason 嗅探失败原因，非空时界面展示提示
 */
data class Tab(
    val id: String = UUID.randomUUID().toString(),
    val url: String = "",
    val title: String = "新标签页",
    val isLoading: Boolean = false,
    val canGoBack: Boolean = false,
    val canGoForward: Boolean = false,
    val isBookmarked: Boolean = false,
    val sniffedLinks: List<SniffedLink> = emptyList(),
    val sniffState: SniffState = SniffState.IDLE,
    val sniffProgress: String = "",
    val sniffFailureReason: String = ""
) {
    /**
     * 是否是新标签页（URL 为空）
     *
     * 判定依据用 url 而非 title：
     * title 在页面加载过程中会被 WebView 多次改写，
     * 而 url 只有在真正发生导航后才会变化，是更可靠的"是否已导航"标志。
     */
    val isNewTab: Boolean
        get() = url.isEmpty()

    /**
     * 获取显示用的标题
     *
     * 三级回退策略：
     * 1. 新标签页 → 固定显示"新标签页"；
     * 2. 已导航但标题为空（页面尚未回调标题）→ 回退显示 URL，
     *    保证标签栏不出现空白项；
     * 3. 有标题 → 直接显示标题。
     */
    val displayTitle: String
        get() = if (isNewTab) "新标签页" else title.ifEmpty { url }
}