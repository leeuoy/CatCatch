package com.catcatch

// Application：Android 应用进程入口基类
import android.app.Application
// NotificationChannel：Android 8.0+ 的通知渠道定义
import android.app.NotificationChannel
// NotificationManager：通知渠道的注册与管理系统服务
import android.app.NotificationManager
// Build：读取当前系统版本，判断是否需要创建通知渠道
import android.os.Build
// Log：启动期清理与异常日志输出
import android.util.Log
// DownloadRepository：任务仓库，用于启动时重置卡住的任务
import com.catcatch.data.repository.DownloadRepository
// CacheManager：缓存目录清理与大小格式化工具
import com.catcatch.util.CacheManager
// HiltAndroidApp：标记 Hilt 的 Application 根节点，触发依赖图生成
import dagger.hilt.android.HiltAndroidApp
// CoroutineScope：应用级协程作用域
import kotlinx.coroutines.CoroutineScope
// Dispatchers：指定协程调度器（IO 用于磁盘操作）
import kotlinx.coroutines.Dispatchers
// SupervisorJob：子协程失败不影响兄弟协程与父作用域
import kotlinx.coroutines.SupervisorJob
// launch：启动协程
import kotlinx.coroutines.launch
// Inject：标记注入字段
import javax.inject.Inject

/**
 * Deep Link 数据（外部唤起时暂存的标准化载荷）
 *
 * 设计为不可变 data class 的原因：
 * 1. 该对象在 Application 与 ViewModel 之间跨线程传递（主线程写入、IO 线程读取），
 *    不可变对象天然线程安全，无需加锁；
 * 2. 一次性消费语义要求"取走即清空"，若允许原地修改容易产生重复消费或脏数据。
 *
 * @param url 目标媒体地址（已通过协议校验）
 * @param title 预填标题（可能为空串，由后续解析补全）
 * @param headers 嗅探/传入的请求头（已经过白名单过滤）
 * @param silent 是否静默提交：true 表示不弹确认界面直接建任务
 */
data class DeepLinkData(
    val url: String,
    val title: String,
    val headers: Map<String, String>,
    val silent: Boolean = false
)

/**
 * Application 入口（应用级初始化与全局状态宿主）
 *
 * 职责：
 * 1. 通过 @HiltAndroidApp 触发 Hilt 组件生成（这是 Hilt 的必需根节点）；
 * 2. 创建下载通知渠道（必须早于任何通知发送，否则通知会被系统静默丢弃）；
 * 3. 启动时在后台执行"缓存清理 + 卡住任务重置"这两项自愈操作；
 * 4. 作为 Deep Link 数据的暂存点，衔接"外部唤起"与"界面就绪"之间的时间差。
 *
 * 为什么自愈操作要放在 Application 而非界面层：
 * 崩溃残留任务（MERGING/TRANSCODING）与过期缓存是"进程级"问题，
 * 与用户是否进入某个页面无关；放在 Application 可保证每次冷启动都执行一次，
 * 不依赖用户是否恰好打开下载页。
 *
 * 为什么用 SupervisorJob：
 * 缓存清理与任务重置是两件独立的事，任一失败不应连累另一件，
 * SupervisorJob 恰好提供这种"兄弟协程互不影响"的语义。
 */
@HiltAndroidApp
class CatCatchApp : Application() {

    companion object {
        /** 下载通知渠道 ID：所有下载进度/完成通知都归属该渠道 */
        const val DOWNLOAD_CHANNEL_ID = "download_channel"
    }

    // 任务仓库：启动时用于重置崩溃残留的中间态任务
    @Inject
    lateinit var downloadRepository: DownloadRepository

    /**
     * 待处理的 Deep Link 数据（一次性消费）
     *
     * @Volatile 的必要性：写入发生在主线程（Activity 处理 Intent 时），
     * 读取发生在 ViewModel 的协程中（可能位于 IO 线程），
     * 加 @Volatile 保证跨线程可见性，避免读取到旧值（null）而漏掉唤起请求。
     *
     * 使用"取走后置空"的消费协议（由消费方负责置空），
     * 保证同一次唤起不会被多个页面重复处理。
     */
    @Volatile
    var pendingDeepLink: DeepLinkData? = null

    /**
     * 应用级协程作用域
     *
     * 使用 IO 调度器：清理缓存与数据库写入都是磁盘操作，不应占用主线程；
     * 作用域生命周期与应用进程一致，无需手动取消。
     */
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /**
     * 应用创建回调
     *
     * 执行顺序有讲究：
     * 1. 先创建通知渠道——必须早于任何可能的通知发送；
     * 2. 再启动后台自愈——不阻塞启动，避免拖慢冷启动速度。
     */
    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()

        // 启动时自动清理缓存和重置卡住的任务
        appScope.launch {
            // 清理缓存（过期分片、临时文件等），返回释放的字节数
            val cleared = CacheManager.clearCache(this@CatCatchApp)
            // 仅在有实际清理时才打日志，避免每次启动都产生噪音
            if (cleared > 0) {
                Log.i("CatCatchApp", "启动清理缓存: ${CacheManager.formatSize(cleared)}")
            }

            // 重置卡住的任务（MERGING 或 TRANSCODING 状态）
            // 这些任务可能是 APP 崩溃后残留的
            try {
                downloadRepository.resetStuckTasks()
            } catch (e: Exception) {
                // 重置失败不应导致崩溃：下一次启动还会重试，
                // 且失败仅意味着这些任务暂时显示为"处理中"，不影响其他功能
                Log.e("CatCatchApp", "重置卡住任务失败: ${e.message}")
            }
        }
    }

    /**
     * 创建通知渠道
     *
     * 版本判断的必要性：
     * 通知渠道是 Android 8.0（API 26）引入的机制，
     * 低于该版本调用会抛出异常，因此必须先判断版本。
     *
     * IMPORTANCE_LOW 的选择理由：
     * 下载通知属于"持续进行的后台活动"，用户需要看到进度但不需要被声音/弹窗打扰；
     * 用 LOW 可实现"无声展示"，既不打断用户操作，又能在通知栏随时查看进度。
     *
     * 渠道创建是幂等操作：同 ID 重复创建只会更新名称与描述，不会产生重复渠道，
     * 因此无需额外判断"是否已存在"。
     */
    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                DOWNLOAD_CHANNEL_ID,
                getString(R.string.download_channel_name),
                // 低重要性：静默展示，不发声、不弹窗
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                // 渠道描述会在系统通知设置页展示，帮助用户理解该渠道用途
                description = getString(R.string.download_channel_description)
            }

            val notificationManager = getSystemService(NotificationManager::class.java)
            notificationManager.createNotificationChannel(channel)
        }
    }
}