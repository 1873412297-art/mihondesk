param(
    [Parameter(Mandatory)][string]$Version,
    [string]$ReleaseRoot,
    [string]$OutputDirectory,
    # Release notes embedded in latest.json; defaults to docs/desktop-release-notes-<version>.md when present.
    [string]$NotesFile
)
$ErrorActionPreference = 'Stop'
. (Join-Path $PSScriptRoot 'runtime-fingerprint.ps1')

# The Windows release is uploaded by hand, so the uploaded file set is defined here rather than by
# `assembleWindowsRelease` (whose SHA256SUMS.txt deliberately covers the whole app-image tree so the
# local build can be checked in full). Two consumers constrain the uploaded form:
#   * the in-app updater requires a SHA256SUMS.txt with exactly one entry for the asset it downloads,
#     and only the three installer/portable artifacts plus the two version files are ever uploaded;
#   * the release checklist requires the manifest to list nothing but the uploaded files.
#   * latest.json (schema 1) lets the updater find the release without the rate-limited REST API; its
#     assets are exactly the SHA256SUMS.txt entries (the macOS job adds the DMG to both).
#   * the layered portable delta (...-portable-app.zip, the portable layout without runtime/) carries an
#     additive "runtimeSha256" in latest.json: portable builds that verify their runtime/ against it download
#     only the app layer; every other reader ignores the field and the asset (docs/WINDOWS_RELEASE.md).
# The installer EXE stays: every installed build up to 0.5.5 only recognises the .exe asset for
# in-app updates (0.5.6 is the first that prefers the MSI), so dropping it would strand them.
# Keep this set in sync with scripts/verify-release-assets.ps1.

if (-not $ReleaseRoot) {
    $ReleaseRoot = Join-Path (Split-Path -Parent $PSScriptRoot) "desktop-app/build/releases/$Version"
}
if (-not $OutputDirectory) {
    $OutputDirectory = Join-Path (Split-Path -Parent $PSScriptRoot) "build/release-upload-$Version"
}

$artifacts = @(
    "mihondesk-$Version.msi",
    "mihondesk-$Version.exe",
    "mihondesk-$Version-windows-x64-portable.zip",
    "mihondesk-$Version-windows-x64-portable-app.zip"
)
$appLayerName = "mihondesk-$Version-windows-x64-portable-app.zip"
$support = @('desktop-version.txt', 'mihon-build-info.properties')

if (-not (Test-Path -LiteralPath $ReleaseRoot)) {
    throw "Release directory not found: $ReleaseRoot (run :desktop-app:assembleWindowsRelease first)"
}

$missing = @($artifacts + $support | Where-Object {
    -not (Test-Path -LiteralPath (Join-Path $ReleaseRoot $_))
})
if ($missing.Count -gt 0) {
    throw "Missing release file(s) in ${ReleaseRoot}: $($missing -join ', ')"
}

# Refuse to stage a package set that does not describe the version being released.
$declared = (Get-Content -LiteralPath (Join-Path $ReleaseRoot 'desktop-version.txt') -Raw).Trim()
if ($declared -ne $Version) {
    throw "desktop-version.txt in ${ReleaseRoot} says '$declared' but '$Version' was requested"
}
$buildInfo = Get-Content -LiteralPath (Join-Path $ReleaseRoot 'mihon-build-info.properties') -Raw
if ($buildInfo -notmatch "(?m)^version=$([regex]::Escape($Version))\s*$") {
    throw "mihon-build-info.properties in ${ReleaseRoot} does not record version=$Version"
}

