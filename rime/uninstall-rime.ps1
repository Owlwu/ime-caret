$ErrorActionPreference = 'Continue'

# ============================================================
# 卸载小狼毫状态上报，恢复到安装前状态
# ============================================================

$rimeDir = Join-Path $env:APPDATA "Rime"
$luaFile = Join-Path $rimeDir "lua\ime_state.lua"
$custom  = Join-Path $rimeDir "rime_ice.custom.yaml"
$backup  = $custom + ".bak_imecaret"

# 1. 恢复配置
if (Test-Path $backup) {
    Copy-Item $backup $custom -Force
    Remove-Item $backup -Force
    Write-Output "[1/3] 已从备份恢复 rime_ice.custom.yaml"
} else {
    # 没有备份：移除我们加的补丁行
    if (Test-Path $custom) {
        $content = Get-Content $custom -Raw -Encoding UTF8
        $content = $content -replace '(?m)^\s*"engine/processors/@before 0":\s*"lua_processor@\*ime_state"\s*\r?\n', ''
        [System.IO.File]::WriteAllText($custom, $content, (New-Object System.Text.UTF8Encoding($false)))
        Write-Output "[1/3] 已移除补丁行（无备份可恢复）"
    }
}

# 2. 删除 lua
if (Test-Path $luaFile) {
    Remove-Item $luaFile -Force
    Write-Output "[2/3] 已删除 ime_state.lua"
}

# 3. 删除状态文件
$stateFile = Join-Path $env:TEMP "rime_ime_state.txt"
if (Test-Path $stateFile) {
    Remove-Item $stateFile -Force
    Write-Output "[3/3] 已删除状态文件"
}

# 4. 重载
$weasel = "C:\Program Files\Rime\weasel-0.17.0\WeaselDeployer.exe"
if (Test-Path $weasel) {
    & $weasel "/re deploy"
    Write-Output "已触发小狼毫重新部署"
}

Write-Output ""
Write-Output "卸载完成。"
