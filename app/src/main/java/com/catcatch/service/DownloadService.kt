package com.catcatch.service

import android.app.Service
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.IBinder
import android.util.Log
import androidx.documentfile.provider.DocumentFile
import com.catcatch.R
import com.catcatch.data.repository.DownloadRepository
import com.catcatch.data.repository.SettingsRepository
import com.catcatch.domain.model.Segment
import com.catcatch.domain.model.TaskStatus
import com.catcatch.util.NoMediaHelper
import com.catcatch.util.NotificationUtil
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import javax.inject.Inject

/**
 * 下载服务（前台服务）
 *
 * 职责概述：
 * 1. 作为前台服务（Foreground Service）承载所有下载任务，保证应用退到后台时下载不被系统回收；
 * 2. 负责「任务排队 → 并发分片下载 → 失败重试 → 合并分片 → 后台转码 → 保存到目标目录」的完整流水线；
 * 3. 支持对已完成视频的二次处理：区间裁剪（[trim]）、区间剪辑（[cutOut]）；
 * 4. 支持断点续传（已存在的分片会被跳过）与部分下载（成功率 ≥ 80% 时仍然合并保存）。
 *
 * 调度设计要点：
 * - 下载任务进入 [taskQueue] 队列，由 [tryStartNext] 按用户设置的最大并发数逐个启动；
 * - 分片合并完成后**立即**释放下载槽位（activeTasks 中移除），转码作为独立协程放入 [transcodeJobs]，
 *   这样「转码慢」不会阻塞后续任务排队下载，显著提升多任务场景的整体吞吐；
 * - 所有协程跑在 [serviceScope]（SupervisorJob + IO 调度器），单个任务失败不会影响其他任务；
 * - 当没有下载、队列、转码任务时自动 [stopSelf]，避免服务常驻消耗电量。
 *
 * 线程安全设计要点：
 * - [schedulerMutex] 保证队列调度（入队 / 启动 / 取消）串行，避免并发修改集合导致状态错乱；
 * - [progressMutexes] 按任务维度串行化进度写库，避免高频并发写库与协程泄漏；
 * - 集合类型统一使用并发安全实现（ConcurrentHashMap / AtomicInteger）。
 */
@AndroidEntryPoint
class DownloadService : Service() {

    /**
     * 服务常量与外部调用入口集合
     *
     * 本服务通过 Intent 的 extra 参数区分「下载 / 取消 / 裁剪 / 剪辑」四类动作，
     * 并对外暴露一组静态方法（[start]、[cancel]、[trim]、[cutOut]）供 UI 层调用，
     * 避免 UI 层直接关心 Intent 的组装细节。
     */
    companion object {
        /** 日志 TAG，统一用于过滤本服务的日志 */
        private const val TAG = "DownloadService"
        /** Intent 附加参数：目标任务 ID */
        const val EXTRA_TASK_ID = "task_id"
        /** Intent 附加参数：要执行的动作类型 */
        const val EXTRA_ACTION = "action"
        /** 动作值：取消任务 */
        const val ACTION_CANCEL = "cancel"
        /** 动作：对已完成任务执行二次裁剪 */
        const val ACTION_TRIM = "trim"
        /** 附加参数：裁剪区间起始秒数（0 表示从开头保留） */
        const val EXTRA_TRIM_START = "trim_start"
        /** 附加参数：裁剪区间结束秒数（0 表示保留到结尾） */
        const val EXTRA_TRIM_END = "trim_end"
        /** 动作：对已完成任务执行区间剪辑（挖掉指定区间并把前后两段拼接） */
        const val ACTION_CUTOUT = "cutout"
        /** 附加参数：要删除的区间起始秒数（0 表示从视频开头算起） */
        const val EXTRA_CUT_START = "cut_start"
        /** 附加参数：要删除的区间结束秒数（0 表示一直删到视频结尾） */
        const val EXTRA_CUT_END = "cut_end"
        /** 前台通知 ID：整个服务共用同一个通知，内容随进度刷新 */
        private const val FOREGROUND_NOTIFICATION_ID = 1000
        /**
         * 部分下载阈值：分片成功率达到 80% 时仍继续合并保存
         *
         * 设计考量：HLS 流中个别分片（尤其是长视频末尾）经常因 CDN 或鉴权问题失败，
         * 若严格要求 100% 成功会导致大量「几乎完整」的视频被丢弃；因此设置该阈值，
         * 在成功率达标时保留已下载内容，并在任务状态中明确提示「部分分片缺失」。
         */
        private const val PARTIAL_DOWNLOAD_THRESHOLD = 0.8f

        /**
         * 启动下载任务
         *
         * 使用 startForegroundService 启动，是因为 Android 8.0 起后台启动服务受限，
         * 前台服务可保证长时间下载不被系统杀死。
         *
         * @param context 调用方上下文（Activity / Application）
         * @param taskId 要下载的任务 ID（数据库中已存在的记录）
         */
        fun start(context: Context, taskId: Long) {
            val intent = Intent(context, DownloadService::class.java).apply {
                // 仅传任务 ID，具体任务内容由服务内部从数据库读取，避免 Intent 传递大数据
                putExtra(EXTRA_TASK_ID, taskId)
            }
            context.startForegroundService(intent)
        }

        /**
         * 取消指定任务的下载
         *
         * 取消操作同样走 startForegroundService：若服务尚未启动，需要先以前台方式拉起，
         * 否则无法进入 onStartCommand 执行取消逻辑。
         *
         * @param context 调用方上下文
         * @param taskId 要取消的任务 ID
         */
        fun cancel(context: Context, taskId: Long) {
            val intent = Intent(context, DownloadService::class.java).apply {
                putExtra(EXTRA_TASK_ID, taskId)
                putExtra(EXTRA_ACTION, ACTION_CANCEL)
            }
            context.startForegroundService(intent)
        }

        /**
         * 请求对已完成任务执行二次裁剪
         * @param context 上下文
         * @param taskId 目标任务 ID
         * @param startSeconds 裁剪区间起始秒数（保留从该秒开始的内容，0 表示从开头）
         * @param endSeconds 裁剪区间结束秒数（保留到该秒为止，0 表示保留到结尾）
         */
        fun trim(context: Context, taskId: Long, startSeconds: Int, endSeconds: Int) {
            val intent = Intent(context, DownloadService::class.java).apply {
                putExtra(EXTRA_TASK_ID, taskId)
                putExtra(EXTRA_ACTION, ACTION_TRIM)
                putExtra(EXTRA_TRIM_START, startSeconds)
                putExtra(EXTRA_TRIM_END, endSeconds)
            }
            context.startForegroundService(intent)
        }

        /**
         * 请求对已完成任务执行区间剪辑：删除指定区间，并把前后剩余内容拼接为一个完整视频
         * 例如删除 50s-100s，则最终视频 = [0s, 50s) + [100s, 结尾)
         * @param context 上下文
         * @param taskId 目标任务 ID
         * @param cutStartSeconds 要删除区间的起始秒数（0 表示从视频开头算起）
         * @param cutEndSeconds 要删除区间的结束秒数（0 表示一直删到视频结尾）
         */
        fun cutOut(context: Context, taskId: Long, cutStartSeconds: Int, cutEndSeconds: Int) {
            val intent = Intent(context, DownloadService::class.java).apply {
                putExtra(EXTRA_TASK_ID, taskId)
                putExtra(EXTRA_ACTION, ACTION_CUTOUT)
                putExtra(EXTRA_CUT_START, cutStartSeconds)
                putExtra(EXTRA_CUT_END, cutEndSeconds)
            }
            context.startForegroundService(intent)
        }
    }

    /** 任务数据仓库：负责任务状态落库、M3U8 解析、分片信息读取等 */
    @Inject
    lateinit var repository: DownloadRepository

    /** 单个分片下载器：负责 HTTP 请求、AES-128 解密、重试与取消 */
    @Inject
    lateinit var segmentDownloader: SegmentDownloader

    /** 视频转码器：负责 TS→MP4 转码、裁剪、剪辑等媒体处理 */
    @Inject
    lateinit var ffmpegConverter: FFmpegConverter

    /** 配置仓库：读取最大并发任务数、最大并发分片数、转码模式、裁剪设置等 */
    @Inject
    lateinit var settingsRepository: SettingsRepository

    /** 全局共享的 OkHttp 客户端：直链媒体文件下载复用连接池，避免重复创建开销 */
    @Inject
    lateinit var okHttpClient: okhttp3.OkHttpClient

    /**
     * 服务级协程作用域
     *
     * 使用 SupervisorJob：任一子协程异常不会取消兄弟协程，保证多任务之间互不影响；
     * 使用 Dispatchers.IO：下载、合并、转码均属阻塞型 IO 操作，需要 IO 线程池承载。
     * 服务销毁时在 [onDestroy] 中整体取消，避免协程泄漏。
     */
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** 正在下载中的任务：任务 ID → 对应协程 Job，用于统计并发数与取消 */
    private val activeTasks = ConcurrentHashMap<Long, Job>()

    /**
     * 等待调度的任务队列
     *
     * 使用 LinkedHashSet 而非普通 List：既保证先进先出的顺序（用户点选的先后），
     * 又天然去重（同一任务重复入队不会产生重复下载）。
     */
    private val taskQueue = LinkedHashSet<Long>()

    /** 正在转码/裁剪/剪辑的任务：任务 ID → 对应协程 Job，与下载槽位独立计数 */
    private val transcodeJobs = ConcurrentHashMap<Long, Job>()

    /** 调度互斥锁：保证队列入队、启动、取消等调度动作串行执行，避免并发修改集合 */
    private val schedulerMutex = Mutex()
    /** 进度更新锁：按任务维度串行化写库，避免同一任务的高频进度更新相互覆盖或协程泄漏 */
    private val progressMutexes = ConcurrentHashMap<Long, Mutex>()

    /**
     * 服务不提供绑定通信，全部交互通过 Intent 命令 + 数据库状态驱动
     * @return 始终返回 null，表示不支持 bindService
     */
    override fun onBind(intent: Intent?): IBinder? = null

