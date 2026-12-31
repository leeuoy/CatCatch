package com.catcatch.ui.home

import android.content.Context
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.catcatch.CatCatchApp
import com.catcatch.data.repository.DownloadRepository
import com.catcatch.data.repository.SettingsRepository
import com.catcatch.domain.model.DownloadTask
import com.catcatch.domain.model.TaskStatus
import com.catcatch.service.DownloadService
import com.catcatch.util.TaskFileOps
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import org.json.JSONObject
import javax.inject.Inject

/**
 * 输入状态（主页输入框）
 */
data class InputState(
    val url: String = "",
    val fileName: String = "",
    val headers: String = "",
    // 本任务单独指定的裁剪开头秒数输入（空字符串表示跟随全局设置）
    val trimStartSeconds: String = ""
)

/**
 * 任务列表状态（下载页）
 */
data class TaskListState(
    val tasks: List<DownloadTask> = emptyList()
)

/**
 * UI 事件状态（错误、成功、对话框等）
 */
data class UiEventState(
    val error: String? = null,
    val success: String? = null,
    val isAdding: Boolean = false
)

/**
 * 主页 ViewModel
 * 使用 SavedStateHandle 持久化输入状态
 */
@HiltViewModel
class HomeViewModel @Inject constructor(
    private val repository: DownloadRepository,
    private val settingsRepository: SettingsRepository,
    @ApplicationContext private val context: Context,
    private val savedStateHandle: SavedStateHandle
) : ViewModel() {

    // 输入状态 — 仅主页输入框使用，支持进程恢复
    private val _inputState = MutableStateFlow(
        InputState(
            url = savedStateHandle["url"] ?: "",
            fileName = savedStateHandle["fileName"] ?: "",
            headers = savedStateHandle["headers"] ?: "",
            // 恢复上次输入的单任务裁剪时长，空字符串表示跟随全局设置
            trimStartSeconds = savedStateHandle["trimStartSeconds"] ?: ""
        )
    )
    val inputState: StateFlow<InputState> = _inputState.asStateFlow()

    init {
        // 处理待处理的 Deep Link 数据
        viewModelScope.launch {
            val app = context.applicationContext as CatCatchApp
            // 延迟一小段时间等待 UI 准备好
            kotlinx.coroutines.delay(100)
            val data = app.pendingDeepLink
            if (data != null) {
                // 清除待处理数据，避免重复处理
                app.pendingDeepLink = null
                // URL 参数 silent=true 可单次静默添加，全局静默模式仍然生效
                val globalSilentMode = settingsRepository.silentMode.first()

                if (globalSilentMode || data.silent) {
                    // 静默模式：直接添加任务，不填充表单
                    silentAddTask(data.url, data.title, data.headers)
                } else {
                    // 正常模式：填充表单，等待用户确认
                    _inputState.update {
                        it.copy(
                            url = data.url,
                            fileName = data.title,
                            headers = formatHeadersFromMap(data.headers)
                        )
                    }
                }
            }
        }
    }

    // 任务列表状态 — 由 Room Flow 驱动，下载页使用
    val taskListState: StateFlow<TaskListState> = repository.getAllTasks()
        .map { TaskListState(tasks = it) }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = TaskListState()
        )

    // UI 事件状态 — 错误、对话框
    private val _uiEventState = MutableStateFlow(UiEventState())
    val uiEventState: StateFlow<UiEventState> = _uiEventState.asStateFlow()

    /**
     * 全局裁剪设置值：用于主页提示"留空则跟随全局（N 秒）"
     */
    val globalTrimStartSeconds: StateFlow<Int> = settingsRepository.trimStartSeconds
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = 0
        )

    /**
     * 「删除任务时删除文件」开关状态
     * 下载列表的删除确认弹窗需要据此提示用户是否会连带删除磁盘文件
     */
    val deleteFileOnRemove: StateFlow<Boolean> = settingsRepository.deleteFileOnRemove
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = true
        )

    /**
     * 更新 URL 输入
     */
    fun onUrlChange(url: String) {
        _inputState.update { it.copy(url = url) }
        savedStateHandle["url"] = url
    }

    /**
     * 智能粘贴，解析 "url|文件名|请求头" 格式
     */
    fun smartPaste(text: String) {
        val parts = text.trim().split("|", limit = 3)
        val url = parts[0].trim()
        val fileName = parts.getOrNull(1)?.trim() ?: ""
        val headers = parts.getOrNull(2)?.trim() ?: ""

        _inputState.update {
            it.copy(
                url = url,
                fileName = fileName,
                headers = headers
            )
        }
        savedStateHandle["url"] = url
        savedStateHandle["fileName"] = fileName
        savedStateHandle["headers"] = headers
    }

    /**
     * 更新文件名输入
     */
    fun onFileNameChange(fileName: String) {
        _inputState.update { it.copy(fileName = fileName) }
        savedStateHandle["fileName"] = fileName
    }

    /**
     * 更新请求头输入
     */
    fun onHeadersChange(headers: String) {
        _inputState.update { it.copy(headers = headers) }
        savedStateHandle["headers"] = headers
    }

    /**
     * 更新单任务裁剪开头秒数输入（仅保留数字字符，空字符串表示跟随全局设置）
     */
    fun onTrimStartChange(value: String) {
        val digits = value.filter { it.isDigit() }.take(6)
        _inputState.update { it.copy(trimStartSeconds = digits) }
        savedStateHandle["trimStartSeconds"] = digits
    }

    /**
     * 添加任务
     */
    fun addTask() {
        val state = _inputState.value
        val url = state.url.trim()

        if (url.isEmpty()) {
            _uiEventState.update { it.copy(error = "请输入 M3U8 链接") }
            return
        }

        if (!url.startsWith("http://") && !url.startsWith("https://")) {
            _uiEventState.update { it.copy(error = "请输入有效的 HTTP/HTTPS 链接") }
            return
        }

        viewModelScope.launch {
            _uiEventState.update { it.copy(isAdding = true, error = null) }

            try {
                val baseFileName = state.fileName.trim().ifEmpty {
                    generateFileName(url)
                }
                val (saveMode, effectiveOutputDir) = getSaveModeAndDir()
                val fileName = getUniqueFileName(baseFileName, effectiveOutputDir)
                val headers = parseHeaders(state.headers)
                // 解析单任务裁剪时长：输入为空表示跟随全局设置(-1)，否则按输入秒数裁剪
                val taskTrimStart = state.trimStartSeconds.trim()
                    .takeIf { it.isNotEmpty() }
                    ?.toIntOrNull()
                    ?.coerceIn(0, 86400)
                    ?: com.catcatch.domain.model.TRIM_FOLLOW_GLOBAL

                val taskId = repository.addTask(
                    url = url,
                    outputName = fileName,
                    outputDir = effectiveOutputDir,
                    headers = headers,
                    saveMode = saveMode,
                    trimStartSeconds = taskTrimStart
                )

                DownloadService.start(context, taskId)

                _inputState.update {
                    it.copy(url = "", fileName = "", headers = "")
                }
                savedStateHandle["url"] = ""
                savedStateHandle["fileName"] = ""
                savedStateHandle["headers"] = ""
                _uiEventState.update { it.copy(isAdding = false, success = "任务已添加，开始下载") }
            } catch (e: Exception) {
                _uiEventState.update {
                    it.copy(isAdding = false, error = "添加任务失败: ${e.message}")
                }
            }
        }
    }

    /**
     * 删除任务
     * 依据设置项「删除任务时删除文件」决定是否同时从磁盘物理删除视频文件：
     * - 开启：先删除磁盘文件，再移除任务记录（文件本就不存在也视为成功）
     * - 关闭：仅移除列表记录，磁盘文件保留在下载目录
     * 物理删除失败不会阻塞记录删除，避免留下无法清理的残留任务
     */
    fun deleteTask(taskId: Long) {
        viewModelScope.launch {
            // 读取当前开关状态，决定本次删除是否需要操作磁盘文件
            val deleteFile = settingsRepository.deleteFileOnRemove.first()
            val task = repository.getTaskById(taskId)
            var fileError: String? = null

            // 仅已完成的任务才有实际视频文件，其他状态直接删记录
            if (deleteFile && task != null && task.status == TaskStatus.COMPLETED) {
                val result = TaskFileOps.deleteTaskFile(context, task)
                if (result.isFailure) {
                    fileError = result.exceptionOrNull()?.message ?: "未知错误"
                    android.util.Log.w("HomeViewModel", "[$taskId] 物理删除文件失败: $fileError")
                }
            }

            // 无论文件是否删除成功，都要移除任务记录
            repository.deleteTask(taskId)

            // 文件删除失败时明确提示用户，避免误以为已彻底清理
            if (fileError != null) {
                _uiEventState.update { it.copy(error = "任务已移除，但文件删除失败: $fileError") }
            }
        }
    }

    /**
     * 重命名已完成任务的视频文件
     * 文件改名成功后同步更新任务记录的名称与保存路径，保持记录与磁盘一致
     * @param taskId 目标任务 ID
     * @param newName 用户输入的新文件名（不含扩展名）
     */
    fun renameCompletedTask(taskId: Long, newName: String) {
        viewModelScope.launch {
            val task = repository.getTaskById(taskId)
            if (task == null) {
                _uiEventState.update { it.copy(error = "任务不存在") }
                return@launch
            }
            if (task.status != TaskStatus.COMPLETED) {
                _uiEventState.update { it.copy(error = "仅已完成的任务支持重命名") }
                return@launch
            }
            // 输入清洗后为空说明用户只输入了非法字符
            if (TaskFileOps.sanitizeBaseName(newName).isEmpty()) {
                _uiEventState.update { it.copy(error = "文件名不能为空或只包含非法字符") }
                return@launch
            }

            val result = TaskFileOps.renameTaskFile(context, task, newName)
            result.fold(
                onSuccess = { renamed ->
                    // 写回新的文件名与路径，使后续播放、打开目录、裁剪都能定位到新文件
                    repository.updateTaskName(taskId, renamed.outputName, renamed.savedPath)
                    _uiEventState.update { it.copy(success = "已重命名为 ${renamed.outputName}") }
                },
                onFailure = { e ->
                    _uiEventState.update {
                        it.copy(error = "重命名失败: ${e.message ?: "未知错误"}")
                    }
                }
            )
        }
    }

    /**
     * 清除已完成/失败/取消的任务
     * 若开启「删除任务时删除文件」，会同时清理这些任务在磁盘上的视频文件
     */
    fun clearFinished() {
        viewModelScope.launch {
            val deleteFile = settingsRepository.deleteFileOnRemove.first()
            // 先取出待清理的已完成任务，用于判断哪些任务需要连带删除文件
            val pendingCleanup = if (deleteFile) {
                repository.getAllTasks().first().filter { it.status == TaskStatus.COMPLETED }
            } else {
                emptyList()
            }
            var failedCount = 0
            for (task in pendingCleanup) {
                if (TaskFileOps.deleteTaskFile(context, task).isFailure) failedCount++
            }
            repository.clearFinished()
            if (failedCount > 0) {
                _uiEventState.update {
                    it.copy(error = "已清除任务记录，其中 $failedCount 个文件删除失败")
                }
            }
        }
    }

    /**
     * 取消下载任务
     */
    fun cancelTask(taskId: Long) {
        DownloadService.cancel(context, taskId)
    }

    /**
     * 重试下载任务
     */
    fun retryTask(taskId: Long) {
        viewModelScope.launch {
            repository.resetTaskForRetry(taskId)
            DownloadService.start(context, taskId)
        }
    }

    /**
     * 对已完成任务执行二次裁剪（裁去开头或截取任意时间区间）
     * @param taskId 目标任务 ID
     * @param startSeconds 保留区间的起始秒数（0 表示从视频开头保留）
     * @param endSeconds 保留区间的结束秒数（0 表示保留到视频结尾）
     */
    fun trimCompletedTask(taskId: Long, startSeconds: Int, endSeconds: Int) {
        // 起止均未设置时无需裁剪
        if (startSeconds <= 0 && endSeconds <= 0) {
            _uiEventState.update { it.copy(error = "请设置裁剪的起始或结束时间") }
            return
        }
        // 结束时间必须大于起始时间，否则区间为空
        if (endSeconds > 0 && endSeconds <= startSeconds) {
            _uiEventState.update { it.copy(error = "结束时间必须大于起始时间") }
            return
        }
        viewModelScope.launch {
            // 二次裁剪交给前台服务执行，保证切到后台也能完成
            DownloadService.trim(context, taskId, startSeconds, endSeconds)
            _uiEventState.update { it.copy(success = "已开始裁剪，请稍候") }
        }
    }

    /**
     * 对已完成任务执行区间剪辑：删除指定区间，并把前后剩余内容拼接为一个完整视频
     * 例如删除 50s-100s，则最终视频 = [0s, 50s) + [100s, 结尾)
     * @param taskId 目标任务 ID
     * @param cutStartSeconds 要删除区间的起始秒数（0 表示从视频开头算起）
     * @param cutEndSeconds 要删除区间的结束秒数（0 表示一直删到视频结尾）
     */
    fun cutOutCompletedTask(taskId: Long, cutStartSeconds: Int, cutEndSeconds: Int) {
        // 必须指定有效的删除区间，否则没有任何内容可删
        if (cutStartSeconds <= 0 && cutEndSeconds <= 0) {
            _uiEventState.update { it.copy(error = "请设置要删除的起始或结束时间") }
            return
        }
        // 结束时间必须大于起始时间，否则区间为空
        if (cutEndSeconds <= cutStartSeconds) {
            _uiEventState.update { it.copy(error = "结束时间必须大于起始时间") }
            return
        }
        viewModelScope.launch {
            // 区间剪辑同样交给前台服务执行，保证切到后台也能完成
            DownloadService.cutOut(context, taskId, cutStartSeconds, cutEndSeconds)
            _uiEventState.update { it.copy(success = "已开始剪辑，请稍候") }
        }
    }

    /**
     * 清除错误消息
     */
    fun clearError() {
        _uiEventState.update { it.copy(error = null) }
    }

    /**
     * 清除成功消息
     */
    fun clearSuccess() {
        _uiEventState.update { it.copy(success = null) }
    }

    private fun generateFileName(url: String): String {
        val decoded = try { java.net.URLDecoder.decode(url.substringBefore("?"), "UTF-8") } catch (_: Exception) { url.substringBefore("?") }
        val path = decoded.substringAfterLast("/")
        val name = path.substringBeforeLast(".").substringAfterLast("/")
        return name.takeIf { it.isNotEmpty() } ?: "video_${System.currentTimeMillis()}"
    }

    private fun parseHeaders(headersStr: String): Map<String, String> {
        if (headersStr.isBlank()) return emptyMap()

        val trimmed = headersStr.trim()

        // 尝试解析 JSON 格式
        if (trimmed.startsWith("{") && trimmed.endsWith("}")) {
            try {
                val jsonObject = JSONObject(trimmed)
                val map = LinkedHashMap<String, String>()
                jsonObject.keys().forEach { key ->
                    val value = jsonObject.optString(key)
                    if (key.isNotBlank() && value.isNotBlank()) {
                        map[key] = value
                    }
                }
                return map
            } catch (e: Exception) {
                // JSON 解析失败，尝试其他格式
            }
        }

        // 尝试解析 "key: value" 格式（每行一个）
        return trimmed.lines()
            .filter { it.contains(":") }
            .associate {
                val parts = it.split(":", limit = 2)
                parts[0].trim() to parts[1].trim()
            }
    }

    /**
     * 从 DataStore 实时读取保存模式和目录，避免异步 collect 竞态
     * DataStore 有内存缓存，first() 几乎零开销
     */
    private suspend fun getSaveModeAndDir(): Pair<Int, String> {
        val useDirPicker = settingsRepository.useDirPicker.first()
        val downloadDirUri = settingsRepository.downloadDirUri.first()
        val downloadDir = settingsRepository.downloadDir.first()
        return if (useDirPicker && downloadDirUri != null) {
            1 to downloadDirUri
        } else {
            0 to downloadDir
        }
    }

    /**
     * 静默添加任务（跳过表单确认）
     * 包含去重检查，避免重复添加相同 URL
     */
    private fun silentAddTask(url: String, title: String, headers: Map<String, String>) {
        viewModelScope.launch {
            try {
                // 去重检查：跳过已存在的活跃任务
                if (repository.hasActiveTask(url)) {
                    _uiEventState.update {
                        it.copy(success = "任务已存在，跳过重复添加")
                    }
                    return@launch
                }

                val baseFileName = title.trim().ifEmpty { generateFileName(url) }
                val (saveMode, effectiveOutputDir) = getSaveModeAndDir()
                val fileName = getUniqueFileName(baseFileName, effectiveOutputDir)

                val taskId = repository.addTask(
                    url = url,
                    outputName = fileName,
                    outputDir = effectiveOutputDir,
                    headers = headers,
                    saveMode = saveMode,
                    // 静默添加无表单输入，裁剪时长跟随全局设置
                    trimStartSeconds = com.catcatch.domain.model.TRIM_FOLLOW_GLOBAL
                )

                DownloadService.start(context, taskId)

                _uiEventState.update {
                    it.copy(success = "静默添加: $fileName")
                }
            } catch (e: Exception) {
                _uiEventState.update {
                    it.copy(error = "静默添加失败: ${e.message}")
                }
            }
        }
    }

    private fun formatHeadersFromMap(headers: Map<String, String>): String {
        if (headers.isEmpty()) return ""
        return headers.entries.joinToString("\n") { "${it.key}: ${it.value}" }
    }

    /**
     * 获取去重后的文件名
     * 如果文件名已存在，自动添加 (1), (2) 等后缀
     */
    private suspend fun getUniqueFileName(baseName: String, outputDir: String): String {
        val existingNames = repository.getTaskOutputNames(outputDir)
        if (baseName !in existingNames) return baseName

        var counter = 1
        var uniqueName: String
        do {
            uniqueName = "$baseName($counter)"
            counter++
        } while (uniqueName in existingNames)

        return uniqueName
    }

    /**
     * 批量重试任务
     */
    fun batchRetry(taskIds: Set<Long>) {
        taskIds.forEach { retryTask(it) }
    }

    /**
     * 批量删除任务
     * 与单条删除一致：依据设置开关决定是否同时物理删除磁盘文件，
     * 逐条处理并统计失败数量，最终给出汇总提示
     */
    fun batchDelete(taskIds: Set<Long>) {
        viewModelScope.launch {
            // 开关状态只需读取一次，避免逐条查询设置
            val deleteFile = settingsRepository.deleteFileOnRemove.first()
            var failedCount = 0
            for (taskId in taskIds) {
                val task = repository.getTaskById(taskId)
                if (deleteFile && task != null && task.status == TaskStatus.COMPLETED) {
                    val result = TaskFileOps.deleteTaskFile(context, task)
                    if (result.isFailure) failedCount++
                }
                repository.deleteTask(taskId)
            }
            // 有文件删除失败时汇总提示，成功情况不打扰用户
            if (failedCount > 0) {
                _uiEventState.update {
                    it.copy(error = "已移除任务记录，其中 $failedCount 个文件删除失败")
                }
            }
        }
    }

    /**
     * 批量按关键字替换重命名已完成任务
     *
     * 处理流程：
     * 1. 从选中任务中筛选出已完成任务（只有它们才持有实体文件）
     * 2. 逐条执行关键字替换 + 磁盘改名，成功后同步回写任务记录的名称与路径
     * 3. 统计成功/跳过/失败数量并给出汇总提示
     *
     * @param taskIds 用户选中的任务 ID 集合
     * @param findText 要查找的关键字
     * @param replaceText 替换为的内容；为空表示删除该关键字
     * @param useRegex 是否把查找内容当作正则表达式
     */
    fun batchRenameByReplace(taskIds: Set<Long>, findText: String, replaceText: String, useRegex: Boolean) {
        viewModelScope.launch {
            if (findText.isEmpty()) {
                _uiEventState.update { it.copy(error = "请填写要替换的关键字") }
                return@launch
            }

            // 仅已完成任务才有实体文件，其余状态直接忽略
            val completedTasks = taskIds.mapNotNull { repository.getTaskById(it) }
                .filter { it.status == TaskStatus.COMPLETED }
            if (completedTasks.isEmpty()) {
                _uiEventState.update { it.copy(error = "选中项中没有已完成的任务可重命名") }
                return@launch
            }

            val outcomes = TaskFileOps.batchRenameByReplace(
                context = context,
                tasks = completedTasks,
                findText = findText,
                replaceText = replaceText,
                useRegex = useRegex
            )

            // 成功项需要回写任务记录，保证后续播放、打开目录能定位到新文件
            var successCount = 0
            var failedCount = 0
            for (outcome in outcomes) {
                val renamed = outcome.renamed
                if (renamed != null) {
                    repository.updateTaskName(outcome.taskId, renamed.outputName, renamed.savedPath)
                    successCount++
                } else if (outcome.error != null) {
                    failedCount++
                }
            }

            // 结果汇总：成功优先提示，失败项单独提示，避免两类信息互相覆盖
            if (failedCount > 0) {
                _uiEventState.update {
                    it.copy(error = "批量重命名完成，成功 $successCount 个，失败 $failedCount 个")
                }
            } else if (successCount > 0) {
                _uiEventState.update {
                    it.copy(success = "已重命名 $successCount 个文件")
                }
            } else {
                _uiEventState.update {
                    it.copy(error = "没有文件名包含「$findText」，未做任何修改")
                }
            }
        }
    }

    /**
     * 批量统一重命名已完成任务：按「前缀 + 递增序号」重排文件名
     *
     * 序号按传入顺序从 1 开始递增，适合把同一批剧集整理成连续命名。
     * 处理流程与关键字替换一致：逐条改名 → 回写记录 → 汇总提示。
     *
     * @param taskIds 用户选中的任务 ID 集合
     * @param prefix 新文件名前缀
     */
    fun batchRenameSequential(taskIds: Set<Long>, prefix: String) {
        viewModelScope.launch {
            if (prefix.isBlank()) {
                _uiEventState.update { it.copy(error = "请填写新名称前缀") }
                return@launch
            }

            // 仅已完成任务才有实体文件，其余状态直接忽略
            val completedTasks = taskIds.mapNotNull { repository.getTaskById(it) }
                .filter { it.status == TaskStatus.COMPLETED }
            if (completedTasks.isEmpty()) {
                _uiEventState.update { it.copy(error = "选中项中没有已完成的任务可重命名") }
                return@launch
            }

            val outcomes = TaskFileOps.batchRenameSequential(
                context = context,
                tasks = completedTasks,
                prefix = prefix
            )

            // 成功项回写任务记录，失败项计数
            var successCount = 0
            var failedCount = 0
            for (outcome in outcomes) {
                val renamed = outcome.renamed
                if (renamed != null) {
                    repository.updateTaskName(outcome.taskId, renamed.outputName, renamed.savedPath)
                    successCount++
                } else if (outcome.error != null) {
                    failedCount++
                }
            }

            if (failedCount > 0) {
                _uiEventState.update {
                    it.copy(error = "批量重命名完成，成功 $successCount 个，失败 $failedCount 个")
                }
            } else if (successCount > 0) {
                _uiEventState.update {
                    it.copy(success = "已重命名 $successCount 个文件")
                }
            } else {
                _uiEventState.update {
                    it.copy(error = "新名称与原名一致，未做任何修改")
                }
            }
        }
    }
}