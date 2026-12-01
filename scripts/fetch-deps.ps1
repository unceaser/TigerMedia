# Downloads the runtime dependencies into vendor/:
#   - mpv (official Windows build, verified by SHA-256)
#   - Montserrat font files used for subtitles (SIL Open Font License)
$ErrorActionPreference = "Stop"
$ProgressPreference = "SilentlyContinue"

$root = Split-Path -Parent $PSScriptRoot

# ---- mpv
$mpvDir = Join-Path $root "vendor\mpv"
if (-not (Test-Path (Join-Path $mpvDir "mpv.exe"))) {
    $version = "0.41.0"
    $url = "https://github.com/mpv-player/mpv/releases/download/v$version/mpv-v$version-x86_64-pc-windows-msvc.zip"
    $sha256 = "4e197f729f5071c6772f35fffd96e0f36e3e8a044bd9479b136bb09b7c6a80ff"
    $zip = Join-Path ([System.IO.Path]::GetTempPath()) "mpv-$version.zip"

    Invoke-WebRequest -Uri $url -OutFile $zip -UseBasicParsing
    $actual = (Get-FileHash $zip -Algorithm SHA256).Hash.ToLower()
    if ($actual -ne $sha256) {
        Remove-Item $zip -Confirm:$false
        throw "mpv download hash mismatch: $actual"
    }
    New-Item -ItemType Directory -Force $mpvDir | Out-Null
    Expand-Archive -Path $zip -DestinationPath $mpvDir -Force
    Remove-Item $zip -Confirm:$false
    Remove-Item (Join-Path $mpvDir "mpv.pdb") -Confirm:$false -ErrorAction SilentlyContinue
    "mpv $version installed to $mpvDir"
}

# ---- Montserrat
$fontDir = Join-Path $root "vendor\fonts"
New-Item -ItemType Directory -Force $fontDir | Out-Null
$base = "https://github.com/JulietaUla/Montserrat/raw/master"
$files = @{
    "Montserrat-Regular.ttf"    = "$base/fonts/ttf/Montserrat-Regular.ttf"
    "Montserrat-Italic.ttf"     = "$base/fonts/ttf/Montserrat-Italic.ttf"
    "Montserrat-Bold.ttf"       = "$base/fonts/ttf/Montserrat-Bold.ttf"
    "Montserrat-BoldItalic.ttf" = "$base/fonts/ttf/Montserrat-BoldItalic.ttf"
    "OFL.txt"                   = "$base/OFL.txt"
}
foreach ($name in $files.Keys) {
    $target = Join-Path $fontDir $name
    if (-not (Test-Path $target)) {
        Invoke-WebRequest -Uri $files[$name] -OutFile $target -UseBasicParsing
        "downloaded $name"
    }
}
