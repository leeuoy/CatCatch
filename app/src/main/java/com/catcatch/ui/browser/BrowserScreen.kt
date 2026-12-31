package com.catcatch.ui.browser

// ==================== Android 框架与 WebView 相关 ====================
import android.annotation.SuppressLint                          // 抑制 lint 警告（如 SetJavaScriptEnabled，本页必须开启 JS）
import android.app.Activity                                     // 用于判断文件选择器的返回结果码 RESULT_OK
import android.content.Intent                                   // 构造文件选择与外部跳转的意图
import android.net.Uri                                          // 网页文件选择器返回的 Uri 类型
import android.net.http.SslError                                // SSL 证书错误信息，用于自定义证书错误处理策略
import android.view.View                                       // 全屏视频的自定义 View
import android.view.ViewGroup                                  // 从原父容器摘除自定义 View 时使用
import android.webkit.JsPromptResult                            // JS prompt() 的结果回调
import android.webkit.JsResult                                  // JS alert()/confirm() 的结果回调
import android.webkit.PermissionRequest                         // 网页请求摄像头/麦克风等资源的权限对象
import android.webkit.SslErrorHandler                            // SSL 错误处理器，proceed()/cancel() 决定是否继续加载
import android.webkit.ValueCallback                              // 文件选择器的通用回调
import android.webkit.WebChromeClient                            // 处理 JS 弹窗、全屏视频、文件选择、网页权限等"浏览器外壳"事件
import android.webkit.WebResourceError                           // 资源加载错误信息
import android.webkit.WebResourceRequest                          // 拦截请求时的请求描述
import android.webkit.WebResourceResponse                        // 拦截请求时可返回的自定义响应
import android.webkit.WebView                                    // 核心网页容器
import android.webkit.WebViewClient                              // 处理页面导航、加载状态、请求拦截等"页面内容"事件
import android.widget.EditText                                   // JS prompt 弹窗中的原生输入框
import android.widget.FrameLayout                                // 全屏视频的容器布局
import android.widget.Toast                                      // 轻提示

// ==================== Activity 与结果回调 ====================
import androidx.activity.ComponentActivity                       // 判断当前 Context 是否可安全发起权限请求
import androidx.activity.compose.BackHandler                     // Compose 中拦截系统返回键
import androidx.activity.compose.rememberLauncherForActivityResult // 注册 Activity 结果回调
import androidx.activity.result.contract.ActivityResultContracts // 内置的结果契约（选文件、请求权限）

// ==================== Compose 动画 ====================
import androidx.compose.animation.AnimatedVisibility             // 覆盖层的显隐动画容器
import androidx.compose.animation.fadeIn                          // 淡入
import androidx.compose.animation.fadeOut                         // 淡出
import androidx.compose.animation.slideInHorizontally             // 水平滑入（标签面板从左、书签面板从右）
import androidx.compose.animation.slideOutHorizontally            // 水平滑出

// ==================== Compose 基础布局与绘制 ====================
import androidx.compose.foundation.background                     // 背景色修饰符
import androidx.compose.foundation.border                         // 描边修饰符
import androidx.compose.foundation.clickable                     // 点击事件修饰符
import androidx.compose.foundation.ExperimentalFoundationApi      // combinedClickable（单击 + 长按）所需的实验性 API 标记
import androidx.compose.foundation.combinedClickable              // 同时支持单击与长按（长按链接弹菜单）
import androidx.compose.foundation.layout.Arrangement             // 子项排列方式
import androidx.compose.foundation.layout.Box                      // 层叠布局容器
import androidx.compose.foundation.layout.Column                   // 垂直布局容器
import androidx.compose.foundation.layout.Row                      // 水平布局容器
import androidx.compose.foundation.layout.Spacer                   // 占位间距
import androidx.compose.foundation.layout.fillMaxHeight            // 高度撑满
import androidx.compose.foundation.layout.fillMaxSize              // 宽高撑满
import androidx.compose.foundation.layout.fillMaxWidth             // 宽度撑满
import androidx.compose.foundation.layout.height                   // 固定高度
import androidx.compose.foundation.layout.heightIn                 // 高度区间约束（嗅探面板限高）
import androidx.compose.foundation.layout.padding                  // 内边距
import androidx.compose.foundation.layout.size                     // 固定尺寸
import androidx.compose.foundation.layout.width                    // 固定宽度
import androidx.compose.foundation.lazy.LazyColumn                 // 垂直懒加载列表（标签、书签、历史）
import androidx.compose.foundation.lazy.grid.GridCells            // 网格列定义
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid      // 垂直懒加载网格（书签宫格）
import androidx.compose.foundation.lazy.grid.items                 // 网格列表项扩展
import androidx.compose.foundation.lazy.items                      // 列表项扩展
import androidx.compose.foundation.shape.CircleShape               // 圆形裁剪（标签计数按钮、状态圆点）
import androidx.compose.foundation.shape.RoundedCornerShape        // 圆角裁剪（输入框、卡片、弹窗）
import androidx.compose.foundation.text.BasicTextField             // 无装饰的输入框（地址栏需要完全自定义外观）
import androidx.compose.foundation.text.KeyboardActions            // 键盘动作回调（回车即加载）
import androidx.compose.foundation.text.KeyboardOptions            // 键盘配置（回车键语义）

// ==================== 图标 ====================
import androidx.compose.material.icons.Icons                       // 图标集合入口
import androidx.compose.material.icons.automirrored.filled.ArrowBack    // 后退箭头（自动镜像以适配 RTL 语言）
import androidx.compose.material.icons.automirrored.filled.ArrowForward // 前进箭头
import androidx.compose.material.icons.automirrored.filled.Send         // 发送（新标签页地址栏的"跳转"）
import androidx.compose.material.icons.filled.Add                       // 新增
import androidx.compose.material.icons.filled.Bookmark                   // 已收藏（实心）
import androidx.compose.material.icons.filled.Close                      // 关闭
import androidx.compose.material.icons.filled.ContentCut                 // 裁剪（嗅探面板的裁剪入口）
import androidx.compose.material.icons.filled.DeleteSweep                // 批量清除
import androidx.compose.material.icons.filled.FileDownload               // 下载/复制
import androidx.compose.material.icons.filled.Home                       // 主页
import androidx.compose.material.icons.filled.History                    // 历史记录
import androidx.compose.material.icons.filled.MoreVert                   // 更多（地址栏溢出菜单）
import androidx.compose.material.icons.filled.Public                     // 公共/地球（站点设置）
import androidx.compose.material.icons.filled.Refresh                    // 刷新
import androidx.compose.material.icons.filled.Search                     // 搜索/嗅探
import androidx.compose.material.icons.filled.Star                       // 星标（实心）
import androidx.compose.material.icons.outlined.BookmarkBorder          // 未收藏（描边）
import androidx.compose.material.icons.outlined.StarOutline              // 未星标（描边）

// ==================== 第三方图片加载 ====================
import coil.compose.AsyncImage                                    // 异步加载书签图标/缩略图

// ==================== Material3 组件 ====================
import androidx.compose.material3.Card                             // 卡片容器
import androidx.compose.material3.Checkbox                         // 多选复选框（书签/历史批量操作）
import androidx.compose.material3.CircularProgressIndicator        // 圆形进度（加载中、嗅探中）
import androidx.compose.material3.DropdownMenu                     // 下拉菜单
import androidx.compose.material3.DropdownMenuItem                 // 下拉菜单项
import androidx.compose.material3.FloatingActionButton             // 悬浮按钮（嗅探入口）
import androidx.compose.material3.Icon                             // 图标
import androidx.compose.material3.IconButton                       // 图标按钮
import androidx.compose.material3.LinearProgressIndicator          // 线性进度条（页面加载进度）
import androidx.compose.material3.MaterialTheme                    // 主题色与字体排版
import androidx.compose.material3.OutlinedTextField                // 描边输入框（嗅探面板等表单）
import androidx.compose.material3.Snackbar                         // 底部消息条
import androidx.compose.material3.Text                             // 文本
import androidx.compose.material3.TextButton                       // 文字按钮
import androidx.compose.material3.AlertDialog                      // 弹窗
import androidx.compose.material3.AssistChip                       // 辅助标签（嗅探模式快捷选项）

// ==================== Compose Runtime ====================
import androidx.compose.runtime.Composable                         // 可组合函数标记
import androidx.compose.runtime.DisposableEffect                   // 组件销毁时的清理副作用（WebView 释放）
import androidx.compose.runtime.LaunchedEffect                     // 协程副作用（延迟清除消息、URL 同步）
import androidx.compose.runtime.SideEffect                         // 每次成功重组后执行的副作用
import androidx.compose.runtime.collectAsState                     // 把 Flow 转为 Compose 状态
import androidx.compose.runtime.getValue                           // 委托读取（配合 by）
import androidx.compose.runtime.mutableStateOf                     // 创建可变状态
import androidx.compose.runtime.remember                            // 跨重组保留状态
import androidx.compose.runtime.setValue                           // 委托写入（配合 by）

// ==================== Compose UI 基础设施 ====================
import androidx.compose.ui.Alignment                               // 对齐方式
import androidx.compose.ui.Modifier                                // 修饰符
import androidx.compose.ui.draw.clip                               // 裁剪形状
import androidx.compose.ui.graphics.Color                           // 颜色
import androidx.compose.ui.graphics.SolidColor                     // 纯色（输入框光标颜色）
import androidx.compose.ui.graphics.toArgb                         // 把 Compose Color 转成 Android 原生 ARGB 整数（下拉刷新指示器取色用）
import androidx.compose.ui.platform.LocalContext                   // 获取当前 Context
import androidx.compose.ui.platform.LocalFocusManager              // 焦点管理（加载时收起键盘）
import androidx.compose.ui.text.TextStyle                          // 文本样式
import androidx.compose.ui.text.input.ImeAction                    // 输入法回车键语义（Done）
import androidx.compose.ui.text.font.FontWeight                    // 字重
import androidx.compose.ui.text.style.TextOverflow                 // 文本溢出策略（长 URL 省略）
import androidx.compose.ui.unit.dp                                 // dp 单位
import androidx.compose.ui.unit.sp                                 // sp 单位
import androidx.compose.ui.viewinterop.AndroidView                 // 在 Compose 中嵌入原生 View（WebView、全屏视频容器）

// ==================== 下拉刷新容器 ====================
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout      // 原生下拉刷新容器（包裹 WebView 提供刷新手势与指示器）

// ==================== 依赖注入与项目内部类型 ====================
import androidx.hilt.navigation.compose.hiltViewModel               // 通过 Hilt 注入 ViewModel
import com.catcatch.data.local.BookmarkEntity                      // 书签实体
import com.catcatch.data.local.HistoryEntity                       // 历史记录实体
import com.catcatch.ui.browser.config.SiteConfigs                  // 站点级嗅探配置
import com.catcatch.ui.browser.model.SniffSource                   // 嗅探来源类型
import com.catcatch.ui.browser.model.Tab                           // 标签页数据模型
import com.catcatch.util.PermissionUtil                            // 权限工具（查询已拒绝的权限）

/**
 * 浏览器页面（内置浏览器 + 视频嗅探）
 *
 * 整体架构说明：
 * 本页面是应用的"入口级"界面，承担两件事：
 * 1. 提供完整的网页浏览能力（多标签、前进后退、书签、历史、全屏视频）；
 * 2. 在浏览过程中嗅探网页播放的视频流（尤其是 M3U8），并交由下载模块处理。
 *
 * 页面由三类"层"组成，自底向上：
 * - WebView 层：真正的网页渲染容器，由 [CatCatchWebView] 维护多标签实例；
 * - Compose 覆盖层：地址栏、嗅探提示条、标签/书签/历史面板、各类弹窗，
 *   全部浮在 WebView 之上，这样无需为每个功能单独开 Activity；
 * - 系统级交互：文件选择器、运行时权限、全屏视频，必须借助 Activity 回调，
 *   因此通过 rememberLauncherForActivityResult 与 AndroidView 桥接。
 *
 * 关键设计取舍：
 * - 多标签不采用多个 WebView 叠加（内存开销大且难以控制层级），
 *   而是"一个 WebView 容器 + 切换时重新加载"，代价是切标签会丢失页面滚动位置与 JS 状态，
 *   但换来的是可控的内存占用——这在低端机上尤其重要；
 * - 嗅探脚本分两段注入：onPageStarted 注入"早期拦截器"（早于页面自身脚本，
 *   保证 HLS.js 之类播放器的请求能被捕获），onPageFinished 注入完整 sniffer.js
 *   （此时 DOM 已就绪，可做更完整的分析）；
 * - 覆盖层统一使用 AnimatedVisibility + 半透明遮罩，遮罩本身可点击关闭，
 *   符合"点外部关闭抽屉"的直觉，也避免用户找不到关闭入口。
 */

/**
 * 桌面版 User-Agent
 *
 * 为什么伪装成桌面浏览器：
 * - 绝大多数视频站点针对移动 UA 返回的是"移动版页面"，
 *   移动版往往用原生播放器或私有协议，嗅探难度大、成功率低；
 * - 桌面版页面通常走标准 HLS（m3u8），嗅探与下载都更可靠；
 * - 桌面 UA 还能绕开部分站点对"App 内浏览器"的降级处理。
 * 选择 Chrome 131 是较新的版本号，兼容性最好。
 */
private const val DESKTOP_USER_AGENT =
    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

/**
 * 早期 XHR/fetch 拦截脚本（onPageStarted 注入）
 * 在页面脚本执行前 hook 网络请求，确保 HLS.js 等播放器的 M3U8 请求不被遗漏
 * 记录所有 XHR/fetch 响应的 URL + Content-Type，供后续 sniffer.js 完整过滤
 *
 * 为什么必须"早期"注入：
 * 视频站点普遍在页面加载后立刻创建播放器并发起分片请求。
 * 如果等 onPageFinished 才注入嗅探脚本，这些请求已经发生并结束，
 * 我们只能拿到"已完成的网络活动"而无法记录响应头——
 * 而 Content-Type 恰恰是判断"这个 URL 是不是 M3U8/MP4"的关键依据。
 * 因此这里在 onPageStarted（页面文档开始加载、尚未执行页面脚本）时注入，
 * 抢在业务代码之前替换 XMLHttpRequest 与 fetch。
 *
 * 实现要点：
 * 1. 幂等保护（_catcatchEarlyHooked）：同一页面内重复注入不会重复 hook，
 *    否则每次注入都会在原型链上叠加一层包装，导致同一个请求被记录多次；
 * 2. 只记录不阻断：hook 只旁路监听，不改写请求参数、不修改响应内容，
 *    最大限度降低对站点正常功能的影响（避免登录、鉴权流程被打断）；
 * 3. 双通道记录（XHR + fetch）：现代播放器（hls.js、dash.js）主要用 XHR，
 *    但新版站点越来越多使用 fetch，两个都要覆盖才能不漏；
 * 4. getResponseHeader 包 try/catch：跨域请求下浏览器会禁止读取响应头，
 *    读取时会抛异常，捕获后 ct 留空即可，不能让一次读取失败毁掉整个 hook；
 * 5. 结果存到 window._catcatchEarlyResponses 数组：作为两个脚本之间的"共享内存"，
 *    后续 sniffer.js 读取该数组做二次判定（结合 URL 后缀、页面 DOM 等信息）。
 */
private val EARLY_INTERCEPTOR_SCRIPT = """
(function(){
    if (window._catcatchEarlyHooked) return;
    window._catcatchEarlyHooked = true;
    // 记录所有 XHR/fetch 响应（URL + Content-Type + 状态码），供 sniffer.js 后续检查
    window._catcatchEarlyResponses = [];

    var origOpen = XMLHttpRequest.prototype.open;
    XMLHttpRequest.prototype.open = function(method, url) {
        // 把本次请求的 URL 暂存到实例上：load 回调里 this 指向 XHR 实例，
        // 但那时拿不到原始入参 url，只能靠这里预先存一份
        this._ccUrl = url;
        this.addEventListener('load', function() {
            try {
                var u = String(this._ccUrl || '');
                var ct = '';
                // 跨域响应读取响应头会抛异常，必须单独保护，避免影响后续记录
                try { ct = this.getResponseHeader('content-type') || ''; } catch(e) {}
                window._catcatchEarlyResponses.push({url: u, status: this.status, ct: ct});
            } catch(e) {}
        });
        return origOpen.apply(this, arguments);
    };
    var origFetch = window.fetch;
    window.fetch = function(input, init) {
        // fetch 的第一个参数既可能是 URL 字符串，也可能是 Request 对象，
        // 两种形态都要兼容：对象取 .url，字符串直接转
        var url = (input && input.url) || String(input);
        // 不改变返回值语义：原样透传 resp，只在 then 里"顺手"记录
        return origFetch.apply(this, arguments).then(function(resp) {
            try {
                var ct = resp.headers.get('content-type') || '';
                window._catcatchEarlyResponses.push({url: url, status: resp.status, ct: ct});
            } catch(e) {}
            return resp;
        });
    };
})();
""".trimIndent()

/**
 * 早期拦截器结果回放脚本
 *
 * 作用：把 [EARLY_INTERCEPTOR_SCRIPT] 暂存在 window._catcatchEarlyResponses 里的
 * 响应记录（URL + Content-Type + 状态码）统一过滤后上报给原生层。
 *
 * 为什么把「过滤 + 上报」从早期拦截器里拆出来：
 * 早期拦截器执行时 sniffer.js 还没注入，如果两处各写一份过滤规则，
 * 后续调整规则很容易改漏一边导致行为不一致；统一放在这里维护一份即可。
 *
 * 执行时机（两处，配合起来覆盖完整加载周期）：
 * 1. onPageCommitVisible 注入 sniffer.js 之后立即执行一次：
 *    把「首帧提交前」页面内联脚本发出的请求补报上去；
 * 2. onPageFinished 再执行一次：把「commitVisible 之后、finished 之前」新产生的记录补报上去。
 * 每次执行后都会清空数组，因此不会重复上报。
 *
 * 过滤规则与 sniffer.js / SiteConfigs 保持一致：
 * - 媒体扩展名：.m3u8 / .mpd / .mp4 / .flv / .webm；
 * - Content-Type：mpegurl / dash+xml / video/mp4（识别无扩展名的接口型媒体地址）；
 * - 伪装扩展名：index.jpg / index.ts 等（manifest 伪装成图片或分片名）。
 */
private val EARLY_RESPONSE_FLUSH_SCRIPT = """
    (function() {
        // 取出早期拦截器暂存的响应记录；没有记录时直接结束，避免无谓的脚本执行开销
        var early = window._catcatchEarlyResponses || [];
        if (early.length > 0) {
            console.log('[CatCatch] 早期拦截器发现 ' + early.length + ' 个响应');
            // 广告关键词（与 SiteConfigs.AD_KEYWORDS / sniffer.js AD_KEYWORDS 一致）
            var adKeywords = ['/ad/', '/ads/', '/adv/', 'advertisement', 'silent-basis', 'ad-manager', 'ad-tag', 'adserver', 'banner', 'popup', 'sponsor'];
            // 广告判定：URL 命中任一关键词即视为广告资源，直接跳过上报
            function isAdUrl(u) { var l = u.toLowerCase(); return adKeywords.some(function(k) { return l.includes(k); }); }
            // 完整过滤规则：媒体扩展名 + Content-Type + 伪装模式
            var mediaExts = /\.(?:m3u8|mpd|mp4|flv|webm)(\?|$)/i;
            // 伪装模式：仅匹配 manifest 伪装（index.jpg/index.ts 等），不匹配普通分片文件
            var disguiseExts = /index\.(jpg|jpeg|png|gif|bmp|ts|html)(\?|$)/i;
            early.forEach(function(item) {
                var u = item.url || '';
                var ct = item.ct || '';
                // 跳过 blob:、data: 和广告 URL
                // blob:/data: 是页面内部生成的临时资源，没有可下载的远程地址
                if (!u || u.startsWith('blob:') || u.startsWith('data:') || isAdUrl(u)) return;
                var isMedia = mediaExts.test(u);
                // Content-Type 判定是扩展名判定之外的重要补充：
                // 很多站点用无扩展名的接口路径返回 M3U8，此时只能靠响应头识别
                var isM3u8CT = ct.includes('mpegurl') || ct.includes('x-mpegURL');
                var isDashCT = ct.includes('dash+xml');
                var isVideoCT = ct.includes('video/mp4');
                var isDisguise = disguiseExts.test(u);
                if (isMedia || isM3u8CT || isDashCT || isVideoCT || isDisguise) {
                    console.log('[CatCatch] 早期发现媒体: ' + u.substring(0, 100) + ' ct=' + ct);
                    try {
                        // 携带 origin/referer 上报：下载阶段需要这些头才能通过防盗链校验
                        var headers = JSON.stringify({origin: window.location.origin, referer: window.location.href});
                        window.Android.onM3u8Found(u, headers);
                    } catch(e) {}
                }
            });
            // 清空缓存：避免重复上报，也防止数组无限增长占用内存
            window._catcatchEarlyResponses = [];
        }
    })();
""".trimIndent()

