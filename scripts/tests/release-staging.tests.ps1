[CmdletBinding()]
param()
$ErrorActionPreference = 'Stop'
# Smoke test for scripts/stage-release-upload.ps1: a synthetic release directory (no Gradle build needed)
# must stage the full file set, a manifest and a latest.json whose app-layer entry carries runtimeSha256;
# an app layer that ships runtime/ or was built for another runtime must be refused.
$repository = [IO.Path]::GetFullPath((Join-Path $PSScriptRoot '../..'))
. (Join-Path $repository 'scripts/runtime-fingerprint.ps1')
$root = Join-Path $repository ('build/release-staging-tests-' + [Guid]::NewGuid().ToString('N'))
$version = '9.9.9'
$failures = 0
function New-Release([string]$Name, [string]$DeclaredRuntime = '', [switch]$RuntimeInLayer) {
    $release = Join-Path $root "$Name/release"
    $image = Join-Path $release 'app-image/Mihondesk'
    New-Item -ItemType Directory -Path (Join-Path $image 'runtime/lib'),(Join-Path $image 'app') -Force | Out-Null
    [IO.File]::WriteAllText((Join-Path $image 'runtime/release'), 'JAVA_VERSION="21"')
    [IO.File]::WriteAllText((Join-Path $image 'runtime/lib/modules'), 'modules')
    [IO.File]::WriteAllText((Join-Path $image 'Mihondesk.exe'), 'launcher')
    $runtime = if ($DeclaredRuntime) { $DeclaredRuntime } else { Get-RuntimeFingerprint (Join-Path $image 'runtime') }
    [IO.File]::WriteAllText((Join-Path $image 'app/mihon-image.properties'), "version=$version`nruntimeSha256=$runtime`n")
    foreach ($file in @("mihondesk-$version.msi", "mihondesk-$version.exe", "mihondesk-$version-windows-x64-portable.zip")) {
        [IO.File]::WriteAllText((Join-Path $release $file), "payload $file")
    }
    [IO.File]::WriteAllText((Join-Path $release 'desktop-version.txt'), $version)
    [IO.File]::WriteAllText((Join-Path $release 'mihon-build-info.properties'), "version=$version`nrevision=0`ndirty=false`n")
    $layer = Join-Path $root "$Name/layer/Mihondesk"
    New-Item -ItemType Directory -Path (Join-Path $layer 'app') -Force | Out-Null
    Copy-Item -LiteralPath (Join-Path $image 'Mihondesk.exe') -Destination $layer
    Copy-Item -LiteralPath (Join-Path $image 'app/mihon-image.properties') -Destination (Join-Path $layer 'app')
    if ($RuntimeInLayer) { Copy-Item -LiteralPath (Join-Path $image 'runtime') -Destination $layer -Recurse }
    Compress-Archive -LiteralPath $layer -DestinationPath (Join-Path $release "mihondesk-$version-windows-x64-portable-app.zip")
    return @{ Release = $release; Output = Join-Path $root "$Name/upload"; Runtime = (Get-RuntimeFingerprint (Join-Path $image 'runtime')) }
}
function Test-Case([string]$Name, [scriptblock]$Action) {
    try { & $Action; Write-Output "PASS: $Name" } catch { $script:failures++; Write-Output "FAIL: $Name : $($_.Exception.Message)" }
}
function Invoke-Stage($Fixture) {
    & (Join-Path $repository 'scripts/stage-release-upload.ps1') -Version $version -ReleaseRoot $Fixture.Release -OutputDirectory $Fixture.Output -NotesFile (Join-Path $root 'none.md') | Out-Null
}
try {
    New-Item -ItemType Directory -Path $root | Out-Null
    Test-Case 'stages the app layer with its runtime fingerprint' {
        $fixture = New-Release 'good'
        Invoke-Stage $fixture
        $feed = [IO.File]::ReadAllText((Join-Path $fixture.Output 'latest.json')) | ConvertFrom-Json
        $layer = @($feed.assets | Where-Object { $_.name -eq "mihondesk-$version-windows-x64-portable-app.zip" })
        if ($layer.Count -ne 1 -or $layer[0].runtimeSha256 -ne $fixture.Runtime) { throw 'latest.json lacks the app-layer runtimeSha256' }
        if (@($feed.assets | Where-Object { $_.PSObject.Properties['runtimeSha256'] }).Count -ne 1) { throw 'runtimeSha256 leaked onto another asset' }
        $sums = @(Get-Content -LiteralPath (Join-Path $fixture.Output 'SHA256SUMS.txt'))
        if ($sums.Count -ne 6 -or -not ($sums -match 'portable-app\.zip$')) { throw "Unexpected manifest: $($sums -join '; ')" }
        foreach ($item in $feed.assets) {
            $actual = (Get-FileHash -LiteralPath (Join-Path $fixture.Output $item.name)).Hash.ToLowerInvariant()
            if ($actual -ne $item.sha256) { throw "latest.json hash differs for $($item.name)" }
        }
    }
    Test-Case 'refuses an app layer that ships runtime/' {
        $fixture = New-Release 'runtime-in-layer' -RuntimeInLayer
        $caught = $null; try { Invoke-Stage $fixture } catch { $caught = $_.Exception.Message }
        if ($caught -notmatch 'must not contain runtime') { throw "Expected refusal, got: $caught" }
    }
    Test-Case 'refuses an image whose declared runtime fingerprint is wrong' {
        $fixture = New-Release 'wrong-runtime' ('d' * 64)
        $caught = $null; try { Invoke-Stage $fixture } catch { $caught = $_.Exception.Message }
        if ($caught -notmatch 'differs from the declared') { throw "Expected refusal, got: $caught" }
    }
} finally {
    if (Test-Path -LiteralPath $root) { Remove-Item -LiteralPath $root -Recurse -Force }
}
if ($failures -gt 0) { throw "$failures release staging test(s) failed" }
