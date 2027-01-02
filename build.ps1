param(
    [ValidateSet('build','test','replay','bench','all','mechanics','optics','core-check')]
    [string]$Task = 'test',
    [string]$Jdk = $env:JAVA_HOME
)
$ErrorActionPreference = 'Stop'
Push-Location $PSScriptRoot
try {
    if (!$Jdk -and (Test-Path ../tools/jdk/bin/java.exe)) {
        $Jdk = (Resolve-Path ../tools/jdk).Path
    }
    $exe = if ($Jdk) { Join-Path $Jdk 'bin/java' } else { 'java' }
    & $exe engine/Build.java $Task
    if ($LASTEXITCODE -ne 0) { throw "Engine build failed ($LASTEXITCODE)" }
} finally {
    Pop-Location
}
