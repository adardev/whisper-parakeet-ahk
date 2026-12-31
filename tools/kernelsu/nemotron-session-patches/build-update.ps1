param(
    [Parameter(Mandatory = $true)][string]$CandidateApk,
    [Parameter(Mandatory = $true)][string]$SettingsCandidateApk,
    [Parameter(Mandatory = $true)][string]$DialerCandidateApk,
    [string]$AndroidAutoCandidateApk = (Join-Path $PSScriptRoot '..\..\..\artifacts\android-auto-rail\android-auto-rail-candidate.apk'),
    [string]$AndroidAutoManifestPath,
    [string]$OutputZip = (Join-Path $env:TEMP 'nemotron-session-patches-v1.12.5.zip'),
    [string]$CoreApk,
    [Parameter(Mandatory = $true)][string]$WazeCandidateApk,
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
$expected = '6dfa729aa46105b7aabddab3c40d25e7d2d2265a2937ba4a308434b894816fb6'
$actual = (Get-FileHash -LiteralPath $CandidateApk -Algorithm SHA256).Hash.ToLowerInvariant()
if ($actual -ne $expected) { throw "Candidate hash mismatch: $actual" }
$settingsExpected = '6da67d4c61ce2c8db9b52034c58dbba284ebdab195bf8834f9203c9e94fb0f0f'
$settingsActual = (Get-FileHash -LiteralPath $SettingsCandidateApk -Algorithm SHA256).Hash.ToLowerInvariant()
if ($settingsActual -ne $settingsExpected) { throw "Settings candidate hash mismatch: $settingsActual" }
$dialerExpected = 'f90284b44047fb60817cb2911fbb3cb1aba9ee009fa272db920827b8793e60e5'
$dialerActual = (Get-FileHash -LiteralPath $DialerCandidateApk -Algorithm SHA256).Hash.ToLowerInvariant()
if ($dialerActual -ne $dialerExpected) { throw "Samsung Phone candidate hash mismatch: $dialerActual" }
if (-not $AndroidAutoManifestPath) { $AndroidAutoManifestPath = "$AndroidAutoCandidateApk.manifest" }
if (-not (Test-Path -LiteralPath $AndroidAutoManifestPath -PathType Leaf)) { throw "Android Auto candidate manifest missing: $AndroidAutoManifestPath" }
$androidAutoManifest = Get-Content -LiteralPath $AndroidAutoManifestPath -Raw
if ($androidAutoManifest -notmatch '(?m)^stock_sha256=([0-9a-f]{64})\s*$' -or $androidAutoManifest -notmatch '(?m)^candidate_sha256=([0-9a-f]{64})\s*$') {
    throw 'Android Auto candidate manifest is malformed.'
}
$androidAutoExpected = [regex]::Match($androidAutoManifest, '(?m)^candidate_sha256=([0-9a-f]{64})\s*$').Groups[1].Value
$androidAutoActual = (Get-FileHash -LiteralPath $AndroidAutoCandidateApk -Algorithm SHA256).Hash.ToLowerInvariant()
if ($androidAutoActual -ne $androidAutoExpected) { throw "Android Auto candidate hash mismatch: $androidAutoActual" }
foreach ($name in @('boot-completed.sh','service.sh','session-mount-watchdog.sh','auto-freeze-watchdog.sh','oneui-control.sh','honeyboard-control.sh','waze-control.sh','fit3-plugin-routine-control.sh','dialer-control.sh','android-auto-rail-control.sh','dns-enforcer.sh','immersive-status-policy.sh','nemotron-root-actions.sh','hotinstall.sh','customize.sh')) {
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
    foreach ($name in @('module.prop','boot-completed.sh','service.sh','session-mount-watchdog.sh','auto-freeze-watchdog.sh','oneui-control.sh','honeyboard-control.sh','waze-control.sh','fit3-plugin-routine-control.sh','dialer-control.sh','android-auto-rail-control.sh','dns-enforcer.sh','immersive-status-policy.sh','immersive-status-watchdog.sh','nemotron-root-actions.sh','install-update.sh','customize.sh','hotinstall.sh')) {
        Copy-Item -LiteralPath (Join-Path $module $name) -Destination $stage
    }
    Copy-Item -LiteralPath (Join-Path $PSScriptRoot '..\settings-app-filter\control.sh') -Destination (Join-Path $stage 'settings-app-filter-control.sh')
    Copy-Item -LiteralPath $CandidateApk -Destination (Join-Path $stage 'nemotron-oneui-home-root-candidate-home100ms.apk')
    Copy-Item -LiteralPath $SettingsCandidateApk -Destination (Join-Path $stage 'nemotron-settings-app-filter-v2-private-dns-lock.apk')
    Copy-Item -LiteralPath $DialerCandidateApk -Destination (Join-Path $stage 'nemotron-samsung-dialer-fullscreen.apk')
    Copy-Item -LiteralPath $AndroidAutoCandidateApk -Destination (Join-Path $stage 'nemotron-aa-rail-candidate.apk')
    Copy-Item -LiteralPath $AndroidAutoManifestPath -Destination (Join-Path $stage 'nemotron-aa-rail-candidate.apk.manifest')
    Copy-Item -LiteralPath (Join-Path $module 'core-package.sh') -Destination $stage
    if ($CoreApk) {
        Copy-Item -LiteralPath (Join-Path $module 'action.sh') -Destination $stage
        Copy-Item -LiteralPath (Join-Path $module 'core-launcher.sh') -Destination $stage
        $managedProp = @(
            'id=nemotron-session-patches'
            'name=Nemotron'
            'version=1.12.5'
            'versionCode=34'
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
        $manifestInput = "$WazeCandidateApk.manifest"
        if (-not (Test-Path -LiteralPath $manifestInput)) { throw 'WazeCandidateApk.manifest is required and must describe the exact stock base APK used by the structural builder.' }
        $manifest = Get-Content -LiteralPath $manifestInput -Raw
        if ($manifest -notmatch '(?m)^stock_sha256=([0-9a-f]{64})\s*$' -or $manifest -notmatch '(?m)^candidate_sha256=([0-9a-f]{64})\s*$') {
            throw 'Waze candidate manifest is malformed.'
        }
        $manifestStockHash = [regex]::Match($manifest, '(?m)^stock_sha256=([0-9a-f]{64})\s*$').Groups[1].Value
        $manifestCandidateHash = [regex]::Match($manifest, '(?m)^candidate_sha256=([0-9a-f]{64})\s*$').Groups[1].Value
        $actualCandidateHash = (Get-FileHash -LiteralPath $WazeCandidateApk -Algorithm SHA256).Hash.ToLowerInvariant()
        if ($actualCandidateHash -ne $manifestCandidateHash) { throw 'Waze candidate APK does not match its manifest.' }
        $payload = Join-Path $stage 'nemotron-waze-aa-candidate.apk'
        Copy-Item -LiteralPath $WazeCandidateApk -Destination $payload
        Copy-Item -LiteralPath $manifestInput -Destination (Join-Path $stage 'nemotron-waze-aa.manifest')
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
