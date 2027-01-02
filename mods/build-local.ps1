param(
    [string]$ClientLibraries = 'D:\mc\libraries',
    [string]$ServerLibraries = 'D:\1.21.1\libraries',
    [string]$Jdk = "$env:APPDATA\.minecraft\runtime\java-runtime-delta"
)
# Offline build using an installed NeoForge 21.1.228 client + server (Mojang names).
$ErrorActionPreference = 'Stop'
Push-Location $PSScriptRoot
try {
    $neo = Join-Path $ClientLibraries 'net/neoforged/neoforge/21.1.228'
    $mc = Join-Path $ClientLibraries 'net/minecraft/client/1.21.1-20240808.144430'
    $cp = @("$neo/neoforge-21.1.228-client.jar", "$neo/neoforge-21.1.228-universal.jar",
            "$mc/client-1.21.1-20240808.144430-srg.jar")
    foreach ($file in $cp) { if (!(Test-Path -LiteralPath $file)) { throw "Missing $file" } }
    $cp += (Get-ChildItem -LiteralPath $ServerLibraries -Recurse -File -Filter *.jar |
        Where-Object { $_.FullName -notmatch '[/\\]net[/\\](minecraft|neoforged[/\\]neoforge)[/\\]' }).FullName
    New-Item -ItemType Directory -Force -Path ../build | Out-Null
    $out = Join-Path (Resolve-Path ..) "build/mod-$([guid]::NewGuid().ToString('N'))"
    $sources = @(Get-ChildItem ../engine/api/src/main/java,../engine/runtime/src/main/java,../engine/mechanics/src/main/java,../engine/optics/src/main/java,foundation/src/main/java,mechanics/src/main/java,optics/src/main/java -Recurse -Filter *.java -File)
    & "$Jdk/bin/javac" --release 21 -proc:none -encoding UTF-8 -classpath ($cp -join ';') -d $out $sources.FullName
    if ($LASTEXITCODE) { throw 'Mod compilation failed' }
    $descriptor = Get-Content -Raw -Encoding UTF8 foundation/src/main/resources/META-INF/neoforge.mods.toml
    if ($descriptor -notmatch '(?m)^version="([0-9A-Za-z.-]+)"') { throw 'Missing mod version' }
    # The offline comparison build still bundles all three entry points in one mod file.
    foreach ($subject in 'mechanics','optics') {
        $part = Get-Content -Raw -Encoding UTF8 "$subject/src/main/resources/META-INF/neoforge.mods.toml"
        $descriptor += "`n" + $part.Substring($part.IndexOf('[[mods]]'))
    }
    Copy-Item -Path 'foundation/src/main/resources/*' -Destination $out -Recurse
    [IO.File]::WriteAllText("$out/META-INF/neoforge.mods.toml",$descriptor)
    $jar = "../build/principia-bundle-$($Matches[1])+mc1.21.1.jar"
    & "$Jdk/bin/jar" --create --file $jar -C $out .
    if ($LASTEXITCODE) { throw 'Packaging failed' }
    Get-Item $jar
} finally {
    if ($out -and (Test-Path -LiteralPath $out)) {
        $dir = (Resolve-Path -LiteralPath $out).Path
        if ([IO.Path]::GetDirectoryName($dir) -eq (Resolve-Path ../build).Path -and
            [IO.Path]::GetFileName($dir) -match '^mod-[a-f0-9]{32}$') { Remove-Item -LiteralPath $dir -Recurse -Force }
    }
    Pop-Location
}
