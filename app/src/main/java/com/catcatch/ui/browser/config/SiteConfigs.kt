package com.catcatch.ui.browser.config

import com.catcatch.ui.browser.model.SiteConfig

/**
 * 预置网站配置
 * 站点级规则，优先级低于书签绑定
 */
object SiteConfigs {
    private val configs = listOf(
        SiteConfig(
            domain = "chigua.com",
            name = "吃瓜",
            sniffMode = "AUTO",
            blockAds = true
        ),
        SiteConfig(
            domain = "51cg1.com",
            name = "吃瓜",
            sniffMode = "AUTO",
            blockAds = true
        ),
        SiteConfig(
            domain = "yggihubp.com",
            name = "吃瓜",
            sniffMode = "AUTO",
            blockAds = true
        ),
        SiteConfig(
            domain = "rouva",
            name = "Rou",
            sniffMode = "AUTO",
            useIndexFilter = true,
            autoPlay = true,
            blockAds = true
        ),
        SiteConfig(
            domain = "missav.live",
            name = "MissAV",
            sniffMode = "NETWORK",
            useIndexFilter = true,
            blockAds = true
        ),
        SiteConfig(
            domain = "bilibili.com",
            name = "B站",
            sniffMode = "DEEP_SCAN",
            useDesktopUA = true,
            blockAds = true
        ),
        SiteConfig(
            domain = "youtube.com",
            name = "YouTube",
            sniffMode = "DEEP_SCAN",
            useDesktopUA = true,
            blockAds = true
        ),
        SiteConfig(
            domain = "vimeo.com",
            name = "Vimeo",
            sniffMode = "NETWORK",
            blockAds = true
        ),
        SiteConfig(
            domain = "dailymotion.com",
            name = "Dailymotion",
            sniffMode = "DEEP_SCAN",
            blockAds = true
        )
    )

    /**
     * 根据 URL 获取网站配置
     */
    fun getConfig(url: String): SiteConfig? {
        val hostname = try {
            java.net.URI(url).host ?: return null
        } catch (e: Exception) {
            return null
        }

        return configs.find { config ->
            hostname.contains(config.domain, ignoreCase = true)
        }
    }

    /**
     * 广告关键词列表
     */
    val AD_KEYWORDS = listOf(
        "/ad/", "/ads/", "/adv/", "advertisement", "silent-basis",
        "ad-manager", "ad-tag", "adserver", "banner", "popup", "sponsor"
    )

    /**
     * 检查 URL 是否是广告
     */
    fun isAdUrl(url: String): Boolean {
        val lowerUrl = url.lowercase()
        return AD_KEYWORDS.any { keyword ->
            lowerUrl.contains(keyword)
        }
    }
}
