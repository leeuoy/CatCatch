package com.catcatch.data.local

import androidx.room.Database
import androidx.room.RoomDatabase

/**
 * Room 数据库
 */
@Database(
    // v10：新增 history 表，用于浏览器历史记录管理（搜索 / 单条删除 / 批量删除 / 清空）
    entities = [TaskEntity::class, BookmarkEntity::class, HistoryEntity::class],
    // v9：tasks 表新增 trimEndSeconds 字段（任务级裁剪结束时间，支持裁剪任意时间区间）
    version = 10,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun taskDao(): TaskDao
    abstract fun bookmarkDao(): BookmarkDao
    // 历史记录 DAO
    abstract fun historyDao(): HistoryDao
}