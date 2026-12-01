# Generates the TPlayer logo: icons/icon.ico, icons/icon.png and ui/logo.svg.
# The artwork is defined once as SVG path data (M/L/C/Z, absolute, 256x256 box)
# and rasterised with GDI+, so the icon and the in-app logo always match.
Add-Type -AssemblyName System.Drawing

$root = Split-Path -Parent $PSScriptRoot
$iconDir = Join-Path $root "icons"
New-Item -ItemType Directory -Force $iconDir | Out-Null

$gradTop = "#6FE38B"
$gradBottom = "#12A150"
$ink = "#15994A"      # stripes, eye and nose (cut into the white silhouette)

$white = "#FFFFFF"

# Circle as four Bezier segments (the path parser only knows M/L/C/Z).
function Circle([double]$cx, [double]$cy, [double]$r) {
    $k = [math]::Round($r * 0.5523, 2)
    "M $($cx - $r) $cy C $($cx - $r) $($cy - $k) $($cx - $k) $($cy - $r) $cx $($cy - $r) " +
    "C $($cx + $k) $($cy - $r) $($cx + $r) $($cy - $k) $($cx + $r) $cy " +
    "C $($cx + $r) $($cy + $k) $($cx + $k) $($cy + $r) $cx $($cy + $r) " +
    "C $($cx - $k) $($cy + $r) $($cx - $r) $($cy + $k) $($cx - $r) $cy Z"
}

# Tiger face, front view, symmetric about x = 128.
$shapes = @(
    # ears
    @{ fill = $white; d = (Circle 66 76 30) },
    @{ fill = $white; d = (Circle 190 76 30) },
    @{ fill = $ink; d = (Circle 66 76 14) },
    @{ fill = $ink; d = (Circle 190 76 14) },
    # head
    @{ fill = $white; d = "M 128 60 C 152 60 174 68 190 86 C 208 106 216 132 212 158 C 208 186 184 206 158 213 C 148 216 138 218 128 218 C 118 218 108 216 98 213 C 72 206 48 186 44 158 C 40 132 48 106 66 86 C 82 68 104 60 128 60 Z" },
    # forehead stripes
    @{ fill = $ink; d = "M 123 61 L 133 61 C 134 78 132 94 128 108 C 124 94 122 78 123 61 Z" },
    @{ fill = $ink; d = "M 99 65 C 102 80 108 93 116 104 C 103 97 94 84 90 69 Z" },
    @{ fill = $ink; d = "M 157 65 C 154 80 148 93 140 104 C 153 97 162 84 166 69 Z" },
    # cheek stripes
    @{ fill = $ink; d = "M 45 136 C 59 137 71 142 80 151 C 67 151 55 149 44 147 Z" },
    @{ fill = $ink; d = "M 49 168 C 61 166 73 168 84 175 C 72 178 62 179 54 181 Z" },
    @{ fill = $ink; d = "M 211 136 C 197 137 185 142 176 151 C 189 151 201 149 212 147 Z" },
    @{ fill = $ink; d = "M 207 168 C 195 166 183 168 172 175 C 184 178 194 179 202 181 Z" },
    # eyes with highlights
    @{ fill = $ink; d = "M 80 138 C 86 124 106 122 114 136 C 108 150 88 152 80 138 Z" },
    @{ fill = $ink; d = "M 176 138 C 170 124 150 122 142 136 C 148 150 168 152 176 138 Z" },
    @{ fill = $white; d = (Circle 92 133 4.5) },
    @{ fill = $white; d = (Circle 154 133 4.5) },
    # nose and mouth
    @{ fill = $ink; d = "M 113 165 C 119 161 137 161 143 165 C 141 176 133 182 128 182 C 123 182 115 176 113 165 Z" },
    @{ fill = $ink; d = "M 126 181 L 130 181 L 130 189 C 134 197 146 197 152 189 L 156 192 C 148 204 134 204 128 196 C 122 204 108 204 100 192 L 104 189 C 110 197 122 197 126 189 Z" }
)

function ConvertTo-GraphicsPath([string]$d, [single]$scale) {
    $path = New-Object System.Drawing.Drawing2D.GraphicsPath
    $tokens = $d.Trim() -split "\s+"
    $i = 0
    $cur = $null
    while ($i -lt $tokens.Count) {
        $cmd = $tokens[$i]; $i++
        switch ($cmd) {
            "M" {
                $path.StartFigure()
                $cur = New-Object System.Drawing.PointF ([single]([double]$tokens[$i] * $scale)), ([single]([double]$tokens[$i + 1] * $scale))
                $i += 2
            }
            "L" {
                $p = New-Object System.Drawing.PointF ([single]([double]$tokens[$i] * $scale)), ([single]([double]$tokens[$i + 1] * $scale))
                $path.AddLine($cur, $p); $cur = $p; $i += 2
            }
            "C" {
                $a = New-Object System.Drawing.PointF ([single]([double]$tokens[$i] * $scale)), ([single]([double]$tokens[$i + 1] * $scale))
                $b = New-Object System.Drawing.PointF ([single]([double]$tokens[$i + 2] * $scale)), ([single]([double]$tokens[$i + 3] * $scale))
                $p = New-Object System.Drawing.PointF ([single]([double]$tokens[$i + 4] * $scale)), ([single]([double]$tokens[$i + 5] * $scale))
                $path.AddBezier($cur, $a, $b, $p); $cur = $p; $i += 6
            }
            "Z" { $path.CloseFigure() }
        }
    }
    return ,$path
}

