// ==================== 构建脚本导入区 ====================
import java.util.Properties    // JDK 属性集合工具：用于读取 local.properties 中的签名密码等敏感配置

// ==================== 插件声明区 ====================
// 说明：插件统一通过 version catalog（gradle/libs.versions.toml）中的 alias 引用，
// 好处是版本号集中在一处维护，避免多个模块各自写死版本导致不一致。
plugins {
    alias(libs.plugins.android.application)   // Android 应用插件：提供 assembleDebug/installDebug 等构建任务与变体配置
    alias(libs.plugins.kotlin.android)        // Kotlin Android 支持：让 .kt 源码参与编译
    alias(libs.plugins.kotlin.compose)        // Compose 编译器插件：为 @Composable 函数生成重组逻辑（必需，否则 Compose 无法运行）
    alias(libs.plugins.hilt.android)          // Hilt 依赖注入插件：生成组件容器与 @AndroidEntryPoint 基类
    alias(libs.plugins.ksp)                   // KSP 符号处理：Room 与 Hilt 的注解处理器都由它驱动（比 kapt 编译更快）
}

// ==================== 本地敏感配置读取 ====================
// local.properties 位于项目根目录，且默认被 .gitignore 排除，
// 因此签名密码、密钥别名这类不宜入库的信息放在这里，
// 通过 Properties 读取后供下面的 signingConfigs 使用。
val localProperties = Properties().apply {
    val localPropsFile = rootProject.file("local.properties")   // 指向仓库根目录下的 local.properties
    if (localPropsFile.exists()) {                              // 文件不存在时不报错（CI 环境通常没有该文件）
        load(localPropsFile.inputStream())                      // 读入全部键值对，后续用 getProperty 取值
    }
}

// ==================== Android 构建配置 ====================
android {
    namespace = "com.catcatch"     // 源码根命名空间：决定 R 类与 BuildConfig 的包名（与清单中的 package 已解耦）
    compileSdk = 34                // 编译期使用的 SDK 版本：仅影响能调用哪些 API，不改变运行时行为

    // 签名配置：发布包必须签名才能安装，这里读取 local.properties 中的密码，避免明文写进仓库
    signingConfigs {
        create("release") {
            storeFile = file("../catcatch-release.jks")                            // 密钥库文件：位于仓库根目录（app 的上一级）
            storePassword = localProperties.getProperty("STORE_PASSWORD", "")     // 密钥库口令：缺省空串，缺失时构建会明确报错而非静默出错
            keyAlias = localProperties.getProperty("KEY_ALIAS", "catcatch")        // 密钥别名：默认 catcatch，与密钥库内条目名对应
            keyPassword = localProperties.getProperty("KEY_PASSWORD", "")          // 密钥口令：现代密钥库通常与库口令一致，但仍单独读取以兼容旧库
        }
    }

    // 默认构建配置：所有变体共享的基础参数
    defaultConfig {
        applicationId = "com.catcatch"   // 应用唯一标识：安装到设备后不可更改，也是 FileProvider authorities 的前缀来源
        minSdk = 26                      // 最低支持 Android 8.0：可省去大量旧版本兼容分支，同时 WebView 能力足够新
        targetSdk = 34                   // 目标版本：声明已适配 Android 14 的运行时行为（分区存储、前台服务类型等）
        versionCode = 7                  // 内部版本号：整数且必须单调递增，应用商店据此判断能否升级
        versionName = "v1.5.0"           // 展示给用户的版本名：可读性好，便于反馈问题时确认版本

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"   // 仪器化测试的运行器，供 androidTest 使用

        // NDK ABI 过滤：FFmpeg 本地库体积很大，只保留 arm64 可将 APK 体积压缩到可接受范围
        ndk {
            abiFilters += listOf("arm64-v8a")   // 仅打包 64 位 ARM：覆盖当代绝大多数真机，舍弃 x86 模拟器与 32 位老设备
        }
    }

    // 构建类型配置
    buildTypes {
        release {
            isMinifyEnabled = true       // 开启 R8 代码压缩混淆：移除未使用代码并重命名符号，显著减小体积
            isShrinkResources = true     // 开启资源压缩：剔除未被引用的 drawable/string 等资源（依赖上面的代码压缩结果）
            signingConfig = signingConfigs.getByName("release")   // 使用上面创建的 release 签名，否则产物无法直接安装
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),   // 官方推荐规则：保留必要反射入口并做优化
                "proguard-rules.pro"                                      // 项目自定义规则：FFmpeg、Room、Hilt 等需要额外保留
            )
        }
    }

    // Java/Kotlin 字节码级别：统一到 17，与 AGP 8 要求一致，避免与依赖库的字节码版本冲突
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17   // 源码语言级别
        targetCompatibility = JavaVersion.VERSION_17   // 生成的字节码目标级别
    }

    kotlinOptions {
        jvmTarget = "17"   // Kotlin 编译目标 JVM 版本：必须与 compileOptions 保持一致，否则会报版本不匹配
    }

    // 构建特性开关
    buildFeatures {
        compose = true       // 启用 Compose：配合上面的 kotlin.compose 插件，缺一不可
        buildConfig = true   // 生成 BuildConfig 类：代码中通过它读取版本号、调试标志等编译期常量
    }
}

