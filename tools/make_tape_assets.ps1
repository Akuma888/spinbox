# Converts the "retroTape" Rockbox theme v3.0 (by Humberto Santana, CC BY-SA 3.0) into Spinbox assets
# for the TAPE screen style: BMP -> PNG, Rockbox's magenta (FF00FF) becomes transparent.
# The theme ships no font files; Spinbox uses the phone's fonts.
#   powershell -ExecutionPolicy Bypass -File tools\make_tape_assets.ps1 -Theme <unzipped theme>\.rockbox
# Flat names (tape_*.png): aapt2 on Windows stores subfolder paths with a backslash, which Android can't open.
param([Parameter(Mandatory = $true)][string]$Theme)
Add-Type -AssemblyName System.Drawing
$app = Split-Path $PSScriptRoot
$out = Join-Path $app 'assets'
New-Item -ItemType Directory -Force $out | Out-Null

function Convert-Bmp([string]$src, [string]$name) {
    $in = [System.Drawing.Bitmap]::FromFile($src)
    $bmp = New-Object System.Drawing.Bitmap $in.Width, $in.Height, ([System.Drawing.Imaging.PixelFormat]::Format32bppArgb)
    for ($y = 0; $y -lt $in.Height; $y++) {
        for ($x = 0; $x -lt $in.Width; $x++) {
            $c = $in.GetPixel($x, $y)
            if ($c.R -eq 255 -and $c.G -eq 0 -and $c.B -eq 255) { $bmp.SetPixel($x, $y, [System.Drawing.Color]::Transparent) }
            else { $bmp.SetPixel($x, $y, $c) }
        }
    }
    $in.Dispose()
    $bmp.Save((Join-Path $out "tape_$name.png"), [System.Drawing.Imaging.ImageFormat]::Png)
    $bmp.Dispose()
    "  tape_$name.png"
}

$wps = Join-Path $Theme 'wps\retroTape'
Convert-Bmp (Join-Path $wps 'retroTape_bg.bmp') 'deck'
Convert-Bmp (Join-Path $Theme 'backdrops\retroTape_bd.bmp') 'jcard'
foreach ($n in 'pb', 'pb2', 'wheel', 'batt', 'charge', 'vol', 'Repeat', 'shuffle', 'play', 'pause', 'ffw', 'rew', 'mec_in', 'hdd') {
    Convert-Bmp (Join-Path $wps "$n.bmp") $n.ToLower()
}

@'
TAPE screen style artwork for Spinbox

Modified/Derived from retroTape theme for iPod Video (CC-BY-SA 3.0) by Humberto Santana.
(retroTape v3.0, February 2010. Original graphics; layout and general idea based on "phkTape" by
Paulo Henrique Kikunaga; refined wheel images by Wesley Clifford "Yotto".)

License: Creative Commons Attribution-Share Alike 3.0 (CC BY-SA 3.0)
https://creativecommons.org/licenses/by-sa/3.0/

Changes: converted from BMP to PNG with the magenta key colour made transparent; the layout
(.wps/.sbs) was re-implemented in Spinbox's own code (src/com/spinbox/player/ui/Hi.java and
NowPlayingScreen.java). The theme's fonts (Nimbus, Nedore) were not included in the theme
package; the phone's own fonts are used instead.

These image files are shared under the same CC BY-SA 3.0 license. The rest of Spinbox is not
covered by this notice.
'@ | Set-Content -Encoding utf8 (Join-Path $out 'tape_LICENSE.txt')
"wrote $out"
