param(
    [Parameter(Mandatory = $true)][string]$InputApk,
    [Parameter(Mandatory = $true)][string]$OutputApk,
    [string]$ApktoolJar = "$env:USERPROFILE\work\patch-maintenance-toolchain-20261221\apktool_2.12.1.jar",
    [string]$BuildTools = "$env:USERPROFILE\work\patch-maintenance-toolchain-20261221\android-build-tools\android-16"
)

$ErrorActionPreference = 'Stop'
$java = 'C:\Program Files\JetBrains\IntelliJ IDEA 2026.2.0.1\jbr\bin\java.exe'
$env:JAVA_HOME = Split-Path -Parent (Split-Path -Parent $java)
$keyStore = "$env:USERPROFILE\.android\debug.keystore"
foreach ($path in @($InputApk, $ApktoolJar, $java, $keyStore, "$BuildTools\zipalign.exe", "$BuildTools\apksigner.bat")) {
    if (-not (Test-Path -LiteralPath $path)) { throw "Required input missing: $path" }
}
$InputApk = (Resolve-Path -LiteralPath $InputApk).Path
$OutputApk = $ExecutionContext.SessionState.Path.GetUnresolvedProviderPathFromPSPath($OutputApk)
$root = Join-Path (Split-Path -Parent $OutputApk) ('waze-aa-structural-' + [guid]::NewGuid().ToString('N'))
$decoded = Join-Path $root 'decoded'
$rebuilt = Join-Path $root 'rebuilt.apk'
$unsigned = Join-Path $root 'merged.apk'
$aligned = Join-Path $root 'aligned.apk'
$stockHash = (Get-FileHash -LiteralPath $InputApk -Algorithm SHA256).Hash.ToLowerInvariant()
New-Item -ItemType Directory -Path $root | Out-Null
& $java -Xmx1200m -XX:ActiveProcessorCount=3 -jar $ApktoolJar d -r -f -o $decoded $InputApk
if ($LASTEXITCODE -ne 0) { throw 'Apktool decode failed.' }

function Replace-Once([string]$Text, [string]$Old, [string]$New, [string]$Name) {
    $index = $Text.IndexOf($Old, [StringComparison]::Ordinal)
    if ($index -lt 0) { throw "Unsupported Waze layout: missing $Name." }
    if ($Text.IndexOf($Old, $index + $Old.Length, [StringComparison]::Ordinal) -ge 0) { throw "Ambiguous Waze layout at $Name." }
    return $Text.Substring(0, $index) + $New + $Text.Substring($index + $Old.Length)
}

# Find classes by the callback and template behavior. Waze may move or rename
# these classes and dex files between releases without changing the structure.
$smaliFiles = Get-ChildItem -LiteralPath $decoded -Directory -Filter 'smali*' | ForEach-Object {
    Get-ChildItem -LiteralPath $_.FullName -Recurse -File -Filter '*.smali'
}
$toolbarMatches = @($smaliFiles | Where-Object {
    $text = [IO.File]::ReadAllText($_.FullName)
    $text.Contains('"onHomeClicked"') -and $text.Contains('"onSavedPlacesClicked"') -and
    $text.Contains('"onSearchClicked"') -and $text.Contains('"onSettingsClicked"')
})
if ($toolbarMatches.Count -ne 1) { throw "Unsupported Waze layout: expected one semantic map ActionStrip builder, found $($toolbarMatches.Count)." }
$toolbar = $toolbarMatches[0].FullName
$toolbarText = [IO.File]::ReadAllText($toolbar)
$ownerMatch = [regex]::Match($toolbarText, '(?m)^\.class\s+.*?\s(L[^;]+;)')
$signatureMatch = [regex]::Match($toolbarText, '(?m)^\.method public static \w+\(Landroidx/car/app/CarContext;[^\r\n]*\)Landroidx/car/app/model/ActionStrip;')
if (-not $ownerMatch.Success -or -not $signatureMatch.Success) { throw 'Unsupported Waze layout: callback-based map ActionStrip builder missing.' }
$owner = $ownerMatch.Groups[1].Value
$signature = $signatureMatch.Value
$methodName = [regex]::Match($signature, '^\.method public static (\w+)').Groups[1].Value
$start = $toolbarText.IndexOf($signature)
$end = $toolbarText.IndexOf('.end method', $start)
$method = $toolbarText.Substring($start, $end - $start)
$method = Replace-Once $method '    :goto_1' "    :goto_1`n    const/4 p2, 0x0" 'Home/Work action'
$method = Replace-Once $method '    :cond_7' "    :cond_7`n    goto :nemotron_search" 'Saved Places action'
$method = Replace-Once $method '    sget-object p2, Lcom/waze/design_components/b/d;->aj:' "    :nemotron_search`n    sget-object p2, Lcom/waze/design_components/b/d;->aj:" 'Search action'
$method = Replace-Once $method '    :cond_8' "    :cond_8`n    goto :cond_9" 'Settings action'
$toolbarText = $toolbarText.Substring(0, $start) + $method + $toolbarText.Substring($end)
[IO.File]::WriteAllText($toolbar, $toolbarText, [Text.UTF8Encoding]::new($false))

