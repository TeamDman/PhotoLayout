param(
    [string]$SdkRoot = '',
    [string]$JavaBin = (Split-Path (Get-Command javac -ErrorAction Stop).Source),
    [string]$OutputDirectory = (Join-Path $PSScriptRoot 'build'),
    [string]$Keystore = '',
    [string]$KeyAlias = 'androiddebugkey',
    [string]$KeystorePassword = $env:PHOTOLAYOUT_KEYSTORE_PASSWORD
)
$ErrorActionPreference = 'Stop'

if ([string]::IsNullOrWhiteSpace($SdkRoot)) {
    foreach ($candidate in @(
        $env:ANDROID_SDK_ROOT,
        $env:ANDROID_HOME,
        $(if ($env:LOCALAPPDATA) { Join-Path $env:LOCALAPPDATA 'Android\Sdk' })
    )) {
        if (![string]::IsNullOrWhiteSpace($candidate) -and (Test-Path -LiteralPath $candidate)) {
            $SdkRoot = $candidate
            break
        }
    }
}
if ([string]::IsNullOrWhiteSpace($SdkRoot)) {
    throw 'Android SDK not found. Pass -SdkRoot or set ANDROID_SDK_ROOT / ANDROID_HOME.'
}

$sdk = (Resolve-Path -LiteralPath $SdkRoot).Path
$platform = Get-ChildItem -LiteralPath (Join-Path $sdk 'platforms') -Directory |
    Where-Object { $_.Name -match '^android-(35|36)$' } |
    Sort-Object Name -Descending |
    Select-Object -First 1
$tools = Get-ChildItem -LiteralPath (Join-Path $sdk 'build-tools') -Directory |
    Where-Object { Test-Path -LiteralPath (Join-Path $_.FullName 'lib/d8.jar') } |
    Sort-Object { [version]($_.Name -replace '-.*', '') } -Descending |
    Select-Object -First 1

if (!$platform -or !$tools) {
    throw "Android SDK platform 35/36 and build-tools with d8.jar are required under $sdk."
}

$androidJar = Join-Path $platform.FullName 'android.jar'
$aapt2 = Join-Path $tools.FullName 'aapt2.exe'
$d8Jar = Join-Path $tools.FullName 'lib/d8.jar'
$zipalign = Join-Path $tools.FullName 'zipalign.exe'
$apksignerJar = Join-Path $tools.FullName 'lib/apksigner.jar'

$javac = Join-Path $JavaBin 'javac.exe'
$jar = Join-Path $JavaBin 'jar.exe'
$java = Join-Path $JavaBin 'java.exe'
$keytool = Join-Path $JavaBin 'keytool.exe'

$manifestPath = Join-Path $PSScriptRoot 'AndroidManifest.xml'
$resDir = Join-Path $PSScriptRoot 'res'
$srcDir = Join-Path $PSScriptRoot 'src'

[xml]$manifest = [IO.File]::ReadAllText($manifestPath)
$ns = 'http://schemas.android.com/apk/res/android'
$minSdk = $manifest.manifest.'uses-sdk'.GetAttribute('minSdkVersion', $ns)
$targetSdk = $manifest.manifest.'uses-sdk'.GetAttribute('targetSdkVersion', $ns)

$out = $ExecutionContext.SessionState.Path.GetUnresolvedProviderPathFromPSPath($OutputDirectory)
New-Item -ItemType Directory -Path $out -Force | Out-Null

$usingLocalDebugKeystore = [string]::IsNullOrWhiteSpace($Keystore)
if ($usingLocalDebugKeystore) {
    $Keystore = Join-Path $out 'debug.p12'
    if ([string]::IsNullOrWhiteSpace($KeystorePassword)) {
        $KeystorePassword = 'android'
    }
} elseif ([string]::IsNullOrWhiteSpace($KeystorePassword)) {
    throw 'Pass -KeystorePassword or set PHOTOLAYOUT_KEYSTORE_PASSWORD when supplying a custom -Keystore.'
}

