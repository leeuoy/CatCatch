package com.catcatch.data.local

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

/**
 * 下载任务数据访问对象（DAO）
 *
 * 由 Room 在编译期生成实现类，负责 tasks 表的全部读写操作。
 * 返回值分为两类：
 * - Flow<T>：可观察查询，底层表数据变化时自动发射最新结果，供界面订阅；
 * - suspend T：一次性查询 / 写入，必须在协程中调用，Room 会自动切换到 IO 线程执行。
 */
@Dao
interface TaskDao {

    /**
     * 获取所有任务（按创建时间倒序）
     * 返回 Flow，任务表任何变化都会触发界面刷新
     * @return 按创建时间从新到旧排序的任务列表流
     */
    @Query("SELECT * FROM tasks ORDER BY createdAt DESC")
    fun getAllTasks(): Flow<List<TaskEntity>>

    /**
     * 根据 ID 获取单个任务
     * @param id 任务主键
     * @return 对应任务，不存在时返回 null
     */
    @Query("SELECT * FROM tasks WHERE id = :id")
    suspend fun getTaskById(id: Long): TaskEntity?

    /**
     * 插入新任务
     * @param task 待插入的任务实体（id 传 0 表示由数据库自增）
     * @return 数据库为新行分配的自增主键
     */
    @Insert
    suspend fun insert(task: TaskEntity): Long

    /**
     * 更新任务（以主键匹配，整行覆盖）
     * @param task 携带最新字段值的任务实体
     */
    @Update
    suspend fun update(task: TaskEntity)

    /**
     * 删除指定任务（以主键匹配）
     * @param task 待删除的任务实体
     */
    @Delete
    suspend fun delete(task: TaskEntity)

    /**
     * 清除已完成 / 失败 / 取消的任务
     * 仅清理终态任务，不会影响正在下载或等待中的任务
     */
    @Query("DELETE FROM tasks WHERE status IN ('COMPLETED', 'FAILED', 'CANCELLED')")
    suspend fun clearFinished()

    /**
     * 获取正在下载的任务数量
     * 调度器用它判断当前是否已达到最大并发任务上限
     * @return 状态为 DOWNLOADING 的任务数量流
     */
    @Query("SELECT COUNT(*) FROM tasks WHERE status = 'DOWNLOADING'")
    fun getDownloadingCount(): Flow<Int>

    /**
     * 获取等待中的任务（按创建时间正序，先入先出）
     * 调度器据此取出下一个待执行任务
     * @return 等待中的任务列表
     */
    @Query("SELECT * FROM tasks WHERE status = 'PENDING' ORDER BY createdAt ASC")
    suspend fun getPendingTasks(): List<TaskEntity>

    /**
     * 获取指定目录下所有任务的输出文件名
     * 用于新建任务时检测同名文件，避免覆盖已有视频
     * @param outputDir 目标目录
     * @return 该目录下已存在的输出文件名集合
     */
    @Query("SELECT outputName FROM tasks WHERE outputDir = :outputDir")
    suspend fun getOutputNamesByDir(outputDir: String): List<String>

    /**
     * 根据状态获取任务列表
     * 注意：status 以字符串形式传入，需与枚举名完全一致（如 "COMPLETED"）
     * @param status 目标状态名称
     * @return 该状态下的所有任务
     */
    @Query("SELECT * FROM tasks WHERE status = :status")
    suspend fun getTasksByStatus(status: String): List<TaskEntity>

    /**
     * 检查是否存在相同 URL 的活跃任务（非完成 / 失败 / 取消）
     * 用于防止用户重复添加同一视频造成并发下载浪费
     * @param url 待检测的视频地址
     * @return 活跃任务数量，大于 0 表示该地址已在下载队列中
     */
    @Query("SELECT COUNT(*) FROM tasks WHERE url = :url AND status NOT IN ('COMPLETED', 'FAILED', 'CANCELLED')")
    suspend fun countActiveByUrl(url: String): Int
}