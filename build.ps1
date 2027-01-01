param(
    [ValidateSet('build','test','replay','bench','all')]
    [string]$Task = 'test',
    [string]$Jdk = $env:JAVA_HOME
)
$ErrorActionPreference = 'Stop'
Push-Location $PSScriptRoot
try {
    if (!$Jdk -and (Test-Path ../tools/jdk/bin/javac.exe)) {
        $Jdk = (Resolve-Path ../tools/jdk).Path
    }
    function Invoke-JdkTool([string]$tool, [string[]]$options) {
        $exe = if ($Jdk) { Join-Path $Jdk "bin/$tool" } else { $tool }
        & $exe @options
        if ($LASTEXITCODE -ne 0) { throw "$tool failed ($LASTEXITCODE)" }
    }
    $out = Join-Path 'build' ([guid]::NewGuid().ToString('N'))
    $classes = "$out/core"
    $checks = "$out/checks"
    $flags = @('--release','17','-encoding','UTF-8','-proc:none','-Xlint:all','-Werror')
    $sources = @(Get-ChildItem src/main/java -Filter *.java -Recurse -File | Sort-Object FullName)
    Invoke-JdkTool javac ($flags + @('-d',$classes) + $sources.FullName)
    Invoke-JdkTool jar @('--create','--file','build/principia-core.jar','-C',$classes,'.')
    if ($Task -ne 'build') {
        $tests = @(Get-ChildItem src/test/java -Filter *.java -Recurse -File | Sort-Object FullName)
        Invoke-JdkTool javac ($flags + @('-cp',$classes,'-d',$checks) + $tests.FullName)
        $runs = [ordered]@{test='Regression'; replay='Replay'; bench='Benchmark'}
        foreach ($k in $runs.Keys) {
            if ($Task -eq 'all' -or $Task -eq $k) {
                Invoke-JdkTool java @('-Xms256m','-Xmx1g','-cp',"$classes$([IO.Path]::PathSeparator)$checks","industry.core.$($runs[$k])")
            }
        }
        if ($Task -eq 'all' -or $Task -eq 'test') {
            Invoke-JdkTool java @('-Xms256m','-Xmx1g','-cp',"$classes$([IO.Path]::PathSeparator)$checks",'industry.optics.OpticalRegression')
        }
    }
} finally {
    if ($out -and (Test-Path -LiteralPath $out)) {
        $path = (Resolve-Path -LiteralPath $out).Path
        if ([IO.Path]::GetDirectoryName($path) -eq (Join-Path $PSScriptRoot 'build') -and
            [IO.Path]::GetFileName($path) -match '^[0-9a-f]{32}$') {
            Remove-Item -LiteralPath $path -Recurse -Force
        }
    }
    Pop-Location
}