if ($usingLocalDebugKeystore -and !(Test-Path -LiteralPath $Keystore)) {
    & $keytool -genkeypair `
        -keystore $Keystore `
        -storetype PKCS12 `
        -storepass $KeystorePassword `
        -alias $KeyAlias `
        -keypass $KeystorePassword `
        -keyalg RSA `
        -keysize 2048 `
        -validity 9125 `
        -dname 'CN=Android Debug, O=Android, C=US'
    if ($LASTEXITCODE) { throw 'Failed to generate local debug signing keystore.' }
}

$work = Join-Path $out ('run-' + [Guid]::NewGuid().ToString('N'))
$genDir = Join-Path $work 'gen'
$classesDir = Join-Path $work 'classes'
$dexDir = Join-Path $work 'dex'

function Run-Tool([string]$Executable, [string[]]$Arguments) {
    & $Executable @Arguments
    if ($LASTEXITCODE) {
        throw "Build tool failed ($LASTEXITCODE): $([IO.Path]::GetFileName($Executable))"
    }
}

try {
    New-Item -ItemType Directory -Path $genDir, $classesDir, $dexDir -Force | Out-Null

    # 1. Compile Android resources
    $compiledResZip = Join-Path $work 'compiled-res.zip'
    Run-Tool $aapt2 @('compile', '--dir', $resDir, '-o', $compiledResZip)

    # 2. Link resources + AndroidManifest.xml and generate R.java
    $unsignedApk = Join-Path $work 'unsigned.apk'
    Run-Tool $aapt2 @(
        'link',
        '-I', $androidJar,
        '--manifest', $manifestPath,
        '--java', $genDir,
        '--min-sdk-version', $minSdk,
        '--target-sdk-version', $targetSdk,
        '-o', $unsignedApk,
        $compiledResZip
    )

    # 3. Compile Java sources + generated R.java
    $javaSources = @(
        Get-ChildItem -LiteralPath $srcDir -Recurse -Filter '*.java' | Select-Object -ExpandProperty FullName
    ) + @(
        Get-ChildItem -LiteralPath $genDir -Recurse -Filter '*.java' | Select-Object -ExpandProperty FullName
    )
    Run-Tool $javac (@(
        '-encoding', 'UTF-8',
        '-source', '11',
        '-target', '11',
        '-Xlint:deprecation',
        '-Xlint:unchecked',
        '-classpath', $androidJar,
        '-d', $classesDir
    ) + $javaSources)

    # 4. Pack bytecode and convert to DEX with D8
    $classesJar = Join-Path $work 'classes.jar'
    Run-Tool $jar @('--create', '--file', $classesJar, '-C', $classesDir, '.')
    Run-Tool $java @(
        '-Xmx512m',
        '-cp', $d8Jar,
        'com.android.tools.r8.D8',
        '--release',
        '--min-api', $minSdk,
        '--lib', $androidJar,
        '--output', $dexDir,
        $classesJar
    )

    # 5. Insert classes*.dex into the APK
    Add-Type -AssemblyName System.IO.Compression.FileSystem
    $dexFiles = @(Get-ChildItem -LiteralPath $dexDir -Filter 'classes*.dex' | Sort-Object Name)
    if ($dexFiles.Count -eq 0) {
        throw 'D8 produced no classes.dex output.'
    }
    $zip = [System.IO.Compression.ZipFile]::Open($unsignedApk, [System.IO.Compression.ZipArchiveMode]::Update)
    try {
        foreach ($dexFile in $dexFiles) {
            [System.IO.Compression.ZipFileExtensions]::CreateEntryFromFile(
                $zip,
                $dexFile.FullName,
                $dexFile.Name,
                [System.IO.Compression.CompressionLevel]::Optimal
            ) | Out-Null
        }
    } finally {
        $zip.Dispose()
    }

    # 6. Align APK
    $alignedApk = Join-Path $work 'aligned.apk'
    Run-Tool $zipalign @('-f', '-p', '4', $unsignedApk, $alignedApk)

    # 7. Sign APK (v1 + v2 + v3)
    $signedApk = Join-Path $work 'photolayout.apk'
    Run-Tool $java @(
        '-jar', $apksignerJar,
        'sign',
        '--ks', $Keystore,
        '--ks-type', 'PKCS12',
        '--ks-key-alias', $KeyAlias,
        '--ks-pass', ('pass:' + $KeystorePassword),
        '--key-pass', ('pass:' + $KeystorePassword),
        '--v1-signing-enabled', 'true',
        '--v2-signing-enabled', 'true',
        '--v3-signing-enabled', 'true',
        '--out', $signedApk,
        $alignedApk
    )

    # 8. Verify signature, alignment, and permissions
    Run-Tool $java @('-jar', $apksignerJar, 'verify', '--verbose', '--print-certs', $signedApk)
    Run-Tool $zipalign @('-c', '4', $signedApk)

    $finalApk = Join-Path $out 'photolayout.apk'
    Move-Item -LiteralPath $signedApk -Destination $finalApk -Force

    Write-Output '--- APK Permissions ---'
    Run-Tool $aapt2 @('dump', 'permissions', $finalApk)
    Write-Output '--- APK Summary ---'
    $fileInfo = Get-Item -LiteralPath $finalApk
    $hash = (Get-FileHash -LiteralPath $finalApk -Algorithm SHA256).Hash
    Write-Output "APK: $finalApk ($($fileInfo.Length) bytes)"
    Write-Output "SHA256: $hash"
} finally {
    if (Test-Path -LiteralPath $work) {
        Remove-Item -LiteralPath $work -Recurse -Force
    }
}
