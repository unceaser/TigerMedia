# Generates the Android artwork from the shared logo (ui/logo.svg):
#   res/drawable/ic_logo.xml                 - full logo (in-app)
#   res/drawable/ic_launcher_foreground.xml  - adaptive icon foreground (tiger only)
#   res/drawable/ic_launcher_background.xml  - adaptive icon background (green gradient)
#   res/mipmap-anydpi-v26/ic_launcher.xml
#   res/drawable-xhdpi/tv_banner.png         - Android TV launcher banner (320x180 dp)
# Also copies the Montserrat subtitle fonts into assets/fonts.
Add-Type -AssemblyName System.Drawing

$android = Split-Path -Parent $PSScriptRoot
$root = Split-Path -Parent $android
$res = Join-Path $android "app\src\main\res"
$utf8 = New-Object System.Text.UTF8Encoding $false

$svg = [System.IO.File]::ReadAllText((Join-Path $root "ui\logo.svg"))
$gradTop = ([regex]'offset="0" stop-color="(#[0-9A-Fa-f]{6})"').Match($svg).Groups[1].Value
$gradBottom = ([regex]'offset="1" stop-color="(#[0-9A-Fa-f]{6})"').Match($svg).Groups[1].Value
$shapes = foreach ($m in ([regex]'<path fill="(#[0-9A-Fa-f]{6})" d="([^"]+)"').Matches($svg)) {
    @{ fill = $m.Groups[1].Value; d = $m.Groups[2].Value }
}

function Write-Res($relative, $text) {
    $path = Join-Path $res $relative
    New-Item -ItemType Directory -Force (Split-Path -Parent $path) | Out-Null
    [System.IO.File]::WriteAllText($path, $text, $utf8)
}

