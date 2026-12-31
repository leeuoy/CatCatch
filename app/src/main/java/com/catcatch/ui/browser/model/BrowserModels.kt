package com.catcatch.ui.browser.model

/**
 * 嗅探到的媒体链接（含 M3U8 主列表的多分辨率信息）
 *
 * 该模型是"嗅探结果 → 下载任务"之间的桥梁，承担三个职责：
 * 1. 记录原始地址与请求头，保证下载阶段能复现嗅探时的网络上下文（绕过防盗链）；
 * 2. 保存解析出的变体列表与时长，让用户在下单前就能看到清晰度与预估体积；
 * 3. 记录用户选择的变体下标，通过 [selectedUrl] 在读取时推导最终下载地址，
 *    这样切换清晰度只是改一个下标，不必复制整条链接或重建对象。
 *
 * 所有派生属性（selectedUrl / bestVariant / estimatedSize 等）都设计为惰性 getter，
 * 只在界面真正需要时计算，避免解析阶段做无用功。
 *
 * @param url 嗅探到的原始地址（可能是主列表，也可能是可直接下载的媒体直链）
 * @param fileName 预生成的文件名（不含扩展名），空串时由调用方回退生成
 * @param headers 嗅探时携带的请求头（referer/origin/cookie 等）
 * @param duration 总时长（秒），0 表示未知（直链媒体在 HEAD 成功前即为 0）
 * @param variants 主列表解析出的多分辨率变体，空列表表示媒体列表或直链
 * @param isPlaylist 是否为多分辨率主列表，界面据此展示分辨率选择入口
 * @param source 嗅探来源，用于界面标注"这条链接是怎么被发现的"
 * @param timestamp 嗅探时间戳，用于结果排序与去重辅助
 * @param selectedVariantIndex 用户选中的变体下标，默认 0（最高码率，因变体按带宽降序）
 */
data class SniffedLink(
    val url: String,
    val fileName: String = "",
    val headers: Map<String, String> = emptyMap(),
    val duration: Double = 0.0,
    val variants: List<Variant> = emptyList(),
    val isPlaylist: Boolean = false,
    val source: SniffSource = SniffSource.NETWORK,
    val timestamp: Long = System.currentTimeMillis(),
    val selectedVariantIndex: Int = 0
) {
    /**
     * 获取选中变体的 URL，无变体时返回自身 URL
     *
     * 用 getOrElse 而非直接下标访问的原因：
     * selectedVariantIndex 由界面传入，若变体列表在解析后被替换（数量变少），
     * 旧下标可能越界。此时回退到第一个变体，保证下载总能拿到一个有效地址。
     */
    val selectedUrl: String
        get() = if (variants.isNotEmpty()) {
            variants.getOrElse(selectedVariantIndex) { variants.first() }.url
        } else url

    /** 最高码率变体（用于在未指定选择时提供默认推荐，或估算最大体积） */
    val bestVariant: Variant?
        get() = variants.maxByOrNull { it.bandwidth }

    /** 是否有多个变体可选（仅 1 个变体时不必展示选择器，避免无意义交互） */
    val hasVariants: Boolean
        get() = variants.size > 1

    /**
     * 估算文件大小（字节），基于选中变体的 bandwidth * duration
     *
     * 计算依据：bandwidth 是码率（bit/s），除以 8 得到每秒字节数，
     * 再乘以总时长即为总字节数。
     *
     * 为什么返回 0 而不是抛出或返回 -1：
     * 调用方（界面）需要区分"无法估算"与"估算为 0"，
     * 用 0 作为哨兵值可让界面统一走"显示时长/未知"的兜底分支。
     *
     * 局限：媒体列表（无 variants）时若拿不到码率，则只能返回 0；
     * 这是 HLS 媒体列表本身不携带带宽信息导致的，无法在客户端弥补。
     */
    val estimatedSize: Long
        get() {
            if (duration <= 0) return 0
            // 优先用用户选中的变体码率；无变体时尝试用最高码率变体
            val selectedBandwidth = if (variants.isNotEmpty()) {
                variants.getOrElse(selectedVariantIndex) { variants.first() }.bandwidth
            } else {
                bestVariant?.bandwidth ?: 0
            }
            if (selectedBandwidth <= 0) return 0
            // bandwidth (bits/s) / 8 = bytes/s, * duration(s) = total bytes
            return ((selectedBandwidth / 8.0) * duration).toLong()
        }

    /**
     * 格式化的文件大小文本（供界面直接展示）
     *
     * 三级降级：
     * 1. 能估算出字节数 → 按 B/KB/MB/GB 分档展示，MB/GB 保留小数并加"约"字，
     *    因为这是按平均码率估算的近似值，加"约"可避免用户误认为是精确大小；
     * 2. 估算失败但有已知时长 → 退而展示时长，信息量虽少但比"未知"有用；
     * 3. 两者都没有 → 显示"未知"。
     */
    val estimatedSizeText: String
        get() {
            val bytes = estimatedSize
            if (bytes <= 0) {
                // 如果没有 bandwidth 信息，但有 duration，显示时长
                if (duration > 0) {
                    return "时长 ${formatDuration(duration)}"
                }
                return "未知"
            }
            return when {
                bytes < 1024 -> "${bytes}B"
                bytes < 1024 * 1024 -> "${bytes / 1024}KB"
                bytes < 1024 * 1024 * 1024 -> String.format("约 %.1fMB", bytes / (1024.0 * 1024.0))
                else -> String.format("约 %.2fGB", bytes / (1024.0 * 1024.0 * 1024.0))
            }
        }

    /**
     * 选中变体的编解码器显示文本
     *
     * 无变体时返回空串而非"未知"：
     * 单码率媒体列表本身不携带 CODECS 信息，
     * 此时展示"未知"会让用户误以为解析失败，不如直接不显示该字段。
     */
    val selectedCodecDisplay: String
        get() {
            if (variants.isNotEmpty()) {
                return variants.getOrElse(selectedVariantIndex) { variants.first() }.codecDisplay
            }
            // 单码率 M3U8 通常没有 codec 信息
            return ""
        }
}