function New-LogoPng([int]$size) {
    $scale = [single]($size / 256.0)
    $bmp = New-Object System.Drawing.Bitmap $size, $size
    $g = [System.Drawing.Graphics]::FromImage($bmp)
    $g.SmoothingMode = [System.Drawing.Drawing2D.SmoothingMode]::AntiAlias
    $g.PixelOffsetMode = [System.Drawing.Drawing2D.PixelOffsetMode]::HighQuality
    $g.Clear([System.Drawing.Color]::Transparent)

    # rounded-square background
    $r = [single](58 * $scale); $d = [single]($r * 2); $w = [single]$size
    $bg = New-Object System.Drawing.Drawing2D.GraphicsPath
    $bg.AddArc(0, 0, $d, $d, 180, 90)
    $bg.AddArc($w - $d, 0, $d, $d, 270, 90)
    $bg.AddArc($w - $d, $w - $d, $d, $d, 0, 90)
    $bg.AddArc(0, $w - $d, $d, $d, 90, 90)
    $bg.CloseFigure()
    $rect = New-Object System.Drawing.RectangleF 0, 0, $w, $w
    $brush = New-Object System.Drawing.Drawing2D.LinearGradientBrush $rect, ([System.Drawing.ColorTranslator]::FromHtml($gradTop)), ([System.Drawing.ColorTranslator]::FromHtml($gradBottom)), 50
    $g.FillPath($brush, $bg)

    foreach ($shape in $shapes) {
        $path = ConvertTo-GraphicsPath $shape.d $scale
        $fill = New-Object System.Drawing.SolidBrush ([System.Drawing.ColorTranslator]::FromHtml($shape.fill))
        $g.FillPath($fill, $path)
    }
    $g.Dispose()

    $ms = New-Object System.IO.MemoryStream
    $bmp.Save($ms, [System.Drawing.Imaging.ImageFormat]::Png)
    $bmp.Dispose()
    return ,$ms.ToArray()
}

# PNG + ICO
$sizes = 16, 24, 32, 48, 64, 128, 256
$images = @{}
foreach ($s in $sizes) { $images[$s] = New-LogoPng $s }
[System.IO.File]::WriteAllBytes((Join-Path $iconDir "icon.png"), (New-LogoPng 512))

$out = New-Object System.IO.MemoryStream
$bw = New-Object System.IO.BinaryWriter $out
$bw.Write([uint16]0); $bw.Write([uint16]1); $bw.Write([uint16]$sizes.Count)
$offset = 6 + 16 * $sizes.Count
foreach ($s in $sizes) {
    $b = if ($s -ge 256) { 0 } else { $s }
    $bw.Write([byte]$b); $bw.Write([byte]$b); $bw.Write([byte]0); $bw.Write([byte]0)
    $bw.Write([uint16]1); $bw.Write([uint16]32)
    $bw.Write([uint32]$images[$s].Length); $bw.Write([uint32]$offset)
    $offset += $images[$s].Length
}
foreach ($s in $sizes) { $bw.Write([byte[]]$images[$s]) }
$bw.Flush()
[System.IO.File]::WriteAllBytes((Join-Path $iconDir "icon.ico"), $out.ToArray())

# SVG for the UI
$svg = @("<svg xmlns=`"http://www.w3.org/2000/svg`" viewBox=`"0 0 256 256`">",
    "<defs><linearGradient id=`"g`" x1=`"0`" y1=`"0`" x2=`"1`" y2=`"1`"><stop offset=`"0`" stop-color=`"$gradTop`"/><stop offset=`"1`" stop-color=`"$gradBottom`"/></linearGradient></defs>",
    "<rect width=`"256`" height=`"256`" rx=`"58`" fill=`"url(#g)`"/>")
foreach ($shape in $shapes) { $svg += "<path fill=`"$($shape.fill)`" d=`"$($shape.d)`"/>" }
$svg += "</svg>"
[System.IO.File]::WriteAllText((Join-Path $root "ui\logo.svg"), ($svg -join "`n"), (New-Object System.Text.UTF8Encoding $false))

"logo written: icons\icon.ico, icons\icon.png, ui\logo.svg"
