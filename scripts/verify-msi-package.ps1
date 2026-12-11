param([Parameter(Mandatory)][string]$MsiPath)
$ErrorActionPreference = 'Stop'
$expectedVersion = (Get-Content (Join-Path $PSScriptRoot '../desktop-version.txt') -Raw).Trim()
$installer = New-Object -ComObject WindowsInstaller.Installer
$database = $installer.OpenDatabase((Resolve-Path -LiteralPath $MsiPath).Path,0)
function Read-MsiTable([string]$Table) {
    $columnCount = switch ($Table) {
        'CustomAction' { 4 }
        'InstallExecuteSequence' { 3 }
        'InstallUISequence' { 3 }
        'Property' { 2 }
        'File' { 8 }
        'AppSearch' { 2 }
        'RegLocator' { 5 }
        'Registry' { 6 }
        default { throw 'Unsupported table' }
    }
    $view = $database.OpenView("SELECT * FROM $Table")
    [void]$view.Execute()
    try {
        while ($record = $view.Fetch()) {
            $cells = for ($i = 1; $i -le $columnCount; $i++) { $record.StringData($i) }
            ,$cells
        }
    } finally { [void]$view.Close() }
}
$actions = @(Read-MsiTable 'CustomAction')
$hook = @($actions | Where-Object { $_[0] -eq 'MihonRemoveBackgroundTasks' })
if ($hook.Count -ne 1 -or $hook[0][3] -notmatch 'remove-background-tasks.ps1') { throw 'MSI uninstall action missing' }
if (([int]$hook[0][1] -band 1024) -eq 0) { throw 'Uninstall action is not deferred' }
$sequence = @(Read-MsiTable 'InstallExecuteSequence')
$cleanup = $sequence | Where-Object { $_[0] -eq 'MihonRemoveBackgroundTasks' }
$remove = $sequence | Where-Object { $_[0] -eq 'RemoveFiles' }
if ([int]$cleanup[2] -ge [int]$remove[2] -or $cleanup[1] -notmatch 'REMOVE="ALL"') { throw 'Uninstall action sequence is invalid' }
$properties = @(Read-MsiTable 'Property')
$version = $properties | Where-Object { $_[0] -eq 'ProductVersion' }
if ($version[1] -ne $expectedVersion) { throw 'MSI version mismatch' }
$productName = $properties | Where-Object { $_[0] -eq 'ProductName' }
if ($productName[1] -cne 'Mihondesk') { throw 'MSI product name mismatch' }
$allUsers = $properties | Where-Object { $_[0] -eq 'ALLUSERS' }
if (-not $allUsers -or $allUsers[1] -ne '1') { throw 'MSI must be per-machine (ALLUSERS=1) when dirChooser is enabled' }
$secureProps = @((($properties | Where-Object { $_[0] -eq 'SecureCustomProperties' })[1] -split ';'))
if ('INSTALLDIR' -notin $secureProps -or 'REMEMBERED_INSTALLDIR' -notin $secureProps) {
    throw 'SecureCustomProperties must include INSTALLDIR and REMEMBERED_INSTALLDIR'
}
$appSearch = @(Read-MsiTable 'AppSearch')
$rememberSearch = @($appSearch | Where-Object { $_[0] -eq 'REMEMBERED_INSTALLDIR' -and $_[1] -eq 'MihonFindRememberedInstallDir' })
if ($rememberSearch.Count -ne 1) { throw 'AppSearch entry for REMEMBERED_INSTALLDIR missing' }
$regLocator = @(Read-MsiTable 'RegLocator')
$rememberLocator = @($regLocator | Where-Object {
    $_[0] -eq 'MihonFindRememberedInstallDir' -and $_[1] -eq '2' -and
        $_[2] -ceq 'Software\Mihondesk\Mihondesk' -and $_[3] -ceq 'InstallDir'
})
if ($rememberLocator.Count -ne 1) { throw 'RegLocator entry for MihonFindRememberedInstallDir missing or invalid' }
$registry = @(Read-MsiTable 'Registry')
$rememberRegistry = @($registry | Where-Object {
    $_[1] -eq '2' -and $_[2] -ceq 'Software\Mihondesk\Mihondesk' -and
        $_[3] -ceq 'InstallDir' -and $_[4] -ceq '[INSTALLDIR]'
})
if ($rememberRegistry.Count -ne 1) { throw 'Registry persistence row for InstallDir missing or invalid' }
$restoreAction = @($actions | Where-Object {
    $_[0] -eq 'MihonRestoreInstallDir' -and $_[1] -eq '51' -and
        $_[2] -ceq 'INSTALLDIR' -and $_[3] -ceq '[REMEMBERED_INSTALLDIR]'
})
if ($restoreAction.Count -ne 1) { throw 'CustomAction MihonRestoreInstallDir missing or invalid' }
$expectedRestoreCondition = 'NOT INSTALLDIR AND REMEMBERED_INSTALLDIR'
$execRestore = $sequence | Where-Object { $_[0] -eq 'MihonRestoreInstallDir' }
$execAppSearch = $sequence | Where-Object { $_[0] -eq 'AppSearch' }
$execCostInit = $sequence | Where-Object { $_[0] -eq 'CostInitialize' }
$execRemoveOld = $sequence | Where-Object { $_[0] -eq 'RemoveExistingProducts' }
if (-not $execRestore -or $execRestore[1] -cne $expectedRestoreCondition -or
    [int]$execRestore[2] -le [int]$execAppSearch[2] -or
    [int]$execRestore[2] -ge [int]$execCostInit[2] -or
    [int]$execRestore[2] -ge [int]$execRemoveOld[2]) {
    throw 'InstallExecuteSequence scheduling for MihonRestoreInstallDir is invalid'
}
$uiSequence = @(Read-MsiTable 'InstallUISequence')
$uiRestore = $uiSequence | Where-Object { $_[0] -eq 'MihonRestoreInstallDir' }
$uiAppSearch = $uiSequence | Where-Object { $_[0] -eq 'AppSearch' }
$uiCostInit = $uiSequence | Where-Object { $_[0] -eq 'CostInitialize' }
if (-not $uiRestore -or $uiRestore[1] -cne $expectedRestoreCondition -or
    [int]$uiRestore[2] -le [int]$uiAppSearch[2] -or
    [int]$uiRestore[2] -ge [int]$uiCostInit[2]) {
    throw 'InstallUISequence scheduling for MihonRestoreInstallDir is invalid'
}
$files = @(Read-MsiTable 'File')
foreach ($required in @('Mihondesk.exe','desktop-webview-host.jar','CHROMIUM-CREDITS.html','remove-background-tasks.ps1')) {
    if (-not ($files | Where-Object { $_[2].EndsWith($required) })) { throw "MSI required resource missing: $required" }
}
Write-Output "PASS: MSI $expectedVersion contains browser host, licenses, Remember-INSTALLDIR wiring, and deferred uninstall hook before RemoveFiles; browser JCEF runtime is downloaded on demand; execution not tested"
