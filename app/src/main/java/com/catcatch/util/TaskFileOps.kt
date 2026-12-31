package com.catcatch.util

import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.documentfile.provider.DocumentFile
import com.catcatch.domain.model.DownloadTask
import java.io.File
import java.io.IOException

/**
 * 下载任务的物理文件操作工具（全局单例）
 *
 * 统一封装两种存储模式下对「已完成任务视频文件」的操作，让上层（UI / ViewModel）
 * 不必关心文件究竟存在物理路径上还是 content URI 后面。
 *
 * 两种存储模式：
 * 1. DIRECT 模式（saveMode = 0）：文件位于公共下载目录，通过物理路径（File API）直接操作；
 * 2. SAF 模式（saveMode = 1）：文件通过 content URI 访问，借助 DocumentFile / ContentResolver 操作。
 *
 * 提供的核心能力：
 * - 文件名清洗与关键字替换（批量重命名的纯字符串计算部分）；
 * - 批量重命名（关键字替换 / 统一前缀 + 序号两种策略）；
 * - 单个任务的重命名与删除（内部自动按存储模式分派）；
 * - 裁剪标记的迁移与清理（保证重命名后断点续传的判断仍然正确）。
 *
 * 设计约定：
 * - 所有涉及磁盘的方法都返回 [Result]，调用方可据此决定是否提示用户，
 *   但无论成功与否都不影响任务记录的删除（避免出现「记录删了但文件还在」的残留）；
 * - 文件本来就不存在时统一视为「成功」：目标状态（文件不存在）已经达成；
 * - 目标文件重名时统一追加 `(1)`、`(2)` 序号，绝不覆盖用户已有视频。
 */
object TaskFileOps {

    /** 日志标签：统一过滤文件操作相关日志 */
    private const val TAG = "TaskFileOps"

    /** 文件名中不允许出现的字符（覆盖 Windows 与 Android 文件系统的非法字符，含控制字符） */
    private val ILLEGAL_NAME_CHARS = Regex("[\\\\/:*?\"<>|\\x00-\\x1f]")

    /** 视频文件常见的扩展名，用于在缺少准确路径时按扩展名逐个探测实际文件 */
    private val VIDEO_EXTENSIONS = listOf("mp4", "ts", "mkv", "webm", "flv", "mov")

    /** 文件名最大长度，避免超过文件系统单文件名长度限制 */
    private const val MAX_NAME_LENGTH = 100

    /** 文件复制时使用的缓冲区大小（256KB）：大文件复制时显著减少系统调用次数 */
    private const val COPY_BUFFER_SIZE = 256 * 1024

    /**
     * 重命名结果
     *
     * @property outputName 新的文件名（不含扩展名），需要写回任务记录
     * @property savedPath 新的实际保存路径（DIRECT 为绝对路径，SAF 为 content URI）
     */
    data class RenameResult(
        val outputName: String,
        val savedPath: String
    )

    /**
     * 清洗用户输入的文件名
     *
     * 处理步骤（顺序不可颠倒）：
     * 1. 非法字符统一替换为下划线：路径分隔符、通配符、控制字符等都会导致创建文件失败；
     * 2. 去掉首尾空白：用户误输入的前后空格在文件名中不可见但会引发困扰；
     * 3. 去掉末尾的点：Android/Linux 中末尾点虽合法，但在部分文件管理器与 Windows 传输时会异常；
     * 4. 截断到最大长度：避免超出文件系统的单文件名长度上限。
     *
     * @param raw 用户原始输入
     * @return 可直接用于文件系统的安全文件名（可能为空字符串，调用方需自行校验）
     */
    fun sanitizeBaseName(raw: String): String {
        return raw.replace(ILLEGAL_NAME_CHARS, "_")
            .trim()
            .trimEnd('.')
            .take(MAX_NAME_LENGTH)
    }

    /**
     * 获取任务文件的扩展名（不含点）
     *
     * 以「实际显示文件名」为优先来源：因为重命名只改主名不改扩展名，
     * 而实际文件名可能因转码而由 ts 变为 mp4，所以不能依赖任务创建时的格式。
     * 解析不到扩展名时默认返回 mp4（本应用最常见、兼容性最好的容器格式）。
     *
     * @param task 任务快照
     * @return 扩展名字符串（不含点）
     */
    fun currentExtension(task: DownloadTask): String {
        val ext = task.displayName.substringAfterLast('.', "")
        return ext.ifEmpty { "mp4" }
    }

