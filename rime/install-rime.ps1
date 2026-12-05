$ErrorActionPreference = 'Stop'

# Install Rime ascii-mode reporter (reversible)
#   1. copy ime_state.lua into %APPDATA%\Rime\lua
#   2. backup rime_ice.custom.yaml
#   3. write filters patch (init/fini + option notifier)
#   4. redeploy Weasel

$rimeDir = Join-Path $env:APPDATA "Rime"
$luaDir  = Join-Path $rimeDir "lua"
$custom  = Join-Path $rimeDir "rime_ice.custom.yaml"
$scriptDir = Split-Path -Parent $MyInvocation.MyCommand.Path

Write-Output "Rime user dir: $rimeDir"
if (-not (Test-Path $rimeDir)) {
    throw "Rime user dir not found: $rimeDir"
}

# ---------- 1. install lua ----------
New-Item -ItemType Directory -Path $luaDir -Force | Out-Null
$srcLua = Join-Path $scriptDir "lua\ime_state.lua"
if (-not (Test-Path $srcLua)) {
    throw "ime_state.lua not found: $srcLua"
}
Copy-Item $srcLua (Join-Path $luaDir "ime_state.lua") -Force
Write-Output "[1/4] ime_state.lua installed"

# ---------- 2. backup once ----------
$backup = $custom + ".bak_imecaret"
if (-not (Test-Path $backup)) {
    if (Test-Path $custom) {
        Copy-Item $custom $backup -Force
    }
    else {
        Set-Content -Path $custom -Value "patch:" -Encoding UTF8
        Copy-Item $custom $backup -Force
    }
    Write-Output "[2/4] backup created"
}
else {
    Write-Output "[2/4] backup already exists (kept origina)"
}

# ---------- 3. rebuild custom from backup, apply filter patch ----------
$orig = Get-Content $backup -Raw -Encoding UTF8
if ($null -eq $orig) { $orig = "patch:" }

# strip any previous ime_state wiring
$orig = $orig -replace '(?m)^\s*"engine/processors/@before 0":\s*"lua_processor@\*ime_state"\s*\r?\n', ''

$patchLine = '  "engine/filters/@before 0": "lua_filter@*ime_state"'

if (-not ($orig -match [regex]::Escape("ime_state"))) {
    if ($orig -match "(?m)^\s*patch\s*:\s*$") {
        $orig = $orig -replace "(?m)^(\s*patch\s*:\s*)$", ("`$1`r`n" + $patchLine)
    }
    else {
        $orig = $orig.TrimEnd() + "`r`npatch:`r`n" + $patchLine + "`r`n"
    }
}

[System.IO.File]::WriteAllText($custom, $orig, (New-Object System.Text.UTF8Encoding($false)))
Write-Output "[3/4] filter patch written"

# ---------- 4. redeploy ----------
$weasel = "C:\Program Files\Rime\weasel-0.17.0\WeaselDeployer.exe"
if (Test-Path $weasel) {
    & $weasel "/re deploy"
    Write-Output "[4/4] Weasel redeploy triggered"
}
else {
    Write-Output "[4/4] WeaselDeployer not found, redeploy manually"
}

Write-Output ""
Write-Output "Done. Please redeploy Weasel by tray icon if needed."
Write-Output "State file: $env:TEMP\rime_ime_state.txt"
