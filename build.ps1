param(
    [Parameter(Mandatory = $true)]
    [string]$IdeaHome,
    [string]$JavaHome = ''
)

$ErrorActionPreference = 'Stop'
$IdeaHome = (Resolve-Path $IdeaHome).Path
if (-not $JavaHome) {
    $JavaHome = Join-Path $IdeaHome 'jbr'
}
$javac = Join-Path $JavaHome 'bin\javac.exe'
$jar = Join-Path $JavaHome 'bin\jar.exe'
if (-not (Test-Path $javac) -or -not (Test-Path $jar)) {
    throw 'Provide a JDK 25 with javac.exe and jar.exe through -JavaHome.'
}
$productInfo = Get-Content (Join-Path $IdeaHome 'product-info.json') -Raw | ConvertFrom-Json
if ($productInfo.buildNumber -notmatch '^(?:[A-Z]+-)?263\.') {
    throw 'Provide a JetBrains 2026.3 IDE (build 263).'
}
$platformLib = Join-Path $IdeaHome 'lib'
$jnaLib = Join-Path $IdeaHome 'plugins\jna-plugin\lib'
$libs = Get-ChildItem -Path $platformLib, $jnaLib -Filter '*.jar' -File -Recurse
if (-not $libs) {
    throw 'No platform libraries found.'
}

$work = Join-Path ([System.IO.Path]::GetTempPath()) ('ime-caret-' + [System.Guid]::NewGuid())
$classes = New-Item -ItemType Directory -Path (Join-Path $work 'classes') -Force
try {
    $classpath = ($libs.FullName -join ';').Replace('\', '/')
    $output = $classes.FullName.Replace('\', '/')
    $argFile = Join-Path $work 'javac.args'
    $sources = Get-ChildItem (Join-Path $PSScriptRoot 'src/main/java') -Filter '*.java' -Recurse
    $arguments = @('-encoding UTF-8', '--release 25', "-classpath `"$classpath`"", "-d `"$output`"")
    $arguments += $sources | ForEach-Object { '"' + $_.FullName.Replace('\', '/') + '"' }
    [System.IO.File]::WriteAllLines($argFile, [string[]]$arguments, (New-Object System.Text.UTF8Encoding($false)))
    & $javac "@$argFile"
    if ($LASTEXITCODE -ne 0) { throw "javac failed ($LASTEXITCODE)." }

    Copy-Item (Join-Path $PSScriptRoot 'src/main/resources/META-INF') $classes.FullName -Recurse
    [xml]$descriptor = Get-Content (Join-Path $classes.FullName 'META-INF/plugin.xml') -Raw -Encoding UTF8
    $name = 'ime-caret-' + $descriptor.'idea-plugin'.version + '.jar'
    $file = Join-Path $work $name
    & $jar cf $file -C $classes.FullName .
    if ($LASTEXITCODE -ne 0) { throw "jar failed ($LASTEXITCODE)." }

    $destination = New-Item -ItemType Directory -Path (Join-Path $PSScriptRoot 'dist') -Force
    Copy-Item $file (Join-Path $destination.FullName $name) -Force
    Write-Output (Join-Path $destination.FullName $name)
} finally {
    Remove-Item $work -Recurse -Force
}
