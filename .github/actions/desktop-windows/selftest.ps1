# Runs TMPlayer.exe --self-test and fails unless it passes. The jpackage launcher is a GUI
# program, so the report is read back from the file the self-test writes rather than from stdout.
param([Parameter(Mandatory = $true)][string]$Exe)

$ErrorActionPreference = 'Stop'
if (-not (Test-Path $Exe)) { throw "No launcher at $Exe" }
$report = Join-Path $env:RUNNER_TEMP ("selftest-" + [guid]::NewGuid() + ".txt")
# Whether the installed app still takes its class archive: the installer could change the jars' times
# (the app puts them back at its first window, desktop/.../os/ClassArchive). A warning, not a failure.
# A bare file name in the working folder: -Xlog reads a drive letter's colon as its own separator, and
# the JVM does not start.
$loadsName = "classload-" + [guid]::NewGuid() + ".log"
$loads = Join-Path $env:RUNNER_TEMP $loadsName
$env:JAVA_TOOL_OPTIONS = "-Xlog:class+load:file=$loadsName"
$p = Start-Process -FilePath $Exe -ArgumentList "--self-test=$report" -WorkingDirectory $env:RUNNER_TEMP -Wait -PassThru -NoNewWindow
$env:JAVA_TOOL_OPTIONS = $null
if (Test-Path $loads) {
  $shared = @(Select-String -Path $loads -Pattern ' com\.tmplayer\..*shared objects file').Count
  if ($shared -gt 500) { Write-Host "class archive in use: $shared app classes" }
  else { Write-Host "::warning::the installed app does not use its class archive ($shared app classes from it)" }
}
if (Test-Path $report) { Get-Content $report } else { Write-Host "(no report written)" }
Write-Host "exit code $($p.ExitCode) from $Exe"
if ($p.ExitCode -ne 0) { exit 1 }
