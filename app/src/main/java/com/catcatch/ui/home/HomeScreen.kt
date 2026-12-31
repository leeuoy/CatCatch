package com.catcatch.ui.home

// Box：内容区居中承载（用 contentAlignment 实现真正的水平+垂直居中）
import androidx.compose.foundation.layout.Box
// BoxWithConstraints：需要读取父容器实际约束（用高度判断是否进入极简模式）
import androidx.compose.foundation.layout.BoxWithConstraints
// Column：页面纵向排布
import androidx.compose.foundation.layout.Column
// Spacer：字段之间的垂直间隔
import androidx.compose.foundation.layout.Spacer
// fillMaxSize：页面占满可用空间
import androidx.compose.foundation.layout.fillMaxSize
// fillMaxWidth：输入框与按钮铺满卡片宽度
import androidx.compose.foundation.layout.fillMaxWidth
// height：Spacer 与按钮高度
import androidx.compose.foundation.layout.height
// imePadding：软键盘弹出时自动为内容让出空间，避免输入框被键盘遮挡
import androidx.compose.foundation.layout.imePadding
// padding：页面与卡片的通用内边距
import androidx.compose.foundation.layout.padding
// widthIn：限制内容最大宽度，避免平板上输入框被拉得过宽
import androidx.compose.foundation.layout.widthIn
// rememberScrollState：记住滚动位置
import androidx.compose.foundation.rememberScrollState
// RoundedCornerShape：卡片/输入框/按钮的圆角
import androidx.compose.foundation.shape.RoundedCornerShape
// verticalScroll：让卡片在窄屏/小高度设备上可滚动
import androidx.compose.foundation.verticalScroll
// Icons：内置图标集入口
import androidx.compose.material.icons.Icons
// Add：开始下载按钮图标
import androidx.compose.material.icons.filled.Add
// ContentPaste：粘贴图标（输入框尾部与智能粘贴按钮共用）
import androidx.compose.material.icons.filled.ContentPaste
// Button：主操作按钮
import androidx.compose.material3.Button
// ButtonDefaults：按钮配色工厂
import androidx.compose.material3.ButtonDefaults
// ElevatedCard：承载整个添加表单的卡片
import androidx.compose.material3.ElevatedCard
// ExperimentalMaterial3Api：部分 M3 组件仍为实验性
import androidx.compose.material3.ExperimentalMaterial3Api
// Icon：图标绘制
import androidx.compose.material3.Icon
// IconButton：输入框尾部的粘贴按钮
import androidx.compose.material3.IconButton
// MaterialTheme：读取字体与配色
import androidx.compose.material3.MaterialTheme
// OutlinedButton：次级操作按钮（智能粘贴）
import androidx.compose.material3.OutlinedButton
// OutlinedTextField：带描边的输入框（视觉更轻，适合表单）
import androidx.compose.material3.OutlinedTextField
// SnackbarDuration：提示条的展示时长
import androidx.compose.material3.SnackbarDuration
// SnackbarHost：提示条的宿主容器
import androidx.compose.material3.SnackbarHost
// SnackbarHostState：提示条的状态控制器
import androidx.compose.material3.SnackbarHostState
// Text：各类文本
import androidx.compose.material3.Text
// Composable：标记可组合函数
import androidx.compose.runtime.Composable
// LaunchedEffect：以 key 驱动的副作用，用于把一次性事件转为提示条
import androidx.compose.runtime.LaunchedEffect
// collectAsState：把 Flow 转为 Compose 状态
import androidx.compose.runtime.collectAsState
// getValue：委托属性读取状态
import androidx.compose.runtime.getValue
// remember：在重组间保持对象实例（如 SnackbarHostState）
import androidx.compose.runtime.remember
// Alignment：对齐方式
import androidx.compose.ui.Alignment
// Modifier：布局修饰
import androidx.compose.ui.Modifier
// LocalClipboardManager：读取系统剪贴板内容（粘贴与智能粘贴的数据来源）
import androidx.compose.ui.platform.LocalClipboardManager
// dp：尺寸单位
import androidx.compose.ui.unit.dp
// ExpandableSection：折叠区域组件（极简模式下收纳高级选项）
import com.catcatch.ui.components.ExpandableSection

