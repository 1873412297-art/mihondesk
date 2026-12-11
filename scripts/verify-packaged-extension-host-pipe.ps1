param(
    [Parameter(Mandatory)][string]$ExecutablePath,
    [int]$TimeoutSeconds = 15
)

$ErrorActionPreference = 'Stop'
Set-StrictMode -Version Latest

if (-not (Test-Path -LiteralPath $ExecutablePath -PathType Leaf)) {
    throw "Packaged executable not found: $ExecutablePath"
}

$exeFullPath = (Resolve-Path -LiteralPath $ExecutablePath).Path
$installDir = Split-Path -Parent $exeFullPath
$appDir = Join-Path $installDir 'app'
if (-not (Test-Path -LiteralPath $appDir -PathType Container)) {
    throw "Packaged app directory not found: $appDir"
}

function Read-ExactBytesWithTimeout {
    param(
        [Parameter(Mandatory)][System.IO.Stream]$Stream,
        [Parameter(Mandatory)][int]$Count,
        [Parameter(Mandatory)][int]$TimeoutMilliseconds,
        [Parameter(Mandatory)][string]$Label
    )

    $buffer = New-Object byte[] $Count
    $offset = 0
    $deadline = [System.Diagnostics.Stopwatch]::StartNew()
    while ($offset -lt $Count) {
        $remainingMs = [int]([Math]::Max(1, $TimeoutMilliseconds - $deadline.ElapsedMilliseconds))
        if ($deadline.ElapsedMilliseconds -ge $TimeoutMilliseconds) {
            throw "Timed out waiting for $Label after $TimeoutMilliseconds ms (read $offset/$Count bytes)."
        }
        $readTask = $Stream.ReadAsync($buffer, $offset, $Count - $offset)
        if (-not $readTask.Wait($remainingMs)) {
            throw "Timed out waiting for $Label after $TimeoutMilliseconds ms (read $offset/$Count bytes)."
        }
        $bytesRead = $readTask.GetAwaiter().GetResult()
        if ($bytesRead -le 0) {
            throw "Unexpected EOF while reading $Label (read $offset/$Count bytes)."
        }
        $offset += $bytesRead
    }
    return ,$buffer
}

function Write-LengthPrefixedFrame {
    param(
        [Parameter(Mandatory)][System.IO.Stream]$Stream,
        [Parameter(Mandatory)][byte[]]$LengthBytes,
        [Parameter(Mandatory)][byte[]]$PayloadBytes
    )

    $Stream.Write($LengthBytes, 0, $LengthBytes.Length)
    $Stream.Write($PayloadBytes, 0, $PayloadBytes.Length)
    $Stream.Flush()
}

$id = [guid]::NewGuid().ToString('N')
$outName = "mihonw-verify-$id-out"
$inName = "mihonw-verify-$id-in"
$nonce = ([guid]::NewGuid().ToString() + [guid]::NewGuid().ToString())
$timeoutMs = $TimeoutSeconds * 1000

$outPipe = $null
$inPipe = $null
$proc = $null
$stdoutTask = $null
$stderrTask = $null

