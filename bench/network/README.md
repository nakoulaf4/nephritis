# Local Minecraft network benchmark

The mod contains none of the agent, probes or Python clients. Use these only
on disposable server installations on your own computer. The settings bind
to IPv4 loopback and turn off online authentication for the synthetic clients.
Keep tunnels, public proxies, external web maps and port forwarding disabled.
Read and accept the Minecraft EULA yourself before running a dedicated server.
These scripts do not edit the EULA file.

## Reproduce the measurements

Use Python 3.14+ with `compression.zstd`, Java 25, ASM 9.9.1 and fresh Minecraft
1.21.1 installations. See [the report](../../docs/NETWORK_BENCHMARKS.md) for
the versions and configuration of each server. The examples below use
PowerShell 7 and a directory per profile. Start at the repository root.

```powershell
$bench = (Resolve-Path bench/network).Path
$meter = (New-Item -ItemType Directory -Force build/net-meter).FullName
& "$bench/build-meter.ps1" -Asm "/path/to/asm-9.9.1.jar" -Destination $meter
```

To compile manually, put `TickAgent.java` and `AgentMain.java` in a JAR with
`Premain-Class: AgentMain` and `Boot-Class-Path: counters.jar`. Compile
`TickCounters.java` separately into `counters.jar` and place `asm.jar` in the
same directory. The separate class loader avoids overriding the mod loader's
ASM library. The counter class must be accessible from the bootstrap loader.

Generate the base world once in an empty, EULA-configured vanilla installation
containing Mojang's server JAR. The script refuses to overwrite a base world.

```powershell
Set-Location /path/to/vanilla
python -B "$bench/settings.py" base > server.properties
python -B "$bench/prepare.py" java -Xms512m -Xmx1600m -XX:ActiveProcessorCount=4 -jar server.jar nogui
$env:NEPH_BENCH_TERRAIN = (Resolve-Path bench-base).Path
```

Each measured installation needs its own game files, EULA file and selected
mods. Leave unrelated mods out. The profile directory name becomes the label
in the aggregate report. Set optional comma-separated CPU lists with
`NEPH_BENCH_SERVER_CPUS` and `NEPH_BENCH_CLIENT_CPUS` for processor affinity.
Choose logical processors appropriate for the host.

```powershell
Set-Location /path/to/one-profile
$label = 'sample1'
python -B "$bench/settings.py" $label > server.properties
$jvm = @('-Xms512m', '-Xmx1600m', '-XX:ActiveProcessorCount=4', '-Djava.awt.headless=true',
         "-javaagent:$meter/meter.jar", '--enable-native-access=ALL-UNNAMED', '-Dio.netty.eventLoopThreads=2')
python -B "$bench/load.py" $label 12 60 0 java @jvm -jar fabric.jar nogui
```

For vanilla replace `fabric.jar` with `server.jar`. For NeoForge replace the
`-jar fabric.jar` arguments with the installer's
`@libraries/net/neoforged/neoforge/21.1.268/win_args.txt` or Unix equivalent.
Pass that argument as a quoted string in PowerShell.

The positional arguments to `load.py` are the run label, client count,
measurement duration in seconds, client codec and the server launch command.
Use a new label on every launch. Run only one installation at a time. For the
reported workload use 12 clients and durations divisible by 15. Keep the
pre-generated terrain variable set in every profile.

| Client codec | Server |
|---:|---|
| 0 | Vanilla framing, including Krypton or Nephritis with the standard codec |
| 1 | Nephritis with `-Dnephritis.network.codec=zstd` |
| 2 | Nephritis with `-Dnephritis.network.codec=lz4` |
| −1 | NeoForge with NEB 0.3.18 and its configuration handshake |

The protocol client implements only this local 1.21.1 scenario. It explicitly
sends the Nephritis capability during PLAY when requested. It independently
decodes zlib, Zstd, LZ4, short columns and the tested NEB format. A negotiated
profile must receive compressed frames. Missing stage markers, incorrect
chunk or stand counts, server exit, movement rejection and tick-window drift
are test failures. To inspect loader channel declarations, use
`NEPH_BENCH_CHANNELS=1`.

