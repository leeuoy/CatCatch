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
 * 主页输入框状态
 *
 * 描述「新建下载任务」表单的全部字段。之所以单独抽成一个 data class，
 * 是为了让 ViewModel 用单个 StateFlow 暴露所有输入项，Compose 侧只订阅一次，
 * 避免多个独立 StateFlow 组合时出现「A 已更新、B 还是旧值」的中间态。
 *
 * @property url 视频地址（支持 M3U8 直链、mp4 直链等）
 * @property fileName 用户指定的输出文件名（不含扩展名，留空则由 URL 自动推断）
 * @property headers 请求头文本（支持 JSON 与「key: value」逐行两种格式）
 * @property trimStartSeconds 本任务单独指定的「裁掉开头多少秒」输入；
 *           空字符串表示跟随全局设置（对应 TRIM_FOLLOW_GLOBAL）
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
 *
 * 目前只有一个字段，但仍保留包装类的形式：
 * 后续若需要增加「筛选条件」「多选集合」等列表级状态时，
 * 可以直接扩展本类而不必改动 UI 的订阅签名。
 *
 * @property tasks 当前全部任务（由 Room Flow 推送，按创建时间倒序）
 */
data class TaskListState(
    val tasks: List<DownloadTask> = emptyList()
)

/**
 * UI 事件状态（错误、成功、对话框等）
 *
 * 采用「一次性事件 + 显式清除」模式：
 * UI 消费后调用 clearError / clearSuccess 把字段置空，
 * 避免旋转屏幕或重组时重复弹出同一个提示。
 *
 * @property error 错误提示文案，null 表示当前没有错误
 * @property success 成功提示文案，null 表示当前没有成功提示
 * @property isAdding 是否正在添加任务（用于禁用提交按钮、展示 loading）
 */
data class UiEventState(
    val error: String? = null,
    val success: String? = null,
    val isAdding: Boolean = false
)

/**
 * 主页 ViewModel
 *
 * 职责范围：
 * 1. 维护「新建任务表单」的输入状态，并通过 [SavedStateHandle] 持久化，
 *    保证进程被系统回收后重建时输入内容不丢失；
 * 2. 添加任务（手动表单添加 / Deep Link 添加 / 静默添加三条入口）；
 * 3. 驱动下载页的任务列表（由 Room 的 Flow 直接转成 StateFlow）；
 * 4. 承载任务的全部「文件级操作」：删除（可选连带删文件）、重命名、
 *    批量重命名、二次裁剪、区间剪辑、重试、取消。
 *
 * 设计要点：
 * - 依赖 [DownloadRepository] 做数据读写、[SettingsRepository] 读取用户配置，
 *   文件系统操作统一委托给 [TaskFileOps]，ViewModel 本身不直接碰 File / Uri；
 * - 所有耗时操作都放在 viewModelScope 中执行，UI 线程只处理状态更新；
 * - 列表状态用 `SharingStarted.WhileSubscribed(5_000)`：
 *   页面不可见 5 秒后停止收集，既节省资源，又能在旋转屏幕等短暂切换时避免重复查询；
 * - 任务记录与磁盘文件的删除顺序：先删文件、再删记录。
 *   若先删记录而文件删除失败，用户将再也无法从应用内清理该文件（记录已不存在）；
 *   反之文件删失败仍会删记录，只给出提示，保证列表不会被「无法删除的僵尸任务」卡住。
 */