$paths = ($shapes | ForEach-Object { "        <path android:fillColor=`"$($_.fill)`" android:pathData=`"$($_.d)`" />" }) -join "`n"
$gradient = @"
            <aapt:attr name="android:fillColor">
                <gradient android:type="linear" android:startX="0" android:startY="0" android:endX="256" android:endY="256">
                    <item android:offset="0" android:color="$gradTop" />
                    <item android:offset="1" android:color="$gradBottom" />
                </gradient>
            </aapt:attr>
"@

Write-Res "drawable\ic_logo.xml" @"
<?xml version="1.0" encoding="utf-8"?>
<vector xmlns:android="http://schemas.android.com/apk/res/android"
    xmlns:aapt="http://schemas.android.com/aapt"
    android:width="96dp" android:height="96dp" android:viewportWidth="256" android:viewportHeight="256">
    <path android:pathData="M58,0H198A58,58 0 0 1 256,58V198A58,58 0 0 1 198,256H58A58,58 0 0 1 0,198V58A58,58 0 0 1 58,0Z">
$gradient
    </path>
    <group>
$paths
    </group>
</vector>
"@

# Adaptive icon: the tiger is scaled into the 66dp safe zone of the 108dp canvas.
Write-Res "drawable\ic_launcher_foreground.xml" @"
<?xml version="1.0" encoding="utf-8"?>
<vector xmlns:android="http://schemas.android.com/apk/res/android"
    android:width="108dp" android:height="108dp" android:viewportWidth="108" android:viewportHeight="108">
    <group android:scaleX="0.3" android:scaleY="0.3" android:translateX="15.6" android:translateY="13.6">
$paths
    </group>
</vector>
"@

Write-Res "drawable\ic_launcher_background.xml" @"
<?xml version="1.0" encoding="utf-8"?>
<vector xmlns:android="http://schemas.android.com/apk/res/android"
    xmlns:aapt="http://schemas.android.com/aapt"
    android:width="108dp" android:height="108dp" android:viewportWidth="256" android:viewportHeight="256">
    <path android:pathData="M0,0H256V256H0Z">
$gradient
    </path>
</vector>
"@

Write-Res "mipmap-anydpi-v26\ic_launcher.xml" @"
<?xml version="1.0" encoding="utf-8"?>
<adaptive-icon xmlns:android="http://schemas.android.com/apk/res/android">
    <background android:drawable="@drawable/ic_launcher_background" />
    <foreground android:drawable="@drawable/ic_launcher_foreground" />
</adaptive-icon>
"@

# ---- TV banner (640x360 px = 320x180 dp at xhdpi)
function ConvertTo-GraphicsPath([string]$d, [single]$scale, [single]$dx, [single]$dy) {
    $path = New-Object System.Drawing.Drawing2D.GraphicsPath
    $tokens = $d.Trim() -split "\s+"
    $i = 0; $cur = $null
    function P($x, $y) { New-Object System.Drawing.PointF ([single]([double]$x * $scale + $dx)), ([single]([double]$y * $scale + $dy)) }
    while ($i -lt $tokens.Count) {
        $cmd = $tokens[$i]; $i++
        switch ($cmd) {
            "M" { $path.StartFigure(); $cur = P $tokens[$i] $tokens[$i + 1]; $i += 2 }
            "L" { $p = P $tokens[$i] $tokens[$i + 1]; $path.AddLine($cur, $p); $cur = $p; $i += 2 }
            "C" {
                $a = P $tokens[$i] $tokens[$i + 1]; $b = P $tokens[$i + 2] $tokens[$i + 3]; $p = P $tokens[$i + 4] $tokens[$i + 5]
                $path.AddBezier($cur, $a, $b, $p); $cur = $p; $i += 6
            }
            "Z" { $path.CloseFigure() }
        }
    }
    return ,$path
}

$w = 640; $h = 360
$bmp = New-Object System.Drawing.Bitmap $w, $h
$g = [System.Drawing.Graphics]::FromImage($bmp)
$g.SmoothingMode = [System.Drawing.Drawing2D.SmoothingMode]::AntiAlias
$g.TextRenderingHint = [System.Drawing.Text.TextRenderingHint]::AntiAliasGridFit
$rect = New-Object System.Drawing.RectangleF 0, 0, $w, $h
$bg = New-Object System.Drawing.Drawing2D.LinearGradientBrush $rect, ([System.Drawing.ColorTranslator]::FromHtml($gradTop)), ([System.Drawing.ColorTranslator]::FromHtml($gradBottom)), 35
$g.FillRectangle($bg, $rect)
$scale = [single]0.86; $dx = [single]40; $dy = [single](($h - 256 * $scale) / 2)
foreach ($shape in $shapes) {
    $brush = New-Object System.Drawing.SolidBrush ([System.Drawing.ColorTranslator]::FromHtml($shape.fill))
    $g.FillPath($brush, (ConvertTo-GraphicsPath $shape.d $scale $dx $dy))
}
$font = New-Object System.Drawing.Font "Segoe UI", 62, ([System.Drawing.FontStyle]::Bold), ([System.Drawing.GraphicsUnit]::Pixel)
$fmt = New-Object System.Drawing.StringFormat; $fmt.LineAlignment = [System.Drawing.StringAlignment]::Center
$g.DrawString("TPlayer", $font, [System.Drawing.Brushes]::White, (New-Object System.Drawing.RectangleF 300, 0, 340, $h), $fmt)
$g.Dispose()
$banner = Join-Path $res "drawable-xhdpi\tv_banner.png"
New-Item -ItemType Directory -Force (Split-Path -Parent $banner) | Out-Null
$bmp.Save($banner, [System.Drawing.Imaging.ImageFormat]::Png); $bmp.Dispose()

# ---- Subtitle fonts
$fonts = Join-Path $android "app\src\main\assets\fonts"
New-Item -ItemType Directory -Force $fonts | Out-Null
Copy-Item (Join-Path $root "vendor\fonts\*.ttf") $fonts -Force

"android assets written"
