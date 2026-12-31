package com.catcatch.domain.model

/**
 * M3U8 解析结果
 *
 * 由 M3U8Parser 解析远端播放列表后产出，是「解析」与「下载」两个阶段之间的数据载体：
 * - url：最终生效的播放列表地址（若原始地址是主播放列表，这里是选中码率子列表的地址）
 * - segments：按播放顺序排列的分片集合，下载器据此逐片拉取
 * - totalDuration：所有分片时长之和（秒），用于界面展示总时长与进度预估
 *
 * @property url 播放列表最终地址（已解析重定向与子播放列表）
 * @property segments 分片列表，顺序即最终合并顺序
 * @property totalDuration 视频总时长（秒），默认由各分片时长累加得出
 */
data class M3U8Data(
    /** 播放列表最终地址（可能由主列表解析出的子列表地址） */
    val url: String,
    /** 分片列表，按播放顺序排列 */
    val segments: List<Segment>,
    /** 总时长（秒）：各分片时长累加，若分片未声明时长则为 0 */
    val totalDuration: Double = segments.sumOf { it.duration }
)