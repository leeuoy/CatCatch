package com.catcatch.data.repository

import com.catcatch.data.local.TaskDao
import com.catcatch.data.local.TaskEntity
import com.catcatch.data.remote.M3U8Parser
import com.catcatch.domain.model.DownloadTask
import com.catcatch.domain.model.M3U8Data
import com.catcatch.domain.model.TaskStatus
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import org.json.JSONObject

/**
 * 下载仓库（Repository）
 *
 * 作为数据层与业务层之间的桥梁，职责有三：
 * 1. 屏蔽 Room 实体（TaskEntity）与领域模型（DownloadTask）之间的差异，
 *    统一在边界处完成 headers 的 JSON 编解码与类型转换；
 * 2. 把「多个 DAO 调用组合成一个业务动作」（例如重置卡住的任务需要按状态遍历）；
 * 3. 向 ViewModel 与 Service 暴露语义清晰的方法，避免上层直接依赖 SQL 细节。
 *
 * @param taskDao 下载任务的数据访问对象
 * @param m3u8Parser M3U8 播放列表解析器，解析动作也经由仓库暴露
 */
class DownloadRepository(
    private val taskDao: TaskDao,
    private val m3u8Parser: M3U8Parser
) {

    /**
     * 获取所有任务（Flow）
     * 把数据库实体流映射为领域模型流，界面订阅后即可随数据变化自动刷新
     * @return 按创建时间倒序的任务列表流
     */
    fun getAllTasks(): Flow<List<DownloadTask>> {
        return taskDao.getAllTasks().map { entities ->
            // 逐条完成 Entity -> Domain 转换
            entities.map { it.toDomain() }
        }
    }

    /**
     * 根据 ID 获取单个任务
     * @param id 任务主键
     * @return 领域模型任务，不存在时返回 null
     */
    suspend fun getTaskById(id: Long): DownloadTask? {
        return taskDao.getTaskById(id)?.toDomain()
    }

    /**
     * 添加任务
     *
     * 新任务统一以 PENDING 状态入库，随后由下载服务调度执行。
     * headers 会被序列化为 JSON 字符串存储，避免 Map 无法直接落库的问题。
     *
     * @param url 视频地址（m3u8 播放列表或直链）
     * @param outputName 输出文件名（不含后缀）
     * @param outputDir 输出目录
     * @param headers 请求头（Referer / Cookie 等防盗链参数）
     * @param saveMode 保存模式：0=DIRECT（物理路径），1=SAF（内容 URI）
     * @param trimStartSeconds 本任务裁剪开头秒数，-1 表示跟随全局设置
     * @return 新任务的自增主键
     */
    suspend fun addTask(
        url: String,
        outputName: String,
        outputDir: String,
        headers: Map<String, String> = emptyMap(),
        saveMode: Int = 0,
        trimStartSeconds: Int = -1
    ): Long {
        // 请求头序列化为 JSON，便于在 SQLite 中以文本存储
        val headersJson = encodeHeaders(headers)
        val entity = TaskEntity(
            url = url,
            outputName = outputName,
            outputDir = outputDir,
            headers = headersJson,
            // 新任务一律先进入等待队列
            status = TaskStatus.PENDING,
            saveMode = saveMode,
            // 本任务单独指定的裁剪时长，-1 表示跟随全局设置
            trimStartSeconds = trimStartSeconds
        )
        return taskDao.insert(entity)
    }

    /**
     * 更新任务状态
     *
     * 采用「读-改-写」模式：先取出完整实体，再用非空参数覆盖对应字段，
     * 未传的参数（null）保持原值不变。这样调用方只需传关心的字段，
     * 不必每次构造完整对象。
     *
     * @param taskId 任务主键
     * @param status 新的任务状态
     * @param progress 下载进度（null 表示不修改）
     * @param downloaded 已下载分片数（null 表示不修改）
     * @param total 总分片数（null 表示不修改）
     * @param message 状态附加信息（null 表示不修改）
     * @param duration 视频时长（null 表示不修改）
     * @param resolution 分辨率文本（null 表示不修改）
     * @param fileSize 文件大小（null 表示不修改）
     * @param savedPath 文件保存路径（null 表示不修改）
     */
    suspend fun updateTaskStatus(
        taskId: Long,
        status: TaskStatus,
        progress: Float? = null,
        downloaded: Int? = null,
        total: Int? = null,
        message: String? = null,
        duration: Double? = null,
        resolution: String? = null,
        fileSize: Long? = null,
        savedPath: String? = null
    ) {
        // 任务不存在（可能已被用户删除）时直接返回，避免空指针
        val entity = taskDao.getTaskById(taskId) ?: return
        val updated = entity.copy(
            status = status,
            // 以下字段：传值则覆盖，传 null 则保留原值
            progress = progress ?: entity.progress,
            downloaded = downloaded ?: entity.downloaded,
            total = total ?: entity.total,
            message = message ?: entity.message,
            duration = duration ?: entity.duration,
            resolution = resolution ?: entity.resolution,
            fileSize = fileSize ?: entity.fileSize,
            savedPath = savedPath ?: entity.savedPath
        )
        taskDao.update(updated)
    }

    /**
     * 更新任务的文件保存结果与裁剪配置（用于已完成任务的二次裁剪）
     * @param taskId 任务 ID
     * @param savedPath 裁剪后文件的实际保存路径
     * @param fileSize 裁剪后文件大小
     * @param trimStartSeconds 本次裁剪应用的起始秒数（-1 表示跟随全局设置）
     * @param trimEndSeconds 本次裁剪保留的结束秒数（0 表示保留到结尾）
     */
    suspend fun updateTaskTrimResult(
        taskId: Long,
        savedPath: String,
        fileSize: Long,
        trimStartSeconds: Int,
        trimEndSeconds: Int
    ) {
        // 任务不存在时直接返回
        val entity = taskDao.getTaskById(taskId) ?: return
        // 仅更新文件与裁剪相关信息，保留任务状态、创建时间等原有字段
        val updated = entity.copy(
            savedPath = savedPath,
            fileSize = fileSize,
            trimStartSeconds = trimStartSeconds,
            trimEndSeconds = trimEndSeconds
        )
        taskDao.update(updated)
    }

    /**
     * 更新任务的文件名与保存路径（用于已完成任务的重命名）
     * @param taskId 任务 ID
     * @param outputName 新的文件名（不含扩展名）
     * @param savedPath 新的实际保存路径（DIRECT 为绝对路径，SAF 为 content URI）
     */
    suspend fun updateTaskName(taskId: Long, outputName: String, savedPath: String) {
        // 任务不存在时直接返回
        val entity = taskDao.getTaskById(taskId) ?: return
        // 仅更新名称与路径，其余状态字段保持不变
        val updated = entity.copy(
            outputName = outputName,
            savedPath = savedPath
        )
        taskDao.update(updated)
    }

    /**
     * 删除任务记录
     * 注意：仅删除数据库记录，磁盘文件是否删除由上层（TaskFileOps）决定
     * @param taskId 任务主键
     */
    suspend fun deleteTask(taskId: Long) {
        // 先查出实体，Room 的 @Delete 需要实体对象而非主键
        val entity = taskDao.getTaskById(taskId) ?: return
        taskDao.delete(entity)
    }

    /**
     * 清除已完成 / 失败 / 取消的任务（仅清理数据库记录）
     */
    suspend fun clearFinished() {
        taskDao.clearFinished()
    }

    /**
     * 重置任务为待下载状态，清除旧的视频元信息
     *
     * 用于「失败重试」：把状态拉回 PENDING 并清空进度、大小、时长等字段，
     * 让任务重新走一遍完整下载流程。
     * @param taskId 任务主键
     */
    suspend fun resetTaskForRetry(taskId: Long) {
        val entity = taskDao.getTaskById(taskId) ?: return
        val updated = entity.copy(
            status = TaskStatus.PENDING,
            progress = 0f,
            downloaded = 0,
            total = 0,
            message = "",
            duration = 0.0,
            resolution = "",
            fileSize = 0,
            savedPath = ""
        )
        taskDao.update(updated)
    }

    /**
     * 重置卡住的任务（下载服务被系统杀死后残留的运行中状态）
     *
     * 应用启动时调用：进程被系统回收后，数据库里可能仍残留 DOWNLOADING / MERGING /
     * TRANSCODING 状态的任务，若不复位则永远不会被调度。这里统一把它们重置为 PENDING，
     * 并写入提示信息告知用户上次中断。
     */
    suspend fun resetStuckTasks() {
        // 需要复位的三种"运行中"状态
        val stuckStatuses = listOf(TaskStatus.DOWNLOADING, TaskStatus.MERGING, TaskStatus.TRANSCODING)
        for (status in stuckStatuses) {
            // 逐个状态取出受影响的全部任务
            val tasks = taskDao.getTasksByStatus(status.name)
            for (task in tasks) {
                android.util.Log.w("DownloadRepository", "重置卡住的任务: ${task.id}, 状态: ${task.status}")
                // 重置为等待中，并清空进度与元信息
                val updated = task.copy(
                    status = TaskStatus.PENDING,
                    progress = 0f,
                    downloaded = 0,
                    total = 0,
                    message = "上次下载中断，已自动重置",
                    duration = 0.0,
                    resolution = "",
                    fileSize = 0
                )
                taskDao.update(updated)
            }
        }
    }

    /**
     * 解析 M3U8 URL
     * 直接委托给解析器，仓库层只做透传，便于上层统一依赖仓库而不直接依赖 remote 包
     * @param url 播放列表地址
     * @param headers 请求头
     * @return 解析结果（成功含分片列表，失败含异常）
     */
    suspend fun parseM3U8(url: String, headers: Map<String, String> = emptyMap()): Result<M3U8Data> {
        return m3u8Parser.parse(url, headers)
    }

    /**
     * 获取正在下载的任务数量
     * 调度器据此判断是否还能启动新任务（受最大并发任务数限制）
     * @return 下载中任务数量的流
     */
    fun getDownloadingCount(): Flow<Int> {
        return taskDao.getDownloadingCount()
    }

    /**
     * 获取等待中的任务（按创建时间正序）
     * @return 待执行任务列表，供调度器按先入先出顺序取用
     */
    suspend fun getPendingTasks(): List<DownloadTask> {
        return taskDao.getPendingTasks().map { it.toDomain() }
    }

    /**
     * 获取指定目录下所有任务的输出文件名（用于去重）
     * @param outputDir 目标目录
     * @return 该目录下已存在的输出文件名列表
     */
    suspend fun getTaskOutputNames(outputDir: String): List<String> {
        return taskDao.getOutputNamesByDir(outputDir)
    }

    /**
     * 检查是否存在相同 URL 的活跃任务
     * 用于避免同一地址被重复加入下载队列
     * @param url 待检测地址
     * @return true 表示已存在未结束的同地址任务
     */
    suspend fun hasActiveTask(url: String): Boolean {
        return taskDao.countActiveByUrl(url) > 0
    }

    /**
     * TaskEntity 转 DownloadTask
     *
     * 转换要点：headers 由 JSON 字符串还原为 Map；speed / completedAt 等运行时字段
     * 不在数据库中，转换时使用默认值（由 UI 或服务在内存中补充）。
     *
     * @return 对应的领域模型对象
     */
    private fun TaskEntity.toDomain(): DownloadTask {
        // 反序列化请求头
        val headersMap = decodeHeaders(headers)
        return DownloadTask(
            id = id,
            url = url,
            outputName = outputName,
            outputDir = outputDir,
            headers = headersMap,
            status = status,
            progress = progress,
            downloaded = downloaded,
            total = total,
            message = message,
            createdAt = createdAt,
            duration = duration,
            resolution = resolution,
            fileSize = fileSize,
            savedPath = savedPath,
            saveMode = saveMode,
            // 本任务单独指定的裁剪时长，-1 表示跟随全局设置
            trimStartSeconds = trimStartSeconds,
            // 本任务裁剪保留的结束秒数，0 表示保留到视频结尾
            trimEndSeconds = trimEndSeconds
        )
    }

    /**
     * 把请求头 Map 序列化为 JSON 字符串
     * @param headers 请求头键值对
     * @return JSON 字符串；空集合返回空串以节省存储
     */
    private fun encodeHeaders(headers: Map<String, String>): String {
        // 空集合无需序列化
        if (headers.isEmpty()) return ""
        val json = JSONObject()
        // 逐项写入 JSON 对象
        headers.forEach { (key, value) -> json.put(key, value) }
        return json.toString()
    }

    /**
     * 把存储的请求头字符串反序列化为 Map
     *
     * 兼容两种历史格式：
     * 1. 新格式：JSON 对象字符串（以 { 开头）
     * 2. 旧格式："key=value,key=value" 逗号分隔文本（早期版本遗留数据）
     *
     * @param headers 数据库中的原始字符串
     * @return 请求头键值对，解析失败时返回空 Map
     */
    private fun decodeHeaders(headers: String): Map<String, String> {
        // 空串直接返回空集合
        if (headers.isBlank()) return emptyMap()

        // 新格式：JSON 对象，按 JSON 解析
        if (headers.trim().startsWith("{")) {
            return runCatching {
                val json = JSONObject(headers)
                // 遍历所有键并取出字符串值
                json.keys().asSequence().associateWith { key -> json.optString(key) }
            }.getOrDefault(emptyMap())
        }

        // Backward compatibility for old "key=value,key=value" rows.
        // 旧格式：逗号分隔的 key=value 文本，按第一个等号切分键值
        return headers.split(",")
            .filter { it.contains("=") }
            .associate {
                val parts = it.split("=", limit = 2)
                parts[0] to (parts.getOrNull(1) ?: "")
            }
    }
}