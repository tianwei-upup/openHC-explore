param(
    [Parameter(Mandatory)] [string] $AndroidJar,
    [Parameter(Mandatory)] [string] $BuildTools,
    [Parameter(Mandatory)] [string] $Jdk,
    [string] $NanoHttpdJar,
    [string] $ProjectDirectory = $PSScriptRoot,
    [string] $D8Jar = (Join-Path $BuildTools 'lib\d8.jar'),
    [string] $Output = (Join-Path $PSScriptRoot '..\WiFiDirectTransfer.apk')
)

$ErrorActionPreference = 'Stop'
$work = Join-Path ([IO.Path]::GetTempPath()) ('openhc-transfer-' + [Guid]::NewGuid())
$classes = Join-Path $work 'classes'
$dex = Join-Path $work 'dex'
New-Item -ItemType Directory $work, $classes, $dex | Out-Null

function Invoke-Tool {
    param([string] $Executable, [string[]] $Arguments)
    & $Executable @Arguments
    if ($LASTEXITCODE -ne 0) { throw "$Executable exited with $LASTEXITCODE" }
}

$sources = (Get-ChildItem (Join-Path $ProjectDirectory 'src'), (Join-Path $PSScriptRoot 'shared') -Recurse -Filter '*.java').FullName
$manifest = Join-Path $ProjectDirectory 'AndroidManifest.xml'
$unsigned = Join-Path $work 'unsigned.apk'
$aligned = Join-Path $work 'aligned.apk'
$java = Join-Path $Jdk 'bin\java.exe'
$keytool = Join-Path $Jdk 'bin\keytool.exe'
$signer = Join-Path $BuildTools 'lib\apksigner.jar'
$keys = Join-Path ([Environment]::GetFolderPath('LocalApplicationData')) 'OpenHCTransfer'
$keystore = Join-Path $keys 'debug.p12'

$classpath = $AndroidJar
$dexInputs = @()
if ($NanoHttpdJar) {
    $classpath += ";$NanoHttpdJar"
    $dexInputs += $NanoHttpdJar
}
Invoke-Tool (Join-Path $Jdk 'bin\javac.exe') (@(
    '-encoding', 'UTF-8', '--release', '17', '-classpath', $classpath,
    '-d', $classes
) + $sources)
$classFiles = (Get-ChildItem $classes -Recurse -Filter '*.class').FullName
Invoke-Tool $java (@('-cp', $D8Jar, 'com.android.tools.r8.D8',
    '--lib', $AndroidJar, '--min-api', '29', '--output', $dex) + $dexInputs + $classFiles)
Invoke-Tool (Join-Path $BuildTools 'aapt2.exe') @(
    'link', '-I', $AndroidJar, '--manifest', $manifest, '-o', $unsigned)

Add-Type -AssemblyName System.IO.Compression.FileSystem
$apk = [IO.Compression.ZipFile]::Open($unsigned, [IO.Compression.ZipArchiveMode]::Update)
try {
    [IO.Compression.ZipFileExtensions]::CreateEntryFromFile(
        $apk, (Join-Path $dex 'classes.dex'), 'classes.dex') | Out-Null
    if ($NanoHttpdJar) {
        [IO.Compression.ZipFileExtensions]::CreateEntryFromFile(
            $apk, (Join-Path $PSScriptRoot 'LICENSE-NanoHTTPD.txt'), 'assets/licenses/NanoHTTPD.txt') | Out-Null
    }
} finally {
    $apk.Dispose()
}

Invoke-Tool (Join-Path $BuildTools 'zipalign.exe') @('-f', '4', $unsigned, $aligned)
if (!(Test-Path -LiteralPath $keystore)) {
    New-Item -ItemType Directory -Force $keys | Out-Null
    Invoke-Tool $keytool @('-genkeypair', '-storetype', 'PKCS12', '-keystore', $keystore,
        '-storepass', 'android', '-alias', 'androiddebugkey', '-keyalg', 'RSA',
        '-keysize', '2048', '-validity', '10000', '-dname', 'CN=OpenHC Transfer Debug')
}
Invoke-Tool $java @('-jar', $signer, 'sign', '--ks', $keystore, '--ks-pass',
    'pass:android', '--out', $Output, $aligned)
Invoke-Tool $java @('-jar', $signer, 'verify', '--verbose', $Output)
