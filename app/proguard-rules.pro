# ==================== 混淆规则说明 ====================
# 本文件仅对 release 构建生效（由 build.gradle.kts 中的 proguardFiles 引入）。
# R8 会做三件事：删除未使用代码、重命名类/方法/字段、内联与优化。
# 前两项对反射、序列化、JNI、注解处理器生成的代码是"破坏性"的，
# 因此凡是"运行时按字符串或反射访问"的符号，都必须在这里显式保留。

# ==================== Room 数据层 ====================
# 保留 Room Entity 类及其全部成员
# 原因：Room 在编译期生成 DAO 实现，运行时通过反射读取字段名来映射数据库列名，
# 一旦字段被重命名，列名与字段的对应关系就会断裂，查询直接失败（表现为找不到列）。
-keep @androidx.room.Entity class com.catcatch.data.local.** { *; }

# 保留领域模型类的全部成员
# 原因：领域模型会在缓存、日志、可能的序列化/反序列化链路中被按字段名访问，
# 保留可确保字段名稳定，避免升级混淆后出现"字段丢失"这类难以排查的问题。
-keep class com.catcatch.domain.model.** { *; }

# ==================== Hilt 依赖注入 ====================
# 保留 Hilt 与 Dagger 生成的全部类
# 原因：依赖图由注解处理器在编译期生成，运行时通过反射加载这些生成的类与工厂，
# 混淆重命名会导致生成的类名与预期不一致，注入直接失败。
-keep class dagger.hilt.** { *; }
# 保留 ViewComponentManager 内部 FragmentContextWrapper 的所有子类
# 原因：Hilt 为带 Fragment 的注入点生成该包装类的子类，同样需要按名字反射加载。
-keep class * extends dagger.hilt.android.internal.managers.ViewComponentManager$FragmentContextWrapper { *; }

# ==================== 网络库 ====================
# OkHttp 与 Okio 自带 consumer proguard 规则（随 AAR 一起打包），无需在此重复保留，
# 仅需抑制"引用了可选依赖但找不到"的警告，避免构建因 dontwarn 缺失而失败。
-dontwarn okhttp3.**
-dontwarn okio.**

# ==================== 协程 ====================
# 保留 kotlinx.coroutines 全部类
# 原因：协程的调试模式、异常恢复机制会按类名与内部字段名做反射访问，
# 混淆后可能出现"协程内部状态字段找不到"的运行时异常。
-keep class kotlinx.coroutines.** { *; }

# ==================== FFmpeg-kit ====================
# 保留 FFmpeg-kit 全部类，并抑制其缺失依赖的警告
# 原因：FFmpeg-kit 通过 JNI 在 native 层回调 Java 方法，
# native 代码按"固定方法签名"查找 Java 方法，一旦被重命名，native 层就会找不到回调而崩溃。
-keep class com.arthenica.** { *; }
-dontwarn com.arthenica.**

# ==================== 日志清理 ====================
# 移除 release 包中的 debug 与 verbose 日志调用
# 原理：assumenosideeffects 告知 R8"这些方法没有副作用"，于是整条调用语句被删除。
# 目的：避免日志泄露下载地址、Cookie 等敏感信息，同时略微减小体积与运行时开销。
# 注意：只移除 d/v 级别，保留 i/w/e——线上排查关键问题时仍需要这些级别的日志。
-assumenosideeffects class android.util.Log {
    public static int d(...);
    public static int v(...);
}