param([Parameter(Mandatory)][string]$Asm, [Parameter(Mandatory)][string]$Destination)
$ErrorActionPreference = 'Stop'
New-Item -ItemType Directory -Force "$Destination/agent","$Destination/counters" | Out-Null
Copy-Item -LiteralPath $Asm -Destination "$Destination/asm.jar"
javac --release 17 -cp "$Destination/asm.jar" -d "$Destination/agent" "$PSScriptRoot/TickAgent.java" "$PSScriptRoot/AgentMain.java"
if ($LASTEXITCODE) { throw 'Cannot compile TickAgent' }
javac --release 21 -d "$Destination/counters" "$PSScriptRoot/TickCounters.java"
if ($LASTEXITCODE) { throw 'Cannot compile TickCounters' }
@"
Premain-Class: AgentMain
Boot-Class-Path: counters.jar

"@ | Set-Content "$Destination/manifest.mf" -Encoding ascii
jar cf "$Destination/counters.jar" -C "$Destination/counters" .
jar cfm "$Destination/meter.jar" "$Destination/manifest.mf" -C "$Destination/agent" .
