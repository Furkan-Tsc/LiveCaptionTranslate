param(
    [string]$Keystore = $env:KEYSTORE_PATH,
    [string]$StorePass = $(if ($env:KEYSTORE_PASS) { $env:KEYSTORE_PASS } else { 'android' }),
    [string]$KeyAlias = $(if ($env:KEY_ALIAS) { $env:KEY_ALIAS } else { 'livecaptiontr' }),
    [string]$KeyPass = $(if ($env:KEY_PASS) { $env:KEY_PASS } else { 'android' })
)

$ErrorActionPreference = 'Stop'
$env:JAVA_TOOL_OPTIONS = '-Duser.language=en -Duser.country=US'

$Root = $PSScriptRoot

function Find-JdkBin {
    $candidates = @()
    if ($env:JAVA_HOME) { $candidates += (Join-Path $env:JAVA_HOME 'bin') }
    $javacCmd = Get-Command javac -ErrorAction SilentlyContinue
    if ($javacCmd) { $candidates += (Split-Path -Parent $javacCmd.Source) }
    $candidates += Get-ChildItem -Path (Join-Path $env:USERPROFILE '.jdks') -Directory -ErrorAction SilentlyContinue |
        Sort-Object Name -Descending | ForEach-Object { Join-Path $_.FullName 'bin' }
    $candidates += Get-ChildItem -Path 'C:\Program Files\Java', 'C:\Program Files\Microsoft', 'C:\Program Files\Eclipse Adoptium' -Directory -ErrorAction SilentlyContinue |
        Sort-Object Name -Descending | ForEach-Object { Join-Path $_.FullName 'bin' }

    foreach ($bin in $candidates) {
        if ($bin -and (Test-Path (Join-Path $bin 'javac.exe')) -and (Test-Path (Join-Path $bin 'jar.exe')) -and (Test-Path (Join-Path $bin 'keytool.exe'))) {
            return $bin
        }
    }
    throw 'JDK 17+ not found. Set JAVA_HOME or install JDK 17+.'
}

function Find-AndroidSdk {
    $candidates = @(
        $env:ANDROID_HOME,
        $env:ANDROID_SDK_ROOT,
        (Join-Path $env:LOCALAPPDATA 'Android\Sdk')
    )
    foreach ($sdk in $candidates) {
        if ($sdk -and (Test-Path (Join-Path $sdk 'platforms')) -and (Test-Path (Join-Path $sdk 'build-tools'))) {
            return $sdk
        }
    }
    throw 'Android SDK not found. Set ANDROID_HOME or ANDROID_SDK_ROOT.'
}

$JdkBin = Find-JdkBin
$Javac = Join-Path $JdkBin 'javac.exe'
$Jar = Join-Path $JdkBin 'jar.exe'
$Keytool = Join-Path $JdkBin 'keytool.exe'

$AndroidSdk = Find-AndroidSdk

$PlatformDir = Get-ChildItem -Path (Join-Path $AndroidSdk 'platforms') -Directory |
    Where-Object { $_.Name -match '^android-(\d+)$' -and [int]$Matches[1] -ge 33 -and (Test-Path (Join-Path $_.FullName 'android.jar')) } |
    Sort-Object { [int]($_.Name -replace '^android-', '') } -Descending |
    Select-Object -First 1
if (-not $PlatformDir) {
    throw 'Android SDK platform API 33+ (android.jar) not found.'
}
$AndroidJar = Join-Path $PlatformDir.FullName 'android.jar'

$BuildToolsDir = Get-ChildItem -Path (Join-Path $AndroidSdk 'build-tools') -Directory |
    Where-Object { (Test-Path (Join-Path $_.FullName 'aapt2.exe')) -and (Test-Path (Join-Path $_.FullName 'd8.bat')) } |
    Sort-Object { [version]($_.Name -replace '[^\d.].*$', '') } -Descending |
    Select-Object -First 1
if (-not $BuildToolsDir) {
    throw 'Android SDK build-tools with aapt2 and d8 not found.'
}
$BuildTools = $BuildToolsDir.FullName
$Aapt2 = Join-Path $BuildTools 'aapt2.exe'
$D8 = Join-Path $BuildTools 'd8.bat'
$ZipAlign = Join-Path $BuildTools 'zipalign.exe'
$ApkSigner = Join-Path $BuildTools 'apksigner.bat'

Write-Host "Using JDK: $JdkBin"
Write-Host "Using Platform: $($PlatformDir.Name)"
Write-Host "Using Build-Tools: $($BuildToolsDir.Name)"

$BuildDir = Join-Path $Root 'build'
$StubsOut = Join-Path $BuildDir 'stubs'
$GenOut = Join-Path $BuildDir 'gen'
$ClassesOut = Join-Path $BuildDir 'classes'
$DexOut = Join-Path $BuildDir 'dex'

if (Test-Path $BuildDir) {
    Remove-Item -Recurse -Force $BuildDir
}
New-Item -ItemType Directory -Force -Path $StubsOut, $GenOut, $ClassesOut, $DexOut | Out-Null

