# Lightweight Gradle-free build script for Litegram APK
$ErrorActionPreference = "Stop"

$AppDir = $PSScriptRoot
$SdkRoot = if ($env:ANDROID_HOME) { $env:ANDROID_HOME } else { "C:\android" }
$PlatformJar = "$SdkRoot\platforms\android-34\android.jar"
$BuildTools = "$SdkRoot\build-tools\34.0.0"
$Aapt2 = "$BuildTools\aapt2.exe"
$R8Jar = "$BuildTools\lib\d8.jar"
$Zipalign = "$BuildTools\zipalign.exe"
$ApkSigner = "$BuildTools\apksigner.bat"

$JavacCmd = Get-Command javac -ErrorAction SilentlyContinue
if (-not $JavacCmd) { Write-Error "javac not found in PATH." }
$JdkBin = Split-Path $JavacCmd.Source -Parent
$JarTool = Join-Path $JdkBin "jar.exe"

$BuildDir = "$AppDir\build"
$BinDir = "$AppDir\bin"
if (Test-Path $BuildDir) { Remove-Item $BuildDir -Recurse -Force }
New-Item -ItemType Directory -Path "$BuildDir\gen", "$BuildDir\classes", "$BuildDir\dex", $BinDir -Force | Out-Null

Write-Host "[1/5] Compiling resources..."
& $Aapt2 compile --dir "$AppDir\app\src\main\res" -o "$BuildDir\compiled_res.zip"
if ($LASTEXITCODE -ne 0) { Write-Error "aapt2 compile failed" }

& $Aapt2 link -o "$BuildDir\app-base.apk" `
    -I $PlatformJar `
    --manifest "$AppDir\app\src\main\AndroidManifest.xml" `
    --java "$BuildDir\gen" `
    "$BuildDir\compiled_res.zip" `
    --auto-add-overlay
if ($LASTEXITCODE -ne 0) { Write-Error "aapt2 link failed" }

Write-Host "[2/5] Compiling Java sources..."
$JavaFiles = @(
    Get-ChildItem "$AppDir\app\src\main\java\com\litegram\app\*.java" -ErrorAction Stop | Select-Object -ExpandProperty FullName
    Get-ChildItem "$BuildDir\gen\com\litegram\app\R.java" -ErrorAction SilentlyContinue | Select-Object -ExpandProperty FullName
)
& javac -g:none -encoding UTF-8 -cp "$PlatformJar;$BuildDir\gen" -d "$BuildDir\classes" @JavaFiles
if ($LASTEXITCODE -ne 0) { Write-Error "javac failed" }

Write-Host "[3/5] Shrinking and converting to DEX (R8)..."
$ClassFiles = Get-ChildItem "$BuildDir\classes\com\litegram\app\*.class" | Select-Object -ExpandProperty FullName
& java -cp $R8Jar com.android.tools.r8.R8 --release --min-api 23 --lib $PlatformJar --pg-conf "$AppDir\proguard-rules.pro" --output "$BuildDir\dex" @ClassFiles
if ($LASTEXITCODE -ne 0) { Write-Error "R8 failed" }

Write-Host "[4/5] Packaging and aligning APK..."
Copy-Item "$BuildDir\app-base.apk" "$BuildDir\app-unsigned.apk"
Push-Location "$BuildDir\dex"
& $JarTool -uf "$BuildDir\app-unsigned.apk" classes.dex
Pop-Location
if ($LASTEXITCODE -ne 0) { Write-Error "jar packaging failed" }

& $Zipalign -p -f 4 "$BuildDir\app-unsigned.apk" "$BuildDir\app-aligned.apk"
if ($LASTEXITCODE -ne 0) { Write-Error "zipalign failed" }

Write-Host "[5/5] Signing APK..."
if ($env:LITEGRAM_KEYSTORE -and $env:LITEGRAM_KEYSTORE_PASS) {
    $Keystore = $env:LITEGRAM_KEYSTORE
    $KsPass = "env:LITEGRAM_KEYSTORE_PASS"
    $OutputApk = "$BinDir\Litegram-release.apk"
    $SignArgs = @("sign", "--ks", $Keystore, "--ks-pass", $KsPass, "--out", $OutputApk)
    if ($env:LITEGRAM_KEY_ALIAS) { $SignArgs += @("--ks-key-alias", $env:LITEGRAM_KEY_ALIAS) }
    $SignArgs += "$BuildDir\app-aligned.apk"
    & $ApkSigner @SignArgs
} else {
    $DebugKs = "$env:USERPROFILE\.android\debug.keystore"
    if (-not (Test-Path $DebugKs)) {
        New-Item -ItemType Directory -Path (Split-Path $DebugKs -Parent) -Force | Out-Null
        & keytool -genkeypair -v -keystore $DebugKs -storepass android -alias androiddebugkey -keypass android -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=Android Debug,O=Android,C=US" | Out-Null
    }
    $OutputApk = "$BinDir\Litegram.apk"
    & $ApkSigner sign --ks $DebugKs --ks-key-alias androiddebugkey --ks-pass pass:android --key-pass pass:android --out $OutputApk "$BuildDir\app-aligned.apk"
}
if ($LASTEXITCODE -ne 0) { Write-Error "apksigner failed" }

& $ApkSigner verify --verbose $OutputApk
if ($LASTEXITCODE -ne 0) { Write-Error "apksigner verify failed" }

$SizeKb = (Get-Item $OutputApk).Length / 1KB
Write-Host ("SUCCESS: {0} ({1:N1} KB)" -f $OutputApk, $SizeKb) -ForegroundColor Green
