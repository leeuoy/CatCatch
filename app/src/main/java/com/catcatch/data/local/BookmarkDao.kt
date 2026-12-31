package com.catcatch.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

/**
 * 浏览器书签 DAO
 *
 * 负责 bookmarks 表的读写。查询类方法返回 Flow 以便书签列表实时刷新；
 * 写入类方法均为 suspend，需在协程中调用。
 */
@Dao
interface BookmarkDao {

    /**
     * 获取所有书签（按创建时间倒序）
     * @return 书签列表流，收藏 / 删除时自动推送最新数据
     */
    @Query("SELECT * FROM bookmarks ORDER BY createdAt DESC")
    fun getAll(): Flow<List<BookmarkEntity>>

    /**
     * 插入书签（URL 重复时忽略）
     * 借助 url 的唯一索引 + IGNORE 策略实现幂等收藏：重复收藏不报错也不产生重复行
     * @param entity 待插入的书签
     * @return 新行主键；因冲突被忽略时返回 -1
     */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(entity: BookmarkEntity): Long

    /**
     * 根据 ID 删除书签
     * @param id 书签主键
     * @return 实际删除的行数（0 表示该记录不存在）
     */
    @Query("DELETE FROM bookmarks WHERE id = :id")
    suspend fun deleteById(id: Long): Int

    /**
     * 根据 URL 删除书签
     * @param url 书签地址
     * @return 实际删除的行数
     */
    @Query("DELETE FROM bookmarks WHERE url = :url")
    suspend fun deleteByUrl(url: String): Int

    /**
     * 检查书签是否存在
     * @param url 待检测地址
     * @return true 表示已收藏
     */
    @Query("SELECT EXISTS(SELECT 1 FROM bookmarks WHERE url = :url)")
    suspend fun existsByUrl(url: String): Boolean

    /**
     * 获取书签总数
     * @return 书签条数
     */
    @Query("SELECT COUNT(*) FROM bookmarks")
    suspend fun count(): Int

    /**
     * 更新书签标题
     * @param id 书签主键
     * @param title 新标题
     * @return 受影响行数
     */
    @Query("UPDATE bookmarks SET title = :title WHERE id = :id")
    suspend fun updateTitle(id: Long, title: String): Int

    /**
     * 更新书签地址
     * @param id 书签主键
     * @param url 新地址
     * @return 受影响行数
     */
    @Query("UPDATE bookmarks SET url = :url WHERE id = :id")
    suspend fun updateUrl(id: Long, url: String): Int

    /**
     * 更新书签 favicon 地址
     * @param id 书签主键
     * @param faviconUrl 新的图标地址
     * @return 受影响行数
     */
    @Query("UPDATE bookmarks SET faviconUrl = :faviconUrl WHERE id = :id")
    suspend fun updateFavicon(id: Long, faviconUrl: String): Int

    /**
     * 更新书签绑定的嗅探模式
     * @param id 书签主键
     * @param sniffMode 嗅探模式名称，空字符串表示恢复默认 AUTO
     * @return 受影响行数
     */
    @Query("UPDATE bookmarks SET sniffMode = :sniffMode WHERE id = :id")
    suspend fun updateSniffMode(id: Long, sniffMode: String): Int

    /**
     * 批量更新书签的嗅探模式
     * @param ids 待更新的书签主键集合
     * @param sniffMode 嗅探模式名称
     * @return 受影响行数
     */
    @Query("UPDATE bookmarks SET sniffMode = :sniffMode WHERE id IN (:ids)")
    suspend fun updateSniffModeByIds(ids: List<Long>, sniffMode: String): Int

    /**
     * 一次性获取所有书签（用于域名匹配）
     * 与 getAll 的区别：这是 suspend 快照查询，不订阅数据变化，
     * 适合在需要立即读取全部书签做匹配判断的场景使用
     * @return 当前全部书签
     */
    @Query("SELECT * FROM bookmarks")
    suspend fun getAllOnce(): List<BookmarkEntity>
}