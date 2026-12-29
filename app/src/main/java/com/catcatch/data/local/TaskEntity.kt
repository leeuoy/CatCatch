package com.catcatch.data.local

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.catcatch.domain.model.TaskStatus

/**
 * 下载任务数据库实体
 */
@Entity(tableName = "tasks", indices = [Index(value = ["status"])])
data class TaskEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    val url: String,
    val outputName: String,
    val outputDir: String,
    val headers: String = "",
    val status: TaskStatus = TaskStatus.PENDING,
    val progress: Float = 0f,
    val downloaded: Int = 0,
    val total: Int = 0,
    val message: String = "",
    val createdAt: Long = System.currentTimeMillis(),
    val duration: Double = 0.0,
    val resolution: String = "",
    val fileSize: Long = 0,
    val savedPath: String = "",  // 文件实际保存路径
    val saveMode: Int = 0,  // 保存模式: 0=DIRECT(物理路径), 1=SAF(内容URI)
    // 本任务单独指定的视频裁剪开头秒数：-1 表示跟随全局设置，0 表示本任务不裁剪，大于 0 表示本任务裁掉该秒数
    val trimStartSeconds: Int = -1,
    // 本任务裁剪后保留的结束秒数：0 表示保留到结尾（仅裁头），大于 0 表示只保留 [trimStartSeconds, trimEndSeconds] 区间
    val trimEndSeconds: Int = 0
)