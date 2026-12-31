package com.catcatch.ui.settings

// clickable：整行卡片点击展开下拉菜单
import androidx.compose.foundation.clickable
// Arrangement：LazyColumn 项间距
import androidx.compose.foundation.layout.Arrangement
// Box：加载中/空态的居中容器，以及下拉菜单的锚点容器
import androidx.compose.foundation.layout.Box
// Column：页面纵向排布
import androidx.compose.foundation.layout.Column
// Row：单行域名配置的横向排布（图标 + 文案 + 当前模式）
import androidx.compose.foundation.layout.Row
// Spacer：组件之间的间隔
import androidx.compose.foundation.layout.Spacer
// fillMaxSize：加载态/空态占满整页以居中
import androidx.compose.foundation.layout.fillMaxSize
// fillMaxWidth：列表项铺满宽度
import androidx.compose.foundation.layout.fillMaxWidth
// height：预留的间距高度（本文件未直接使用，保留导入）
import androidx.compose.foundation.layout.height
// padding：内边距
import androidx.compose.foundation.layout.padding
// size：图标尺寸
import androidx.compose.foundation.layout.size
// width：Spacer 的宽度
import androidx.compose.foundation.layout.width
// LazyColumn：域名配置列表（可能较长，需懒加载）
import androidx.compose.foundation.lazy.LazyColumn
// items：按列表数据批量生成项
import androidx.compose.foundation.lazy.items
// Icons：图标集入口
import androidx.compose.material.icons.Icons
// ArrowBack：返回箭头（自动镜像，适配 RTL 语言）
import androidx.compose.material.icons.automirrored.filled.ArrowBack
// Public：地球图标，标识"域名"语义
import androidx.compose.material.icons.filled.Public
// Card：单行域名配置的卡片容器
import androidx.compose.material3.Card
// CircularProgressIndicator：首次加载时的转圈指示器
import androidx.compose.material3.CircularProgressIndicator
// DropdownMenu：嗅探模式选择弹层
import androidx.compose.material3.DropdownMenu
// DropdownMenuItem：弹层中的单个模式选项
import androidx.compose.material3.DropdownMenuItem
// ExperimentalMaterial3Api：TopAppBar 等组件仍属实验性 API
import androidx.compose.material3.ExperimentalMaterial3Api
// Icon：图标绘制
import androidx.compose.material3.Icon
// IconButton：返回按钮容器
import androidx.compose.material3.IconButton
// MaterialTheme：读取字体与配色
import androidx.compose.material3.MaterialTheme
// Text：各类文本
import androidx.compose.material3.Text
// TopAppBar：页面顶部标题栏
import androidx.compose.material3.TopAppBar
// Composable：标记可组合函数
import androidx.compose.runtime.Composable
// LaunchedEffect：页面首次进入时加载数据
import androidx.compose.runtime.LaunchedEffect
// getValue/setValue：委托属性的读写（配合 mutableStateOf）
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
// remember：在重组间保持状态
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
// Alignment：对齐方式
import androidx.compose.ui.Alignment
// Modifier：布局修饰
import androidx.compose.ui.Modifier
// dp：尺寸单位
import androidx.compose.ui.unit.dp

/**
 * 嗅探模式选项表（值 → 展示名）
 *
 * 设计要点：
 * 1. 首项为 "" to "自动（默认）"：
 *    空串代表"未配置/继承全局"，是数据库中的默认存储值，
 *    把它放在第一位可让用户在下拉菜单中第一眼看到"回到默认"的入口；
 * 2. 空串与 "AUTO" 并存并非冗余：
 *    "" 表示"完全不做域名级配置，走全局默认流程"，
 *    而 "AUTO" 表示"明确指定使用自动嗅探策略"；
 *    两者在行为上可能接近，但语义不同——前者可随全局设置变化，后者是固定选择；
 * 3. 用 List<Pair> 而非 enum：
 *    模式标识需要持久化到数据库并可能由外部配置注入（如站点规则里的字符串），
 *    用字符串标识可避免枚举序列化带来的兼容问题（新增模式时旧数据仍可解析）。
 */