    /**
     * 在文件名主名中执行关键字替换（纯字符串处理，不涉及磁盘操作）
     *
     * 供批量重命名弹窗做「替换结果预览」以及实际批量改名时复用，
     * 保证预览与最终执行结果完全一致。
     *
     * @param baseName 原始文件名主名（不含扩展名）
     * @param findText 要查找的关键字
     * @param replaceText 替换为的内容；为空表示直接删除该关键字
     * @param useRegex 是否把 findText 当作正则表达式解释
     * @return 替换后的主名；查找内容为空或正则非法时原样返回
     */
    fun replaceInBaseName(
        baseName: String,
        findText: String,
        replaceText: String,
        useRegex: Boolean
    ): String {
        // 查找内容为空时无意义，直接原样返回，避免把每个字符间隙都插入替换内容
        if (findText.isEmpty()) return baseName
        return if (useRegex) {
            // 正则替换：正则不合法时不做任何改动，避免异常向上抛出打断整批流程
            runCatching {
                Regex(findText).replace(baseName, replaceText)
            }.getOrDefault(baseName)
        } else {
            // 普通替换：按字面量忽略大小写地移除/替换关键字，更符合用户直觉
            baseName.replace(findText, replaceText, ignoreCase = true)
        }
    }

    /**
     * 批量重命名的单条执行结果
     *
     * @property taskId 任务 ID
     * @property originalName 修改前的文件名主名（用于失败时向用户指出是哪一条）
     * @property renamed 改名成功后的新名称与路径；失败或无需改名时为 null
     * @property error 失败原因；成功或无需改名时为 null
     */
    data class BatchRenameOutcome(
        val taskId: Long,
        val originalName: String,
        val renamed: RenameResult?,
        val error: String?
    )

    /**
     * 批量按关键字替换重命名
     *
     * 逐条处理传入的已完成任务：先对主名做关键字替换，名称无变化则跳过（不计入失败），
     * 有变化才真正操作磁盘文件。单条失败不影响其余任务，最终由调用方汇总提示。
     *
     * @param context 上下文
     * @param tasks 待处理的任务列表（调用方需自行过滤为已完成状态）
     * @param findText 要查找的关键字
     * @param replaceText 替换内容（为空表示删除关键字）
     * @param useRegex 是否使用正则
     * @return 逐条的执行结果
     */
    fun batchRenameByReplace(
        context: Context,
        tasks: List<DownloadTask>,
        findText: String,
        replaceText: String,
        useRegex: Boolean
    ): List<BatchRenameOutcome> {
        return tasks.map { task ->
            // 计算替换后的新主名（纯字符串运算，不会触碰磁盘）
            val newBaseName = replaceInBaseName(task.outputName, findText, replaceText, useRegex)
            // 主名无变化 → 无需改名；替换后清洗为空 → 属于异常输入，需要向用户报错
            if (newBaseName == task.outputName || sanitizeBaseName(newBaseName).isEmpty()) {
                return@map BatchRenameOutcome(
                    taskId = task.id,
                    originalName = task.outputName,
                    renamed = null,
                    // 替换后为空说明用户把整个名字都删掉了，属于需要提示的异常情况
                    error = if (sanitizeBaseName(newBaseName).isEmpty() && newBaseName != task.outputName) {
                        "替换后文件名为空"
                    } else null
                )
            }
            // 名称确实变化：执行真实的磁盘改名（失败不影响其他任务）
            val result = renameTaskFile(context, task, newBaseName)
            BatchRenameOutcome(
                taskId = task.id,
                originalName = task.outputName,
                renamed = result.getOrNull(),
                error = result.exceptionOrNull()?.message
            )
        }
    }

