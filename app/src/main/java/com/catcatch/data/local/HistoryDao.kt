package com.catcatch.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

/**
 * 浏览器历史记录 DAO
 * 提供历史记录的查询（含模糊搜索）、写入、单条删除、批量删除与清空能力
 */
@Dao
interface HistoryDao {

    /**
     * 获取全部历史记录（按最近访问时间倒序）
     * 返回 Flow，数据变化时自动推送最新列表，界面无需手动刷新
     */
    @Query("SELECT * FROM history ORDER BY visitedAt DESC")
    fun getAll(): Flow<List<HistoryEntity>>

    /**
     * 按关键字模糊搜索历史记录（标题或地址命中均可）
     * @param query 关键字，调用方需自行拼接 % 通配符，例如 "%关键字%"
     */
    @Query("SELECT * FROM history WHERE title LIKE :query OR url LIKE :query ORDER BY visitedAt DESC")
    fun search(query: String): Flow<List<HistoryEntity>>

    /**
     * 写入一条历史记录
     * URL 已存在时替换旧记录（REPLACE 会更新访问时间与标题），保证同一地址只有一条
     */
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: HistoryEntity): Long

    /**
     * 根据 ID 删除单条历史记录
     */
    @Query("DELETE FROM history WHERE id = :id")
    suspend fun deleteById(id: Long): Int

    /**
     * 根据 ID 集合批量删除历史记录
     */
    @Query("DELETE FROM history WHERE id IN (:ids)")
    suspend fun deleteByIds(ids: List<Long>): Int

    /**
     * 清空全部历史记录
     */
    @Query("DELETE FROM history")
    suspend fun clearAll(): Int

    /**
     * 获取当前历史记录条数，用于超量裁剪判断
     */
    @Query("SELECT COUNT(*) FROM history")
    suspend fun count(): Int

    /**
     * 裁剪超出上限的旧记录：仅保留最近 limit 条
     * 避免历史记录无限增长占用存储空间
     * @param limit 保留的最大条数
     */
    @Query(
        "DELETE FROM history WHERE id NOT IN " +
            "(SELECT id FROM history ORDER BY visitedAt DESC LIMIT :limit)"
    )
    suspend fun trimTo(limit: Int): Int
}