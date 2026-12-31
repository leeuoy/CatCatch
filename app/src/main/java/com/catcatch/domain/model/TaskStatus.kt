package com.catcatch.domain.model

/**
 * 下载任务状态枚举
 *
 * 描述一个下载任务从入队到最终落盘的完整生命周期：
 * PENDING -> DOWNLOADING -> MERGING -> TRANSCODING -> COMPLETED
 * 任意阶段都可能流转到 FAILED（异常）或 CANCELLED（用户主动取消）。
 *
 * 该枚举同时被 Room 持久化（TaskEntity.status）与 UI 展示（DownloadTask.statusText）使用，
 * 因此新增状态时需同步检查数据库查询语句（TaskDao 中的字符串常量）与界面文案映射。
 */
enum class TaskStatus {
    /** 等待中：任务已入队但尚未获得下载槽位，等待调度器分配 */
    PENDING,

    /** 下载中：正在按分片（segment）并发拉取数据 */
    DOWNLOADING,

    /** 合并中：所有分片下载完毕，正在按顺序拼接为单个 TS 文件 */
    MERGING,

    /** 转码中：TS 已合并完成，正在用 FFmpeg 或系统原生方案转为 MP4 */
    TRANSCODING,

    /** 已完成：视频文件已成功保存到目标目录，任务结束 */
    COMPLETED,

    /** 已失败：下载 / 合并 / 转码过程中出现不可恢复的错误 */
    FAILED,

    /** 已取消：用户主动取消任务，已下载的临时分片会被清理 */
    CANCELLED
}