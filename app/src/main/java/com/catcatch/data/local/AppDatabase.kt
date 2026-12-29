package com.catcatch.data.local

import androidx.room.Database
import androidx.room.RoomDatabase

/**
 * Room 数据库
 */
@Database(
    entities = [TaskEntity::class, BookmarkEntity::class],
    // v9：tasks 表新增 trimEndSeconds 字段（任务级裁剪结束时间，支持裁剪任意时间区间）
    version = 9,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun taskDao(): TaskDao
    abstract fun bookmarkDao(): BookmarkDao
}