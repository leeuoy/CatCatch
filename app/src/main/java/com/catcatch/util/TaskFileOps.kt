package com.catcatch.util

import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.documentfile.provider.DocumentFile
import com.catcatch.domain.model.DownloadTask
import java.io.File
import java.io.IOException

/**
 * 下载任务的物理文件操作工具
 *
 * 统一封装两种存储模式下对已下载视频文件的操作：
 * 1. DIRECT 模式（saveMode=0）：文件位于公共下载目录，通过物理路径直接操作
 * 2. SAF 模式（saveMode=1）：文件通过 content URI 访问，借助 DocumentFile 操作
 *
 * 所有方法都返回 Result，调用方可据此决定是否提示用户，但无论成功与否都不影响任务记录的删除。
 */
object TaskFileOps {

    private const val TAG = "TaskFileOps"

    /** 文件名中不允许出现的字符（覆盖 Windows 与 Android 文件系统的非法字符） */
    private val ILLEGAL_NAME_CHARS = Regex("[\\\\/:*?\"<>|\\x00-\\x1f]")

    /** 视频文件常见的扩展名，用于定位任务对应的实际文件 */
    private val VIDEO_EXTENSIONS = listOf("mp4", "ts", "mkv", "webm", "flv", "mov")

    /** 文件名最大长度，避免超过文件系统限制 */
    private const val MAX_NAME_LENGTH = 100

    /**
     * 重命名结果
     * @param outputName 新的文件名（不含扩展名），需要写回任务记录
     * @param savedPath 新的实际保存路径（DIRECT 为绝对路径，SAF 为 content URI）
     */
    data class RenameResult(
        val outputName: String,
        val savedPath: String
    )

    /**
     * 清洗用户输入的文件名
     * 过滤非法字符、去掉首尾空白与末尾的点，并限制长度
     * @param raw 用户原始输入
     * @return 可直接用于文件系统的安全文件名（可能为空，调用方需校验）
     */
    fun sanitizeBaseName(raw: String): String {
        return raw.replace(ILLEGAL_NAME_CHARS, "_")
            .trim()
            .trimEnd('.')
            .take(MAX_NAME_LENGTH)
    }

    /**
     * 获取任务文件的扩展名（不含点）
     * 优先从实际显示文件名中解析，解析不到时默认 mp4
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
        if (findText.isEmpty()) return baseName
        return if (useRegex) {
            // 正则替换：正则不合法时不做任何改动，避免异常向上抛出打断批量流程
            runCatching {
                Regex(findText).replace(baseName, replaceText)
            }.getOrDefault(baseName)
        } else {
            // 普通替换：按字面量忽略大小写地移除/替换关键字
            baseName.replace(findText, replaceText, ignoreCase = true)
        }
    }

    /**
     * 批量重命名的单条执行结果
     * @param taskId 任务 ID
     * @param originalName 修改前的文件名主名
     * @param renamed 改名成功后的新名称与路径；失败时为 null
     * @param error 失败原因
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
            // 计算替换后的新主名；无变化时直接跳过，避免无意义的磁盘操作
            val newBaseName = replaceInBaseName(task.outputName, findText, replaceText, useRegex)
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
        val safePrefix = sanitizeBaseName(prefix)
        return tasks.mapIndexed { index, task ->
            val newBaseName = "$safePrefix${index + 1}"
            // 新名字与原名完全一致时无需改名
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
     * - 文件本来就不存在时视为成功（任务记录仍会被删除，不会留下"幽灵任务"）
     * - SAF 模式下同时清理该文件可能残留的裁剪标记
     *
     * @return 成功表示磁盘文件已不存在；失败表示文件仍存在且删除失败
     */
    fun deleteTaskFile(context: Context, task: DownloadTask): Result<Unit> {
        return runCatching {
            if (task.saveMode == 1) {
                // ---------- SAF 模式 ----------
                val doc = findSafDocument(context, task)
                if (doc != null && doc.exists()) {
                    // DocumentFile.delete 内部调用 DocumentsContract.deleteDocument
                    if (!doc.delete()) throw IOException("SAF 文件删除失败：${doc.name}")
                    Log.i(TAG, "[${task.id}] 已删除 SAF 文件: ${doc.name}")
                } else {
                    Log.w(TAG, "[${task.id}] SAF 文件不存在，跳过删除")
                }
            } else {
                // ---------- DIRECT 模式 ----------
                val file = resolveLocalFile(task)
                if (file != null) {
                    // 先清理裁剪标记，避免删除后留下孤立的标记文件
                    clearTrimMarker(context, file)
                    if (!file.delete()) throw IOException("文件删除失败：${file.name}")
                    Log.i(TAG, "[${task.id}] 已删除本地文件: ${file.absolutePath}")
                } else {
                    Log.w(TAG, "[${task.id}] 本地文件不存在，跳过删除")
                }
                // 清理该任务可能残留在应用私有目录中的中转文件
                cleanCacheLeftovers(context, task)
            }
        }
    }

