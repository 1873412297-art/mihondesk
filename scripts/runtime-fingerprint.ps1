# Deterministic fingerprint of a packaged runtime/ tree. Same definition as
# desktop-app/src/main/kotlin/mihon/desktop/updates/RuntimeFingerprint.kt, the runtimeFingerprint() helper in
# desktop-app/build.gradle.kts and Get-RuntimeFingerprint in scripts/mihondesk-updater.ps1 (which stays
# self-contained because it is copied out of the app on its own): SHA-256 over the UTF-8 lines
# "<sha256 of file>  <relative/path>`n" of every regular file, sorted by ordinal path.
function Get-RuntimeFingerprint([Parameter(Mandatory)][string]$Directory) {
    if (-not (Test-Path -LiteralPath $Directory -PathType Container)) { throw "Runtime directory is missing: $Directory" }
    $base = [IO.Path]::GetFullPath($Directory).TrimEnd('\', '/')
    $files = [Collections.Generic.List[string]]::new()
    foreach ($file in [IO.Directory]::EnumerateFiles($base, '*', [IO.SearchOption]::AllDirectories)) {
        $files.Add($file.Substring($base.Length + 1).Replace('\', '/'))
    }
    if ($files.Count -eq 0) { throw "Runtime directory is empty: $Directory" }
    $files.Sort([StringComparer]::Ordinal)
    $manifest = [Text.StringBuilder]::new()
    foreach ($relative in $files) {
        $hash = (Get-FileHash -LiteralPath (Join-Path $base $relative) -Algorithm SHA256).Hash.ToLowerInvariant()
        [void]$manifest.Append($hash).Append('  ').Append($relative).Append("`n")
    }
    $digest = [Security.Cryptography.SHA256]::Create()
    try {
        return ([BitConverter]::ToString($digest.ComputeHash([Text.Encoding]::UTF8.GetBytes($manifest.ToString())))).Replace('-', '').ToLowerInvariant()
    } finally { $digest.Dispose() }
}

# runtimeSha256 recorded in an application image's app/mihon-image.properties ('' when absent).
function Get-DeclaredRuntimeFingerprint([Parameter(Mandatory)][string]$PropertiesText) {
    foreach ($line in $PropertiesText -split "`r?`n") {
        if ($line.Trim() -match '^runtimeSha256=([a-fA-F0-9]{64})$') { return $Matches[1].ToLowerInvariant() }
    }
    return ''
}
