param(
    [string]$CandidateApk = (Join-Path $PSScriptRoot 'nemotron-oneui-home-root-candidate-home100ms.apk'),
    [Parameter(Mandatory = $true)][string]$SettingsCandidateApk,
    [Parameter(Mandatory = $true)][string]$DialerCandidateApk,
    [string]$AndroidAutoCandidateApk = (Join-Path $PSScriptRoot '..\..\..\artifacts\android-auto-rail\android-auto-18.1.164344-rail-1dp.apk'),
    [string]$OutputZip = (Join-Path $env:TEMP 'nemotron-session-patches-v1.11.3.zip'),
    [string]$CoreApk,
    [string]$WazeCandidateApk,
    [string]$SystemUiCandidateApk,
    [string]$KeyboardCandidateApk,
    [string]$Aapt2 = 'aapt2'
)
$ErrorActionPreference = 'Stop'
$module = $PSScriptRoot
if ($CoreApk) {
    $CoreApk = (Resolve-Path -LiteralPath $CoreApk -ErrorAction Stop).ProviderPath
    $badging = & $Aapt2 dump badging $CoreApk
    if ($LASTEXITCODE -ne 0 -or -not ($badging -match "^package: name='com\.nemotron\.core'\s")) {
        throw 'CoreApk must be a com.nemotron.core APK.'
    }
}
$expected = '595f07cc6d48a5c2bfeb600d30c9ca1c3edb949c6ffb8fc4d083981034d8771b'
$actual = (Get-FileHash -LiteralPath $CandidateApk -Algorithm SHA256).Hash.ToLowerInvariant()
if ($actual -ne $expected) { throw "Candidate hash mismatch: $actual" }
$settingsExpected = '61274055d41821998cb6e1a840d7d31a63bf6290a7e842bdd532c98d0a9c3f12'
$settingsActual = (Get-FileHash -LiteralPath $SettingsCandidateApk -Algorithm SHA256).Hash.ToLowerInvariant()
if ($settingsActual -ne $settingsExpected) { throw "Settings candidate hash mismatch: $settingsActual" }
$dialerExpected = 'f90284b44047fb60817cb2911fbb3cb1aba9ee009fa272db920827b8793e60e5'
$dialerActual = (Get-FileHash -LiteralPath $DialerCandidateApk -Algorithm SHA256).Hash.ToLowerInvariant()
if ($dialerActual -ne $dialerExpected) { throw "Samsung Phone candidate hash mismatch: $dialerActual" }
$androidAutoExpected = '6e14eb65f4df0293352ed5da478ada2445341b776956746693e75da205d17cd8'
$androidAutoActual = (Get-FileHash -LiteralPath $AndroidAutoCandidateApk -Algorithm SHA256).Hash.ToLowerInvariant()
if ($androidAutoActual -ne $androidAutoExpected) { throw "Android Auto candidate hash mismatch: $androidAutoActual" }
$quickstepOverlay = Join-Path $module 'product\overlay\OneUIQuickstep\OneUIQuickstep.apk'
$quickstepExpected = '86535cbb0888e9dc95617ed890e99d819d0ab0c019d9b7c637e329439ac3f3f5'
if ((Get-FileHash -LiteralPath $quickstepOverlay -Algorithm SHA256).Hash.ToLowerInvariant() -ne $quickstepExpected) {
    throw 'OneUIQuickstep overlay APK hash mismatch.'
}
$quickstepConfig = Join-Path $module 'product\overlay\config\config.xml'
if (-not (Test-Path -LiteralPath $quickstepConfig -PathType Leaf)) { throw 'OneUIQuickstep OverlayConfig file is missing.' }
foreach ($name in @('boot-completed.sh','nemotron-boot-completed.sh','service.sh','oneui-control.sh','honeyboard-control.sh','waze-control.sh','fit3-plugin-routine-control.sh','dialer-control.sh','android-auto-rail-control.sh','dns-enforcer.sh','immersive-status-policy.sh','nemotron-root-actions.sh','hotinstall.sh','customize.sh')) {
    $path = Join-Path $module $name
    if (-not (Test-Path -LiteralPath $path)) { throw "Missing module file: $name" }
}
$settingsControl = Join-Path $module '..\settings-app-filter\control.sh'
if (-not (Test-Path -LiteralPath $settingsControl)) { throw 'Missing Settings app filter controller.' }
$OutputZip = $ExecutionContext.SessionState.Path.GetUnresolvedProviderPathFromPSPath($OutputZip)
$outputDirectory = Split-Path -Parent $OutputZip
$stage = Join-Path $outputDirectory ('nemotron-session-patches-package-' + [guid]::NewGuid().ToString('N'))
$pendingZip = "$stage.zip"
$previousZip = "$stage.previous.zip"
New-Item -ItemType Directory -Path $stage | Out-Null
try {
    foreach ($name in @('module.prop','boot-completed.sh','nemotron-boot-completed.sh','service.sh','oneui-control.sh','honeyboard-control.sh','waze-control.sh','fit3-plugin-routine-control.sh','dialer-control.sh','android-auto-rail-control.sh','dns-enforcer.sh','immersive-status-policy.sh','nemotron-root-actions.sh','install-update.sh','customize.sh','hotinstall.sh')) {
        Copy-Item -LiteralPath (Join-Path $module $name) -Destination $stage
    }
    Copy-Item -LiteralPath (Join-Path $PSScriptRoot '..\settings-app-filter\control.sh') -Destination (Join-Path $stage 'settings-app-filter-control.sh')
    Copy-Item -LiteralPath $CandidateApk -Destination (Join-Path $stage 'nemotron-oneui-home-root-candidate-home100ms.apk')
    Copy-Item -LiteralPath $SettingsCandidateApk -Destination (Join-Path $stage 'nemotron-settings-app-filter-v2-private-dns-lock.apk')
    Copy-Item -LiteralPath $DialerCandidateApk -Destination (Join-Path $stage 'nemotron-samsung-dialer-fullscreen.apk')
    Copy-Item -LiteralPath $AndroidAutoCandidateApk -Destination (Join-Path $stage 'nemotron-aa-18_1-rail1dp.apk')
    $quickstepStage = Join-Path $stage 'product\overlay\OneUIQuickstep'
    New-Item -ItemType Directory -Path $quickstepStage -Force | Out-Null
    Copy-Item -LiteralPath $quickstepOverlay -Destination (Join-Path $quickstepStage 'OneUIQuickstep.apk')
    $quickstepConfigStage = Join-Path $stage 'product\overlay\config'
    New-Item -ItemType Directory -Path $quickstepConfigStage -Force | Out-Null
    Copy-Item -LiteralPath $quickstepConfig -Destination (Join-Path $quickstepConfigStage 'config.xml')
    # KernelSU's meta-overlayfs only migrates a module to its content image
    # when the module has a system/ directory. Keep this marker so product/
    # overlays are copied into /data/adb/metamodule/mnt/<module-id>/product.
    $systemStage = Join-Path $stage 'system'
    New-Item -ItemType Directory -Path $systemStage -Force | Out-Null
    Copy-Item -LiteralPath (Join-Path $module 'system\.meta-overlayfs-marker') -Destination $systemStage
    Copy-Item -LiteralPath (Join-Path $module 'core-package.sh') -Destination $stage
    $noogleBootfixStage = Join-Path $stage 'components\noogle-bootfix'
    New-Item -ItemType Directory -Path $noogleBootfixStage -Force | Out-Null
    foreach ($name in @('boot-completed.sh','repair-gservices.sh','module.prop')) {
        Copy-Item -LiteralPath (Join-Path $PSScriptRoot '..\noogle-bootfix\' + $name) -Destination (Join-Path $noogleBootfixStage $name)
    }
    if ($CoreApk) {
        Copy-Item -LiteralPath (Join-Path $module 'action.sh') -Destination $stage
        Copy-Item -LiteralPath (Join-Path $module 'core-launcher.sh') -Destination $stage
        $managedProp = @(
            'id=nemotron-session-patches'
            'name=Nemotron'
            'version=1.11.3'
            'versionCode=26'
            'author=Nemotron'
            'description=Nemotron Core, system automation and boot patches managed by KernelSU.'
        )
        [IO.File]::WriteAllText((Join-Path $stage 'module.prop'), ($managedProp -join "`n") + "`n")
        $payload = Join-Path $stage 'nemotron-core.apk'
        Copy-Item -LiteralPath $CoreApk -Destination $payload
        $coreHash = (Get-FileHash -LiteralPath $payload -Algorithm SHA256).Hash.ToLowerInvariant()
        [IO.File]::WriteAllText((Join-Path $stage 'nemotron-core.sha256'), "$coreHash`n")
    }
    foreach ($entry in @(
        @{ Path = $SystemUiCandidateApk; Name = 'systemui-wallpaper-candidate.apk'; Hash = '73df730fd66944febf64867d32dc9ce032cba5afa5bf642054d2d2d6430e8b4e' }
        @{ Path = $KeyboardCandidateApk; Name = 'nemotron-honeyboard-root-candidate-waveform.apk'; Hash = 'ca1bf8a41d7b6af7387296d400b56b3378b241773709ca455423b29c3975b11b' }
    )) {
        if (-not $entry.Path) { continue }
        if ((Get-FileHash -LiteralPath $entry.Path -Algorithm SHA256).Hash -ne $entry.Hash) {
            throw "Unexpected APK hash for $($entry.Name)."
        }
        Copy-Item -LiteralPath $entry.Path -Destination (Join-Path $stage $entry.Name)
    }
    if ($WazeCandidateApk) {
        $badging = & $Aapt2 dump badging $WazeCandidateApk
        if ($LASTEXITCODE -ne 0 -or -not ($badging -match "^package: name='com\.waze' versionCode='1030754' versionName='5\.28\.5\.0'")) {
            throw 'WazeCandidateApk must be the patched Waze 5.28.5.0 APK.'
        }
        $payload = Join-Path $stage 'nemotron-waze-aa-5.28.5.0.apk'
        Copy-Item -LiteralPath $WazeCandidateApk -Destination $payload
        $wazeHash = (Get-FileHash -LiteralPath $payload -Algorithm SHA256).Hash.ToLowerInvariant()
        if ($wazeHash -eq '1f750512e91edc28e0eccd9ee939068369aa9e397298296c7bc05687856ac094') {
            throw 'WazeCandidateApk is the original APK. Use the output from the toolbar patch builder.'
        }
        [IO.File]::WriteAllText((Join-Path $stage 'nemotron-waze-aa-5.28.5.0.sha256'), "$wazeHash`n")
    }
    $null = [System.Reflection.Assembly]::LoadWithPartialName('System.IO.Compression.FileSystem')
    [System.IO.Compression.ZipFile]::CreateFromDirectory($stage, $pendingZip, [System.IO.Compression.CompressionLevel]::NoCompression, $false)
    if (Test-Path -LiteralPath $OutputZip -PathType Leaf) {
        [System.IO.File]::Replace($pendingZip, $OutputZip, $previousZip)
    } else {
        [System.IO.File]::Move($pendingZip, $OutputZip)
    }
} finally {
    if ((Resolve-Path -LiteralPath $stage).ProviderPath -eq $stage) {
        Remove-Item -LiteralPath $stage -Recurse -Force
    }
    if (Test-Path -LiteralPath $pendingZip) { Remove-Item -LiteralPath $pendingZip -Force }
    if (Test-Path -LiteralPath $previousZip) { Remove-Item -LiteralPath $previousZip -Force }
}
Write-Output $OutputZip
