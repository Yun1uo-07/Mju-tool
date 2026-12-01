param(
    [int]$Port = 8788
)

$ErrorActionPreference = "Stop"
$Root = Split-Path -Parent $PSScriptRoot
Push-Location $Root
try {
    Write-Host "Serving $Root\web at http://127.0.0.1:$Port/"
    python -m http.server $Port --directory web
}
finally {
    Pop-Location
}