# Preserve Waze's existing map controls and pan listener, while emitting its
# fullscreen NavigationTemplate during the initial map/content state.
$screenMatches = @($smaliFiles | Where-Object {
    $text = [IO.File]::ReadAllText($_.FullName)
    $text.Contains('setPanModeListener') -and $text.Contains('setMapActionStrip') -and
    $text.Contains('MapWithContentTemplate$Builder') -and $text.Contains("$owner`->${methodName}(")
})
if ($screenMatches.Count -ne 1) { throw "Unsupported Waze layout: expected one map screen using the semantic builder, found $($screenMatches.Count)." }
$screen = $screenMatches[0].FullName
$screenText = [IO.File]::ReadAllText($screen)
$screenSignatureMatch = [regex]::Match($screenText, '(?m)^\.method private final (\w+)\((Lcom/waze/car_lib/[^;]+/v;)\)V')
if (-not $screenSignatureMatch.Success) { throw 'Unsupported Waze layout: map screen method signature changed.' }
$screenSignature = $screenSignatureMatch.Value
$screenModel = $screenSignatureMatch.Groups[2].Value
$contentModelMatch = [regex]::Match($screenText, [regex]::Escape("invoke-virtual/range {p1 .. p1}, $screenModel->b()") + '(Lcom/waze/[^;]+;)')
if (-not $contentModelMatch.Success) { throw 'Unsupported Waze layout: initial map/content model accessor changed.' }
$contentModel = $contentModelMatch.Groups[1].Value
$publishMatch = [regex]::Match($screenText, 'invoke-virtual \{v\d+, v\d+\}, (Lcom/waze/car_lib/screens/core/n;)->(\w+)\(Landroidx/car/app/model/Template;\)V')
if (-not $publishMatch.Success) { throw 'Unsupported Waze layout: template publisher changed.' }
$publishOwner = $publishMatch.Groups[1].Value
$publishMethod = $publishMatch.Groups[2].Value
$start = $screenText.IndexOf($screenSignature)
$end = $screenText.IndexOf('.end method', $start)
$method = $screenText.Substring($start, $end - $start)
$localsMatch = [regex]::Match($method, '(?m)^    \.locals (\d+)\r?$')
if (-not $localsMatch.Success) { throw 'Unsupported Waze layout: map screen does not declare local registers.' }
$scratchMap = [int]$localsMatch.Groups[1].Value
$scratchPan = $scratchMap + 1
$method = Replace-Once $method $localsMatch.Value "    .locals $($scratchMap + 2)" 'map screen scratch registers'
$pan = '    invoke-virtual {v1, v2}, Landroidx/car/app/navigation/model/MapController$Builder;->setPanModeListener(Landroidx/car/app/navigation/model/PanModeListener;)Landroidx/car/app/navigation/model/MapController$Builder;'
$method = Replace-Once $method $pan ($pan + "`n    move-object/from16 v$scratchPan, v2") 'pan-mode listener'
$map = '    invoke-virtual {v1, v3}, Landroidx/car/app/navigation/model/MapController$Builder;->setMapActionStrip(Landroidx/car/app/model/ActionStrip;)Landroidx/car/app/navigation/model/MapController$Builder;'
$method = Replace-Once $method $map ($map + "`n    move-object/from16 v$scratchMap, v3") 'map ActionStrip'
$callMatch = [regex]::Match($method, 'invoke-static/range \{v\d+ \.\. v\d+\}, ' + [regex]::Escape("$owner->$methodName(") + '[^\r\n]*ActionStrip;')
if (-not $callMatch.Success) { throw 'Unsupported Waze layout: startup ActionStrip call missing.' }
$callIndex = $callMatch.Index
$resultIndex = $method.IndexOf('    move-result-object v2', $callIndex)
if ($resultIndex -lt 0) { throw 'Unsupported Waze layout: startup ActionStrip result missing.' }
$insertAt = $resultIndex + '    move-result-object v2'.Length
$fullscreen = @'

    invoke-virtual/range {p1 .. p1}, __SCREEN_MODEL__->b()__CONTENT_MODEL__
    move-result-object v4
    if-eqz v4, :nemotron_keep_map_content
    new-instance v3, Landroidx/car/app/navigation/model/NavigationTemplate$Builder;
    invoke-direct {v3}, Landroidx/car/app/navigation/model/NavigationTemplate$Builder;-><init>()V
    invoke-virtual {v3, v2}, Landroidx/car/app/navigation/model/NavigationTemplate$Builder;->setActionStrip(Landroidx/car/app/model/ActionStrip;)Landroidx/car/app/navigation/model/NavigationTemplate$Builder;
    move-result-object v3
    move-object/from16 v14, __MAP_REGISTER__
    invoke-virtual {v3, v14}, Landroidx/car/app/navigation/model/NavigationTemplate$Builder;->setMapActionStrip(Landroidx/car/app/model/ActionStrip;)Landroidx/car/app/navigation/model/NavigationTemplate$Builder;
    move-result-object v3
    move-object/from16 v15, __PAN_REGISTER__
    invoke-virtual {v3, v15}, Landroidx/car/app/navigation/model/NavigationTemplate$Builder;->setPanModeListener(Landroidx/car/app/navigation/model/PanModeListener;)Landroidx/car/app/navigation/model/NavigationTemplate$Builder;
    move-result-object v3
    invoke-virtual {v3}, Landroidx/car/app/navigation/model/NavigationTemplate$Builder;->build()Landroidx/car/app/navigation/model/NavigationTemplate;
    move-result-object v3
    check-cast v3, Landroidx/car/app/model/Template;
    move-object/from16 v1, p0
    invoke-virtual {v1, v3}, __PUBLISH_OWNER__->__PUBLISH_METHOD__(Landroidx/car/app/model/Template;)V
    return-void
    :nemotron_keep_map_content