    /**
     * 批量统一重命名：按「前缀 + 递增序号」重排文件名
     *
     * 序号从 1 开始递增，与任务在传入列表中的顺序一致（调用方通常按列表展示顺序传入）。
     * 单条失败不影响其余任务，最终由调用方汇总提示。
     *
     * @param context 上下文
     * @param tasks 待处理的任务列表（调用方需自行过滤为已完成状态）
     * @param prefix 新文件名前缀
     * @return 逐条的执行结果
     */
    fun batchRenameSequential(
        context: Context,
        tasks: List<DownloadTask>,
        prefix: String
    ): List<BatchRenameOutcome> {
        // 前缀同样需要清洗：用户可能输入非法字符，直接拼接会导致创建文件失败
        val safePrefix = sanitizeBaseName(prefix)
        return tasks.mapIndexed { index, task ->
            // 序号从 1 开始，与列表展示顺序一致，便于用户核对
            val newBaseName = "$safePrefix${index + 1}"
            // 新名字与原名完全一致时无需改名（例如重复执行同一批改名）
            if (newBaseName == task.outputName) {
                return@mapIndexed BatchRenameOutcome(
                    taskId = task.id,
                    originalName = task.outputName,
                    renamed = null,
                    error = null
                )
            }
            val result = renameTaskFile(context, task, newBaseName)
            BatchRenameOutcome(
                taskId = task.id,
                originalName = task.outputName,
                renamed = result.getOrNull(),
                error = result.exceptionOrNull()?.message
            )
        }
    }

    /**
     * 物理删除任务对应的视频文件
     *
     * 说明：
     * - 文件本来就不存在时视为成功（任务记录仍会被删除，不会留下「幽灵任务」）；
     * - SAF 模式下若记录的单文件 URI 失效，会退化为按目录树 + 文件名查找；
     * - DIRECT 模式下删除成功后还会清理该任务残留在应用私有目录中的中转文件。
     *
     * @param context 上下文
     * @param task 目标任务
     * @return 成功表示磁盘文件已不存在；失败表示文件仍存在且删除失败
     */
    fun deleteTaskFile(context: Context, task: DownloadTask): Result<Unit> {
        return runCatching {
            if (task.saveMode == 1) {
                // ---------- SAF 模式 ----------
                val doc = findSafDocument(context, task)
                if (doc != null && doc.exists()) {
                    // DocumentFile.delete 内部调用 DocumentsContract.deleteDocument，
                    // 部分提供方（如只读授权的目录）会返回 false，此时必须抛出异常让上层感知
                    if (!doc.delete()) throw IOException("SAF 文件删除失败：${doc.name}")
                    Log.i(TAG, "[${task.id}] 已删除 SAF 文件: ${doc.name}")
                } else {
                    Log.w(TAG, "[${task.id}] SAF 文件不存在，跳过删除")
                }
            } else {
                // ---------- DIRECT 模式 ----------
                val file = resolveLocalFile(task)
                if (file != null) {
                    // 先清理裁剪标记，避免删除视频后留下孤立的标记文件占用缓存
                    clearTrimMarker(context, file)
                    if (!file.delete()) throw IOException("文件删除失败：${file.name}")
                    Log.i(TAG, "[${task.id}] 已删除本地文件: ${file.absolutePath}")
                } else {
                    Log.w(TAG, "[${task.id}] 本地文件不存在，跳过删除")
                }
                // 清理该任务可能残留在应用私有目录中的中转文件（转码产物、下载临时文件等）
                cleanCacheLeftovers(context, task)
            }
        }
    }

    /**
     * 重命名任务对应的视频文件
     *
     * 扩展名保持不变，只修改文件主名；目标名冲突时自动追加 (1)、(2) 等序号，
     * 绝不覆盖同一目录下已有的视频。重命名成功后返回新的文件名与实际路径，调用方需写回任务记录。
     *
     * @param context 上下文
     * @param task 目标任务
     * @param rawNewName 用户输入的新文件名（不含扩展名，允许带非法字符，内部会清洗）
     * @return 成功时携带新的主名与保存路径；失败时携带具体原因
     */
    fun renameTaskFile(context: Context, task: DownloadTask, rawNewName: String): Result<RenameResult> {
        // 先清洗用户输入：非法字符、首尾空白、末尾点、超长等都在这里处理
        val newBaseName = sanitizeBaseName(rawNewName)
        // 清洗后为空说明用户输入全是非法字符或纯空白，无法作为文件名
        if (newBaseName.isEmpty()) {
            return Result.failure(IllegalArgumentException("文件名不能为空"))
        }
        return runCatching {
            // 按存储模式分派：SAF 走 DocumentFile，DIRECT 走 File API
            if (task.saveMode == 1) {
                renameSafFile(context, task, newBaseName)
            } else {
                renameLocalFile(context, task, newBaseName)
            }
        }
    }

    // ==================== DIRECT 模式实现 ====================

