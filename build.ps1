# Manual APK build on Windows (no Gradle needed):
# aapt2 compile+link -> javac -> d8 -> zipalign -> apksigner
# Prerequisites: JDK 17 and Android SDK (platforms;android-34, build-tools;34.0.0)
# Set JAVA_HOME and ANDROID_HOME, or let the script search common locations.
$ErrorActionPreference = "Stop"
Set-Location $PSScriptRoot

function Find-JavaHome {
    if ($env:JAVA_HOME -and (Test-Path "$env:JAVA_HOME\bin\javac.exe")) { return $env:JAVA_HOME }
    $candidates = @(
        "$env:ProgramFiles\Android\Android Studio\jbr",
        "$env:ProgramFiles\Java\jdk-17",
        "$env:ProgramFiles\Microsoft\jdk-17*",
        "$env:ProgramFiles\Eclipse Adoptium\jdk-17*"
    )
    foreach ($c in $candidates) {
        $hit = Get-ChildItem $c -Directory -ErrorAction SilentlyContinue | Select-Object -First 1
        if ($hit -and (Test-Path "$($hit.FullName)\bin\javac.exe")) { return $hit.FullName }
        if (Test-Path "$c\bin\javac.exe") { return $c }
    }
    throw "JDK 17 not found. Install it and set JAVA_HOME."
}

function Find-Sdk {
    foreach ($v in @($env:ANDROID_HOME, $env:ANDROID_SDK_ROOT, "$env:LOCALAPPDATA\Android\Sdk")) {
        if ($v -and (Test-Path "$v\build-tools")) { return $v }
    }
    throw "Android SDK not found. Install it (Android Studio or command-line tools) and set ANDROID_HOME."
}

$JavaHome = Find-JavaHome
$Sdk = Find-Sdk
$BT = Join-Path $Sdk "build-tools\34.0.0"
$AndroidJar = Join-Path $Sdk "platforms\android-34\android.jar"
if (-not (Test-Path $BT)) { throw "build-tools 34.0.0 not installed. Run: sdkmanager `"build-tools;34.0.0`" `"platforms;android-34`"" }
if (-not (Test-Path $AndroidJar)) { throw "platform android-34 not installed. Run: sdkmanager `"platforms;android-34`"" }

$env:JAVA_HOME = $JavaHome
$env:Path = "$JavaHome\bin;$env:Path"

if (Test-Path build) { Remove-Item -Recurse -Force build }
New-Item -ItemType Directory -Force build\res, build\gen, build\classes, build\dex | Out-Null

Write-Host "== aapt2 compile =="
& "$BT\aapt2.exe" compile --dir app\src\main\res -o build\res.zip
if ($LASTEXITCODE) { throw "aapt2 compile failed" }

Write-Host "== aapt2 link =="
& "$BT\aapt2.exe" link -o build\app-unsigned.apk -I $AndroidJar `
    --manifest app\src\main\AndroidManifest.xml `
    --java build\gen `
    --min-sdk-version 30 --target-sdk-version 34 `
    --version-code 1 --version-name 1.0 `
    build\res.zip
if ($LASTEXITCODE) { throw "aapt2 link failed" }

Write-Host "== javac =="
$sources = Get-ChildItem -Recurse app\src\main\java, build\gen -Filter *.java | ForEach-Object { $_.FullName }
& "$JavaHome\bin\javac.exe" -encoding UTF-8 --release 11 -cp $AndroidJar -d build\classes $sources
if ($LASTEXITCODE) { throw "javac failed" }

Write-Host "== d8 =="
$classes = Get-ChildItem -Recurse build\classes -Filter *.class | ForEach-Object { $_.FullName }
& "$BT\d8.bat" --lib $AndroidJar --min-api 30 --output build\dex $classes
if ($LASTEXITCODE) { throw "d8 failed" }

Write-Host "== package =="
# Add classes.dex to the APK (an APK is a zip)
Add-Type -AssemblyName System.IO.Compression.FileSystem
$zip = [System.IO.Compression.ZipFile]::Open((Resolve-Path build\app-unsigned.apk), "Update")
try {
    [System.IO.Compression.ZipFileExtensions]::CreateEntryFromFile($zip, (Resolve-Path build\dex\classes.dex), "classes.dex") | Out-Null
} finally { $zip.Dispose() }

& "$BT\zipalign.exe" -f 4 build\app-unsigned.apk build\app-aligned.apk
if ($LASTEXITCODE) { throw "zipalign failed" }

Write-Host "== sign =="
if (-not (Test-Path debug.keystore)) {
    Write-Host "No debug.keystore found - generating a new one."
    Write-Host "WARNING: keep a private backup. Updates must be signed with the same key."
    & "$JavaHome\bin\keytool.exe" -genkeypair -keystore debug.keystore -storepass android `
        -keypass android -alias androiddebugkey -keyalg RSA -keysize 2048 -validity 10000 `
        -dname "CN=Android Debug,O=Android,C=US"
    if ($LASTEXITCODE) { throw "keytool failed" }
}
& "$BT\apksigner.bat" sign --ks debug.keystore --ks-pass pass:android --key-pass pass:android `
    --ks-key-alias androiddebugkey --out password-vault.apk build\app-aligned.apk
if ($LASTEXITCODE) { throw "apksigner sign failed" }

& "$BT\apksigner.bat" verify --verbose password-vault.apk
Get-Item password-vault.apk | Select-Object Name, Length
Write-Host "BUILD OK"
