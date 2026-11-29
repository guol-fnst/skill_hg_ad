param([Parameter(Mandatory=$true)][string]$Directory)
$ErrorActionPreference = 'Stop'
$rows = foreach ($file in Get-ChildItem -LiteralPath $Directory -Filter '*.json' | Sort-Object Name) {
    $data = Get-Content -LiteralPath $file.FullName -Raw | ConvertFrom-Json
    if ($data.label -match 'warmup') { continue }
    $hours = $data.elapsedMs / 3600000.0
    $charge = $data.batteryStart.chargeUah - $data.batteryEnd.chargeUah
    $voltage = ($data.batteryStart.voltageMv + $data.batteryEnd.voltageMv) / 2.0
    $energy = $charge * $voltage / 1000000.0
    [pscustomobject]@{
        Label = $data.label
        Mode = $data.mode
        Seconds = [math]::Round($data.elapsedMs / 1000.0, 3)
        CpuSeconds = [math]::Round($data.processCpuMs / 1000.0, 3)
        CpuCorePercent = [math]::Round(100.0 * $data.processCpuMs / $data.elapsedMs, 2)
        Captures = $data.captures
        Completed = $data.completed
        Ready = $data.readyRecognitions
        Errors = $data.errors
        OcrMeanMs = if ($data.completed) { [math]::Round($data.pipelineElapsedMs / $data.completed, 2) } else { 0 }
        InputPixels = $data.inputPixels
        DeviceChargeMah = [math]::Round($charge / 1000.0, 3)
        DeviceEnergyMwh = [math]::Round($energy, 3)
        DeviceMeanMw = [math]::Round($energy / $hours, 1)
        StartTemperatureC = $data.batteryStart.temperatureTenthsC / 10.0
        EndTemperatureC = $data.batteryEnd.temperatureTenthsC / 10.0
        EligibleChecks = $data.eligibleChecks
        UnconfirmedChecks = $data.unconfirmedChecks
    }
}
$rows | Export-Csv -NoTypeInformation -Encoding utf8 (Join-Path $Directory 'summary.csv')
$rows | Format-Table Mode,Seconds,CpuSeconds,CpuCorePercent,Completed,Ready,Errors,OcrMeanMs,DeviceChargeMah,DeviceMeanMw -AutoSize
Write-Output 'Device energy is estimated from whole-device charge-counter delta and endpoint mean voltage; it is not app-only energy.'