/**
 * 浏览器主界面
 *
 * 状态来源说明：
 * 所有业务状态（标签列表、当前 URL、嗅探结果、面板开关等）都集中在 [BrowserViewModel]，
 * 本 Composable 只做"订阅 + 渲染 + 转发用户意图"，不持有业务状态。
 * 这样做的收益是：切换 Tab（Home/Download/Browser）时，只要 ViewModel 作用域在
 * MainScreen 之上，浏览器状态就不会随页面销毁而丢失（见 MainScreen 中的作用域说明）。
 *
 * 本函数内部的局部状态只有三类，都是"纯 UI 层"的临时状态：
 * 1. 系统回调挂起对象（文件选择回调、网页权限请求、全屏视频内容）；
 * 2. 地址栏编辑态（用户正在输入时不能被页面跳转覆盖）；
 * 3. 一次性确认弹窗的显隐。
 *
 * @param viewModel 浏览器 ViewModel，由 Hilt 注入；默认参数便于在 Compose 中直接调用
 * @param webViewStore WebView 保留仓库，由 MainScreen 持有并传入；
 *                     用于在切换一级页面后保留 WebView 实例，避免切回浏览器时重新加载页面
 */
@Composable
fun BrowserScreen(
    viewModel: BrowserViewModel = hiltViewModel(),
    webViewStore: BrowserWebViewStore
) {
    // 主状态：包含标签、当前页面、嗅探结果、各覆盖层开关等全部信息
    val state by viewModel.state.collectAsState()
    // 书签列表：用于新标签页的书签宫格展示
    val bookmarks by viewModel.bookmarks.collectAsState()
    // 历史记录列表与搜索关键字（用于历史记录管理面板）
    val historyList by viewModel.history.collectAsState()
    val historyQuery by viewModel.historyQuery.collectAsState()
    // 焦点管理器：加载 URL 后需要主动收起软键盘，否则键盘会遮挡页面
    val focusManager = LocalFocusManager.current
    val context = LocalContext.current

    // 同步加载 JS 脚本（避免 LaunchedEffect 异步导致首次页面加载时脚本为空）
    // 为什么用 remember 而非 LaunchedEffect：
    // remember 在首次组合时同步执行，能保证 WebView 首次 loadUrl 之前脚本就已就绪；
    // 若放进 LaunchedEffect（异步），存在"页面已经开始加载但脚本还没读出来"的竞态窗口，
    // 那一轮加载就完全失去了嗅探能力。
    // 读取失败时返回空串而非抛异常：脚本缺失只应导致"嗅探能力下降"，
    // 不应让整个浏览器页面崩溃（用户仍可正常浏览网页）。
    val snifferScript = remember {
        try {
            val script = context.assets.open("sniffer.js").bufferedReader().use { it.readText() }
            android.util.Log.d("CatCatch", "sniffer.js 同步加载成功, 长度=${script.length}")
            script
        } catch (e: Exception) {
            android.util.Log.e("CatCatch", "sniffer.js 加载失败", e)
            ""
        }
    }

    // WebChromeClient 所需的状态
    // activity 用于判断能否发起运行时权限请求：只有 Activity 上下文才能 startActivityForResult，
    // 若为 null（如 Context 被包装过）则只能拒绝网页权限请求，避免抛异常
    val activity = context as? ComponentActivity
    // 挂起的文件选择回调：WebView 的文件选择是"异步两段式"——
    // 先由 onShowFileChooser 拿到 callback 并保存，等用户选完文件后
    // 才能通过同一个 callback 把结果回传给网页。<input type="file"> 依赖这个回调才能拿到文件。
    var pendingFileCallback by remember { mutableStateOf<ValueCallback<Array<Uri>>?>(null) }
    // 挂起的网页权限请求：与文件选择同理，需要先等系统权限对话框出结果再 grant/deny
    var pendingPermissionRequest by remember { mutableStateOf<PendingBrowserPermissionRequest?>(null) }
    // 全屏视频内容：网页播放器请求全屏时会交给我们一个 View，需要接管它的显示与销毁
    var fullScreenContent by remember { mutableStateOf<BrowserFullScreenContent?>(null) }

    // 文件选择器结果回调
    // 使用 StartActivityForResult 而非 GetContent：网页的 file input 可能带 multiple、
    // 自定义 MIME 类型等参数，只有拿到原始 Intent 结果才能正确解析多个 URI
    val fileChooserLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val callback = pendingFileCallback
        // 先清空挂起回调再回传结果：防止同一次选择被重复回调（例如用户快速连点）
        pendingFileCallback = null
        callback?.onReceiveValue(
            // 取消选择时回传 null（而非空数组）：网页据此区分"用户取消"与"选了 0 个文件"
            if (result.resultCode == Activity.RESULT_OK) extractSelectedUris(result.data) else null
        )
    }

    // 运行时权限请求结果回调
    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { grantResults ->
        val pending = pendingPermissionRequest ?: return@rememberLauncherForActivityResult
        pendingPermissionRequest = null
        // 只把"网页请求了 且 系统已授权"的资源交给网页：
        // 网页请求的可能是 video-capture + audio-capture 两个，用户可能只同意其中一个，
        // 此时只能 grant 被同意的那部分，否则 grant 未授权资源会抛异常
        val grantable = filterGrantableWebResources(pending.request.resources, context, grantResults)
        if (grantable.isNotEmpty()) {
            pending.request.grant(grantable)
            viewModel.addLog("[权限] 已授予网页权限: ${grantable.joinToString()}")
        } else {
            // 一个都没授权：必须显式 deny，否则网页的 getUserMedia 会一直挂起等待
            pending.request.deny()
            viewModel.addLog("[权限] 网页权限请求被拒绝")
        }
    }

    // 组装 WebChromeClient 的回调集合
    // 这些回调最终会被 [createWebView] 装进 WebChromeClient，
    // 集中在这里定义的好处是：Compose 层可以直接访问 launcher / context / viewModel，
    // 而 createWebView 是纯函数式的工厂，不依赖 Compose 运行时
    val chromeHandlers = BrowserChromeHandlers(
        showFileChooser = { callback, params ->
            // 若上一次文件选择还未完成就来了新请求，先给旧回调回 null 释放它，
            // 否则网页那边的 input 元素会永远处于"等待选择"状态
            pendingFileCallback?.onReceiveValue(null)
            pendingFileCallback = callback
            try {
                fileChooserLauncher.launch(buildFileChooserIntent(params))
                true
            } catch (e: Exception) {
                // 常见原因：设备上没有能处理该 MIME 的文件选择器（如只请求了 image/* 但无相册）
                // 此时必须回传 null 让网页知道"选择失败"，否则页面会卡住
                pendingFileCallback = null
                callback.onReceiveValue(null)
                viewModel.addLog("[文件选择] 打开失败: ${e.message}")
                false
            }
        },
        requestWebPermissions = { request ->
            // 把网页的资源类型（video-capture/audio-capture）翻译成 Android 权限名
            val androidPerms = getAndroidPermissionsForWebResources(request.resources)
            // 查询其中尚未授予的权限
            val missing = PermissionUtil.getDeniedPermissions(context, androidPerms)
            if (missing.isEmpty()) {
                // 系统权限已全部具备：直接授予网页，无需再弹系统对话框
                val grantable = filterGrantableWebResources(request.resources, context)
                if (grantable.isNotEmpty()) {
                    request.grant(grantable)
                    viewModel.addLog("[权限] 已授予网页权限: ${grantable.joinToString()}")
                } else {
                    // 网页请求的资源不在我们支持范围内（如 MIDI、受保护媒体），只能拒绝
                    request.deny()
                }
            } else if (activity != null) {
                // 有缺失权限且有 Activity 上下文：先挂起请求，再发起系统权限对话框
                pendingPermissionRequest = PendingBrowserPermissionRequest(request)
                permissionLauncher.launch(missing.toTypedArray())
            } else {
                // 没有 Activity 上下文（无法弹系统对话框）：只能拒绝，避免请求永久挂起
                request.deny()
                viewModel.addLog("[权限] 当前上下文不支持系统权限请求")
            }
        },
        showCustomView = { view, callback ->
            // 网页播放器请求全屏：先让上一个全屏内容（如果存在）走完销毁流程，
            // 否则那个 callback 永远不会被回调，网页侧的 video 元素会一直停留在全屏状态
            fullScreenContent?.callback?.onCustomViewHidden()
            fullScreenContent = BrowserFullScreenContent(view, callback)
            viewModel.addLog("[浏览器] 进入全屏视频模式")
        },
        hideCustomView = {
            // 网页主动退出全屏（如按 Esc 或播放器自身按钮）：
            // 必须回调 onCustomViewHidden 告知网页"全屏视图已移除"，否则播放器状态不同步
            fullScreenContent?.callback?.onCustomViewHidden()
            fullScreenContent = null
        }
    )

    // 成功/错误消息自动清除
    // 用 LaunchedEffect(state.success) 做"定时消失"：
    // key 变化即重启协程，delay 期间若消息被新消息替换，旧协程会被取消，
    // 不会出现"旧消息的定时器把新消息清掉"的问题
    LaunchedEffect(state.success) {
        if (state.success != null) {
            kotlinx.coroutines.delay(2000)
            viewModel.clearSuccess()
        }
    }

    // 错误消息展示时间稍长（3 秒）：错误信息通常更长、更需要时间阅读
    LaunchedEffect(state.error) {
        if (state.error != null) {
            kotlinx.coroutines.delay(3000)
            viewModel.clearError()
        }
    }

    // 返回键处理：优先关闭覆盖层，再处理浏览器导航
    // 优先级从高到低的设计逻辑是"后打开的先关闭"（类似栈）：
    // 弹窗 > 上下文菜单 > 书签面板 > 历史面板 > 标签面板 > 网页后退 > 回主页
    // 这样用户无论当前叠了多少层，一次返回只退一层，符合直觉且不会误退出页面
    BackHandler(enabled = true) {
        when {
            state.isSnifferPanelOpen -> viewModel.closeSnifferPanel()
            state.linkContextMenuUrl != null -> viewModel.dismissLinkContextMenu()
            state.isBookmarkManagerOpen -> viewModel.closeBookmarkManager()
            // 历史记录面板优先级高于标签面板，保证返回键先关闭最上层的覆盖层
            state.isHistoryManagerOpen -> viewModel.closeHistoryManager()
            state.isTabManagerOpen -> viewModel.closeTabManager()
            state.mode == BrowserMode.BROWSING && state.canGoBack -> viewModel.goBack()
            state.mode == BrowserMode.BROWSING -> viewModel.goHome()
            // 已经在新标签页且无历史可退：给出提示而不是静默吞掉返回键，
            // 让用户明确知道"再按一次返回也不会有效果"，避免误以为应用卡死
            else -> Toast.makeText(context, "没有上一页了", Toast.LENGTH_SHORT).show()
        }
    }

    // 本地 URL 输入状态
    // 为什么地址栏需要一份"本地副本"而不是直接用 state.currentUrl：
    // 用户正在输入时，如果页面自身发生跳转（重定向、JS 跳转），state.currentUrl 会变化，
    // 直接绑定会导致用户输入到一半的内容被覆盖。因此维护 localUrl，
    // 并用 isEditing 标记"用户正在编辑"，编辑期间不接受外部同步。
    var localUrl by remember { mutableStateOf(state.currentUrl) }
    var isEditing by remember { mutableStateOf(false) }
    // 嗅探结果「一键清空」的二次确认弹窗显隐状态
    var showClearSniffConfirm by remember { mutableStateOf(false) }
    // URL 同步：仅在"用户未在编辑"时才把 ViewModel 的最新 URL 同步到输入框
    // 用 LaunchedEffect(state.currentUrl) 而非直接在组合体里赋值，
    // 是为了让同步动作只在 currentUrl 变化时发生，避免每次重组都写一次状态
    LaunchedEffect(state.currentUrl) {
        if (!isEditing && localUrl != state.currentUrl) {
            localUrl = state.currentUrl
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        Column(modifier = Modifier.fillMaxSize()) {
            // 顶部地址栏
            // 地址栏是纯受控组件：所有状态从外部传入，所有交互通过回调上报，
            // 自身不持有任何状态，便于测试与复用
            AddressBar(
                tabCount = state.tabCount,
                url = localUrl,
                isLoading = state.isLoading,
                canGoBack = state.canGoBack,
                canGoForward = state.canGoForward,
                isNewTab = state.mode == BrowserMode.NEW_TAB,
                isBookmarked = state.isCurrentTabBookmarked,
                onUrlChange = { newUrl ->
                    // 用户开始输入：进入编辑态，暂停外部 URL 同步
                    isEditing = true
                    localUrl = newUrl
                },
                onLoad = {
                    // 提交加载：退出编辑态、收起键盘（否则键盘会遮挡刚加载的页面）
                    isEditing = false
                    focusManager.clearFocus()
                    viewModel.loadUrl(localUrl)
                },
                onHome = {
                    // 回主页：清空地址栏文本并切换到新标签页模式
                    localUrl = ""
                    viewModel.goHome()
                },
                onBack = { viewModel.goBack() },
                onForward = { viewModel.goForward() },
                // 刷新：直接让 WebView 重新加载当前页面。
                // 这里刻意不调用 loadUrl(localUrl)：当地址栏文本与当前地址一致时，
                // loadUrl 只会把 isLoading 置为 true，而驱动加载的 key（activeTabId + url）并未变化，
                // WebView 不会真正重新加载，界面就会一直停在转圈状态直到看门狗超时。
                onRefresh = { viewModel.reloadCurrentPage() },
                onTabManager = viewModel::toggleTabManager,
                onBookmark = { viewModel.toggleBookmark() },
                onBookmarkManager = { viewModel.toggleBookmarkManager() },
                // 历史记录管理按钮入口
                onHistoryManager = { viewModel.toggleHistoryManager() }
            )

            // 加载进度条
            // 只在浏览模式展示：新标签页模式下并没有真实页面在加载，显示进度条会误导用户
            if (state.isLoading && state.mode == BrowserMode.BROWSING) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }

            // 嗅探结果提示条（动态显示进度）
            // 出现条件：正在嗅探（给用户"正在工作"的反馈）或已嗅探到链接（给用户"有收获"的入口）
            if (state.isSniffing || state.activeTabSniffedLinks.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        // 背景色区分状态：嗅探中用 tertiary（中性、进行中），
                        // 有结果用 primary（强调、可操作）
                        .background(
                            if (state.isSniffing) MaterialTheme.colorScheme.tertiaryContainer
                            else MaterialTheme.colorScheme.primaryContainer
                        )
                        // 只有确实有结果时才可点击：嗅探中点击打开空面板没有意义
                        .clickable(enabled = state.activeTabSniffedLinks.isNotEmpty()) {
                            viewModel.toggleSnifferPanel()
                        }
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        // 嗅探中的转圈指示器：尺寸压到 16dp 以匹配文字行高，避免撑高整条提示栏
                        if (state.isSniffing) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onTertiaryContainer
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                        }
                        // 文案优先级：嗅探中 > 有结果 > 失败原因 > 兜底文案
                        // 这个顺序保证用户看到的永远是最贴近当前阶段的信息
                        Text(
                            text = if (state.isSniffing) {
                                // sniffProgress 为空时用默认文案兜底，避免提示条出现空白
                                state.sniffProgress.ifEmpty { "正在嗅探..." }
                            } else if (state.activeTabSniffedLinks.isNotEmpty()) {
                                "发现 ${state.activeTabSniffedLinks.size} 个媒体链接"
                            } else if (state.sniffFailureReason.isNotEmpty()) {
                                // 失败原因用错误色展示：让用户意识到"这不是没视频，而是嗅探受阻"
                                state.sniffFailureReason
                            } else {
                                "未发现媒体链接"
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (state.isSniffing) {
                                MaterialTheme.colorScheme.onTertiaryContainer
                            } else if (state.sniffFailureReason.isNotEmpty()) {
                                MaterialTheme.colorScheme.error
                            } else {
                                MaterialTheme.colorScheme.onPrimaryContainer
                            }
                        )
                    }
                    // 右侧引导文案：降低 0.7 透明度，视觉上弱于主文案，不抢注意力
                    if (state.activeTabSniffedLinks.isNotEmpty()) {
                        Text(
                            "点击查看详情",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.7f)
                        )
                    }
                }
            }

            // 内容区
            // weight(1f) 让内容区吃掉地址栏与提示条之外的剩余高度
            Box(modifier = Modifier.weight(1f)) {
                CatCatchWebView(
                    tabs = state.tabs,
                    activeTabId = state.activeTabId,
                    snifferScript = snifferScript,
                    viewModel = viewModel,
                    chromeHandlers = chromeHandlers,
                    webViewStore = webViewStore,
                    siteConfig = state.siteConfig
                )

                // 新标签页遮罩 + WebView 加载占位
                // 两者是互斥的（if / else if）：新标签页时盖住 WebView（此时 WebView 无内容），
                // 浏览中加载时用占位层避免用户看到上一页残留的白屏/黑屏
                if (state.mode != BrowserMode.BROWSING) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(MaterialTheme.colorScheme.surface)
                    ) {
                        NewTabContent(
                            bookmarks = bookmarks,
                            onBookmarkClick = { url -> viewModel.loadUrl(url) },
                            onBookmarkDelete = { url -> viewModel.removeBookmark(url) }
                        )
                    }
                } else if (state.isLoading) {
                    // WebView 加载中时显示占位，避免白屏
                    // 用不透明 surface 背景彻底盖住 WebView：WebView 在新页面首帧到达前会残留
                    // 上一页的画面或白屏，直接暴露会让用户产生"点错了"的错觉
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(MaterialTheme.colorScheme.surface),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            CircularProgressIndicator()
                            Spacer(modifier = Modifier.height(16.dp))
                            Text(
                                text = "页面加载中...",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }

        // 悬浮嗅探按钮
        // 用外层 Box + contentAlignment 实现右下角定位，而不是给 FAB 加 offset：
        // 这样可以自动适配手势导航栏/虚拟按键的留白，不会与系统栏重叠
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(16.dp),
            contentAlignment = Alignment.BottomEnd
        ) {
            FloatingActionButton(
                onClick = { viewModel.toggleSnifferPanel() },  // 始终打开面板
                // 颜色编码当前嗅探状态：tertiary=进行中、primary=有结果可操作、surfaceVariant=空闲
                // 用户无需打开面板即可通过按钮颜色判断"现在有没有值得看的嗅探结果"
                containerColor = when {
                    state.isSniffing -> MaterialTheme.colorScheme.tertiary
                    state.activeTabSniffedLinks.isNotEmpty() -> MaterialTheme.colorScheme.primary
                    else -> MaterialTheme.colorScheme.surfaceVariant
                }
            ) {
                if (state.isSniffing) {
                    // 嗅探中：显示旋转动画
                    CircularProgressIndicator(
                        modifier = Modifier.size(24.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onTertiary
                    )
                } else {
                    Icon(
                        Icons.Default.Search,
                        contentDescription = "嗅探",
                        tint = if (state.activeTabSniffedLinks.isNotEmpty()) {
                            MaterialTheme.colorScheme.onPrimary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        }
                    )
                }
            }
        }

        // 标签管理器覆盖层
        // 从左滑入（-it/3 的起始偏移）：符合"标签栏通常在左侧"的心理预期，
        // 与书签/历史面板（从右滑入）形成空间上的区分，用户凭动画方向就能识别是哪个面板
        AnimatedVisibility(
            visible = state.isTabManagerOpen,
            enter = fadeIn() + slideInHorizontally(initialOffsetX = { -it / 3 }),
            exit = fadeOut() + slideOutHorizontally(targetOffsetX = { -it / 3 })
        ) {
            Box(modifier = Modifier.fillMaxSize()) {
                // 半透明遮罩：点击即关闭，是最符合直觉的关闭方式
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.5f))
                        .clickable { viewModel.closeTabManager() }
                )

                Row(modifier = Modifier.fillMaxSize()) {
                    // 左侧面板占 75% 宽度（与历史记录面板一致）：
                    // 之前取 33% 时，360dp 屏上只剩约 94dp 内容宽度，
                    // 连"标题 + 操作按钮"的头部行都放不下，标签标题与 URL 更是被压成一两个字，
                    // 因此放宽到 75%，同时保留 25% 的页面可见区域用于对照
                    Column(
                        modifier = Modifier
                            .fillMaxHeight()
                            .fillMaxWidth(0.75f)
                            .background(MaterialTheme.colorScheme.surface)
                            // 横向内边距压到 8dp：面板内的可用宽度要尽量留给标题与 URL
                            .padding(horizontal = 8.dp, vertical = 12.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                "标签",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                                // weight(1f) + 单行省略：标题文字占满剩余宽度，
                                // 避免在窄屏上把右侧两个操作按钮挤出面板边界
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                // 清除所有标签：直接执行不二次确认
                                // 理由：标签是"会话级"数据，丢失成本低（不像文件或下载任务不可恢复）
                                IconButton(onClick = { viewModel.closeAllTabs() }) {
                                    Icon(Icons.Default.DeleteSweep, "清除所有标签")
                                }
                                IconButton(onClick = { viewModel.newTab() }) {
                                    Icon(Icons.Default.Add, "新建标签")
                                }
                            }
                        }

                        // 头部与列表之间的间距压到 8dp：省下的垂直空间全部让给标签列表项
                        Spacer(modifier = Modifier.height(8.dp))

                        // key = { it.id }：用稳定 id 而非索引作为 key，
                        // 关闭中间某个标签时能保证列表项与状态正确对应，避免错位
                        // spacedBy(6.dp)：用统一间距取代每项自带的外边距，列表节奏更均匀
                        LazyColumn(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            items(state.tabs, key = { it.id }) { tab ->
                                TabItem(
                                    tab = tab,
                                    isActive = tab.id == state.activeTabId,
                                    onClick = { viewModel.switchTab(tab.id) },
                                    onClose = { viewModel.closeTab(tab.id) }
                                )
                            }
                        }
                    }

                    // 右侧剩余区域：点击关闭面板
                    // indication = null + 自定义 interactionSource 用于禁用点击水波纹——
                    // 这块区域面积很大，若出现涟漪会显得非常突兀
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .clickable(
                                onClick = { viewModel.closeTabManager() },
                                indication = null,
                                interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
                            )
                    )
                }
            }
        }

        // 书签管理器覆盖层
        // 从右滑入（正偏移 it/3），与标签面板（从左）形成左右对称的空间语义：
        // 左侧=会话类（标签），右侧=资料类（书签/历史），用户形成肌肉记忆后操作更快
        AnimatedVisibility(
            visible = state.isBookmarkManagerOpen,
            enter = fadeIn() + slideInHorizontally(initialOffsetX = { it / 3 }),
            exit = fadeOut() + slideOutHorizontally(targetOffsetX = { it / 3 })
        ) {
            Box(modifier = Modifier.fillMaxSize()) {
                // 半透明遮罩：点击关闭
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.5f))
                        .clickable { viewModel.closeBookmarkManager() }
                )

                // horizontalArrangement = End：让面板靠右排列
                Row(modifier = Modifier.fillMaxSize(), horizontalArrangement = Arrangement.End) {
                    // 右侧空白（点击关闭）
                    // 用 weight(1f) 吃掉左侧剩余宽度，从而把面板推到右侧
                    Box(
                        modifier = Modifier
                            .fillMaxHeight()
                            .weight(1f)
                            .clickable(
                                onClick = { viewModel.closeBookmarkManager() },
                                indication = null,
                                interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
                            )
                    )

                    // 右侧面板（宽度 50%）
                    // 书签需要展示"标题 + URL"两行信息，比标签面板需要更宽的空间，因此取 50%
                    BookmarkManagerPanel(
                        bookmarks = bookmarks,
                        onClose = { viewModel.closeBookmarkManager() },
                        onBookmarkClick = { url -> viewModel.loadBookmark(url) },
                        onBookmarkDelete = { id -> viewModel.removeBookmarkById(id) },
                        onBookmarksDelete = { ids -> viewModel.deleteSelectedBookmarks(ids) },
                        onBookmarkAdd = { title, url -> viewModel.addBookmark(title, url) },
                        onBookmarkOpenInNewTab = { url -> viewModel.openLinkInNewTab(url) }
                    )
                }
            }
        }

        // 历史记录管理覆盖层：结构与书签面板一致，右侧滑入半屏面板
        AnimatedVisibility(
            visible = state.isHistoryManagerOpen,
            enter = fadeIn() + slideInHorizontally(initialOffsetX = { it / 3 }),
            exit = fadeOut() + slideOutHorizontally(targetOffsetX = { it / 3 })
        ) {
            Box(modifier = Modifier.fillMaxSize()) {
                // 半透明遮罩，点击空白处关闭面板
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.5f))
                        .clickable { viewModel.closeHistoryManager() }
                )

                Row(modifier = Modifier.fillMaxSize(), horizontalArrangement = Arrangement.End) {
                    // 右侧空白区域（点击关闭）
                    Box(
                        modifier = Modifier
                            .fillMaxHeight()
                            .weight(1f)
                            .clickable(
                                onClick = { viewModel.closeHistoryManager() },
                                indication = null,
                                interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
                            )
                    )

                    // 右侧历史记录面板（宽度 75%）
                    // 回调分成"当前标签打开"与"新标签打开"两类：
                    // 用户浏览历史时的常见诉求是"回到刚才那页"（当前标签）与"对照两页"（新标签）
                    HistoryManagerPanel(
                        history = historyList,
                        query = historyQuery,
                        onQueryChange = { viewModel.setHistoryQuery(it) },
                        onClose = { viewModel.closeHistoryManager() },
                        onItemClick = { url -> viewModel.openHistoryInCurrentTab(url) },
                        onItemDelete = { id -> viewModel.deleteHistory(id) },
                        onItemsDelete = { ids -> viewModel.deleteSelectedHistory(ids) },
                        onClearAll = { viewModel.clearHistory() },
                        onOpenInNewTab = { url -> viewModel.openHistoryInNewTab(url) }
                    )
                }
            }
        }

        // 嗅探结果弹窗
        if (state.isSnifferPanelOpen) {
            AlertDialog(
                onDismissRequest = { viewModel.closeSnifferPanel() },
                title = {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("嗅探结果")
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            // 一键清空：带二次确认，避免误触丢失全部嗅探结果
                            // 与"清除所有标签"不同，嗅探结果需要重新触发页面才能复现，成本较高，
                            // 因此这里必须二次确认
                            TextButton(
                                onClick = { showClearSniffConfirm = true },
                                enabled = state.activeTabSniffedLinks.isNotEmpty()
                            ) {
                                Text("清空", color = MaterialTheme.colorScheme.error)
                            }
                            // 全部添加：把当前所有嗅探结果批量入队下载
                            TextButton(onClick = { viewModel.addAllTasks() }) {
                                Text("全部添加")
                            }
                        }
                    }
                },
                text = {
                    // 面板内容单独抽成组件：嗅探结果的展示/交互逻辑复杂（模式切换、变体选择、
                    // 裁剪秒数、重新嗅探等），内联在弹窗里会让本函数过长且难以维护
                    SnifferPanelContent(
                        links = state.activeTabSniffedLinks,
                        sniffMode = state.sniffMode,
                        isSniffing = state.isSniffing,
                        trimStartSeconds = state.sniffTrimStartSeconds,
                        globalTrimStartSeconds = state.globalTrimStartSeconds,
                        onSelectVariant = { url, index -> viewModel.selectVariant(url, index) },
                        onAddTask = { link -> viewModel.addTask(link) },
                        onRemoveLink = { url -> viewModel.removeSniffedLink(url) },
                        onSniffModeChange = { mode -> viewModel.setSniffMode(mode) },
                        onTrimStartChange = { seconds -> viewModel.setSniffTrimStartSeconds(seconds) },
                        onReSniff = { viewModel.reSniff() },
                        onStopSniffing = { viewModel.stopSniffing() },
                        onSaveAsDomainDefault = { mode -> viewModel.setSniffMode(mode, persistForDomain = true) }
                    )
                },
                confirmButton = {
                    TextButton(onClick = { viewModel.closeSnifferPanel() }) {
                        Text("关闭")
                    }
                },
                shape = RoundedCornerShape(16.dp)
            )
        }

        // 嗅探结果一键清空的二次确认弹窗
        if (showClearSniffConfirm) {
            AlertDialog(
                onDismissRequest = { showClearSniffConfirm = false },
                title = { Text("清空嗅探结果") },
                text = {
                    // 把具体数量写进文案：让用户在确认前清楚知道自己将损失多少条结果
                    Text("确定清空本次嗅探到的 ${state.activeTabSniffedLinks.size} 个链接？此操作不可撤销。")
                },
                confirmButton = {
                    TextButton(onClick = {
                        // 执行清空并关闭确认框，嗅探面板保持打开便于继续重新嗅探
                        viewModel.clearSniffedLinks()
                        showClearSniffConfirm = false
                    }) {
                        Text("清空", color = MaterialTheme.colorScheme.error)
                    }
                },
                dismissButton = {
                    TextButton(onClick = { showClearSniffConfirm = false }) {
                        Text("取消")
                    }
                }
            )
        }

        // 消息提示（成功）
        // 用 success / error 两条独立的 let 而非一个 when：
        // 两者理论上互斥，但独立渲染能避免"一条覆盖另一条"时的分支遗漏
        state.success?.let { message ->
            Snackbar(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(16.dp),
                // primaryContainer：成功类反馈用主色系，与错误的红色系形成明确区分
                containerColor = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer
            ) {
                Text(message)
            }
        }

        // 消息提示（失败）
        state.error?.let { message ->
            Snackbar(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(16.dp),
                containerColor = MaterialTheme.colorScheme.errorContainer,
                contentColor = MaterialTheme.colorScheme.onErrorContainer
            ) {
                Text(message)
            }
        }

        // 长按链接上下文菜单
        // 用 AlertDialog 承载而不是 DropdownMenu：
        // WebView 的长按坐标难以精确映射到 Compose 坐标系（需处理缩放、滚动偏移），
        // 用居中弹窗能稳定展示，且不会因页面滚动导致菜单错位
        state.linkContextMenuUrl?.let { url ->
            AlertDialog(
                onDismissRequest = { viewModel.dismissLinkContextMenu() },
                title = {
                    // 标题直接展示 URL：限制 2 行 + 省略号，避免超长链接把弹窗撑变形
                    Text(
                        url,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                text = {
                    Column {
                        // 在新标签页中打开
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                // clip 必须先于 clickable 调用，否则水波纹会溢出到圆角外
                                .clip(RoundedCornerShape(8.dp))
                                .clickable { viewModel.openLinkInNewTab(url) }
                                .padding(vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                Icons.Default.Add,
                                contentDescription = null,
                                modifier = Modifier.size(20.dp),
                                tint = MaterialTheme.colorScheme.primary
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Text("在新标签页中打开", style = MaterialTheme.typography.bodyLarge)
                        }
                        // 复制链接
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .clickable {
                                    // 通过系统剪贴板服务写入纯文本，label 用 "link" 便于系统去重识别
                                    val clipboard = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                                    clipboard.setPrimaryClip(android.content.ClipData.newPlainText("link", url))
                                    // 复制后立即关闭菜单，给用户"操作已完成"的即时反馈
                                    viewModel.dismissLinkContextMenu()
                                }
                                .padding(vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                Icons.Default.FileDownload,
                                contentDescription = null,
                                modifier = Modifier.size(20.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Text("复制链接", style = MaterialTheme.typography.bodyLarge)
                        }
                    }
                },
                // 空 confirmButton / dismissButton：所有操作已内联在正文里，
                // 底部按钮区留空即可（AlertDialog 要求这两个参数必须存在）
                confirmButton = {},
                dismissButton = {},
                shape = RoundedCornerShape(16.dp)
            )
        }

        // 全屏视频覆盖层
        // 网页内视频全屏时，WebChromeClient 会把播放器的原生 View 交给我们，
        // 这里用 AndroidView 把它挂到一个铺满屏幕的容器上，实现"真全屏"体验
        fullScreenContent?.let { content ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(androidx.compose.ui.graphics.Color.Black)
            ) {
                AndroidView(
                    // factory 只创建空容器：真正的播放 View 在 update 里挂载，
                    // 因为播放 View 由外部回调传入，且可能在重建时发生变化
                    factory = { ctx ->
                        FrameLayout(ctx).apply {
                            layoutParams = FrameLayout.LayoutParams(
                                FrameLayout.LayoutParams.MATCH_PARENT,
                                FrameLayout.LayoutParams.MATCH_PARENT
                            )
                        }
                    },
                    modifier = Modifier.fillMaxSize(),
                    update = { container ->
                        val customView = content.view
                        // 幂等挂载：若该 View 已经在本容器内则跳过，
                        // 否则每次 update 都重复 addView 会导致 View 被反复移除/添加而闪烁
                        if (customView.parent !== container) {
                            // 先从原父容器摘除，避免"一个 View 两个父"抛出 IllegalStateException
                            (customView.parent as? ViewGroup)?.removeView(customView)
                            container.removeAllViews()
                            container.addView(
                                customView,
                                FrameLayout.LayoutParams(
                                    FrameLayout.LayoutParams.MATCH_PARENT,
                                    FrameLayout.LayoutParams.MATCH_PARENT
                                )
                            )
                        }
                    }
                )
                // 退出全屏按钮：必须由我们主动调用 onCustomViewHidden 通知 WebView，
                // 否则网页侧的播放器状态不会复位（会卡在全屏态且无法再次进入）
                IconButton(
                    onClick = {
                        val callback = content.callback
                        // 先清空 Compose 侧状态，再回调 WebView 侧，顺序保证 UI 立即退出全屏
                        fullScreenContent = null
                        callback.onCustomViewHidden()
                    },
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(16.dp)
                ) {
                    Icon(
                        Icons.Default.Close,
                        contentDescription = "退出全屏",
                        // 强制白色：背景固定为纯黑，白色在任何主题下都有足够对比度
                        tint = androidx.compose.ui.graphics.Color.White
                    )
                }
            }
        }
    }
}

