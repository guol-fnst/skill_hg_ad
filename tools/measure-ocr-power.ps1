param(
    [string]$Serial = '10.10.10.155:5555',
    [ValidateRange(30,900)][int]$Seconds = 180,
    [string[]]$Modes = @('nodes','optimized','fast','optimized','nodes')
)
$ErrorActionPreference = 'Stop'
$repo = Split-Path $PSScriptRoot -Parent
$output = Join-Path $repo ('build/power/' + (Get-Date -Format 'yyyyMMdd-HHmmss'))
$tag = Get-Date -Format 'yyyyMMdd_HHmmss'
$package = 'local.hongguo.swipe.ocrtest'
function Invoke-Adb([string[]]$Arguments) {
    $result = & adb -s $Serial @Arguments
    if ($LASTEXITCODE -ne 0) { throw "adb failed: $LASTEXITCODE" }
    return $result
}
$battery = @(Invoke-Adb @('shell','dumpsys','battery'))
if ($battery -match '(USB|AC|Wireless) powered: true') { throw 'Unplug all charging sources before measuring battery drain.' }
New-Item -ItemType Directory -Force $output | Out-Null
$battery | Out-File -Encoding utf8 "$output/battery-before.txt"
$brightnessMode = (Invoke-Adb @('shell','settings','get','system','screen_brightness_mode') | Out-String).Trim()
$timeout = (Invoke-Adb @('shell','settings','get','system','screen_off_timeout') | Out-String).Trim()
try {
    $waiting = [Diagnostics.Stopwatch]::StartNew()
    do {
        $status = Invoke-Adb @('shell','am','broadcast','-n',"$package/local.hongguo.swipe.OcrTestReceiver",'--es','mode','status') | Out-String
        if ($status.Contains('ad=true;')) { break }
        if ($waiting.Elapsed.TotalMinutes -ge 10) { throw 'No confirmed landscape ad within ten minutes.' }
        Write-Output 'Waiting for a confirmed landscape ad...'
        Start-Sleep -Seconds 10
    } while ($true)
    Invoke-Adb @('shell','settings','put','system','screen_brightness_mode','0') | Out-Null
    Invoke-Adb @('shell','settings','put','system','screen_off_timeout','1800000') | Out-Null
    $index = 0
    $phases = [Collections.Generic.List[string]]::new()
    $phases.Add('warmup')
    foreach ($mode in $Modes) { $phases.Add($mode) }
    $warmups = 0
    for ($phase = 0; $phase -lt $phases.Count; $phase++) {
        $mode = $phases[$phase]
        if ($mode -notin @('warmup','nodes','optimized','fast')) { throw "Unknown mode $mode" }
        $label = $tag + '_run_' + $index + '_' + $mode
        $period = if ($mode -eq 'warmup') { 15 } else { $Seconds }
        $actualMode = if ($mode -eq 'warmup') { 'optimized' } else { $mode }
        Write-Output "Starting $label ($period seconds)"
        Invoke-Adb @('shell','am','broadcast','-n',"$package/local.hongguo.swipe.OcrTestReceiver",
            '--es','mode',$actualMode,'--ei','seconds',"$period",'--es','label',$label) | Out-Null
        $watch = [Diagnostics.Stopwatch]::StartNew()
        $misses = 0
        while ($watch.Elapsed.TotalSeconds -lt $period + 2) {
            Start-Sleep -Seconds 5
            $status = Invoke-Adb @('shell','am','broadcast','-n',"$package/local.hongguo.swipe.OcrTestReceiver",'--es','mode','status') | Out-String
            $misses = if ($status.Contains('ad=true;')) { 0 } else { $misses + 1 }
            if ($misses -ge 2) { throw 'Landscape ad was left; discard this comparison and retry on the next ad.' }
        }
        $json = Invoke-Adb @('exec-out','run-as',$package,'cat',"files/ocr-benchmark-$label.json") | Out-String
        $json | Set-Content -Encoding utf8 "$output/$label.json"
        if (!$json.TrimStart().StartsWith('{')) { throw "Missing benchmark result for $label; service may not be connected." }
        $data = $json | ConvertFrom-Json
        if ([math]::Abs($data.elapsedMs - $period * 1000) -gt 5000) { throw "Benchmark $label was interrupted before its full duration." }
        if ($data.batteryStart.plugged -ne 0 -or $data.batteryEnd.plugged -ne 0) { throw 'Charging state changed; measurement invalid.' }
        if ($data.eligibleChecks -eq 0 -or $data.unconfirmedChecks -gt $data.eligibleChecks / 10) {
            throw "Ad eligibility was not stable for $label; keep the same landscape ad visible."
        }
        if ($data.errors -ne 0 -or ($actualMode -ne 'nodes' -and $data.completed -eq 0)) {
            throw "OCR did not complete successfully for $label."
        }
        if ($mode -eq 'warmup' -and $data.readyRecognitions -eq 0) {
            if (++$warmups -ge 8) { throw 'OCR did not confirm a ready prompt within two minutes.' }
            $phases.Insert($phase + 1, 'warmup')
        }
        Write-Output ("Finished {0}: CPU={1}ms OCR={2} charge={3}uAh" -f $label,$data.processCpuMs,$data.completed,
            ($data.batteryStart.chargeUah - $data.batteryEnd.chargeUah))
        if ($data.batteryEnd.temperatureTenthsC -ge 400) { throw 'Phone reached 40C; stop the stress comparison.' }
        $index++
    }
    Invoke-Adb @('shell','dumpsys','batterystats',$package) | Out-File -Encoding utf8 "$output/batterystats-after.txt"
    Write-Output "Saved $output"
} catch {
    Invoke-Adb @('shell','am','broadcast','-n',"$package/local.hongguo.swipe.OcrTestReceiver",'--es','mode','abort') | Out-Null
    'INVALID: ' + $_.Exception.Message | Set-Content -Encoding utf8 "$output/INVALID.txt"
    throw
} finally {
    if ($brightnessMode -eq 'null') { Invoke-Adb @('shell','settings','delete','system','screen_brightness_mode') | Out-Null }
    else { Invoke-Adb @('shell','settings','put','system','screen_brightness_mode',$brightnessMode) | Out-Null }
    if ($timeout -eq 'null') { Invoke-Adb @('shell','settings','delete','system','screen_off_timeout') | Out-Null }
    else { Invoke-Adb @('shell','settings','put','system','screen_off_timeout',$timeout) | Out-Null }
}
