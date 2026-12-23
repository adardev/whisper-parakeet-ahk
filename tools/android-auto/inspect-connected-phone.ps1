param(
    [string]$Serial,
    [string]$OutputRoot = 'E:\NemotronPrivateBackups\AndroidAuto-recovery-20261222'
)

$ErrorActionPreference = 'Stop'
$adb = (Get-Command adb -ErrorAction Stop).Source

function Invoke-AdbText {
    param([string[]]$Arguments)
    $result = & $adb @Arguments 2>&1
    if ($LASTEXITCODE -ne 0) {
        throw "adb failed ($LASTEXITCODE): adb $($Arguments -join ' ')`n$($result -join "`n")"
    }
    return ($result -join "`n")
}

function Invoke-DeviceText {
    param([string[]]$Arguments)
    return Invoke-AdbText (@('-s', $script:DeviceSerial) + $Arguments)
}

function Invoke-RootText {
    param([string]$Command)
    return Invoke-DeviceText @('shell', 'su', '-c', $Command)
}

$deviceRows = @(& $adb devices -l 2>&1)
$readySerials = @(
    foreach ($row in $deviceRows) {
        if ($row -match '^\s*(\S+)\s+device(?:\s|$)') { $Matches[1] }
    }
)

if ($Serial) {
    if ($Serial -notin $readySerials) {
        throw "ADB device '$Serial' is not authorized. Current devices:`n$($deviceRows -join "`n")"
    }
    $DeviceSerial = $Serial
} else {
    $matchingDevices = @(
        foreach ($candidate in $readySerials) {
            $candidateModel = (Invoke-AdbText @('-s', $candidate, 'shell', 'getprop', 'ro.product.model')).Trim()
            if ($candidateModel -eq 'SM-A546E') { $candidate }
        }
    )
    if ($matchingDevices.Count -ne 1) {
        throw "Expected exactly one authorized SM-A546E; found $($matchingDevices.Count). Pass -Serial explicitly. Current devices:`n$($deviceRows -join "`n")"
    }
    $DeviceSerial = $matchingDevices[0]
}

$script:DeviceSerial = $DeviceSerial
$model = (Invoke-DeviceText @('shell', 'getprop', 'ro.product.model')).Trim()
if ($model -ne 'SM-A546E') { throw "Refusing to inspect unexpected device model '$model'." }

$stamp = Get-Date -Format 'yyyyMMdd-HHmmss'
$outputDirectory = Join-Path $OutputRoot "read-only-$stamp"
New-Item -ItemType Directory -Path $outputDirectory -Force | Out-Null

$properties = @(
    'ro.product.model',
    'ro.build.version.release',
    'ro.build.version.sdk',
    'ro.build.fingerprint',
    'ro.build.version.security_patch',
    'ro.boot.flash.locked',
    'ro.boot.verifiedbootstate'
)
$propertyText = foreach ($property in $properties) {
    "$property=$((Invoke-DeviceText @('shell', 'getprop', $property)).Trim())"
}
$propertyText | Set-Content -LiteralPath (Join-Path $outputDirectory 'device.txt') -Encoding utf8

$packageText = Invoke-DeviceText @('shell', 'dumpsys', 'package', 'com.google.android.projection.gearhead')
$packageText | Set-Content -LiteralPath (Join-Path $outputDirectory 'android-auto-package.txt') -Encoding utf8

$roleText = Invoke-DeviceText @('shell', 'cmd', 'role', 'get-role-holders', 'android.app.role.SYSTEM_AUTOMOTIVE_PROJECTION')
$roleText | Set-Content -LiteralPath (Join-Path $outputDirectory 'automotive-projection-role.txt') -Encoding utf8

$permissions = @(
    'android.permission.MODIFY_PHONE_STATE',
    'android.permission.MANAGE_USERS',
    'android.permission.POWER_SAVER',
    'android.permission.TETHER_PRIVILEGED',
    'android.permission.BLUETOOTH_PRIVILEGED',
    'android.permission.MANAGE_USB',
    'android.permission.CAPTURE_SECURE_VIDEO_OUTPUT'
)
$permissionText = foreach ($permission in $permissions) {
    "$permission=$((Invoke-DeviceText @('shell', 'pm', 'check-permission', $permission, 'com.google.android.projection.gearhead', '0')).Trim())"
}
$permissionText | Set-Content -LiteralPath (Join-Path $outputDirectory 'android-auto-permissions.txt') -Encoding utf8

$overlayText = Invoke-DeviceText @('shell', 'cmd', 'overlay', 'list')
$overlayText | Select-String -Pattern 'android.?auto|gearhead' -Context 2,2 |
    ForEach-Object { $_.ToString() } |
    Set-Content -LiteralPath (Join-Path $outputDirectory 'android-auto-overlays.txt') -Encoding utf8

$rootId = Invoke-RootText 'id'
$rootId | Set-Content -LiteralPath (Join-Path $outputDirectory 'root-check.txt') -Encoding utf8
if ($rootId -match 'uid=0') {
    $systemText = Invoke-RootText "find /product/priv-app /system/product/priv-app /system_ext/priv-app -path '*AndroidAutoStubPrebuilt*' -type f 2>/dev/null; grep -R -H -E 'gearhead|MODIFY_PHONE_STATE|POWER_SAVER|MANAGE_USERS|TETHER_PRIVILEGED' /product/etc/permissions /system/product/etc/permissions /system_ext/etc/permissions 2>/dev/null"
    $systemText | Set-Content -LiteralPath (Join-Path $outputDirectory 'system-stub-and-allowlists.txt') -Encoding utf8
    (Invoke-RootText "ls -la /data/adb/modules /data/adb/metamodule 2>/dev/null; for f in /data/adb/modules/noogle-microg/module.prop /data/adb/modules/meta-overlayfs/module.prop; do [ ! -f `"`$f`" ] || cat `"`$f`"; done") |
        Set-Content -LiteralPath (Join-Path $outputDirectory 'kernelsu-modules.txt') -Encoding utf8

    $tombstoneList = Invoke-RootText 'ls -t /data/tombstones/tombstone_* 2>/dev/null | head -n 3'
    $index = 0
    foreach ($path in ($tombstoneList -split "`r?`n")) {
        $path = $path.Trim()
        if ($path -notmatch '^/data/tombstones/tombstone_\d+$') { continue }
        $index++
        (Invoke-RootText "cat '$path'") | Set-Content -LiteralPath (Join-Path $outputDirectory "tombstone-$index.txt") -Encoding utf8
    }
}

$logText = Invoke-DeviceText @('logcat', '-b', 'all', '-d', '-t', '6000', '-v', 'threadtime')
$logText | Select-String -Pattern 'AndroidRuntime|FATAL EXCEPTION|Permission Denial|PermissionManager|RoleManager|BluetoothHeadset|Gearhead|gearhead|MediaCodec|EncodingThread|stagefright|Projection|USB_ACCESSORY|UsbHostManager|ANR|Fatal signal' |
    ForEach-Object { $_.Line } |
    Set-Content -LiteralPath (Join-Path $outputDirectory 'android-auto-logcat-filtered.txt') -Encoding utf8

Write-Output "Read-only Android Auto snapshot saved to: $outputDirectory"
