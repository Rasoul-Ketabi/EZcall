[CmdletBinding(DefaultParameterSetName = "Configure")]
param(
    [Parameter(Mandatory)] [string] $SenderSerial,
    [Parameter(Mandatory, ParameterSetName = "Configure")]
    [ValidateSet("Gatt", "CoC")] [string] $Mode,
    [Parameter(Mandatory, ParameterSetName = "Capture")]
    [switch] $Capture,
    [Parameter(ParameterSetName = "Capture")] [string] $ReceiverSerial,
    [string] $Adb = "adb"
)

$ErrorActionPreference = "Stop"
if ($Capture) {
    $serials = @($SenderSerial)
    if ($ReceiverSerial) { $serials += $ReceiverSerial }
    foreach ($serial in $serials) {
        Write-Output "Device $serial"
        & $Adb -s $serial logcat -d -t 3000 -v threadtime -s "EzcallBleMedia:I" "EzcallTestCall:I"
        if ($LASTEXITCODE -ne 0) { throw "Could not read logcat for $serial." }
    }
    return
}

if ($Mode -eq "Gatt") {
    & $Adb -s $SenderSerial shell run-as app.ezcall.android mkdir -p files
    if ($LASTEXITCODE -ne 0) { throw "A debuggable Sender is required." }
    & $Adb -s $SenderSerial shell run-as app.ezcall.android touch files/force-gatt-media
} else {
    & $Adb -s $SenderSerial shell run-as app.ezcall.android rm -f files/force-gatt-media
}
if ($LASTEXITCODE -ne 0) { throw "Could not select the BLE comparison mode." }
Write-Output "Selected $Mode for the next relay session. Restart only the EZcall relay from Sender before running the in-app simulated call."