    /**
     * 定位任务对应的本地视频文件
     *
     * 数据库中的路径可能因用户手动移动文件、系统清理、早期版本记录不完整等原因失效，
     * 因此按可靠性从高到低做三级探测：
     * 1. 任务记录中的绝对路径（最可靠，命中率最高）；
     * 2. 「输出目录 + 输出名 + 各候选扩展名」逐个拼接探测（应对扩展名与记录不一致）；
     * 3. 目录内按主名匹配兜底（应对系统自动追加了 `(1)` 之类序号的情况）。
     *
     * @param task 任务快照
     * @return 命中的文件；三级探测都失败时返回 null
     */
    private fun resolveLocalFile(task: DownloadTask): File? {
        // 1. 任务记录中的绝对路径最可靠：以 "/" 开头才说明是真实物理路径（而非 content URI）
        val saved = task.savedPath.takeIf { it.startsWith("/") }?.let { File(it) }
        if (saved != null && saved.exists() && saved.isFile) return saved

        // 2. 按「下载目录 + 输出名 + 各候选扩展名」拼接探测
        val dir = File(task.outputDir)
        if (dir.isDirectory) {
            for (ext in VIDEO_EXTENSIONS) {
                val candidate = File(dir, "${task.outputName}.$ext")
                if (candidate.exists() && candidate.isFile) return candidate
            }
            // 3. 兜底：目录内主名匹配的文件（应对系统自动追加序号、扩展名被改的情况）
            dir.listFiles()?.firstOrNull { it.isFile && it.nameWithoutExtension == task.outputName }
                ?.let { return it }
        }
        // 全部探测失败：文件确实已不存在（可能被用户手动删除）
        return null
    }

    /**
     * 本地文件重命名（DIRECT 模式）
     *
     * 流程：
     * 1. 定位源文件并解析扩展名（扩展名保持不变）；
     * 2. 若目标名已被占用，循环追加 `(1)`、`(2)`… 直到不冲突；
     * 3. 优先用 `renameTo`（同分区时是原子的元数据操作，几乎零开销）；
     * 4. `renameTo` 失败（跨分区或被占用）时退化为「复制 → 大小校验 → 删除源文件」，
     *    复制后校验大小是必要的：中途空间不足会得到半截文件，必须识别并回滚；
     * 5. 迁移裁剪标记，保证重命名后断点续传仍能识别已裁剪的时长。
     *
     * @param context 上下文
     * @param task 目标任务
     * @param newBaseName 清洗后的新主名
     * @return 新的主名与实际绝对路径
     * @throws IOException 源文件不存在、目录不可定位、复制失败等情况
     */
    private fun renameLocalFile(context: Context, task: DownloadTask, newBaseName: String): RenameResult {
        val source = resolveLocalFile(task) ?: throw IOException("文件不存在，无法重命名")
        // 扩展名以磁盘上的实际文件为准，记录中的可能已过时
        val ext = source.extension.ifEmpty { currentExtension(task) }
        val dir = source.parentFile ?: throw IOException("无法定位文件所在目录")

        // 目标文件名冲突时追加序号，避免覆盖已有视频（首次尝试不带序号）
        var target = File(dir, "$newBaseName.$ext")
        var counter = 1
        // 注意排除「目标就是源文件自身」的情况，否则会误判为冲突并无限追加序号
        while (target.exists() && target.absolutePath != source.absolutePath) {
            target = File(dir, "$newBaseName($counter).$ext")
            counter++
        }

        // 新名字与旧文件完全一致时无需任何磁盘操作，直接返回现状
        if (target.absolutePath != source.absolutePath) {
            val renamed = source.renameTo(target)
            if (!renamed) {
                // 跨分区或文件被占用时，先完整复制再删除源文件
                Log.w(TAG, "[${task.id}] renameTo 失败，改为复制后删除: ${source.name}")
                source.inputStream().use { input ->
                    target.outputStream().use { output -> input.copyTo(output, bufferSize = COPY_BUFFER_SIZE) }
                }
                // 大小校验：不一致说明复制被中断（多为空间不足），删除残留文件并抛错回滚
                if (target.length() != source.length()) {
                    target.delete()
                    throw IOException("复制文件失败，大小校验不通过")
                }
                // 复制成功后才删除源文件，保证任何时刻至少有一份完整数据
                source.delete()
            }
            // 裁剪标记以绝对路径为键，重命名后路径变化，必须把标记迁移到新路径
            moveTrimMarker(context, source, target)
            Log.i(TAG, "[${task.id}] 重命名成功: ${source.name} → ${target.name}")
        }

        return RenameResult(target.nameWithoutExtension, target.absolutePath)
    }

