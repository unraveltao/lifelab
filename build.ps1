param(
    [Parameter(Mandatory)][string]$Sdk,
    [Parameter(Mandatory)][string]$Jdk,
    [Parameter(Mandatory)][string]$OutputDirectory,
    [string]$Source = $PSScriptRoot,
    [string]$BuildTools = '36.0.0',
    [string]$CompileSdk = '36',
    [switch]$ParallelTest
)
$ErrorActionPreference = 'Stop'
function Invoke-Checked($Executable, [string[]]$Arguments) {
    & $Executable @Arguments
    if ($LASTEXITCODE -ne 0) { throw "$Executable failed with exit code $LASTEXITCODE" }
}
$android = Join-Path $Sdk "platforms/android-$CompileSdk/android.jar"
$tools = Join-Path $Sdk "build-tools/$BuildTools"
$env:JAVA_HOME = $Jdk
$bin = Join-Path $Jdk 'bin'
$src = Join-Path $Source 'app/src/main'
$manifest = Join-Path $src 'AndroidManifest.xml'
[xml]$xml = Get-Content -LiteralPath $manifest -Raw
$androidNamespace = 'http://schemas.android.com/apk/res/android'
$version = $xml.DocumentElement.GetAttribute('versionName', $androidNamespace)
if ($version -notmatch '^\d+\.\d+\.\d+$') { throw 'Unexpected APK version' }
$work = Join-Path $OutputDirectory ("work-" + [Guid]::NewGuid().ToString('N'))
$classes = Join-Path $work 'classes'
$dex = Join-Path $work 'dex'
New-Item -ItemType Directory -Path $classes,$dex -Force | Out-Null
$res = Join-Path $work 'res.zip'
$base = Join-Path $work 'base.apk'
$aligned = Join-Path $work 'aligned.apk'
$artifactName = if ($ParallelTest) { "LifeLab-Test-v$version-android.apk" } else { "LifeLab-v$version-android.apk" }
$target = Join-Path $OutputDirectory $artifactName
if (Test-Path -LiteralPath $target) { throw "APK already exists at $target" }

if ($ParallelTest) {
    $application = $xml.DocumentElement.application
    $package = $xml.DocumentElement.GetAttribute('package')
    $testPackage = "$package.test.ui"
    $xml.DocumentElement.SetAttribute('package', $testPackage)
    $application.SetAttribute('label', $androidNamespace, 'LifeLab UI Test') | Out-Null
    $application.provider.SetAttribute('authorities', $androidNamespace, "$testPackage.attachments") | Out-Null
    $manifest = Join-Path $work 'AndroidManifest.xml'
    $xml.Save($manifest)
}
$aapt2 = Join-Path $tools 'aapt2.exe'
$zipalign = Join-Path $tools 'zipalign.exe'
$apksigner = Join-Path $tools 'apksigner.bat'
$sources = @(Get-ChildItem -LiteralPath (Join-Path $src 'java') -Recurse -Filter '*.java' | Select-Object -ExpandProperty FullName)
Invoke-Checked $aapt2 @('compile','--dir',(Join-Path $src 'res'),'-o',$res)
Invoke-Checked $aapt2 @('link','-I',$android,'--manifest',$manifest,'-A',(Join-Path $src 'assets'),'-o',$base,$res)
Invoke-Checked (Join-Path $bin 'javac.exe') (@('-source','8','-target','8','-encoding','UTF-8','-bootclasspath',"$android;$(Join-Path $tools 'core-lambda-stubs.jar')",'-d',$classes) + $sources)
$compiled = @(Get-ChildItem -LiteralPath $classes -Recurse -Filter '*.class' | Select-Object -ExpandProperty FullName)
Invoke-Checked (Join-Path $tools 'd8.bat') (@('--lib',$android,'--min-api','26','--output',$dex) + $compiled)
Invoke-Checked 'python' @('-c','import sys, zipfile; z=zipfile.ZipFile(sys.argv[1], "a", zipfile.ZIP_DEFLATED); z.write(sys.argv[2], "classes.dex"); z.close()',$base,(Join-Path $dex 'classes.dex'))
Invoke-Checked $zipalign @('-p','-f','4',$base,$aligned)
$ephemeralKey = Join-Path $work 'test-key.p12'
try {
    $env:LIFELAB_TEST_KEY_PASSWORD = [Guid]::NewGuid().ToString('N')
    Invoke-Checked (Join-Path $bin 'keytool.exe') @('-genkeypair','-keystore',$ephemeralKey,'-storetype','PKCS12','-storepass:env','LIFELAB_TEST_KEY_PASSWORD','-alias','lifelabtest','-keyalg','RSA','-keysize','2048','-validity','3650','-dname','CN=LifeLab Ephemeral Local Test')
    Invoke-Checked $apksigner @('sign','--ks',$ephemeralKey,'--ks-key-alias','lifelabtest','--ks-pass','env:LIFELAB_TEST_KEY_PASSWORD','--out',$target,$aligned)
} finally {
    if (Test-Path -LiteralPath $ephemeralKey -PathType Leaf) { Remove-Item -LiteralPath $ephemeralKey }
    Remove-Item Env:LIFELAB_TEST_KEY_PASSWORD -ErrorAction SilentlyContinue
}
Invoke-Checked $apksigner @('verify','--verbose','--print-certs',$target)
Invoke-Checked $zipalign @('-c','-p','4',$target)
Invoke-Checked $aapt2 @('dump','badging',$target)
Invoke-Checked $aapt2 @('dump','permissions',$target)
Get-FileHash -LiteralPath $target -Algorithm SHA256 | Format-List