// 地址栏组件
// 设计要点：纯受控 + 纯展示，不持有任何业务状态，所有状态与动作都由外部注入。
// 这样做的收益是：地址栏可以被独立预览/测试，也便于未来替换成其他 UI 形态。
@Composable
private fun AddressBar(
    tabCount: Int,                  // 当前打开的标签页数量，显示在左侧圆形徽标上
    url: String,                    // 输入框当前文本（由外部维护的 localUrl）
    isLoading: Boolean,             // 是否正在加载：为 true 时把发送/刷新按钮替换成转圈
    canGoBack: Boolean,             // 是否可后退，决定后退按钮是否可点击
    canGoForward: Boolean,          // 是否可前进，决定前进按钮是否可点击
    isNewTab: Boolean,              // 是否处于新标签页模式：决定按钮是"发送"还是"刷新"
    isBookmarked: Boolean,          // 当前页面是否已收藏，决定星标是实心还是空心
    onUrlChange: (String) -> Unit,  // 输入内容变化回调
    onLoad: () -> Unit,             // 提交输入并加载
    onHome: () -> Unit,             // 回到主页（新标签页）
    onBack: () -> Unit,             // 后退
    onForward: () -> Unit,          // 前进
    onRefresh: () -> Unit,          // 刷新当前页
    onTabManager: () -> Unit,       // 打开标签管理面板
    onBookmark: () -> Unit,         // 收藏/取消收藏当前页
    onBookmarkManager: () -> Unit,  // 打开书签管理面板
    onHistoryManager: () -> Unit    // 打开历史记录面板
) {
    // 尺寸常量集中声明：按钮尺寸在多个地方复用，抽成变量便于统一调整
    // 左侧标签数量徽标：32dp 圆形，比上一版再收紧 4dp
    val tabButtonSize = 32.dp
    // 右侧导航图标按钮：34dp（图标 20dp），一排 4 个按钮合计只占 136dp
    val navButtonSize = 34.dp
    val navIconSize = 20.dp
    // 地址输入框高度：36dp，胶囊圆角取一半（18dp）
    val urlFieldHeight = 36.dp

    // 溢出菜单展开状态：主页 / 书签管理 / 历史记录收进"更多"菜单，
    // 把横向宽度让给地址输入框，保证域名能完整显示出来
    var moreMenuExpanded by remember { mutableStateOf(false) }

    // 整条地址栏：surfaceVariant 作为背景，与页面的 surface 形成层次对比
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .padding(horizontal = 4.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // 标签管理按钮
        // 用"数字徽标"而非图标：标签页数量本身就是用户最关心的信息，
        // 直接把数量作为按钮外观，可以省去一次点击才能知道有多少标签
        Box(
            modifier = Modifier
                .size(tabButtonSize)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.surface)
                .border(
                    width = 1.dp,
                    color = MaterialTheme.colorScheme.outlineVariant,
                    shape = CircleShape
                )
                .clickable { onTabManager() },
            contentAlignment = Alignment.Center
        ) {
            Text(
                "$tabCount",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary
            )
        }

        Spacer(modifier = Modifier.width(4.dp))

        // URL 输入框
        // 用 BasicTextField 而非 TextField：地址栏需要紧凑的胶囊造型，
        // Material 的 TextField 自带 label/内边距/下划线，改造起来比自绘更费劲
        Row(
            modifier = Modifier
                .weight(1f)
                .height(urlFieldHeight)
                .clip(RoundedCornerShape(18.dp))
                .background(MaterialTheme.colorScheme.surface)
                // 起始内边距 10dp、末尾仅 2dp：右侧刷新按钮自带点击热区，
                // 不必再叠加 12dp 内边距，省下来的宽度全部留给 URL 文本
                .padding(start = 10.dp, end = 2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            BasicTextField(
                value = url,
                onValueChange = onUrlChange,
                modifier = Modifier.weight(1f),
                singleLine = true,
                textStyle = TextStyle(
                    fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.onSurface
                ),
                // 光标用主色：在浅色输入框背景上更醒目，便于定位插入点
                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                // imeAction = Done：软键盘右下角显示"完成"，符合"输入网址后提交"的语义
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                // 键盘上点"完成"等同于点击发送按钮，避免用户还要抬手去点按钮
                keyboardActions = KeyboardActions(onDone = { onLoad() }),
                decorationBox = { innerTextField ->
                    Box {
                        // 手写 placeholder：BasicTextField 没有内置占位符支持
                        // 用"文本为空"作为条件，保证一旦有输入立即隐藏
                        if (url.isEmpty()) {
                            Text(
                                "输入网址",
                                style = TextStyle(
                                    fontSize = 13.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            )
                        }
                        innerTextField()
                    }
                }
            )

            Spacer(modifier = Modifier.width(2.dp))

            // 发送/刷新按钮
            // 同一个按钮位承担两种语义：新标签页时是"发送"（去加载），浏览中时是"刷新"
            IconButton(
                onClick = if (isNewTab) onLoad else onRefresh,
                modifier = Modifier.size(28.dp)
            ) {
                if (isLoading) {
                    // 加载中：图标换成转圈，既占用同一位置又传达了"正在进行"的信息
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp
                    )
                } else {
                    Icon(
                        if (isNewTab) Icons.AutoMirrored.Filled.Send else Icons.Default.Refresh,
                        contentDescription = if (isNewTab) "跳转" else "刷新",
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }

        Spacer(modifier = Modifier.width(2.dp))

        // 后退按钮
        // enabled = canGoBack：不可后退时按钮变灰，避免用户点击后毫无反应产生困惑
        IconButton(
            onClick = onBack,
            enabled = canGoBack,
            modifier = Modifier.size(navButtonSize)
        ) {
            Icon(
                Icons.AutoMirrored.Filled.ArrowBack,
                "后退",
                modifier = Modifier.size(navIconSize)
            )
        }

        // 前进按钮
        IconButton(
            onClick = onForward,
            enabled = canGoForward,
            modifier = Modifier.size(navButtonSize)
        ) {
            Icon(
                Icons.AutoMirrored.Filled.ArrowForward,
                "前进",
                modifier = Modifier.size(navIconSize)
            )
        }

        // 书签按钮（五角星）
        // 实心/空心切换是收藏状态最直观的表达，比文字标签更省空间
        IconButton(
            onClick = onBookmark,
            modifier = Modifier.size(navButtonSize)
        ) {
            Icon(
                if (isBookmarked) Icons.Default.Star else Icons.Outlined.StarOutline,
                "书签",
                modifier = Modifier.size(navIconSize),
                // 已收藏用主色高亮：星标是"状态指示器"，
                // 用主题主色而不是纯黑，深色模式下同样醒目
                tint = if (isBookmarked) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                }
            )
        }

        // "更多"溢出菜单按钮：把主页 / 书签管理 / 历史记录三个低频入口收进菜单
        // 之前这 3 个按钮与后退、前进、收藏并排占掉约 120dp，
        // 导致 URL 输入框只剩几十 dp（只能显示"https"几个字符）；
        // 收进菜单后地址输入框宽度增加约 100dp，足以显示完整域名
        Box {
            IconButton(
                onClick = { moreMenuExpanded = true },
                modifier = Modifier.size(navButtonSize)
            ) {
                Icon(
                    Icons.Default.MoreVert,
                    "更多",
                    modifier = Modifier.size(navIconSize)
                )
            }

            // 下拉菜单：anchored 在按钮所在 Box 上，自动贴近按钮下方弹出
            DropdownMenu(
                expanded = moreMenuExpanded,
                onDismissRequest = { moreMenuExpanded = false }
            ) {
                // 主页：回到主页（新标签页）
                DropdownMenuItem(
                    text = { Text("主页") },
                    leadingIcon = {
                        Icon(
                            Icons.Default.Home,
                            contentDescription = null,
                            modifier = Modifier.size(20.dp)
                        )
                    },
                    onClick = {
                        // 先收起菜单再执行动作，避免面板与菜单同时叠加在屏幕上
                        moreMenuExpanded = false
                        onHome()
                    }
                )

                // 书签管理：打开书签列表（与上面的"收藏"星标区分：星标操作当前页）
                DropdownMenuItem(
                    text = { Text("书签管理") },
                    leadingIcon = {
                        Icon(
                            Icons.Outlined.BookmarkBorder,
                            contentDescription = null,
                            modifier = Modifier.size(20.dp)
                        )
                    },
                    onClick = {
                        moreMenuExpanded = false
                        onBookmarkManager()
                    }
                )

                // 历史记录：打开历史记录面板（支持搜索、单删、批量删除、清空、重新打开）
                DropdownMenuItem(
                    text = { Text("历史记录") },
                    leadingIcon = {
                        Icon(
                            Icons.Default.History,
                            contentDescription = null,
                            modifier = Modifier.size(20.dp)
                        )
                    },
                    onClick = {
                        moreMenuExpanded = false
                        onHistoryManager()
                    }
                )
            }
        }
    }
}

// ==================== 新标签页内容 ====================

// 新标签页内容
// 职责：展示"收藏的常用网站"作为快捷入口，让用户打开新标签时能一键回到常用站点，
// 而不是面对一片空白。设计上刻意保持极简（只有图标网格），避免干扰浏览焦点。
@Composable
private fun NewTabContent(
    bookmarks: List<BookmarkEntity>,        // 全部书签，作为快捷入口数据源
    onBookmarkClick: (String) -> Unit,      // 点击书签：加载对应 URL
    onBookmarkDelete: (String) -> Unit      // 长按删除书签（按 URL 定位）
) {
    // 待删除书签：用非空即表示"删除确认弹窗可见"
    // 用实体而非布尔 + 外部变量的组合，可以保证弹窗内展示的标题与待删对象严格一致
    var bookmarkToDelete by remember { mutableStateOf<BookmarkEntity?>(null) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp)
    ) {
        if (bookmarks.isNotEmpty()) {
            // 固定 4 列网格：手机上 4 列刚好能在单屏展示 8~12 个常用站点，
            // 既不会让图标过小（少于 4 列图标会偏大且行数过多），也不会挤成一团
            LazyVerticalGrid(
                columns = GridCells.Fixed(4),
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(bookmarks) { bookmark ->
                    BookmarkGridItem(
                        bookmark = bookmark,
                        onClick = { onBookmarkClick(bookmark.url) },
                        // 长按即触发删除确认：比"先点菜单再点删除"更少步骤，
                        // 且新标签页上的图标没有其他操作诉求，长按语义不会冲突
                        onLongClick = { bookmarkToDelete = bookmark }
                    )
                }
            }
        } else {
            // 空态文案：明确告诉用户"这里将来会出现什么"，引导用户去收藏网站
            Text(
                "收藏网站后会在这里显示",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.align(Alignment.Center)
            )
        }
    }

    // 删除确认对话框
    // 长按容易误触，因此删除前必须确认，并在文案里带上具体标题让用户确认对象正确
    bookmarkToDelete?.let { bookmark ->
        AlertDialog(
            onDismissRequest = { bookmarkToDelete = null },
            title = { Text("删除书签") },
            text = { Text("确定删除「${bookmark.title}」？") },
            confirmButton = {
                TextButton(onClick = {
                    onBookmarkDelete(bookmark.url)
                    bookmarkToDelete = null
                }) {
                    Text("删除", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { bookmarkToDelete = null }) {
                    Text("取消")
                }
            }
        )
    }
}

// 单个书签网格项
// 视觉策略：优先展示站点 favicon；没有 favicon 时退化为"首字母色块"；再退化为通用地球图标。
// 三级降级保证任何情况下都有可辨识的视觉标识，不会出现空白方块。
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun BookmarkGridItem(
    bookmark: BookmarkEntity,   // 书签实体，提供 faviconUrl / url / title
    onClick: () -> Unit,        // 单击：打开该站点
    onLongClick: () -> Unit     // 长按：请求删除
) {
    Column(
        modifier = Modifier
            // combinedClickable 同时支持单击与长按：这是 Compose 中实现"长按删除"的标准方式
            .clip(RoundedCornerShape(12.dp))
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick
            )
            .padding(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // Favicon 图标
        Box(
            modifier = Modifier
                .size(56.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center
        ) {
            if (bookmark.faviconUrl.isNotEmpty()) {
                // 异步加载远程 favicon：AsyncImage 自带缓存与占位能力，避免自己实现图片加载
                AsyncImage(
                    model = bookmark.faviconUrl,
                    contentDescription = bookmark.title,
                    modifier = Modifier
                        .size(48.dp)
                        .clip(RoundedCornerShape(12.dp))
                )
            } else {
                // 无 favicon 时的降级方案一：取域名首字母做大写字母色块
                // try-catch 包裹 Uri.parse：某些畸形 URL 可能抛异常，不能让单个坏数据拖垮整页渲染
                val host = try {
                    android.net.Uri.parse(bookmark.url).host?.take(1)?.uppercase() ?: ""
                } catch (e: Exception) {
                    ""
                }
                if (host.isNotEmpty()) {
                    Text(
                        text = host,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )
                } else {
                    // 降级方案二：连域名都取不到时，用通用地球图标兜底
                    Icon(
                        Icons.Default.Public,
                        contentDescription = bookmark.title,
                        modifier = Modifier.size(32.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(6.dp))

        // 标题
        // maxLines = 1 + 省略号：站点标题长度不可控，必须截断以保证网格高度一致
        Text(
            text = bookmark.title,
            style = MaterialTheme.typography.bodySmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.fillMaxWidth()
        )
    }
}

// ==================== 书签管理面板 ====================

// 书签管理面板
// 功能：列表展示、多选批量删除、单个删除、手动新增、点击打开（当前页/新标签页）。
// 多选采用"显式模式"设计：只有进入选择模式才会出现勾选框与批量操作栏，
// 避免常驻勾选框让列表显得杂乱，也避免用户误触批量删除。
@Composable
private fun BookmarkManagerPanel(
    bookmarks: List<BookmarkEntity>,            // 全部书签
    onClose: () -> Unit,                        // 关闭面板
    onBookmarkClick: (String) -> Unit,          // 点击条目：在当前标签打开
    onBookmarkDelete: (Long) -> Unit,           // 删除单条（按 id）
    onBookmarksDelete: (Set<Long>) -> Unit,     // 批量删除（按 id 集合）
    onBookmarkAdd: (String, String) -> Unit,    // 新增（title, url）
    onBookmarkOpenInNewTab: (String) -> Unit    // 在新标签页打开
) {
    // 多选模式开关：false 时列表点击=打开，true 时点击=勾选
    var isSelectionMode by remember { mutableStateOf(false) }
    // 已选中的书签 id 集合：用 Set 保证去重，且便于批量删除时直接透传
    var selectedIds by remember { mutableStateOf(setOf<Long>()) }
    // 新增书签弹窗显隐
    var showAddDialog by remember { mutableStateOf(false) }
    // 批量删除确认弹窗显隐
    var showDeleteConfirmDialog by remember { mutableStateOf(false) }

    // 面板容器：占屏幕宽度 50%，与覆盖层布局中"右侧面板宽度 50%"的注释保持一致
    Column(
        modifier = Modifier
            .fillMaxHeight()
            .fillMaxWidth(0.5f)
            .background(MaterialTheme.colorScheme.surface)
            .padding(12.dp)
    ) {
        // 标题栏
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                "书签管理",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            IconButton(onClick = onClose) {
                Icon(Icons.Default.Close, "关闭")
            }
        }

        // 操作栏（根据模式切换）
        // 同一行位置根据模式切换内容，避免新增一行占用宝贵的垂直空间
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (isSelectionMode) {
                // 多选模式：显示已选数量和操作按钮
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "已选 ${selectedIds.size} 项",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    // 全选/取消全选
                    // 用一个按钮承担两种语义：已全选时点击=取消全选，否则=全选。
                    // 判断依据是"已选数量是否等于总数"，实现简单且语义清晰
                    TextButton(
                        onClick = {
                            selectedIds = if (selectedIds.size == bookmarks.size) {
                                emptySet()
                            } else {
                                bookmarks.map { it.id }.toSet()
                            }
                        }
                    ) {
                        Text(
                            if (selectedIds.size == bookmarks.size) "取消全选" else "全选",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
                Row {
                    TextButton(
                        onClick = {
                            // 退出多选模式时同步清空选中集合，
                            // 否则下次进入多选会带着上次的残留选中状态，容易误删
                            isSelectionMode = false
                            selectedIds = emptySet()
                        }
                    ) {
                        Text("取消")
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    // 批量删除入口：无选中时禁用（按钮文字也同步变灰），
                    // 这样用户不用点击就能知道"当前无可删项"
                    TextButton(
                        onClick = {
                            // 非空才打开确认弹窗：作为第一道防线，避免空集合走删除流程
                            if (selectedIds.isNotEmpty()) {
                                showDeleteConfirmDialog = true
                            }
                        },
                        enabled = selectedIds.isNotEmpty()
                    ) {
                        Text(
                            "删除",
                            color = if (selectedIds.isNotEmpty()) MaterialTheme.colorScheme.error
                            else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            } else {
                // 普通模式：显示新增和批量管理按钮
                TextButton(onClick = { showAddDialog = true }) {
                    Icon(
                        Icons.Default.Add,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("新增")
                }
                TextButton(onClick = { isSelectionMode = true }) {
                    Icon(
                        Icons.Default.DeleteSweep,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("多选")
                }
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        // 书签列表
        if (bookmarks.isNotEmpty()) {
            LazyColumn(modifier = Modifier.weight(1f)) {
                items(bookmarks, key = { it.id }) { bookmark ->
                    BookmarkItem(
                        bookmark = bookmark,
                        isSelectionMode = isSelectionMode,
                        isSelected = selectedIds.contains(bookmark.id),
                        // 同一个点击回调根据模式分流：
                        // 多选模式下是"切换该项选中状态"，普通模式下是"打开该链接"
                        // 这样列表项组件不必关心模式，逻辑收敛在面板层
                        onClick = {
                            if (isSelectionMode) {
                                selectedIds = if (selectedIds.contains(bookmark.id)) {
                                    // 已选中 -> 取消（用减号构造新集合，保证状态不可变）
                                    selectedIds - bookmark.id
                                } else {
                                    // 未选中 -> 加入
                                    selectedIds + bookmark.id
                                }
                            } else {
                                onBookmarkClick(bookmark.url)
                            }
                        },
                        onDelete = { onBookmarkDelete(bookmark.id) },
                        onOpenInNewTab = { onBookmarkOpenInNewTab(bookmark.url) }
                    )
                }
            }
        } else {
            // 空态：用 weight(1f) 占据列表区高度并居中，避免空文案贴在顶部显得像出错
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    "暂无书签",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }

    // 新增书签对话框
    if (showAddDialog) {
        AddBookmarkDialog(
            onDismiss = { showAddDialog = false },
            onConfirm = { title, url ->
                onBookmarkAdd(title, url)
                // 成功后立即关闭弹窗：不需要额外提示，列表新增一项本身就是最好的反馈
                showAddDialog = false
            }
        )
    }

    // 批量删除确认对话框
    if (showDeleteConfirmDialog) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirmDialog = false },
            title = { Text("批量删除书签") },
            // 文案带具体数量：批量操作不可撤销，必须让用户在确认前知道影响范围
            text = { Text("确定删除选中的 ${selectedIds.size} 个书签？") },
            confirmButton = {
                TextButton(onClick = {
                    onBookmarksDelete(selectedIds)
                    // 删除后重置三处状态：选中集合、多选模式、确认弹窗
                    // 任意一处遗漏都会导致界面残留"已选 N 项"等不一致状态
                    selectedIds = emptySet()
                    isSelectionMode = false
                    showDeleteConfirmDialog = false
                }) {
                    Text("删除", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirmDialog = false }) {
                    Text("取消")
                }
            }
        )
    }
}

// ==================== 历史记录管理面板 ====================

/**
 * 历史记录管理面板
 * 提供：名称/地址模糊搜索、单条删除、多选批量删除、一键清空、点击打开、长按在新标签页打开
 * @param history 当前展示的历史记录列表（已由 ViewModel 按搜索关键字过滤）
 * @param query 搜索关键字（受控输入框的当前值）
 * @param onQueryChange 搜索关键字变更回调
 * @param onClose 关闭面板回调
 * @param onItemClick 点击某条记录（在当前标签页打开）
 * @param onItemDelete 删除单条记录
 * @param onItemsDelete 批量删除记录
 * @param onClearAll 清空全部记录
 * @param onOpenInNewTab 在新标签页打开记录
 */
@Composable
private fun HistoryManagerPanel(
    history: List<HistoryEntity>,
    query: String,
    onQueryChange: (String) -> Unit,
    onClose: () -> Unit,
    onItemClick: (String) -> Unit,
    onItemDelete: (Long) -> Unit,
    onItemsDelete: (Set<Long>) -> Unit,
    onClearAll: () -> Unit,
    onOpenInNewTab: (String) -> Unit
) {
    // 多选模式开关
    var isSelectionMode by remember { mutableStateOf(false) }
    // 已选中的历史记录 ID 集合
    var selectedIds by remember { mutableStateOf(setOf<Long>()) }
    // 批量删除确认弹窗显隐
    var showBatchDeleteConfirm by remember { mutableStateOf(false) }
    // 清空全部确认弹窗显隐
    var showClearAllConfirm by remember { mutableStateOf(false) }

    // 历史面板单独加宽到 75%：
    // 历史条目要同时展示「标题 + 地址 + 访问时间」三项信息，
    // 原先固定 50% 时文本被频繁截断、头部控件也被挤压成多行，可读性很差
    Column(
        modifier = Modifier
            .fillMaxHeight()
            .fillMaxWidth(0.75f)
            .background(MaterialTheme.colorScheme.surface)
            .padding(12.dp)
    ) {
        // 标题 + 搜索 + 关闭：三者合并为同一行
        // 设计动机：此前是「标题独占一行 → 搜索框独占一行 → 操作栏再占一行」的三段式头部，
        // 在面板中显得又高又空，真正能展示记录的纵向空间被压缩得很厉害。
        // 把搜索框并入标题行后，头部少一整行；搜索框高度固定 40dp 且与两侧控件垂直居中，
        // 保证三者严格处在同一行，不会再出现「搜索框被挤高、跑到下一行」的问题。
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                "历史记录",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface
            )

            Spacer(modifier = Modifier.width(8.dp))

            // 紧凑搜索框：同时匹配标题与地址，输入即触发防抖查询
            // 用 BasicTextField 自绘胶囊造型而非 OutlinedTextField：
            // OutlinedTextField 自带最小高度（约 56dp）与内边距，无法与 40dp 的图标按钮同高，
            // 这正是「搜索框比同行控件高一截」的根源
            Row(
                modifier = Modifier
                    .weight(1f)
                    .height(40.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant)
                    .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    Icons.Default.Search,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Spacer(modifier = Modifier.width(6.dp))

                BasicTextField(
                    value = query,
                    onValueChange = onQueryChange,
                    modifier = Modifier.weight(1f),
                    singleLine = true,
                    textStyle = TextStyle(
                        fontSize = 14.sp,
                        color = MaterialTheme.colorScheme.onSurface
                    ),
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                    // 搜索语义的键盘动作：软键盘右下角显示「搜索」，符合用户预期
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    decorationBox = { innerTextField ->
                        Box {
                            // 手写占位符：BasicTextField 不支持 placeholder 参数
                            if (query.isEmpty()) {
                                Text(
                                    "搜索名称或地址",
                                    style = TextStyle(
                                        fontSize = 14.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                )
                            }
                            innerTextField()
                        }
                    }
                )

                // 有输入内容时提供一键清除关键字的入口
                if (query.isNotEmpty()) {
                    IconButton(
                        onClick = { onQueryChange("") },
                        modifier = Modifier.size(24.dp)
                    ) {
                        Icon(
                            Icons.Default.Close,
                            contentDescription = "清除搜索",
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }

            IconButton(onClick = onClose) {
                Icon(Icons.Default.Close, "关闭")
            }
        }

        // 操作栏（根据模式切换）
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (isSelectionMode) {
                // 多选模式：显示已选数量与全选操作
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "已选 ${selectedIds.size} 项",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    TextButton(
                        onClick = {
                            // 全部选中 / 取消全部选中
                            // 注意这里用的是过滤后的 history，而非全量数据：
                            // 搜索状态下"全选"语义应当是"选中当前搜索结果"，符合用户预期
                            selectedIds = if (selectedIds.size == history.size) {
                                emptySet()
                            } else {
                                history.map { it.id }.toSet()
                            }
                        }
                    ) {
                        Text(
                            // 多一个 history.isNotEmpty() 判断：
                            // 空列表时 selectedIds.size(0) == history.size(0) 会误判为"已全选"，
                            // 导致空列表上显示"取消全选"，逻辑上说不通
                            if (selectedIds.size == history.size && history.isNotEmpty()) "取消全选" else "全选",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
                Row {
                    TextButton(
                        onClick = {
                            isSelectionMode = false
                            selectedIds = emptySet()
                        }
                    ) {
                        Text("取消")
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    TextButton(
                        onClick = { if (selectedIds.isNotEmpty()) showBatchDeleteConfirm = true },
                        enabled = selectedIds.isNotEmpty()
                    ) {
                        Text(
                            "删除",
                            color = if (selectedIds.isNotEmpty()) MaterialTheme.colorScheme.error
                            else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            } else {
                // 普通模式：提供多选与清空全部入口
                // 两个按钮都加 enabled = history.isNotEmpty()：
                // 空列表上"多选"和"清空"都没有意义，禁用比点了没反应更好
                TextButton(
                    onClick = { isSelectionMode = true },
                    enabled = history.isNotEmpty()
                ) {
                    Icon(
                        Icons.Default.DeleteSweep,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("多选")
                }
                TextButton(
                    onClick = { showClearAllConfirm = true },
                    enabled = history.isNotEmpty()
                ) {
                    Icon(
                        Icons.Default.DeleteSweep,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        "清空全部",
                        color = if (history.isNotEmpty()) MaterialTheme.colorScheme.error
                        else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(4.dp))

        // 历史记录列表
        if (history.isNotEmpty()) {
            LazyColumn(modifier = Modifier.weight(1f)) {
                items(history, key = { it.id }) { item ->
                    HistoryItem(
                        history = item,
                        isSelectionMode = isSelectionMode,
                        isSelected = selectedIds.contains(item.id),
                        onClick = {
                            if (isSelectionMode) {
                                // 多选模式下点击切换选中状态
                                selectedIds = if (selectedIds.contains(item.id)) {
                                    selectedIds - item.id
                                } else {
                                    selectedIds + item.id
                                }
                            } else {
                                onItemClick(item.url)
                            }
                        },
                        onDelete = { onItemDelete(item.id) },
                        onOpenInNewTab = { onOpenInNewTab(item.url) }
                    )
                }
            }
        } else {
            // 空态区分两种原因：搜索无结果 vs 真的一条记录都没有
            // 前者用户可通过清空搜索恢复，后者需要去浏览网页才会产生记录，
            // 提示语不同才能给出正确的下一步指引
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    // 有搜索关键字时提示无匹配结果，否则提示暂无记录
                    if (query.isNotBlank()) "没有匹配的历史记录" else "暂无历史记录",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }

    // 批量删除确认对话框
    if (showBatchDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showBatchDeleteConfirm = false },
            title = { Text("批量删除历史记录") },
            text = { Text("确定删除选中的 ${selectedIds.size} 条历史记录？") },
            confirmButton = {
                TextButton(onClick = {
                    onItemsDelete(selectedIds)
                    // 删除后退出多选模式并清空选中状态
                    selectedIds = emptySet()
                    isSelectionMode = false
                    showBatchDeleteConfirm = false
                }) {
                    Text("删除", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { showBatchDeleteConfirm = false }) { Text("取消") }
            }
        )
    }

    // 清空全部确认对话框
    if (showClearAllConfirm) {
        AlertDialog(
            onDismissRequest = { showClearAllConfirm = false },
            title = { Text("清空历史记录") },
            // 明确标注"不可撤销"：历史记录一旦清空无法恢复，必须给出最强提示
            text = { Text("确定清空全部历史记录？此操作不可撤销。") },
            confirmButton = {
                TextButton(onClick = {
                    onClearAll()
                    // 清空后同样重置多选相关状态，避免残留选中项指向已删除的 id
                    selectedIds = emptySet()
                    isSelectionMode = false
                    showClearAllConfirm = false
                }) {
                    Text("清空", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearAllConfirm = false }) { Text("取消") }
            }
        )
    }
}

/**
 * 历史记录列表项
 * @param history 单条历史记录数据
 * @param isSelectionMode 是否处于多选模式（显示复选框）
 * @param isSelected 当前项是否被选中
 * @param onClick 点击回调（普通模式打开页面，多选模式切换选中）
 * @param onDelete 单条删除回调
 * @param onOpenInNewTab 在新标签页打开回调
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun HistoryItem(
    history: HistoryEntity,
    isSelectionMode: Boolean = false,
    isSelected: Boolean = false,
    onClick: () -> Unit,
    onDelete: () -> Unit,
    onOpenInNewTab: () -> Unit
) {
    // 上下文菜单显隐：长按触发，提供"新标签打开 / 删除"等操作
    var showContextMenu by remember { mutableStateOf(false) }

    // 外层 Box 用于让 DropdownMenu 能以列表项为锚点定位
    Box {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 4.dp)
                .clip(RoundedCornerShape(8.dp))
                // 选中态用 primaryContainer 高亮：多选时用户需要一眼看清哪些已被勾中，
                // 仅靠左侧复选框的勾选标记在快速滑动时容易看漏
                .background(
                    if (isSelected) MaterialTheme.colorScheme.primaryContainer
                    else MaterialTheme.colorScheme.surfaceVariant
                )
                .combinedClickable(
                    onClick = onClick,
                    // 多选模式下禁用长按菜单：此时用户意图是勾选，
                    // 弹出"打开/删除"菜单会打断多选操作节奏
                    onLongClick = { if (!isSelectionMode) showContextMenu = true }
                )
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // 多选模式下显示复选框
            if (isSelectionMode) {
                Checkbox(
                    checked = isSelected,
                    // 点击复选框本身也走 onClick：让"点勾选框"和"点整行"行为一致，
                    // 避免用户点复选框却没反应（因为事件被 Checkbox 自己消费了）
                    onCheckedChange = { onClick() },
                    modifier = Modifier.padding(end = 8.dp)
                )
            }

            Column(modifier = Modifier.weight(1f)) {
                // 页面标题（为空时直接展示地址，避免出现两条完全相同的文本）
                Text(
                    history.title.ifBlank { history.url },
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    color = if (isSelected) MaterialTheme.colorScheme.onPrimaryContainer
                    else MaterialTheme.colorScheme.onSurface
                )
                // 有标题时才单独展示地址，避免与标题重复
                // 这是刻意的"信息去重"：标题已等于 URL 时再显示一行 URL 是纯噪音
                if (history.title.isNotBlank()) {
                    Text(
                        history.url,
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        color = if (isSelected) MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.7f)
                        else MaterialTheme.colorScheme.outline
                    )
                }
            }

            // 访问时间移到右侧与删除按钮同行
            // 原先时间独占第三行，每条记录高度被撑到三行，一屏只能看到五六条；
            // 移到右侧后高度收敛为两行，信息密度明显提升，同时时间与操作按钮形成右侧信息簇，视觉更整齐
            Text(
                formatHistoryTime(history.visitedAt),
                style = MaterialTheme.typography.labelSmall,
                color = if (isSelected) MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.7f)
                else MaterialTheme.colorScheme.outline
            )

            // 单条删除按钮（非多选模式时显示）
            // 多选模式下隐藏：此时整行点击是"勾选"，若同时出现删除按钮，
            // 用户容易误点导致单条被直接删除（没有二次确认）
            if (!isSelectionMode) {
                Spacer(modifier = Modifier.width(4.dp))
                IconButton(
                    onClick = onDelete,
                    modifier = Modifier.size(32.dp)
                ) {
                    Icon(
                        Icons.Default.Close,
                        "删除该记录",
                        modifier = Modifier.size(18.dp),
                        tint = MaterialTheme.colorScheme.error
                    )
                }
            }
        }

        // 长按弹出菜单：在新标签页打开
        DropdownMenu(
            expanded = showContextMenu,
            onDismissRequest = { showContextMenu = false }
        ) {
            DropdownMenuItem(
                text = { Text("在新标签页打开") },
                onClick = {
                    // 先关闭菜单再执行动作，避免动作引起界面变化时菜单仍悬浮在旧位置
                    showContextMenu = false
                    onOpenInNewTab()
                }
            )
        }
    }
}

/**
 * 把历史记录的访问时间戳格式化为「月-日 时:分」
 * 只保留到分钟：历史记录通常按天/按小时回忆，精确到秒既无意义又占用横向空间。
 * @param timestamp 毫秒时间戳
 * @return 格式化后的时间文本；格式化失败时返回空串（避免崩溃）
 */
private fun formatHistoryTime(timestamp: Long): String {
    return try {
        java.text.SimpleDateFormat("MM-dd HH:mm", java.util.Locale.getDefault()).format(timestamp)
    } catch (e: Exception) {
        ""
    }
}

// ==================== 新增书签对话框 ====================

// 新增书签对话框
// 设计：标题与网址两个必填项，任一为空则禁用"添加"按钮，
// 把校验前置到 UI 层，避免把非法数据传到 ViewModel 后再做无效往返。
@Composable
private fun AddBookmarkDialog(
    onDismiss: () -> Unit,                       // 取消/点击外部关闭
    onConfirm: (String, String) -> Unit          // 确认添加（title, url）
) {
    // 弹窗内部状态：仅在弹窗生命周期内有效，关闭即丢弃，符合"未提交不保留"的语义
    var title by remember { mutableStateOf("") }
    var url by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("新增书签") },
        text = {
            Column {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("标题") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true
                )
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedTextField(
                    value = url,
                    onValueChange = { url = it },
                    label = { Text("网址") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    // 用 placeholder 提示协议头：减少用户输入 "www.xxx.com" 这类不完整地址的概率
                    placeholder = { Text("https://") }
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(title, url) },
                // 双字段非空校验：这是最基础且必要的约束，宁可按钮灰掉也不允许提交空数据
                enabled = title.isNotBlank() && url.isNotBlank()
            ) {
                Text("添加")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消")
            }
        }
    )
}

// ==================== 书签管理项 ====================

// 书签列表项
// 与 HistoryItem 结构高度相似，但信息维度不同：书签不需要展示访问时间，
// 因此独立成一个组件而非强行复用，避免用大量条件分支污染同一个组件。
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun BookmarkItem(
    bookmark: BookmarkEntity,
    isSelectionMode: Boolean = false,    // 是否多选模式（决定是否显示复选框）
    isSelected: Boolean = false,         // 是否被选中（决定高亮背景）
    onClick: () -> Unit,                 // 点击（打开 或 切换选中）
    onDelete: () -> Unit,                // 单条删除
    onOpenInNewTab: () -> Unit           // 在新标签页打开（长按菜单）
) {
    // 长按上下文菜单显隐
    var showContextMenu by remember { mutableStateOf(false) }

    Box {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 8.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(
                    if (isSelected) MaterialTheme.colorScheme.primaryContainer
                    else MaterialTheme.colorScheme.surfaceVariant
                )
                .combinedClickable(
                    onClick = onClick,
                    // 多选模式下屏蔽长按菜单，保持交互语义单一
                    onLongClick = { if (!isSelectionMode) showContextMenu = true }
                )
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // 多选框（多选模式下显示）
            if (isSelectionMode) {
                Checkbox(
                    checked = isSelected,
                    // 勾选框点击复用整行点击逻辑，保证两种点击方式结果一致
                    onCheckedChange = { onClick() },
                    modifier = Modifier.padding(end = 8.dp)
                )
            }

            // Favicon
            // 尺寸比网格版（56dp）更小（40dp）：列表项高度受限，图标过大挤压文字
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(MaterialTheme.colorScheme.surface),
                contentAlignment = Alignment.Center
            ) {
                if (bookmark.faviconUrl.isNotEmpty()) {
                    AsyncImage(
                        model = bookmark.faviconUrl,
                        contentDescription = null,
                        modifier = Modifier
                            .size(32.dp)
                            .clip(RoundedCornerShape(6.dp))
                    )
                } else {
                    // 与网格项一致的三级降级：favicon -> 首字母 -> 地球图标
                    val host = try {
                        android.net.Uri.parse(bookmark.url).host?.take(1)?.uppercase() ?: ""
                    } catch (e: Exception) {
                        ""
                    }
                    if (host.isNotEmpty()) {
                        Text(
                            text = host,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        )
                    } else {
                        Icon(
                            Icons.Default.Public,
                            contentDescription = null,
                            modifier = Modifier.size(24.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.width(12.dp))

            // 书签信息
            Column(modifier = Modifier.weight(1f)) {
                // 标题行：选中态换用 onPrimaryContainer 保证在 primaryContainer 背景上的对比度
                Text(
                    bookmark.title,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    color = if (isSelected) MaterialTheme.colorScheme.onPrimaryContainer
                    else MaterialTheme.colorScheme.onSurface
                )
                // URL 行：字号更小、颜色更弱，形成明确的"主次"信息层级
                Text(
                    bookmark.url,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    color = if (isSelected) MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.7f)
                    else MaterialTheme.colorScheme.outline
                )
            }

            // 删除按钮（非选择模式时显示）
            // 与历史记录项同理：多选模式下隐藏，避免"勾选"与"删除"两种点击语义打架
            if (!isSelectionMode) {
                IconButton(
                    onClick = onDelete,
                    modifier = Modifier.size(32.dp)
                ) {
                    Icon(
                        Icons.Default.Close,
                        "删除",
                        modifier = Modifier.size(18.dp),
                        tint = MaterialTheme.colorScheme.error
                    )
                }
            }
        }

        // 长按弹出菜单
        DropdownMenu(
            expanded = showContextMenu,
            onDismissRequest = { showContextMenu = false }
        ) {
            DropdownMenuItem(
                text = { Text("在新窗口打开") },
                // leadingIcon 提供视觉锚点，让菜单项更像"操作"而非纯文本
                leadingIcon = {
                    Icon(
                        Icons.Default.Add,
                        contentDescription = null,
                        modifier = Modifier.size(20.dp)
                    )
                },
                onClick = {
                    showContextMenu = false
                    onOpenInNewTab()
                }
            )
        }
    }
}

// ==================== 标签项 ====================

// 标签列表项
// 视觉编码：当前激活标签用 primaryContainer 高亮，其余用 surfaceVariant，
// 让用户在一列标签中一眼定位"我现在在看哪个"。
@Composable
private fun TabItem(
    tab: Tab,               // 标签数据（含标题、URL、是否新标签页）
    isActive: Boolean,      // 是否为当前激活标签
    onClick: () -> Unit,    // 切换到此标签
    onClose: () -> Unit     // 关闭此标签
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            // 列表项之间的间距已由 LazyColumn 的 spacedBy 统一提供，
            // 这里不再叠加外层上下边距，避免出现"双倍空隙"压缩可展示的标签数量
            .clip(RoundedCornerShape(8.dp))
            .background(
                if (isActive) MaterialTheme.colorScheme.primaryContainer
                else MaterialTheme.colorScheme.surfaceVariant
            )
            .clickable { onClick() }
            // 内边距横向 10dp / 纵向 8dp：面板已加宽，收紧内边距让标题与 URL 拿到更多字符宽度
            .padding(horizontal = 10.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            // 标题：displayTitle 内部已处理"无标题时回退到 URL"的逻辑
            Text(
                tab.displayTitle,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                color = if (isActive) MaterialTheme.colorScheme.onPrimaryContainer
                else MaterialTheme.colorScheme.onSurfaceVariant
            )
            // 仅在非新标签页时展示 URL：新标签页没有 URL，显示空行会造成列表高度不齐
            if (!tab.isNewTab) {
                Text(
                    tab.url,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    color = MaterialTheme.colorScheme.outline
                )
            }
        }

        // 标题区与关闭按钮之间留 6dp 间隔：避免长标题的文字紧贴关闭图标造成误触
        Spacer(modifier = Modifier.width(6.dp))

        // 关闭按钮：尺寸压到 28dp（图标 16dp），在保证可点按的同时尽量不侵占标题宽度
        IconButton(
            onClick = onClose,
            modifier = Modifier.size(28.dp)
        ) {
            Icon(
                Icons.Default.Close,
                "关闭",
                modifier = Modifier.size(16.dp)
            )
        }
    }
}

// ==================== 嗅探结果弹窗内容 ====================

// 嗅探结果弹窗的正文内容
// 职责：展示嗅探到的媒体链接，并提供嗅探模式切换、重新嗅探、裁剪起点设置等操作。
// 拆成独立组件的理由：这部分交互密度极高（模式下拉、变体选择、批量添加、逐条删除），
// 内联进 BrowserScreen 会让主函数难以阅读。
@Composable
private fun SnifferPanelContent(
    links: List<com.catcatch.ui.browser.model.SniffedLink>,  // 当前嗅探到的媒体链接列表
    sniffMode: SniffMode,                                    // 当前嗅探模式（决定后续下载策略）
    isSniffing: Boolean,                                     // 是否正在嗅探（控制按钮语义）
    trimStartSeconds: Int,                                   // 本次嗅探会话的裁剪起点（秒）
    globalTrimStartSeconds: Int,                             // 全局默认裁剪起点，作为"跟随默认"的参照
    onSelectVariant: (String, Int) -> Unit,                  // 选择某链接的某个清晰度变体（url, 变体索引）
    onAddTask: (com.catcatch.ui.browser.model.SniffedLink) -> Unit,  // 单条加入下载队列
    onRemoveLink: (String) -> Unit,                          // 从嗅探结果中移除某条
    onSniffModeChange: (SniffMode) -> Unit,                  // 切换嗅探模式（仅本次生效）
    onTrimStartChange: (Int) -> Unit,                        // 修改本次会话的裁剪起点
    onReSniff: () -> Unit,                                   // 重新嗅探当前页面
    onStopSniffing: () -> Unit,                              // 中止正在进行的嗅探
    onSaveAsDomainDefault: (SniffMode) -> Unit               // 把当前模式保存为该站点的默认
) {
    // 模式下拉菜单显隐
    var modeDropdownExpanded by remember { mutableStateOf(false) }
    // 裁剪起点输入对话框的显隐状态
    var showTrimDialog by remember { mutableStateOf(false) }

    Column {
        // 嗅探模式切换 + 重新嗅探按钮
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                "嗅探模式",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                // 重新嗅探按钮（文字按钮）
                // 同一按钮按状态切换语义：嗅探中=停止，空闲=重新嗅探。
                // 这样嗅探过程中用户始终有"中断"的能力，不会被困在无限等待里
                TextButton(
                    onClick = if (isSniffing) onStopSniffing else onReSniff
                ) {
                    if (isSniffing) {
                        // 进行中：转圈 + "停止嗅探"，让按钮本身传达进度
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("停止嗅探", style = MaterialTheme.typography.bodySmall)
                    } else {
                        Icon(
                            Icons.Default.Refresh,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("重新嗅探", style = MaterialTheme.typography.bodySmall)
                    }
                }

                Spacer(modifier = Modifier.width(4.dp))

                // 模式切换
                // 用 AssistChip + DropdownMenu 的组合：chip 视觉轻量，适合放在弹窗标题区；
                // 下拉菜单承载多个选项，避免平铺按钮占满一行
                Box {
                    AssistChip(
                        onClick = { modeDropdownExpanded = true },
                        label = { Text(sniffMode.label) }
                    )
                    DropdownMenu(
                        expanded = modeDropdownExpanded,
                        onDismissRequest = { modeDropdownExpanded = false }
                    ) {
                        // SniffMode.entries 遍历全部枚举，新增模式时无需改动此处 UI
                        SniffMode.entries.forEach { mode ->
                            DropdownMenuItem(
                                text = { Text(mode.label) },
                                onClick = {
                                    onSniffModeChange(mode)
                                    modeDropdownExpanded = false
                                }
                            )
                        }
                    }
                }
            }
        }

        // 保存为站点默认按钮
        // 与上面的"切换模式"区分：切换只影响本次，保存才会持久化到该域名的配置里。
        // 嗅探中禁用：此时页面可能正在跳转，域名上下文不稳定，保存容易记错站点
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End
        ) {
            TextButton(
                onClick = { onSaveAsDomainDefault(sniffMode) },
                enabled = !isSniffing
            ) {
                Icon(Icons.Default.Bookmark, null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(4.dp))
                Text("保存为站点默认", style = MaterialTheme.typography.bodySmall)
            }
        }

        Spacer(modifier = Modifier.height(4.dp))

        // 视频裁剪起点设置：对本弹窗内添加的所有任务生效，默认跟随全局设置
        // 整行可点击进入输入弹窗：把"当前值展示"与"修改入口"合并在一行，
        // 既节省垂直空间，又让用户一眼看到当前生效策略
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(8.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
                .clickable { showTrimDialog = true }
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Default.ContentCut,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    "裁剪开头",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            // 显示当前生效描述：跟随全局 / 不裁剪 / 裁掉 N 秒
            // 三种状态必须区分清楚：TRIM_FOLLOW_GLOBAL 是"哨兵值"，表示动态跟随全局设置，
            // 若直接把它当数字展示会显示成 -1 这类无意义内容
            Text(
                text = when {
                    trimStartSeconds == com.catcatch.domain.model.TRIM_FOLLOW_GLOBAL ->
                        // 跟随全局时，把全局的实际值一并展示，用户不必再去设置页查
                        if (globalTrimStartSeconds > 0) "跟随全局 (${globalTrimStartSeconds}秒)" else "跟随全局 (不裁剪)"
                    trimStartSeconds == 0 -> "不裁剪"
                    else -> "裁掉 ${trimStartSeconds}秒"
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary
            )
        }

        // 裁剪起点输入对话框
        if (showTrimDialog) {
            // 输入框初始值：跟随全局时显示全局值，否则显示当前设定值
            // 这样用户点进来看到的是一个"具体的数字"，而不是抽象的"跟随全局"，
            // 便于在此基础上微调
            var inputText by remember {
                mutableStateOf(
                    if (trimStartSeconds == com.catcatch.domain.model.TRIM_FOLLOW_GLOBAL) globalTrimStartSeconds.toString()
                    else trimStartSeconds.toString()
                )
            }
            AlertDialog(
                onDismissRequest = { showTrimDialog = false },
                title = { Text("视频裁剪起点") },
                text = {
                    Column {
                        // 说明文案写清三个要点：作用范围、0 的含义、上限值
                        // 把规则前置说明，能显著减少用户的试错次数
                        Text(
                            "本次嗅探添加的所有视频都会应用该设置，裁掉视频开头的指定秒数。\n填 0 表示不裁剪，最长 86400 秒。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        OutlinedTextField(
                            value = inputText,
                            // 输入过滤：只允许数字，并限制最长 6 位
                            // 双重约束（字符集 + 长度）保证输入永远不会溢出 Int 范围
                            onValueChange = { inputText = it.filter { ch -> ch.isDigit() }.take(6) },
                            label = { Text("裁剪开头秒数") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                },
                confirmButton = {
                    TextButton(onClick = {
                        // 兜底转换：非法输入（空串）归零，超范围值夹到 [0, 86400]
                        // 86400 = 24 小时，超过这个长度基本不可能是正常视频
                        val seconds = inputText.toIntOrNull()?.coerceIn(0, 86400) ?: 0
                        onTrimStartChange(seconds)
                        showTrimDialog = false
                    }) { Text("确定") }
                },
                dismissButton = {
                    Row {
                        // 恢复为跟随全局设置
                        // 单独提供这个按钮，是因为用户改成固定值后往往还需要"改回默认"的能力，
                        // 若只能填数字，就再也回不到动态跟随状态了
                        TextButton(onClick = {
                            onTrimStartChange(com.catcatch.domain.model.TRIM_FOLLOW_GLOBAL)
                            showTrimDialog = false
                        }) { Text("跟随全局") }
                        TextButton(onClick = { showTrimDialog = false }) { Text("取消") }
                    }
                }
            )
        }

        Spacer(modifier = Modifier.height(8.dp))

        // 结果数量统计：给用户一个明确的"收获"量化指标
        Text(
            "共 ${links.size} 个链接",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        Spacer(modifier = Modifier.height(8.dp))

        // 可滚动链接列表
        // heightIn(max = 400.dp)：限制最大高度，避免链接很多时把弹窗撑到超出屏幕
        // （AlertDialog 内容超高会导致底部按钮被挤出可视区域）
        LazyColumn(
            modifier = Modifier.heightIn(max = 400.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // key = { it.url }：URL 是嗅探结果的天然唯一标识，
            // 用它作为 key 能保证删除某条后其余卡片的动画与状态正确复用
            items(links, key = { it.url }) { link ->
                SniffedLinkItem(
                    link = link,
                    onSelectVariant = { index -> onSelectVariant(link.url, index) },
                    onAdd = { onAddTask(link) },
                    onRemove = { onRemoveLink(link.url) }
                )
            }
        }

        // 空状态显示
        // 只在"确实没有结果且不在嗅探中"时展示：嗅探中列表为空是正常的中间态，
        // 此时提示"未发现链接"会让用户误以为已经失败了
        if (links.isEmpty() && !isSniffing) {
            Spacer(modifier = Modifier.height(16.dp))
            Text(
                "未发现 M3U8 链接",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.fillMaxWidth(),
                textAlign = androidx.compose.ui.text.style.TextAlign.Center
            )
            Spacer(modifier = Modifier.height(8.dp))
            // 空态直接给"重新嗅探"入口：用户最常见的下一步动作就是再试一次，
            // 不必让他先关闭弹窗再点悬浮按钮
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center
            ) {
                TextButton(onClick = onReSniff) {
                    Icon(Icons.Default.Refresh, null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("重新嗅探")
                }
            }
        }
    }
}

// ==================== 嗅探链接卡片 ====================

// 单条嗅探结果卡片
// 信息布局自上而下：文件名+来源 → 元信息（大小/编码/分辨率数）→ 变体选择 → 操作按钮。
// 这种"从标识到细节再到动作"的顺序，符合用户浏览列表时的认知路径。
@Composable
private fun SniffedLinkItem(
    link: com.catcatch.ui.browser.model.SniffedLink,  // 单条嗅探结果
    onSelectVariant: (Int) -> Unit,                   // 选择变体（索引）
    onAdd: () -> Unit,                                // 加入下载队列
    onRemove: () -> Unit                              // 从结果中移除
) {
    // 变体下拉菜单显隐
    var dropdownExpanded by remember { mutableStateOf(false) }

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp)
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            // 第一行：文件名 + 来源标签
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                // 文件名兜底：fileName 为空时截取 URL 最后一段的前 30 个字符，
                // 保证卡片上永远有一段可辨识的标识文本
                Text(
                    link.fileName.ifEmpty { link.url.substringAfterLast("/").take(30) },
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )

                Spacer(modifier = Modifier.width(8.dp))

                // 来源标签
                // 不同来源用不同颜色区分，帮助用户判断该链接的可靠性：
                // NETWORK=真实网络请求（最可信）、DOM=页面结构解析、DEEP_SCAN=深度扫描、PLAYER=播放器内部
                val sourceColor = when (link.source) {
                    com.catcatch.ui.browser.model.SniffSource.NETWORK -> MaterialTheme.colorScheme.tertiary
                    com.catcatch.ui.browser.model.SniffSource.DOM -> MaterialTheme.colorScheme.primary
                    com.catcatch.ui.browser.model.SniffSource.DEEP_SCAN -> MaterialTheme.colorScheme.secondary
                    com.catcatch.ui.browser.model.SniffSource.PLAYER -> MaterialTheme.colorScheme.tertiaryContainer
                }
                // 背景用 sourceColor 的 0.15 透明度：形成柔和的底色，
                // 文字用原色保证可读性，比实心色块更轻量
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(4.dp))
                        .background(sourceColor.copy(alpha = 0.15f))
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                ) {
                    Text(
                        link.source.label,
                        style = MaterialTheme.typography.labelSmall,
                        color = sourceColor
                    )
                }
            }

            Spacer(modifier = Modifier.height(4.dp))

            // 第二行：时长 + 文件大小 + 编码 + 变体信息
            // 每项都有"有无"判断：元信息不一定全部可得（例如尚未解析完的 M3U8），
            // 缺失时直接不渲染，避免出现 "未知"、"null" 之类的噪音
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // 新增: 估算文件大小或时长
                if (link.estimatedSizeText != "未知") {
                    Text(
                        link.estimatedSizeText,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                // 新增: 编码格式
                if (link.selectedCodecDisplay.isNotEmpty()) {
                    Text(
                        link.selectedCodecDisplay,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (link.variants.isNotEmpty()) {
                    Text(
                        "${link.variants.size} 个分辨率",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // 第三行：变体选择
            // 只有多码率 M3U8（hasVariants）才需要选清晰度；单码率的直接下载即可
            if (link.hasVariants) {
                Spacer(modifier = Modifier.height(8.dp))

                Box {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant)
                            .clickable { dropdownExpanded = true }
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        // getOrElse + first() 双重兜底：
                        // 若 selectedVariantIndex 越界（例如变体列表被重新解析后变短），
                        // 回退到第一个变体，保证这里永远不抛 IndexOutOfBoundsException
                        val selected = link.variants.getOrElse(link.selectedVariantIndex) { link.variants.first() }
                        Text(
                            "${selected.resolutionText} · ${selected.bandwidthText}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Icon(
                            Icons.Default.Refresh,
                            contentDescription = "选择分辨率",
                            modifier = Modifier.size(16.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    // 变体下拉菜单：列出全部分辨率，每项展示"分辨率 · 编码 · 附加元信息"
                    // forEachIndexed 而非 forEach：需要索引作为 onSelectVariant 的入参
                    DropdownMenu(
                        expanded = dropdownExpanded,
                        onDismissRequest = { dropdownExpanded = false }
                    ) {
                        link.variants.forEachIndexed { index, variant ->
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        "${variant.resolutionText} · ${variant.codecDisplay} · ${variant.metaText}",
                                        style = MaterialTheme.typography.bodySmall
                                    )
                                },
                                onClick = {
                                    onSelectVariant(index)
                                    dropdownExpanded = false
                                }
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            // 底部：移除 + 添加下载按钮
            // 用 SpaceBetween 把两个按钮推到两端：
            // "移除"是破坏性操作（靠左、红色），"添加下载"是主操作（靠右），
            // 位置与色彩双重区分能显著降低误点概率
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                TextButton(onClick = onRemove) {
                    Icon(
                        Icons.Default.Close,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                        tint = MaterialTheme.colorScheme.error
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("移除", color = MaterialTheme.colorScheme.error)
                }
                TextButton(onClick = onAdd) {
                    Icon(
                        Icons.Default.FileDownload,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("添加下载")
                }
            }
        }
    }
}

// ==================== WebView 保留仓库 ====================

// WebView 跨页面保留仓库
// 为什么需要它：
// 一级导航使用 NavHost，切到「主页/下载/设置」时浏览器页会被整体销毁（离开组合），
// 此前在 onDispose 里直接 destroy 所有 WebView，导致用户切回浏览器时所有标签
// 都要重新创建 WebView 并重新 loadUrl —— 表现为"每次切回都强制刷新一次页面"，
// 滚动位置、JS 状态、播放进度全部丢失。
// 解决思路：把 WebView 实例放进这个仓库（由 MainScreen 持有，生命周期与主界面一致），
// 浏览器页销毁时只把 WebView 从容器摘下而不销毁，切回时再原样挂回新容器，
// 因为地址没变，LaunchedEffect 也不会再触发 loadUrl，页面自然保持原状。
// 注意：仓库只在主线程访问（创建/挂载/销毁 WebView 都必须在主线程），因此不加锁。
class BrowserWebViewStore {

    /**
     * tabId -> WebView 实例映射
     * 直接暴露可变 Map，供 [CatCatchWebView] 当作"实例注册表"使用（增删都在同一个表里同步）
     */
    val views: MutableMap<String, WebView> = mutableMapOf()

    /**
     * tabId -> 最近一次已下发给 WebView 的加载地址
     * 用途：切回浏览器时判断"这次地址变化是不是用户主动要求的新导航"。
     * 若只比较 tab.url 与 webView.url，遇到 SPA 改 hash、页面正在加载等场景会误判成地址变化
     * 而触发一次多余的 loadUrl；记录上次请求的地址后，同一地址不会重复下发。
     */
    private val lastRequestedUrls: MutableMap<String, String?> = mutableMapOf()

    /**
     * 读取某个标签最近一次已下发的加载地址
     * @param tabId 标签 id
     * @return 上次请求加载的地址，从未请求过时为 null
     */
    fun lastRequestedUrl(tabId: String): String? = lastRequestedUrls[tabId]

    /**
     * 记录某个标签最近一次已下发的加载地址
     * @param tabId 标签 id
     * @param url 已下发给 WebView 的地址
     */
    fun recordRequestedUrl(tabId: String, url: String) {
        lastRequestedUrls[tabId] = url
    }

    /**
     * 销毁并移除某个标签的 WebView（标签被关闭时调用）
     * @param tabId 要销毁的标签 id
     */
    fun destroy(tabId: String) {
        lastRequestedUrls.remove(tabId)
        views.remove(tabId)?.let { destroyWebView(it) }
    }

    /**
     * 销毁仓库中的全部 WebView（主界面销毁时调用，防止原生内存泄漏）
     */
    fun destroyAll() {
        views.values.forEach { destroyWebView(it) }
        views.clear()
        lastRequestedUrls.clear()
    }

    /**
     * 按官方推荐顺序销毁单个 WebView
     * 顺序：置空 client → 移出父容器 → 停止加载 → 移除子视图 → destroy，
     * 任意一步失败都吞掉异常，保证批量清理不会因单个实例异常而中断
     * @param webView 待销毁的 WebView 实例
     */
    private fun destroyWebView(webView: WebView) {
        try {
            webView.webViewClient = WebViewClient()
            (webView.parent as? ViewGroup)?.removeView(webView)
            webView.stopLoading()
            webView.removeAllViews()
            webView.destroy()
        } catch (_: Exception) {
        }
    }
}

// ==================== WebView（多实例管理）====================

// WebView 容器与多标签实例管理
// 核心设计：为每个标签各创建一个 WebView 实例，全部挂载在同一个 FrameLayout 上，
// 通过 visibility 控制显隐（而不是销毁重建）。这样做的好处：
// 1) 切换标签时无需重新加载页面，保留滚动位置与播放进度；
// 2) 各标签的 JS 状态、Cookie 上下文互不干扰；
// 3) 代价是内存占用随标签数线性增长，因此配合"切换/关闭时及时 destroy"来收敛。
@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun CatCatchWebView(
    tabs: List<Tab>,                                              // 全部标签
    activeTabId: String,                                          // 当前活跃标签 id
    snifferScript: String,                                        // 注入的嗅探脚本
    viewModel: BrowserViewModel,                                  // 浏览器 ViewModel（提供 JS 执行、状态回传入口）
    chromeHandlers: BrowserChromeHandlers,                         // WebChromeClient 各类回调的宿主处理逻辑
    webViewStore: BrowserWebViewStore,                            // 跨页面保留的 WebView 仓库（切 Tab 不重建、不刷新）
    siteConfig: com.catcatch.ui.browser.model.SiteConfig? = null    // 当前站点配置（决定 UA、嗅探策略等）
) {
    // tabId -> WebView 的映射：直接复用仓库里的同一张表（而不是每次组合新建空 Map），
    // 这样从其他一级页面切回浏览器时，已有 WebView 仍在表里，update 会把它重新挂回容器，
    // 不会走"新建实例 → loadUrl"的重建路径
    val webViews = webViewStore.views
    val context = LocalContext.current

    // 注册 JS 执行和导航回调
    // 用 SideEffect 而非 LaunchedEffect：这些是"同步副作用"，
    // 需要在每次成功重组后立即把最新的 lambda 交给 ViewModel，
    // 否则 ViewModel 持有的会是上一次组合的旧闭包（捕获了过期的 activeTabId）
    SideEffect {
        // JS 执行桥：ViewModel 需要往当前页面注入脚本时，通过这里转发到活跃 WebView
        viewModel.registerJsExecutor { script ->
            webViews[activeTabId]?.evaluateJavascript(script, null)
        }
        // 导航动作桥：把 ViewModel 的语义化动作（back/forward/reload）翻译成 WebView 调用
        viewModel.registerWebviewAction { action ->
            when (action) {
                "back" -> webViews[activeTabId]?.goBack()
                "forward" -> webViews[activeTabId]?.goForward()
                "reload" -> webViews[activeTabId]?.reload()
            }
        }
    }

    // 为活跃标签加载 URL
    // 用 LaunchedEffect(activeTabId, currentTab?.url) 双 key：
    // - activeTabId 变化 → 切换标签，需要让新标签的 WebView 加载它自己的 URL
    // - url 变化 → 同一标签被要求跳转到新地址（例如点击书签、地址栏输入）
    val currentTab = tabs.find { it.id == activeTabId }
    LaunchedEffect(activeTabId, currentTab?.url) {
        val webView = webViews[activeTabId] ?: return@LaunchedEffect
        val tab = currentTab ?: return@LaunchedEffect
        // 双重判空 + 三重判定：避免对空 URL 发起加载，也避免切回浏览器时被强制刷新一次
        // 1) tab.url 为空（新标签页）→ 不加载；
        // 2) webView.url == tab.url → WebView 当前展示的就是这个地址，无需再加载；
        // 3) 本次地址与"上次已下发给该 WebView 的地址"相同 → 说明地址没被用户改过，
        //    只是界面重建/切标签引起的重新检查（如从其他一级页面切回），同样不加载。
        //    若只看 webView.url，SPA 改 hash 或页面仍在加载时会被误判成"地址变了"而重新加载。
        if (tab.url.isEmpty()) return@LaunchedEffect
        val alreadyShowing = webView.url == tab.url
        val sameAsLastRequest = webViewStore.lastRequestedUrl(tab.id) == tab.url && webView.url != null
        if (!alreadyShowing && !sameAsLastRequest) {
            webViewStore.recordRequestedUrl(tab.id, tab.url)
            webView.loadUrl(tab.url)
        }
    }

    // 记录上一次已应用到容器的「结构签名」
    // 为什么需要它：AndroidView 的 update 块在任意一次重组中都会执行，
    // 而本组件频繁因地址栏输入、加载态、嗅探进度等变化而重组，
    // 若每次都完整跑一遍「创建 WebView → 遍历可见性 → 置顶 → 清理」，
    // 就会在主线程产生大量无意义的布局计算（bringChildToFront 会触发 requestLayout）。
    // 用签名比对后，只有真正影响子视图结构的因素（标签集合、活跃标签、加载态）变化时才执行。
    // 这里刻意用 AtomicReference 而不是 mutableStateOf：
    // update 块本身处在组合阶段，若读写 Snapshot 状态会反过来触发新的重组，
    // 用普通引用容器可以只做「记忆」而不参与快照系统。
    val lastAppliedKey = remember { java.util.concurrent.atomic.AtomicReference<String?>(null) }

    // 承载所有 WebView 的帧布局引用：
    // 不能在 update 里用 swipeRefresh.getChildAt(0) 取容器 —— SwipeRefreshLayout 构造时
    // 会先把内部的刷新指示器（mCircleView，CircleImageView）作为第 0 个子 View 加进去，
    // 我们 addView(frame) 之后 frame 实际是第 1 个子 View，取 0 会拿到指示器并转换失败，
    // 导致 update 直接提前返回、WebView 永远不会被创建（表现为页面空白但下拉能触发刷新）。
    // 因此在 factory 中创建 frame 时就把引用存入这个 holder，update 直接取用。
    val webViewContainer = remember { java.util.concurrent.atomic.AtomicReference<android.widget.FrameLayout?>(null) }

    // 下拉刷新指示器的配色：直接取当前 Material 主题色，
    // 避免写死颜色导致深色模式/动态取色下指示器与界面风格割裂
    val refreshIndicatorColor = MaterialTheme.colorScheme.primary.toArgb()
    val refreshBackgroundColor = MaterialTheme.colorScheme.surface.toArgb()

    // 容器 + 子视图管理
    AndroidView(
        // factory 创建下拉刷新容器：SwipeRefreshLayout 作为最外层，
        // 内部再放一个 FrameLayout 承载所有标签的 WebView。
        // 为什么不直接在 Compose 侧做下拉手势：WebView 是原生 View，
        // 会优先消费触摸事件，Compose 的 pointerInput 很难稳定拦截；
        // SwipeRefreshLayout 原生支持"子视图无法继续向上滚动时才拦截下拉"的判定，
        // 且自带指示器与回弹动画，是 WebView 下拉刷新的标准做法。
        factory = { ctx ->
            // 承载 WebView 的帧布局：所有标签实例都挂在这里，通过 visibility 切换
            val frame = android.widget.FrameLayout(ctx).apply {
                layoutParams = android.widget.FrameLayout.LayoutParams(
                    android.widget.FrameLayout.LayoutParams.MATCH_PARENT,
                    android.widget.FrameLayout.LayoutParams.MATCH_PARENT
                )
            }
            // 记录容器引用，供 update 块直接使用（规避 SwipeRefreshLayout 子 View 顺序陷阱）
            webViewContainer.set(frame)
            SwipeRefreshLayout(ctx).apply {
                layoutParams = android.widget.FrameLayout.LayoutParams(
                    android.widget.FrameLayout.LayoutParams.MATCH_PARENT,
                    android.widget.FrameLayout.LayoutParams.MATCH_PARENT
                )
                // 指示器配色跟随主题
                setColorSchemeColors(refreshIndicatorColor)
                setProgressBackgroundColorSchemeColor(refreshBackgroundColor)
                // 下拉到阈值松手时触发：交给 ViewModel 统一下发 reload 指令，
                // 这样刷新按钮与下拉刷新共用同一条加载态/看门狗链路
                setOnRefreshListener {
                    viewModel.reloadCurrentPage()
                }
                // 关键判定：WebView 已经向下滚动过时不允许触发下拉刷新，
                // 否则用户只是想往回滚页面却会被误判成刷新。
                // 默认实现依赖 View.canScrollVertically，对 WebView 并不可靠
                // （WebView 的滚动偏移不一定会反映到父容器的滚动计算上），
                // 因此显式检查活跃 WebView 的 scrollY 与 canScrollVertically。
                setOnChildScrollUpCallback { _, _ ->
                    // 注意：factory 只会执行一次，这里不能捕获组合期的 activeTabId（会一直停留在首个标签），
                    // 必须实时从 ViewModel 状态读取当前活跃标签
                    val activeWebView = webViews[viewModel.state.value.activeTabId]
                    activeWebView != null &&
                        (activeWebView.scrollY > 0 || activeWebView.canScrollVertically(-1))
                }
                addView(frame)
            }
        },
        modifier = Modifier.fillMaxSize(),
        update = { swipeRefresh ->
            // 直接从 holder 取出承载 WebView 的帧布局（不能用 getChildAt(0)：
            // SwipeRefreshLayout 的第 0 个子 View 是内部刷新指示器，不是我们的容器）
            val container = webViewContainer.get() ?: return@AndroidView
            val tabIds = tabs.map { it.id }.toSet()

            // 结构签名：标签 ID + 是否已导航 + 活跃标签 + 活跃标签加载态
            // 这四项决定了 WebView 的增删、可见性与层级顺序，其余状态变化不影响容器结构
            val activeTab = tabs.find { it.id == activeTabId }

            // 下拉刷新指示器与加载态保持同步：
            // 加载开始（含下拉触发）→ 转圈；加载结束（首帧可见/失败/超时）→ 收起。
            // 必须放在结构签名提前返回之前，否则加载态变化但结构未变时会漏掉同步，
            // 指示器就会一直转下去。
            val isLoadingActive = activeTab?.isLoading == true
            if (swipeRefresh.isRefreshing != isLoadingActive) {
                swipeRefresh.isRefreshing = isLoadingActive
            }

            val structureKey = buildString {
                tabs.forEach { append(it.id).append(':').append(it.url.isNotEmpty()).append(';') }
                append('|').append(activeTabId)
                append('|').append(activeTab?.isLoading == true)
            }
            if (structureKey == lastAppliedKey.get()) {
                // 结构未变化：直接返回，避免重复创建/遍历/置顶带来的主线程开销
                return@AndroidView
            }
            lastAppliedKey.set(structureKey)

            // 步骤一：为新增的标签创建 WebView；已保留的 WebView 则重新挂回当前容器
            // 判断条件里的 tab.url.isNotEmpty()：新标签页（还没输入地址）不需要创建 WebView，
            // 避免为空白标签白白占用一份 WebView 内存
            for (tab in tabs) {
                val existing = webViews[tab.id]
                if (existing != null) {
                    // 仓库里已有实例：从其他一级页面切回浏览器时，旧容器已随页面销毁，
                    // WebView 处于"无父容器"状态，这里把它重新挂到新容器上即可继续显示，
                    // 不需要重新创建、也不会触发重新加载
                    if (existing.parent !== container) {
                        (existing.parent as? ViewGroup)?.removeView(existing)
                        container.addView(existing)
                    }
                    continue
                }
                if (tab.url.isNotEmpty()) {
                    val webView = createWebView(context, tab.id, snifferScript, viewModel, chromeHandlers, siteConfig)
                    webView.visibility = android.view.View.INVISIBLE  // 先隐藏，加载完成后显示
                    webViews[tab.id] = webView
                    container.addView(webView)
                }
            }

            // 可见性管理：仅当活跃标签或加载状态变化时更新，减少不必要的布局计算
            // 三态设计：
            // - 非活跃标签 → GONE（不参与布局与绘制，彻底省电省算力）
            // - 活跃且加载中 → INVISIBLE（占位但不绘制，由 Compose 层的加载遮罩接管显示）
            // - 活跃且加载完成 → VISIBLE
            for ((id, view) in webViews) {
                val desiredVisibility = when {
                    id != activeTabId -> android.view.View.GONE
                    activeTab?.isLoading == true -> android.view.View.INVISIBLE
                    else -> android.view.View.VISIBLE
                }
                // 只在需要变化时写 visibility：重复赋值会触发无谓的 requestLayout
                if (view.visibility != desiredVisibility) {
                    view.visibility = desiredVisibility
                }
                // 活跃标签置顶：确保它绘制在所有兄弟 View 之上，不被残留层遮挡
                // 同样只在层级确实不对时才调用，bringChildToFront 会触发一次布局
                if (id == activeTabId && container.indexOfChild(view) != container.childCount - 1) {
                    container.bringChildToFront(view)
                }
            }

            // 步骤三：清理已关闭标签对应的 WebView
            // 必须显式 destroy()：WebView 持有大量原生内存与渲染线程资源，
            // 仅从父容器移除而不 destroy 会造成内存泄漏
            val toRemove = webViews.keys.filter { it !in tabIds }
            for (id in toRemove) {
                // 交给仓库销毁：会同时清掉该标签的"上次请求地址"记录，避免残留脏数据
                webViewStore.destroy(id)
            }
        }
    )

    // Composable 销毁时清理
    DisposableEffect(Unit) {
        onDispose {
            // 先解绑 ViewModel 侧的回调：否则 ViewModel 仍持有旧闭包引用，
            // 后续触发 JS 执行会调用到已经不在当前界面的 WebView
            viewModel.registerJsExecutor(null)
            viewModel.registerWebviewAction(null)
            // 关键：这里只把 WebView 从容器摘下，不销毁也不清空仓库。
            // 切到其他一级页面时浏览器页会被销毁，WebView 由 MainScreen 持有的
            // [BrowserWebViewStore] 继续保活；切回来时重新挂回容器即可恢复原页面，
            // 不会重建实例、不会重新加载（真正销毁发生在关闭标签或主界面销毁时）
            webViews.values.forEach { webView ->
                try {
                    (webView.parent as? ViewGroup)?.removeView(webView)
                } catch (_: Exception) {
                }
            }
        }
    }
}

// 创建单个标签对应的 WebView 实例
// 职责：完成全部 WebSettings 配置、Cookie 开启、JS 桥注册、长按链接处理、WebViewClient/ChromeClient 挂载。
// 之所以集中在一个工厂函数里创建，是为了保证所有标签的 WebView 配置完全一致，
// 避免某个标签因配置遗漏而出现"嗅探不到"这类难以定位的差异问题。
private fun createWebView(
    context: android.content.Context,
    tabId: String,                                                // 归属标签 id，用于状态回传时定位
    snifferScript: String,                                        // 待注入的嗅探脚本
    viewModel: BrowserViewModel,
    chromeHandlers: BrowserChromeHandlers,
    siteConfig: com.catcatch.ui.browser.model.SiteConfig? = null
): WebView {
    return WebView(context).apply {
        settings.apply {
            // 嗅探依赖 JS 执行，必须开启；domStorage 是多数站点正常运行的前提
            javaScriptEnabled = true
            domStorageEnabled = true
            // 允许 JS 触发开窗（部分播放器的广告/跳转逻辑依赖此开关，关闭会导致播放器初始化失败）
            javaScriptCanOpenWindowsAutomatically = true
            // 关闭本地文件与 content:// 访问：浏览器场景不需要，关闭可显著降低攻击面
            allowFileAccess = false
            allowContentAccess = false
            // 不要求用户手势即可播放：否则自动播放的视频不会被加载，嗅探会漏掉大量 M3U8
            mediaPlaybackRequiresUserGesture = false
            // 缩放相关：支持双指缩放，但隐藏系统自带的 +/- 缩放控件（视觉上更干净）
            setSupportZoom(true)
            builtInZoomControls = true
            displayZoomControls = false
            // 使用宽视口 + 概览模式：让网页按桌面宽度排版后再整体缩放，
            // 这是移动端浏览器展示非移动适配站点的标准做法
            useWideViewPort = true
            loadWithOverviewMode = true
            // UA 策略：站点配置要求桌面 UA 时直接用桌面串（某些站点据此下发不同的媒体清单）；
            // 否则使用默认 UA，但去掉 "; wv)" 标记——很多站点检测到 WebView 标识会降级或拒绝服务
            userAgentString = if (siteConfig?.useDesktopUA == true) {
                DESKTOP_USER_AGENT
            } else {
                android.webkit.WebSettings.getDefaultUserAgent(context).replace("; wv)", ")")
            }
        }

        // 启用 Cookie 管理，保持浏览态与下载态一致
        // 关键点：下载器复用同一 CookieJar，才能访问需要登录/鉴权的媒体地址
        val cookieManager = android.webkit.CookieManager.getInstance()
        cookieManager.setAcceptCookie(true)
        // 允许第三方 Cookie：很多站点的媒体域名与主站域名不同，不开启会拿不到鉴权 Cookie
        cookieManager.setAcceptThirdPartyCookies(this@apply, true)

        // 注册 JS 嗅探桥：网页侧脚本通过 window.<BRIDGE_NAME> 调用这些方法回传嗅探结果
        addJavascriptInterface(
            SnifferBridge(
                // 页面结构解析到的 M3U8 地址：附带 headers 以便下载时还原鉴权上下文
                m3u8FoundCallback = { m3u8Url, headers ->
                    viewModel.onM3u8Sniffed(m3u8Url, headers, SniffSource.DOM, tabId)
                },
                // 日志回传：统一加 "[JS] " 前缀，便于在日志面板中与原生日志区分
                logCallback = { message -> viewModel.addLog("[JS] $message") },
                // 标题回传：JS 侧解析到的标题，作为 onReceivedTitle 的补充来源
                titleCallback = { title -> viewModel.onPageTitleChanged(title, tabId) }
            ),
            SnifferBridge.BRIDGE_NAME
        )

        // 长按链接：命中链接或"图片包裹的链接"时弹出上下文菜单
        // 只处理这两类 HitTestResult，其余类型（如普通图片、空白区域）不拦截，
        // 保持系统默认的长按行为（文本选择等）不被破坏
        setOnLongClickListener {
            val hitTestResult = hitTestResult
            if (hitTestResult.type == WebView.HitTestResult.SRC_ANCHOR_TYPE ||
                hitTestResult.type == WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE
            ) {
                val url = hitTestResult.extra
                // 取不到 URL 时返回 false，交回系统处理，避免"点了没反应"的假死感
                if (!url.isNullOrEmpty()) {
                    viewModel.showLinkContextMenu(url)
                    true
                } else false
            } else false
        }

        webChromeClient = object : WebChromeClient() {
            // 加载进度回调：进度到 100 时刷新前进/后退可用状态
            // 放在 100 而非每次回调都更新，是为了避免高频触发 ViewModel 状态变更导致重组风暴
            override fun onProgressChanged(view: WebView, newProgress: Int) {
                super.onProgressChanged(view, newProgress)
                if (newProgress >= 100) {
                    viewModel.updateNavigationState(view.canGoBack(), view.canGoForward(), tabId)
                }
            }

            /**
             * 页面标题变化回调
             * 这是系统在 document.title 变化时主动通知的最可靠时机，
             * 可覆盖 SPA 路由切换、异步渲染后标题才更新的场景
             */
            override fun onReceivedTitle(view: WebView?, title: String?) {
                super.onReceivedTitle(view, title)
                // 过滤空白标题与 about:blank 等无效标题，避免覆盖已有有效标题
                if (!title.isNullOrBlank() && !title.startsWith("about:")) {
                    viewModel.onPageTitleChanged(title, tabId)
                }
            }

            /**
             * 网页请求打开文件选择器回调（如 <input type="file">）
             * 返回 true 表示"由我们接管"，此时必须在稍后调用 filePathCallback 回传结果，
             * 否则页面侧的选择框会一直处于等待状态（再次点击也不会有反应）
             */
            override fun onShowFileChooser(
                webView: WebView?,
                filePathCallback: ValueCallback<Array<Uri>>?,
                fileChooserParams: FileChooserParams?
            ): Boolean {
                // 任一参数为空时返回 false，交回系统默认实现，避免空指针
                if (filePathCallback == null || fileChooserParams == null) return false
                // 实际弹窗逻辑外置到 chromeHandlers：它持有 ActivityResultLauncher，
                // 而 WebChromeClient 匿名对象无法直接注册系统结果回调
                return chromeHandlers.showFileChooser(filePathCallback, fileChooserParams)
            }

            /**
             * 网页请求系统权限（摄像头/麦克风/DRM 受保护媒体）
             * 例如网页调用 getUserMedia 时触发，必须响应，否则相关功能会直接失败
             */
            override fun onPermissionRequest(request: PermissionRequest) {
                chromeHandlers.requestWebPermissions(request)
            }

            /**
             * 权限请求被取消回调
             * 典型场景是用户在系统权限弹窗上点了"拒绝"，或页面主动撤销了请求。
             * 这里只记录日志用于排查，不改变任何状态
             */
            override fun onPermissionRequestCanceled(request: PermissionRequest?) {
                super.onPermissionRequestCanceled(request)
                viewModel.addLog("[权限] 网页权限请求已取消")
            }

            /**
             * 网页请求进入全屏（HTML5 视频全屏播放）
             * 必须把传入的 view 挂到一个全屏容器上，否则视频无法真正全屏
             */
            override fun onShowCustomView(view: View, callback: CustomViewCallback) {
                chromeHandlers.showCustomView(view, callback)
            }

            /**
             * 网页请求退出全屏
             * 与 onShowCustomView 成对出现，负责把全屏容器拆除并恢复普通布局
             */
            override fun onHideCustomView() {
                chromeHandlers.hideCustomView()
            }

            /**
             * JS alert() 弹窗
             * 返回 true 表示已由我们处理：WebView 不会弹出默认样式（无样式的系统对话框），
             * 而是使用与 App 风格一致的 Material 对话框
             */
            override fun onJsAlert(
                view: WebView?, url: String?, message: String?, result: JsResult?
            ): Boolean {
                // message 可能为 null，统一转为空串避免崩溃
                showJsMessageDialog(context, "网页提示", message.orEmpty(), result)
                return true
            }

            /**
             * JS confirm() 弹窗
             * 与 alert 的唯一区别是需要"取消"按钮：用户点取消时 result.cancel()，
             * 页面侧 confirm() 返回 false
             */
            override fun onJsConfirm(
                view: WebView?, url: String?, message: String?, result: JsResult?
            ): Boolean {
                showJsMessageDialog(context, "网页确认", message.orEmpty(), result, showCancel = true)
                return true
            }

            /**
             * JS prompt() 弹窗
             * 需要提供一个文本输入框，并把用户输入的内容通过 result.confirm(text) 回传给页面
             */
            override fun onJsPrompt(
                view: WebView?, url: String?, message: String?,
                defaultValue: String?, result: JsPromptResult?
            ): Boolean {
                showJsPromptDialog(context, message.orEmpty(), defaultValue.orEmpty(), result)
                return true
            }
        }

        // 标记「本轮页面加载是否已经完成嗅探脚本注入」
        // 为什么需要这个标记：onPageCommitVisible 与 onPageFinished 都会尝试注入嗅探脚本，
        // 前者在页面首帧可见时触发（通常比后者早数秒），后者作为兜底；
        // 同一个页面文档只需注入一次，重复 evaluateJavascript 会让整份 sniffer.js 再解析执行一遍，纯属浪费。
        // 每次 onPageStarted（新一轮加载开始）都会把它复位，保证新页面能重新注入。
        val snifferInjected = java.util.concurrent.atomic.AtomicBoolean(false)

        /**
         * 向当前页面注入完整嗅探能力（早期拦截器 + sniffer.js 本体 + 模式初始化）
         *
         * 为什么必须在 onPageCommitVisible 就注入，而不能只等 onPageFinished：
         * 此前加载遮罩一直盖到 onPageFinished 才撤掉，用户看到页面时嗅探已经就绪；
         * 现在为了消除「一直转圈」，onPageCommitVisible 就会撤掉遮罩并显示页面，
         * 而 onPageFinished 仍可能因为埋点、长连接请求迟迟不来。
         * 若此时还等 onPageFinished 才注入，用户在页面可见后立刻点播放，
         * 播放器发出的 M3U8/媒体请求就会落在「脚本尚未注入」的空窗期里 —— 结果就是嗅探不到任何地址。
         * onPageCommitVisible 是新文档首帧提交的可靠信号，此刻 JS 上下文一定属于新页面，
         * 在这里注入可以保证「用户能操作页面时，嗅探已经武装完毕」。
         *
         * 幂等性说明：sniffer.js 内部对各 hook 都有初始化标记（state.networkInitialized 等），
         * 早期拦截器也有 _catcatchEarlyHooked 保护，重复执行不会在原型链上叠加多层包装。
         *
         * @param view 目标 WebView
         */
        fun injectSniffer(view: WebView) {
            if (snifferScript.isEmpty()) {
                // 脚本为空属于异常配置，打警告日志便于定位「为什么嗅探完全没反应」
                android.util.Log.w("CatCatch", "注入嗅探脚本失败: snifferScript 为空, mode=${viewModel.state.value.sniffMode}")
                return
            }
            // CAS 保证同一轮页面加载只注入一次：commitVisible 与 finished 可能紧挨着触发
            if (!snifferInjected.compareAndSet(false, true)) return
            // 第一步：补注入早期拦截器。onPageStarted 中的注入经常落在旧文档上并随导航丢失，
            // 这里在新文档里再注入一次（内部有幂等保护），确保页面后续的 XHR/fetch 都能被记录下来
            view.evaluateJavascript(EARLY_INTERCEPTOR_SCRIPT, null)
            // 第二步：注入完整嗅探脚本本体（定义 CatCatchSniffer 对象及其全部方法）
            view.evaluateJavascript(snifferScript, null)
            // 第三步：按当前嗅探模式调用对应的初始化入口
            // 分模式设计的意义：不同模式下 hook 的范围与代价差异很大，
            // 由用户按站点特性选择，避免「全开」带来的性能损耗
            val currentMode = viewModel.state.value.sniffMode
            val initScript = when (currentMode) {
                com.catcatch.ui.browser.SniffMode.AUTO -> "CatCatchSniffer.init()"
                com.catcatch.ui.browser.SniffMode.NETWORK -> "CatCatchSniffer.initNetworkOnly()"
                com.catcatch.ui.browser.SniffMode.DOM -> "CatCatchSniffer.initDomOnly()"
                com.catcatch.ui.browser.SniffMode.DEEP_SCAN -> "CatCatchSniffer.deepScan()"
                com.catcatch.ui.browser.SniffMode.DISGUISE -> "CatCatchSniffer.initDisguise()"
            }
            android.util.Log.d("CatCatch", "injectSniffer: mode=$currentMode, script=$initScript, snifferLen=${snifferScript.length}")
            view.evaluateJavascript(initScript, null)
        }

        webViewClient = object : WebViewClient() {
            /**
             * 网络请求拦截回调（嗅探的第一主战场）
             * 这是 WebView 中最可靠的媒体请求发现点：无论请求由 HLS.js、原生 video 标签
             * 还是动态拼接的 JS 发起，最终都会经过这里。
             * 注意：返回 null 表示"不拦截，继续走默认网络栈"，我们只做旁路观测。
             */
            override fun shouldInterceptRequest(
                view: WebView, request: WebResourceRequest
            ): WebResourceResponse? {
                val url = request.url.toString()
                // 注意：此回调在 WebView IO 线程执行，不能调用 view.url 等主线程方法
                // 通过 request headers 的 Referer 获取页面 URL
                val pageUrl = request.requestHeaders["Referer"]
                // 原生层广告过滤（在 shouldInterceptRequest 拦截，避免广告 .mp4 进入嗅探列表）
                // 这里直接返回 super：交由系统处理，等价于"不处理"，但语义上表明是广告所以跳过嗅探
                if (SiteConfigs.isAdUrl(url)) {
                    return super.shouldInterceptRequest(view, request)
                }
                when {
                    // M3U8 播放列表：嗅探的核心目标，优先级最高
                    url.contains(".m3u8", ignoreCase = true) -> {
                        android.util.Log.d("CatCatch", "[Kotlin] 网络拦截 M3U8: ${url.take(100)}")
                        viewModel.onNetworkM3u8Sniffed(url, tabId)
                    }
                    // 其他直链媒体格式：DASH 清单(.mpd)、普通 MP4、FLV、WebM
                    // 这些同样可作为下载目标，交给直链嗅探分支处理
                    url.contains(".mpd", ignoreCase = true) ||
                    url.contains(".mp4", ignoreCase = true) ||
                    url.contains(".flv", ignoreCase = true) ||
                    url.contains(".webm", ignoreCase = true) -> {
                        viewModel.onDirectMediaSniffed(url, pageUrl, tabId)
                    }
                }
                // 始终返回 super：只观测不阻断，保证网页自身功能不受影响
                return super.shouldInterceptRequest(view, request)
            }

            // 原生兜底：捕获 JS 拦截器遗漏的伪装资源（如 index.jpg 在 JS hook 生效前就被请求）
            // 这是早期拦截器与 sniffer.js 之外的第三道防线
            override fun onLoadResource(view: WebView, resourceUrl: String?) {
                super.onLoadResource(view, resourceUrl)
                if (resourceUrl.isNullOrEmpty()) return
                val lower = resourceUrl.lowercase()
                // 只匹配 manifest 伪装（index.jpg/index.ts），不匹配分片文件（CLS-000.jpg 等）
                // 这条规则很关键：分片文件数量极多（几百上千个），若都上报会把结果列表彻底淹没
                val isDisguised = lower.contains("index.jpg") || lower.contains("index.ts") ||
                    lower.contains("index.jpeg") || lower.contains("index.png")
                if (isDisguised) {
                    android.util.Log.d("CatCatch", "[Kotlin] onLoadResource 发现伪装URL: ${resourceUrl.take(100)}")
                    viewModel.onNetworkM3u8Sniffed(resourceUrl, tabId)
                }
            }

            /**
             * 页面主框架导航拦截
             * 返回 true 表示"阻止本次跳转"，用于拦掉广告落地页
             */
            override fun shouldOverrideUrlLoading(
                view: WebView, request: WebResourceRequest
            ): Boolean {
                val requestUrl = request.url.toString()
                // 根据站点配置决定是否拦截广告（默认拦截）
                // 用 siteConfig?.blockAds != false 表达"未配置时默认开启"的语义
                if (viewModel.state.value.siteConfig?.blockAds != false && SiteConfigs.isAdUrl(requestUrl)) {
                    viewModel.addLog("拦截广告: ${requestUrl.take(50)}...")
                    // 拦截的是主框架导航时，这次导航被整体取消，WebView 不会再产生加载回调：
                    // 若此时界面正处于加载态（例如刚点了广告链接触发了 onPageStarted），
                    // 没有这段兜底就会一直停在「页面加载中」的转圈上
                    if (request.isForMainFrame) {
                        viewModel.onPageLoadFailed(tabId)
                    }
                    return true
                }
                return false
            }

            /**
             * SSL 证书错误处理
             * 两种策略：
             * - 严格模式：直接 cancel()，阻止用户访问不受信任的站点（安全优先）
             * - 宽松模式：proceed() 放行，保证某些证书配置不规范但确实可用的站点能正常浏览
             */
            override fun onReceivedSslError(
                view: WebView, handler: SslErrorHandler, error: SslError
            ) {
                if (viewModel.state.value.sslStrictMode) {
                    viewModel.addLog("[SSL] 证书错误，已拦截: ${error.url?.take(80)}")
                    handler.cancel()
                    // 严格模式拦截后必须主动解除加载态：
                    // cancel() 会中断这次加载，但部分机型/部分证书错误下 WebView 不会再回调
                    // onReceivedError 或 onPageFinished，isLoading 就会一直保持为 true，
                    // 界面停留在「页面加载中」的转圈上，用户既看不到内容也看不到错误提示。
                    viewModel.onPageLoadFailed(tabId)
                } else {
                    viewModel.addLog("[SSL] 证书错误，已忽略: ${error.url?.take(80)}")
                    handler.proceed()
                }
            }

            /**
             * 网络错误回调
             * 只处理主框架错误（isForMainFrame）：子资源失败（图片、埋点等）属于常态，
             * 全部上报会把日志淹没，反而掩盖真正导致白屏的关键错误
             */
            override fun onReceivedError(
                view: WebView, request: WebResourceRequest, error: WebResourceError
            ) {
                if (request.isForMainFrame) {
                    viewModel.addLog("[错误] ${error.errorCode}: ${error.description} | ${request.url?.toString()?.take(80)}")
                    // 主框架加载失败：立即解除加载态，避免用户面对一个永远转圈的界面
                    viewModel.onPageLoadFailed(tabId)
                }
            }

            /**
             * HTTP 错误状态码回调（如 403、404、500）
             * 同样只关心主框架：媒体资源返回 403 是很常见的鉴权失败，
             * 但真正需要用户感知的是"页面打不开"
             */
            override fun onReceivedHttpError(
                view: WebView, request: WebResourceRequest, errorResponse: WebResourceResponse
            ) {
                if (request.isForMainFrame) {
                    viewModel.addLog("[HTTP ${errorResponse.statusCode}] ${request.url?.toString()?.take(80)}")
                }
            }

            /**
             * 页面开始加载回调
             * 这是最早能拿到 URL 的时机，也是注入"早期拦截器"的唯一窗口
             */
            override fun onPageStarted(view: WebView, url: String?, favicon: android.graphics.Bitmap?) {
                super.onPageStarted(view, url, favicon)
                // 通知 ViewModel：重置该标签的加载态、更新地址栏、开始记录历史
                url?.let { viewModel.onPageStarted(it, tabId) }

                // 新一轮页面加载开始：复位注入标记，让新文档能够重新走一遍注入流程
                // 否则从上一页继承下来的 true 会让新页面跳过注入，嗅探直接失效
                snifferInjected.set(false)

                // 提前注入最小 XHR/fetch 拦截器，在页面脚本执行前 hook 网络请求
                // 解决 HLS.js 的 M3U8 请求在 sniffer.js 完整注入前就已完成的问题
                // 注意：这次注入可能落在「旧文档」的 JS 上下文里而随导航丢失，
                // 因此 onPageCommitVisible / onPageFinished 还会在新文档中再补注一次（脚本内部幂等）
                view.evaluateJavascript(EARLY_INTERCEPTOR_SCRIPT, null)
            }

            /**
             * 页面内容首帧提交显示回调
             *
             * 这是「用户已经能看到页面」的可靠信号，比 onPageFinished 更早也更稳定：
             * onPageFinished 必须等所有子资源（图片、埋点、长连接请求）全部结束才触发，
             * 一旦站点存在永不返回的请求，该回调可能永远不来，界面就会一直停在加载遮罩上。
             * 因此这里一旦收到「内容已可见」，就立即解除加载态并让 WebView 变为可见。
             *
             * 注意仍然要判断是否为活跃标签：后台标签提交内容时不能抢走可见性，
             * 否则用户会看到后台页面覆盖当前正在浏览的页面。
             */
            override fun onPageCommitVisible(view: WebView, url: String?) {
                super.onPageCommitVisible(view, url)
                // 仅活跃标签需要接管可见性；后台标签保持 INVISIBLE，等被切换时再显示
                if (tabId == viewModel.state.value.activeTabId) {
                    view.visibility = android.view.View.VISIBLE
                }
                // 无论前后台都同步加载态：内容已可见就不该再显示加载遮罩
                viewModel.onPageCommitVisible(url, tabId)

                // 关键修复点：页面一旦可见，用户随时可能点击播放按钮，因此必须在「解除加载遮罩」的同一时刻
                // 完成嗅探脚本注入。此前只在 onPageFinished 注入，页面提前可见后用户先点播放、
                // 播放器的媒体请求先发出去，脚本后注入 —— 请求已经结束，嗅探结果自然为空。
                // 此时 JS 上下文已确定属于新文档，注入的脚本一定生效，不存在「落在旧文档」的问题。
                if (snifferScript.isNotEmpty()) {
                    injectSniffer(view)
                    // 回放早期拦截器在首帧提交前暂存的响应（例如页面内联脚本提前发起的请求）
                    view.evaluateJavascript(EARLY_RESPONSE_FLUSH_SCRIPT, null)
                }
            }

            /**
             * 页面加载完成回调
             * 职责较多：恢复可见性、同步标题、写历史、刷新导航态、注入完整嗅探脚本、补报早期捕获结果
             */
            override fun onPageFinished(view: WebView, url: String?) {
                super.onPageFinished(view, url)
                // 仅当前活跃标签加载完成后显示，避免后台标签覆盖
                // 后台标签加载完成时保持 INVISIBLE，等它被切换为活跃时再由可见性逻辑接管
                if (tabId == viewModel.state.value.activeTabId) {
                    view.visibility = android.view.View.VISIBLE
                }
                // 先同步页面标题，再回调加载完成：onPageFinished 会用当前标题写入历史记录
                // 顺序不能颠倒，否则历史记录里会存下旧标题或空标题
                view.title?.let { viewModel.onPageTitleChanged(it, tabId) }
                url?.let { viewModel.onPageFinished(it, tabId) }
                viewModel.updateNavigationState(view.canGoBack(), view.canGoForward(), tabId)
                if (snifferScript.isNotEmpty()) {
                    // 兜底注入：部分页面/机型可能不回调 onPageCommitVisible，
                    // 这里保证「无论如何最终一定完成注入」；若已在 commitVisible 阶段注入过，
                    // injectSniffer 内部会通过 CAS 标记直接跳过，不会重复执行脚本
                    injectSniffer(view)
                    // 再次回放早期拦截器暂存的响应：覆盖「commitVisible 之后、onPageFinished 之前」新产生的记录
                    // 早期拦截器只负责暂存，真正的过滤与上报统一由这份脚本完成（规则只需维护一份）
                    view.evaluateJavascript(EARLY_RESPONSE_FLUSH_SCRIPT, null)
                } else {
                    // 脚本为空属于异常配置，打警告日志便于定位"为什么嗅探完全没反应"
                    android.util.Log.w("CatCatch", "onPageFinished: snifferScript为空! mode=${viewModel.state.value.sniffMode}")
                }
            }
        }
    }
}

// ==================== WebChromeClient 辅助类型 ====================

// WebChromeClient 各类回调的处理器集合
// 设计动机：WebChromeClient 的回调（文件选择、权限申请、全屏）都需要与 Compose 侧的
// ActivityResultLauncher / 弹窗状态协作，但 createWebView 是普通函数、拿不到 Composable 上下文。
// 因此把这些能力打包成一组 lambda 由上层注入，形成"原生回调 → Compose 能力"的桥。
private data class BrowserChromeHandlers(
    val showFileChooser: (ValueCallback<Array<Uri>>, WebChromeClient.FileChooserParams) -> Boolean,  // 打开文件选择器
    val requestWebPermissions: (PermissionRequest) -> Unit,                                          // 处理网页权限申请
    val showCustomView: (View, WebChromeClient.CustomViewCallback) -> Unit,                           // 进入全屏
    val hideCustomView: () -> Unit                                                                    // 退出全屏
)

// 待处理的网页权限申请
// 需要"暂存"的原因：网页权限申请要求先向系统申请运行时权限，这是一个异步过程。
// 系统权限结果回来之前，原始 PermissionRequest 必须被保留，否则回来后无从回传结果。
// 用 data class 包装而非直接存 PermissionRequest，是为了让 Compose 的 remember 状态更清晰可读。
private data class PendingBrowserPermissionRequest(
    val request: PermissionRequest
)

// 全屏内容持有者
// 网页进入全屏时，WebView 会给出一个包含视频的 View 和一个回调。
// 二者必须成对保存：退出全屏时既要移除 View，也要调用 callback 通知网页侧已退出。
private data class BrowserFullScreenContent(
    val view: View,
    val callback: WebChromeClient.CustomViewCallback
)

// ==================== WebChromeClient 辅助函数 ====================

// 根据网页声明的 accept 类型构建文件选择 Intent
// 输入来源：<input type="file" accept="..."> 中声明的 MIME 类型列表
private fun buildFileChooserIntent(params: WebChromeClient.FileChooserParams): Intent {
    // 规范化 MIME 列表：acceptTypes 中每一项可能本身又是逗号分隔的多值，
    // 因此需要 split → trim → 过滤空串 → 去重，最终得到干净的数组
    val mimeTypes = params.acceptTypes
        .flatMap { it.split(",") }
        .map { it.trim() }
        .filter { it.isNotEmpty() }
        .distinct()
        .toTypedArray()

    return Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
        // CATEGORY_OPENABLE 保证只展示"可打开的文件"，避免选中目录或不可读资源
        addCategory(Intent.CATEGORY_OPENABLE)
        // 只有一种类型时精确限定；多种类型时先放开为 */*，再用 EXTRA_MIME_TYPES 做白名单过滤
        // 这是 SAF 的标准用法：type 只支持单一值，多类型必须走 extra
        type = if (mimeTypes.size == 1) mimeTypes.first() else "*/*"
        // 是否允许多选：由网页声明的 mode 决定（MODE_OPEN_MULTIPLE 对应 multiple 属性）
        putExtra(Intent.EXTRA_ALLOW_MULTIPLE, params.mode == WebChromeClient.FileChooserParams.MODE_OPEN_MULTIPLE)
        if (mimeTypes.size > 1) {
            putExtra(Intent.EXTRA_MIME_TYPES, mimeTypes)
        }
    }
}

// 从文件选择器返回的 Intent 中提取所选文件 URI
// 单选的 URI 在 data.data 里，多选的结果在 data.clipData 里，两种来源都要兼容
private fun extractSelectedUris(data: Intent?): Array<Uri>? {
    if (data == null) return null
    val uris = mutableListOf<Uri>()
    // 单选：结果直接挂在 Intent 的 data 上
    data.data?.let { uris.add(it) }
    // 多选：结果装在 ClipData 中，逐项取出
    data.clipData?.let { clip ->
        for (i in 0 until clip.itemCount) {
            clip.getItemAt(i).uri?.let { uris.add(it) }
        }
    }
    // distinct 去重（极端情况下同一 URI 可能同时出现在两处），
    // takeIf 保证"空结果返回 null"而非空数组：WebView 侧约定 null 表示用户取消
    return uris.distinct().takeIf { it.isNotEmpty() }?.toTypedArray()
}

// 把网页请求的资源类型映射为 Android 运行时权限
// 网页侧用的是 Web 语义的资源名（video-capture 等），Android 侧需要的是具体权限常量
private fun getAndroidPermissionsForWebResources(resources: Array<String>): List<String> {
    return resources.flatMap { resource ->
        when (resource) {
            // 摄像头采集 → CAMERA 权限
            PermissionRequest.RESOURCE_VIDEO_CAPTURE -> listOf(android.Manifest.permission.CAMERA)
            // 麦克风采集 → RECORD_AUDIO 权限
            PermissionRequest.RESOURCE_AUDIO_CAPTURE -> listOf(android.Manifest.permission.RECORD_AUDIO)
            // 其余资源类型（如 DRM）不依赖运行时权限，返回空列表
            else -> emptyList()
        }
    }.distinct()  // 去重：一次请求可能包含多个同类资源
}

// 过滤出"实际可授予"的网页资源类型
// 双重判定：既看本次系统权限申请的结果（grantResults），也看当前是否已持有权限。
// 后者不可省略——用户可能在此前就已经授权过，此时无需再次申请也能直接放行。
private fun filterGrantableWebResources(
    resources: Array<String>,                              // 网页请求的资源类型列表
    context: android.content.Context,                      // 用于查询当前权限持有状态
    grantResults: Map<String, Boolean> = emptyMap()        // 本次权限申请结果（默认空表示未经过申请）
): Array<String> {
    return resources.mapNotNull { resource ->
        when (resource) {
            PermissionRequest.RESOURCE_VIDEO_CAPTURE -> {
                // 两个来源取"或"：本次刚授权，或之前已授权
                val granted = grantResults[android.Manifest.permission.CAMERA] == true ||
                    PermissionUtil.hasPermission(context, android.Manifest.permission.CAMERA)
                // 未授权时返回 null，被 mapNotNull 过滤掉；授权时保留原资源名
                resource.takeIf { granted }
            }
            PermissionRequest.RESOURCE_AUDIO_CAPTURE -> {
                val granted = grantResults[android.Manifest.permission.RECORD_AUDIO] == true ||
                    PermissionUtil.hasPermission(context, android.Manifest.permission.RECORD_AUDIO)
                resource.takeIf { granted }
            }
            // DRM 受保护媒体（Widevine 等）不依赖运行时权限，直接放行
            PermissionRequest.RESOURCE_PROTECTED_MEDIA_ID -> resource
            // 未知资源类型一律拒绝：采取白名单策略，避免意外授予超出预期的能力
            else -> null
        }
    }.toTypedArray()
}

// 展示网页 alert/confirm 弹窗
// 关键点：必须处理 Activity 已销毁的边界情况，否则会在页面退出瞬间崩溃
private fun showJsMessageDialog(
    context: android.content.Context,
    title: String,
    message: String,
    result: JsResult?,                 // 网页侧的回调句柄，用于回传用户选择
    showCancel: Boolean = false        // alert 无取消按钮，confirm 需要
) {
    val activity = context as? Activity
    // 三种不可用状态：不是 Activity（如 Application context）、正在结束、已销毁。
    // 此时无法安全弹窗，直接 cancel 让网页侧解除阻塞（否则 JS 会永远停在 alert 调用上）
    if (activity == null || activity.isFinishing || activity.isDestroyed) {
        result?.cancel()
        return
    }
    android.app.AlertDialog.Builder(context)
        .setTitle(title)
        .setMessage(message)
        .setPositiveButton("确定") { _, _ -> result?.confirm() }
        .apply {
            if (showCancel) setNegativeButton("取消") { _, _ -> result?.cancel() }
        }
        // 用户按返回键/点击遮罩关闭时，等价于"取消"：
        // 必须显式 cancel，否则网页侧的回调永远不会被调用，造成 JS 逻辑卡死
        .setOnCancelListener { result?.cancel() }
        .show()
}

// 展示网页 prompt 输入弹窗
// 与 alert/confirm 的差异：需要额外提供一个输入框，并把用户输入回传给网页
private fun showJsPromptDialog(
    context: android.content.Context,
    message: String,                    // 网页给出的提示文字
    defaultValue: String,               // 网页给出的默认输入值
    result: JsPromptResult?
) {
    val activity = context as? Activity
    // 同样的安全兜底：Activity 不可用时直接 cancel，解除网页侧的阻塞
    if (activity == null || activity.isFinishing || activity.isDestroyed) {
        result?.cancel()
        return
    }
    // 用代码创建 EditText（此处不走 Compose，因为 WebChromeClient 处于原生 View 上下文）
    val input = EditText(context).apply {
        setText(defaultValue)
        // 光标置于末尾：用户点击后可以直接续写，而不必先手动移动光标
        setSelection(text.length)
    }
    android.app.AlertDialog.Builder(context)
        .setTitle("网页输入")
        .setMessage(message)
        .setView(input)
        // 确定时把输入框内容回传，text 可能为 null，用 orEmpty 兜底
        .setPositiveButton("确定") { _, _ -> result?.confirm(input.text?.toString().orEmpty()) }
        .setNegativeButton("取消") { _, _ -> result?.cancel() }
        .setOnCancelListener { result?.cancel() }
        .show()
}