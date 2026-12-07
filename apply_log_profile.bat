@echo off
rem Double-click this file to apply the saved log exclusion list (TunerStudio must be closed).
cd /d "%~dp0"
if "%1"=="--wait" set APPLY_WAIT=1
set "PS_EXE=%SystemRoot%\System32\WindowsPowerShell\v1.0\powershell.exe"
if not exist "%PS_EXE%" set "PS_EXE=powershell.exe"
"%PS_EXE%" -NoProfile -ExecutionPolicy Bypass -Command "$c=[IO.File]::ReadAllText('%~f0',[Text.Encoding]::GetEncoding(28591)); $i=$c.LastIndexOf('#POWERSHELL'); $s=$c.Substring($i); $s=$s.Substring($s.IndexOf([char]10)+1); & ([ScriptBlock]::Create($s))"
echo.
if exist "%TEMP%\epicefi_ts_relaunch.txt" (del "%TEMP%\epicefi_ts_relaunch.txt" >nul 2>&1) else pause
exit
#POWERSHELL
$ErrorActionPreference = 'Stop'
$here = Get-Location
if ((Split-Path -Leaf $here) -ieq 'projectCfg') { $ProjectCfg = $here } else { $ProjectCfg = Join-Path $here 'projectCfg' }
$latin1 = [Text.Encoding]::GetEncoding(28591)
$pendingPath = Join-Path $ProjectCfg 'pending_log_exclusions.txt'
$propsPath = Join-Path $ProjectCfg 'project.properties'

if (-not (Test-Path $pendingPath)) {
    Write-Host 'Nothing to apply: pending_log_exclusions.txt not found.'
    exit 0
}
if (-not (Test-Path $propsPath)) {
    Write-Host "project.properties not found in $ProjectCfg"
    exit 1
}

$running = Get-CimInstance Win32_Process |
    Where-Object { $_.Name -match '^java' -and $_.CommandLine -match 'TunerStudio' }
if ($running) {
    Write-Host 'Please close TunerStudio.'
    if ($env:APPLY_WAIT -eq '1') {
        Write-Host 'Waiting for TunerStudio to close...'
        do {
            Start-Sleep -Seconds 2
            $running = Get-CimInstance Win32_Process |
                Where-Object { $_.Name -match '^java' -and $_.CommandLine -match 'TunerStudio' }
        } while ($running)
    } else {
        Write-Host 'Close it first, then run this again.'
        exit 2
    }
}

$pending = [IO.File]::ReadAllLines($pendingPath, $latin1)
if ($pending.Count -lt 2) {
    Write-Host 'The pending file is incomplete. Save the list again from the epicEFi log field auto-selector tab.'
    exit 1
}
$profile = $pending[0].Trim()
$value = $pending[1]
$key = 'disabledLogFields.' + ($profile -replace ' ', '\ ')
$newLine = $key + '=' + $value

$text = [IO.File]::ReadAllText($propsPath, $latin1)
$eol = if ($text.Contains("`r`n")) { "`r`n" } else { "`n" }
$lines = $text.Split([char]10)
$out = New-Object System.Collections.Generic.List[string]
$replaced = $false
$profilesValue = '|'
foreach ($line in $lines) {
    $plain = $line.TrimEnd([char]13)
    if ($plain.StartsWith('datalogProfiles=')) {
        $profilesValue = $plain.Substring('datalogProfiles='.Length)
        continue
    }
    if ($plain.StartsWith('selectedDatalogProfiles=')) {
        continue
    }
    if ($plain.StartsWith($key + '=')) {
        if (-not $replaced) {
            $out.Add($newLine)
            $replaced = $true
        }
        continue
    }
    $out.Add($plain)
}

# ensure profile exists in datalogProfiles
$parts = @()
foreach ($p in $profilesValue.Split('|')) {
    $n = $p.Trim()
    if ($n -ne '' -and -not ($parts -contains $n)) { $parts += $n }
}
if (-not ($parts -contains $profile)) { $parts += $profile }
$newProfiles = '|' + [string]::Join('|', $parts) + '|'
$out.Add('datalogProfiles=' + $newProfiles)
$out.Add('selectedDatalogProfiles=' + $profile)

if (-not $replaced) {
    $at = $out.Count
    $insertAt = $at - 2
    if ($insertAt -gt 0 -and $out[$insertAt - 1] -eq '') {
        $out.Insert($insertAt - 1, $newLine)
    } else {
        $out.Insert($insertAt, $newLine)
    }
}

$stamp = Get-Date -Format 'yyyyMMdd-HHmmss'
Copy-Item $propsPath "$propsPath.bak-$stamp"
[IO.File]::WriteAllText($propsPath, [string]::Join($eol, $out), $latin1)
Rename-Item $pendingPath "pending_log_exclusions.applied-$stamp.txt"

# cleanup old junk files in projectCfg (keep the backup just created)
Get-ChildItem -LiteralPath $ProjectCfg -Filter 'pending_log_exclusions.applied-*.txt' -ErrorAction SilentlyContinue |
    Where-Object { $_.Name -ne "pending_log_exclusions.applied-$stamp.txt" } | Remove-Item -Force -ErrorAction SilentlyContinue
Get-ChildItem -LiteralPath $ProjectCfg -Filter 'project.properties.bak-*' -ErrorAction SilentlyContinue |
    Where-Object { $_.Name -ne "project.properties.bak-$stamp" } | Remove-Item -Force -ErrorAction SilentlyContinue
Remove-Item -LiteralPath (Join-Path $ProjectCfg 'project.properties.bkup') -Force -ErrorAction SilentlyContinue

$count = if ($value -eq '') { 0 } else { ($value -split '\|').Count }
Write-Host "Applied $count exclusions to profile '$profile'."

# try to relaunch TunerStudio
$tsExe = $null
$roots = @($env:ProgramFiles, ${env:ProgramFiles(x86)}, $env:LOCALAPPDATA, $env:ProgramW6432) | Where-Object { $_ }
foreach ($root in $roots) {
    foreach ($p in @(
        (Join-Path $root 'EFIAnalytics\TunerStudioMS\TunerStudioMS.exe'),
        (Join-Path $root 'EFIAnalytics\TunerStudio\TunerStudio.exe')
    )) { if (Test-Path $p) { $tsExe = $p; break } }
    if ($tsExe) { break }
}
if (-not $tsExe) {
    $lnk = Join-Path $env:APPDATA 'Microsoft\Windows\Start Menu\Programs\TunerStudio MS.lnk'
    if (Test-Path $lnk) { $tsExe = $lnk }
}
if ($tsExe) {
    Write-Host 'Starting TunerStudio...'
    Start-Process -FilePath $tsExe
    $flag = Join-Path $env:TEMP 'epicefi_ts_relaunch.txt'
    [IO.File]::WriteAllText($flag, '1', [Text.Encoding]::ASCII)
} else {
    Write-Host 'You can now open TunerStudio.'
}
