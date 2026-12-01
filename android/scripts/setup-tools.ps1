# Installs a portable Android build toolchain (JDK 17, Android SDK, Gradle) into D:\Projects\AndroidTools.
# Nothing is installed system-wide; build.ps1 points JAVA_HOME / ANDROID_HOME at this folder.
param([string]$Tools = "D:\Projects\AndroidTools")

$ErrorActionPreference = "Stop"
$ProgressPreference = "SilentlyContinue"
New-Item -ItemType Directory -Force $Tools, "$Tools\dl" | Out-Null

function Get-Zip($url, $name) {
    $zip = "$Tools\dl\$name"
    if (-not (Test-Path $zip)) { Write-Host "downloading $name"; Invoke-WebRequest $url -OutFile $zip -UseBasicParsing }
    return $zip
}

# ---- JDK 17 (Microsoft Build of OpenJDK)
if (-not (Test-Path "$Tools\jdk\bin\java.exe")) {
    $zip = Get-Zip "https://aka.ms/download-jdk/microsoft-jdk-17-windows-x64.zip" "jdk17.zip"
    Expand-Archive $zip "$Tools\jdk-tmp" -Force
    Move-Item (Get-ChildItem "$Tools\jdk-tmp" -Directory | Select-Object -First 1).FullName "$Tools\jdk"
    Remove-Item "$Tools\jdk-tmp" -Recurse -Force
}

# ---- Gradle
$gradleVersion = "8.14.3"
if (-not (Test-Path "$Tools\gradle\bin\gradle.bat")) {
    $zip = Get-Zip "https://services.gradle.org/distributions/gradle-$gradleVersion-bin.zip" "gradle.zip"
    Expand-Archive $zip "$Tools\gradle-tmp" -Force
    Move-Item "$Tools\gradle-tmp\gradle-$gradleVersion" "$Tools\gradle"
    Remove-Item "$Tools\gradle-tmp" -Recurse -Force
}

# ---- Android SDK command-line tools
$sdk = "$Tools\sdk"
if (-not (Test-Path "$sdk\cmdline-tools\latest\bin\sdkmanager.bat")) {
    $zip = Get-Zip "https://dl.google.com/android/repository/commandlinetools-win-14742923_latest.zip" "cmdline-tools.zip"
    Expand-Archive $zip "$Tools\clt-tmp" -Force
    New-Item -ItemType Directory -Force "$sdk\cmdline-tools" | Out-Null
    Move-Item "$Tools\clt-tmp\cmdline-tools" "$sdk\cmdline-tools\latest"
    Remove-Item "$Tools\clt-tmp" -Recurse -Force
}

$env:JAVA_HOME = "$Tools\jdk"
$env:ANDROID_HOME = $sdk
$env:Path = "$Tools\jdk\bin;$env:Path"
$sdkmanager = "$sdk\cmdline-tools\latest\bin\sdkmanager.bat"

# Accept the Android SDK licences and install the build packages.
# (sdkmanager reads the answers from a file; piping them from PowerShell does not reach it.)
$yes = "$Tools\dl\yes.txt"
(1..80 | ForEach-Object { "y" }) -join "`r`n" | Out-File $yes -Encoding ascii
cmd /c "`"$sdkmanager`" --sdk_root=`"$sdk`" --licenses < `"$yes`"" | Out-Null
cmd /c "`"$sdkmanager`" --sdk_root=`"$sdk`" platform-tools platforms;android-36 build-tools;36.0.0 < `"$yes`"" | Select-Object -Last 3

& "$Tools\jdk\bin\java.exe" -version
"tools ready in $Tools"
