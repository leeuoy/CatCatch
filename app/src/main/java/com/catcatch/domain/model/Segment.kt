package com.catcatch.domain.model

/**
 * M3U8 分片信息
 *
 * 描述播放列表中的一个 TS 分片，包含分片的绝对地址、序号、时长以及可选的加密信息。
 * 分片是下载器的最小下载单位，多个分片并发下载后再按 index 顺序合并成完整视频。
 *
 * @property url 分片的绝对下载地址（相对地址在解析阶段已转换为绝对地址）
 * @property index 分片序号（从 0 开始），决定合并顺序与临时文件命名
 * @property duration 分片时长（秒），来自 #EXTINF 标签，未声明时为 0
 * @property encryptionMethod 加密算法名称（如 AES-128、SAMPLE-AES），null 或 NONE 表示未加密
 * @property keyUri 解密密钥地址（对应 #EXT-X-KEY 的 URI），未加密时为 null
 * @property iv 初始化向量（IV），部分源站不提供，此时需按序号推导默认 IV
 */
data class Segment(
    /** 分片的绝对下载地址 */
    val url: String,
    /** 分片序号，从 0 开始递增，用于排序合并 */
    val index: Int,
    /** 分片时长（秒），来自 #EXTINF 标签 */
    val duration: Double = 0.0,
    /** 加密方式：AES-128 / SAMPLE-AES 等，null 或 "NONE" 表示明文分片 */
    val encryptionMethod: String? = null,
    /** 密钥地址：解密该分片所需的 key 文件 URL */
    val keyUri: String? = null,
    /** 初始化向量 IV，按 16 字节数组表示 */
    val iv: ByteArray? = null
) {
    /**
     * 该分片是否加密
     * 判断依据：声明了加密方式且不是 NONE
     */
    val isEncrypted: Boolean get() = encryptionMethod != null && encryptionMethod != "NONE"

    /**
     * 重写相等判断
     * 仅比较 url 与 index：因为 iv 为 ByteArray，默认的 data class equals 使用引用比较，
     * 会导致内容相同的分片被判为不等，从而影响去重与缓存判断，这里改为业务主键比较。
     */
    override fun equals(other: Any?): Boolean {
        // 同一对象引用直接判定相等，避免无谓比较
        if (this === other) return true
        // 类型不匹配则判定不等
        if (other !is Segment) return false
        // 地址与序号一致即视为同一分片
        return url == other.url && index == other.index
    }

    /**
     * 重写哈希值
     * 与 equals 保持一致性：仅使用 url 与 index 计算哈希，避免 ByteArray 带来的不一致
     */
    override fun hashCode(): Int = 31 * url.hashCode() + index
}