    /**
     * 服务命令入口：解析 Intent 并分派到「下载 / 取消 / 裁剪 / 剪辑」四条分支
     *
     * @param intent 携带动作与参数的 Intent
     * @param flags 启动标志（本服务不区分）
     * @param startId 本次启动请求 ID（本服务不区分）
     * @return START_STICKY 表示服务被系统回收后尝试重建；无效请求返回 START_NOT_STICKY
     */
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // 取出任务 ID，缺失（-1）说明是非法调用，直接结束服务
        val taskId = intent?.getLongExtra(EXTRA_TASK_ID, -1) ?: -1
        if (taskId == -1L) {
            stopSelfIfIdle()
            return START_NOT_STICKY
        }

        // 读取动作类型：null 表示默认的「开始下载」
        val action = intent?.getStringExtra(EXTRA_ACTION)
        if (action == ACTION_CANCEL) {
            // 取消任务前必须先进入前台状态，否则系统可能因「未调用 startForeground」崩溃
            startForeground(FOREGROUND_NOTIFICATION_ID, createForegroundNotification())
            cancelTask(taskId)
            return START_STICKY
        }

        // 二次裁剪：对已下载完成的任务重新裁剪文件区间，不进入下载队列
        if (action == ACTION_TRIM) {
            startForeground(FOREGROUND_NOTIFICATION_ID, createForegroundNotification())
            // 同一任务已有裁剪/转码在进行中时忽略重复请求，避免并发改写同一个文件
            if (transcodeJobs[taskId]?.isActive == true) {
                Log.w(TAG, "[$taskId] 已有裁剪或转码任务在运行，忽略本次请求")
                return START_STICKY
            }
            // 取出裁剪区间：0 表示「从开头」或「到结尾」，由下层方法做合法性校验
            val startSeconds = intent.getIntExtra(EXTRA_TRIM_START, 0)
            val endSeconds = intent.getIntExtra(EXTRA_TRIM_END, 0)
            val job = serviceScope.launch {
                trimCompletedTask(taskId, startSeconds, endSeconds)
                // 裁剪结束后从任务表移除自身，再判断是否需要释放前台服务
                transcodeJobs.remove(taskId)
                stopSelfIfIdle()
            }
            transcodeJobs[taskId] = job
            updateForegroundNotification()
            return START_STICKY
        }

        // 区间剪辑：删除指定区间并把前后剩余内容拼接，同样不进入下载队列
        if (action == ACTION_CUTOUT) {
            startForeground(FOREGROUND_NOTIFICATION_ID, createForegroundNotification())
            // 同一任务已有裁剪/剪辑/转码在进行中时忽略重复请求，避免并发改写同一个文件
            if (transcodeJobs[taskId]?.isActive == true) {
                Log.w(TAG, "[$taskId] 已有裁剪或剪辑任务在运行，忽略本次请求")
                return START_STICKY
            }
            // 取出要删除的区间：结束时间 0 表示一直删到视频结尾
            val cutStart = intent.getIntExtra(EXTRA_CUT_START, 0)
            val cutEnd = intent.getIntExtra(EXTRA_CUT_END, 0)
            val job = serviceScope.launch {
                cutOutCompletedTask(taskId, cutStart, cutEnd)
                // 剪辑结束后从任务表移除自身，再判断是否需要释放前台服务
                transcodeJobs.remove(taskId)
                stopSelfIfIdle()
            }
            transcodeJobs[taskId] = job
            updateForegroundNotification()
            return START_STICKY
        }

        // 默认分支：普通下载请求，先进入前台状态再入队等待调度
        startForeground(FOREGROUND_NOTIFICATION_ID, createForegroundNotification())

        serviceScope.launch {
            // 入队操作需加锁，避免与 tryStartNext / cancelTask 并发修改队列
            schedulerMutex.withLock {
                taskQueue.add(taskId)
            }
            // 入队后立即尝试启动（若当前并发数未满则直接开始下载）
            tryStartNext()
        }

