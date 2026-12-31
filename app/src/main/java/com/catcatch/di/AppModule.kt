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

// 应用级 DataStore 委托：进程内只允许存在一个同名的 DataStore 实例，
// 否则会抛出「已存在多个 DataStore 实例」异常，因此用顶层委托保证唯一性
private val Context.dataStore by preferencesDataStore(name = "settings")

/**
 * Hilt 依赖注入模块
 *
 * 统一提供应用运行期所需的全部单例依赖，安装于 SingletonComponent，
 * 意味着这些实例的生命周期与应用进程一致（不会随 Activity 销毁而重建）。
 *
 * 依赖关系大致为：
 * OkHttpClient → M3U8Parser / SegmentDownloader
 * AppDatabase  → TaskDao / BookmarkDao / HistoryDao
 * 以上 DAO 与解析器 → DownloadRepository
 * DataStore    → SettingsRepository
 */
@Module
@InstallIn(SingletonComponent::class)
object AppModule {

    /**
     * 提供全局共享的 OkHttpClient
     *
     * 全应用共用一个连接池，避免每个功能各建客户端导致连接与线程重复创建；
     * 超时统一设置为 30 秒，兼顾弱网下的容错与用户等待体验。
     * @return 配置好的 OkHttpClient 单例
     */
    @Provides
    @Singleton
    fun provideOkHttpClient(): OkHttpClient {
        return OkHttpClient.Builder()
            // 建立 TCP 连接的超时时间
            .connectTimeout(30, TimeUnit.SECONDS)
            // 等待响应数据的读取超时
            .readTimeout(30, TimeUnit.SECONDS)
            // 发送请求体的写入超时
            .writeTimeout(30, TimeUnit.SECONDS)
            // 允许跟随 30x 重定向
            .followRedirects(true)
            // 允许 HTTP 与 HTTPS 之间的重定向跳转
            .followSslRedirects(true)
            .build()
    }

    /**
     * 提供 Room 数据库实例
     *
     * 数据库文件中包含任务、书签、历史三张表，升级通过显式迁移脚本完成，
     * 每条迁移都附有版本说明，便于后续维护者理解 schema 演进过程。
     *
     * @param context 应用上下文，用于定位数据库文件所在目录
     * @return 应用唯一的 AppDatabase 实例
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
     * 提供任务表的数据访问对象
     * @param database 应用数据库实例
     * @return TaskDao 单例
     */
    @Provides
    @Singleton
    fun provideTaskDao(database: AppDatabase): TaskDao {
        return database.taskDao()
    }

    /**
     * 提供书签表的数据访问对象
     * @param database 应用数据库实例
     * @return BookmarkDao 单例
     */
    @Provides
    @Singleton
    fun provideBookmarkDao(database: AppDatabase): BookmarkDao {
        return database.bookmarkDao()
    }

    /**
     * 提供 HistoryDao
     * 浏览器历史记录管理的数据库访问入口
     * @param database 应用数据库实例
     * @return HistoryDao 单例
     */
    @Provides
    @Singleton
    fun provideHistoryDao(database: AppDatabase): com.catcatch.data.local.HistoryDao {
        return database.historyDao()
    }

    /**
     * 提供 M3U8 播放列表解析器
     * @param client 共享的网络客户端
     * @return M3U8Parser 单例
     */
    @Provides
    @Singleton
    fun provideM3U8Parser(client: OkHttpClient): M3U8Parser {
        return M3U8Parser(client)
    }

    /**
     * 提供分片下载器
     * @param client 共享的网络客户端
     * @return SegmentDownloader 单例
     */
    @Provides
    @Singleton
    fun provideSegmentDownloader(client: OkHttpClient): SegmentDownloader {
        return SegmentDownloader(client)
    }

    /**
     * 提供 FFmpeg 转码器
     * 内部无状态，可安全地在多个任务间复用
     * @return FFmpegConverter 单例
     */
    @Provides
    @Singleton
    fun provideFFmpegConverter(): FFmpegConverter {
        return FFmpegConverter()
    }

    /**
     * 提供下载仓库
     * @param taskDao 任务数据访问对象
     * @param m3u8Parser 播放列表解析器
     * @return DownloadRepository 单例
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
     * 提供配置存储实例
     * 复用顶层 dataStore 委托，确保全进程只有一个实例
     * @param context 应用上下文
     * @return Preferences DataStore 单例
     */
    @Provides
    @Singleton
    fun provideDataStore(@ApplicationContext context: Context): DataStore<Preferences> {
        return context.dataStore
    }

    /**
     * 提供配置仓库
     * @param dataStore 配置存储实例
     * @return SettingsRepository 单例
     */
    @Provides
    @Singleton
    fun provideSettingsRepository(dataStore: DataStore<Preferences>): SettingsRepository {
        return SettingsRepository(dataStore)
    }
}