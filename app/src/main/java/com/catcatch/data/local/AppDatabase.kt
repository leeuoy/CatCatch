package com.catcatch.data.local

import androidx.room.Database
import androidx.room.RoomDatabase

/**
 * Room 数据库定义
 *
 * 这是应用的唯一本地数据库，集中管理三类数据：
 * - tasks：下载任务（TaskEntity / TaskDao）
 * - bookmarks：浏览器书签（BookmarkEntity / BookmarkDao）
 * - history：浏览器历史记录（HistoryEntity / HistoryDao）
 *
 * 数据库实例由 DI 模块 AppModule 以单例形式提供，避免重复打开同一数据库文件。
 * 版本号变更时必须同步编写 Migration，否则升级后应用会因缺少迁移而崩溃。
 */
@Database(
    // v10：新增 history 表，用于浏览器历史记录管理（搜索 / 单条删除 / 批量删除 / 清空）
    entities = [TaskEntity::class, BookmarkEntity::class, HistoryEntity::class],
    // v9：tasks 表新增 trimEndSeconds 字段（任务级裁剪结束时间，支持裁剪任意时间区间）
    version = 10,
    // 不导出 schema 到 assets，避免构建时产生额外的 JSON 文件
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {
    /**
     * 下载任务 DAO：负责任务的增删改查与状态统计
     */
    abstract fun taskDao(): TaskDao

    /**
     * 书签 DAO：负责书签的增删改查
     */
    abstract fun bookmarkDao(): BookmarkDao

    /**
     * 历史记录 DAO：负责浏览历史的查询、写入、删除与裁剪
     */
    // 历史记录 DAO
    abstract fun historyDao(): HistoryDao
}