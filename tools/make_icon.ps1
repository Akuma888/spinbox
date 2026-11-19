# Draws the Spinbox launcher icon as 48x48 pixel art, scaled 4x (nearest) to res\mipmap\ic_launcher.png.
#   powershell -ExecutionPolicy Bypass -File tools\make_icon.ps1
Add-Type -AssemblyName System.Drawing
$app = Split-Path $PSScriptRoot
$N = 48; $S = 4
$px = New-Object 'int[,]' $N, $N   # ARGB, 0 = transparent

function C([string]$hex) { [int]([Convert]::ToUInt32('FF' + $hex, 16) - 4294967296) }
$body = C '2F3134'; $bodyL = C '4E5157'; $bodyD = C '1B1C1E'
$lcd = C 'A3B18A'; $ink = C '263020'; $hi = C '3A4630'; $hiInk = C 'B7C59C'; $bez = C '1E2022'
$wheel = C '3B3E43'; $wheelL = C '565A60'; $wheelD = C '25272A'; $gap = C '151617'; $ctr = C '34373B'

# body (rounded by skipping corner pixels)
for ($y = 2; $y -le 45; $y++) { for ($x = 9; $x -le 38; $x++) {
    $corner = (($x -le 10 -or $x -ge 37) -and ($y -le 3 -or $y -ge 44))
    if (-not $corner) { $px[$x, $y] = $body } } }
for ($x = 11; $x -le 36; $x++) { $px[$x, 2] = $bodyL; $px[$x, 45] = $bodyD }
for ($y = 4; $y -le 43; $y++) { $px[9, $y] = $bodyL; $px[38, $y] = $bodyD }
# screen bezel + LCD
for ($y = 5; $y -le 22; $y++) { for ($x = 12; $x -le 35; $x++) { $px[$x, $y] = $bez } }
for ($y = 6; $y -le 21; $y++) { for ($x = 13; $x -le 34; $x++) { $px[$x, $y] = $lcd } }
for ($x = 13; $x -le 34; $x++) { $px[$x, 9] = $ink }                        # title bar line
for ($x = 15; $x -le 27; $x++) { $px[$x, 7] = $ink }                        # title text
foreach ($row in 11, 17) { for ($x = 15; $x -le 30; $x++) { if ($x % 3 -ne 2) { $px[$x, $row] = $ink } } }
for ($y = 13; $y -le 15; $y++) { for ($x = 13; $x -le 34; $x++) { $px[$x, $y] = $hi } }   # highlighted row
for ($x = 15; $x -le 28; $x++) { if ($x % 3 -ne 2) { $px[$x, 14] = $hiInk } }
$px[32, 13] = $hiInk; $px[33, 14] = $hiInk; $px[32, 15] = $hiInk                  # chevron
# wheel
$cx = 23.5; $cy = 33.5
for ($y = 24; $y -le 44; $y++) { for ($x = 13; $x -le 34; $x++) {
    $dx = $x - $cx; $dy = $y - $cy; $d = [Math]::Sqrt($dx * $dx + $dy * $dy)
    if ($d -le 9.6) {
        if ($d -le 3.4) { $px[$x, $y] = $ctr }
        elseif ($d -le 4.6) { $px[$x, $y] = $gap }
        elseif ($d -ge 8.6) { if (($dx + $dy) -lt 0) { $px[$x, $y] = $wheelL } else { $px[$x, $y] = $wheelD } }
        else { $px[$x, $y] = $wheel }
    } } }
$px[23, 26] = $wheelL; $px[24, 26] = $wheelL   # menu tick
$px[31, 33] = $wheelL; $px[31, 34] = $wheelL   # next tick
$px[16, 33] = $wheelL; $px[16, 34] = $wheelL   # prev tick
$px[23, 41] = $wheelL; $px[24, 41] = $wheelL   # play tick

$bmp = New-Object System.Drawing.Bitmap ($N * $S), ($N * $S), ([System.Drawing.Imaging.PixelFormat]::Format32bppArgb)
for ($y = 0; $y -lt $N; $y++) { for ($x = 0; $x -lt $N; $x++) {
    $v = $px[$x, $y]
    $c = [System.Drawing.Color]::FromArgb($v)
    for ($j = 0; $j -lt $S; $j++) { for ($i = 0; $i -lt $S; $i++) { $bmp.SetPixel($x * $S + $i, $y * $S + $j, $c) } } } }
$dir = Join-Path $app 'res\mipmap'
New-Item -ItemType Directory -Force $dir | Out-Null
$bmp.Save((Join-Path $dir 'ic_launcher.png'), [System.Drawing.Imaging.ImageFormat]::Png)
$bmp.Dispose()
"icon written"
