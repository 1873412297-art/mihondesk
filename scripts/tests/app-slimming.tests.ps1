# Exercises scripts/verify-app-slimming.ps1 on synthetic images: a correctly slimmed image passes; a foreign
# native, a missing Windows native or a referenced-but-pruned icon class fails.
$ErrorActionPreference = 'Stop'
Set-StrictMode -Version Latest
Add-Type -AssemblyName System.IO.Compression
Add-Type -AssemblyName System.IO.Compression.FileSystem
$verifier = Join-Path (Split-Path -Parent $PSScriptRoot) 'verify-app-slimming.ps1'
$root = Join-Path ([System.IO.Path]::GetTempPath()) ('mihon-slimming-' + [guid]::NewGuid().ToString('N'))

function New-Jar([string]$Path, [hashtable]$Entries) {
    $zip = [System.IO.Compression.ZipFile]::Open($Path, 'Create')
    try {
        foreach ($name in $Entries.Keys) {
            $writer = [System.IO.StreamWriter]::new($zip.CreateEntry($name).Open())
            try { $writer.Write([string]$Entries[$name]) } finally { $writer.Dispose() }
        }
    } finally { $zip.Dispose() }
}

function New-Image([string]$Name, [hashtable]$Sqlite, [hashtable]$Jna, [hashtable]$Icons) {
    $app = Join-Path $root "$Name/app"
    New-Item -ItemType Directory -Force $app | Out-Null
    New-Jar (Join-Path $app 'sqlite-jdbc-3.51.3.0-abc.jar') $Sqlite
    New-Jar (Join-Path $app 'jna-5.19.1-abc.jar') $Jna
    New-Jar (Join-Path $app 'material-icons-extended-desktop-1.7.3-abc.jar') $Icons
    New-Jar (Join-Path $app 'desktop-app-abc.jar') @{
        'mihon/desktop/Screen.class' = 'xx Landroidx/compose/material/icons/filled/SearchKt; androidx/compose/material/icons/Icons$Filled yy'
    }
    return Join-Path $root $Name
}

$goodSqlite = @{ 'org/sqlite/JDBC.class' = 'c'; 'org/sqlite/native/Windows/x86_64/sqlitejdbc.dll' = 'dll' }
$goodJna = @{ 'com/sun/jna/Native.class' = 'c'; 'com/sun/jna/win32-x86-64/jnidispatch.dll' = 'dll' }
$goodIcons = @{ 'androidx/compose/material/icons/filled/SearchKt.class' = 'icon'; 'META-INF/MANIFEST.MF' = 'm' }

function Assert-Verifier([string]$Image, [bool]$ShouldPass, [string]$Label, [string]$Expect = '') {
    $output = & pwsh -NoProfile -File $verifier -ImagePath $Image 2>&1 | Out-String
    $passed = $LASTEXITCODE -eq 0
    if ($passed -ne $ShouldPass -or ($Expect -and $output -notmatch [regex]::Escape($Expect))) {
        throw ("FAIL $Label (exit $LASTEXITCODE): " + $output)
    }
    $global:LASTEXITCODE = 0
    Write-Host "ok - $Label"
}

try {
    Assert-Verifier (New-Image 'good' $goodSqlite $goodJna $goodIcons) $true 'slimmed image passes'
    $linux = $goodSqlite.Clone(); $linux['org/sqlite/native/Linux/x86_64/libsqlitejdbc.so'] = 'so'
    Assert-Verifier (New-Image 'linux' $linux $goodJna $goodIcons) $false 'foreign sqlite native fails' 'Linux/x86_64'
    $darwin = $goodJna.Clone(); $darwin['com/sun/jna/darwin-aarch64/libjnidispatch.jnilib'] = 'lib'
    Assert-Verifier (New-Image 'darwin' $goodSqlite $darwin $goodIcons) $false 'foreign JNA native fails' 'darwin-aarch64'
    $noWin = @{ 'org/sqlite/JDBC.class' = 'c' }
    Assert-Verifier (New-Image 'nowin' $noWin $goodJna $goodIcons) $false 'missing Windows native fails' 'Windows/x86_64/sqlitejdbc.dll'
    $pruned = @{ 'androidx/compose/material/icons/filled/HomeKt.class' = 'icon' }
    Assert-Verifier (New-Image 'pruned' $goodSqlite $goodJna $pruned) $false 'pruned referenced icon fails' 'filled/SearchKt'
    Write-Host 'app-slimming tests: 5/5 passed'
} finally {
    Remove-Item -LiteralPath $root -Recurse -Force -ErrorAction SilentlyContinue
}
