package com.catcatch.ui.browser

// JavascriptInterface：标记可被 WebView 中 JS 调用的方法，必须加此注解才会暴露给 JS
import android.webkit.JavascriptInterface
// JSONObject：解析 JS 传来的请求头 JSON 字符串
import org.json.JSONObject

/**
 * JS 与 Kotlin 通信桥接（WebView 的 @JavascriptInterface 通道）
 *
 * 架构位置：
 * 注入到 WebView 后，页面内的嗅探脚本通过 window.<BRIDGE_NAME>.xxx() 调用本类方法，
 * 把嗅探结果、日志与页面标题回传给 ViewModel。
 *
 * 为什么用回调函数而不是直接持有 ViewModel 引用：
 * 1. 桥接对象会被 WebView 长期持有（注入后贯穿整个页面生命周期），
 *    若直接持有 ViewModel 会形成 WebView → ViewModel → Context 的强引用链，
 *    容易在页面销毁后造成内存泄漏；
 * 2. 回调由调用方（BrowserViewModel）在构造时注入，可随时替换或置空，
 *    生命周期更可控；
 * 3. 桥接层保持"纯转发"职责，不包含任何业务判断，
 *    便于单测与后续替换通信协议。
 *
 * 安全说明：
 * 所有方法都必须加 @JavascriptInterface 注解，
 * 否则在 API 17 及以上不会被暴露给 JS（这是 Android 的安全机制）。
 * 同时所有入参都视为不可信输入，做空值与解析异常兜底。
 *
 * @param m3u8FoundCallback 发现媒体地址时的回调（参数为地址与请求头）
 * @param logCallback 页面侧日志回调，用于展示嗅探调试信息
 * @param titleCallback 页面标题回调（部分站点标题由 JS 动态生成，WebView 回调拿不到）
 */
class SnifferBridge(
    private val m3u8FoundCallback: (url: String, headers: Map<String, String>) -> Unit,
    private val logCallback: (message: String) -> Unit,
    private val titleCallback: (title: String) -> Unit
) {
    companion object {
        /**
         * 桥接对象在 window 上的挂载名
         *
         * 取名为 "Android" 而非更具体的名字，是为了兼容大量现存网页脚本的探测逻辑：
         * 许多站点的 WebView 适配代码会检测 window.Android 是否存在，
         * 使用这个约定俗成的名字可减少被识别为"未知环境"的概率。
         */
        const val BRIDGE_NAME = "Android"
    }

    /**
     * JS 回调：发现媒体地址
     *
     * 注意该方法运行在 WebView 的 JS 线程（非主线程），
     * 因此内部不做任何 UI 操作，只把数据转发给回调，
     * 由 ViewModel 负责切到合适的调度器处理。
     *
     * @param url 媒体地址
     * @param headersJson 请求头的 JSON 字符串（可能为空串或非法 JSON）
     */
    @JavascriptInterface
    fun onM3u8Found(url: String, headersJson: String) {
        val headers = parseHeadersJson(headersJson)
        m3u8FoundCallback(url, headers)
    }

    /**
     * JS 回调：页面侧日志
     *
     * 用于把注入脚本内部的执行信息（如"开始监听 video 元素"、"命中 XHR 钩子"）
     * 回传到应用日志面板，便于排查"为什么没抓到"的问题。
     *
     * @param message 日志内容
     */
    @JavascriptInterface
    fun onLog(message: String) {
        logCallback(message)
    }

    /**
     * JS 回调：页面标题
     *
     * 用于补充 WebView 原生回调缺失的场景：
     * 部分单页应用在路由切换时不会触发 onReceivedTitle，
     * 只能靠脚本读取 document.title 后主动上报。
     *
     * @param title 页面标题
     */
    @JavascriptInterface
    fun onTitle(title: String) {
        titleCallback(title)
    }

    /**
     * 解析请求头 JSON
     *
     * 容错策略：
     * 1. 空串直接返回空映射（脚本在无请求头时可能传空）；
     * 2. 解析异常返回空映射而非抛出：
     *    该方法在 JS 线程被调用，抛出异常会导致 WebView 侧出现难以排查的错误，
     *    而"没有请求头"是可接受的降级结果（下载阶段仍可按 URL 推导 referer）；
     * 3. 逐项过滤空键与空值，避免把无效请求头传给 OkHttp 引发非法头异常。
     *
     * @param json JS 侧传入的 JSON 字符串
     * @return 解析出的请求头映射
     */
    private fun parseHeadersJson(json: String): Map<String, String> {
        if (json.isBlank()) return emptyMap()
        return try {
            val jsonObject = JSONObject(json)
            val map = mutableMapOf<String, String>()
            // 遍历所有键，跳过空键/空值
            jsonObject.keys().forEach { key ->
                val value = jsonObject.optString(key)
                if (key.isNotBlank() && value.isNotBlank()) {
                    map[key] = value
                }
            }
            map
        } catch (e: Exception) {
            emptyMap()
        }
    }
}