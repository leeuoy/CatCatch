package com.catcatch.util

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.util.Log
import java.io.File

/**
 * .nomedia 标记文件操作工具
 *
 * 作用：在下载目录写入名为 .nomedia 的空文件，使 Android 媒体扫描器
 * （MediaProvider / 相册）跳过该目录，目录内的视频不会被自动收录。
 *
 * 需要同时覆盖两种存储模式：
 * 1. DIRECT 模式：下载目录是普通物理路径（如 /storage/emulated/0/Download/CatCatch），
 *    直接使用 java.io.File 写入。注意 Android 11+ 且 targetSdk >= 30 时，
 *    应用对公共目录的物理写入会被系统拒绝，此时会返回失败并给出提示。
 * 2. SAF 模式：下载目录是用户通过系统目录选择器授权的目录树（content:// 开头的 tree URI），
 *    必须通过 DocumentsContract 创建文档，不能用 File API。
 *
 * 之所以把两种模式收敛到一个工具类，是因为历史上 ViewModel 与 DownloadService
 * 各自实现了一份逻辑，判断条件不一致，导致「勾选了开关却没有生成文件」。
 */
object NoMediaHelper {

    /** 标记文件名，以点号开头，媒体扫描器会跳过包含该文件的目录 */
    const val FILE_NAME = ".nomedia"

    private const val TAG = "NoMediaHelper"

    /** 创建文档时使用的 MIME 类型：使用二进制类型可避免系统为文件名追加 .txt 之类的扩展名 */
    private const val MIME_BINARY = "application/octet-stream"

    /**
     * .nomedia 操作结果
     *
     * 之所以不用 Boolean，是因为「创建失败」的常见原因是权限模型差异
     * （例如 Android 11+ 公共目录不可物理写入），UI 需要把原因直接展示给用户，
     * 引导其改用目录选择器授权，而不是只弹一句「操作失败」。
     *
     * @property success 是否达成目标状态（创建成功 / 确认已不存在）
     * @property target 实际操作的目标位置（物理路径或 SAF 目录 URI），用于日志与提示
     * @property message 人类可读的结果说明，失败时包含失败原因
     */
    data class Result(
        val success: Boolean,
        val target: String,
        val message: String
    )

    /**
     * 判断字符串是否为 SAF 目录树 URI
     * @param uri 待判断的字符串，可为 null
     * @return true 表示是 content:// 形式的授权目录
     */
    fun isSafUri(uri: String?): Boolean = uri != null && uri.startsWith("content://")

    /**
     * 统一入口：按存储模式在指定目录创建或删除 .nomedia
     * @param context 上下文，用于访问 ContentResolver
     * @param dirUri SAF 目录树 URI 字符串；非 SAF 模式传 null
     * @param dirPath 物理目录路径；SAF 模式下仅用于展示，可传 null
     * @param create true 表示创建 .nomedia，false 表示删除
     */
    fun apply(context: Context, dirUri: String?, dirPath: String?, create: Boolean): Result {
        return if (isSafUri(dirUri)) {
            // 有授权目录树时一律走 SAF 分支，优先使用授权目录而不是物理路径
            applySaf(context, Uri.parse(dirUri!!), create)
        } else {
            applyDirect(dirPath, create)
        }
    }

    /**
     * DIRECT 模式：直接对物理目录执行创建/删除
     * @param dirPath 物理目录路径
     * @param create true 创建，false 删除
     */
    private fun applyDirect(dirPath: String?, create: Boolean): Result {
        if (dirPath.isNullOrBlank()) {
            return Result(false, "", "下载目录为空，无法处理 .nomedia")
        }
        val dir = File(dirPath)
        // 目录必须真实存在，否则无法在其中创建标记文件
        if (!dir.isDirectory) {
            return Result(false, dirPath, "目录不存在或不可访问：$dirPath")
        }
        val marker = File(dir, FILE_NAME)

        if (create) {
            // 已存在时直接视为成功，避免覆盖用户已有内容
            if (marker.exists()) return Result(true, dirPath, "目录中已存在 .nomedia")
            // createNewFile 在权限不足时会抛 IOException，这里捕获并返回失败原因
            val created = runCatching { marker.createNewFile() }
                .getOrElse { e ->
                    Log.w(TAG, "物理目录创建 .nomedia 异常: ${e.message}")
                    return Result(false, dirPath, "创建失败：${e.message ?: e.javaClass.simpleName}")
                }
            // created=false 表示创建瞬间文件已存在，此时也算达成目标
            return if (created || marker.exists()) {
                Log.i(TAG, "已在物理目录创建 .nomedia: $dirPath")
                Result(true, dirPath, "已创建 .nomedia")
            } else {
                // 系统静默拒绝（Android 11+ 无 MANAGE_EXTERNAL_STORAGE 时常见）
                Result(false, dirPath, "创建失败：系统拒绝写入，Android 11+ 请改用目录选择器授权")
            }
        }

        // 删除分支：文件本就不存在时视为成功，便于开关反复切换
        if (!marker.exists()) return Result(true, dirPath, "目录中不存在 .nomedia")
        val deleted = runCatching { marker.delete() }.getOrDefault(false)
        return if (deleted || !marker.exists()) {
            Log.i(TAG, "已删除物理目录中的 .nomedia: $dirPath")
            Result(true, dirPath, "已删除 .nomedia")
        } else {
            Result(false, dirPath, "删除失败：系统拒绝写入")
        }
    }

