package com.catcatch.di

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.preferencesDataStore
import androidx.room.Room
import com.catcatch.data.local.AppDatabase
import com.catcatch.data.local.BookmarkDao
import com.catcatch.data.local.TaskDao
import com.catcatch.data.remote.M3U8Parser
import com.catcatch.data.repository.DownloadRepository
import com.catcatch.data.repository.SettingsRepository
import com.catcatch.service.FFmpegConverter
import com.catcatch.service.SegmentDownloader
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit
import javax.inject.Singleton

private val Context.dataStore by preferencesDataStore(name = "settings")

/**
 * Hilt 依赖注入模块
 * 提供全局单例依赖
 */
@Module
@InstallIn(SingletonComponent::class)
object AppModule {

    /**
     * 提供 OkHttpClient
     */
    @Provides
    @Singleton
    fun provideOkHttpClient(): OkHttpClient {
        return OkHttpClient.Builder()
            .connectTimeout(30, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }

    /**
     * 提供 Room 数据库
     */
    @Provides
    @Singleton
    fun provideAppDatabase(@ApplicationContext context: Context): AppDatabase {
        return Room.databaseBuilder(
            context,
            AppDatabase::class.java,
            "catcatch.db"
        )
            // 从 v7 升级到 v8：tasks 表新增 trimStartSeconds 字段（任务级裁剪配置）
            // 采用增量迁移，避免 fallbackToDestructiveMigration 清空用户已有任务记录
            .addMigrations(object : androidx.room.migration.Migration(7, 8) {
                override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                    // 新增列并给出默认值 -1（表示跟随全局设置），保留历史任务数据
                    db.execSQL("ALTER TABLE tasks ADD COLUMN trimStartSeconds INTEGER NOT NULL DEFAULT -1")
                }
            })
            // 从 v8 升级到 v9：tasks 表新增 trimEndSeconds 字段（裁剪结束时间，支持裁剪任意区间）
            // 默认值 0 表示保留到视频结尾，历史任务行为保持不变
            .addMigrations(object : androidx.room.migration.Migration(8, 9) {
                override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                    db.execSQL("ALTER TABLE tasks ADD COLUMN trimEndSeconds INTEGER NOT NULL DEFAULT 0")
                }
            })
            // 从 v9 升级到 v10：新增 history 表（浏览器历史记录管理）
            // 建表语句与 Room 依据 HistoryEntity 生成的 schema 保持一致，避免校验失败
            .addMigrations(object : androidx.room.migration.Migration(9, 10) {
                override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                    // 历史记录主表：url 唯一，重复访问时由 REPLACE 策略更新时间
                    db.execSQL(
                        "CREATE TABLE IF NOT EXISTS `history` (" +
                            "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                            "`url` TEXT NOT NULL, " +
                            "`title` TEXT NOT NULL, " +
                            "`visitedAt` INTEGER NOT NULL)"
                    )
                    // url 唯一索引：保证同一地址只保留一条历史记录
                    db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_history_url` ON `history` (`url`)")
                }
            })
            // 兜底策略：遇到未定义的迁移路径时重建表，避免应用启动崩溃
            .fallbackToDestructiveMigration()
            .build()
    }

    /**
     * 提供 TaskDao
     */
    @Provides
    @Singleton
    fun provideTaskDao(database: AppDatabase): TaskDao {
        return database.taskDao()
    }

    /**
     * 提供 BookmarkDao
     */
    @Provides
    @Singleton
    fun provideBookmarkDao(database: AppDatabase): BookmarkDao {
        return database.bookmarkDao()
    }

    /**
     * 提供 HistoryDao
     * 浏览器历史记录管理的数据库访问入口
     */
    @Provides
    @Singleton
    fun provideHistoryDao(database: AppDatabase): com.catcatch.data.local.HistoryDao {
        return database.historyDao()
    }

    /**
     * 提供 M3U8Parser
     */
    @Provides
    @Singleton
    fun provideM3U8Parser(client: OkHttpClient): M3U8Parser {
        return M3U8Parser(client)
    }

    /**
     * 提供 SegmentDownloader
     */
    @Provides
    @Singleton
    fun provideSegmentDownloader(client: OkHttpClient): SegmentDownloader {
        return SegmentDownloader(client)
    }

    /**
     * 提供 FFmpegConverter
     */
    @Provides
    @Singleton
    fun provideFFmpegConverter(): FFmpegConverter {
        return FFmpegConverter()
    }

    /**
     * 提供 DownloadRepository
     */
    @Provides
    @Singleton
    fun provideDownloadRepository(
        taskDao: TaskDao,
        m3u8Parser: M3U8Parser
    ): DownloadRepository {
        return DownloadRepository(taskDao, m3u8Parser)
    }

    /**
     * 提供 DataStore
     */
    @Provides
    @Singleton
    fun provideDataStore(@ApplicationContext context: Context): DataStore<Preferences> {
        return context.dataStore
    }

    /**
     * 提供 SettingsRepository
     */
    @Provides
    @Singleton
    fun provideSettingsRepository(dataStore: DataStore<Preferences>): SettingsRepository {
        return SettingsRepository(dataStore)
    }
}