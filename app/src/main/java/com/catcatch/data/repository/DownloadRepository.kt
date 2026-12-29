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
 * 下载仓库
 * 封装数据层操作，提供领域层接口
 */
class DownloadRepository(
    private val taskDao: TaskDao,
    private val m3u8Parser: M3U8Parser
) {

    /**
     * 获取所有任务（Flow）
     */
    fun getAllTasks(): Flow<List<DownloadTask>> {
        return taskDao.getAllTasks().map { entities ->
            entities.map { it.toDomain() }
        }
    }

    /**
     * 根据 ID 获取任务
     */
    suspend fun getTaskById(id: Long): DownloadTask? {
        return taskDao.getTaskById(id)?.toDomain()
    }

    /**
     * 添加任务
     */
    suspend fun addTask(
        url: String,
        outputName: String,
        outputDir: String,
        headers: Map<String, String> = emptyMap(),
        saveMode: Int = 0,
        trimStartSeconds: Int = -1
    ): Long {
        val headersJson = encodeHeaders(headers)
        val entity = TaskEntity(
            url = url,
            outputName = outputName,
            outputDir = outputDir,
            headers = headersJson,
            status = TaskStatus.PENDING,
            saveMode = saveMode,
            // 本任务单独指定的裁剪时长，-1 表示跟随全局设置
            trimStartSeconds = trimStartSeconds
        )
        return taskDao.insert(entity)
    }

    /**
     * 更新任务状态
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
        val entity = taskDao.getTaskById(taskId) ?: return
        val updated = entity.copy(
            status = status,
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
        val entity = taskDao.getTaskById(taskId) ?: return
        // 仅更新名称与路径，其余状态字段保持不变
        val updated = entity.copy(
            outputName = outputName,
            savedPath = savedPath
        )
        taskDao.update(updated)
    }

    /**
     * 删除任务
     */
    suspend fun deleteTask(taskId: Long) {
        val entity = taskDao.getTaskById(taskId) ?: return
        taskDao.delete(entity)
    }

    /**
     * 清除已完成/失败/取消的任务
     */
    suspend fun clearFinished() {
        taskDao.clearFinished()
    }

    /**
     * 重置任务为待下载状态，清除旧的视频元信息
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
     * 用于 APP 崩溃后恢复
     */
    suspend fun resetStuckTasks() {
        val stuckStatuses = listOf(TaskStatus.DOWNLOADING, TaskStatus.MERGING, TaskStatus.TRANSCODING)
        for (status in stuckStatuses) {
            val tasks = taskDao.getTasksByStatus(status.name)
            for (task in tasks) {
                android.util.Log.w("DownloadRepository", "重置卡住的任务: ${task.id}, 状态: ${task.status}")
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
     */
    suspend fun parseM3U8(url: String, headers: Map<String, String> = emptyMap()): Result<M3U8Data> {
        return m3u8Parser.parse(url, headers)
    }

    /**
     * 获取正在下载的任务数量
     */
    fun getDownloadingCount(): Flow<Int> {
        return taskDao.getDownloadingCount()
    }

    /**
     * 获取等待中的任务
     */
    suspend fun getPendingTasks(): List<DownloadTask> {
        return taskDao.getPendingTasks().map { it.toDomain() }
    }

    /**
     * 获取指定目录下所有任务的输出文件名（用于去重）
     */
    suspend fun getTaskOutputNames(outputDir: String): List<String> {
        return taskDao.getOutputNamesByDir(outputDir)
    }

    /**
     * 检查是否存在相同 URL 的活跃任务
     */
    suspend fun hasActiveTask(url: String): Boolean {
        return taskDao.countActiveByUrl(url) > 0
    }

    /**
     * TaskEntity 转 DownloadTask
     */
    private fun TaskEntity.toDomain(): DownloadTask {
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

    private fun encodeHeaders(headers: Map<String, String>): String {
        if (headers.isEmpty()) return ""
        val json = JSONObject()
        headers.forEach { (key, value) -> json.put(key, value) }
        return json.toString()
    }

    private fun decodeHeaders(headers: String): Map<String, String> {
        if (headers.isBlank()) return emptyMap()

        if (headers.trim().startsWith("{")) {
            return runCatching {
                val json = JSONObject(headers)
                json.keys().asSequence().associateWith { key -> json.optString(key) }
            }.getOrDefault(emptyMap())
        }

        // Backward compatibility for old "key=value,key=value" rows.
        return headers.split(",")
            .filter { it.contains("=") }
            .associate {
                val parts = it.split("=", limit = 2)
                parts[0] to (parts.getOrNull(1) ?: "")
            }
    }
}