/**
 * 多分辨率变体（对应 M3U8 主列表中的一个 #EXT-X-STREAM-INF 条目）
 *
 * 字段全部可为空/为 0，因为 HLS 规范中这些属性都是可选的：
 * 不同站点的播放列表可能只提供 BANDWIDTH，也可能只提供 RESOLUTION，
 * 因此所有派生展示属性都必须能容忍缺失，回退到"未知"或空串。
 *
 * @param url 该变体对应的子列表地址（已由解析器拼接为绝对地址）
 * @param bandwidth 带宽（bit/s），0 表示未提供
 * @param resolution 分辨率字符串（如 "1920x1080"），null 表示未提供
 * @param codecs 原始 CODECS 属性（如 "avc1.640028,mp4a.40.2"），null 表示未提供
 * @param frameRate 帧率，null 表示未提供
 */
data class Variant(
    val url: String,
    val bandwidth: Long = 0,
    val resolution: String? = null,
    val codecs: String? = null,
    val frameRate: Double? = null
) {
    /**
     * 带宽的友好文本
     *
     * 按量级自动切换单位：百万级用 Mbps（保留 1 位小数），
     * 千级用 Kbps（取整），其余直接显示 bps。
     * Mbps 保留小数是因为清晰度选择时 1.5Mbps 与 2.0Mbps 的差异对用户有意义，
     * 而 Kbps 量级下小数无实际参考价值。
     */
    val bandwidthText: String
        get() = when {
            bandwidth >= 1_000_000 -> "${"%.1f".format(bandwidth / 1_000_000.0)} Mbps"
            bandwidth >= 1_000 -> "${bandwidth / 1_000} Kbps"
            else -> "$bandwidth bps"
        }

    /** 分辨率文本，缺失时回退"未知" */
    val resolutionText: String
        get() = resolution ?: "未知"

    /**
     * 视频编解码器友好名称
     *
     * 从 RFC 6381 编码串中识别常见编码：
     * - avc1 / avc3 → H.264（avc3 为带内参数集变体，用户无需区分）
     * - hev1 / hvc1 → H.265（HEVC）
     * - vp09 / vp9 → VP9
     * - av01 → AV1
     * 无法识别时截取第一段的前 8 个字符，至少给出可辨识的原始标识，
     * 避免界面上出现空字符串导致排版跳动。
     */
    val videoCodecName: String
        get() {
            val c = codecs ?: return ""
            return when {
                c.contains("avc1") || c.contains("avc3") -> "H.264"
                c.contains("hev1") || c.contains("hvc1") -> "H.265"
                c.contains("vp09") || c.contains("vp9")  -> "VP9"
                c.contains("av01")                        -> "AV1"
                else -> c.split(",").firstOrNull()?.take(8) ?: ""
            }
        }

    /**
     * 音频编解码器友好名称
     *
     * mp4a 是 AAC 在 MP4 体系中的通用标识（mp4a.40.2 即 AAC-LC）；
     * AC3/E-AC3 为杜比数字系列；Opus 常见于 WebM 与部分 HLS。
     * 未识别时返回空串，让 [codecDisplay] 只拼装已知部分。
     */
    val audioCodecName: String
        get() {
            val c = codecs ?: return ""
            return when {
                c.contains("mp4a") -> "AAC"
                c.contains("ac-3") -> "AC3"
                c.contains("ec-3") -> "E-AC3"
                c.contains("opus") -> "Opus"
                else -> ""
            }
        }

    /**
     * 编解码器显示文本（如 "H.264 + AAC"）
     *
     * 视频/音频分别识别后用 "+" 连接；两者都识别不出时回退"未知"。
     * 这样界面上永远有内容可展示，不会出现空标签。
     */
    val codecDisplay: String
        get() = listOfNotNull(
            videoCodecName.ifEmpty { null },
            audioCodecName.ifEmpty { null }
        ).joinToString(" + ").ifEmpty { "未知" }

    /**
     * 变体摘要文本（如 "H.264 · 2.5 Mbps · 30.0 fps"）
     *
     * 用于分辨率选择列表的副标题：
     * 只拼接"确实存在"的字段，避免出现"未知 · 未知 · 未知"这类噪音。
     */
    val metaText: String
        get() = listOfNotNull(
            videoCodecName.ifEmpty { null },
            bandwidthText,
            frameRate?.let { "%.1f fps".format(it) }
        ).joinToString(" · ")
}

