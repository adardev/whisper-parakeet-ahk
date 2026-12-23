param(
    [Parameter(Mandatory = $true)][string]$StockApk,
    [Parameter(Mandatory = $true)][string]$RebuiltApk,
    [Parameter(Mandatory = $true)][string]$UnsignedApk
)

$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.IO.Compression.FileSystem
$stock = [IO.Compression.ZipFile]::OpenRead($StockApk)
try {
    $rebuilt = [IO.Compression.ZipFile]::OpenRead($RebuiltApk)
    try {
        $dexNames = @('classes5.dex', 'classes7.dex')
        $dexes = @{}
        foreach ($dexName in $dexNames) {
            $dex = $rebuilt.GetEntry($dexName)
            if ($null -ne $dex) { $dexes[$dexName] = $dex }
        }
        if ($dexes.Count -eq 0) { throw 'Rebuilt APK has no modified Waze dex files.' }
        $output = [IO.Compression.ZipFile]::Open($UnsignedApk, [IO.Compression.ZipArchiveMode]::Create)
        try {
            foreach ($entry in $stock.Entries) {
                if ($entry.FullName -match '^META-INF/([^/]+\.(SF|RSA|DSA|EC)|MANIFEST\.MF)$') { continue }
                $compression = if ($entry.Length -eq $entry.CompressedLength) {
                    [IO.Compression.CompressionLevel]::NoCompression
                } else {
                    [IO.Compression.CompressionLevel]::Fastest
                }
                $target = $output.CreateEntry($entry.FullName, $compression)
                $source = if ($dexes.ContainsKey($entry.FullName)) { $dexes[$entry.FullName] } else { $entry }
                $reader = $source.Open()
                try {
                    $writer = $target.Open()
                    try { $reader.CopyTo($writer) } finally { $writer.Dispose() }
                } finally { $reader.Dispose() }
            }
        } finally { $output.Dispose() }
    } finally { $rebuilt.Dispose() }
} finally { $stock.Dispose() }
