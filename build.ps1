# PowerShell 7.3+ with JDK 17 on PATH. Supply an external keystore only when releasing.
param(
    [string]$BuildTools = "$env:ANDROID_HOME/build-tools/35.0.0",
    [string]$AndroidJar = "$env:ANDROID_HOME/platforms/android-35/android.jar",
    [string]$Keystore
)
$ErrorActionPreference = 'Stop'
$PSNativeCommandUseErrorActionPreference = $true
Push-Location $PSScriptRoot
try {
    $BuildTools = (Resolve-Path $BuildTools).Path
    $AndroidJar = (Resolve-Path $AndroidJar).Path
    $version = ([xml](Get-Content AndroidManifest.xml -Raw)).manifest.versionName
    $dir = "out/build-$([guid]::NewGuid().ToString('N'))"
    New-Item -ItemType Directory -Path "$dir/classes","$dir/dex" | Out-Null
    & "$BuildTools/aapt2" link -o "$dir/base.apk" -I $AndroidJar --manifest AndroidManifest.xml
    javac -encoding UTF-8 -source 8 -target 8 -bootclasspath "$AndroidJar$([IO.Path]::PathSeparator)$BuildTools/core-lambda-stubs.jar" -d "$dir/classes" (Get-ChildItem src/*.java).FullName
    jar cf "$dir/app.jar" -C "$dir/classes" .
    & "$BuildTools/d8" --min-api 26 --lib $AndroidJar --output "$dir/dex" "$dir/app.jar"
    jar uf "$dir/base.apk" -C "$dir/dex" classes.dex
    & "$BuildTools/zipalign" -f -p 4 "$dir/base.apk" "$dir/unsigned.apk"

    if ($Keystore) {
        if (!$env:CR_PASS) { throw 'Supply the signing password through CR_PASS' }
        $apk = "out/CouchRelay-$version.apk"
    } else {
        $Keystore = 'out/debug.jks'
        $env:CR_PASS = 'android'
        if (!(Test-Path $Keystore)) {
            keytool -genkeypair -alias debug -keystore $Keystore -keyalg RSA -keysize 2048 -validity 3650 -dname 'CN=Android Debug' -storepass:env CR_PASS -keypass:env CR_PASS
        }
        $apk = "out/CouchRelay-$version-debug.apk"
    }
    java -jar "$BuildTools/lib/apksigner.jar" sign --ks $Keystore --ks-pass env:CR_PASS --out $apk "$dir/unsigned.apk"
    java -jar "$BuildTools/lib/apksigner.jar" verify --verbose $apk
    Get-FileHash $apk
} finally {
    Remove-Item Env:CR_PASS -ErrorAction SilentlyContinue
    Pop-Location
}