# The app-layer delta must be the image minus runtime/ and declare the fingerprint of the image's runtime/.
$image = Join-Path $ReleaseRoot 'app-image/Mihondesk'
$imageInfo = Join-Path $image 'app/mihon-image.properties'
if (-not (Test-Path -LiteralPath $imageInfo)) { throw "Missing $imageInfo (built before runtime fingerprints?)" }
$runtimeSha256 = Get-DeclaredRuntimeFingerprint ([IO.File]::ReadAllText($imageInfo))
if (-not $runtimeSha256) { throw "$imageInfo does not record runtimeSha256" }
$computedRuntime = Get-RuntimeFingerprint (Join-Path $image 'runtime')
if ($computedRuntime -ne $runtimeSha256) { throw "Image runtime fingerprint $computedRuntime differs from the declared $runtimeSha256" }
Add-Type -AssemblyName System.IO.Compression.FileSystem
$layerZip = [IO.Compression.ZipFile]::OpenRead((Resolve-Path -LiteralPath (Join-Path $ReleaseRoot $appLayerName)).Path)
try {
    $entries = @($layerZip.Entries | ForEach-Object { $_.FullName.Replace('\', '/').TrimEnd('/') })
    if (@($entries | Where-Object { $_ -match '^Mihondesk/runtime(/|$)' }).Count -gt 0) { throw "$appLayerName must not contain runtime/" }
    if ('Mihondesk/Mihondesk.exe' -notin $entries) { throw "$appLayerName has no Mihondesk/Mihondesk.exe" }
    $infoEntry = $layerZip.Entries | Where-Object { $_.FullName.Replace('\', '/') -eq 'Mihondesk/app/mihon-image.properties' } | Select-Object -First 1
    if (-not $infoEntry) { throw "$appLayerName has no app/mihon-image.properties" }
    $reader = [IO.StreamReader]::new($infoEntry.Open())
    try { $layerRuntime = Get-DeclaredRuntimeFingerprint $reader.ReadToEnd() } finally { $reader.Dispose() }
    if ($layerRuntime -ne $runtimeSha256) { throw "$appLayerName declares runtime $layerRuntime, the image has $runtimeSha256" }
} finally { $layerZip.Dispose() }

if (Test-Path -LiteralPath $OutputDirectory) {
    Remove-Item -LiteralPath $OutputDirectory -Recurse -Force
}
New-Item -ItemType Directory -Path $OutputDirectory | Out-Null

# Sorted so the manifest order is stable between releases; CRLF and no BOM, matching the uploaded
# files of the previous releases (the updater trims each line before matching).
$uploaded = @($artifacts + $support | Sort-Object)
foreach ($name in $uploaded) {
    Copy-Item -LiteralPath (Join-Path $ReleaseRoot $name) -Destination (Join-Path $OutputDirectory $name)
}

$lines = $uploaded | ForEach-Object {
    $hash = (Get-FileHash -LiteralPath (Join-Path $OutputDirectory $_) -Algorithm SHA256).Hash.ToLowerInvariant()
    "$hash  $_"
}
Set-Content -LiteralPath (Join-Path $OutputDirectory 'SHA256SUMS.txt') -Value $lines -Encoding ascii

if (-not $NotesFile) {
    $NotesFile = Join-Path (Split-Path -Parent $PSScriptRoot) "docs/desktop-release-notes-$Version.md"
}
$notes = if (Test-Path -LiteralPath $NotesFile) {
    [IO.File]::ReadAllText((Resolve-Path -LiteralPath $NotesFile).Path, [Text.Encoding]::UTF8).Trim()
} else { '' }
$feedAssets = @($uploaded | ForEach-Object {
    $path = Join-Path $OutputDirectory $_
    $entry = [ordered]@{
        name = $_
        size = [long](Get-Item -LiteralPath $path).Length
        sha256 = (Get-FileHash -LiteralPath $path -Algorithm SHA256).Hash.ToLowerInvariant()
    }
    if ($_ -eq $appLayerName) { $entry.runtimeSha256 = $runtimeSha256 }
    $entry
})
$feed = [ordered]@{
    schemaVersion = 1
    version = $Version
    tag = "v$Version"
    notes = $notes
    assets = $feedAssets
}
[IO.File]::WriteAllText(
    (Join-Path $OutputDirectory 'latest.json'),
    ($feed | ConvertTo-Json -Depth 5),
    (New-Object Text.UTF8Encoding($false))
)

Write-Host "Staged in ${OutputDirectory}:"
foreach ($name in $uploaded) { Write-Host "  $name" }
Write-Host "  SHA256SUMS.txt ($($uploaded.Count) entries)"
Write-Host "  latest.json (schema 1, $($uploaded.Count) assets)"
Write-Host ''
Write-Host "Upload these $($uploaded.Count + 2) files to the release, then run:"
Write-Host "  scripts/verify-release-assets.ps1 -Tag v$Version"