private val SNIFF_MODES = listOf(
    "" to "自动（默认）",
    "AUTO" to "自动",
    "NETWORK" to "网络拦截",
    "DOM" to "DOM 监听",
    "DEEP_SCAN" to "深度扫描",
    "DISGUISE" to "伪装"
)

/**
 * 把嗅探模式标识转为展示文案
 *
 * 降级策略：未在选项表中登记的模式（如未来新增但界面未更新）
 * 直接原样展示标识本身，而不是显示"未知"——
 * 原样展示至少能让用户看到实际生效的值，便于排查问题。
 *
 * @param mode 模式标识（可能为空串或未登记的新值）
 * @return 用于界面展示的文案
 */
private fun sniffModeLabel(mode: String): String {
    return SNIFF_MODES.firstOrNull { it.first == mode }?.second
        ?: if (mode.isEmpty()) "自动（默认）" else mode
}

/**
 * 嗅探模式设置页面
 * 按域名分组展示书签，可为每个域名设置默认嗅探模式
 *
 * 为什么按"域名"而非"书签"配置：
 * 嗅探策略本质上是站点适配问题——同一个站点下的不同页面
 * 往往需要相同的嗅探方式（例如某站点统一走 DOM 监听）。
 * 若按书签逐条配置，用户会陷入重复劳动，且同域名不同书签的行为
 * 可能不一致，导致"同一网站有时能嗅探到、有时嗅探不到"的困惑。
 * 因此这里以域名为聚合主体，一次配置对整个域名生效。
 *
 * 数据加载策略：
 * 域名列表来自本地数据库查询（suspend 一次性读取），
 * 属于"进页面时读一次"的快照数据，不采用 Flow 持续观察：
 * 1. 该页面停留时间短，期间书签被外部修改的概率极低；
 * 2. 用本地 state 持有列表便于在修改模式后做乐观更新，
 *    避免每次改动都重新查询数据库、重新分组，减少无谓 IO。
 *
 * 状态管理：
 * - isLoading：区分"正在查询"与"确实没有书签"，两者界面表现完全不同
 *   （转圈 vs 空态提示），若不区分会导致进页面瞬间闪一下空态文案；
 * - domains：域名配置列表，修改模式时通过 copy 局部更新，
 *   保证 LazyColumn 的 key 稳定，避免整列表重组导致滚动位置跳动。
 *
 * @param viewModel 设置页 ViewModel（提供域名查询与批量更新能力）
 * @param onBack 返回上一页的回调
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SniffModeSettingsScreen(
    viewModel: SettingsViewModel,
    onBack: () -> Unit
) {
    // 域名配置列表：初值为空，加载完成后填充
    var domains by remember { mutableStateOf<List<DomainSniffConfig>>(emptyList()) }
    // 加载中标记：初值 true，保证首帧显示转圈而不是空态文案
    var isLoading by remember { mutableStateOf(true) }

    // 以 Unit 为 key：仅在首次进入组合时执行一次，避免每次重组都查库
    LaunchedEffect(Unit) {
        domains = viewModel.getBookmarkDomains()
        // 无论成功与否都结束加载态（查询内部已吞掉异常并返回空列表）
        isLoading = false
    }

    Column(modifier = Modifier.fillMaxSize()) {
        TopAppBar(
            title = { Text("默认嗅探模式") },
            navigationIcon = {
                IconButton(onClick = onBack) {
                    // AutoMirrored 版本会自动适配 RTL 语言（阿拉伯语等从右到左书写）
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                }
            }
        )

        if (isLoading) {
            // 加载态：整页居中转圈
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator()
            }
        } else if (domains.isEmpty()) {
            // 空态：引导用户先去添加书签，而不是显示一片空白
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "暂无书签，请先添加书签",
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                // 项间距 4dp：卡片之间保持轻微分隔，又不会显得松散
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                item {
                    // 顶部说明文案：解释"按域名生效"这一关键规则，
                    // 避免用户误以为只改了当前这一条书签
                    Text(
                        text = "按域名设置嗅探模式，相同域名使用相同模式",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                    )
                }
                // 以 domain 作为 key：域名唯一，保证列表项身份稳定
                items(domains, key = { it.domain }) { config ->
                    DomainSniffModeItem(
                        config = config,
                        onModeSelected = { newMode ->
                            // 先落库（异步），再本地乐观更新，界面即时反馈
                            viewModel.updateDomainSniffMode(config.bookmarkIds, newMode)
                            domains = domains.map {
                                // 仅更新目标域名，其余项保持原引用以减少重组范围
                                if (it.domain == config.domain) it.copy(sniffMode = newMode) else it
                            }
                        }
                    )
                }
            }
        }
    }
}

/**
 * 单个域名配置项
 *
 * 交互设计：整张卡片可点击（而非只有右侧文字可点），
 * 因为下拉菜单的触发区域越大越容易命中，
 * 尤其在单手操作或行走场景下，小热区极易点空。
 *
 * 信息层级：
 * - 主信息：域名（titleMedium，视觉最重）；
 * - 次信息：样本标题（bodySmall + 次要色，一行截断）——
 *   提供"这个域名对应我收藏的哪个网站"的语境，
 *   当样本标题与域名相同时（说明书签标题就是域名）则省略，避免重复信息；
 * - 当前值：右侧主色文字，颜色与图标呼应，暗示"可修改"。
 *
 * 为什么用 DropdownMenu 而非弹出对话框：
 * 选项只有 6 个且都是短文本，下拉菜单在原地展开更轻量，
 * 无需打断当前上下文，也省去对话框的确认/取消两步。
 *
 * @param config 该域名的嗅探配置（域名、样本标题、当前模式、关联书签 ID）
 * @param onModeSelected 用户选定新模式后的回调
 */