// ==================== 依赖声明区 ====================
dependencies {
    // ---------- AndroidX 基础 ----------
    implementation(libs.androidx.core.ktx)          // Core KTX：提供 Context/Intent 等常用扩展函数
    implementation(libs.androidx.activity.compose)  // Activity Compose：提供 setContent、rememberLauncherForActivityResult 等桥接能力

    // ---------- Compose 界面 ----------
    implementation(platform(libs.compose.bom))       // BOM 平台约束：统一管理所有 Compose 库的版本，避免相互不兼容
    implementation(libs.compose.ui)                  // Compose UI 核心：布局、绘制、Modifier 等基础设施
    implementation(libs.compose.ui.graphics)         // 图形层：颜色、画笔、Canvas 绘制能力
    implementation(libs.compose.ui.tooling.preview)  // 预览注解：让 @Preview 在 Android Studio 中可渲染
    implementation(libs.compose.material3)           // Material3 组件库：本项目的按钮、卡片、弹窗均来自这里
    implementation(libs.compose.material.icons)      // Material 图标集：提供 Icons.Default 系列矢量图标
    implementation(libs.material3.window.size)       // 窗口尺寸分级：用于手机/平板/折叠屏的自适应布局判断
    debugImplementation(libs.compose.ui.tooling)     // 仅调试包引入的工具库：为预览与布局检查器提供运行时支持

    // ---------- 生命周期 ----------
    implementation(libs.lifecycle.runtime.ktx)       // 生命周期运行时：感知 Activity 前后台切换（下载暂停等场景需要）
    implementation(libs.lifecycle.runtime.compose)   // Compose 生命周期扩展：collectAsStateWithLifecycle 等
    implementation(libs.lifecycle.viewmodel.compose) // ViewModel 与 Compose 集成：remember 作用域内的 ViewModel 获取

    // ---------- 导航 ----------
    implementation(libs.navigation.compose)          // Compose 导航：以声明式方式组织页面栈

    // ---------- Room 数据库 ----------
    implementation(libs.room.runtime)                // Room 运行时：数据库访问与 DAO 代理生成
    implementation(libs.room.ktx)                    // Room KTX：协程与 Flow 支持的扩展
    ksp(libs.room.compiler)                          // Room 注解处理器：编译期生成 DAO 实现与表结构校验代码

    // ---------- 协程 ----------
    implementation(libs.coroutines.core)             // 协程核心：Flow、Channel、suspend 等基础能力
    implementation(libs.coroutines.android)          // 协程 Android 扩展：提供 Dispatchers.Main 主线程调度器

    // ---------- 网络 ----------
    implementation(libs.okhttp)                      // OkHttp：下载分片、探测 M3U8 与解析响应头的主力 HTTP 客户端

    // ---------- 依赖注入 ----------
    implementation(libs.hilt.android)                // Hilt 运行时：@Inject、@Module 等注解与容器实现
    ksp(libs.hilt.compiler)                          // Hilt 注解处理器：编译期生成依赖图代码
    implementation(libs.hilt.navigation.compose)     // Hilt 导航扩展：在 Compose 中通过 hiltViewModel() 注入 ViewModel

    // ---------- 键值存储 ----------
    implementation(libs.datastore.preferences)       // DataStore：以异步 Flow 方式持久化设置项，替代已废弃的 SharedPreferences

    // ---------- 文件访问 ----------
    implementation(libs.documentfile)                // DocumentFile：对 SAF 树 URI 做文件/目录抽象，屏蔽不同提供者的差异

    // ---------- 图片加载 ----------
    implementation("io.coil-kt:coil-compose:2.6.0")  // Coil：异步加载书签图标与缩略图，自带内存/磁盘两级缓存

    // ---------- 下拉刷新 ----------
    implementation(libs.swiperefreshlayout)          // SwipeRefreshLayout：包裹 WebView 实现下拉刷新手势与刷新指示器

    // ---------- 音视频处理 ----------
    implementation(files("libs/ffmpeg-kit-full-6.0-2.LTS.aar"))   // FFmpeg-kit 本地 AAR：内含预编译 native 库，负责 TS 转 MP4 与裁剪
    implementation("com.arthenica:smart-exception-java:0.2.1")    // FFmpeg-kit 依赖的异常封装库：未随 AAR 打包，需显式声明
}