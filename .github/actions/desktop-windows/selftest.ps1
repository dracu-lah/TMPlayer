# Runs TMPlayer.exe --self-test and fails unless it passes. The jpackage launcher is a GUI
# program, so the report is read back from the file the self-test writes rather than from stdout.
# -RequireArchive (CI) also fails unless the installed app takes its class archive.
param([Parameter(Mandatory = $true)][string]$Exe, [switch]$RequireArchive)

$ErrorActionPreference = 'Stop'
if (-not (Test-Path $Exe)) { throw "No launcher at $Exe" }
$report = Join-Path $env:RUNNER_TEMP ("selftest-" + [guid]::NewGuid() + ".txt")
# Whether the installed app takes its class archive. The names in it are relative to the install
# folder, where the shortcuts start the app (desktop/build.gradle.kts), so the self-test starts there.
# A bare log name: -Xlog reads a drive letter's colon as its own separator, and the JVM does not start.
$install = Split-Path -Parent $Exe
if ($RequireArchive) {
  # The installer does not keep the jars' times; the app puts them back at its first window
  # (desktop/.../os/ClassArchive), which the self-test does not reach.
  $recorded = [DateTimeOffset]::FromUnixTimeMilliseconds(1700000000000).UtcDateTime
  Get-ChildItem (Join-Path $install 'app') -Filter *.jar | ForEach-Object { $_.LastWriteTimeUtc = $recorded }
}
$loadsName = "classload-" + [guid]::NewGuid() + ".log"
$loads = Join-Path $install $loadsName
$env:JAVA_TOOL_OPTIONS = "-Xlog:class+load:file=$loadsName"
$p = Start-Process -FilePath $Exe -ArgumentList "--self-test=$report" -WorkingDirectory $install -Wait -PassThru -NoNewWindow
$env:JAVA_TOOL_OPTIONS = $null
$shared = 0
if (Test-Path $loads) {
  $shared = @(Select-String -Path $loads -Pattern ' com\.tmplayer\..*shared objects file').Count
  Remove-Item $loads
}
if ($shared -gt 500) { Write-Host "class archive in use: $shared app classes" }
elseif ($RequireArchive) { Write-Host "::error::the installed app does not use its class archive ($shared app classes from it)" }
else { Write-Host "::warning::the installed app does not use its class archive ($shared app classes from it)" }
if (Test-Path $report) { Get-Content $report } else { Write-Host "(no report written)" }
Write-Host "exit code $($p.ExitCode) from $Exe"
if ($p.ExitCode -ne 0 -or ($RequireArchive -and $shared -le 500)) { exit 1 }
