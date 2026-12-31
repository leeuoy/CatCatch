package com.catcatch.ui.theme

// Build：用于判断系统版本，决定是否启用 Android 12+ 的动态取色能力
import android.os.Build
// isSystemInDarkTheme：读取系统深色模式开关，作为主题默认值
import androidx.compose.foundation.isSystemInDarkTheme
// MaterialTheme：Compose 的 Material3 主题容器，向下提供配色/字体/形状
import androidx.compose.material3.MaterialTheme
// Typography：Material3 的字体排版集合（各层级文本样式）
import androidx.compose.material3.Typography
// Shapes：Material3 的形状集合（组件圆角规格）
import androidx.compose.material3.Shapes
// darkColorScheme / lightColorScheme：Material3 内置的固定深/浅色配色构造器
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
// dynamicDarkColorScheme / dynamicLightColorScheme：Android 12+ 基于壁纸取色的动态配色
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
// Composable：标记可组合函数
import androidx.compose.runtime.Composable
// LocalContext：在组合函数内获取 Context，动态取色需要它
import androidx.compose.ui.platform.LocalContext
// TextStyle：文本样式定义
import androidx.compose.ui.text.TextStyle
// FontWeight：字重（粗细）枚举
import androidx.compose.ui.text.font.FontWeight
// sp：可缩放像素，用于字号
import androidx.compose.ui.unit.sp
// dp：密度无关像素，用于圆角与间距
import androidx.compose.ui.unit.dp
// RoundedCornerShape：统一的圆角形状构造器
import androidx.compose.foundation.shape.RoundedCornerShape

/**
 * 应用自定义字体排版方案
 *
 * 设计意图：Material3 默认排版（Roboto）在中文正文场景下偏"紧凑"，
 * 本应用以长文本列表与表单为主，因此对常用层级做了针对性微调：
 * - 加大行高（lineHeight）：中文笔画密集，行高过小会让多行列表显得拥挤；
 * - 标题统一 SemiBold：在浅色背景上保证足够的视觉层级对比；
 * - 正文使用 Normal 字重：长文本段落保持可读性，避免整体过重；
 * - 标签类使用 Medium：按钮、Chip 等小尺寸文字需要稍高字重来保持清晰。
 *
 * 未显式列出的层级（如 displayLarge、headlineLarge 等）沿用 Material3 默认值，
 * 避免为低频使用的大字号层级做无意义的定制。
 */
private val CatCatchTypography = Typography(
    // 页面主标题：24sp / 行高 32sp，半粗字重
    headlineSmall = TextStyle(fontWeight = FontWeight.SemiBold, fontSize = 24.sp, lineHeight = 32.sp),
    // 区块标题：22sp / 行高 28sp
    titleLarge = TextStyle(fontWeight = FontWeight.SemiBold, fontSize = 22.sp, lineHeight = 28.sp),
    // 列表项标题：16sp / 行高 24sp，中等字重
    titleMedium = TextStyle(fontWeight = FontWeight.Medium, fontSize = 16.sp, lineHeight = 24.sp),
    // 主要正文：16sp，常规字重
    bodyLarge = TextStyle(fontWeight = FontWeight.Normal, fontSize = 16.sp, lineHeight = 24.sp),
    // 次要正文：14sp
    bodyMedium = TextStyle(fontWeight = FontWeight.Normal, fontSize = 14.sp, lineHeight = 20.sp),
    // 辅助说明文字：12sp
    bodySmall = TextStyle(fontWeight = FontWeight.Normal, fontSize = 12.sp, lineHeight = 16.sp),
    // 大号标签（按钮文字）：14sp 中等字重
    labelLarge = TextStyle(fontWeight = FontWeight.Medium, fontSize = 14.sp, lineHeight = 20.sp),
    // 中号标签（Chip）：12sp
    labelMedium = TextStyle(fontWeight = FontWeight.Medium, fontSize = 12.sp, lineHeight = 16.sp),
    // 小号标签（徽标/角标）：11sp
    labelSmall = TextStyle(fontWeight = FontWeight.Medium, fontSize = 11.sp, lineHeight = 16.sp)
)

/**
 * 应用自定义形状方案
 *
 * 三档圆角统一加大的原因：
 * 本应用信息密度较高（任务列表、设置项均为卡片式布局），
 * 使用比 Material3 默认（4/8/12dp）更大的圆角（12/20/28dp），
 * 能让卡片与分组在密集信息中形成更清晰的视觉边界，
 * 同时也与下载类应用的"柔和"气质保持一致。
 *
 * - small：小控件（Chip、小按钮）
 * - medium：常规卡片、输入框
 * - large：底部弹窗、大面积容器
 */
private val CatCatchShapes = Shapes(
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(20.dp),
    large = RoundedCornerShape(28.dp)
)

/**
 * 浅色模式配色方案
 *
 * 以蓝色为主色调（primary），语义色映射策略：
 * - primary / primaryContainer：主操作按钮、选中态、进度强调；
 * - secondary / tertiary：辅助强调与次级容器，均取自同一蓝色系的不同明度，
 *   保证界面色彩统一，不出现多种强调色互相争夺注意力；
 * - background / surface：背景与卡片面，二者刻意取相近明度，
 *   通过 surfaceVariant 与 outline 形成层次，而非靠大面积明度差；
 * - error 系列使用 Material3 标准红，保持错误语义的通用认知。
 *
 * 所有颜色均来自 Color.kt 中集中定义的调色板，
 * 便于后续统一换肤而不必逐个文件修改。
 */