@HiltViewModel
class HomeViewModel @Inject constructor(
    private val repository: DownloadRepository,
    private val settingsRepository: SettingsRepository,
    @ApplicationContext private val context: Context,
    private val savedStateHandle: SavedStateHandle
) : ViewModel() {

    // 输入状态 — 仅主页输入框使用，构造时从 SavedStateHandle 恢复上次未提交的内容
    private val _inputState = MutableStateFlow(
        InputState(
            url = savedStateHandle["url"] ?: "",
            fileName = savedStateHandle["fileName"] ?: "",
            headers = savedStateHandle["headers"] ?: "",
            // 恢复上次输入的单任务裁剪时长，空字符串表示跟随全局设置
            trimStartSeconds = savedStateHandle["trimStartSeconds"] ?: ""
        )
    )
    /** 对外只读的输入状态（Compose 侧通过 collectAsState 订阅） */
    val inputState: StateFlow<InputState> = _inputState.asStateFlow()

    init {
        // 处理待处理的 Deep Link 数据（外部应用通过 Intent 拉起本应用时携带的视频信息）
        viewModelScope.launch {
            val app = context.applicationContext as CatCatchApp
            // 延迟一小段时间等待 UI 准备好，避免表单还没挂载就写入状态导致渲染错位
            kotlinx.coroutines.delay(100)
            val data = app.pendingDeepLink
            if (data != null) {
                // 清除待处理数据，避免重复处理（该字段是应用级单例缓存）
                app.pendingDeepLink = null
                // URL 参数 silent=true 可单次静默添加，全局静默模式仍然生效
                val globalSilentMode = settingsRepository.silentMode.first()

                if (globalSilentMode || data.silent) {
                    // 静默模式：直接添加任务，不填充表单，用户无需二次确认
                    silentAddTask(data.url, data.title, data.headers)
                } else {
                    // 正常模式：填充表单，等待用户确认后再提交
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

    // 任务列表状态 — 由 Room Flow 驱动，下载页使用。
    // 数据库一旦有增删改，Room 会自动重新发射，UI 无需手动刷新
    val taskListState: StateFlow<TaskListState> = repository.getAllTasks()
        .map { TaskListState(tasks = it) }
        .stateIn(
            scope = viewModelScope,
            // 无订阅者 5 秒后停止上游收集：切页面不卡，短暂切后台也不重复查询
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = TaskListState()
        )

    // UI 事件状态 — 错误、对话框等一次性提示
    private val _uiEventState = MutableStateFlow(UiEventState())
    /** 对外只读的 UI 事件状态 */
    val uiEventState: StateFlow<UiEventState> = _uiEventState.asStateFlow()

    /**
     * 全局裁剪设置值：用于主页提示「留空则跟随全局（N 秒）」
     *
     * 单独暴露成 StateFlow 而非塞进 InputState，是因为它属于「配置」而非「输入」：
     * 用户可能在设置页修改该值，回到主页时提示文案需要立即同步更新。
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
     *
     * 同步写入 SavedStateHandle，保证进程被系统回收后重建时仍能恢复用户输入。
     *
     * @param url 新的 URL 文本
     */
    fun onUrlChange(url: String) {
        _inputState.update { it.copy(url = url) }
        savedStateHandle["url"] = url
    }

    /**
     * 智能粘贴，解析 "url|文件名|请求头" 格式
     *
     * 该格式用于「一次粘贴就带上全部信息」的场景：用户在别处复制的抓包信息
     * 通常就是这种竖线分隔的三段结构。使用 `limit = 3` 保证请求头部分
     * 即使内部含有竖线也能被完整保留。
     *
     * @param text 剪贴板原文
     */
    fun smartPaste(text: String) {
        // 只切分成 3 段：URL、文件名、剩余全部内容作为请求头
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
        // 三个字段都要持久化，否则重建后只剩部分内容
        savedStateHandle["url"] = url
        savedStateHandle["fileName"] = fileName
        savedStateHandle["headers"] = headers
    }

    /**
     * 更新文件名输入
     *
     * @param fileName 新文件名（不含扩展名）
     */
    fun onFileNameChange(fileName: String) {
        _inputState.update { it.copy(fileName = fileName) }
        savedStateHandle["fileName"] = fileName
    }

    /**
     * 更新请求头输入
     *
     * @param headers 请求头文本（JSON 或逐行 key: value）
     */
    fun onHeadersChange(headers: String) {
        _inputState.update { it.copy(headers = headers) }
        savedStateHandle["headers"] = headers
    }

    /**
     * 更新单任务裁剪开头秒数输入
     *
     * 输入过程中做实时清洗：只保留数字字符，并限制最多 6 位（最大 999999 秒，
     * 远超任何实际视频时长），防止用户误输入导致溢出或非法值。
     * 空字符串是合法输入，语义为「跟随全局设置」。
     *
     * @param value 用户输入的原始文本
     */
    fun onTrimStartChange(value: String) {
        val digits = value.filter { it.isDigit() }.take(6)
        _inputState.update { it.copy(trimStartSeconds = digits) }
        savedStateHandle["trimStartSeconds"] = digits
    }

    /**
     * 添加任务（主页表单提交入口）
     *
     * 处理链路：
     * 1. 前置校验：URL 非空、必须是 http/https（本应用只支持网络视频）；
     * 2. 文件名：用户未填则从 URL 自动推断；
     * 3. 存储模式：按设置决定 SAF 目录（saveMode=1）还是物理目录（saveMode=0）；
     * 4. 文件名去重：与数据库中同目录已有任务名比较，冲突则追加 (1)(2) 序号，
     *    避免两个任务写入同一路径互相覆盖；
     * 5. 请求头解析：兼容 JSON 与逐行 key: value 两种格式；
     * 6. 裁剪时长：输入为空 → TRIM_FOLLOW_GLOBAL（跟随全局），否则按输入值裁剪，
     *    上限 86400 秒（24 小时）防止异常值；
     * 7. 落库并启动前台服务，随后清空表单。
     *
     * 校验失败时只更新 error 提示并直接返回，不进入协程，避免无谓的状态切换。
     */
    fun addTask() {
        val state = _inputState.value
        val url = state.url.trim()

        // 前置校验 1：URL 不能为空
        if (url.isEmpty()) {
            _uiEventState.update { it.copy(error = "请输入 M3U8 链接") }
            return
        }

        // 前置校验 2：只接受网络协议（本地文件路径不支持分片下载）
        if (!url.startsWith("http://") && !url.startsWith("https://")) {
            _uiEventState.update { it.copy(error = "请输入有效的 HTTP/HTTPS 链接") }
            return
        }

        viewModelScope.launch {
            // 进入加载态并清空上次的错误提示
            _uiEventState.update { it.copy(isAdding = true, error = null) }

            try {
                // 文件名：用户留空时从 URL 末段推断（会自动做 URL 解码）
                val baseFileName = state.fileName.trim().ifEmpty {
                    generateFileName(url)
                }
                // 读取当前存储配置：返回 (保存模式, 实际输出目录)
                val (saveMode, effectiveOutputDir) = getSaveModeAndDir()
                // 与已有任务名去重，避免写入同一路径互相覆盖
                val fileName = getUniqueFileName(baseFileName, effectiveOutputDir)
                val headers = parseHeaders(state.headers)
                // 解析单任务裁剪时长：输入为空表示跟随全局设置(-1)，否则按输入秒数裁剪
                val taskTrimStart = state.trimStartSeconds.trim()
                    .takeIf { it.isNotEmpty() }
                    ?.toIntOrNull()
                    // 上限一天：防止误输入超大值导致转码阶段耗时异常
                    ?.coerceIn(0, 86400)
                    ?: com.catcatch.domain.model.TRIM_FOLLOW_GLOBAL

                // 写入数据库并返回新任务 ID（状态初始为排队中）
                val taskId = repository.addTask(
                    url = url,
                    outputName = fileName,
                    outputDir = effectiveOutputDir,
                    headers = headers,
                    saveMode = saveMode,
                    trimStartSeconds = taskTrimStart
                )

                // 启动前台下载服务，由服务内部按并发上限调度
                DownloadService.start(context, taskId)

                // 提交成功后清空表单（含 SavedStateHandle，否则重建后表单会残留旧值）
                _inputState.update {
                    it.copy(url = "", fileName = "", headers = "")
                }
                savedStateHandle["url"] = ""
                savedStateHandle["fileName"] = ""
                savedStateHandle["headers"] = ""
                _uiEventState.update { it.copy(isAdding = false, success = "任务已添加，开始下载") }
            } catch (e: Exception) {
                // 任何异常（数据库写入失败、服务启动失败等）都转为可见的错误提示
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
     *
     * 为什么只对 COMPLETED 状态删文件：
     * 其他状态（排队/下载中/失败/取消）的文件可能只是分片或半成品，
     * 由下载服务自己的清理逻辑负责，这里不重复处理。
     *
     * @param taskId 目标任务 ID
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

            // 无论文件是否删除成功，都要移除任务记录（否则列表会残留无法操作的条目）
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
     *
     * 为什么要回写 savedPath：SAF 模式下改名可能生成新的文档 URI
     * （部分提供方不支持就地改名，会退化为「新建+复制+删除」），
     * 若只更新名称不更新路径，后续播放与删除都会定位失败。
     *
     * @param taskId 目标任务 ID
     * @param newName 用户输入的新文件名（不含扩展名）
     */
    fun renameCompletedTask(taskId: Long, newName: String) {
        viewModelScope.launch {
            val task = repository.getTaskById(taskId)
            // 任务可能已被并发删除（例如另一个页面刚清空列表）
            if (task == null) {
                _uiEventState.update { it.copy(error = "任务不存在") }
                return@launch
            }
            // 只有已完成的任务才持有稳定可改名的成品文件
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
     *
     * 注意：只对 COMPLETED 任务尝试删文件——
     * 失败/取消的任务文件通常已被下载服务清理，这里再探测一次也不会出错
     * （TaskFileOps 对不存在的文件直接视为成功）。
     */
    fun clearFinished() {
        viewModelScope.launch {
            val deleteFile = settingsRepository.deleteFileOnRemove.first()
            // 先取出待清理的已完成任务，用于判断哪些任务需要连带删除文件
            val pendingCleanup = if (deleteFile) {
                repository.getAllTasks().first().filter { it.status == TaskStatus.COMPLETED }
            } else {
                // 开关关闭时无需查库，直接跳过文件清理环节
                emptyList()
            }
            var failedCount = 0
            // 逐条删除文件：单条失败不中断整体流程，最后统一汇总
            for (task in pendingCleanup) {
                if (TaskFileOps.deleteTaskFile(context, task).isFailure) failedCount++
            }
            // 记录清理交给仓储统一处理（一次事务内批量删除，效率更高）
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
     *
     * 取消是「向服务发送指令」而非直接改数据库：
     * 服务需要在协程内部安全地停止下载、清理临时分片后再更新状态，
     * 由 ViewModel 直接改状态会导致服务仍在写文件却显示已取消的不一致。
     *
     * @param taskId 目标任务 ID
     */
    fun cancelTask(taskId: Long) {
        DownloadService.cancel(context, taskId)
    }

    /**
     * 重试下载任务
     *
     * 先把任务状态重置为排队中（清空进度、错误信息、重试次数），
     * 再启动服务重新调度；两步顺序不能颠倒，
     * 否则服务可能读到仍是「失败」状态而拒绝执行。
     *
     * @param taskId 目标任务 ID
     */
    fun retryTask(taskId: Long) {
        viewModelScope.launch {
            repository.resetTaskForRetry(taskId)
            DownloadService.start(context, taskId)
        }
    }

    /**
     * 对已完成任务执行二次裁剪（裁去开头或截取任意时间区间）
     *
     * 参数语义：startSeconds=0 表示「从视频开头保留」，endSeconds=0 表示「保留到结尾」。
     * 因此两者都为 0 时等于「不做任何裁剪」，属于无效操作，需要提前拦截。
     *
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
     *
     * 与 trimCompletedTask 的区别：
     * - trim 是「只保留一个区间」，丢弃区间外的全部内容；
     * - cutOut 是「挖掉一个区间」，把区间两侧的内容拼接保留。
     *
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
     *
     * 由 UI 在消费完错误提示后调用，避免重组时重复弹出同一个提示。
     */
    fun clearError() {
        _uiEventState.update { it.copy(error = null) }
    }

    /**
     * 清除成功消息
     *
     * 与 clearError 同理，保证一次性事件不会反复展示。
     */
    fun clearSuccess() {
        _uiEventState.update { it.copy(success = null) }
    }

    /**
     * 从 URL 自动推断文件名
     *
     * 处理步骤：
     * 1. 去掉查询串（`?` 之后的部分）：查询参数不是文件名的一部分；
     * 2. URL 解码：中文等非 ASCII 字符在 URL 中是百分号编码，必须解码后才能作为可读文件名；
     * 3. 取最后一段路径并去掉扩展名：文件名由下载流程自行决定扩展名；
     * 4. 全部失败时用时间戳兜底，保证永远能生成一个合法名称。
     *
     * @param url 视频地址
     * @return 推断出的文件名主名（不含扩展名）
     */
    private fun generateFileName(url: String): String {
        // 解码失败（编码不合法）时退回未解码的原始路径，保证流程不中断
        val decoded = try { java.net.URLDecoder.decode(url.substringBefore("?"), "UTF-8") } catch (_: Exception) { url.substringBefore("?") }
        val path = decoded.substringAfterLast("/")
        val name = path.substringBeforeLast(".").substringAfterLast("/")
        return name.takeIf { it.isNotEmpty() } ?: "video_${System.currentTimeMillis()}"
    }

    /**
     * 解析请求头文本
     *
     * 兼容两种用户可能粘贴的格式：
     * 1. JSON 对象：`{"Referer": "https://...", "User-Agent": "..."}`
     *    —— 抓包工具导出的常见格式，解析失败时自动尝试下一种；
     * 2. 逐行「key: value」：每行一个请求头，更接近浏览器开发者工具里的原始格式。
     *
     * 只保留 key 与 value 都非空的条目：空值请求头在 OkHttp 中会引发异常或语义歧义。
     *
     * @param headersStr 用户输入的请求头文本
     * @return 解析出的请求头映射（无法解析时返回空 Map，不影响下载继续进行）
     */
    private fun parseHeaders(headersStr: String): Map<String, String> {
        if (headersStr.isBlank()) return emptyMap()

        val trimmed = headersStr.trim()

        // 尝试解析 JSON 格式
        if (trimmed.startsWith("{") && trimmed.endsWith("}")) {
            try {
                val jsonObject = JSONObject(trimmed)
                // 用 LinkedHashMap 保持用户输入顺序，便于日志排查
                val map = LinkedHashMap<String, String>()
                jsonObject.keys().forEach { key ->
                    val value = jsonObject.optString(key)
                    if (key.isNotBlank() && value.isNotBlank()) {
                        map[key] = value
                    }
                }
                return map
            } catch (e: Exception) {
                // JSON 解析失败，尝试其他格式（不向用户报错，避免打断添加流程）
            }
        }

        // 尝试解析 "key: value" 格式（每行一个）。
        // limit = 2 保证 value 中含有冒号（如 URL 的 https://）时不会被截断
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
     *
     * 返回值的语义：
     * - 第一项是 saveMode：1 = SAF（写 content URI），0 = DIRECT（写物理路径）；
     * - 第二项是实际输出目录：SAF 模式为 tree URI，DIRECT 模式为物理绝对路径。
     *
     * 为什么优先使用 SAF：Android 10+ 分区存储下，应用对公共目录的物理写入受限，
     * 只有用户通过目录选择器显式授权的目录才可稳定写入。
     *
     * @return Pair(保存模式, 实际输出目录)
     */
    private suspend fun getSaveModeAndDir(): Pair<Int, String> {
        val useDirPicker = settingsRepository.useDirPicker.first()
        val downloadDirUri = settingsRepository.downloadDirUri.first()
        val downloadDir = settingsRepository.downloadDir.first()
        return if (useDirPicker && downloadDirUri != null) {
            // SAF 模式：用户已授权目录树，优先使用授权目录
            1 to downloadDirUri
        } else {
            // DIRECT 模式：回退到物理路径（需要系统允许写入该目录）
            0 to downloadDir
        }
    }

    /**
     * 静默添加任务（跳过表单确认）
     * 包含去重检查，避免重复添加相同 URL
     *
     * 触发场景：Deep Link 携带 silent=true，或用户在设置中开启了全局静默模式。
     * 与 addTask 的主要差异：
     * - 不做表单校验（URL 来自外部，已由调用方保证格式）；
     * - 增加 hasActiveTask 去重：静默添加是无人值守的，重复添加会悄悄占满磁盘；
     * - 裁剪时长固定跟随全局设置（没有表单可供用户单独指定）。
     *
     * @param url 视频地址
     * @param title 页面标题（作为文件名，为空时从 URL 推断）
     * @param headers 已解析好的请求头映射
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

                // 标题为空时退回 URL 推断，保证文件名总有值
                val baseFileName = title.trim().ifEmpty { generateFileName(url) }
                val (saveMode, effectiveOutputDir) = getSaveModeAndDir()
                // 与已有任务名去重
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

    /**
     * 把请求头映射格式化为「每行 key: value」的文本
     *
     * 用于 Deep Link 数据回填表单：Deep Link 携带的是结构化 Map，
     * 而表单展示的是文本，需要统一转换成与 parseHeaders 互逆的格式。
     *
     * @param headers 请求头映射
     * @return 逐行文本；映射为空时返回空字符串
     */
    private fun formatHeadersFromMap(headers: Map<String, String>): String {
        if (headers.isEmpty()) return ""
        return headers.entries.joinToString("\n") { "${it.key}: ${it.value}" }
    }

    /**
     * 获取去重后的文件名
     * 如果文件名已存在，自动添加 (1), (2) 等后缀
     *
     * 只在「同一输出目录」内比较：不同目录下同名文件互不影响。
     * 使用 do-while 而非固定次数循环，保证即使 (1)~(n) 全被占用也能找到空位。
     *
     * @param baseName 原始文件名主名
     * @param outputDir 目标输出目录（用于限定比较范围）
     * @return 目录内唯一的文件名主名
     */
    private suspend fun getUniqueFileName(baseName: String, outputDir: String): String {
        val existingNames = repository.getTaskOutputNames(outputDir)
        // 无冲突时直接使用原名，绝大多数情况走这条路径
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
     *
     * 逐条复用单任务重试逻辑，各自独立启动协程：
     * 单条失败不会影响其余任务的重试。
     *
     * @param taskIds 待重试的任务 ID 集合
     */
    fun batchRetry(taskIds: Set<Long>) {
        taskIds.forEach { retryTask(it) }
    }

    /**
     * 批量删除任务
     * 与单条删除一致：依据设置开关决定是否同时物理删除磁盘文件，
     * 逐条处理并统计失败数量，最终给出汇总提示
     *
     * 与逐条调用 deleteTask 的区别：
     * 这里只读取一次开关状态、在同一个协程内串行处理，
     * 避免批量删除时频繁切换协程上下文与重复查询配置。
     *
     * @param taskIds 待删除的任务 ID 集合
     */
    fun batchDelete(taskIds: Set<Long>) {
        viewModelScope.launch {
            // 开关状态只需读取一次，避免逐条查询设置
            val deleteFile = settingsRepository.deleteFileOnRemove.first()
            var failedCount = 0
            for (taskId in taskIds) {
                val task = repository.getTaskById(taskId)
                // 同样只对已完成任务删文件，其他状态交给下载服务的清理逻辑
                if (deleteFile && task != null && task.status == TaskStatus.COMPLETED) {
                    val result = TaskFileOps.deleteTaskFile(context, task)
                    if (result.isFailure) failedCount++
                }
                // 记录无论如何都要删除，保证批量操作不会因单条文件问题中断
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
            // 关键字为空时无法执行替换，提前拦截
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

            // 文件层的改名动作全部交给 TaskFileOps：内部按存储模式分派、单条失败不影响其余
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
                    // 改名成功：同步更新数据库中的名称与路径
                    repository.updateTaskName(outcome.taskId, renamed.outputName, renamed.savedPath)
                    successCount++
                } else if (outcome.error != null) {
                    // 有 error 且没有新名字 → 真正的失败（如替换后名称为空）
                    failedCount++
                }
                // 既无 renamed 也无 error → 该任务名不含关键字，属于「跳过」，不计入任何计数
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
            // 前缀为空时生成的名称只有序号，语义不清晰，提前拦截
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

            // 序号按传入列表顺序从 1 递增，文件层改名由 TaskFileOps 负责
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
                // 既无 renamed 也无 error → 新名与原名一致，属于「跳过」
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