Each sample writes a log, per-tick CSV and JSON summary beside its world.
Run `python -B "$bench/report.py"` to validate the published results. Supply
individual JSON paths and optionally `--out new-results.json` to aggregate
fresh samples. The script rejects mixed fixture sizes and duplicate labels
within one profile. Median values are calculated independently per metric.
With no arguments or with `--strict`, it also requires equal run counts
and matching signatures for stand updates and terrain. Use `--ticks` to
recalculate MSPT, p95, CPU, heap allocation rate and flush calls directly
from the per-tick CSV data. The zero-based `first_tick` field indexes the
first measured data row, excluding the CSV header.

## Full comparison

`suite.py` runs the profiles in the report using new subdirectories in a
fresh output directory. Start with three clean, initialized server directories
for the same game version. Each needs its own already accepted `eula.txt`.
The script copies just the relevant loader files, libraries, existing EULA
file and explicitly selected mod JARs. Use the same terrain and meter as above.
The complete run starts 66 JVMs sequentially. Allow several GB of disk space.

```powershell
$env:NEPH_BENCH_SERVER_CPUS = '4,6,8,10'
$env:NEPH_BENCH_CLIENT_CPUS = '0,2'
python -B "$bench/suite.py" --vanilla ./vanilla --fabric ./fabric --neo ./neo `
  --terrain $env:NEPH_BENCH_TERRAIN --meter "$meter/meter.jar" `
  --api ./mods/fabric-api-0.116.19+1.21.1.jar --krypton ./mods/krypton-0.2.8.jar `
  --neb ./mods/NotEnoughBandwidth-0.3.18+prototype+teacon.jar `
  --nephritis ./mods/nephritis-1.3.0+mc1.21.1-universal.jar `
  --out ./comparison --max-other-cores 3
python -B "$bench/report.py" ./comparison/results.json --strict --ticks ./comparison
```

Adjust or omit the affinity variables on other hardware. On Windows and Linux
the optional host guard estimates background CPU by subtracting server and
driver CPU time from system busy time. It waits before starting a busy run
and retains, then retries, samples above the limit. It never stops another
process. All attempts keep individual logs and counters. Use `--resume` with
the same inputs to resume an interrupted suite. The manifest includes input
hashes, the workload order and affinity. For a shorter check, add
`--rounds 1 --profiles vanilla fabric neph zstd`.
Use `--prepare-only` to create the profile directories and manifest without
starting a JVM. Follow with the same command using `--resume` to measure.

The host-load sensitivity check uses the same inputs, JVM options, clients,
schedule and three rounds. Replace the output and host limit arguments
in the suite command above with the following options.

```powershell
--out ./quiet --max-other-cores 1.5 --profiles vanilla fabric krypton off neph neo neb neooff neoneph
```

Keep this separate from the full matrix. To check these measurements use
`python -B "$bench/report.py" ./quiet/results.json --strict --ticks ./quiet`.

## Separate functional checks

On a Fabric 1.21.1 installation that has already populated its intermediary
JAR and Fabric API cache, build the test-only helpers as follows.

```powershell
& "$bench/build-probes.ps1" -ServerDir /path/to/fabric-profile -Destination /path/to/test-probes
```

* Copy `CipherProbe.jar` into a fresh test profile with Nephritis, Fabric API,
  Java 25, native access and `-Dnephritis.network.encryption=true`. Look for
  `Nephritis cipher probe passed` in the log. The probe exercises Minecraft's
  transformed cipher handlers with an ephemeral local key. It checks both
  directions and the switch back to Java after a native operation.
* Install `WireProbe.jar` on a dedicated test profile and set
  `NEPH_BENCH_VERIFY=1` for `load.py`. The probe hashes the ordered length
  and bytes of each encoded packet in each connection before compression.
  The Python client compares these against its independently decoded
  streams. Compare only the same run, since two server processes can
  produce different terrain bytes or entity IDs.
* `NEPH_BENCH_RECORD=1` captures up to 256 short groups and 64 large groups
  on the negotiated profile. `NEPH_BENCH_CHUNK_DUMP=1` stores up to 360
  chunk bodies locally for diagnosis. Use these only on generated fixtures.
  Keep world data out of version control. Remove the probes and these
  environment variables before running performance measurements.

To test tracking, run `visibility.py` in place of `load.py`. Its arguments
are the fresh label, client codec and the full server command. It uses the
same settings and pre-generated terrain with four clients for 30 seconds.
Two observers record spawn, mount, dismount and removal messages through
12 checkpoints. The driver writes both event traces to `<label>-view.json`.
Use decimal X and Z values in these commands to prevent a half-block shift.
For Fabric, include WireProbe with `NEPH_BENCH_VERIFY=1` to check the entire
stream in addition to the two visibility traces.

## Encrypted socket comparison

`SessionProbe.jar` belongs exclusively in the disposable loopback profiles
made by `session_suite.py`. The Python driver generates a fresh test key per
socket. The local JVM receives these values in its environment for this run.
After the client acknowledges the final test login query, Minecraft installs
its own inbound and outbound cipher handlers. The independent Python client
uses AES-CFB8 for the rest of the stream.
No Microsoft or Mojang account, token or real session key is involved. The
fixture is for measuring stream encryption. It does not measure authentication.

Start with the completed or prepared 1.21.1 comparison, the same Python,
Java, terrain, meter and previously built probes. Use a separate Python environment for
`pycryptodomex`. Leave the `NEPH_BENCH_*` variables unset in the calling shell.
The suite imports affinity values from the first comparison. Its short
functional mode checks the complete order and content of each received
packet with WireProbe. The timed suite runs without that observer.

```powershell
python -m pip install pycryptodomex==3.24.2
$session = @('--series', './comparison', '--terrain', './vanilla/bench-base',
             '--meter', "$meter/meter.jar", '--session-probe', './test-probes/SessionProbe.jar')
