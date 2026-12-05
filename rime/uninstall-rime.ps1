param(
    [string]$RimeDir = (Join-Path $env:APPDATA 'Rime'),
    [string]$Schema = 'rime_ice'
)

$ErrorActionPreference = 'Stop'
$script = Join-Path $PSScriptRoot 'configure.py'
if (Get-Command py -ErrorAction SilentlyContinue) {
    & py -3 $script uninstall --rime-dir $RimeDir --schema $Schema
} else {
    & python $script uninstall --rime-dir $RimeDir --schema $Schema
}
exit $LASTEXITCODE
