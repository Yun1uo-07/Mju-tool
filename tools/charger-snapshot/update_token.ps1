<#
.SYNOPSIS
  一键热更新 GitHub Actions 充电桩只读快照 Token（3 秒完成，免改代码免重新部署）
.DESCRIPTION
  直接粘贴电脑微信 DevTools 复制出来的 `document.cookie`、整段 `MyUser_session_id=...` 或裸 JWT，
  脚本会自动提取纯 JWT、本地解码显示过期时间，并通过 `gh secret set` 更新 Secret 后立即触发一次快照刷新。
.EXAMPLE
  .\tools\charger-snapshot\update_token.ps1
  .\tools\charger-snapshot\update_token.ps1 -Repo "Yun1uo-07/Mju-tool" -RawToken "eyJ..."
#>
param(
    [string]$Repo = "",
    [string]$RawToken = "",
    [switch]$NoTrigger
)

$ErrorActionPreference = "Stop"

if (-not (Get-Command gh -ErrorAction SilentlyContinue)) {
    Write-Error "未找到 GitHub CLI (gh)，请先安装：winget install GitHub.cli 并执行 gh auth login"
    exit 1
}

if ([string]::IsNullOrWhiteSpace($RawToken)) {
    Write-Host "请粘贴任意格式的充电桩凭证（支持 document.cookie / MyUser_session_id=... / 裸 JWT / cURL）：" -ForegroundColor Cyan
    $RawToken = Read-Host "Token / Cookie"
}

$m = [regex]::Match($RawToken, 'eyJ[A-Za-z0-9_-]{10,}\.[A-Za-z0-9_-]{10,}\.[A-Za-z0-9_-]{10,}')
if (-not $m.Success) {
    Write-Error "未能从输入中提取出合法的 JWT（应以 eyJ 开头且包含两段点号）。"
    exit 1
}
$jwt = $m.Value

# 本地解析 JWT exp 预览有效期（不外泄任何数据）
try {
    $payloadB64 = $jwt.Split('.')[1].Replace('-', '+').Replace('_', '/')
    switch ($payloadB64.Length % 4) {
        2 { $payloadB64 += '==' }
        3 { $payloadB64 += '=' }
    }
    $payloadJson = [System.Text.Encoding]::UTF8.GetString([System.Convert]::FromBase64String($payloadB64)) | ConvertFrom-Json
    if ($payloadJson.exp) {
        $expUtc = [DateTimeOffset]::FromUnixTimeSeconds([long]$payloadJson.exp).ToLocalTime()
        Write-Host ("检测到有效 JWT，预计过期时间：{0:yyyy-MM-dd HH:mm:ss}" -f $expUtc) -ForegroundColor Green
    }
} catch {
    Write-Host "JWT 格式有效（未能解码 exp 字段，将继续写入）。" -ForegroundColor Yellow
}

$repoArgs = @()
if (-not [string]::IsNullOrWhiteSpace($Repo)) {
    $repoArgs = @("-R", $Repo)
}

Write-Host "正在更新 GitHub Secret: CHARGER_JWT ..." -ForegroundColor Cyan
$jwt | gh secret set CHARGER_JWT @repoArgs
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }

if (-not $NoTrigger) {
    Write-Host "正在立即触发一次 Charger Live Snapshot 工作流刷新快照..." -ForegroundColor Cyan
    gh workflow run charger-snapshot.yml @repoArgs
    if ($LASTEXITCODE -eq 0) {
        Write-Host "已完成热更新并触发刷新！约 20 秒后全校 App 即可拉到最新 23 台桩空口状态。" -ForegroundColor Green
    }
} else {
    Write-Host "已完成 CHARGER_JWT 热更新。" -ForegroundColor Green
}
