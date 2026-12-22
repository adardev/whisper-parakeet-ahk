param(
  [Parameter(Mandatory=$true)][string]$Original,
  [Parameter(Mandatory=$true)][string]$Output,
  [Parameter(Mandatory=$true)][string]$Aapt2,
  [Parameter(Mandatory=$true)][string]$Zipalign,
  [Parameter(Mandatory=$true)][string]$ApksignerJar,
  [Parameter(Mandatory=$true)][string]$Java,
  [Parameter(Mandatory=$true)][string]$Keystore,
  [ValidateRange(1,127)][int]$ValueDp=1
)
$ErrorActionPreference='Stop'
foreach($path in @($Original,$Aapt2,$Zipalign,$ApksignerJar,$Java,$Keystore)) {
  if(-not (Test-Path -LiteralPath $path -PathType Leaf)) { throw "Missing build input: $path" }
}
$Original=(Resolve-Path -LiteralPath $Original).Path
$Output=[IO.Path]::GetFullPath($Output)
$manifest="$Output.manifest"
if(Test-Path -LiteralPath $Output) { throw "Output already exists: $Output" }
if(Test-Path -LiteralPath $manifest) { throw "Manifest already exists: $manifest" }
$parent=[IO.Path]::GetFullPath((Split-Path -Parent $Output))
New-Item -ItemType Directory -Path $parent -Force | Out-Null
$work=Join-Path $parent ('.android-auto-rail-build-'+[guid]::NewGuid().ToString('N'))
New-Item -ItemType Directory -Path $work | Out-Null
try {
  $unsigned=Join-Path $work 'rail-unsigned.apk'
  $aligned=Join-Path $work 'rail-aligned.apk'
  $signed=Join-Path $work 'rail-signed.apk'
  & (Join-Path $PSScriptRoot 'patch-resources.ps1') -Original $Original -Output $unsigned -ValueDp $ValueDp -Aapt2 $Aapt2
  & $Zipalign -f 4 $unsigned $aligned
  if($LASTEXITCODE -ne 0) { throw "zipalign failed ($LASTEXITCODE)." }
  & $Java -jar $ApksignerJar sign --ks $Keystore --ks-pass pass:android --out $signed $aligned
  if($LASTEXITCODE -ne 0) { throw "APK signing failed ($LASTEXITCODE)." }
  & $Java -jar $ApksignerJar verify $signed
  if($LASTEXITCODE -ne 0) { throw "APK signature verification failed ($LASTEXITCODE)." }
  $stockHash=(Get-FileHash -LiteralPath $Original -Algorithm SHA256).Hash.ToLowerInvariant()
  $candidateHash=(Get-FileHash -LiteralPath $signed -Algorithm SHA256).Hash.ToLowerInvariant()
  $manifestText="stock_sha256=$stockHash`ncandidate_sha256=$candidateHash`nvalue_dp=$ValueDp`n"
  $pendingManifest=Join-Path $work 'rail-candidate.apk.manifest'
  [IO.File]::WriteAllText($pendingManifest,$manifestText,[Text.UTF8Encoding]::new($false))
  Move-Item -LiteralPath $signed -Destination $Output
  Move-Item -LiteralPath $pendingManifest -Destination $manifest
  Write-Output "candidate=$Output"
  Write-Output "manifest=$manifest"
  Write-Output "stock_sha256=$stockHash"
  Write-Output "candidate_sha256=$candidateHash"
} finally {
  if(Test-Path -LiteralPath $work) {
    $resolvedWork=(Resolve-Path -LiteralPath $work).Path
    $workRoot=$parent.TrimEnd([char[]]@([IO.Path]::DirectorySeparatorChar,[IO.Path]::AltDirectorySeparatorChar))+[IO.Path]::DirectorySeparatorChar
    if(-not $resolvedWork.StartsWith($workRoot,[StringComparison]::OrdinalIgnoreCase)) { throw "Refusing to remove a build path outside $parent" }
    Remove-Item -LiteralPath $resolvedWork -Recurse -Force
  }
}