    /**
     * 清理任务在应用私有目录中可能残留的中转文件
     *
     * 场景：任务曾经历「下载分片 → 合并 TS → 转码 MP4」流程，
     * 成品已复制到用户目录后，中间产物可能因异常退出而残留。
     * 这里按「同名 + 各候选扩展名」逐个尝试删除，避免这些文件长期占用缓存空间。
     *
     * @param context 上下文
     * @param task 目标任务
     */
    private fun cleanCacheLeftovers(context: Context, task: DownloadTask) {
        val dirs = listOfNotNull(
            // 转码/分片临时目录（外部专属目录）
            context.getExternalFilesDir("transcode"),
            // 兜底下载目录（内部缓存）
            File(context.cacheDir, "downloads")
        )
        for (dir in dirs) {
            for (ext in VIDEO_EXTENSIONS) {
                val leftover = File(dir, "${task.outputName}.$ext")
                // 存在才删，避免无意义的系统调用与日志
                if (leftover.exists()) leftover.delete()
            }
        }
    }

    // ==================== SAF 模式实现 ====================

    /**
     * 在 SAF 存储中查找任务对应的文档
     *
     * SAF 的授权可能变化（用户撤销授权、目录被移动、任务记录中的 URI 失效），
     * 因此按可靠性从高到低做三级查找：
     * 1. `savedPath` 本身就是单文档 URI（正常情况，命中率最高）；
     * 2. 在任务记录的目录树（tree URI）中按候选文件名查找；
     * 3. 遍历应用已持久化的所有目录授权兜底（应对任务记录的 tree URI 失效）。
     *
     * @param context 上下文
     * @param task 目标任务
     * @return 命中的 DocumentFile；全部失败时返回 null
     */
    private fun findSafDocument(context: Context, task: DownloadTask): DocumentFile? {
        // 1. savedPath 就是文档 URI（正常情况）
        if (task.savedPath.startsWith("content://")) {
            val doc = DocumentFile.fromSingleUri(context, Uri.parse(task.savedPath))
            if (doc != null && doc.exists()) return doc
        }

        // 候选文件名列表：覆盖记录扩展名、mp4、ts 等可能形态
        val candidateNames = candidateFileNames(task)

        // 2. 在任务记录的下载目录树中查找
        val safDir = safDirectory(context, task)
        findInDirectory(safDir, candidateNames)?.let { return it }

        // 3. 遍历已持久化的目录授权兜底（应对任务记录中的 tree URI 失效）
        for (permission in context.contentResolver.persistedUriPermissions) {
            // 只使用有读权限的授权：无读权限连列目录都会失败
            if (!permission.isReadPermission) continue
            // 个别提供方在 URI 失效时 fromTreeUri 会抛异常，这里用 runCatching 静默跳过
            val dir = runCatching { DocumentFile.fromTreeUri(context, permission.uri) }.getOrNull()
            findInDirectory(dir, candidateNames)?.let { return it }
        }
        return null
    }

    /**
     * 获取任务对应的 SAF 目录（仅当 outputDir 是 tree URI 时有效）
     *
     * 注意：SAF 中「目录」必须通过 tree URI 访问，单文档 URI 无法列目录，
     * 因此任务记录里若只存了文档 URI，这里会返回 null，由上层走降级逻辑。
     *
     * @param context 上下文
     * @param task 目标任务
     * @return 目录对应的 DocumentFile；outputDir 不是 tree URI 或解析失败时为 null
     */
    private fun safDirectory(context: Context, task: DownloadTask): DocumentFile? {
        // outputDir 不是 content URI（例如 DIRECT 模式残留记录）→ 无法作为 SAF 目录
        if (!task.outputDir.startsWith("content://")) return null
        return runCatching { DocumentFile.fromTreeUri(context, Uri.parse(task.outputDir)) }.getOrNull()
    }

