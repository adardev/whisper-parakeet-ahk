param(
    [Parameter(Mandatory = $true)] [string] $DecodedRoot
)

$ErrorActionPreference = 'Stop'
Set-StrictMode -Version Latest

$controller = Join-Path $DecodedRoot 'smali_classes2\com\android\settings\network\PrivateDnsPreferenceController.smali'
if (-not (Test-Path -LiteralPath $controller)) {
    throw "Private DNS controller not found: $controller"
}

$text = [IO.File]::ReadAllText($controller)
$signature = '.method public getAvailabilityStatus()I'
$start = $text.IndexOf($signature, [StringComparison]::Ordinal)
if ($start -lt 0) { throw 'PrivateDnsPreferenceController.getAvailabilityStatus() was not found.' }
$endMarker = '.end method'
$end = $text.IndexOf($endMarker, $start, [StringComparison]::Ordinal)
if ($end -lt 0) { throw 'Could not find the end of getAvailabilityStatus().' }
$end += $endMarker.Length

$existing = $text.Substring($start, $end - $start)
if ($existing.Contains('NEMOTRON_PRIVATE_DNS_LOCK')) {
    Write-Output "Private DNS preference already hidden: $controller"
    exit 0
}

$replacement = @'
.method public getAvailabilityStatus()I
    .locals 1
    # NEMOTRON_PRIVATE_DNS_LOCK: mark this preference unsupported so Settings omits it.
    const/4 v0, 0x3
    return v0
.end method
'@
$text = $text.Substring(0, $start) + $replacement + $text.Substring($end)
[IO.File]::WriteAllText($controller, $text, [Text.UTF8Encoding]::new($false))
Write-Output "Private DNS preference hidden in Settings: $controller"
