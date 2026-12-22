param([Parameter(Mandatory)][string]$Asm, [Parameter(Mandatory)][string]$Destination)
$ErrorActionPreference = 'Stop'
New-Item -ItemType Directory -Force "$Destination/agent","$Destination/counters" | Out-Null
Copy-Item -LiteralPath $Asm -Destination "$Destination/asm.jar"
javac --release 17 -cp "$Destination/asm.jar" -d "$Destination/agent" "$PSScriptRoot/PhaseAgent.java" "$PSScriptRoot/PhaseMain.java"
if ($LASTEXITCODE) { throw 'Cannot compile phase agent' }
javac --release 17 -d "$Destination/counters" "$PSScriptRoot/Phases.java"
if ($LASTEXITCODE) { throw 'Cannot compile phase counters' }
@"
Premain-Class: PhaseMain
Boot-Class-Path: phases.jar

"@ | Set-Content "$Destination/manifest.mf" -Encoding ascii
jar cf "$Destination/phases.jar" -C "$Destination/counters" .
if ($LASTEXITCODE) { throw 'Cannot package phase counters' }
jar cfm "$Destination/probe.jar" "$Destination/manifest.mf" -C "$Destination/agent" .
if ($LASTEXITCODE) { throw 'Cannot package phase agent' }
