package com.catcatch.data.local

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.catcatch.domain.model.TaskStatus

/**
 * 下载任务数据库实体
 *
 * 对应 Room 中的 tasks 表，是下载任务在磁盘上的持久化形态。
 * 与领域模型 DownloadTask 的区别：
 * - headers 在这里以 JSON 字符串存储（Map 无法直接存入 SQLite）
 * - 不包含 speed 等纯运行时字段
 *
 * 表上为 status 字段建立了索引，因为调度器需要频繁按状态查询
 * （例如统计下载中任务数量、取出等待中的任务），索引可显著提升这类查询效率。
 *
 * @property id 自增主键
 * @property url 视频地址（m3u8 或直链）
 * @property outputName 输出文件名（不含后缀）
 * @property outputDir 输出目录路径
 * @property headers 请求头 JSON 字符串（键值对序列化后存储）
 * @property status 任务状态，数据库中以枚举名字符串存储
 * @property progress 下载进度（0f~1f）
 * @property downloaded 已下载分片数
 * @property total 总分片数
 * @property message 状态附加信息（失败原因、转码结果等）
 * @property createdAt 创建时间戳（毫秒），列表按此倒序排列
 * @property duration 视频时长（秒）
 * @property resolution 分辨率文本
 * @property fileSize 文件大小（字节）
 * @property savedPath 文件实际保存路径
 * @property saveMode 保存模式：0=DIRECT，1=SAF
 * @property trimStartSeconds 本任务裁剪开头秒数，-1 表示跟随全局设置
 * @property trimEndSeconds 本任务保留的结束秒数，0 表示保留到结尾
 */
@Entity(
    // 表名固定为 tasks，数据库迁移脚本中需保持一致
    tableName = "tasks",
    // 为 status 建立索引：调度与统计查询均以状态为条件，可加速筛选
    indices = [Index(value = ["status"])]
)
data class TaskEntity(
    // 自增主键：插入时传 0 由 Room 自动分配
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    // 视频地址（m3u8 播放列表或直链）
    val url: String,
    // 输出文件名（不含后缀），最终后缀由状态决定
    val outputName: String,
    // 输出目录路径（DIRECT 模式为物理路径，SAF 模式为展示用路径）
    val outputDir: String,
    // 请求头 JSON 字符串，下载时反序列化为 Map 用于防盗链
    val headers: String = "",
    // 任务状态，默认入队即为等待中
    val status: TaskStatus = TaskStatus.PENDING,
    // 下载进度（0f~1f）
    val progress: Float = 0f,
    // 已下载分片数
    val downloaded: Int = 0,
    // 总分片数
    val total: Int = 0,
    // 状态附加信息，例如失败原因或"转码完成"
    val message: String = "",
    // 创建时间戳（毫秒），用于列表排序
    val createdAt: Long = System.currentTimeMillis(),
    // 视频时长（秒），解析播放列表后写入
    val duration: Double = 0.0,
    // 分辨率文本，如 1920x1080
    val resolution: String = "",
    // 文件大小（字节）
    val fileSize: Long = 0,
    // 文件实际保存路径（物理路径或 content URI）
    val savedPath: String = "",  // 文件实际保存路径
    // 保存模式: 0=DIRECT(物理路径), 1=SAF(内容URI)
    val saveMode: Int = 0,  // 保存模式: 0=DIRECT(物理路径), 1=SAF(内容URI)
    // 本任务单独指定的视频裁剪开头秒数：-1 表示跟随全局设置，0 表示本任务不裁剪，大于 0 表示本任务裁掉该秒数
    val trimStartSeconds: Int = -1,
    // 本任务裁剪后保留的结束秒数：0 表示保留到结尾（仅裁头），大于 0 表示只保留 [trimStartSeconds, trimEndSeconds] 区间
    val trimEndSeconds: Int = 0
)