/**
 * 主页 —— 添加下载任务
 *
 * 页面定位：应用的核心入口。用户在此粘贴/智能解析 M3U8 链接并提交任务。
 *
 * 布局结构与自适应策略：
 * 1. 外层 Column + imePadding：
 *    软键盘弹出时整体内容上推，保证"开始下载"按钮始终可见——
 *    这是表单页最常见的可用性问题（按钮被键盘盖住导致用户以为卡死）；
 * 2. 内容区用 Box(weight 1f, contentAlignment = Center)：
 *    在垂直空间富余的大屏上把表单居中，避免顶部贴边、下方大片留白；
 *    之所以用 Box 而非 Column 的 verticalArrangement，
 *    是因为后者只能控制主轴排列，无法同时保证"内容不足时居中、内容超出时可滚动"；
 * 3. 内容限宽 widthIn(max = 600.dp)：
 *    平板上若让输入框铺满整屏，单行文字过长会显著降低可读性，
 *    600dp 是保证表单类内容可读性的常用上限；
 * 4. 内容可滚动（verticalScroll）：
 *    横屏或小屏设备上表单高度可能超出视口，滚动是必需的兜底。
 *
 * 事件与状态的桥接方式：
 * ViewModel 暴露的是"状态 + 一次性事件"（uiEvent）的组合，
 * 一次性事件（错误/成功提示）不能直接渲染为界面元素，
 * 必须通过 LaunchedEffect 转为 Snackbar 并在展示后立即清除，
 * 否则重组时会把同一条提示重复弹出。
 *
 * @param viewModel 主页 ViewModel（由 MainScreen 提升作用域后传入，与下载页共享）
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    viewModel: HomeViewModel
) {
    // 输入表单状态：URL、文件名、请求头、裁剪起点
    val inputState by viewModel.inputState.collectAsState()
    // 一次性事件状态：错误、成功提示、是否正在提交
    val uiEvent by viewModel.uiEventState.collectAsState()
    // 全局裁剪设置值，用于主页输入框提示"留空跟随全局"
    val globalTrimStart by viewModel.globalTrimStartSeconds.collectAsState()
    // 提示条控制器：remember 保证重组时不被重建，否则提示会被打断
    val snackbarHostState = remember { SnackbarHostState() }

    // 错误消息：以 error 字段为 key，仅在内容变化时触发一次
    LaunchedEffect(uiEvent.error) {
        uiEvent.error?.let { error ->
            snackbarHostState.showSnackbar(error)
            // 展示后立即清除，避免配置变更/重组时重复弹出同一条错误
            viewModel.clearError()
        }
    }

    // 成功消息：同上，使用 Short 时长让提示尽快消失、不阻塞后续操作
    LaunchedEffect(uiEvent.success) {
        uiEvent.success?.let { success ->
            snackbarHostState.showSnackbar(
                message = success,
                duration = SnackbarDuration.Short
            )
            viewModel.clearSuccess()
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            // 键盘弹出时整体上推，保证主按钮不被遮挡
            .imePadding()
    ) {
        // 内容区域 - 使用 Box 实现真正的居中
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentAlignment = Alignment.Center
        ) {
            Column(
                modifier = Modifier
                    // 小高度设备上允许滚动，避免表单被裁切
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp)
                    // 限宽：大屏上保持表单可读宽度
                    .widthIn(max = 600.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                AddTaskCard(
                    url = inputState.url,
                    fileName = inputState.fileName,
                    headers = inputState.headers,
                    trimStartSeconds = inputState.trimStartSeconds,
                    globalTrimStartSeconds = globalTrimStart,
                    isAdding = uiEvent.isAdding,
                    onUrlChange = viewModel::onUrlChange,
                    onFileNameChange = viewModel::onFileNameChange,
                    onHeadersChange = viewModel::onHeadersChange,
                    onTrimStartChange = viewModel::onTrimStartChange,
                    onAddTask = viewModel::addTask,
                    onSmartPaste = viewModel::smartPaste
                )
            }
        }

        // Snackbar：独立于内容区挂在页面底部，不受滚动影响
        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier.padding(16.dp)
        )
    }
}

/**
 * 添加任务卡片
 * 支持小窗口极简模式（高度 < 400dp）
 *
 * 为什么需要极简模式：
 * 手机横屏或分屏状态下可用高度可能不足 400dp，
 * 此时若把四个输入框全部铺开，主按钮会被挤出视口，用户必须滚动才能提交，
 * 而滚动条在表单页中往往不被察觉（用户会误以为页面坏了）。
 * 极简模式的做法是：只保留"URL 输入 + 智能粘贴 + 开始下载"这一条最短路径，
 * 把文件名/裁剪/请求头收进折叠区域，需要时再展开。
 *
 * 高度阈值取 400dp 的依据：
 * 该值约为"标题 + URL 输入框（2 行）+ 智能粘贴按钮 + 主按钮"的总高度，
 * 低于它就必须取舍，高于它则能从容展示全部字段。
 *
 * 交互细节：
 * - 所有输入框与按钮在 isAdding 期间统一禁用：
 *  提交过程中允许继续编辑会造成"界面显示的值"与"实际提交的值"不一致；
 * - URL 尾部提供粘贴按钮，与下方"智能粘贴"的区别是：
 *  尾部按钮只做原样粘贴（用户已知链接），智能粘贴会解析文本并填充其他字段；
 * - 主按钮的可用条件是 !isAdding && url 非空，避免空提交与重复提交。
 *
 * @param url M3U8 链接输入值
 * @param fileName 文件名输入值
 * @param headers 请求头 JSON 输入值
 * @param trimStartSeconds 裁剪开头秒数输入值（字符串，空串表示跟随全局）
 * @param globalTrimStartSeconds 全局裁剪秒数（用于占位提示文案）
 * @param isAdding 是否正在提交
 * @param onUrlChange URL 变更回调
 * @param onFileNameChange 文件名变更回调
 * @param onHeadersChange 请求头变更回调
 * @param onTrimStartChange 裁剪秒数变更回调
 * @param onAddTask 提交任务回调
 * @param onSmartPaste 智能粘贴回调（参数为剪贴板原文）
 */
