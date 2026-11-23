# Pairs a phone for wireless debugging. You type the port and the 6-digit code shown on the phone
# (Developer options > Wireless debugging > Pair device with pairing code); adb asks for the code itself.
param([string]$Ip = "192.168.1.61")
$adb = "C:\Users\brand\Claude Apps\platform-tools\adb.exe"
Write-Host "On the phone: Wireless debugging > Pair device with pairing code."
$port = Read-Host "Pairing port shown on the phone (the number after $Ip`:)"
& $adb pair "$($Ip):$port"
Write-Host "Waiting for the phone to connect..."
for ($i = 0; $i -lt 10; $i++) {
    $d = & $adb devices
    if ($d -match "R5CY114M9XF.*device") { Write-Host "Phone connected."; break }
    Start-Sleep 2
}
& $adb devices
