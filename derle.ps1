# Uygulamayı derler. -Kur verilirse USB ile bağlı telefona da yükler.
param([switch]$Kur)

$env:JAVA_HOME = "C:\Android\jdk-17.0.21.1+2"
$env:ANDROID_HOME = "C:\Android\sdk"
$env:ANDROID_USER_HOME = "C:\Android\android-home"
$env:GRADLE_USER_HOME = "C:\Android\gradle-home"

$gorev = if ($Kur) { "installDebug" } else { "assembleDebug" }
& "C:\Android\gradle-8.11.1\bin\gradle.bat" -p $PSScriptRoot $gorev --console=plain -q --no-daemon
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }

$apk = Join-Path $PSScriptRoot "app\build\outputs\apk\debug\app-debug.apk"
"APK: $apk ({0:N2} MB)" -f ((Get-Item $apk).Length / 1MB)
