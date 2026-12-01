param(
    [ValidateSet("Debug", "Release")]
    [string]$Configuration = "Debug",
    [string]$OutDir = "dist"
)

$ErrorActionPreference = "Stop"
$Root = Split-Path -Parent $PSScriptRoot
Push-Location $Root
try {
    & .\gradlew.bat ":app:assemble$Configuration" --console=plain
    if ($LASTEXITCODE -ne 0) { throw "Gradle build failed with exit code $LASTEXITCODE" }

    $source = if ($Configuration -eq "Release") {
        "app\build\outputs\apk\release\app-release.apk"
    } else {
        "app\build\outputs\apk\debug\app-debug.apk"
    }
    if (-not (Test-Path $source)) { throw "APK not found: $source" }

    $versionLine = Select-String -Path "app\build.gradle.kts" -Pattern 'versionName\s*=\s*"([^"]+)"' | Select-Object -First 1
    $version = if ($versionLine) { $versionLine.Matches[0].Groups[1].Value } else { "dev" }
    New-Item -ItemType Directory -Force -Path $OutDir | Out-Null
    $target = Join-Path $OutDir "MjuCampus-v$version-$($Configuration.ToLower()).apk"
    Copy-Item $source $target -Force
    Write-Host "APK -> $target"
}
finally {
    Pop-Location
}
