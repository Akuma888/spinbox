# Converts the "iPod reFresh Four" Rockbox theme (by Ciprian Dragu, CC BY-SA 3.0) into Spinbox assets
# for the REFRESH screen style: BMP -> PNG, Rockbox's magenta (FF00FF) becomes transparent.
# The theme's fonts (Apple SF Pro Rounded) are NOT copied: their license doesn't allow it.
#   powershell -ExecutionPolicy Bypass -File tools\make_refresh_assets.ps1 -Theme <unzipped theme>\.rockbox
param([Parameter(Mandatory = $true)][string]$Theme)
Add-Type -AssemblyName System.Drawing
$app = Split-Path $PSScriptRoot
# Flat names (refresh_*.png): aapt2 on Windows stores subfolder paths with a backslash, which Android can't open.
$out = Join-Path $app 'assets'
New-Item -ItemType Directory -Force $out | Out-Null

function Convert-Bmp([string]$src, [string]$name, [switch]$KeyCorner) {
    # -KeyCorner: also make the solid background colour (top-left pixel) transparent; the pill icons were
    # drawn on the theme's own pill colour, which Spinbox draws itself.
    $in = [System.Drawing.Bitmap]::FromFile($src)
    $bmp = New-Object System.Drawing.Bitmap $in.Width, $in.Height, ([System.Drawing.Imaging.PixelFormat]::Format32bppArgb)
    $k = $in.GetPixel(0, 0)
    for ($y = 0; $y -lt $in.Height; $y++) {
        for ($x = 0; $x -lt $in.Width; $x++) {
            $c = $in.GetPixel($x, $y)
            $near = $KeyCorner -and [Math]::Abs($c.R - $k.R) -le 14 -and [Math]::Abs($c.G - $k.G) -le 14 -and [Math]::Abs($c.B - $k.B) -le 14
            if (($c.R -eq 255 -and $c.G -eq 0 -and $c.B -eq 255) -or $near) { $bmp.SetPixel($x, $y, [System.Drawing.Color]::Transparent) }
            else { $bmp.SetPixel($x, $y, $c) }
        }
    }
    $in.Dispose()
    $bmp.Save((Join-Path $out "refresh_$name.png"), [System.Drawing.Imaging.ImageFormat]::Png)
    $bmp.Dispose()
    "  refresh_$name.png"
}

$wps = Join-Path $Theme 'wps\iPod-reFresh-four'
foreach ($n in 'backdrop-sbs', 'battery', 'status', 'lossless', 'pb', 'pb_back') {
    Convert-Bmp (Join-Path $wps "$n.bmp") $n
}
foreach ($n in 'volume', 'repeat', 'shuffle') { Convert-Bmp (Join-Path $wps "$n.bmp") $n -KeyCorner }
Convert-Bmp (Join-Path $Theme 'icons\iPod-reFresh.bmp') 'icons'

@'
REFRESH screen style artwork for Spinbox

Adapted from the Rockbox theme "iPod reFresh Four" by Ciprian Dragu (v1.0, January 2022),
which itself credits iRB_Modern (I R D), Nightpod (Christian Soffke), FreshOS (c-yu / yuuiko)
and bill-2020 (Laurentiu B).

License: Creative Commons Attribution-Share Alike 3.0 (CC BY-SA 3.0)
https://creativecommons.org/licenses/by-sa/3.0/

Changes: converted from BMP to PNG with the magenta key colour made transparent; the layout
(.wps/.sbs) was re-implemented in Spinbox's own code (src/com/spinbox/player/ui/Hi.java). The theme's fonts
(Apple SF Pro Rounded) are not included; the phone's own font is used instead.

These image files are shared under the same CC BY-SA 3.0 license. The rest of Spinbox is not
covered by this notice.
'@ | Set-Content -Encoding utf8 (Join-Path $out 'refresh_LICENSE.txt')
"wrote $out"