@Composable
private fun AddTaskCard(
    url: String,
    fileName: String,
    headers: String,
    trimStartSeconds: String,
    globalTrimStartSeconds: Int,
    isAdding: Boolean,
    onUrlChange: (String) -> Unit,
    onFileNameChange: (String) -> Unit,
    onHeadersChange: (String) -> Unit,
    onTrimStartChange: (String) -> Unit,
    onAddTask: () -> Unit,
    onSmartPaste: (String) -> Unit
) {
    // 剪贴板管理器：粘贴与智能粘贴的数据来源
    val clipboardManager = LocalClipboardManager.current
    // 形状体系统一：卡片 20dp（大）、按钮/输入框 12dp（中），形成清晰的层级
    val cardShape = RoundedCornerShape(20.dp)
    val buttonShape = RoundedCornerShape(12.dp)
    val inputShape = RoundedCornerShape(12.dp)

    BoxWithConstraints {
        // 用父容器实际高度判断是否进入极简模式（而非用屏幕高度，因分屏下两者不同）
        val isCompactHeight = maxHeight < 400.dp

        ElevatedCard(
            modifier = Modifier.fillMaxWidth(),
            shape = cardShape
        ) {
            // 极简模式下压缩内边距（20dp → 12dp），进一步节省垂直空间
            Column(
                modifier = Modifier.padding(if (isCompactHeight) 12.dp else 20.dp)
            ) {
                // 极简模式省略卡片标题：该模式下每一行都很宝贵，
                // 而"添加下载任务"的语义可由下方字段本身传达
                if (!isCompactHeight) {
                    Text(
                        text = "添加下载任务",
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.padding(bottom = 16.dp)
                    )
                }

                // URL 输入框：核心字段，始终展示
                OutlinedTextField(
                    value = url,
                    onValueChange = onUrlChange,
                    label = { Text("M3U8 链接") },
                    placeholder = { Text("https://example.com/video.m3u8") },
                    modifier = Modifier.fillMaxWidth(),
                    // 最少 2 行：媒体链接常带长串查询参数，单行看不全
                    minLines = 2,
                    maxLines = 4,
                    enabled = !isAdding,
                    shape = inputShape,
                    trailingIcon = {
                        // 尾部粘贴按钮：一键把剪贴板内容填入 URL（原样粘贴，不做解析）
                        IconButton(
                            onClick = {
                                clipboardManager.getText()?.text?.let { onUrlChange(it) }
                            }
                        ) {
                            Icon(
                                imageVector = Icons.Default.ContentPaste,
                                contentDescription = "粘贴 URL"
                            )
                        }
                    }
                )

                Spacer(modifier = Modifier.height(8.dp))

                // 智能粘贴按钮：把剪贴板文本交给 ViewModel 解析，
                // 自动抽取链接并填充文件名/请求头等字段
                OutlinedButton(
                    onClick = {
                        clipboardManager.getText()?.text?.let { onSmartPaste(it) }
                    },
                    enabled = !isAdding,
                    modifier = Modifier.fillMaxWidth(),
                    shape = buttonShape
                ) {
                    Icon(
                        imageVector = Icons.Default.ContentPaste,
                        // 按钮已有文字说明，图标纯装饰，故不重复播报
                        contentDescription = null,
                        modifier = Modifier.padding(end = 8.dp)
                    )
                    Text("智能粘贴")
                }

                if (isCompactHeight) {
                    // 小窗口极简模式：只显示 URL 和开始按钮
                    Spacer(modifier = Modifier.height(8.dp))

                    // 高级选项收入折叠区域：默认收起，用户主动展开才占用空间
                    ExpandableSection(title = "高级选项") {
                        // 文件名（可选）：留空时由任务名或链接自动推导
                        OutlinedTextField(
                            value = fileName,
                            onValueChange = onFileNameChange,
                            label = { Text("文件名（可选）") },
                            placeholder = { Text("自动生成") },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true,
                            enabled = !isAdding,
                            shape = inputShape
                        )

                        Spacer(modifier = Modifier.height(8.dp))

                        // 视频裁剪起点：留空则跟随全局设置
                        OutlinedTextField(
                            value = trimStartSeconds,
                            onValueChange = onTrimStartChange,
                            label = { Text("裁剪开头秒数（可选）") },
                            // 占位文案动态反映当前全局值，让用户清楚"留空"的实际后果
                            placeholder = {
                                Text(if (globalTrimStartSeconds > 0) "跟随全局 ${globalTrimStartSeconds} 秒" else "跟随全局（不裁剪）")
                            },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true,
                            enabled = !isAdding,
                            shape = inputShape,
                            // 数字键盘：该字段只接受秒数，直接给出数字键盘减少误输入
                            keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                                keyboardType = androidx.compose.ui.text.input.KeyboardType.Number
                            ),
                            supportingText = {
                                // 辅助说明区分"留空"与"填 0"两种语义，避免用户混淆
                                Text(
                                    "留空则使用设置页的全局裁剪值；填 0 表示本次不裁剪",
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                        )

                        Spacer(modifier = Modifier.height(8.dp))

                        // 请求头（可选）：JSON 形式，用于绕过防盗链
                        OutlinedTextField(
                            value = headers,
                            onValueChange = onHeadersChange,
                            label = { Text("请求头（可选）") },
                            placeholder = { Text("""{"origin":"https://example.com","referer":"https://example.com"}""") },
                            modifier = Modifier.fillMaxWidth(),
                            minLines = 2,
                            maxLines = 4,
                            enabled = !isAdding,
                            shape = inputShape
                        )
                    }
                } else {
                    // 正常模式：显示所有字段
                    Spacer(modifier = Modifier.height(12.dp))

                    OutlinedTextField(
                        value = fileName,
                        onValueChange = onFileNameChange,
                        label = { Text("文件名（可选）") },
                        placeholder = { Text("自动生成") },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        enabled = !isAdding,
                        shape = inputShape
                    )

                    Spacer(modifier = Modifier.height(12.dp))

                    // 视频裁剪起点：留空则跟随全局设置
                    OutlinedTextField(
                        value = trimStartSeconds,
                        onValueChange = onTrimStartChange,
                        label = { Text("裁剪开头秒数（可选）") },
                        placeholder = {
                            Text(if (globalTrimStartSeconds > 0) "跟随全局 ${globalTrimStartSeconds} 秒" else "跟随全局（不裁剪）")
                        },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        enabled = !isAdding,
                        shape = inputShape,
                        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                            keyboardType = androidx.compose.ui.text.input.KeyboardType.Number
                        ),
                        supportingText = {
                            Text(
                                "留空则使用设置页的全局裁剪值；填 0 表示本次不裁剪",
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                    )

                    Spacer(modifier = Modifier.height(12.dp))

                    OutlinedTextField(
                        value = headers,
                        onValueChange = onHeadersChange,
                        label = { Text("请求头（可选）") },
                        placeholder = { Text("""{"origin":"https://example.com","referer":"https://example.com"}""") },
                        modifier = Modifier.fillMaxWidth(),
                        minLines = 2,
                        maxLines = 4,
                        enabled = !isAdding,
                        shape = inputShape
                    )
                }

                // 按钮上方间距：极简模式用小值，正常模式用大值形成明显分组
                Spacer(modifier = Modifier.height(if (isCompactHeight) 8.dp else 20.dp))

                // 主操作按钮：固定 48dp 高度，保证在所有模式下都满足最小触摸目标
                Button(
                    onClick = onAddTask,
                    // 双条件：提交中禁用（防重复），URL 为空禁用（防空提交）
                    enabled = !isAdding && url.isNotEmpty(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp),
                    shape = buttonShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary
                    )
                ) {
                    Icon(
                        imageVector = Icons.Default.Add,
                        // 按钮有文字说明，图标不重复播报
                        contentDescription = null,
                        modifier = Modifier.padding(end = 8.dp)
                    )
                    // 提交中显示"添加中..."，给用户明确的进行中反馈
                    Text(text = if (isAdding) "添加中..." else "开始下载")
                }
            }
        }
    }
}