    /**
     * SAF 模式：通过 DocumentsContract 在授权目录树根节点创建/删除 .nomedia
     *
     * 说明：不能使用 java.io.File，公共目录的物理路径对应用不可写；
     * 同时创建后必须校验系统返回的实际文件名，因为部分系统提供方会规范化文件名。
     * @param treeUri 用户授权的目录树 URI
     * @param create true 创建，false 删除
     */
    private fun applySaf(context: Context, treeUri: Uri, create: Boolean): Result {
        val resolver = context.contentResolver
        val target = treeUri.toString()

        // 取出目录树的根 documentId，后续用于定位根目录与查询子项
        val rootDocId = runCatching { DocumentsContract.getTreeDocumentId(treeUri) }
            .getOrElse { e ->
                Log.w(TAG, "解析 SAF 目录树失败: ${e.message}")
                return Result(false, target, "无效的目录授权：${e.message}")
            }
        // 构造根目录自身的 document URI，作为 createDocument 的父节点
        val rootDocUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, rootDocId)

        if (create) {
            // 已存在同名文件时无需重复创建
            if (findChild(context, treeUri, rootDocId) != null) {
                return Result(true, target, "目录中已存在 .nomedia")
            }
            // 调用系统创建文档；部分提供方对已存在文件会抛异常，因此先查再建
            val createdUri = runCatching {
                DocumentsContract.createDocument(resolver, rootDocUri, MIME_BINARY, FILE_NAME)
            }.getOrElse { e ->
                Log.w(TAG, "SAF 创建 .nomedia 失败: ${e.message}")
                // 创建抛异常时再查一次，可能只是提供方对「已存在」返回异常
                return if (findChild(context, treeUri, rootDocId) != null) {
                    Result(true, target, "目录中已存在 .nomedia")
                } else {
                    Result(false, target, "创建失败：${e.message ?: e.javaClass.simpleName}")
                }
            }
            if (createdUri == null) {
                Log.w(TAG, "SAF 创建 .nomedia 返回空 URI")
                return Result(false, target, "创建失败：系统未返回文件句柄")
            }

            // 校验系统实际落盘的文件名，部分提供方会把开头的点号过滤掉（.nomedia → _nomedia）
            val actualName = queryDisplayName(context, createdUri)
            if (actualName != null && actualName != FILE_NAME) {
                Log.w(TAG, "SAF 提供方改写了文件名: $actualName，尝试改回 $FILE_NAME")
                val renamed = runCatching {
                    DocumentsContract.renameDocument(resolver, createdUri, FILE_NAME)
                }.getOrNull()
                if (renamed == null || queryDisplayName(context, renamed) != FILE_NAME) {
                    // 改名也失败：清理被改写的残留文件，并向用户说明原因
                    runCatching { DocumentsContract.deleteDocument(resolver, createdUri) }
                    return Result(false, target, "创建失败：当前目录不支持以点号开头的文件名")
                }
            }

            // 部分提供方只有在写入后才让文件可见，这里补一次空写入确保落盘
            runCatching { resolver.openOutputStream(createdUri)?.use { it.flush() } }
            Log.i(TAG, "已在 SAF 目录创建 .nomedia: $target")
            return Result(true, target, "已创建 .nomedia")
        }

        // 删除分支：先定位文件，找不到直接视为成功
        val existing = findChild(context, treeUri, rootDocId)
            ?: return Result(true, target, "目录中不存在 .nomedia")
        val deleted = runCatching { DocumentsContract.deleteDocument(resolver, existing) }.getOrDefault(false)
        return if (deleted || findChild(context, treeUri, rootDocId) == null) {
            Log.i(TAG, "已删除 SAF 目录中的 .nomedia: $target")
            Result(true, target, "已删除 .nomedia")
        } else {
            Result(false, target, "删除失败：系统拒绝写入")
        }
    }

    /**
     * 在指定父目录下按文件名查找子文档
     * @param treeUri 授权目录树 URI
     * @param parentDocId 父目录的 documentId
     * @return 匹配到的文档 URI；不存在时返回 null
     */
    private fun findChild(context: Context, treeUri: Uri, parentDocId: String): Uri? {
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentDocId)
        return runCatching {
            context.contentResolver.query(
                childrenUri,
                arrayOf(
                    DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                    DocumentsContract.Document.COLUMN_DISPLAY_NAME
                ),
                null, null, null
            )?.use { cursor ->
                val idIndex = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                val nameIndex = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                while (cursor.moveToNext()) {
                    val name = cursor.getString(nameIndex)
                    // 只匹配完全同名的文件，避免误删其它文档
                    if (name == FILE_NAME) {
                        val docId = cursor.getString(idIndex)
                        return DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
                    }
                }
                null
            }
        }.getOrElse { e ->
            Log.w(TAG, "查询 SAF 子文档失败: ${e.message}")
            null
        }
    }

    /**
     * 查询单个文档的显示名称
     * @param docUri 文档 URI
     * @return 显示名称；查询失败返回 null
     */
    private fun queryDisplayName(context: Context, docUri: Uri): String? {
        return runCatching {
            context.contentResolver.query(
                docUri,
                arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME),
                null, null, null
            )?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
        }.getOrNull()
    }
}