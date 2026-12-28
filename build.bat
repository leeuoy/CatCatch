@echo off
REM ============================================================
REM CatCatch 一键打包脚本（Windows）
REM 功能：检查环境 -> 清理 -> 构建 Release APK -> 复制产物到 release 目录
REM 用法：直接双击运行，或在 PowerShell/CMD 中执行 build.bat
REM ============================================================

REM 设置控制台编码为 UTF-8，避免中文提示乱码
chcp 65001 >nul
REM 让脚本以自身所在目录为工作目录，避免从其他路径调用时找不到工程
cd /d "%~dp0"

REM 输出标题
echo ============================================================
echo   CatCatch 一键打包 (Release APK)
echo ============================================================
echo.

REM ---------- 步骤 1：环境检查 ----------
echo [1/5] 检查构建环境...

REM 检查 Java 是否可用
java -version >nul 2>&1
if errorlevel 1 (
    echo [错误] 未找到 Java，请先安装 JDK 17 并配置 JAVA_HOME
    goto :fail
)
echo       Java 环境正常

REM 检查 Android SDK 配置文件
if not exist "local.properties" (
    echo [错误] 缺少 local.properties，请在其中配置 sdk.dir 指向 Android SDK 目录
    goto :fail
)
echo       local.properties 存在

REM 检查 Release 签名密钥库
if not exist "catcatch-release.jks" (
    echo [错误] 缺少签名文件 catcatch-release.jks
    echo        可通过以下命令生成：
    echo        keytool -genkeypair -v -keystore catcatch-release.jks -alias catcatch -keyalg RSA -keysize 2048 -validity 10000
    goto :fail
)
echo       签名文件存在
echo.

REM ---------- 步骤 2：清理旧产物 ----------
echo [2/5] 清理旧构建产物...
REM 删除上次生成的 APK 输出目录，确保产物为最新
if exist "app\build\outputs\apk\release" rd /s /q "app\build\outputs\apk\release" 2>nul
REM 删除旧的发布归档目录
if exist "release" rd /s /q "release" 2>nul
echo       完成
echo.

REM ---------- 步骤 3：构建 Release APK ----------
echo [3/5] 开始构建 Release APK（首次构建耗时较长，请耐心等待）...
call gradlew.bat assembleRelease --no-daemon
if errorlevel 1 (
    echo.
    echo [错误] 构建失败，请查看上方 Gradle 输出定位问题
    goto :fail
)
echo       构建成功
echo.

REM ---------- 步骤 4：收集产物 ----------
echo [4/5] 收集构建产物...
REM 创建发布归档目录
mkdir release 2>nul

REM 查找并复制所有生成的 APK 到 release 目录
set FOUND=0
for %%f in (app\build\outputs\apk\release\*.apk) do (
    copy /y "%%f" "release\" >nul
    echo       已复制: %%~nxf
    set FOUND=1
)

REM 未找到 APK 说明构建异常
if "%FOUND%"=="0" (
    echo [错误] 未找到生成的 APK 文件
    goto :fail
)
echo.

REM ---------- 步骤 5：输出结果信息 ----------
echo [5/5] 打包完成！
echo ============================================================
echo   APK 输出目录: %~dp0release
for %%f in (release\*.apk) do (
    echo   文件名: %%~nxf
    echo   大小  : %%~zf 字节
)
echo ============================================================
echo.
REM 正常结束，暂停以便查看输出
pause
exit /b 0

:fail
REM 失败分支：打印提示后暂停，方便用户阅读错误信息
echo.
echo 打包流程已中止。
pause
exit /b 1