        return START_STICKY
    }

    /**
     * 尝试启动队列中的任务，直到达到用户设置的最大并发数
     *
     * 该方法会在以下时机被调用：
     * 1. 新任务入队后；
     * 2. 某个任务下载完成释放槽位后；
     * 3. 任务被取消后；
     * 4. 服务启动时。
     *
     * 全程持有 [schedulerMutex]，保证同一时刻只有一个调度流程在修改 activeTasks / taskQueue。
     */
    private suspend fun tryStartNext() {
        schedulerMutex.withLock {
            // 读取用户配置的最大并发任务数（DataStore 中的 Flow，取当前值）
            val maxConcurrentTasks = settingsRepository.maxConcurrentTasks.first()
            // 循环填充空闲槽位：并发未满 且 队列非空
            while (activeTasks.size < maxConcurrentTasks && taskQueue.isNotEmpty()) {
                // 取队首任务；若该任务已在运行（防御性判断）则跳出循环
                val taskId = taskQueue.firstOrNull { it !in activeTasks.keys } ?: break
                taskQueue.remove(taskId)

                // 为每个任务启动独立协程；任务结束后自行释放槽位并递归触发下一次调度
                val job = serviceScope.launch {
                    downloadTask(taskId)
                    activeTasks.remove(taskId)
                    tryStartNext()
                }
                activeTasks[taskId] = job
            }

            // 刷新前台通知文案（体现当前下载/转码数量）
            updateForegroundNotification()
            // 若所有任务均已结束，释放前台服务
            stopSelfIfIdle()
        }
    }

    /**
     * 取消指定任务
     *
     * 取消范围包括：下载协程、转码协程、排队状态与进度锁；
     * 同时把任务状态置为「已取消」，让 UI 立即感知。
     *
     * @param taskId 要取消的任务 ID
     */
    private fun cancelTask(taskId: Long) {
        serviceScope.launch {
            // 加锁保证与调度流程互斥，避免取消过程中又被重新启动
            schedulerMutex.withLock {
                // 取消正在下载的协程（CancellationException 会在下载内部被正确传播）
                activeTasks[taskId]?.cancel()
                activeTasks.remove(taskId)
                // 取消正在进行的转码/裁剪/剪辑任务
                transcodeJobs[taskId]?.cancel()
                transcodeJobs.remove(taskId)
                // 从等待队列中移除，避免取消后又被执行
                taskQueue.remove(taskId)
                // 清理该任务的进度锁，避免内存泄漏
                progressMutexes.remove(taskId)
            }
            // 落库为「已取消」状态，UI 通过 Room Flow 自动刷新列表
            repository.updateTaskStatus(taskId, TaskStatus.CANCELLED)
            // 释放出的槽位可以继续启动队列中的其他任务
            tryStartNext()
        }
    }

    /**
     * 刷新前台通知：根据当前下载数与转码数生成对应文案
     *
     * 前台服务必须始终持有一个有效通知，否则系统会在超时后抛出异常，
     * 因此该方法在调度、转码状态变化时都会被调用。
     */
    private fun updateForegroundNotification() {
        val downloadCount = activeTasks.size
        val transcodeCount = transcodeJobs.size
        // 按「两者都有 / 仅下载 / 仅转码 / 都没有」四种情况生成文案
        val message = when {
            downloadCount > 0 && transcodeCount > 0 -> "下载 $downloadCount 个, 转码 $transcodeCount 个"
            downloadCount > 0 -> "正在下载 $downloadCount 个任务"
            transcodeCount > 0 -> "正在转码 $transcodeCount 个任务"
            else -> "准备下载..."
        }
        // 通知标题统一取应用名资源，避免改名后各处硬编码文案不同步
        showNotification(getString(R.string.app_name), message)
    }

    /**
     * 无任务时结束服务
     *
     * 三个集合（下载中 / 排队中 / 转码中）都为空才允许 stopSelf，
     * 避免在仍有转码任务时误杀服务导致转码中断。
     */
    private fun stopSelfIfIdle() {
        if (activeTasks.isEmpty() && taskQueue.isEmpty() && transcodeJobs.isEmpty()) {
            stopSelf()
        }
    }

    /**
     * 服务销毁回调：取消整个协程作用域
     *
     * 取消后所有未完成的下载/转码协程都会收到 CancellationException 并终止，
     * 避免服务销毁后仍有后台协程继续占用资源。
     */
    override fun onDestroy() {
        super.onDestroy()
        serviceScope.cancel()
    }

    /**
     * 下载任务主流程：解析 → 下载分片 → 重试 → 合并 → 释放槽位 → 后台转码
     *
     * 关键设计：合并完成后立即释放下载槽位，把转码交给独立的 transcodeJobs 协程，
     * 使后续排队任务可以马上开始下载，而不用等待耗时的转码结束。
     *
     * @param taskId 要下载的任务 ID
     */
    private suspend fun downloadTask(taskId: Long) {
        // 局部日志 TAG，便于统一过滤本服务的日志
        val taskTag = "DownloadService"
        try {
            // 从数据库读取任务快照：URL、请求头、输出名、保存模式、目录、裁剪配置等
            val task = repository.getTaskById(taskId) ?: return
            Log.i(taskTag, "[$taskId] 开始下载任务: ${task.outputName}")

            // 进入下载中状态，并清空旧的视频元信息（时长/分辨率/大小），避免重试时展示上一次残留值
            repository.updateTaskStatus(
                taskId, TaskStatus.DOWNLOADING,
                duration = 0.0, resolution = "", fileSize = 0
            )

            // 直链媒体文件（MP4/MPD/FLV）：单文件直接下载，跳过 M3U8 解析
            if (isDirectMediaUrl(task.url)) {
                downloadDirectFile(taskId, task)
                return
            }

            // 解析 M3U8：拿到分片列表、密钥信息、总时长等
            val m3u8Result = repository.parseM3U8(task.url, task.headers)
            if (m3u8Result.isFailure) {
                // 解析失败通常是链接失效或需要特殊请求头，直接把错误信息写回任务
                repository.updateTaskStatus(
                    taskId, TaskStatus.FAILED,
                    message = "解析 M3U8 失败: ${m3u8Result.exceptionOrNull()?.message}"
                )
                showNotification(task.outputName, "解析失败")
                return
            }

            val m3u8Data = m3u8Result.getOrNull()!!
            val segments = m3u8Data.segments
            Log.i(taskTag, "[$taskId] M3U8 解析完成: ${segments.size} 个分片, 总时长=${m3u8Data.totalDuration}s, 加密=${segments.any { it.isEncrypted }}")

            // 记录分片总数与总时长，UI 可据此展示「已下载/总数」进度条
            repository.updateTaskStatus(taskId, TaskStatus.DOWNLOADING, total = segments.size, duration = m3u8Data.totalDuration)

            // 从任务获取保存模式（创建任务时已确定，避免下载过程中被全局设置变更影响）
            val useSaf = task.saveMode == 1
            // SAF 模式下 outputDir 存的是目录树 URI，DIRECT 模式下是物理路径
            val safUriString = if (useSaf) task.outputDir else null

            // 确定分片临时目录：SAF 模式落在应用专属外部目录，DIRECT 模式直接落在用户下载目录
            val downloadDir = if (useSaf) {
                // 优先使用应用专属外部目录（容量大且无需权限），不可用时退化为内部缓存目录
                val transcodeDir = getExternalFilesDir("transcode")
                val tempDir = if (transcodeDir != null) {
                    // 每个任务单独一个子目录，避免同名任务的分片互相覆盖
                    File(transcodeDir, task.outputName)
                } else {
                    File(cacheDir, "downloads/${task.outputName}")
                }
                if (!tempDir.exists()) tempDir.mkdirs()
                // SAF 模式下最终文件落在用户选择的目录树，按设置尝试创建 .nomedia
                ensureNoMediaInSaf(Uri.parse(safUriString!!))
                tempDir
            } else {
                // DIRECT 模式：分片直接下载到用户可见的物理目录
                val dir = File(task.outputDir)
                if (!dir.exists()) dir.mkdirs()
                // DIRECT 模式：按设置直接在物理下载目录创建 .nomedia
                ensureNoMediaMarker(dir)
                dir
            }

            // 检查断点续传：统计已存在且非空的分片数量，下载时会自然跳过这些分片
            val existingSegments = segments.indices.count { segmentFile(downloadDir, it).exists() && segmentFile(downloadDir, it).length() > 0 }
            if (existingSegments > 0) {
                Log.i(taskTag, "[$taskId] 断点续传: $existingSegments/${segments.size} 个分片已存在")
            }

            // 并发下载分片：用 Semaphore 控制同时在跑的分片数量，避免过多连接拖垮网络
            val maxConcurrentSegments = settingsRepository.maxConcurrentSegments.first()
            val semaphore = Semaphore(maxConcurrentSegments)
            // 已完成分片计数：多个协程并发累加，必须使用原子类型
            val completedCount = AtomicInteger(0)
            // 上次写库时间：进度写库做 500ms 节流，避免高频写库拖慢下载
            var lastUpdateTime = 0L
            // 估算的文件总大小：拿到 3 个分片后即可推算整体大小（0 表示尚未估算）
            var fileSizeEstimated = 0L
            val headers = task.headers
            // 上一次输出日志的百分比，用于每 10% 打印一次里程碑日志
            var lastLogPercent = -1

            Log.i(taskTag, "[$taskId] 开始并发下载, 并发数=$maxConcurrentSegments")
            val downloadStartTime = System.currentTimeMillis()
            // coroutineScope 会等待内部所有 async 完成，任一子协程异常会传播并取消其余分片
            coroutineScope {
                segments.mapIndexed { ordinal, segment ->
                    async {
                        // 获取一个并发许可；超出并发数时在此挂起等待
                        semaphore.withPermit {
                            val segmentFile = segmentFile(downloadDir, ordinal)
                            // downloadWithRetry 内部已包含指数退避重试，这里只需处理最终结果
                            val result = segmentDownloader.downloadWithRetry(segment, segmentFile, headers)
                            if (result.isSuccess) {
                                // 原子自增并拿到当前完成数
                                val count = completedCount.incrementAndGet()
                                // 每 10% 输出一次里程碑日志
                                val percent = (count * 100 / segments.size)
                                if (percent / 10 > lastLogPercent / 10) {
                                    lastLogPercent = percent
                                    val elapsed = (System.currentTimeMillis() - downloadStartTime) / 1000
                                    Log.i(taskTag, "[$taskId] 下载进度: $count/${segments.size} ($percent%), 已用时=${elapsed}s")
                                }
                                val now = System.currentTimeMillis()
                                // 进度写库节流：间隔不足 500ms 的更新直接丢弃，降低数据库压力
                                if (now - lastUpdateTime > 500) {
                                    lastUpdateTime = now
                                    val progress = count.toFloat() / segments.size
                                    // 估算总文件大小：已下载分片总大小 / 已下载数 * 总数
                                    if (fileSizeEstimated == 0L && count >= 3) {
                                        var downloadedBytes = 0L
                                        for (i in segments.indices) {
                                            val f = segmentFile(downloadDir, i)
                                            if (f.exists()) downloadedBytes += f.length()
                                        }
                                        fileSizeEstimated = downloadedBytes / count * segments.size
                                    }
                                    serviceScope.launch {
                                        // 串行化进度更新：同一任务的写库操作按顺序执行，避免相互覆盖
                                        val mutex = progressMutexes.getOrPut(taskId) { Mutex() }
                                        mutex.withLock {
                                            repository.updateTaskStatus(
                                                taskId, TaskStatus.DOWNLOADING,
                                                progress = progress, downloaded = count,
                                                fileSize = fileSizeEstimated
                                            )
                                        }
                                    }
                                }
                            }
                            result
                        }
                    }
                }.awaitAll()
            }
            Log.i(taskTag, "[$taskId] 首轮下载完成: ${completedCount.get()}/${segments.size}, 耗时=${(System.currentTimeMillis() - downloadStartTime) / 1000}s")

            // 批量重试失败分片（支持 401 鉴权过期自动刷新 URL）
            // 判定失败的标准：文件不存在或大小为 0，说明分片未真正落盘
            var failedSegments = segments.withIndex().filter { (ordinal, _) ->
                val file = segmentFile(downloadDir, ordinal)
                !file.exists() || file.length() == 0L
            }

            if (failedSegments.isNotEmpty()) {
                Log.w(taskTag, "[$taskId] ${failedSegments.size} 个分片需要重试: ${failedSegments.map { it.index }}")
                // currentSegments 可能在 401 刷新后被替换为携带新 token 的分片列表
                var currentSegments = segments
                // 标记是否已经尝试过刷新鉴权，避免每轮都重复刷新
                var authRefreshAttempted = false

                // 最多进行 3 轮批量重试，等待时间逐轮递增（2s → 4s → 6s）
                repeat(3) { round ->
                    if (failedSegments.isEmpty()) return@repeat
                    val waitMs = 2000L * (round + 1)
                    Log.i(taskTag, "[$taskId] 批量重试第 ${round + 1}/3 轮, 等待 ${waitMs}ms...")
                    delay(waitMs)

                    // 单轮重试：对剩余失败分片各尝试一次，遇到 401 立即中断本轮
                    val result = retryFailedSegments(failedSegments, currentSegments, downloadDir, headers, completedCount)

                    // 全部成功，提前结束重试循环
                    if (result.remaining.isEmpty()) {
                        failedSegments = emptyList()
                        return@repeat
                    }

                    // 检查是否有 401 鉴权失败
                    if (result.has401 && !authRefreshAttempted) {
                        authRefreshAttempted = true
                        Log.i(taskTag, "[$taskId] 检测到 401 鉴权过期，尝试刷新 M3U8 播放列表...")
                        // 重新请求 M3U8：服务端通常会在新播放列表中下发带新 token 的分片地址
                        val refreshed = refreshSegmentsFromM3U8(task.url, task.headers)
                        if (refreshed != null && refreshed.size == segments.size) {
                            // 检查新 URL 是否真的变了（对比第一个失败分片的 URL）
                            val firstFailedOrdinal = result.remaining.first().index
                            val oldUrl = currentSegments[firstFailedOrdinal].url
                            val newUrl = refreshed[firstFailedOrdinal].url
                            if (oldUrl == newUrl) {
                                // URL 没变（M3U8 被 CDN 缓存），继续重试也没用
                                Log.e(taskTag, "[$taskId] M3U8 刷新后 URL 未变化（可能被 CDN 缓存），停止重试")
                                failedSegments = result.remaining
                                return@repeat
                            }
                            // URL 变了，用新 URL 重试
                            currentSegments = refreshed
                            Log.i(taskTag, "[$taskId] 获取到新 URL，使用新鉴权重试...")
                            val retryResult = retryFailedSegments(result.remaining, currentSegments, downloadDir, headers, completedCount)
                            if (retryResult.remaining.isEmpty()) {
                                failedSegments = emptyList()
                                return@repeat
                            }
                            Log.w(taskTag, "[$taskId] 新 URL 重试后仍有 ${retryResult.remaining.size} 个失败")
                            failedSegments = retryResult.remaining
                        } else {
                            Log.e(taskTag, "[$taskId] M3U8 刷新失败")
                            failedSegments = result.remaining
                        }
                    } else {
                        Log.i(taskTag, "[$taskId] 重试第 ${round + 1} 轮完成: 成功=${failedSegments.size - result.remaining.size}, 仍失败=${result.remaining.size}")
                        failedSegments = result.remaining
                    }
                }

                // 重试全部结束后仍有失败分片，按成功率决定「部分保存」还是「整体失败」
                if (failedSegments.isNotEmpty()) {
                    val failedCount = failedSegments.size
                    val successCount = segments.size - failedCount
                    val successRate = successCount.toFloat() / segments.size
                    // 取前 3 个失败分片序号用于提示，避免错误信息过长
                    val sampleIndices = failedSegments.take(3).joinToString { "#${it.index}" }

                    if (successRate >= PARTIAL_DOWNLOAD_THRESHOLD) {
                        // 大部分分片成功（>=80%），继续合并保存，提示部分缺失
                        Log.w(taskTag, "[$taskId] $failedCount 个分片失败，但 ${successCount}/${segments.size} 成功(${(successRate * 100).toInt()}%)，继续合并保存")
                        repository.updateTaskStatus(
                            taskId, TaskStatus.DOWNLOADING,
                            progress = successCount.toFloat() / segments.size,
                            downloaded = successCount,
                            message = "已完成 $successCount/${segments.size} 个分片"
                        )
                    } else {
                        // 失败比例过高，中止任务
                        // 通过 URL 中是否带 exp= 参数判断是否为「带时效签名的链接」
                        val has401 = failedSegments.any { (_, seg) ->
                            seg.url.contains("exp=")
                        }
                        val errorMsg = if (has401) {
                            "鉴权过期: ${failedCount} 个分片的访问链接已失效 ($sampleIndices 等)"
                        } else {
                            "${failedCount} 个分片下载失败 ($sampleIndices 等)"
                        }
                        Log.e(taskTag, "[$taskId] $errorMsg，成功率 ${(successRate * 100).toInt()}%，任务中止")
                        repository.updateTaskStatus(taskId, TaskStatus.FAILED, message = errorMsg)
                        showNotification(task.outputName, if (has401) "下载失败: 链接已过期" else "下载失败")
                        return
                    }
                }
            }

            // 统计最终成功分片数，并判断是否为「部分下载」
            val downloaded = completedCount.get()
            val isPartial = downloaded < segments.size
            val partialMsg = if (isPartial) "（部分分片缺失）" else ""
            repository.updateTaskStatus(taskId, TaskStatus.DOWNLOADING, progress = 1f, downloaded = downloaded)
            Log.i(taskTag, "[$taskId] 分片下载完成: $downloaded/${segments.size}$partialMsg")

            // 合并分片：按序号顺序拼接成单个 TS 文件（HLS 分片本身即 TS 片段，可直接拼接）
            repository.updateTaskStatus(taskId, TaskStatus.MERGING)
            showNotification(task.outputName, "合并中...")
            val mergeStart = System.currentTimeMillis()

            val mergedFile = File(downloadDir, "${task.outputName}.ts")
            mergeSegments(downloadDir, segments.size, mergedFile)

            // 清理临时分片文件，避免占用空间（缺失的分片 delete 会返回 false，可忽略）
            for (i in 0 until segments.size) {
                segmentFile(downloadDir, i).delete()
            }
            Log.i(taskTag, "[$taskId] 合并完成: ${mergedFile.length()} bytes, 耗时=${System.currentTimeMillis() - mergeStart}ms")

            // 合并完成，提取视频信息（分辨率/时长），用于 UI 展示
            val mergedSize = mergedFile.length()
            val videoInfo = ffmpegConverter.extractVideoInfo(mergedFile)

            // 启动后台转码（不阻塞任务队列）
            val transcodeMode = settingsRepository.transcodeMode.first()
            // 解析本任务实际生效的裁剪时长：任务单独指定优先，未指定时回退全局设置
            val trimStartSeconds = resolveTrimStartSeconds(task)
            if (ffmpegConverter.isAvailable(transcodeMode)) {
                // 转码放入独立的 transcodeJobs，与下载槽位解耦：
                // downloadTask 返回后 activeTasks 立即移除该任务，后续排队任务可马上开始下载
                val transcodeJob = serviceScope.launch {
                    transcodeAndSave(taskId, task.outputName, mergedFile, downloadDir, useSaf, safUriString, transcodeMode, mergedSize, videoInfo, isPartial, segments.size, downloaded, trimStartSeconds)
                    transcodeJobs.remove(taskId)
                    updateForegroundNotification()
                    stopSelfIfIdle()
                }
                transcodeJobs[taskId] = transcodeJob
                updateForegroundNotification()
            } else {
                // 无转码后端可用时，直接把合并后的 TS 作为最终产物
                val savedPath = if (useSaf) {
                    copyAndCleanup(mergedFile, task.outputName, safUriString!!, downloadDir)
                } else {
                    mergedFile.absolutePath
                }
                val completeMsg = if (isPartial) "已完成（${downloaded}/${segments.size}个分片）" else "下载完成"
                repository.updateTaskStatus(
                    taskId, TaskStatus.COMPLETED,
                    progress = 1f, downloaded = downloaded, total = segments.size,
                    message = completeMsg,
                    resolution = videoInfo.resolution, fileSize = mergedSize,
                    savedPath = savedPath
                )
                NotificationUtil.showDownloadComplete(this, task.outputName, savedPath)
            }

        } catch (e: CancellationException) {
            // 取消异常必须原样抛出，让上层协程正确识别「这是主动取消」而非失败
            throw e
        } catch (e: Exception) {
            // 其他异常统一落库为失败状态，错误信息直接展示给用户
            repository.updateTaskStatus(taskId, TaskStatus.FAILED, message = e.message ?: "未知错误")
        }
    }

    /**
     * 判断是否为「直链媒体文件」URL
     *
     * 这类地址（MP4 / MPD / FLV）不需要 HLS 分片解析与合并，直接单文件下载即可，
     * 因此走独立的下载分支以避免无谓的解析开销。
     *
     * @param url 待判断的地址
     * @return true 表示属于直链媒体文件
     */
    private fun isDirectMediaUrl(url: String): Boolean {
        // 统一转小写，兼容 URL 中大小写混用的扩展名
        val lower = url.lowercase()
        return lower.contains(".mp4") || lower.contains(".mpd") || lower.contains(".flv")
    }

    /**
     * 直链媒体文件下载（MP4/MPD/FLV）
     *
     * 与 HLS 分支的区别：
     * - 单个 HTTP 请求直接拿到完整文件，无需分片、合并与重试编排；
     * - 下载过程中按 contentLength 计算百分比进度；
     * - 下载完成后如配置了裁剪，则对文件做一次开头裁剪再保存。
     *
     * @param taskId 任务 ID
     * @param task 任务快照（URL、请求头、输出名、保存模式等）
     */
    private suspend fun downloadDirectFile(taskId: Long, task: com.catcatch.domain.model.DownloadTask) {
        val taskTag = "DownloadService"
        // 保存模式：1 = SAF（用户选择目录树），0 = DIRECT（物理路径）
        val useSaf = task.saveMode == 1
        val safUriString = if (useSaf) task.outputDir else null
        // 解析本任务实际生效的裁剪时长：任务单独指定优先，未指定时回退全局设置
        val trimStartSeconds = resolveTrimStartSeconds(task)

        // 确定输出文件路径：SAF 模式先落在应用专属目录，DIRECT 模式直接落在用户目录
        val outputFile = if (useSaf) {
            val transcodeDir = getExternalFilesDir("transcode")
            val dir = transcodeDir ?: File(cacheDir, "downloads")
            if (!dir.exists()) dir.mkdirs()
            // SAF 模式下最终文件落在用户选择的目录树，按设置尝试创建 .nomedia
            ensureNoMediaInSaf(Uri.parse(safUriString!!))
            File(dir, task.outputName)
        } else {
            val dir = File(task.outputDir)
            if (!dir.exists()) dir.mkdirs()
            // DIRECT 模式：按设置直接在物理下载目录创建 .nomedia
            ensureNoMediaMarker(dir)
            File(dir, task.outputName)
        }

        // 断点续传：已有非空文件且裁剪配置与当前一致时直接视为完成
        if (outputFile.exists() && outputFile.length() > 0) {
            // appliedTrim 为该文件已应用的裁剪秒数（-1 表示从未裁剪过）
            val appliedTrim = readTrimMarker(outputFile)
            // 判定能否复用：期望裁剪值与已应用值必须完全一致
            // 覆盖四种情况：①当前需裁剪且已裁同样时长 → 复用
            //            ②当前需裁剪但标记不同（含从未裁剪）→ 必须重下，避免漏裁或二次裁剪
            //            ③当前不需裁剪且文件从未裁剪 → 复用
            //            ④当前不需裁剪但文件已被裁剪过 → 必须重下，否则用户拿到的是被裁过的视频
            val expectedTrim = trimStartSeconds.coerceAtLeast(0)
            val effectiveApplied = if (appliedTrim > 0) appliedTrim else 0
            if (effectiveApplied != expectedTrim) {
                Log.i(taskTag, "[$taskId] 已有文件裁剪状态不匹配(已应用=$effectiveApplied, 期望=$expectedTrim)，重新下载")
                outputFile.delete()
                clearTrimMarker(outputFile)
            } else {
                Log.i(taskTag, "[$taskId] 直链文件已存在，跳过下载: ${outputFile.absolutePath}")
                // 文件可复用：SAF 模式需要把已有文件复制进用户目录，DIRECT 模式直接用原路径
                val savedPath = if (useSaf) {
                    copyAndCleanup(outputFile, task.outputName, safUriString!!, outputFile.parentFile!!)
                } else {
                    outputFile.absolutePath
                }
                repository.updateTaskStatus(
                    taskId, TaskStatus.COMPLETED,
                    progress = 1f, downloaded = 1, total = 1,
                    message = "下载完成", fileSize = outputFile.length(), savedPath = savedPath
                )
                return
            }
        }

        Log.i(taskTag, "[$taskId] 直链下载: ${task.url}")

        // 组装请求：复用任务保存的请求头（Referer / Cookie / User-Agent 等），很多站点缺一不可
        val requestBuilder = okhttp3.Request.Builder().url(task.url)
        task.headers.forEach { (key, value) -> requestBuilder.addHeader(key, value) }
        val response = okHttpClient.newCall(requestBuilder.build()).execute()

        // HTTP 状态非 2xx 视为失败，直接把状态码写回任务
        if (!response.isSuccessful) {
            repository.updateTaskStatus(taskId, TaskStatus.FAILED, message = "HTTP ${response.code}")
            return
        }

        // 响应体为空说明服务端未返回内容，无法继续写入
        val body = response.body ?: run {
            repository.updateTaskStatus(taskId, TaskStatus.FAILED, message = "响应体为空")
            return
        }

        // contentLength 可能为 -1（分块传输未声明长度），此时无法计算百分比进度
        val contentLength = body.contentLength()
        repository.updateTaskStatus(taskId, TaskStatus.DOWNLOADING, total = 1)

        // 流式读取并写入本地文件：8KB 缓冲区兼顾内存占用与写入效率
        body.byteStream().use { input ->
            java.io.FileOutputStream(outputFile).use { output ->
                val buffer = ByteArray(8192)
                var downloaded = 0L
                var bytesRead: Int
                while (input.read(buffer).also { bytesRead = it } != -1) {
                    output.write(buffer, 0, bytesRead)
                    downloaded += bytesRead
                    // 仅在服务端给出总长度时才更新进度，避免除零与无效百分比
                    if (contentLength > 0) {
                        val progress = downloaded.toFloat() / contentLength
                        repository.updateTaskStatus(taskId, TaskStatus.DOWNLOADING, progress = progress)
                    }
                }
            }
        }

        // 下载完成后按配置裁剪视频开头，再保存到目标目录
        val finalFile = applyDirectFileTrim(outputFile, task.outputName, trimStartSeconds)
        // SAF 模式：把最终文件写入用户选择的目录树并清理临时目录；DIRECT 模式直接返回路径
        val savedPath = if (useSaf) {
            copyAndCleanup(finalFile, task.outputName, safUriString!!, finalFile.parentFile!!)
        } else {
            finalFile.absolutePath
        }
        repository.updateTaskStatus(
            taskId, TaskStatus.COMPLETED,
            progress = 1f, downloaded = 1, total = 1,
            message = "下载完成", fileSize = finalFile.length(), savedPath = savedPath
        )
        Log.i(taskTag, "[$taskId] 直链下载完成: $savedPath")
    }

    /**
     * 解析任务实际生效的裁剪开头秒数
     * 优先级：任务单独指定值 > 全局设置
     *
     * @param task 待处理任务
     * @return 实际要裁掉的秒数（0 表示不裁剪）
     */
    private suspend fun resolveTrimStartSeconds(
        task: com.catcatch.domain.model.DownloadTask
    ): Int {
        // 任务单独指定了裁剪时长（含显式 0 表示本任务不裁剪），直接采用
        if (task.trimStartSeconds != com.catcatch.domain.model.TRIM_FOLLOW_GLOBAL) {
            return task.trimStartSeconds.coerceAtLeast(0)
        }
        // 未单独指定时回退到全局设置
        return settingsRepository.trimStartSeconds.first()
    }

    /**
     * 对直链下载的视频文件应用开头裁剪
     *
     * 裁剪成功时删除原始文件并返回裁剪结果；裁剪失败或无裁剪需求时返回原文件，保证内容不丢失。
     * 处理完成后会写入「裁剪标记」，使断点续传逻辑能识别该文件已应用过的裁剪时长。
     *
     * @param sourceFile 已下载完成的原始视频文件
     * @param outputName 任务输出文件名（用于构造裁剪临时文件名）
     * @param trimStartSeconds 裁掉开头的秒数（0 表示不裁剪）
     * @return 最终应保存的视频文件
     */
    private suspend fun applyDirectFileTrim(
        sourceFile: File,
        outputName: String,
        trimStartSeconds: Int
    ): File {
        // 无裁剪需求直接返回原文件
        if (trimStartSeconds <= 0) return sourceFile

        val taskTag = "DownloadService"
        // 裁剪输出必须保留原扩展名，否则 FFmpeg 无法从扩展名推断容器格式
        val ext = sourceFile.name.substringAfterLast('.', "")
        val suffix = if (ext.isNotEmpty()) ".$ext" else ".mp4"
        // 使用时间戳命名临时文件，避免并发任务或重复处理时相互覆盖
        val trimmedFile = File(sourceFile.parentFile, "trimmed_${System.currentTimeMillis()}$suffix")
        val result = ffmpegConverter.trimVideoHead(sourceFile, trimmedFile, trimStartSeconds)
        return if (result.isSuccess) {
            val out = result.getOrThrow()
            // 删除原始未裁剪文件，仅保留裁剪结果
            if (out != sourceFile && sourceFile.exists()) sourceFile.delete()
            Log.i(taskTag, "直链视频裁剪成功: ${out.name} (${out.length()} bytes)")
            // 重命名回原文件名，保证最终文件命名一致
            val renamed = File(sourceFile.parentFile, outputName)
            if (out.absolutePath != renamed.absolutePath) {
                if (renamed.exists()) renamed.delete()
                out.renameTo(renamed)
            }
            // 记录本次已应用的裁剪时长，防止后续重试对同一文件重复裁剪
            writeTrimMarker(renamed, trimStartSeconds)
            renamed
        } else {
            // 裁剪失败时保留原始文件，用户至少能拿到完整视频，而不是什么都没有
            Log.w(taskTag, "直链视频裁剪失败，保留原文件: ${result.exceptionOrNull()?.message}")
            if (trimmedFile.exists()) trimmedFile.delete()
            sourceFile
        }
    }

    /**
     * 对已下载完成的任务执行二次裁剪（裁去开头、或截取任意时间区间）
     *
     * 属于「已完成任务的再编辑」能力：源文件已在本地，不需要重新下载，
     * 只需对文件做一次区间裁剪并用结果替换原文件。
     *
     * @param taskId 目标任务 ID
     * @param startSeconds 保留区间的起始秒数（0 表示从视频开头保留）
     * @param endSeconds 保留区间的结束秒数（0 表示保留到视频结尾）
     */
    private suspend fun trimCompletedTask(taskId: Long, startSeconds: Int, endSeconds: Int) {
        val taskTag = "DownloadService"
        // 起止参数均无效时直接结束，避免无意义的文件读写
        if (startSeconds <= 0 && endSeconds <= 0) {
            Log.w(taskTag, "[$taskId] 裁剪参数无效，跳过")
            return
        }
        // 结束时间必须大于开始时间，否则区间为空或倒序，FFmpeg 会直接失败
        if (endSeconds > 0 && endSeconds <= startSeconds) {
            Log.w(taskTag, "[$taskId] 结束时间必须大于开始时间，跳过")
            return
        }
        rewriteCompletedVideo(
            taskId = taskId,
            startSeconds = startSeconds,
            endSeconds = endSeconds,
            pendingMessage = "裁剪中...",
            workDirName = "retrim",
            operationLabel = "裁剪",
            successMessage = if (endSeconds > 0) {
                "裁剪完成（保留 $startSeconds-$endSeconds 秒）"
            } else {
                "裁剪完成（裁掉开头 $startSeconds 秒）"
            },
            transform = { source, output ->
                ffmpegConverter.trimVideoRange(source, output, startSeconds, endSeconds)
            }
        )
    }

    /**
     * 对已下载完成的任务执行区间剪辑：删除指定区间，并把前后剩余内容拼接为一个完整视频
     * 例如删除 50s-100s，则最终视频 = [0s, 50s) + [100s, 结尾)
     *
     * @param taskId 目标任务 ID
     * @param cutStartSeconds 要删除区间的起始秒数（0 表示从视频开头算起）
     * @param cutEndSeconds 要删除区间的结束秒数（0 表示一直删到视频结尾）
     */
    private suspend fun cutOutCompletedTask(taskId: Long, cutStartSeconds: Int, cutEndSeconds: Int) {
        val taskTag = "DownloadService"
        // 剪辑必须给出有效区间：起始不能为负，结束必须为正
        if (cutStartSeconds < 0 || cutEndSeconds <= 0) {
            Log.w(taskTag, "[$taskId] 剪辑区间无效，跳过")
            return
        }
        // 结束时间需大于开始时间，否则没有内容可删
        if (cutEndSeconds <= cutStartSeconds) {
            Log.w(taskTag, "[$taskId] 结束时间必须大于开始时间，跳过")
            return
        }
        rewriteCompletedVideo(
            taskId = taskId,
            // 剪辑后剩余内容是拼接结果，不再对应原视频的连续区间，因此不写入裁剪标记
            startSeconds = 0,
            endSeconds = 0,
            pendingMessage = "剪辑中...",
            workDirName = "recut",
            operationLabel = "剪辑",
            successMessage = "剪辑完成（已删除 $cutStartSeconds-$cutEndSeconds 秒）",
            transform = { source, output ->
                ffmpegConverter.cutOutVideoRange(source, output, cutStartSeconds, cutEndSeconds)
            }
        )
    }

    /**
     * 已完成任务视频改写的通用流程（裁剪与区间剪辑共用）
     *
     * 流程：定位原文件 → 用调用方提供的 transform 生成新文件 → 用新文件替换原文件 → 更新任务记录。
     * 全程先写临时文件再替换，处理失败时原文件保持不变，避免损坏用户已有视频。
     *
     * 该设计把「裁剪」与「剪辑」的差异全部收敛到 transform 参数：
     * 通用流程只负责文件定位、临时文件管理、原子替换与数据库更新，
     * 因此新增处理类型时无需重复实现易出错的文件替换逻辑。
     *
     * @param taskId 目标任务 ID
     * @param startSeconds 写入任务记录的裁剪区间起始秒数（剪辑模式下传 0，表示不做裁剪标记）
     * @param endSeconds 写入任务记录的裁剪区间结束秒数（剪辑模式下传 0，表示不做裁剪标记）
     * @param pendingMessage 处理过程中的状态提示文案
     * @param workDirName 临时工作子目录名，用于区分不同类型的处理
     * @param operationLabel 操作名称，用于拼接失败提示文案
     * @param successMessage 处理成功后的状态提示文案
     * @param transform 具体的视频改写函数：入参为源文件与输出文件，返回改写结果
     */
    private suspend fun rewriteCompletedVideo(
        taskId: Long,
        startSeconds: Int,
        endSeconds: Int,
        pendingMessage: String,
        workDirName: String,
        operationLabel: String,
        successMessage: String,
        transform: suspend (File, File) -> Result<File>
    ) {
        val taskTag = "DownloadService"

        // 重新读取任务快照：二次处理可能发生在任务完成后一段时间，需要拿到最新的保存路径与模式
        val task = repository.getTaskById(taskId)
        if (task == null) {
            Log.w(taskTag, "[$taskId] 任务不存在，跳过$operationLabel")
            return
        }
        // 只允许对「已完成」的任务做二次处理：未完成的任务还没有可用的成品文件
        if (task.status != TaskStatus.COMPLETED) {
            Log.w(taskTag, "[$taskId] 任务未完成，跳过$operationLabel")
            return
        }

        // 标记任务进入处理中，便于列表展示进度提示
        repository.updateTaskStatus(taskId, TaskStatus.TRANSCODING, message = pendingMessage)
        showNotification(task.outputName, pendingMessage)

        try {
            val useSaf = task.saveMode == 1
            // 临时工作目录：存放从 SAF 读出的源文件与处理输出，处理完统一清理
            val workDir = File(cacheDir, workDirName).apply {
                if (!exists()) mkdirs()
            }
            // 本次处理的时间戳：用于给临时文件命名，避免同一任务重复处理时互相覆盖
            val stamp = System.currentTimeMillis()

            // ---------- 第一步：定位并准备可读的源文件 ----------
            // 说明：FFmpeg 只接受真实文件路径，无法直接读取 content URI，
            // 因此 SAF 模式下必须先把文档内容复制成临时文件
            val sourceFile: File
            var safSourceDoc: DocumentFile? = null
            if (useSaf) {
                // SAF 模式：先通过 content URI 把原文件复制到本地临时文件，再交给 FFmpeg 处理
                // 优先使用任务记录的 savedPath（精确指向该文件），失效时按目录树 + 文件名兜底查找
                val docUri = task.savedPath.takeIf { it.startsWith("content://") }?.let { Uri.parse(it) }
                val doc = docUri?.let { DocumentFile.fromSingleUri(this, it) }
                    ?: findSafDocument(task.outputDir, task.outputName)
                if (doc == null || !doc.exists()) {
                    Log.e(taskTag, "[$taskId] 未找到 SAF 源文件，无法$operationLabel")
                    repository.updateTaskStatus(taskId, TaskStatus.COMPLETED, message = "${operationLabel}失败: 源文件不存在")
                    return
                }
                safSourceDoc = doc
                // 沿用原文档的扩展名，保证 FFmpeg 能正确推断容器格式
                val ext = doc.name?.substringAfterLast('.', "")?.takeIf { it.isNotEmpty() } ?: "mp4"
                val localSource = File(workDir, "source_$stamp.$ext")
                // 256KB 缓冲区：大文件复制时能显著减少 IO 调用次数
                contentResolver.openInputStream(doc.uri)?.use { input ->
                    localSource.outputStream().use { output -> input.copyTo(output, bufferSize = 256 * 1024) }
                } ?: throw Exception("无法读取 SAF 源文件")
                sourceFile = localSource
            } else {
                // DIRECT 模式：优先使用任务记录的实际路径，其次按目录 + 文件名拼接
                val saved = task.savedPath.takeIf { it.startsWith("/") }?.let { File(it) }
                val candidate = saved?.takeIf { it.exists() }
                    ?: File(task.outputDir, task.displayName).takeIf { it.exists() }
                if (candidate == null) {
                    Log.e(taskTag, "[$taskId] 未找到本地源文件，无法$operationLabel")
                    repository.updateTaskStatus(taskId, TaskStatus.COMPLETED, message = "${operationLabel}失败: 源文件不存在")
                    return
                }
                sourceFile = candidate
            }

            // ---------- 第二步：执行具体的视频改写 ----------
            val ext = sourceFile.name.substringAfterLast('.', "").takeIf { it.isNotEmpty() } ?: "mp4"
            // 处理结果先落到临时工作目录，成功后再搬运到目标位置
            val processedFile = File(workDir, "processed_$stamp.$ext")
            val processResult = transform(sourceFile, processedFile)
            if (processResult.isFailure) {
                // 失败时保持任务为「已完成」：原视频仍完好可用，只把失败原因写进提示
                val error = processResult.exceptionOrNull()?.message ?: "未知错误"
                Log.e(taskTag, "[$taskId] $operationLabel 失败: $error")
                repository.updateTaskStatus(taskId, TaskStatus.COMPLETED, message = "${operationLabel}失败: $error")
                // 清理临时文件，原文件保持不变
                processedFile.delete()
                if (useSaf) sourceFile.delete()
                return
            }
            val output = processResult.getOrThrow()
            // 无需改写时 FFmpeg 会直接返回源文件，此时无需替换
            if (output.absolutePath == sourceFile.absolutePath) {
                Log.i(taskTag, "[$taskId] 处理区间覆盖全片，文件无需替换")
                repository.updateTaskStatus(taskId, TaskStatus.COMPLETED, message = "${operationLabel}完成")
                return
            }

            // ---------- 第三步：用处理结果替换原文件 ----------
            // 先记录新文件的体积与元信息，用于后续写库与替换校验
            val newSize = output.length()
            val newInfo = ffmpegConverter.extractVideoInfo(output)
            // 时长解析失败时传 null 保留原有值，避免把已知时长误置为 0
            val newDuration = if (newInfo.durationUs > 0) newInfo.durationUs / 1_000_000.0 else null
            val newResolution = newInfo.resolution.ifEmpty { null }
            val savedPath = if (useSaf) {
                // SAF 模式：写入同目录下的新文档，成功后删除旧文档，保证失败时旧文件仍在
                val dir = DocumentFile.fromTreeUri(this, Uri.parse(task.outputDir))
                    ?: throw Exception("SAF 目录不可用")
                val finalName = "${task.outputName}.$ext"
                // 先以临时名创建，写入成功后再重命名，避免中途失败留下半截文件
                val tempDoc = dir.createFile(mimeTypeOf(ext), "trim_$stamp.$ext")
                    ?: throw Exception("无法在 SAF 目录创建文件")
                contentResolver.openOutputStream(tempDoc.uri)?.use { out ->
                    output.inputStream().use { input -> input.copyTo(out, bufferSize = 256 * 1024) }
                } ?: throw Exception("无法写入 SAF 文件")
                // 删除旧文档，再把临时文档重命名为正式文件名
                val oldDeleted = runCatching { safSourceDoc?.delete() == true }.getOrDefault(false)
                // renameTo 成功时文件已就地更名，URI 不变，仍指向同一文档
                var renamed = runCatching { tempDoc.renameTo(finalName) }.getOrDefault(false)
                if (!renamed && !oldDeleted) {
                    // 首次重命名失败且旧文档确实未被删除（同名冲突），删除后重试一次
                    runCatching { safSourceDoc?.delete() }
                    renamed = runCatching { tempDoc.renameTo(finalName) }.getOrDefault(false)
                }
                if (!renamed) {
                    // 重命名仍失败时不做强制失败：文件内容已正确写入，只是名字带临时前缀
                    Log.w(taskTag, "[$taskId] SAF 文件重命名失败，保留临时文件名: ${tempDoc.name}")
                }
                tempDoc.uri.toString()
            } else {
                // DIRECT 模式：裁剪输出位于应用缓存目录（内部存储），与下载目录可能跨分区，
                // 直接 renameTo 会失败，因此先把结果写到「同目录临时文件」，再原子替换原文件
                // 目标文件沿用源文件的实际路径，避免任务记录路径与目录不一致时写错位置
                val target = sourceFile
                val tempTarget = File(target.parentFile, "${target.name}.trimtmp")
                val backupTarget = File(target.parentFile, "${target.name}.trimbak")
                // 清理可能残留的同名临时文件，防止旧数据干扰大小校验
                tempTarget.delete()
                output.inputStream().use { input ->
                    tempTarget.outputStream().use { out -> input.copyTo(out, bufferSize = 256 * 1024) }
                }
                // 校验临时文件大小，写入不完整时立即中止，原文件不受影响
                if (tempTarget.length() < newSize) {
                    tempTarget.delete()
                    throw Exception("写入目标文件失败，大小校验不通过")
                }
                // 先把原文件改名为备份，再把临时文件改名为正式文件，任一步失败都能回滚
                backupTarget.delete()
                val backedUp = target.renameTo(backupTarget)
                if (!backedUp) {
                    // 原文件无法改名（可能被占用），退化为直接覆盖写入
                    Log.w(taskTag, "[$taskId] 原文件备份失败，改为直接覆盖: ${target.name}")
                    output.inputStream().use { input ->
                        target.outputStream().use { out -> input.copyTo(out, bufferSize = 256 * 1024) }
                    }
                    tempTarget.delete()
                    if (target.length() < newSize) throw Exception("覆盖写入目标文件失败")
                    target.absolutePath
                } else if (tempTarget.renameTo(target)) {
                    // 替换成功，删除备份的原文件
                    backupTarget.delete()
                    target.absolutePath
                } else {
                    // 替换失败：恢复原文件，并抛出异常让任务保留原状态
                    backupTarget.renameTo(target)
                    tempTarget.delete()
                    throw Exception("替换原文件失败")
                }
            }

            // 清理临时源文件与处理输出（DIRECT 模式下若已重命名则文件已不在临时目录）
            if (useSaf) sourceFile.delete()
            if (output.exists() && output.parentFile == workDir) output.delete()

            // 二次处理会改变文件内容：DIRECT 模式下清除旧的裁剪标记，重试下载时应重新获取原始视频
            if (!useSaf) clearTrimMarker(File(savedPath))

            // 更新任务记录：保存路径、文件大小、时长、分辨率与本次裁剪配置
            // 剪辑模式传入 0/0，表示该文件不再对应原始视频的连续区间，列表不再展示裁剪标签
            repository.updateTaskTrimResult(
                taskId = taskId,
                savedPath = savedPath,
                fileSize = newSize,
                trimStartSeconds = startSeconds,
                trimEndSeconds = endSeconds
            )
            repository.updateTaskStatus(
                taskId, TaskStatus.COMPLETED,
                progress = 1f,
                message = successMessage,
                fileSize = newSize,
                duration = newDuration,
                resolution = newResolution,
                savedPath = savedPath
            )
            Log.i(taskTag, "[$taskId] $operationLabel 完成: $savedPath ($newSize bytes)")
            // 完成后发送系统通知，便于用户切到后台时也能感知结果
            NotificationUtil.showDownloadComplete(this, task.outputName, savedPath)
        } catch (e: CancellationException) {
            // 取消异常原样抛出，避免被通用异常分支误判为「处理失败」而写入错误提示
            throw e
        } catch (e: Exception) {
            // 兜底异常：把失败原因写进提示文案，状态回到「已完成」因为原文件仍然可用
            Log.e(taskTag, "[$taskId] $operationLabel 异常", e)
            repository.updateTaskStatus(taskId, TaskStatus.COMPLETED, message = "${operationLabel}失败: ${e.message}")
        }
    }

    /**
     * 按用户设置确保物理下载目录中存在 .nomedia 文件
     *
     * 创建后该目录下的视频不会被系统相册 / 媒体库扫描收录，适合「下载目录不想被相册看到」的场景。
     * 仅在设置项开启时执行，任何失败都只记录日志，不影响下载流程。
     * 具体文件操作委托给 NoMediaHelper，与设置页开关保持完全一致的行为。
     *
     * @param dir 下载目录（物理路径）
     */
    private suspend fun ensureNoMediaMarker(dir: File) {
        // 读取用户设置：未开启时直接返回，避免无谓的文件操作
        if (!settingsRepository.createNoMedia.first()) return
        // 交给统一工具类处理，内部会校验目录是否存在并返回失败原因
        val result = NoMediaHelper.apply(this, null, dir.absolutePath, true)
        // 只记录日志：标记文件创建失败不应阻断视频下载
        if (result.success) {
            Log.i(TAG, "已在下载目录创建 .nomedia: ${dir.absolutePath}")
        } else {
            Log.w(TAG, "创建 .nomedia 失败: ${result.message}")
        }
    }

    /**
     * 按用户设置确保 SAF 目录树中存在 .nomedia 文件
     *
     * SAF 模式下无法用 File API 直接写文件，需要通过 DocumentsContract 创建；
     * 具体实现委托给 NoMediaHelper，其中包含文件名规范化校验与改名兜底。
     *
     * @param treeUri 用户授权的目录树 URI
     */
    private suspend fun ensureNoMediaInSaf(treeUri: Uri) {
        // 读取用户设置：未开启时直接返回
        if (!settingsRepository.createNoMedia.first()) return
        // 交给统一工具类处理，内部会校验最终落盘的文件名确实为 .nomedia
        val result = NoMediaHelper.apply(this, treeUri.toString(), null, true)
        if (result.success) {
            Log.i(TAG, "已在 SAF 目录创建 .nomedia: $treeUri")
        } else {
            Log.w(TAG, "在 SAF 目录创建 .nomedia 失败: ${result.message}")
        }
    }

    /**
     * 根据文件扩展名推断 MIME 类型
     *
     * SAF 的 createFile 必须显式指定 MIME 类型，系统据此决定文件图标与默认打开方式；
     * 未知扩展名统一退化为 application/octet-stream。
     *
     * @param extension 文件扩展名（不含点）
     * @return 对应的 MIME 类型字符串
     */
    private fun mimeTypeOf(extension: String): String = when (extension.lowercase()) {
        "mp4" -> "video/mp4"
        "ts" -> "video/mp2t"
        "mkv" -> "video/x-matroska"
        "webm" -> "video/webm"
        "flv" -> "video/x-flv"
        "mov" -> "video/quicktime"
        else -> "application/octet-stream"
    }

    /**
     * 在 SAF 目录树中按文件名查找文档
     *
     * 用于任务记录中的 content URI 失效时的兜底：例如用户用其他工具移动/重命名过文件，
     * 记录的单文件 URI 已不可用，但文件仍在授权的目录树内。
     *
     * @param outputDir SAF 树 URI 字符串
     * @param outputName 任务输出文件名（不含扩展名）
     * @return 命中的文档；未找到时返回 null
     */
    private fun findSafDocument(outputDir: String, outputName: String): DocumentFile? {
        // 非 content:// 开头说明不是 SAF 树，无需查找
        if (!outputDir.startsWith("content://")) return null
        return runCatching {
            val dir = DocumentFile.fromTreeUri(this, Uri.parse(outputDir)) ?: return@runCatching null
            // 扩展名可能有多种，逐个尝试匹配
            val candidates = listOf("mp4", "ts", "mkv", "webm", "flv", "mov")
            for (ext in candidates) {
                val doc = dir.findFile("$outputName.$ext")
                if (doc != null && doc.exists()) return@runCatching doc
            }
            // 前缀匹配兜底（文件名可能被系统追加了序号）
            dir.listFiles().firstOrNull { it.isFile && it.name?.startsWith(outputName) == true }
        }.getOrNull()
    }

    /**
     * 获取裁剪标记文件路径
     *
     * 标记存放在应用私有缓存目录（以视频绝对路径的哈希为文件名），避免污染用户下载目录，
     * 同时避免文件名中的特殊字符带来的路径问题。
     *
     * @param videoFile 视频文件
     * @return 标记文件
     */
    private fun trimMarkerFile(videoFile: File): File {
        // 使用 SHA-256 摘要作为键，保证不同文件不会互相覆盖
        val key = java.security.MessageDigest.getInstance("SHA-256")
            .digest(videoFile.absolutePath.toByteArray())
            .joinToString("") { "%02x".format(it) }
        val dir = File(cacheDir, "trim_markers")
        if (!dir.exists()) dir.mkdirs()
        return File(dir, "$key.txt")
    }

    /**
     * 读取视频文件已应用的裁剪时长
     *
     * @param videoFile 视频文件
     * @return 已应用的裁剪秒数；无标记时返回 -1（表示尚未裁剪过）
     */
    private fun readTrimMarker(videoFile: File): Int {
        val marker = trimMarkerFile(videoFile)
        if (!marker.exists()) return -1
        // 内容被破坏或格式异常时同样按「未裁剪」处理，避免误判导致重复下载
        return runCatching { marker.readText().trim().toInt() }.getOrDefault(-1)
    }

    /**
     * 写入裁剪标记，记录视频文件已应用的裁剪时长
     *
     * 该标记只作为「是否需要重新下载」的判断依据，写入失败不影响视频本身，
     * 因此内部捕获异常，不让标记问题影响主流程。
     *
     * @param videoFile 视频文件
     * @param trimStartSeconds 已应用的裁剪秒数
     */
    private fun writeTrimMarker(videoFile: File, trimStartSeconds: Int) {
        runCatching { trimMarkerFile(videoFile).writeText(trimStartSeconds.toString()) }
    }

    /**
     * 清除视频文件的裁剪标记
     *
     * 文件内容被重新改写（二次裁剪/剪辑）后必须清除旧标记，
     * 否则下次重试下载时会把「已被改写的文件」误认为「已裁剪过的原始文件」。
     *
     * @param videoFile 视频文件
     */
    private fun clearTrimMarker(videoFile: File) {
        runCatching { trimMarkerFile(videoFile).delete() }
    }

    /**
     * 后台转码 + 保存
     *
     * 运行在独立协程中（transcodeJobs），与下载槽位解耦：
     * 分片合并完成后立即释放下载槽位，转码在后台继续，从而让排队任务尽快开始下载。
     *
     * @param taskId 任务 ID
     * @param outputName 输出文件名
     * @param mergedFile 合并后的 TS 源文件（转码完成后会被删除）
     * @param downloadDir 分片/中间文件所在目录
     * @param useSaf 是否 SAF 保存模式
     * @param safUriString SAF 目录树 URI（useSaf 为 true 时非空）
     * @param transcodeMode 转码后端模式（0 自动 / 1 系统原生 / 2 FFmpeg-kit / 3 手写 muxer）
     * @param mergedSize 合并文件的体积，用于兜底展示
     * @param videoInfo 合并阶段提取的视频信息，用于转码失败时兜底展示
     * @param isPartial 是否为部分分片下载（用于完成文案）
     * @param totalSegments 分片总数
     * @param downloadedSegments 实际下载成功分片数
     * @param trimStartSeconds 裁掉视频开头的秒数（0 表示不裁剪）
     */
    private suspend fun transcodeAndSave(
        taskId: Long,
        outputName: String,
        mergedFile: File,
        downloadDir: File,
        useSaf: Boolean,
        safUriString: String?,
        transcodeMode: Int = 0,
        mergedSize: Long = 0,
        videoInfo: FFmpegConverter.VideoInfo = FFmpegConverter.VideoInfo(),
        isPartial: Boolean = false,
        totalSegments: Int = 0,
        downloadedSegments: Int = 0,
        trimStartSeconds: Int = 0
    ) {
        try {
            // 状态切到「转码中」，让 UI 明确区分「下载完成」与「成品可用」
            repository.updateTaskStatus(taskId, TaskStatus.TRANSCODING, message = "转码中...")
            showNotification(outputName, "转码中...")

            val mp4File = File(downloadDir, "$outputName.mp4")
            // externalDir 供手写 muxer 路径存放临时文件，避免占用内部存储
            val externalDir = getExternalFilesDir("transcode")
            // 传入裁剪秒数，转码时跳过视频开头指定时长
            val convertResult = ffmpegConverter.convertTsToMp4(mergedFile, mp4File, externalDir, transcodeMode, trimStartSeconds)

            if (convertResult.isSuccess) {
                // 在 SAF 复制前先提取信息（copyAndCleanup 会删除源文件）
                val mp4VideoInfo = ffmpegConverter.extractVideoInfo(mp4File)
                val mp4Size = mp4File.length()
                // 转码后的分辨率优先使用 MP4 实测值，解析失败时回退到合并阶段的 TS 信息
                val finalResolution = mp4VideoInfo.resolution.ifEmpty { videoInfo.resolution }
                // TS 源文件已完成使命，删除以释放空间
                mergedFile.delete()
                val savedPath = if (useSaf) {
                    // SAF 模式：复制进用户目录并清理整个任务临时目录
                    copyAndCleanup(mp4File, outputName, safUriString!!, downloadDir)
                } else {
                    mp4File.absolutePath
                }
                val completeMsg = if (isPartial) {
                    "已完成（${downloadedSegments}/${totalSegments}个分片，已转码）"
                } else {
                    "转码完成"
                }
                repository.updateTaskStatus(
                    taskId, TaskStatus.COMPLETED,
                    progress = 1f, message = completeMsg,
                    downloaded = downloadedSegments, total = totalSegments,
                    resolution = finalResolution, fileSize = mp4Size,
                    savedPath = savedPath
                )
                NotificationUtil.showDownloadComplete(this, outputName, savedPath)
            } else {
                val error = convertResult.exceptionOrNull()?.message ?: "转码未知错误"
                Log.e(TAG, "[$taskId] 转码失败: $error")
                // 转码失败时降级保存 TS：虽然容器兼容性差一些，但视频内容完整可播放，
                // 比直接丢弃用户的下载成果更友好；同时任务标记为 FAILED 提示「已降级」
                if (useSaf) {
                    val savedPath = copyAndCleanup(mergedFile, outputName, safUriString!!, downloadDir)
                    repository.updateTaskStatus(taskId, TaskStatus.FAILED, message = "转码失败: $error",
                        resolution = videoInfo.resolution, fileSize = mergedSize,
                        savedPath = savedPath)
                    NotificationUtil.showDownloadComplete(this, outputName, savedPath)
                } else {
                    repository.updateTaskStatus(taskId, TaskStatus.FAILED, message = "转码失败: $error",
                        resolution = videoInfo.resolution, fileSize = mergedSize,
                        savedPath = mergedFile.absolutePath)
                    NotificationUtil.showDownloadComplete(this, outputName, mergedFile.absolutePath)
                }
            }
        } catch (e: CancellationException) {
            // 用户主动取消转码时原样抛出，让 transcodeJobs 的清理逻辑正常执行
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "[$taskId] 转码异常", e)
            repository.updateTaskStatus(taskId, TaskStatus.FAILED, message = "转码异常: ${e.message}")
        }
    }

    /**
     * 复制文件到 SAF 目录并清理临时目录
     *
     * 说明：SAF 目录写入成功后才删除源文件与临时目录，保证「复制失败不丢文件」；
     * 失败时抛出异常，由上层 catch 统一处理，不做静默回退。
     *
     * @param sourceFile 待复制的源文件
     * @param outputName 目标文件名（不含扩展名）
     * @param safUriString SAF 目录树 URI 字符串
     * @param downloadDir 任务临时目录（复制成功后整体删除）
     * @return 目标文档的 content URI 字符串
     */
    private fun copyAndCleanup(sourceFile: File, outputName: String, safUriString: String, downloadDir: File): String {
        val safUri = Uri.parse(safUriString)
        val result = copyFileToSaf(sourceFile, outputName, safUri)
        // 复制成功后清理源文件与整个任务临时目录
        sourceFile.delete()
        downloadDir.deleteRecursively()
        return result.uri.toString()
    }

    /**
     * 按序号顺序合并所有分片为单个 TS 文件
     *
     * HLS 的 TS 分片本质是连续的传输流片段，直接按顺序字节拼接即可得到可播放的完整流，
     * 不需要重新封装；缺失的分片会被自动跳过，从而支持「部分下载」容错。
     *
     * @param downloadDir 分片所在目录
     * @param segmentCount 分片总数
     * @param outputFile 合并输出文件
     */
    private fun mergeSegments(downloadDir: File, segmentCount: Int, outputFile: File) {
        outputFile.outputStream().use { output ->
            for (i in 0 until segmentCount) {
                val segmentFile = segmentFile(downloadDir, i)
                // 仅拼接实际存在的分片，缺失分片跳过（由上层记录部分下载状态）
                if (segmentFile.exists()) {
                    segmentFile.inputStream().use { input ->
                        // 256KB 缓冲区：合并大文件时减少系统调用次数
                        input.copyTo(output, bufferSize = 256 * 1024)
                    }
                }
            }
        }
    }

    /**
     * 获取指定序号的分片文件
     *
     * 统一命名规则便于「断点续传」直接按序号探测文件是否已存在。
     *
     * @param downloadDir 分片所在目录
     * @param ordinal 分片序号（从 0 开始）
     * @return 分片文件对象
     */
    private fun segmentFile(downloadDir: File, ordinal: Int): File {
        return File(downloadDir, "segment_$ordinal.ts")
    }

    /**
     * 批量重试的结果
     *
     * @property remaining 本轮结束后仍然失败的分片（保留原始序号，便于后续按序号重试）
     * @property has401 本轮是否出现过 HTTP 401（用于触发 M3U8 刷新获取新鉴权）
     */
    private data class RetryResult(
        val remaining: List<IndexedValue<Segment>>,
        val has401: Boolean
    )

    /**
     * 重试一批失败分片（单次尝试）
     *
     * 与首轮下载的区别：这里每个分片只尝试一次（首轮已经用过 downloadWithRetry 做指数退避），
     * 真正的「多轮」由上层循环控制，这样能更及时地检测到 401 鉴权过期。
     * 一旦检测到 401 就立即停止本轮剩余分片：相同的过期 token 必然同样失败，继续尝试只是浪费请求。
     *
     * @param failed 待重试的失败分片列表（带原始序号）
     * @param segments 当前使用的分片列表（可能是刷新鉴权后的新列表）
     * @param downloadDir 分片所在目录
     * @param headers 请求头
     * @param completedCount 成功分片计数器（成功时自增）
     * @return 本轮重试结果
     */
    private suspend fun retryFailedSegments(
        failed: List<IndexedValue<Segment>>,
        segments: List<Segment>,
        downloadDir: File,
        headers: Map<String, String>,
        completedCount: AtomicInteger
    ): RetryResult {
        var has401 = false
        val remaining = mutableListOf<IndexedValue<Segment>>()
        for ((ordinal, _) in failed) {
            // 已经检测到 401，剩余分片不再尝试（同样的过期 token 必然失败）
            if (has401) {
                remaining.add(IndexedValue(ordinal, segments[ordinal]))
                continue
            }
            val segment = segments[ordinal]
            val file = segmentFile(downloadDir, ordinal)
            // 批量重试阶段用单次下载（首轮已用 downloadWithRetry 重试过了）
            val result = segmentDownloader.download(segment, file, headers)
            if (result.isSuccess) {
                completedCount.incrementAndGet()
            } else {
                remaining.add(IndexedValue(ordinal, segment))
                // 通过异常中的 httpCode 精确识别鉴权过期，而不是靠 URL 字符串猜测
                val ex = result.exceptionOrNull()
                if (ex is DownloadException && ex.httpCode == 401) {
                    has401 = true
                    Log.w(TAG, "[$ordinal] 检测到 401，跳过剩余 ${failed.size - failed.indexOfFirst { it.index == ordinal } - 1} 个分片")
                }
            }
        }
        return RetryResult(remaining, has401)
    }

    /**
     * 重新解析 M3U8 获取新的分片 URL（含新鉴权 token）
     *
     * 部分站点的分片链接带有时效签名（如 exp= / token=），过期后需要重新请求播放列表
     * 才能拿到新签名；这里复用 repository 的解析逻辑，保证与首轮解析行为一致。
     *
     * @param url 原始 M3U8 地址
     * @param headers 请求头
     * @return 新的分片列表；刷新失败返回 null
     */
    private suspend fun refreshSegmentsFromM3U8(
        url: String,
        headers: Map<String, String>
    ): List<Segment>? {
        return try {
            val result = repository.parseM3U8(url, headers)
            result.getOrNull()?.segments
        } catch (e: Exception) {
            Log.e(TAG, "刷新 M3U8 失败: ${e.message}")
            null
        }
    }

    /**
     * SAF 文件复制结果
     *
     * @property displayName 系统实际使用的文件名（可能因同名冲突被追加序号）
     * @property uri 新创建文档的 content URI
     */
    private data class SafCopyResult(val displayName: String, val uri: Uri)

    /**
     * 把本地文件复制到 SAF 目录树中
     *
     * @param sourceFile 本地源文件
     * @param outputName 目标文件名（不含扩展名）
     * @param safUri 用户授权的目录树 URI
     * @return 复制结果（实际文件名 + 文档 URI）
     */
    private fun copyFileToSaf(sourceFile: File, outputName: String, safUri: Uri): SafCopyResult {
        // 目录树 URI 不可用时直接抛出异常，让上层把任务标记为失败而不是静默丢弃
        val dir = DocumentFile.fromTreeUri(this, safUri) ?: throw Exception("SAF 目录不可用")

        // 沿用源文件扩展名，保证 SAF 中创建的文件类型与内容一致
        val extension = sourceFile.extension
        val fileNameWithExt = "$outputName.$extension"
        val mimeType = when (extension) {
            "mp4" -> "video/mp4"
            "ts" -> "video/mp2t"
            else -> "application/octet-stream"
        }

        // 创建目标文档：同名冲突时系统会自动追加序号，因此以返回的 DocumentFile 为准
        val targetFile = dir.createFile(mimeType, fileNameWithExt) ?: throw Exception("无法创建 SAF 文件")

        // 流式写入目标文档，256KB 缓冲区兼顾速度与内存
        contentResolver.openOutputStream(targetFile.uri)?.use { output ->
            sourceFile.inputStream().use { input ->
                input.copyTo(output, bufferSize = 256 * 1024)
            }
        } ?: throw Exception("无法打开 SAF 输出流")

        // 返回实际保存的文件名（带后缀）
        return SafCopyResult(fileNameWithExt, targetFile.uri)
    }

    /**
     * 更新前台通知内容
     *
     * 前台服务必须始终保持一条通知，否则系统会判定服务异常；
     * 这里用「当前正在下载/转码的任务数」作为通知文案，让用户随时了解后台状态。
     *
     * @param fileName 当前处理中的文件名
     * @param message 状态描述文案
     */
    private fun showNotification(fileName: String, message: String) {
        val notification = NotificationUtil.createForegroundNotification(this, fileName, message)
        startForeground(FOREGROUND_NOTIFICATION_ID, notification)
    }

    /**
     * 构造初始前台通知
     *
     * onStartCommand 阶段还没确定具体任务，用通用文案占位，
     * 保证服务一启动就满足「前台服务必须有通知」的系统约束。
     *
     * @return 初始状态的前台通知
     */
    private fun createForegroundNotification() = NotificationUtil.createForegroundNotification(
        // 标题使用应用名资源，与桌面名称、其他通知保持一致
        this, getString(R.string.app_name), "准备下载..."
    )
}