param([Parameter(Mandatory)][string]$Asm, [Parameter(Mandatory)][string]$Destination)
$ErrorActionPreference = 'Stop'
New-Item -ItemType Directory -Force "$Destination/agent","$Destination/counters" | Out-Null
Copy-Item -LiteralPath $Asm -Destination "$Destination/asm.jar"
javac --release 17 -d "$Destination/counters" "$PSScriptRoot/Arrivals.java"
if ($LASTEXITCODE) { throw 'Cannot compile the arrival recorder' }
$cp = "$Destination/asm.jar" + [IO.Path]::PathSeparator + "$Destination/counters"
javac --release 17 -cp $cp -d "$Destination/agent" "$PSScriptRoot/ArrivalMain.java" "$PSScriptRoot/MovementAgent.java"
if ($LASTEXITCODE) { throw 'Cannot compile the arrival agent' }
@"
Premain-Class: ArrivalMain
Boot-Class-Path: arrivals.jar

"@ | Set-Content "$Destination/manifest.mf" -Encoding ascii
jar cf "$Destination/arrivals.jar" -C "$Destination/counters" .
if ($LASTEXITCODE) { throw 'Cannot package the arrival recorder' }
jar cfm "$Destination/arrival-agent.jar" "$Destination/manifest.mf" -C "$Destination/agent" .
if ($LASTEXITCODE) { throw 'Cannot package the arrival agent' }
