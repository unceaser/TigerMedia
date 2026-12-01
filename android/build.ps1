# Builds the Android app (phone, tablet and Android TV) with the portable toolchain.
#   .\build.ps1            release APKs -> ..\dist\android
#   .\build.ps1 -Debug     debug APK only (faster, for testing)
param([switch]$Debug, [string]$Tools = "D:\Projects\AndroidTools")

$ErrorActionPreference = "Stop"
$android = $PSScriptRoot
Set-Location $android

if (-not (Test-Path "$Tools\sdk\platforms")) { & "$android\scripts\setup-tools.ps1" -Tools $Tools }
& "$android\scripts\make-assets.ps1" | Out-Null

$env:JAVA_HOME = "$Tools\jdk"
$env:ANDROID_HOME = "$Tools\sdk"
$env:ANDROID_SDK_ROOT = "$Tools\sdk"
$env:GRADLE_USER_HOME = "$Tools\gradle-home"
$env:Path = "$Tools\jdk\bin;$env:Path"
[System.IO.File]::WriteAllText("$android\local.properties", "sdk.dir=$($Tools.Replace('\', '/'))/sdk`n")

$task = if ($Debug) { "assembleDebug" } else { "assembleRelease" }
& "$Tools\gradle\bin\gradle.bat" $task --console=plain -q --no-daemon
if ($LASTEXITCODE -ne 0) { throw "gradle build failed" }

$variant = if ($Debug) { "debug" } else { "release" }
$out = Join-Path (Split-Path -Parent $android) "dist\android"
New-Item -ItemType Directory -Force $out | Out-Null
Get-ChildItem "$android\app\build\outputs\apk\$variant\*.apk" | ForEach-Object {
    $name = $_.Name -replace '^app-', 'TPlayer-' -replace "-$variant", ''
    if ($Debug) { $name = $name -replace '\.apk$', '-debug.apk' }
    Copy-Item $_.FullName (Join-Path $out $name) -Force
    "{0,-34} {1,6:N1} MB" -f $name, ($_.Length / 1MB)
}
"APKs are in $out"
