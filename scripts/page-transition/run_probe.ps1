param([string]$Name = "probe", [string]$Warmup = "1")
$ErrorActionPreference = "Continue"
Set-Location (Resolve-Path "$PSScriptRoot\..\..")
$env:JAVA_HOME = "$env:USERPROFILE\.gradle\jdks\jetbrains_s_r_o_-21-amd64-windows.2"
$d = Join-Path $PSScriptRoot "out"
New-Item -ItemType Directory -Force -Path $d | Out-Null
$out = Join-Path $d "$Name.jsonl"
if (Test-Path $out) { Remove-Item $out }
$env:MIHON_PAGE_TRANSITION_REPORT = $out
$env:MIHON_PAGE_TRANSITION_CYCLE = "1"
$env:MIHON_PAGE_TRANSITION_EXIT = "1"
if ($Warmup -eq "0") { $env:MIHON_STARTUP_WARMUP = "0" } else { Remove-Item Env:MIHON_STARTUP_WARMUP -ErrorAction SilentlyContinue }
& .\gradlew.bat :desktop-app:run --console=plain *> (Join-Path $d "$Name.log")
"exit=$LASTEXITCODE"
if (Test-Path $out) {
  Get-Content $out | ForEach-Object {
    $j = $_ | ConvertFrom-Json
    "{0,-16} {1,-8} f={2,3} p50={3,6:N2} p95={4,6:N2} max={5,7:N2} early={6,7:N2} late={7,7:N2}" -f $j.label,$j.visit,$j.frames,$j.p50Ms,$j.p95Ms,$j.maxMs,$j.earlyMaxMs,$j.lateMaxMs
  }
}
