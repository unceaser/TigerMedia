# Builds the release binary and assembles a portable folder in dist\TPlayer.
$ErrorActionPreference = "Stop"
$root = $PSScriptRoot
Set-Location $root

& "$root\scripts\fetch-deps.ps1"

cargo build --release -p tplayer
if ($LASTEXITCODE -ne 0) { throw "cargo build failed" }

$dist = Join-Path $root "dist\TPlayer"
New-Item -ItemType Directory -Force "$dist\mpv", "$dist\fonts" | Out-Null
Copy-Item "target\release\TPlayer.exe" $dist -Force
Copy-Item "vendor\mpv\mpv.exe", "vendor\mpv\vulkan-1.dll" "$dist\mpv" -Force
Copy-Item "vendor\fonts\*" "$dist\fonts" -Force

# Ship yt-dlp with the app when it is installed, so streaming works on machines without it.
$ytdlp = Get-Command yt-dlp.exe -ErrorAction SilentlyContinue
if ($ytdlp) {
    $source = $ytdlp.Source
    $target = (Get-Item $source).Target
    if ($target) { $source = @($target)[0] }
    Copy-Item $source "$dist\mpv\yt-dlp.exe" -Force
}

# Compressed archive for sharing (about 2.5x smaller than the folder).
$zip = Join-Path $root "dist\TPlayer.zip"
Remove-Item $zip -Confirm:$false -ErrorAction SilentlyContinue
Compress-Archive -Path $dist -DestinationPath $zip -CompressionLevel Optimal

# Installer: a single exe with the archive above embedded.
Copy-Item "icons\icon.ico" "installer\icons\icon.ico" -Force
Copy-Item "ui\logo.svg" "installer\ui\logo.svg" -Force
cargo build --release -p tplayer-setup
if ($LASTEXITCODE -ne 0) { throw "installer build failed" }
$setup = Join-Path $root "dist\TPlayer-Setup.exe"
Copy-Item "target\release\TPlayer-Setup.exe" $setup -Force

"Installer:               $setup ($([math]::Round((Get-Item $setup).Length / 1MB, 1)) MB)"
"Portable build is ready: $dist"
"Archive for sharing:     $zip ($([math]::Round((Get-Item $zip).Length / 1MB, 1)) MB)"
