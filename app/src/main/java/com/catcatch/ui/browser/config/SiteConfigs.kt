package com.catcatch.ui.browser.config

// SiteConfig：站点级配置数据模型
import com.catcatch.ui.browser.model.SiteConfig

/**
 * 预置网站配置（站点适配清单）
 *
 * 定位与优先级：
 * 本清单提供"开箱即用"的站点适配规则，属于最低优先级的一层：
 * 用户为某域名书签绑定的嗅探模式 > 本清单中的站点规则 > 全局默认设置。
 * 这样设计的好处是：新用户打开常见站点时不必手动配置即可抓到视频，
 * 而老用户又可以用书签绑定覆盖任何一条预置规则。
 *
 * 为什么用硬编码清单而非远程配置：
 * 1. 这些规则只影响嗅探策略（用哪种模式、是否用桌面 UA 等），
 *    不涉及任何地址数据，硬编码即可；
 * 2. 远程配置需要额外网络请求与容错逻辑，对一个纯本地下载工具属于过度设计；
 * 3. 清单变更频率低，随版本更新即可。
 *
 * 各站点的规则选择依据见各条目注释。
 */
object SiteConfigs {
    /**
     * 站点规则清单
     *
     * 字段含义参见 [SiteConfig]。
     * 匹配方式为"域名包含"（见 [getConfig]），因此这里写主域名即可覆盖其子域名。
     */
    private val configs = listOf(
        // 吃瓜系站点（同一套播放器内核）：媒体请求直接可见，AUTO 模式即可命中
        SiteConfig(
            domain = "chigua.com",
            name = "吃瓜",
            sniffMode = "AUTO",
            blockAds = true
        ),
        // 吃瓜系镜像域名之一，规则与主站保持一致
        SiteConfig(
            domain = "51cg1.com",
            name = "吃瓜",
            sniffMode = "AUTO",
            blockAds = true
        ),
        // 吃瓜系镜像域名之二，规则与主站保持一致
        SiteConfig(
            domain = "yggihubp.com",
            name = "吃瓜",
            sniffMode = "AUTO",
            blockAds = true
        ),
        // 该站点媒体地址常以 index 命名且需自动播放才会触发请求：
        // 因此开启 useIndexFilter（过滤占位流）与 autoPlay（主动触发加载）
        SiteConfig(
            domain = "rouva",
            name = "Rou",
            sniffMode = "AUTO",
            useIndexFilter = true,
            autoPlay = true,
            blockAds = true
        ),
        // 媒体请求在网络层清晰可辨，无需 DOM 监听；
        // 但存在大量 index 型广告流，需开启过滤
        SiteConfig(
            domain = "missav.live",
            name = "MissAV",
            sniffMode = "NETWORK",
            useIndexFilter = true,
            blockAds = true
        ),
        // B 站：移动端 UA 拿到的清晰度受限，且播放地址藏在脚本中，
        // 需桌面 UA + 深度扫描才能命中高清源
        SiteConfig(
            domain = "bilibili.com",
            name = "B站",
            sniffMode = "DEEP_SCAN",
            useDesktopUA = true,
            blockAds = true
        ),
        // YouTube：同理，移动端 UA 与深度扫描组合是命中 DASH/HLS 源的必要条件
        SiteConfig(
            domain = "youtube.com",
            name = "YouTube",
            sniffMode = "DEEP_SCAN",
            useDesktopUA = true,
            blockAds = true
        ),
        // Vimeo：媒体请求在网络层即可拦截，无需额外处理
        SiteConfig(
            domain = "vimeo.com",
            name = "Vimeo",
            sniffMode = "NETWORK",
            blockAds = true
        ),
        // Dailymotion：播放器会动态拼接地址，需深度扫描
        SiteConfig(
            domain = "dailymotion.com",
            name = "Dailymotion",
            sniffMode = "DEEP_SCAN",
            blockAds = true
        )
    )

    /**
     * 根据 URL 获取网站配置
     *
     * 匹配策略为「域名包含」而非精确相等，原因：
     * 1. 同一站点的播放器可能部署在多个子域名（如 player.xxx.com、m.xxx.com），
     *    精确匹配需要为每个子域名各写一条规则，维护成本高；
     * 2. 部分站点使用多级域名（xxx.com.cn、xxx.co.uk），
     *    包含匹配可让一条规则覆盖这些变体。
     *
     * 风险与取舍：包含匹配存在误命中的可能（如 "notyoutube.com" 会命中 youtube 规则），
     * 但考虑到误命中只会导致嗅探策略偏保守（多跑几个策略），不会造成功能错误，
     * 且真实场景中恶意构造相似域名的情况极少，因此接受该取舍。
     *
     * @param url 页面地址
     * @return 命中的站点配置，无匹配或地址非法时返回 null
     */
    fun getConfig(url: String): SiteConfig? {
        // 解析 host，地址非法时直接返回 null（交由调用方走全局默认配置）
        val hostname = try {
            java.net.URI(url).host ?: return null
        } catch (e: Exception) {
            return null
        }

        // 按清单顺序查找第一个域名包含匹配的规则
        return configs.find { config ->
            hostname.contains(config.domain, ignoreCase = true)
        }
    }

    /**
     * 广告关键词列表
     *
     * 关键词选择依据：
     * 1. 路径型标记（/ad/、/ads/、/adv/）：广告资源最常见的目录命名；
     * 2. 语义型标记（advertisement、ad-manager、ad-tag、adserver）：
     *    广告投放系统常用的文件名/路径片段；
     * 3. 形态型标记（banner、popup、sponsor）：横幅、弹窗、赞助内容；
     * 4. silent-basis：特定站点使用的广告流标识（实测命中率高）。
     *
     * 采用"包含匹配 + 全小写"的简单策略而非正则，
     * 是因为该判断位于嗅探高频路径上（每条被拦截的请求都要过一遍），
     * 简单字符串包含在性能上更可控，且误判代价较低（最多漏掉一条广告）。
     */
    val AD_KEYWORDS = listOf(
        "/ad/", "/ads/", "/adv/", "advertisement", "silent-basis",
        "ad-manager", "ad-tag", "adserver", "banner", "popup", "sponsor"
    )

    /**
     * 检查 URL 是否是广告
     *
     * 统一转为小写后做包含判断，避免因大小写差异漏判
     * （同一广告系统在不同站点可能使用不同大小写）。
     *
     * @param url 待检查地址
     * @return true 表示判定为广告资源
     */
    fun isAdUrl(url: String): Boolean {
        val lowerUrl = url.lowercase()
        return AD_KEYWORDS.any { keyword ->
            lowerUrl.contains(keyword)
        }
    }
}