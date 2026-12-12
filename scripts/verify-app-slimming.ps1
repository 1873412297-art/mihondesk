# Proves the Windows image's slimmed jars (desktop-app/build.gradle.kts, AppSlimming) still hold everything the
# image can load: sqlite-jdbc and JNA keep exactly their Windows x64 natives, and every Material icon class that
# any class in app/ references exists in some jar. Independent of the Gradle code that does the slimming.
param([Parameter(Mandatory)][string]$ImagePath)
$ErrorActionPreference = 'Stop'
Set-StrictMode -Version Latest
Add-Type -AssemblyName System.IO.Compression.FileSystem

$app = Join-Path $ImagePath 'app'
if (-not (Test-Path -LiteralPath $app -PathType Container)) { throw "Application directory not found: $app" }
$jars = @(Get-ChildItem -LiteralPath $app -Filter '*.jar' -File | Sort-Object Name)
$failures = [System.Collections.Generic.List[string]]::new()

function Get-SingleJar([string]$Pattern) {
    $match = @($jars | Where-Object { $_.Name -match $Pattern })
    if ($match.Count -ne 1) { throw "Expected one jar matching $Pattern, found $($match.Count)" }
    return $match[0]
}

function Test-Natives([System.IO.FileInfo]$Jar, [regex]$NativePath, [string]$Required) {
    $zip = [System.IO.Compression.ZipFile]::OpenRead($Jar.FullName)
    try {
        $natives = @($zip.Entries | Where-Object { $_.FullName -match $NativePath -and $_.Length -gt 0 } | ForEach-Object FullName)
    } finally { $zip.Dispose() }
    if ($natives -notcontains $Required) { $failures.Add("$($Jar.Name): missing $Required") }
    foreach ($extra in $natives | Where-Object { $_ -ne $Required }) { $failures.Add("$($Jar.Name): foreign native $extra") }
}

Test-Natives (Get-SingleJar '^sqlite-jdbc-\d') '^org/sqlite/native/.+/[^/]+$' 'org/sqlite/native/Windows/x86_64/sqlitejdbc.dll'
Test-Natives (Get-SingleJar '^jna-\d') '^com/sun/jna/[a-z0-9]+-[a-z0-9-]+/[^/]+$' 'com/sun/jna/win32-x86-64/jnidispatch.dll'

$classes = [System.Collections.Generic.HashSet[string]]::new()
$referenced = [System.Collections.Generic.HashSet[string]]::new()
$latin1 = [System.Text.Encoding]::GetEncoding(28591)
$prefix = 'androidx/compose/material/icons/'
$iconPackage = [regex]'^androidx/compose/material/icons/(automirrored/)?(filled|outlined|rounded|sharp|twotone)/[^/]+$'
$reference = [regex]'androidx/compose/material/icons/[A-Za-z0-9_/$]+'
foreach ($jar in $jars) {
    $zip = [System.IO.Compression.ZipFile]::OpenRead($jar.FullName)
    try {
        foreach ($entry in $zip.Entries) {
            if (-not $entry.FullName.EndsWith('.class')) { continue }
            [void]$classes.Add($entry.FullName.Substring(0, $entry.FullName.Length - 6))
            $stream = $entry.Open()
            try {
                $buffer = [System.IO.MemoryStream]::new()
                $stream.CopyTo($buffer)
            } finally { $stream.Dispose() }
            $text = $latin1.GetString($buffer.ToArray())
            if ($text.IndexOf($prefix, [StringComparison]::Ordinal) -lt 0) { continue }
            foreach ($match in $reference.Matches($text)) {
                if ($iconPackage.IsMatch($match.Value)) { [void]$referenced.Add($match.Value) }
            }
        }
    } finally { $zip.Dispose() }
}
foreach ($name in $referenced) {
    if (-not $classes.Contains($name)) { $failures.Add("Referenced icon class missing from the image: $name") }
}
$newline = [Environment]::NewLine
if ($failures.Count -gt 0) { throw ('App slimming check failed:' + $newline + ($failures -join $newline)) }
Write-Host "App slimming check passed: $($referenced.Count) referenced icon classes present, Windows x64 natives only."
