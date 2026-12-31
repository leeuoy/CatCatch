package com.catcatch.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

/**
 * 浏览器历史记录 DAO
 * 提供历史记录的查询（含模糊搜索）、写入、单条删除、批量删除与清空能力。
 * 返回 Flow 的查询会在数据变更后自动推送，界面无需手动刷新。
 */
@Dao
interface HistoryDao {

    /**
     * 获取全部历史记录（按最近访问时间倒序）
     * 返回 Flow，数据变化时自动推送最新列表，界面无需手动刷新
     * @return 按访问时间从新到旧排序的历史记录流
     */
    @Query("SELECT * FROM history ORDER BY visitedAt DESC")
    fun getAll(): Flow<List<HistoryEntity>>

    /**
     * 按关键字模糊搜索历史记录（标题或地址命中均可）
     * @param query 关键字，调用方需自行拼接 % 通配符，例如 "%关键字%"
     * @return 命中关键字的历史记录流（按访问时间倒序）
     */
    @Query("SELECT * FROM history WHERE title LIKE :query OR url LIKE :query ORDER BY visitedAt DESC")
    fun search(query: String): Flow<List<HistoryEntity>>

    /**
     * 写入一条历史记录
     * URL 已存在时替换旧记录（REPLACE 会更新访问时间与标题），保证同一地址只有一条
     * @param entity 待写入的历史记录
     * @return 写入行的主键
     */
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: HistoryEntity): Long

    /**
     * 根据 ID 删除单条历史记录
     * @param id 记录主键
     * @return 实际删除的行数（0 表示记录不存在）
     */
    @Query("DELETE FROM history WHERE id = :id")
    suspend fun deleteById(id: Long): Int

    /**
     * 根据 ID 集合批量删除历史记录
     * @param ids 待删除的记录主键集合
     * @return 实际删除的行数
     */
    @Query("DELETE FROM history WHERE id IN (:ids)")
    suspend fun deleteByIds(ids: List<Long>): Int

    /**
     * 清空全部历史记录
     * @return 被删除的行数
     */
    @Query("DELETE FROM history")
    suspend fun clearAll(): Int

    /**
     * 获取当前历史记录条数，用于超量裁剪判断
     * @return 历史记录总数
     */
    @Query("SELECT COUNT(*) FROM history")
    suspend fun count(): Int

    /**
     * 裁剪超出上限的旧记录：仅保留最近 limit 条
     * 避免历史记录无限增长占用存储空间
     * 实现方式：先按访问时间倒序取出前 limit 条的主键，再删除不在该集合中的记录
     * @param limit 保留的最大条数
     * @return 被裁剪删除的行数
     */
    @Query(
        "DELETE FROM history WHERE id NOT IN " +
            "(SELECT id FROM history ORDER BY visitedAt DESC LIMIT :limit)"
    )
    suspend fun trimTo(limit: Int): Int
}