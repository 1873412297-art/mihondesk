param(
    [string]$RunId = '',
    [Parameter(Mandatory)][string]$Sha,
    [Parameter(Mandatory)][string]$Version,
    [Parameter(Mandatory)][string]$Repository,
    [Parameter(Mandatory)][string]$Destination
)
$ErrorActionPreference = 'Stop'
. (Join-Path $PSScriptRoot 'runtime-fingerprint.ps1')

# Reuses the Windows application image that Build & Test packaged, ran through the packaged-reader
# verification and uploaded for this exact commit, so the release does not compile and jlink the same
# commit a second time. Any doubt - no CI run (skip_ci_check), artifact expired or missing, provenance
# mismatch - falls back to building from source: the script then reports reused=false instead of failing.
# The release keeps every packaging-side check (clean image, MSI gate, portable smoke, updater tests).

function Write-Outcome([bool]$Reused, [string]$Reason) {
    if ($Reused) { Write-Output "Reusing the CI-verified application image: $Reason" }
    else { Write-Output "::warning::Building from source instead of reusing the CI image: $Reason" }
    if ($env:GITHUB_OUTPUT) { Add-Content -LiteralPath $env:GITHUB_OUTPUT -Value "reused=$($Reused.ToString().ToLowerInvariant())" }
    if ($env:GITHUB_STEP_SUMMARY) { Add-Content -LiteralPath $env:GITHUB_STEP_SUMMARY -Value "Windows app image: $(if ($Reused) { 'reused from CI' } else { 'built from source' }) - $Reason" }
}
function Assert-ImageProvenance([string]$Image) {
    foreach ($required in @('Mihondesk.exe', 'app', 'runtime')) {
        if (-not (Test-Path -LiteralPath (Join-Path $Image $required))) { throw "image is missing $required" }
    }
    $infoPath = Join-Path $Image 'app/mihon-image.properties'
    if (-not (Test-Path -LiteralPath $infoPath)) { throw 'image has no app/mihon-image.properties' }
    $info = @{}
    foreach ($line in [IO.File]::ReadAllLines($infoPath)) { if ($line -match '^([A-Za-z0-9]+)=(.*)$') { $info[$Matches[1]] = $Matches[2].Trim() } }
    if ($info['version'] -cne $Version) { throw "image version is '$($info['version'])', not $Version" }
    if ($info['revision'] -cne $Sha) { throw "image revision is '$($info['revision'])', not $Sha" }
    if ($info['dirty'] -cne 'false') { throw 'image was built from a dirty checkout' }
    if ($info['gdriveConfigured'] -cne 'true') { throw 'image was built without the Google Drive client secret' }
    $declared = Get-DeclaredRuntimeFingerprint ([IO.File]::ReadAllText($infoPath))
    $actual = Get-RuntimeFingerprint (Join-Path $Image 'runtime')
    if (-not $declared -or $declared -ne $actual) { throw "runtime fingerprint $actual does not match the declared '$declared'" }
}

if ($Sha -notmatch '^[0-9a-f]{40}$') { throw "Not a commit SHA: $Sha" }
if (-not $RunId) { Write-Outcome $false 'no green Build & Test push run was recorded for this commit'; return }
if ($RunId -notmatch '^[0-9]+$') { throw "Not a run ID: $RunId" }
$name = "mihondesk-windows-app-image-$Sha"
$run = gh api "repos/$Repository/actions/runs/$RunId" | ConvertFrom-Json
if ($LASTEXITCODE -ne 0 -or $run.head_sha -cne $Sha -or $run.conclusion -cne 'success' -or $run.event -cne 'push' -or
    $run.head_branch -cne 'main' -or $run.path -cne '.github/workflows/build.yml') {
    $global:LASTEXITCODE = 0
    Write-Outcome $false "run $RunId is not a successful Build & Test push of $Sha on main"; return
}
$artifacts = gh api "repos/$Repository/actions/runs/$RunId/artifacts?name=$name" | ConvertFrom-Json
$artifact = @($artifacts.artifacts | Where-Object { $_.name -ceq $name -and -not $_.expired })
if ($LASTEXITCODE -ne 0 -or $artifact.Count -ne 1) {
    $global:LASTEXITCODE = 0
    Write-Outcome $false "run $RunId has no unexpired $name artifact"; return
}
$staging = Join-Path ([IO.Path]::GetTempPath()) ('mihondesk-ci-image-' + [Guid]::NewGuid().ToString('N'))
try {
    gh run download $RunId --repo $Repository --name $name --dir $staging
    if ($LASTEXITCODE -ne 0) { $global:LASTEXITCODE = 0; Write-Outcome $false "downloading $name failed"; return }
    try { Assert-ImageProvenance $staging }
    catch { Write-Outcome $false "artifact provenance check failed: $($_.Exception.Message)"; return }
    if (Test-Path -LiteralPath $Destination) { Remove-Item -LiteralPath $Destination -Recurse -Force }
    New-Item -ItemType Directory -Path (Split-Path -Parent $Destination) -Force | Out-Null
    Move-Item -LiteralPath $staging -Destination $Destination
    Write-Outcome $true "$name from run $RunId (revision, version, Drive client and runtime fingerprint verified)"
} finally {
    if (Test-Path -LiteralPath $staging) { Remove-Item -LiteralPath $staging -Recurse -Force }
}