@Composable
private fun DomainSniffModeItem(
    config: DomainSniffConfig,
    onModeSelected: (String) -> Unit
) {
    // 下拉菜单展开状态：由卡片点击置 true，选项点击或点击外部置 false
    var expanded by remember { mutableStateOf(false) }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp)
            // 整卡可点：扩大命中区域，提升单手操作成功率
            .clickable { expanded = true }
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // 地球图标：直观标识"这是一个网站域名"
            Icon(
                imageVector = Icons.Default.Public,
                // 纯装饰图标，语义由旁边域名文本承担
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(24.dp)
            )
            Column(
                modifier = Modifier
                    // weight(1f)：占据中间全部剩余空间，把"当前模式"推到最右
                    .weight(1f)
                    .padding(start = 16.dp)
            ) {
                Text(
                    text = config.domain,
                    style = MaterialTheme.typography.titleMedium
                )
                // 仅当样本标题与域名不同才展示：相同则属于重复信息
                if (config.sampleTitle != config.domain) {
                    Text(
                        text = config.sampleTitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        // 单行截断：标题可能很长，不能让它把行高撑起来
                        maxLines = 1
                    )
                }
            }
            Spacer(modifier = Modifier.width(8.dp))
            // Box 作为下拉菜单的锚点容器：DropdownMenu 会相对其父布局定位
            Box(contentAlignment = Alignment.CenterEnd) {
                Text(
                    text = sniffModeLabel(config.sniffMode),
                    style = MaterialTheme.typography.bodyMedium,
                    // 主色文字：与左侧图标形成色彩呼应，暗示此处可交互
                    color = MaterialTheme.colorScheme.primary
                )

                DropdownMenu(
                    expanded = expanded,
                    onDismissRequest = { expanded = false }
                ) {
                    SNIFF_MODES.forEach { (value, label) ->
                        DropdownMenuItem(
                            text = {
                                Text(
                                    text = label,
                                    // 当前选中项用主色高亮，其余用正文色，
                                    // 让用户一眼确认"我现在用的是哪个"
                                    color = if (config.sniffMode == value) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.onSurface
                                    }
                                )
                            },
                            onClick = {
                                onModeSelected(value)
                                expanded = false
                            }
                        )
                    }
                }
            }
        }
    }
}