    /**
     * 在指定 SAF 目录中查找目标文件
     *
     * 匹配策略分两级：
     * 1. 精确匹配候选文件名列表（命中即返回，最可靠）；
     * 2. 主名前缀兜底匹配：系统保存同名文件时会追加 `(1)` 或 `.1` 等后缀，
     *    因此用 `名字.` / `名字(` 前缀判断即可覆盖这些变体。
     *
     * @param dir 目标目录；为 null 或不是目录时直接返回 null
     * @param names 候选文件名列表
     * @return 命中的 DocumentFile；未命中返回 null
     */
    private fun findInDirectory(dir: DocumentFile?, names: List<String>): DocumentFile? {
        if (dir == null || !dir.isDirectory) return null
        // 只考虑文件条目：目录不可能是我们要找的视频
        val files = dir.listFiles().filter { it.isFile }
        // 精确匹配优先级最高
        files.firstOrNull { it.name in names }?.let { return it }
        // 前缀兜底：系统可能为同名文件追加序号，因此比较主名而非完整文件名
        val baseNames = names.map { it.substringBeforeLast('.') }
        return files.firstOrNull { file ->
            val name = file.name ?: return@firstOrNull false
            baseNames.any { name.startsWith("$it.") || name.startsWith("$it(") }
        }
    }

    /**
     * 生成候选文件名列表（含各种可能的扩展名）
     *
     * 覆盖三类可能：记录扩展名对应的完整名、仅扩展名的畸形记录（防御历史脏数据）、
     * 以及最常见的 mp4 / ts 两种形态。最后去重避免重复探测。
     *
     * @param task 目标任务
     * @return 去重后的候选文件名列表
     */
    private fun candidateFileNames(task: DownloadTask): List<String> {
        val ext = currentExtension(task)
        return listOf(
            "${task.outputName}.$ext",
            // 防御历史脏数据：outputName 可能为空，此时文件名为纯扩展名
            "$ext",
            "${task.outputName}.mp4",
            "${task.outputName}.ts"
        ).distinct()
    }

    /**
     * SAF 文件重命名（SAF 模式）
     *
     * 流程：
     * 1. 定位源文档并解析扩展名（扩展名保持不变）；
     * 2. 目标名冲突时循环追加 `(1)`、`(2)`… 序号，绝不覆盖同目录其他视频；
     * 3. 优先用 `DocumentFile.renameTo`（就地改名，URI 保持不变，开销最小）；
     * 4. 部分提供方（如系统 Downloads 目录）不支持改名，退化为
     *    「新建目标文档 → 流式复制内容 → 删除原文档」；
     *    复制中途失败时删除半截目标文件，保证原文件不受影响。
     *
     * @param context 上下文
     * @param task 目标任务
     * @param newBaseName 清洗后的新主名
     * @return 新的主名与新文档的 content URI
     * @throws IOException 源文件不存在、目录不可用、创建或复制失败等情况
     */
    private fun renameSafFile(context: Context, task: DownloadTask, newBaseName: String): RenameResult {
        val source = findSafDocument(context, task) ?: throw IOException("文件不存在，无法重命名")
        // 扩展名以文档实际名字为准，取不到时退回任务记录推断
        val ext = source.name?.substringAfterLast('.', "")?.takeIf { it.isNotEmpty() }
            ?: currentExtension(task)
        val dir = safDirectory(context, task)

        // 目标名冲突时追加序号，避免覆盖同一目录下的其他视频
        var targetName = "$newBaseName.$ext"
        var counter = 1
        // 排除「目标名就是当前名」的情况，否则会把自身误判为冲突
        while (dir?.findFile(targetName)?.exists() == true && source.name != targetName) {
            targetName = "$newBaseName($counter).$ext"
            counter++
        }

        // 名称完全一致时直接返回当前状态，省去无意义的提供方调用
        if (source.name == targetName) {
            return RenameResult(newBaseName, source.uri.toString())
        }

        // 优先尝试就地改名（保留原 URI，不产生额外 IO）
        val renamed = runCatching { source.renameTo(targetName) }.getOrDefault(false)
        if (renamed) {
            Log.i(TAG, "[${task.id}] SAF 重命名成功: ${source.name} → $targetName")
            return RenameResult(newBaseName, source.uri.toString())
        }

        // 退化为复制后删除：要求能找到所属目录（createFile 必须基于目录）
        Log.w(TAG, "[${task.id}] SAF renameTo 失败，改为复制后删除")
        if (dir == null) throw IOException("SAF 目录不可用，无法重命名")
        val target = dir.createFile(mimeTypeOf(ext), targetName)
            ?: throw IOException("无法创建目标文件：$targetName")
        try {
            // 流式复制：不把整个视频读进内存，适合大文件
            context.contentResolver.openInputStream(source.uri)?.use { input ->
                context.contentResolver.openOutputStream(target.uri)?.use { output ->
                    input.copyTo(output, bufferSize = COPY_BUFFER_SIZE)
                }
            } ?: throw IOException("无法读取源文件内容")
        } catch (e: Exception) {
            // 复制过程中失败时清理半截文件，保持原文件不变（避免用户同时丢失新旧两份）
            runCatching { target.delete() }
            throw e
        }
        // 复制成功后才删除原文档
        source.delete()
        Log.i(TAG, "[${task.id}] SAF 复制重命名完成: $targetName")
        return RenameResult(newBaseName, target.uri.toString())
    }

