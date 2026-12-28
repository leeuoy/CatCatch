# ============================================================
# CatCatch 一键打包脚本（PowerShell 版本）
# 用法：在项目根目录执行 .\build.ps1
# 若提示禁止运行脚本，先执行：Set-ExecutionPolicy -Scope Process -ExecutionPolicy Bypass
# ============================================================

# 切换到脚本所在目录，保证从任意路径调用都能正确定位工程
Set-Location -Path $PSScriptRoot

$root = $PSScriptRoot
$releaseDir = Join-Path $root 'release'
$apkOutputDir = Join-Path $root 'app\build\outputs\apk\release'

Write-Host '============================================================' -ForegroundColor Cyan
Write-Host '  CatCatch 一键打包 (Release APK)' -ForegroundColor Cyan
Write-Host '============================================================' -ForegroundColor Cyan
Write-Host ''

# ---------- 步骤 1：环境检查 ----------
Write-Host '[1/5] 检查构建环境...' -ForegroundColor Yellow

# 检查 Java 命令是否存在（JDK 17 为项目要求）
$javaCmd = Get-Command java -ErrorAction SilentlyContinue
if (-not $javaCmd) {
    Write-Host '[错误] 未找到 java 命令，请安装 JDK 17 并配置 JAVA_HOME/PATH' -ForegroundColor Red
    exit 1
}
Write-Host "      Java 路径: $($javaCmd.Source)"

# 检查 Android SDK 配置文件
$localProps = Join-Path $root 'local.properties'
if (-not (Test-Path $localProps)) {
    Write-Host '[错误] 缺少 local.properties，请配置 sdk.dir 指向 Android SDK 目录' -ForegroundColor Red
    exit 1
}
Write-Host '      local.properties 存在'

# 检查 Release 签名密钥库
$keystore = Join-Path $root 'catcatch-release.jks'
if (-not (Test-Path $keystore)) {
    Write-Host '[错误] 缺少签名文件 catcatch-release.jks' -ForegroundColor Red
    Write-Host '        生成命令：keytool -genkeypair -v -keystore catcatch-release.jks -alias catcatch -keyalg RSA -keysize 2048 -validity 10000' -ForegroundColor Red
    exit 1
}
Write-Host '      签名文件存在'
Write-Host ''

# ---------- 步骤 2：清理旧产物 ----------
Write-Host '[2/5] 清理旧构建产物...' -ForegroundColor Yellow
# 删除旧的 APK 输出目录，确保最终产物是最新构建结果
if (Test-Path $apkOutputDir) { Remove-Item $apkOutputDir -Recurse -Force }
# 删除旧的发布归档目录
if (Test-Path $releaseDir) { Remove-Item $releaseDir -Recurse -Force }
Write-Host '      完成'
Write-Host ''

# ---------- 步骤 3：构建 Release APK ----------
Write-Host '[3/5] 开始构建 Release APK（首次构建耗时较长，请耐心等待）...' -ForegroundColor Yellow
# 调用 Gradle Wrapper 构建 release 变体，--no-daemon 避免守护进程占用资源
& (Join-Path $root 'gradlew.bat') assembleRelease --no-daemon
if ($LASTEXITCODE -ne 0) {
    Write-Host '[错误] 构建失败，请查看上方 Gradle 输出定位问题' -ForegroundColor Red
    exit 1
}
Write-Host '      构建成功'
Write-Host ''

# ---------- 步骤 4：收集产物 ----------
Write-Host '[4/5] 收集构建产物...' -ForegroundColor Yellow
# 创建发布归档目录
New-Item -ItemType Directory -Path $releaseDir -Force | Out-Null

# 查找所有生成的 APK 并复制到 release 目录
$apks = Get-ChildItem -Path $apkOutputDir -Filter *.apk -ErrorAction SilentlyContinue
if (-not $apks) {
    Write-Host '[错误] 未找到生成的 APK 文件' -ForegroundColor Red
    exit 1
}
foreach ($apk in $apks) {
    Copy-Item $apk.FullName -Destination $releaseDir -Force
    Write-Host "      已复制: $($apk.Name)"
}
Write-Host ''

# ---------- 步骤 5：输出结果信息 ----------
Write-Host '[5/5] 打包完成！' -ForegroundColor Green
Write-Host '============================================================' -ForegroundColor Green
Write-Host "  APK 输出目录: $releaseDir" -ForegroundColor Green
Get-ChildItem -Path $releaseDir -Filter *.apk | ForEach-Object {
    # 大小换算为 MB，便于阅读
    $sizeMb = [math]::Round($_.Length / 1MB, 2)
    Write-Host "  文件名: $($_.Name)" -ForegroundColor Green
    Write-Host "  大小  : $sizeMb MB ($($_.Length) 字节)" -ForegroundColor Green
}
Write-Host '============================================================' -ForegroundColor Green