'@
$fullscreen = $fullscreen.Replace('__SCREEN_MODEL__', $screenModel).Replace('__CONTENT_MODEL__', $contentModel)
$fullscreen = $fullscreen.Replace('__MAP_REGISTER__', "v$scratchMap").Replace('__PAN_REGISTER__', "v$scratchPan")
$fullscreen = $fullscreen.Replace('__PUBLISH_OWNER__', $publishOwner).Replace('__PUBLISH_METHOD__', $publishMethod)
$method = $method.Insert($insertAt, $fullscreen)
$screenText = $screenText.Substring(0, $start) + $method + $screenText.Substring($end)
[IO.File]::WriteAllText($screen, $screenText, [Text.UTF8Encoding]::new($false))

# Android Auto supplies the projected app's day/night state through
# CarContext.isDarkMode(). On this phone the native Waze preference is already
# "On", but the car reports day mode and Waze renders its projected map light.
# Force the two Waze Android Auto theme consumers to dark while leaving Waze's
# phone UI and all other projected apps untouched.
$darkModeFiles = @($smaliFiles | Where-Object {
    [IO.File]::ReadAllText($_.FullName).Contains('Landroidx/car/app/CarContext;->isDarkMode()Z')
})
if ($darkModeFiles.Count -ne 2) { throw "Unsupported Waze Android Auto theme layout: expected two CarContext dark-mode consumers, found $($darkModeFiles.Count)." }
$patchedDarkCalls = 0
foreach ($file in $darkModeFiles) {
    $text = [IO.File]::ReadAllText($file.FullName)
    $pattern = '(?m)(invoke-virtual \{[^}]+\}, Landroidx/car/app/CarContext;->isDarkMode\(\)Z\r?\n(?:\s*\.line \d+\r?\n)*\s*)move-result (v\d+|p\d+)'
    $matches = [regex]::Matches($text, $pattern)
    if ($matches.Count -ne 1) { throw "Unsupported Waze theme consumer $($file.Name): expected exactly one dark-mode result, found $($matches.Count)." }
    $text = [regex]::Replace($text, $pattern, '$1const/4 $2, 0x1', 1)
    [IO.File]::WriteAllText($file.FullName, $text, [Text.UTF8Encoding]::new($false))
    $patchedDarkCalls += $matches.Count
}
if ($patchedDarkCalls -ne 2) { throw "Waze dark-mode patch was incomplete: patched $patchedDarkCalls consumers." }

& $java -Xmx1200m -XX:ActiveProcessorCount=3 -jar $ApktoolJar b $decoded -o $rebuilt
if ($LASTEXITCODE -ne 0) { throw 'Apktool build failed.' }
& (Join-Path $PSScriptRoot 'merge-waze-dex.ps1') -StockApk $InputApk -RebuiltApk $rebuilt -UnsignedApk $unsigned
& "$BuildTools\zipalign.exe" -f -P 16 4 $unsigned $aligned
if ($LASTEXITCODE -ne 0) { throw 'zipalign failed.' }
& "$BuildTools\apksigner.bat" sign --ks $keyStore --ks-pass pass:android --key-pass pass:android --ks-key-alias androiddebugkey --out $OutputApk $aligned
if ($LASTEXITCODE -ne 0) { throw 'APK signing failed.' }
& "$BuildTools\apksigner.bat" verify --verbose $OutputApk
if ($LASTEXITCODE -ne 0) { throw 'APK signature verification failed.' }
$candidateHash = (Get-FileHash -LiteralPath $OutputApk -Algorithm SHA256).Hash.ToLowerInvariant()
$manifestPath = "$OutputApk.manifest"
$manifestText = "stock_sha256=$stockHash`n" + "candidate_sha256=$candidateHash`n"
[IO.File]::WriteAllText($manifestPath, $manifestText, [Text.UTF8Encoding]::new($false))
Write-Output "Stock SHA256: $stockHash"
Write-Output "Patched SHA256: $candidateHash"
Write-Output "APK: $OutputApk"
Write-Output "Manifest: $manifestPath"