try {
    # Single-instance pipes mirror WindowsAuthenticatedPipe so JBR 21 FileOutputStream attribute
    # pre-probes fail immediately here just as they do in the real desktop launcher.
    $outPipe = New-Object System.IO.Pipes.NamedPipeServerStream($outName, [System.IO.Pipes.PipeDirection]::Out, 1)
    $inPipe = New-Object System.IO.Pipes.NamedPipeServerStream($inName, [System.IO.Pipes.PipeDirection]::In, 1)
    $connectOut = $outPipe.WaitForConnectionAsync()
    $connectIn = $inPipe.WaitForConnectionAsync()

    $psi = New-Object System.Diagnostics.ProcessStartInfo
    $psi.FileName = $exeFullPath
    $psi.WorkingDirectory = $installDir
    $psi.Arguments = "--extension-host --pipe-read=\\.\pipe\$outName --pipe-write=\\.\pipe\$inName"
    $psi.UseShellExecute = $false
    $psi.RedirectStandardOutput = $true
    $psi.RedirectStandardError = $true
    $psi.EnvironmentVariables['PATH'] = $appDir
    $psi.EnvironmentVariables['MIHON_IPC_NONCE'] = $nonce

    $proc = [System.Diagnostics.Process]::Start($psi)
    if ($null -eq $proc) {
        throw "Failed to start packaged extension host: $exeFullPath"
    }
    $stdoutTask = $proc.StandardOutput.ReadToEndAsync()
    $stderrTask = $proc.StandardError.ReadToEndAsync()

    $connectAll = [System.Threading.Tasks.Task]::WhenAll([System.Threading.Tasks.Task[]]@($connectOut, $connectIn))
    if (-not $connectAll.Wait($timeoutMs)) {
        throw "Timed out waiting for packaged extension host to connect to single-instance named pipes after $TimeoutSeconds s."
    }

    $children = @(Get-CimInstance Win32_Process -Filter "ParentProcessId=$($proc.Id)")
    if ($children.Count -gt 0) {
        $childSummary = ($children | ForEach-Object { "$($_.ProcessId):$($_.Name) ($($_.CommandLine))" }) -join '; '
        throw "Packaged extension host spawned unexpected child process(es): $childSummary"
    }

    $nonceLenBytes = Read-ExactBytesWithTimeout -Stream $inPipe -Count 2 -TimeoutMilliseconds $timeoutMs -Label 'handshake nonce length'
    $nonceLen = ([int]$nonceLenBytes[0] -shl 8) -bor [int]$nonceLenBytes[1]
    if ($nonceLen -le 0 -or $nonceLen -gt 1024) {
        throw "Invalid handshake nonce length from packaged extension host: $nonceLen"
    }
    $nonceBytes = Read-ExactBytesWithTimeout -Stream $inPipe -Count $nonceLen -TimeoutMilliseconds $timeoutMs -Label 'handshake nonce payload'
    $receivedNonce = [System.Text.Encoding]::UTF8.GetString($nonceBytes)
    if ($receivedNonce -cne $nonce) {
        throw "Handshake nonce mismatch: expected '$nonce', got '$receivedNonce'."
    }

    $echoBytes = [System.Text.Encoding]::UTF8.GetBytes($nonce)
    $echoLenBytes = [byte[]]@(([byte](($echoBytes.Length -shr 8) -band 0xFF)), ([byte]($echoBytes.Length -band 0xFF)))
    Write-LengthPrefixedFrame -Stream $outPipe -LengthBytes $echoLenBytes -PayloadBytes $echoBytes

    $pingJson = '{"type":"mihon.extension.ipc.IpcRequest","requestId":1,"command":"ping"}'
    $pingBytes = [System.Text.Encoding]::UTF8.GetBytes($pingJson)
    $pingLenBytes = [byte[]]@(
        ([byte](($pingBytes.Length -shr 24) -band 0xFF)),
        ([byte](($pingBytes.Length -shr 16) -band 0xFF)),
        ([byte](($pingBytes.Length -shr 8) -band 0xFF)),
        ([byte]($pingBytes.Length -band 0xFF))
    )
    Write-LengthPrefixedFrame -Stream $outPipe -LengthBytes $pingLenBytes -PayloadBytes $pingBytes

    $respLenBytes = Read-ExactBytesWithTimeout -Stream $inPipe -Count 4 -TimeoutMilliseconds $timeoutMs -Label 'ping response length'
    $respLen = ([int]$respLenBytes[0] -shl 24) -bor ([int]$respLenBytes[1] -shl 16) -bor ([int]$respLenBytes[2] -shl 8) -bor [int]$respLenBytes[3]
    if ($respLen -le 0 -or $respLen -gt 1048576) {
        throw "Invalid IPC response frame length from packaged extension host: $respLen"
    }
    $respBytes = Read-ExactBytesWithTimeout -Stream $inPipe -Count $respLen -TimeoutMilliseconds $timeoutMs -Label 'ping response payload'
    $respText = [System.Text.Encoding]::UTF8.GetString($respBytes)
    $resp = $respText | ConvertFrom-Json
    if ($resp.requestId -ne 1 -or $resp.success -ne $true -or $resp.payloadJson -cne 'pong') {
        throw "Unexpected ping IPC response from packaged extension host: $respText"
    }

    $outPipe.Dispose(); $outPipe = $null
    $inPipe.Dispose(); $inPipe = $null

    if (-not $proc.WaitForExit(5000)) {
        throw "Packaged extension host did not exit within 5 seconds after pipes were closed."
    }
    if ($proc.ExitCode -ne 0) {
        throw "Packaged extension host exited with non-zero code $($proc.ExitCode) after pipe close."
    }

    $stdoutText = if ($null -ne $stdoutTask -and $stdoutTask.Wait(2000)) { $stdoutTask.GetAwaiter().GetResult() } else { '' }
    $stderrText = if ($null -ne $stderrTask -and $stderrTask.Wait(2000)) { $stderrTask.GetAwaiter().GetResult() } else { '' }
    if ($stderrText.Trim().Length -gt 0) {
        throw "Packaged extension host wrote unexpected stderr: $($stderrText.Trim())"
    }

    Write-Host "Packaged extension host single-instance pipe handshake and PING verified: $exeFullPath"
} catch {
    $failureMessage = $_.Exception.Message
    if ($null -ne $proc) {
        if (-not $proc.HasExited) {
            try { $proc.Kill() } catch { $null = $_ }
            $null = $proc.WaitForExit(2000)
        }
    }
    $diagStdout = ''
    $diagStderr = ''
    if ($null -ne $stdoutTask -and $stdoutTask.Wait(1000)) {
        $diagStdout = $stdoutTask.GetAwaiter().GetResult().Trim()
    }
    if ($null -ne $stderrTask -and $stderrTask.Wait(1000)) {
        $diagStderr = $stderrTask.GetAwaiter().GetResult().Trim()
    }
    throw "Packaged extension host pipe verification failed for '$exeFullPath': $failureMessage | stdout='$diagStdout' | stderr='$diagStderr'"
} finally {
    if ($null -ne $outPipe) { try { $outPipe.Dispose() } catch { $null = $_ } }
    if ($null -ne $inPipe) { try { $inPipe.Dispose() } catch { $null = $_ } }
    if ($null -ne $proc) {
        if (-not $proc.HasExited) {
            try { $proc.Kill() } catch { $null = $_ }
            $null = $proc.WaitForExit(2000)
        }
        $proc.Dispose()
    }
}

# Both callers (verify-desktop-clean-machine.ps1, verify-desktop-foundation.ps1) check $LASTEXITCODE after
# invoking this script. A PowerShell script that finishes without exit leaves $LASTEXITCODE unset ($null),
# which -ne 0 treats as failure even though the handshake above succeeded. Exit explicitly on success;
# failures still throw before reaching this line.
exit 0