private val LightColorScheme = lightColorScheme(
    // 主色：品牌蓝
    primary = BluePrimary,
    // 主色上的内容色：纯白，保证在蓝色底上足够对比
    onPrimary = androidx.compose.ui.graphics.Color.White,
    // 主色容器：用于选中背景、轻量强调块
    primaryContainer = BluePrimaryContainer,
    // 主色容器上的内容色
    onPrimaryContainer = BlueOnPrimaryContainer,
    // 次色：与主色同系浅蓝
    secondary = BluePrimaryLight,
    // 次色容器
    secondaryContainer = BlueSecondaryContainer,
    onSecondaryContainer = BlueOnSecondaryContainer,
    // 第三色：同样取自蓝色系，用于第三层级强调
    tertiary = BluePrimaryLight,
    tertiaryContainer = BlueTertiaryContainer,
    onTertiaryContainer = BlueOnTertiaryContainer,
    // 页面背景
    background = BackgroundLight,
    // 背景上的文字色
    onBackground = OnSurfaceLight,
    // 卡片/面板表面
    surface = SurfaceLight,
    // 表面上的文字色
    onSurface = OnSurfaceLight,
    // 表面变体：用于次级卡片、输入框底色
    surfaceVariant = SurfaceVariantLight,
    // 表面变体上的文字色（通常是降低对比的次要文字）
    onSurfaceVariant = OnSurfaceVariantLight,
    // 描边色：分割线、边框
    outline = OutlineLight,
    // 弱描边：更轻的分隔，用于内部细分
    outlineVariant = OutlineVariantLight,
    // 错误主色（Material3 标准红）
    error = androidx.compose.ui.graphics.Color(0xFFB3261E),
    // 错误色上的内容色
    onError = androidx.compose.ui.graphics.Color.White,
    // 错误容器色（浅红底）
    errorContainer = androidx.compose.ui.graphics.Color(0xFFF9DEDC),
    // 错误容器上的内容色（深红字）
    onErrorContainer = androidx.compose.ui.graphics.Color(0xFF410E0B)
)

/**
 * 深色模式配色方案
 *
 * 与浅色方案的关键差异：
 * 1. 深色下 primary 使用更亮的蓝色（BluePrimaryDark），
 *    因为深色背景上低明度色块几乎不可见，必须提亮才能承担强调作用；
 * 2. onPrimary 不再是白色，而是深蓝（0xFF003258）：
 *    深色模式下按钮底色变亮，若仍用白字会导致对比度不足，
 *    因此改用深色文字压在亮蓝底上；
 * 3. 背景与表面分层策略与浅色相反：深色模式用"越靠近内容越亮"的方式，
 *    让卡片浮在背景之上，符合深色界面的视觉预期。
 */
private val DarkColorScheme = darkColorScheme(
    // 深色下的主色：提亮后的蓝
    primary = BluePrimaryDark,
    // 主色上的内容色：深蓝而非白色，保证对比度
    onPrimary = androidx.compose.ui.graphics.Color(0xFF003258),
    // 深色下的主色容器
    primaryContainer = BluePrimaryContainerDark,
    onPrimaryContainer = BlueOnPrimaryContainerDark,
    secondary = BluePrimaryDark,
    secondaryContainer = BlueSecondaryContainerDark,
    onSecondaryContainer = BlueOnSecondaryContainerDark,
    tertiary = BluePrimaryDark,
    tertiaryContainer = BlueTertiaryContainerDark,
    onTertiaryContainer = BlueOnTertiaryContainerDark,
    // 深色背景
    background = BackgroundDark,
    onBackground = OnSurfaceDark,
    // 深色表面（比背景略亮，形成卡片浮起感）
    surface = SurfaceDark,
    onSurface = OnSurfaceDark,
    surfaceVariant = SurfaceVariantDark,
    onSurfaceVariant = OnSurfaceVariantDark,
    outline = OutlineDark,
    outlineVariant = OutlineVariantDark,
    // 深色下的错误色：使用专用的亮红，避免在深底上发暗
    error = ErrorDark,
    // 错误色上的内容色：深红
    onError = androidx.compose.ui.graphics.Color(0xFF601410),
    errorContainer = ErrorContainerDark,
    onErrorContainer = androidx.compose.ui.graphics.Color(0xFFF9DEDC)
)

/**
 * 应用主题入口
 *
 * 配色选择优先级（从上到下，命中即止）：
 * 1. 用户显式开启动态取色且系统为 Android 12（API 31）及以上 → 使用系统壁纸取色；
 * 2. 系统处于深色模式 → 使用 [DarkColorScheme]；
 * 3. 其余情况 → 使用 [LightColorScheme]。
 *
 * 为什么 dynamicColor 默认关闭：
 * 动态取色会让应用配色随用户壁纸变化，虽然个性化更强，
 * 但对下载工具这类"状态色很重要"的应用存在风险——
 * 壁纸色可能与"错误红""成功绿"等语义色冲突，导致状态识别困难。
 * 因此把它做成可选开关，由用户在设置页主动启用。
 *
 * @param darkTheme 是否使用深色主题，默认跟随系统
 * @param dynamicColor 是否启用动态取色（仅 Android 12+ 生效），默认关闭
 * @param content 主题包裹的界面内容
 */
@Composable
fun CatCatchTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = false,
    content: @Composable () -> Unit
) {
    // 按优先级解析最终使用的配色方案
    val colorScheme = when {
        // 动态取色：需要用户开启且系统支持（API 31 = Android 12）
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val context = LocalContext.current
            // 深/浅模式下分别调用对应的动态取色构造器
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        // 深色模式使用自定义深色方案
        darkTheme -> DarkColorScheme
        // 兜底：浅色方案
        else -> LightColorScheme
    }

    // 把配色、字体、形状统一注入 Material3 主题，供全局组件消费
    MaterialTheme(
        colorScheme = colorScheme,
        typography = CatCatchTypography,
        shapes = CatCatchShapes,
        content = content
    )
}