$ErrorActionPreference = 'Stop'
$repo = Split-Path (Split-Path $PSScriptRoot -Parent) -Parent
$sdk = if ($env:ANDROID_SDK_ROOT) { $env:ANDROID_SDK_ROOT } elseif ($env:ANDROID_HOME) { $env:ANDROID_HOME } else { Join-Path $env:LOCALAPPDATA 'Android/Sdk' }
$platform = Join-Path $sdk 'platforms/android-35/android.jar'
$tools = Join-Path $sdk 'build-tools/35.0.0'
$output = Join-Path $repo 'build/probe'
function Invoke-Checked([string]$Command, [string[]]$Arguments) {
    & $Command @Arguments
    if ($LASTEXITCODE -ne 0) { throw "$Command failed: $LASTEXITCODE" }
}
New-Item -ItemType Directory -Force $output,"$output/classes","$output/dex" | Out-Null
Invoke-Checked "$tools/aapt2.exe" @('link','-I',$platform,'--manifest',"$PSScriptRoot/AndroidManifest.xml",'-o',"$output/base.apk")
Invoke-Checked 'javac' @('--release','17','-encoding','UTF-8','-cp',$platform,'-d',"$output/classes", "$PSScriptRoot/NodeProbe.java")
Invoke-Checked 'jar' @('--create','--file',"$output/classes.jar",'-C',"$output/classes",'.')
Invoke-Checked "$tools/d8.bat" @('--min-api','30','--lib',$platform,'--output',"$output/dex", "$output/classes.jar")
Copy-Item "$output/base.apk" "$output/probe.apk" -Force
Invoke-Checked 'jar' @('--update','--file',"$output/probe.apk",'-C',"$output/dex",'classes.dex')
if (!(Test-Path "$output/debug.p12")) {
    Invoke-Checked 'keytool' @('-genkeypair','-keystore',"$output/debug.p12",'-storepass','android','-keypass','android','-alias','probe','-keyalg','RSA','-validity','30','-dname','CN=Diagnostic Probe')
}
Invoke-Checked "$tools/apksigner.bat" @('sign','--ks',"$output/debug.p12",'--ks-pass','pass:android',"$output/probe.apk")
Write-Output "Built $output/probe.apk"
