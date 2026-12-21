param([Parameter(Mandatory)][string]$ServerDir, [Parameter(Mandatory)][string]$Destination)
$ErrorActionPreference = 'Stop'
# Compile against an already started 1.21.1 Fabric installation. No probe ships in the mod.
$classpath = (Get-ChildItem "$ServerDir/.fabric/remappedJars/minecraft-1.21.1-*/server-intermediary.jar",
    "$ServerDir/.fabric/processedMods/fabric-api-base-*.jar",
    "$ServerDir/.fabric/processedMods/fabric-lifecycle-*.jar",
    "$ServerDir/.fabric/processedMods/fabric-networking-api-*.jar",
    "$ServerDir/libraries/net/fabricmc/fabric-loader/*/*.jar",
    "$ServerDir/libraries/io/netty/*/*/*.jar").FullName -join [System.IO.Path]::PathSeparator
foreach ($name in @('Cipher','Wire','Session')) {
    $output = Join-Path $Destination $name
    New-Item -ItemType Directory -Force $output | Out-Null
    javac --release 21 -proc:none -cp "$classpath" -d $output "$PSScriptRoot/fabric1211/${name}Probe.java"
    if ($LASTEXITCODE) { throw "Cannot compile ${name}Probe" }
    $meta = "$PSScriptRoot/fabric1211"
    if ($name -ne 'Cipher') { $meta = Join-Path $meta $name.ToLowerInvariant() }
    jar --create --file "$Destination/${name}Probe.jar" -C $output netbench -C $meta fabric.mod.json
    if ($LASTEXITCODE) { throw "Cannot package ${name}Probe" }
}