if (-not $Keystore) {
    $Keystore = Join-Path $BuildDir 'debug.keystore'
}
if (-not (Test-Path $Keystore)) {
    Write-Host "Generating signing keystore at $Keystore..."
    $p = Start-Process -FilePath $Keytool -ArgumentList @(
        '-genkeypair', '-v',
        '-keystore', $Keystore,
        '-storepass', $StorePass,
        '-alias', $KeyAlias,
        '-keypass', $KeyPass,
        '-keyalg', 'RSA', '-keysize', '2048', '-validity', '10000',
        '-dname', 'CN=LiveCaptionTranslate,O=OpenSource,C=US'
    ) -NoNewWindow -Wait -PassThru
    if ($p.ExitCode -ne 0) { throw "keytool failed with exit code $($p.ExitCode)" }
}

Write-Host '1. Compiling Xposed stubs...'
$StubFiles = Get-ChildItem -Recurse (Join-Path $Root 'xposed-stubs') -Filter '*.java' | Select-Object -ExpandProperty FullName
& $Javac -source 17 -target 17 -encoding UTF-8 -classpath $AndroidJar -d $StubsOut $StubFiles
if ($LASTEXITCODE -ne 0) { throw 'javac stubs failed' }
$StubsJar = Join-Path $BuildDir 'xposed_stubs.jar'
& $Jar cf $StubsJar -C $StubsOut .
if ($LASTEXITCODE -ne 0) { throw 'jar stubs failed' }

Write-Host '2. Compiling resources...'
$ResZip = Join-Path $BuildDir 'res.zip'
& $Aapt2 compile --dir (Join-Path $Root 'res') -o $ResZip
if ($LASTEXITCODE -ne 0) { throw 'aapt2 compile failed' }

Write-Host '3. Linking base APK...'
$UnsignedBase = Join-Path $BuildDir 'unsigned_base.apk'
& $Aapt2 link -I $AndroidJar `
    --manifest (Join-Path $Root 'AndroidManifest.xml') `
    -A (Join-Path $Root 'assets') `
    --java $GenOut `
    -o $UnsignedBase `
    $ResZip
if ($LASTEXITCODE -ne 0) { throw 'aapt2 link failed' }

Write-Host '4. Compiling app Java sources...'
$SrcFiles = @()
$SrcFiles += Get-ChildItem -Recurse (Join-Path $Root 'src') -Filter '*.java' | Select-Object -ExpandProperty FullName
$SrcFiles += Get-ChildItem -Recurse $GenOut -Filter '*.java' | Select-Object -ExpandProperty FullName
& $Javac -source 17 -target 17 -encoding UTF-8 -classpath "$AndroidJar;$StubsJar" -d $ClassesOut $SrcFiles
if ($LASTEXITCODE -ne 0) { throw 'javac app failed' }

Write-Host '5. Running d8...'
$ClassFiles = Get-ChildItem -Recurse $ClassesOut -Filter '*.class' | Select-Object -ExpandProperty FullName
& $D8 --min-api 33 --lib $AndroidJar --output $DexOut $ClassFiles
if ($LASTEXITCODE -ne 0) { throw 'd8 failed' }

Write-Host '6. Packaging classes.dex into APK...'
$UnsignedApk = Join-Path $BuildDir 'unsigned.apk'
Copy-Item -Force $UnsignedBase $UnsignedApk
Add-Type -AssemblyName System.IO.Compression
Add-Type -AssemblyName System.IO.Compression.FileSystem
$zip = [System.IO.Compression.ZipFile]::Open($UnsignedApk, [System.IO.Compression.ZipArchiveMode]::Update)
try {
    $existing = $zip.GetEntry('classes.dex')
    if ($existing) { $existing.Delete() }
    [System.IO.Compression.ZipFileExtensions]::CreateEntryFromFile(
        $zip,
        (Join-Path $DexOut 'classes.dex'),
        'classes.dex',
        [System.IO.Compression.CompressionLevel]::Optimal) | Out-Null
} finally {
    $zip.Dispose()
}

Write-Host '7. Aligning APK...'
$AlignedApk = Join-Path $BuildDir 'aligned.apk'
& $ZipAlign -f -p 4 $UnsignedApk $AlignedApk
if ($LASTEXITCODE -ne 0) { throw 'zipalign failed' }

Write-Host '8. Signing APK...'
$OutApk = Join-Path $BuildDir 'LiveCaptionTranslate.apk'
& $ApkSigner sign `
    --ks $Keystore `
    --ks-pass "pass:$StorePass" `
    --ks-key-alias $KeyAlias `
    --key-pass "pass:$KeyPass" `
    --out $OutApk `
    $AlignedApk
if ($LASTEXITCODE -ne 0) { throw 'apksigner sign failed' }

& $ApkSigner verify --print-certs $OutApk
if ($LASTEXITCODE -ne 0) { throw 'apksigner verify failed' }

Write-Host "SUCCESS: Built $OutApk"