    /**
     * 根据扩展名推断 MIME 类型，用于 SAF 创建文件
     *
     * SAF 创建文件时必须指定 MIME 类型，提供方会据此决定文件的默认打开方式；
     * 未知扩展名统一使用 `application/octet-stream`（二进制流）兜底。
     *
     * @param ext 扩展名（不含点，大小写不敏感）
     * @return 对应的 MIME 类型字符串
     */
    private fun mimeTypeOf(ext: String): String = when (ext.lowercase()) {
        "mp4" -> "video/mp4"
        "ts" -> "video/mp2t"
        "mkv" -> "video/x-matroska"
        "webm" -> "video/webm"
        "flv" -> "video/x-flv"
        "mov" -> "video/quicktime"
        else -> "application/octet-stream"
    }

    // ==================== 裁剪标记维护 ====================

    /**
     * 计算裁剪标记文件路径
     *
     * 裁剪标记用于记录「该视频已应用过多长时间的裁剪/剪辑」，
     * 断点续传与二次裁剪时需要据此判断，避免重复处理。
     *
     * 命名策略：以视频绝对路径的 SHA-256 摘要作为文件名（存于 `cacheDir/trim_markers`）。
     * 选择摘要而非原始路径的原因：
     * 1. 原始路径含 `/`、空格、中文等字符，直接作为文件名需要额外转义；
     * 2. 摘要长度固定，不会触碰文件名长度上限；
     * 3. 与 DownloadService 中的实现保持一致，保证下载侧与重命名侧读写同一份标记。
     *
     * @param context 上下文
     * @param videoFile 视频文件
     * @return 该视频对应的标记文件（目录不存在时会自动创建，但文件本身不一定存在）
     */
    private fun trimMarkerFile(context: Context, videoFile: File): File {
        // 计算 SHA-256 摘要并按十六进制拼接为文件名
        val key = java.security.MessageDigest.getInstance("SHA-256")
            .digest(videoFile.absolutePath.toByteArray())
            .joinToString("") { "%02x".format(it) }
        // 标记统一存放在私有缓存目录下的独立子目录，便于清理缓存时一并回收
        val dir = File(context.cacheDir, "trim_markers")
        if (!dir.exists()) dir.mkdirs()
        return File(dir, "$key.txt")
    }

    /**
     * 把裁剪标记从旧路径迁移到新路径
     *
     * 必要性：标记以「文件绝对路径的摘要」为键，重命名后路径变化，旧标记将再也无法命中。
     * 若不迁移，重试下载时会误判为「尚未裁剪」从而重复裁剪，导致视频时长错误。
     * 整个过程用 runCatching 包裹：标记只是优化信息，迁移失败不应让重命名操作整体失败。
     *
     * @param context 上下文
     * @param oldFile 重命名前的文件
     * @param newFile 重命名后的文件
     */
    private fun moveTrimMarker(context: Context, oldFile: File, newFile: File) {
        runCatching {
            val oldMarker = trimMarkerFile(context, oldFile)
            // 没有旧标记说明该文件从未被裁剪，无需迁移
            if (!oldMarker.exists()) return@runCatching
            val newMarker = trimMarkerFile(context, newFile)
            // 复制内容到新键位置，成功后删除旧标记，避免残留
            oldMarker.copyTo(newMarker, overwrite = true)
            oldMarker.delete()
        }
    }

    /**
     * 清除指定文件的裁剪标记
     *
     * 在删除视频文件前调用，避免删除视频后留下孤立的标记文件长期占用缓存。
     * 用 runCatching 包裹：标记清理失败不应阻断文件删除主流程。
     *
     * @param context 上下文
     * @param videoFile 视频文件
     */
    private fun clearTrimMarker(context: Context, videoFile: File) {
        runCatching { trimMarkerFile(context, videoFile).delete() }
    }
}