python -B "$bench/session_suite.py" @session --out ./cipher-check --wire-probe ./test-probes/WireProbe.jar
python -B "$bench/session_suite.py" @session --out ./cipher-series
python -B "$bench/report.py" ./cipher-series/results.json --strict --ticks ./cipher-series
```

The `large_frames` and `large_bytes` fields count framed clientbound data
of at least 8 KiB, including its length prefix, once per outer frame.
They measure the available payload by size. A particular buffer can still
take the Java path, for example if the memory is non-contiguous.

## Large modpack data

The 1.20.1 pack test is a separate single-observer workload. Its source
manifest, exclusions and schema helper are described in the
[large modpack section](../../docs/NETWORK_BENCHMARKS.md#large-modpack).
Run `python -B "$bench/pack_report.py" --order "$bench/modpack-verification.json"`
to validate the published counters and paired digests. The separate results
archive includes the raw per-tick CSV files, the single-observer harness
and the extra server probe in `pack/fixture`. From the extracted archive run
`python -B pack_report.py modpack-results.json --ticks pack --order modpack-verification.json`
to recompute the JVM metrics and compare the digests. Each server digest
corresponds to the independently decoded packets in that same connection.

## Component benchmarks

Run from the repository root. The replay input files are produced by the
recording mode above. The Java benchmark also runs without a trace.

```bash
./gradlew -PwithNetworkNative :26.1.2-fabric:codecBench -PnetworkTrace=/path/to/sample1-entities.bin
cargo run --locked --release --manifest-path rust/nephritis_net/Cargo.toml --example terrain -- /path/to/sample1-chunks.bin
cargo run --locked --release --manifest-path rust/nephritis_net/Cargo.toml --example cipher
```

The Java loop reports the median of seven rounds after three warmups. CPU
time uses the current thread's clock, which can be coarse on Windows. Wall
time is measured separately. Allocated bytes are JVM heap bytes only. The
terrain example reports seven-run median times for a fixed input. It groups
chunk packets for Zstd and compresses each packet independently for zlib.
The cipher example alternates two Rust library adapters over identical
generated ciphertext. Each trial processes 2 MiB. Timings include creating
the decryptor and copying the input for the in-place adapter. Four warmup
rounds precede nine measured rounds. The program checks the plaintext
after each trial.
