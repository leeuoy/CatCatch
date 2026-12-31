package com.catcatch.data.local

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * 浏览器书签实体
 *
 * 对应 Room 中的 bookmarks 表。用户在内置浏览器中收藏的页面会写入此表，
 * 书签除了保存地址与标题外，还可绑定一个「嗅探模式」，便于下次打开该站点时
 * 自动套用针对性的嗅探规则（例如某些站点必须使用 STRICT 模式才能嗅探到视频）。
 *
 * 对 url 建立了唯一索引，避免同一地址重复收藏；插入时配合 OnConflictStrategy.IGNORE
 * 即可实现"已存在则跳过"的幂等收藏逻辑。
 *
 * @property id 自增主键
 * @property url 页面地址（唯一）
 * @property title 页面标题
 * @property faviconUrl 站点图标地址，用于列表展示
 * @property sniffMode 绑定的嗅探模式名称，空字符串表示使用默认 AUTO
 * @property createdAt 收藏时间戳（毫秒），列表按此倒序排列
 */
@Entity(
    // 表名固定为 bookmarks
    tableName = "bookmarks",
    // url 唯一索引：保证同一地址只保留一条书签，重复插入会被忽略
    indices = [Index(value = ["url"], unique = true)]
)
data class BookmarkEntity(
    // 自增主键，插入时传 0 由 Room 自动分配
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    // 收藏的页面地址
    val url: String,
    // 页面标题，用于书签列表展示
    val title: String,
    // 站点图标地址，空字符串表示无图标
    val faviconUrl: String = "",
    // 嗅探模式名称，空字符串表示使用默认 AUTO
    val sniffMode: String = "",  // 嗅探模式名称，空字符串表示使用默认 AUTO
    // 收藏时间戳（毫秒）
    val createdAt: Long = System.currentTimeMillis()
)