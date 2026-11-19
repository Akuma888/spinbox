# Builds Spinbox for Android (no Android Studio) and installs it over ADB.
#   powershell -ExecutionPolicy Bypass -File tools\build_app.ps1 [-NoInstall] [-Device ip:port,...]
# Source: this folder (manifest, src, res). Output: build\Spinbox.apk (also copied to Downloads).
# Toolchain: the folder that holds tools-android\ (jdk-17*, build-tools 34.0.0, android-34) and platform-tools\,
# by default the folder this app sits in; set $env:PS_TOOLCHAIN to use another.
# Signing: clickwheel\signing.local.ps1 if present, else the shared ..\signing.local.ps1
# (not in git; sets $KeystorePath and $KeystorePass).
param([switch]$NoInstall, [string[]]$Device = @())
$ErrorActionPreference = 'Stop'
$app = Split-Path $PSScriptRoot
$base = if ($env:PS_TOOLCHAIN) { $env:PS_TOOLCHAIN } else { Split-Path $app }
$signing = Join-Path $app 'signing.local.ps1'
if (-not (Test-Path $signing)) { $signing = Join-Path $base 'signing.local.ps1' }
if (-not (Test-Path $signing)) { throw ('Missing signing.local.ps1 (it sets $KeystorePath and $KeystorePass)') }
. $signing
$out = Join-Path $app 'build'
$jdk = (Get-ChildItem (Join-Path $base 'tools-android') -Directory | Where-Object { $_.Name -like 'jdk-17*' } | Select-Object -First 1).FullName
$bt = Join-Path $base 'tools-android\sdk\build-tools\34.0.0'
$androidJar = Join-Path $base 'tools-android\sdk\platforms\android-34\android.jar'
$adb = Join-Path $base 'platform-tools\adb.exe'
$env:JAVA_HOME = $jdk
$env:PATH = "$jdk\bin;$env:PATH"

function Run([string]$exe, [string[]]$argList) {
    & $exe $argList
    if ($LASTEXITCODE -ne 0) { throw "$([IO.Path]::GetFileName($exe)) failed ($LASTEXITCODE)" }
}

if (Test-Path $out) { Remove-Item $out -Recurse -Force -Confirm:$false }
New-Item -ItemType Directory -Force "$out\classes" | Out-Null

Run "$bt\aapt2.exe" @('compile', '--dir', "$app\res", '-o', "$out\res.zip")
$link = @('link', '-o', "$out\base.apk", '-I', $androidJar, '--manifest', "$app\AndroidManifest.xml",
    '--min-sdk-version', '26', '--target-sdk-version', '34', '-0', 'png')
if (Test-Path "$app\assets") { $link += @('-A', "$app\assets") }
Run "$bt\aapt2.exe" ($link + @("$out\res.zip"))
$sources = @(Get-ChildItem "$app\src" -Recurse -Filter *.java | ForEach-Object { $_.FullName })
Run "$jdk\bin\javac.exe" (# --release 8 takes java.* from the JDK (android.jar's stubs lack LambdaMetafactory.metafactory, needed by lambdas)
@('--release', '8', '-cp', $androidJar, '-nowarn', '-encoding', 'UTF-8', '-d', "$out\classes") + $sources)
# One jar instead of hundreds of .class paths (keeps the d8 command line under Windows' length limit)
Run "$jdk\bin\jar.exe" @('cf', "$out\classes.jar", '-C', "$out\classes", '.')
Run "$bt\d8.bat" @('--lib', $androidJar, '--min-api', '26', '--output', $out, "$out\classes.jar")

Add-Type -AssemblyName System.IO.Compression, System.IO.Compression.FileSystem
$zip = [System.IO.Compression.ZipFile]::Open("$out\base.apk", 'Update')
[System.IO.Compression.ZipFileExtensions]::CreateEntryFromFile($zip, "$out\classes.dex", 'classes.dex') | Out-Null
$zip.Dispose()
Run "$bt\zipalign.exe" @('-p', '-f', '4', "$out\base.apk", "$out\aligned.apk")
$apk = Join-Path $out 'Spinbox.apk'
Run "$bt\apksigner.bat" @('sign', '--ks', $KeystorePath, '--ks-pass', "pass:$KeystorePass", '--key-pass', "pass:$KeystorePass", '--out', $apk, "$out\aligned.apk")
Run "$bt\apksigner.bat" @('verify', $apk)
Copy-Item $apk (Join-Path $env:USERPROFILE 'Downloads\Spinbox.apk') -Force
"built {0} ({1:N1} MB)" -f $apk, ((Get-Item $apk).Length / 1MB)

if (-not $NoInstall) {
    $ErrorActionPreference = 'Continue'
    foreach ($d in ($Device -join ',' -split '[,\s]+' | Where-Object { $_ })) {
        & $adb connect $d | Out-Null
        "== $d"; & $adb -s $d install -r $apk
    }
}
