package com.catcatch.data.local

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * 浏览器历史记录实体
 *
 * 每条记录代表用户访问过的一个网页地址，用于历史记录管理（搜索、删除、清空、重新打开）。
 * 对应 Room 中的 history 表。
 *
 * 以 URL 作为唯一索引：同一地址重复访问时由 DAO 采用 REPLACE 策略覆盖旧行，
 * 从而实现"更新访问时间而非堆积重复条目"的语义。
 */
@Entity(
    tableName = "history",
    // 以 URL 作为唯一索引：同一地址重复访问时更新访问时间，而不是堆积重复条目
    indices = [Index(value = ["url"], unique = true)]
)
data class HistoryEntity(
    // 自增主键
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    // 访问过的页面地址（唯一）
    val url: String,
    // 页面标题，为空时展示地址本身
    val title: String,
    // 最近一次访问时间戳（毫秒），用于按时间倒序排列
    val visitedAt: Long = System.currentTimeMillis()
)