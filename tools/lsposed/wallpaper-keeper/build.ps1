param(
    [string]$AndroidSdk = 'C:\Users\adaredu\work\patch-maintenance-toolchain-20261221\android-sdk-mini',
    [string]$Jdk = 'C:\Users\adaredu\work\patch-maintenance-toolchain-20261221\jdk17\jdk-17.0.21.1+2',
    [string]$Output = "$env:TEMP\NemotronWallpaperKeeper-build"
)
$ErrorActionPreference = 'Stop'
$root = $PSScriptRoot
$androidJar = Join-Path $AndroidSdk 'platforms\android-36\android.jar'
$buildTools = Join-Path $AndroidSdk 'build-tools\36.0.0'
$apiJar = Join-Path $root '..\gemini-live-direct\libs\api-82.jar'
$keystore = Join-Path $root '..\gemini-live-direct\keystore\debug.keystore'
$classes = Join-Path $Output 'classes'
$dexDir = Join-Path $Output 'dex'
$env:JAVA_HOME = $Jdk
$env:PATH = (Join-Path $Jdk 'bin') + [IO.Path]::PathSeparator + $env:PATH
foreach ($required in @($androidJar,$apiJar,$keystore,(Join-Path $Jdk 'bin\javac.exe'),(Join-Path $buildTools 'aapt2.exe'))) {
    if (-not (Test-Path -LiteralPath $required -PathType Leaf)) { throw "Missing build input: $required" }
}
New-Item -ItemType Directory -Force -Path $classes,$dexDir | Out-Null
Get-ChildItem -LiteralPath $classes -File -ErrorAction SilentlyContinue | Remove-Item -Force
Get-ChildItem -LiteralPath $dexDir -File -ErrorAction SilentlyContinue | Remove-Item -Force
$sources = Get-ChildItem -LiteralPath (Join-Path $root 'src') -Recurse -Filter '*.java' | ForEach-Object FullName
& (Join-Path $Jdk 'bin\javac.exe') -source 8 -target 8 -encoding UTF-8 -classpath "$androidJar;$apiJar" -d $classes $sources
if ($LASTEXITCODE -ne 0) { throw 'javac failed' }
& (Join-Path $Jdk 'bin\jar.exe') cf (Join-Path $Output 'classes.jar') -C $classes .
if ($LASTEXITCODE -ne 0) { throw 'jar failed' }
& (Join-Path $buildTools 'd8.bat') --lib $androidJar --lib $apiJar --min-api 26 --output $dexDir (Join-Path $Output 'classes.jar')
if ($LASTEXITCODE -ne 0) { throw 'd8 failed' }
& (Join-Path $buildTools 'aapt2.exe') compile --dir (Join-Path $root 'res') -o (Join-Path $Output 'res.zip')
if ($LASTEXITCODE -ne 0) { throw 'aapt2 compile failed' }
$baseApk = Join-Path $Output 'base.apk'
& (Join-Path $buildTools 'aapt2.exe') link -o $baseApk -I $androidJar --manifest (Join-Path $root 'AndroidManifest.xml') -A (Join-Path $root 'assets') --min-sdk-version 26 --target-sdk-version 36 (Join-Path $Output 'res.zip')
if ($LASTEXITCODE -ne 0) { throw 'aapt2 link failed' }
Add-Type -AssemblyName System.IO.Compression
Add-Type -AssemblyName System.IO.Compression.FileSystem
$archive = [IO.Compression.ZipFile]::Open($baseApk,[IO.Compression.ZipArchiveMode]::Update)
try { [IO.Compression.ZipFileExtensions]::CreateEntryFromFile($archive,(Join-Path $dexDir 'classes.dex'),'classes.dex',[IO.Compression.CompressionLevel]::Optimal) | Out-Null } finally { $archive.Dispose() }
$aligned = Join-Path $Output 'aligned.apk'
$apk = Join-Path $Output 'NemotronWallpaperKeeper.apk'
& (Join-Path $buildTools 'zipalign.exe') -f 4 $baseApk $aligned
if ($LASTEXITCODE -ne 0) { throw 'zipalign failed' }
& (Join-Path $buildTools 'apksigner.bat') sign --ks $keystore --ks-pass pass:android --key-pass pass:android --ks-key-alias androiddebugkey --out $apk $aligned
if ($LASTEXITCODE -ne 0) { throw 'apksigner failed' }
Get-FileHash -Algorithm SHA256 -LiteralPath $apk
