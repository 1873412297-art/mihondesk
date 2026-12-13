# Requires: repo root as cwd. Runs static checks + desktop-app unit tests.
# Optional idle probe: pass -Probe
param(
  [switch]$Probe,
  [string]$ProbeName = "check-desktop-probe"
)
$ErrorActionPreference = "Stop"
Set-Location $PSScriptRoot\..
$env:JAVA_HOME = "$env:USERPROFILE\.gradle\jdks\jetbrains_s_r_o_-21-amd64-windows.2"
Write-Host "== spotlessCheck =="
.& .\gradlew.bat :desktop-app:spotlessCheck --console=plain
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
Write-Host "== detekt =="
.& .\gradlew.bat :desktop-app:detekt --console=plain
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
Write-Host "== checkFileLength =="
.& .\gradlew.bat checkFileLength --console=plain
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
Write-Host "== test =="
.& .\gradlew.bat :desktop-app:test --console=plain
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
if ($Probe) {
  Write-Host "== page transition probe ($ProbeName) =="
  & "$PSScriptRoot\page-transition\run_probe.ps1" -Name $ProbeName
  if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
}
Write-Host "check-desktop: OK"