    /**
     * 重命名任务对应的视频文件
     *
     * 扩展名保持不变，只修改文件主名；目标名冲突时自动追加 (1)、(2) 等序号。
     * 重命名成功后返回新的文件名与实际路径，调用方需写回任务记录。
     *
     * @param rawNewName 用户输入的新文件名（不含扩展名，允许带非法字符，内部会清洗）
     */
    fun renameTaskFile(context: Context, task: DownloadTask, rawNewName: String): Result<RenameResult> {
        val newBaseName = sanitizeBaseName(rawNewName)
        if (newBaseName.isEmpty()) {
            return Result.failure(IllegalArgumentException("文件名不能为空"))
        }
        return runCatching {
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
     * 依次尝试：任务记录的实际路径 → 目录 + 输出名拼接 → 目录内按文件名前缀兜底
     */
    private fun resolveLocalFile(task: DownloadTask): File? {
        // 1. 任务记录中的绝对路径最可靠
        val saved = task.savedPath.takeIf { it.startsWith("/") }?.let { File(it) }
        if (saved != null && saved.exists() && saved.isFile) return saved

        // 2. 按「下载目录 + 输出名 + 各候选扩展名」拼接
        val dir = File(task.outputDir)
        if (dir.isDirectory) {
            for (ext in VIDEO_EXTENSIONS) {
                val candidate = File(dir, "${task.outputName}.$ext")
                if (candidate.exists() && candidate.isFile) return candidate
            }
            // 3. 兜底：目录内主名匹配的文件（应对系统自动追加序号的情况）
            dir.listFiles()?.firstOrNull { it.isFile && it.nameWithoutExtension == task.outputName }
                ?.let { return it }
        }
        return null
    }

    /**
     * 本地文件重命名
     * 同一分区内直接 renameTo；跨分区时退化为「复制到新文件 → 校验大小 → 删除旧文件」
     */
    private fun renameLocalFile(context: Context, task: DownloadTask, newBaseName: String): RenameResult {
        val source = resolveLocalFile(task) ?: throw IOException("文件不存在，无法重命名")
        val ext = source.extension.ifEmpty { currentExtension(task) }
        val dir = source.parentFile ?: throw IOException("无法定位文件所在目录")

        // 目标文件名冲突时追加序号，避免覆盖已有视频
        var target = File(dir, "$newBaseName.$ext")
        var counter = 1
        while (target.exists() && target.absolutePath != source.absolutePath) {
            target = File(dir, "$newBaseName($counter).$ext")
            counter++
        }

        // 新名字与旧文件完全一致时无需任何操作
        if (target.absolutePath != source.absolutePath) {
            val renamed = source.renameTo(target)
            if (!renamed) {
                // 跨分区或文件被占用时，先完整复制再删除源文件
                Log.w(TAG, "[${task.id}] renameTo 失败，改为复制后删除: ${source.name}")
                source.inputStream().use { input ->
                    target.outputStream().use { output -> input.copyTo(output, bufferSize = 256 * 1024) }
                }
                if (target.length() != source.length()) {
                    target.delete()
                    throw IOException("复制文件失败，大小校验不通过")
                }
                source.delete()
            }
            // 裁剪标记以绝对路径为键，重命名后需要迁移到新路径
            moveTrimMarker(context, source, target)
            Log.i(TAG, "[${task.id}] 重命名成功: ${source.name} → ${target.name}")
        }

        return RenameResult(target.nameWithoutExtension, target.absolutePath)
    }

    /**
     * 清理任务在应用私有目录中可能残留的中转文件
     * 包括转码临时目录与下载缓存目录中同名的视频
     */
    private fun cleanCacheLeftovers(context: Context, task: DownloadTask) {
        val dirs = listOfNotNull(
            context.getExternalFilesDir("transcode"),
            File(context.cacheDir, "downloads")
        )
        for (dir in dirs) {
            for (ext in VIDEO_EXTENSIONS) {
                val leftover = File(dir, "${task.outputName}.$ext")
                if (leftover.exists()) leftover.delete()
            }
        }
    }

    // ==================== SAF 模式实现 ====================

    /**
     * 在 SAF 存储中查找任务对应的文档
     * 依次尝试：savedPath 文档 URI → outputDir 目录树 → 已持久化的目录授权
     */
    private fun findSafDocument(context: Context, task: DownloadTask): DocumentFile? {
        // 1. savedPath 就是文档 URI（正常情况）
        if (task.savedPath.startsWith("content://")) {
            val doc = DocumentFile.fromSingleUri(context, Uri.parse(task.savedPath))
            if (doc != null && doc.exists()) return doc
        }

        val candidateNames = candidateFileNames(task)

        // 2. 在任务记录的下载目录树中查找
        val safDir = safDirectory(context, task)
        findInDirectory(safDir, candidateNames)?.let { return it }

        // 3. 遍历已持久化的目录授权兜底（应对任务记录中的 tree URI 失效）
        for (permission in context.contentResolver.persistedUriPermissions) {
            if (!permission.isReadPermission) continue
            val dir = runCatching { DocumentFile.fromTreeUri(context, permission.uri) }.getOrNull()
            findInDirectory(dir, candidateNames)?.let { return it }
        }
        return null
    }

    /**
     * 获取任务对应的 SAF 目录（仅当 outputDir 是 tree URI 时有效）
     */
    private fun safDirectory(context: Context, task: DownloadTask): DocumentFile? {
        if (!task.outputDir.startsWith("content://")) return null
        return runCatching { DocumentFile.fromTreeUri(context, Uri.parse(task.outputDir)) }.getOrNull()
    }

    /**
     * 在指定 SAF 目录中查找目标文件
     * 先做精确匹配，再按主名前缀兜底匹配
     */
    private fun findInDirectory(dir: DocumentFile?, names: List<String>): DocumentFile? {
        if (dir == null || !dir.isDirectory) return null
        val files = dir.listFiles().filter { it.isFile }
        // 精确匹配优先级最高
        files.firstOrNull { it.name in names }?.let { return it }
        // 前缀兜底：系统可能为同名文件追加序号
        val baseNames = names.map { it.substringBeforeLast('.') }
        return files.firstOrNull { file ->
            val name = file.name ?: return@firstOrNull false
            baseNames.any { name.startsWith("$it.") || name.startsWith("$it(") }
        }
    }

    /**
     * 生成候选文件名列表（含各种可能的扩展名）
     */
    private fun candidateFileNames(task: DownloadTask): List<String> {
        val ext = currentExtension(task)
        return listOf(
            "${task.outputName}.$ext",
            "$ext",
            "${task.outputName}.mp4",
            "${task.outputName}.ts"
        ).distinct()
    }

    /**
     * SAF 文件重命名
     * 优先使用 DocumentFile.renameTo；部分提供方（如系统下载目录）不支持改名时，
     * 退化为「新建目标文档 → 复制内容 → 删除原文档」的等价实现
     */
    private fun renameSafFile(context: Context, task: DownloadTask, newBaseName: String): RenameResult {
        val source = findSafDocument(context, task) ?: throw IOException("文件不存在，无法重命名")
        val ext = source.name?.substringAfterLast('.', "")?.takeIf { it.isNotEmpty() }
            ?: currentExtension(task)
        val dir = safDirectory(context, task)

        // 目标名冲突时追加序号，避免覆盖同一目录下的其他视频
        var targetName = "$newBaseName.$ext"
        var counter = 1
        while (dir?.findFile(targetName)?.exists() == true && source.name != targetName) {
            targetName = "$newBaseName($counter).$ext"
            counter++
        }

        // 名称完全一致时直接返回当前状态
        if (source.name == targetName) {
            return RenameResult(newBaseName, source.uri.toString())
        }

        // 优先尝试就地改名（保留原 URI）
        val renamed = runCatching { source.renameTo(targetName) }.getOrDefault(false)
        if (renamed) {
            Log.i(TAG, "[${task.id}] SAF 重命名成功: ${source.name} → $targetName")
            return RenameResult(newBaseName, source.uri.toString())
        }

        // 退化为复制后删除：要求能找到所属目录
        Log.w(TAG, "[${task.id}] SAF renameTo 失败，改为复制后删除")
        if (dir == null) throw IOException("SAF 目录不可用，无法重命名")
        val target = dir.createFile(mimeTypeOf(ext), targetName)
            ?: throw IOException("无法创建目标文件：$targetName")
        try {
            context.contentResolver.openInputStream(source.uri)?.use { input ->
                context.contentResolver.openOutputStream(target.uri)?.use { output ->
                    input.copyTo(output, bufferSize = 256 * 1024)
                }
            } ?: throw IOException("无法读取源文件内容")
        } catch (e: Exception) {
            // 复制过程中失败时清理半截文件，保持原文件不变
            runCatching { target.delete() }
            throw e
        }
        source.delete()
        Log.i(TAG, "[${task.id}] SAF 复制重命名完成: $targetName")
        return RenameResult(newBaseName, target.uri.toString())
    }

    /**
     * 根据扩展名推断 MIME 类型，用于 SAF 创建文件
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
     * 标记存放在应用私有缓存目录，以视频绝对路径的 SHA-256 摘要为文件名，
     * 与 DownloadService 中的实现保持一致，保证下载与重命名两侧读写同一份标记
     */
    private fun trimMarkerFile(context: Context, videoFile: File): File {
        val key = java.security.MessageDigest.getInstance("SHA-256")
            .digest(videoFile.absolutePath.toByteArray())
            .joinToString("") { "%02x".format(it) }
        val dir = File(context.cacheDir, "trim_markers")
        if (!dir.exists()) dir.mkdirs()
        return File(dir, "$key.txt")
    }

    /**
     * 把裁剪标记从旧路径迁移到新路径
     * 重命名后文件内容未变，已应用的裁剪时长仍需保留，否则重试下载时会误判并重新下载
     */
    private fun moveTrimMarker(context: Context, oldFile: File, newFile: File) {
        runCatching {
            val oldMarker = trimMarkerFile(context, oldFile)
            if (!oldMarker.exists()) return@runCatching
            val newMarker = trimMarkerFile(context, newFile)
            oldMarker.copyTo(newMarker, overwrite = true)
            oldMarker.delete()
        }
    }

    /**
     * 清除指定文件的裁剪标记
     */
    private fun clearTrimMarker(context: Context, videoFile: File) {
        runCatching { trimMarkerFile(context, videoFile).delete() }
    }
}