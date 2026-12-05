$ErrorActionPreference = 'Stop'

# ============================================================
# 直接使用 IDEA 自带 JDK(javac) + 平台 jar 编译插件
# 不依赖 Gradle / 外网，适配内网环境
# ============================================================

$ideaHome = "C:\Program Files\JetBrains\IntelliJ IDEA 2026.2.1"
$jbrHome  = Join-Path $ideaHome "jbr"
$javac    = Join-Path $jbrHome "bin\javac.exe"
$jarTool  = Join-Path $jbrHome "bin\jar.exe"

$projectDir = Split-Path -Parent $MyInvocation.MyCommand.Path
$srcDir     = Join-Path $projectDir "src\main\java"
$resDir     = Join-Path $projectDir "src\main\resources"
$outDir     = Join-Path $projectDir "build\classes"
$distDir    = Join-Path $projectDir "dist"

Write-Output "=== 环境检查 ==="
if (-not (Test-Path $javac)) { throw "javac 不存在: $javac" }
Write-Output "javac = $javac"

# JBR 不含 jar.exe，回退到系统 JDK8 的 jar 工具（仅用于打包，不影响编译）
if (-not (Test-Path $jarTool)) {
    $jarTool = "D:\Program Tools\java\jdk1.8.0_211\bin\jar.exe"
}
if (-not (Test-Path $jarTool)) { throw "jar 工具不存在: $jarTool" }
Write-Output "jar   = $jarTool"

# ---- 构建 classpath：IDEA 全部平台 jar ----
$libDir = Join-Path $ideaHome "lib"
$jarFiles = Get-ChildItem $libDir -Filter "*.jar" | ForEach-Object { $_.FullName }

# plugins 下的部分依赖
$pluginLibs = @()
$ideaVimLib = Join-Path $env:APPDATA "JetBrains\IntelliJIdea2026.2\plugins\IdeaVIM\lib"
if (Test-Path $ideaVimLib) {
    $pluginLibs = Get-ChildItem $ideaVimLib -Filter "*.jar" | ForEach-Object { $_.FullName }
}

$cp = ($jarFiles + $pluginLibs) -join ";"
Write-Output ("classpath jar 数量: " + ($jarFiles.Count + $pluginLibs.Count))

# ---- 清理输出 ----
if (Test-Path $outDir) { Remove-Item $outDir -Recurse -Force }
New-Item -ItemType Directory -Path $outDir -Force | Out-Null

# ---- 收集源文件 ----
$sources = Get-ChildItem $srcDir -Recurse -Filter "*.java" | ForEach-Object { $_.FullName }
Write-Output ("源文件数量: " + $sources.Count)
$sources | ForEach-Object { Write-Output ("   " + (Split-Path $_ -Leaf)) }

# ---- 编译 ----
Write-Output ""
Write-Output "=== 编译 ==="

# classpath 过长（433 jar），必须用 @argfile 传参
$argFile = Join-Path $env:TEMP "imecaret_javac_args.txt"
# javac argfile 中反斜杠是转义符，路径统一转正斜杠
$cpFwd = $cp.Replace('\', '/')
$outFwd = $outDir.Replace('\', '/')

$lines = New-Object System.Collections.Generic.List[string]
$lines.Add("-encoding UTF-8")
$lines.Add("-source 21")
$lines.Add("-target 21")
$lines.Add("-nowarn")
$lines.Add('-classpath "' + $cpFwd + '"')
$lines.Add('-d "' + $outFwd + '"')
foreach ($s in $sources) {
    $lines.Add('"' + $s.Replace('\', '/') + '"')
}
# javac argfile 要求 ANSI 或 UTF-8 无 BOM；用无 BOM 写入
[System.IO.File]::WriteAllLines($argFile, $lines, (New-Object System.Text.UTF8Encoding($false)))

$env:JAVA_TOOL_OPTIONS = "-Duser.language=en -Duser.country=US"
$logFile = Join-Path $env:TEMP "imecaret_javac.log"
$proc = Start-Process -FilePath $javac -ArgumentList "@$argFile" -NoNewWindow -Wait -PassThru `
    -RedirectStandardOutput $logFile -RedirectStandardError "$logFile.err"
$exit = $proc.ExitCode
$env:JAVA_TOOL_OPTIONS = $null

foreach ($lf in @($logFile, "$logFile.err")) {
    if (Test-Path $lf) {
        Get-Content $lf -Encoding UTF8 | ForEach-Object { Write-Output $_ }
    }
}
Write-Output ("javac exit = " + $exit)
Remove-Item $argFile -Force -ErrorAction SilentlyContinue

if ($exit -ne 0) {
    Write-Output ""
    Write-Output "!! 编译失败，退出码 $exit"
    exit $exit
}
Write-Output "编译成功"

# ---- 复制资源 ----
Write-Output ""
Write-Output "=== 复制资源 ==="
if (Test-Path $resDir) {
    Copy-Item (Join-Path $resDir "*") -Destination $outDir -Recurse -Force
    Write-Output "已复制 META-INF"
}

# ---- 打包 jar ----
Write-Output ""
Write-Output "=== 打包插件 ==="
if (Test-Path $distDir) { Remove-Item $distDir -Recurse -Force }
New-Item -ItemType Directory -Path $distDir -Force | Out-Null

$jarPath = Join-Path $distDir "ime-caret-1.0.0.jar"
& $jarTool cf $jarPath -C $outDir .

if ($LASTEXITCODE -ne 0) {
    Write-Output "!! 打包失败"
    exit 1
}

$size = [Math]::Round((Get-Item $jarPath).Length / 1KB, 1)
Write-Output ("插件已生成: " + $jarPath + "  (" + $size + " KB)")
Write-Output ""
Write-Output "安装方式：设置 -> 插件 -> 齿轮 -> 从磁盘安装插件... -> 选择上面的 jar"
