package com.catcatch.ui.theme

// Color：Compose 的跨平台颜色类型，内部以 ARGB 打包
import androidx.compose.ui.graphics.Color

/**
 * 应用调色板（设计说明）
 *
 * 整体思路：
 * 1. 主色系采用"深蓝"（#005A9E），区别于下载类工具常见的绿/紫，
 *    蓝色在传达"稳定、可靠、后台执行"的语义上更贴合本应用的定位；
 * 2. 容器色（Container）统一使用低饱和度的浅蓝灰，
 *    因为它们大面积出现（选中行、设置分组底色），高饱和会压迫内容；
 * 3. 文字色不采用纯黑，而是 #111827 这类偏蓝的深灰，
 *    与蓝色系更协调，也避免纯黑在屏幕上显得生硬；
 * 4. 所有颜色集中在本文件定义，Theme.kt 只做语义映射，
 *    这样换肤时只需改动本文件，不必触碰主题逻辑。
 */

// ========== 深蓝主题 - 浅色 ==========

/** 主色：品牌深蓝，用于主按钮、进度条、选中态强调 */
val BluePrimary = Color(0xFF005A9E)            // #005A9E 主色
/** 主色的亮变体：用于次级强调、图标着色，与主色同系但更轻盈 */
val BluePrimaryLight = Color(0xFF2979B8)       // 较亮的主色变体
/** 主色容器：淡蓝底，用于选中背景、轻量强调块 */
val BluePrimaryContainer = Color(0xFFD1E4FF)   // 淡蓝容器
/** 主色容器上的文字色：近黑深蓝，保证在淡蓝底上的对比度 */
val BlueOnPrimaryContainer = Color(0xFF001D36) // 容器上的文字

/** 次级容器：略灰的蓝，用于次级卡片/信息块 */
val BlueSecondaryContainer = Color(0xFFD6E3F8) // 次级容器
/** 次级容器上的文字色 */
val BlueOnSecondaryContainer = Color(0xFF111827)

/** 三级容器：最中性的一档，用于最弱层级的背景块 */
val BlueTertiaryContainer = Color(0xFFDBE2EF)  // 三级容器
/** 三级容器上的文字色 */
val BlueOnTertiaryContainer = Color(0xFF111827)

/** 页面背景：极浅冷灰，比纯白更柔和，减少长时间浏览的刺眼感 */
val BackgroundLight = Color(0xFFF8FAFC)        // #F8FAFC 页面背景
/** 卡片表面：纯白，与浅灰背景形成轻微层次，卡片"浮"在背景上 */
val SurfaceLight = Color(0xFFFFFFFF)           // #FFFFFF 卡片表面
/** 表面变体：用于输入框底色、次级面板，比卡片略深一档 */
val SurfaceVariantLight = Color(0xFFE8EDF4)    // 表面变体
/** 主文字色：偏蓝深灰（非纯黑），长时间阅读更舒适 */
val OnSurfaceLight = Color(0xFF111827)         // #111827 主文字
/** 次要文字色：中灰，用于副标题、说明文字 */
val OnSurfaceVariantLight = Color(0xFF49454F)  // 次要文字

/** 描边色：分割线、卡片边框 */
val OutlineLight = Color(0xFF79747E)           // 边框
/** 弱描边：更轻的分隔，用于卡片内部细分或未激活控件 */
val OutlineVariantLight = Color(0xFFCAC4D0)    // 边框变体

// ========== 深蓝主题 - 深色 ==========

/**
 * 深色主色：高明度浅蓝
 *
 * 为什么深色模式下要"反向提亮"：
 * 深色背景上，浅色元素的视觉权重天然更高，
 * 因此强调色必须提亮才能在暗背景中"跳出来"承担强调作用；
 * 若继续沿用浅色模式的深蓝，强调元素会与背景融为一体。
 */
val BluePrimaryDark = Color(0xFFA3C4FF)        // #A3C4FF 深色主色
/** 深色主色容器：中深蓝，用于选中背景等大面积色块 */
val BluePrimaryContainerDark = Color(0xFF00457A) // 深色容器
/** 深色主色容器上的文字色：浅蓝白 */
val BlueOnPrimaryContainerDark = Color(0xFFD1E4FF)

