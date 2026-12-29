# Pairs the phone (default) or tablet (-Tablet) for wireless debugging. You type the port and the 6-digit
# code shown on the device (Developer options > Wireless debugging > Pair device with pairing code);
# adb asks for the code itself.
param([switch]$Tablet)
$adb = "C:\Users\brand\Claude Apps\platform-tools\adb.exe"
if ($Tablet) { $name = "tablet"; $ip = "192.168.1.237"; $serial = "R52M90FRNHD" }
else { $name = "phone"; $ip = "192.168.1.61"; $serial = "R5CY114M9XF" }
Write-Host "On the ${name}: Wireless debugging > Pair device with pairing code. Keep that window open."
$port = Read-Host "Pairing port shown on the $name (the number after ${ip}:)"
& $adb pair "${ip}:$port"
Write-Host "Waiting for the $name to connect..."
for ($i = 0; $i -lt 10; $i++) {
    if ((& $adb devices) -match "$serial\S*\s+device") { Write-Host "Connected: $name"; break }
    Start-Sleep 2
}
& $adb devices
