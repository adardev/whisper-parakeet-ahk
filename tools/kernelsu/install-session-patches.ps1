param([string]$Adb = 'adb')
$ErrorActionPreference = 'Stop'
$module = Join-Path $PSScriptRoot 'nemotron-session-patches'
$stage = '/data/local/tmp/nemotron-session-patches-update'
& $Adb get-state
if ($LASTEXITCODE -ne 0) { throw 'ADB device unavailable' }
& $Adb shell mkdir -p $stage
if ($LASTEXITCODE -ne 0) { throw 'Cannot create staging directory' }
foreach ($name in @('module.prop','boot-completed.sh','service.sh','auto-freeze-watchdog.sh','oneui-control.sh','honeyboard-control.sh','dialer-control.sh','android-auto-rail-control.sh','waze-control.sh','fit3-plugin-routine-control.sh','dns-enforcer.sh','immersive-status-policy.sh','nemotron-root-actions.sh','install-update.sh')) {
    & $Adb push (Join-Path $module $name) "$stage/$name"
    if ($LASTEXITCODE -ne 0) { throw "Cannot push $name" }
}
$settingsControl = Join-Path $module '..\settings-app-filter\control.sh'
& $Adb push $settingsControl "$stage/settings-app-filter-control.sh"
if ($LASTEXITCODE -ne 0) { throw 'Cannot push settings-app-filter-control.sh' }
$androidAutoCandidate = Join-Path $PSScriptRoot '..\..\artifacts\android-auto-rail\android-auto-rail-candidate.apk'
$androidAutoManifest = "$androidAutoCandidate.manifest"
foreach ($file in @($androidAutoCandidate,$androidAutoManifest)) {
    if (-not (Test-Path -LiteralPath $file -PathType Leaf)) { throw "Missing Android Auto candidate input: $file" }
}
& $Adb push $androidAutoCandidate "$stage/nemotron-aa-rail-candidate.apk"
if ($LASTEXITCODE -ne 0) { throw 'Cannot push Android Auto candidate' }
& $Adb push $androidAutoManifest "$stage/nemotron-aa-rail-candidate.apk.manifest"
if ($LASTEXITCODE -ne 0) { throw 'Cannot push Android Auto manifest' }
& $Adb shell 'su -mm -c "sh /data/local/tmp/nemotron-session-patches-update/install-update.sh"'
if ($LASTEXITCODE -ne 0) { throw 'Installation failed' }