/** 深色次级容器：深石板灰蓝 */
val BlueSecondaryContainerDark = Color(0xFF2D3748)
/** 深色次级容器上的文字色：浅灰白 */
val BlueOnSecondaryContainerDark = Color(0xFFE2E8F0)

/** 深色三级容器：略亮的石板灰 */
val BlueTertiaryContainerDark = Color(0xFF374151)
/** 深色三级容器上的文字色 */
val BlueOnTertiaryContainerDark = Color(0xFFE2E8F0)

/**
 * 深色背景：深午夜蓝（非纯黑）
 *
 * 不用纯黑的原因：
 * 1. 纯黑与 OLED 省电虽有优势，但会让阴影、层次完全失效，
 *    卡片与背景无法区分；
 * 2. 深蓝底与主色系同调，整体观感更统一；
 * 3. 略高于纯黑的明度可避免"黑洞"感，减少视觉疲劳。
 */
val BackgroundDark = Color(0xFF0B1120)         // #0B1120 深色背景
/** 深色表面：比背景略亮，让卡片在暗背景上"浮起" */
val SurfaceDark = Color(0xFF151B2B)            // #151B2B 深色表面
/** 深色表面变体：再亮一档，用于输入框、次级面板 */
val SurfaceVariantDark = Color(0xFF1E293B)     // 深色表面变体
/** 深色主文字色：浅灰白，避免纯白在深底上过于刺眼 */
val OnSurfaceDark = Color(0xFFE2E8F0)          // #E2E8F0 深色主文字
/** 深色次要文字色：中浅灰 */
val OnSurfaceVariantDark = Color(0xFF94A3B8)   // 深色次要文字

/** 深色描边色 */
val OutlineDark = Color(0xFF64748B)            // 深色边框
/** 深色弱描边色 */
val OutlineVariantDark = Color(0xFF334155)     // 深色边框变体

/** 深色错误主色：高明度浅红，保证在深底上依然醒目 */
val ErrorDark = Color(0xFFFCA5A5)              // 深色错误色
/** 深色错误容器：深红底 */
val ErrorContainerDark = Color(0xFF7F1D1D)     // 深色错误容器

// ========== 状态颜色 ==========

/**
 * 任务状态语义色
 *
 * 设计原则：
 * 1. 每个状态使用独立的色相，用户扫一眼列表即可判断任务处于哪个阶段，
 *    不必逐个阅读文字标签；
 * 2. 色相选择遵循通用认知：灰=未开始/已停止、蓝=进行中、
 *    琥珀=处理中（介于进行与完成之间的过渡态）、绿=成功、红=失败；
 * 3. 合并中特意使用琥珀色而非另一种蓝：
 *    它与"下载中"是同一任务的两个不同阶段，用相近但不同的色相，
 *    既体现连续性（都是进行中）又区分具体阶段；
 * 4. 已完成/已取消各提供一个深色模式变体，
 *    保证在深色背景下仍有足够的对比度与饱和度。
 */

/** 等待中：中性灰，表示任务已入队但尚未开始 */
val StatusPending = Color(0xFF94A3B8)          // 等待中 - 灰色
/** 下载中：标准蓝，表示正在传输数据 */
val StatusDownloading = Color(0xFF3B82F6)      // 下载中 - 蓝色
/** 合并中：琥珀色，表示分片已下载完、正在合成与转码 */
val StatusMerging = Color(0xFFF59E0B)          // 合并中 - 琥珀色
/** 已完成：成功绿，表示任务全部结束且产物可用 */
val StatusCompleted = Color(0xFF10B981)        // 已完成 - 绿色
/** 已完成（深色模式变体）：提亮的绿，保证深色背景下可辨识 */
val StatusCompletedDark = Color(0xFF34D399)    // 深色已完成
/** 失败：警示红，表示任务异常终止，需要用户处理 */
val StatusFailed = Color(0xFFEF4444)           // 失败 - 红色
/** 已取消：低饱和灰，表示任务被用户主动中止（非异常） */
val StatusCancelled = Color(0xFF6B7280)        // 已取消 - 灰色