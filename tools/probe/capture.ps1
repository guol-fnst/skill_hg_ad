param(
    [Parameter(Mandatory=$true)][string]$Serial,
    [ValidatePattern('^[a-zA-Z0-9_-]+$')][string]$Label = 'snapshot',
    [ValidateRange(1,120)][int]$Count = 1
)
$ErrorActionPreference = 'Stop'
$repo = Split-Path (Split-Path $PSScriptRoot -Parent) -Parent
$output = Join-Path $repo ('build/evidence/' + (Get-Date -Format 'yyyyMMdd-HHmmss') + '-' + $Label)
function Invoke-Adb([string[]]$Arguments) {
    $result = & adb -s $Serial @Arguments
    if ($LASTEXITCODE -ne 0) { throw "adb failed: $LASTEXITCODE" }
    return $result
}
if ((Invoke-Adb @('get-state')) -ne 'device') { throw 'Device must be connected and authorized.' }
New-Item -ItemType Directory -Force $output | Out-Null
for ($i = 0; $i -lt $Count; $i++) {
    # Fresh instrumentation for each sample also avoids stale state across ad transitions.
    $result = @(Invoke-Adb @('shell','am','instrument','-w','local.hongguo.probe/.NodeProbe'))
    $result | Out-File -Append -Encoding utf8 "$output/instrumentation.txt"
    if ($result -notcontains 'INSTRUMENTATION_CODE: -1') {
        throw 'Probe did not finish successfully; do not use a stale nodes.jsonl.'
    }
    Invoke-Adb @('exec-out','run-as','local.hongguo.probe','cat','files/nodes.jsonl') |
        Out-File -Append -Encoding utf8 "$output/nodes.jsonl"
}
Invoke-Adb @('shell','dumpsys','accessibility') | Out-File -Encoding utf8 "$output/accessibility-after.txt"
Invoke-Adb @('shell','dumpsys','window','windows') | Out-File -Encoding utf8 "$output/windows-after.txt"
Write-Output "Saved $output"
