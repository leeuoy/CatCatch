package com.catcatch.data.local

import androidx.room.Database
import androidx.room.RoomDatabase

/**
 * Room 数据库
 */
@Database(
    entities = [TaskEntity::class, BookmarkEntity::class],
    // v8：tasks 表新增 trimStartSeconds 字段（任务级裁剪配置）
    version = 8,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun taskDao(): TaskDao
    abstract fun bookmarkDao(): BookmarkDao
}