/**
 * 嗅探来源枚举
 *
 * 四种来源对应四条不同的发现路径，保留该信息的目的：
 * 1. 界面可标注来源，帮助用户理解"为什么这条链接会出现"；
 * 2. 排查问题时能快速判断某类站点是靠哪条路径命中的，
 *    从而指导用户切换到更合适的嗅探模式。
 *
 * @param label 界面展示用的中文名称
 */
enum class SniffSource(val label: String) {
    /** 网络拦截：通过 shouldInterceptRequest 拦截到媒体请求 */
    NETWORK("网络拦截"),
    /** DOM 监听：注入脚本监听 video/source 元素与相关属性变化 */
    DOM("DOM 监听"),
    /** 深度扫描：主动遍历脚本、iframe、全局变量挖掘隐藏地址 */
    DEEP_SCAN("深度扫描"),
    /** 播放器识别：识别页面使用的播放器类型后按其规则提取地址 */
    PLAYER("播放器识别")
}

/**
 * 网站配置（站点级别的行为规则）
 *
 * 优先级说明：低于书签绑定的嗅探模式。
 * 也就是说，若用户为某站点收藏并绑定了嗅探模式，
 * 则以书签绑定为准；未绑定时才应用这里的默认配置。
 * 这样既提供了开箱即用的站点适配，又不剥夺用户的手动覆盖权。
 *
 * @param domain 生效域名（不含 www 前缀，与域名归一化逻辑保持一致）
 * @param name 站点可读名称，用于在设置页展示
 * @param sniffMode 默认嗅探模式名称，null 表示跟随全局设置
 * @param useDesktopUA 是否使用桌面版 UA（部分站点移动端不给高清源）
 * @param blockAds 是否拦截广告资源
 * @param useIndexFilter 是否过滤 index 型地址（常见于广告/占位流）
 * @param autoPlay 是否自动播放（用于触发站点真实发起媒体请求，便于嗅探）
 * @param extraHeaders 额外请求头（如特定站点要求的自定义鉴权头）
 */
data class SiteConfig(
    val domain: String,
    val name: String,
    val sniffMode: String? = null,         // 默认嗅探模式名称（null=跟随全局）
    val useDesktopUA: Boolean = false,     // 使用桌面 UA
    val blockAds: Boolean = true,          // 拦截广告
    val useIndexFilter: Boolean = false,   // 过滤 index 型 URL
    val autoPlay: Boolean = false,         // 自动播放
    val extraHeaders: Map<String, String> = emptyMap()  // 额外请求头
)

/**
 * 格式化时长（秒 → 中文可读文本）
 *
 * 分档规则：
 * - 负数视为无效输入，返回"未知"（用于 duration 默认 0 或异常负值场景）；
 * - 有小时位 → "X小时Y分Z秒"；
 * - 只有分钟位 → "X分Y秒"；
 * - 不足 1 分钟 → "X秒"。
 *
 * 刻意不做"小时+分钟"的省略（例如不显示"1小时0分0秒"以外的简写形式），
 * 因为下载场景中用户往往需要精确核对时长是否与目标视频一致，
 * 完整展示比简洁更重要。
 *
 * @param seconds 秒数（可为小数，向下取整到秒）
 * @return 中文可读时长文本
 */
fun formatDuration(seconds: Double): String {
    if (seconds < 0) return "未知"
    val h = (seconds / 3600).toInt()
    val m = ((seconds % 3600) / 60).toInt()
    val s = (seconds % 60).toInt()
    return when {
        h > 0 -> "${h}小时${m}分${s}秒"
        m > 0 -> "${m}分${s}秒"
        else -> "${s}秒"
    }
}