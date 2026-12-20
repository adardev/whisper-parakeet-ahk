param(
    [Parameter(Mandatory = $true)][string]$StockApk,
    [Parameter(Mandatory = $true)][string]$RebuiltApk,
    [Parameter(Mandatory = $true)][string]$UnsignedApk
)

$ErrorActionPreference = 'Stop'
$stock = [IO.Compression.ZipFile]::OpenRead($StockApk)
try {
    $rebuilt = [IO.Compression.ZipFile]::OpenRead($RebuiltApk)
    try {
        $dex = $rebuilt.GetEntry('classes5.dex')
        if ($null -eq $dex) { throw 'Rebuilt APK has no classes5.dex.' }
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
                $source = if ($entry.FullName -ceq 'classes5.dex') { $dex } else { $entry }
                $reader = $source.Open()
                try {
                    $writer = $target.Open()
                    try { $reader.CopyTo($writer) } finally { $writer.Dispose() }
                } finally { $reader.Dispose() }
            }
        } finally { $output.Dispose() }
    } finally { $rebuilt.Dispose() }
} finally { $stock.Dispose() }
