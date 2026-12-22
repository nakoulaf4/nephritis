# Network measurements for revision 2cfc3ad

This report preserves the original measurements, including the Fabric slowdown.
See [the follow-up comparison](NETWORK_TICKS.md) for the current JARs, the previous
release and the disabled network module on matching workloads.

The most repeatable gains in this workload were lower Java allocation
and lower server CPU use compared with turning off the network module.
**Tick time varied.** On Fabric the default median went up 11.3% in the
main test and down 2.6% in the separate, quieter test. The traffic effect
also depends on the mix of packets. Zstd saved 5.3% against the default
on the 1.21.1 travel route and 28.0% against the disabled module in a
stationary, heavily modded 1.20.1 session.

This report separates four timing studies on one measured build. Together
they comprise **123 accepted launches and 142,200 measured ticks**.
Additional probes compare packet order and contents outside those timings.
All measurements are local to one Windows x64 host. None is a player
capacity estimate.

* [Main 1.21.1 comparison](#dedicated-server-results) includes Vanilla, Krypton and NEB.
* [Sensitivity to background load](#sensitivity-to-background-load) repeats nine profiles.
* [Encrypted connections](#encrypted-1211-sockets) compare JCE and Panama.
* [Packet checks](#byte-and-lifecycle-checks) include passenger changes and visibility.
* [Large modpack](#large-modpack) covers the modified DSIW server and its limitations.
* [Component results](#component-results) isolate the codecs and serialization.
* [Distribution verification](#distribution-verification) ties these observations to the packaged JARs.

## Workload

These are local measurements of dedicated Minecraft Java 1.21.1 servers
on one Windows 11 Pro machine with a Core i5-13400F and 16 GB of RAM.
The JVM was Temurin 25.0.5.1 with a 512–1600 MiB heap, four active
processors and two Netty event loops. Server affinity was 4, 6, 8, 10.
The Python 3.15.2 clients ran on logical processors 0 and 2. The
[reproduction instructions](../bench/network/README.md) include the
meter, workload generator and independent decoders.

Each launch used a fresh copy of the same normal world, seed 146772.
The setup pre-generated the travel area, advanced the world 2,400 ticks
to settle fluids and saved it before testing. View distance was 6,
simulation distance 4 and the compression threshold 256 bytes.
Offline-mode protocol clients connected over IPv4 loopback. The main
fixture omits encryption. The separate encrypted fixture is described
below. Neither measures Internet latency or authentication throughput.

Six of twelve spectators moved between X=288 and X=416 every 100 ticks.
The other six watched 128 armor stands turn by 12 degrees every two ticks.
Every client sent look updates at 20 Hz. The vanilla tracker decided which
updates to send. Each JVM ran 400 warmup ticks before the 1,200-tick
measurement interval. Client markers bracketed each sample. The server
meter recorded each tick and cumulative counters. Wire taps and packet
recording were disabled during the timed runs.

The comparison uses three launches per profile. The second pass reverses
the first and the third uses a fixed shuffle. Every profile uses the same
instrumentation. A separate host counter estimates CPU used outside the
server and clients. Before collecting the samples, the threshold for
retrying an overloaded run was fixed at three other busy cores averaged
over its measurement window. Raw counters for interrupted and repeated
attempts stay separate from the summary.

## Reading the table

* MSPT is mean time inside the server tick. The next column gives its
  95th percentile. Waiting for the next tick is excluded.
* CPU is process CPU time divided by elapsed time, in cores. It includes
  server threads, event loops, JIT and garbage collection. The Python
  clients run in a separate process.
* Heap is the allocation rate across JVM threads in decimal MB per second.
  It excludes native and direct-buffer storage.
* S2C is the sum of framed bytes received by all clients in decimal MB,
  including Minecraft length prefixes. TCP/IP overhead is excluded.
* Flushes count Netty `ChannelOutboundBuffer.addFlush` calls, including
  empty ones. One call can produce zero or more socket writes.
* Pose gaps are inter-arrival times for one tracked stand on each observer.
  The mean and p95 include scheduling and client decoding time.

### Profile key

| Name | Installation and network settings |
|---|---|
| vanilla | Mojang server |
| fabric | Fabric Loader 0.20.1 with Fabric API 0.116.19 |
| krypton | Fabric with Krypton 0.2.8, which selected Java compression and encryption on this host |
| off | Fabric with Nephritis and `enabled=false` |
| neph | Fabric with Nephritis defaults, vanilla framing |
| cache | Same with `chunkCache=true` |
| tick | Defaults with `tickFlush=true` |
| zstd | Defaults with `codec=zstd`, clients opted in |
| zcache | Zstd with `chunkCache=true` |
| neo | NeoForge 21.1.268 |
| neb | NeoForge with NotEnoughBandwidth 0.3.18+prototype+teacon and its own client negotiation |
| neooff | NeoForge with Nephritis and `enabled=false` |
| neoneph | NeoForge with Nephritis defaults |
| neozcache | NeoForge with negotiated Zstd and `chunkCache=true` |
| noffm | Fabric defaults with `nativeZlib=false` |
| nozlib | Fabric defaults with the compression hook disabled |
| noflush | Fabric defaults with `flush=false` |
| notrack | Fabric defaults with `tracking=false` |
| noserial | Fabric defaults with `serialization=false` |
| rows | Negotiated Zstd with `entityColumns=false` |
| single | Negotiated Zstd with `batching=false` |
| lz4 | Fabric defaults with `codec=lz4`, clients opted in |

Compare each loader with its own control. The disabled profiles retain the pre-existing entity module
so that its effects can be separated from networking. The same workload driver decoded both negotiated formats independently.

## Dedicated server results

Each row gives the independent median of three one-minute runs with 12 clients.
Use the [raw samples](../bench/network/results.json) to inspect the spread.
All 66 runs delivered 8,640 chunks and 307,200 tracked stand updates each.
They matched on all three workload signatures. Processing other players’
look packets can vary with client scheduling, so total packet counts vary.
The mean gap for an individual stand ranged from 149.94 to 150.03 ms.

| Profile | Runs | MSPT | p95 ms | CPU cores | Heap MB/s | S2C MB | Flushes | Pose ms | p95 gap ms |
|---|---:|---:|---:|---:|---:|---:|---:|---:|---:|
| vanilla | 3 | 1.076 | 2.188 | 0.199 | 34.08 | 50.01 | 28796 | 150.00 | 151.52 |
| fabric | 3 | 1.081 | 2.134 | 0.223 | 34.05 | 50.01 | 28792 | 150.00 | 151.39 |
| krypton | 3 | 1.062 | 2.060 | 0.138 | 29.16 | 51.74 | 28796 | 150.00 | 151.53 |
| neo | 3 | 1.122 | 2.205 | 0.217 | 34.51 | 50.00 | 28808 | 150.00 | 151.84 |
| neb | 3 | 1.195 | 2.473 | 0.133 | 29.57 | 51.84 | 45590 | 150.00 | 152.06 |
| off | 3 | 1.247 | 2.279 | 0.200 | 33.91 | 50.01 | 28794 | 150.00 | 151.58 |
| neph | 3 | 1.388 | 2.586 | 0.126 | 14.43 | 50.24 | 21785 | 150.00 | 152.18 |
| cache | 3 | 1.257 | 2.313 | 0.090 | 14.29 | 50.24 | 21025 | 150.00 | 152.00 |
| zstd | 3 | 1.186 | 2.382 | 0.112 | 13.57 | 47.57 | 22234 | 150.00 | 151.63 |
| zcache | 3 | 1.118 | 2.248 | 0.092 | 13.62 | 47.57 | 20874 | 150.00 | 151.59 |
| tick | 3 | 1.113 | 2.124 | 0.102 | 14.41 | 50.24 | 15492 | 149.99 | 152.21 |
| neooff | 3 | 1.143 | 2.226 | 0.213 | 34.42 | 50.01 | 28792 | 149.99 | 151.54 |
| neoneph | 3 | 1.235 | 2.324 | 0.117 | 14.90 | 50.24 | 21503 | 150.00 | 159.61 |
| neozcache | 3 | 1.083 | 2.132 | 0.117 | 14.01 | 47.49 | 20320 | 150.00 | 151.68 |
| noffm | 3 | 1.176 | 2.295 | 0.195 | 14.36 | 50.01 | 21166 | 150.00 | 151.61 |
| nozlib | 3 | 1.084 | 2.097 | 0.182 | 19.03 | 50.01 | 19806 | 150.00 | 151.59 |
| noflush | 3 | 1.152 | 2.150 | 0.124 | 14.18 | 50.22 | 28802 | 150.00 | 155.85 |
| notrack | 3 | 1.183 | 2.136 | 0.116 | 29.30 | 50.24 | 21102 | 150.00 | 151.52 |
| noserial | 3 | 1.132 | 2.125 | 0.104 | 14.42 | 50.24 | 19394 | 150.00 | 152.02 |
| rows | 3 | 1.093 | 2.171 | 0.130 | 13.57 | 48.31 | 20725 | 150.00 | 151.43 |
| single | 3 | 1.099 | 2.079 | 0.123 | 14.43 | 50.27 | 19115 | 150.00 | 151.60 |
| lz4 | 3 | 1.073 | 2.146 | 0.095 | 13.46 | 76.91 | 20688 | 150.00 | 181.26 |

## Differences from controls

Each entry is the change in the median relative to the named control.
Negative numbers mean a smaller value. The loader affects comparisons to
vanilla. The disabled controls isolate the network module from the rest of Nephritis.

| Profile | Control | MSPT | p95 | CPU | Heap | S2C | Flushes |
|---|---|---:|---:|---:|---:|---:|---:|
| neph | vanilla | +29.0% | +18.2% | −36.6% | −57.7% | +0.5% | −24.3% |
| neph | off | +11.3% | +13.5% | −36.8% | −57.4% | +0.5% | −24.3% |
| neph | fabric | +28.5% | +21.2% | −43.4% | −57.6% | +0.5% | −24.3% |
| neph | krypton | +30.8% | +25.6% | −8.5% | −50.5% | −2.9% | −24.3% |
| cache | neph | −9.4% | −10.6% | −28.7% | −1.0% | ≈ 0% | −3.5% |
| tick | neph | −19.8% | −17.9% | −19.2% | −0.1% | ≈ 0% | −28.9% |
| zstd | neph | −14.6% | −7.9% | −10.9% | −5.9% | −5.3% | +2.1% |
| zcache | vanilla | +3.8% | +2.8% | −54.0% | −60.0% | −4.9% | −27.5% |
| zcache | zstd | −5.8% | −5.6% | −18.5% | +0.3% | ≈ 0% | −6.1% |
| neoneph | neooff | +8.0% | +4.4% | −44.9% | −56.7% | +0.5% | −25.3% |
| neoneph | neb | +3.3% | −6.0% | −11.9% | −49.6% | −3.1% | −52.8% |
| neozcache | neb | −9.3% | −13.8% | −11.9% | −52.6% | −8.4% | −55.4% |

### Between-run ranges

Three runs on a single machine do not establish statistical significance.
These are the lowest and highest run means. The p95 column above is within each run.

| Profile | MSPT | CPU cores | Heap MB/s | S2C MB |
|---|---:|---:|---:|---:|
| vanilla | 1.073–1.259 | 0.198–0.214 | 34.02–34.21 | 49.98–50.01 |
| fabric | 0.943–1.168 | 0.194–0.223 | 34.03–34.11 | 50.01–50.01 |
| krypton | 0.929–1.195 | 0.126–0.148 | 29.12–29.30 | 51.73–51.74 |
| neo | 1.103–1.451 | 0.197–0.233 | 34.50–34.69 | 49.97–50.00 |
| neb | 1.019–1.564 | 0.096–0.153 | 29.54–29.78 | 51.83–51.84 |
| off | 1.101–1.307 | 0.178–0.200 | 33.89–33.95 | 50.01–50.01 |
| neph | 0.960–1.399 | 0.103–0.165 | 14.35–14.46 | 50.23–50.24 |
| cache | 0.951–1.313 | 0.058–0.117 | 14.19–14.37 | 50.21–50.24 |
| zstd | 0.951–1.284 | 0.100–0.122 | 13.56–13.60 | 47.54–47.57 |
| zcache | 1.074–1.231 | 0.091–0.098 | 13.59–13.75 | 47.56–47.57 |
| tick | 0.952–1.160 | 0.081–0.143 | 14.39–14.54 | 50.24–50.25 |
| neooff | 1.108–1.171 | 0.209–0.218 | 34.40–34.53 | 49.96–50.01 |
| neoneph | 1.007–1.250 | 0.115–0.130 | 14.81–14.94 | 50.21–50.24 |
| neozcache | 0.967–1.094 | 0.111–0.136 | 13.99–14.03 | 47.49–47.49 |

The measured load outside the JVM and client driver ranged from 0.43 to 2.93 cores.

### What changed in this workload

* On Fabric the default configuration used 36.8% less server CPU and
  allocated 57.4% fewer JVM bytes than the same mod with networking off.
  The median tick took **11.3% longer**. Against Krypton the same run
  medians give 8.5% lower CPU and 50.5% lower allocation, with 30.8% longer
  ticks. CPU measures all JVM threads. MSPT measures a specific part of the
  server thread. These outcomes can move in opposite directions.
* On NeoForge the default path used 44.9% less CPU and allocated 56.7%
  fewer JVM bytes than the disabled control, with 8.0% longer ticks.
  Against NEB the default path sent 3.1% fewer bytes. Negotiated Zstd
  and the cache sent 8.4% fewer bytes and used 52.6% less Java heap
  allocation per second than NEB. These tests did not reproduce a
  several-fold reduction in total traffic.
* Disabling only the empty-passenger shortcut raised heap allocation
  from 14.43 to 29.30 MB/s. Disabling only the compression hook raised
  it to 19.03 MB/s. Keeping the NIO hook but disabling libdeflate gave
  14.36 MB/s and 0.195 CPU cores. The standard zlib bytes were slightly
  smaller in that profile. Individual feature effects do not add up
  linearly.
* The flush gate reduced the median count from 28,802 with `flush=false`
  to 21,785. The optional tick window reduced it further to 15,492.
  The default window avoids waiting for a tick marker. Neither option
  changed the scheduled gameplay updates. The short VarInt test below
  did not establish a serialization speedup.
* Zstd with individual large operations sent 50.27 MB. Grouping records
  sent 48.31 MB, then applying short entity columns brought this to
  47.57 MB. The exact cache saved CPU for the repeated terrain here.
  Wire volume held at 47.57 MB to two decimal places. The vanilla-compatible
  cache profile used 0.090 cores against 0.126 without that cache.
* LZ4 used 0.095 server CPU cores but sent 76.91 MB. Its measured p95
  arrival gap reached 181.26 ms. The independent receiver used a Python
  block decoder for LZ4 and a native-backed Zstd decoder. These intervals
  include decoder overhead. The LZ4 timing cannot predict delay in a
  Nephritis client using the Rust decoder. For conserving bandwidth in
  this workload, prefer Zstd on a supported direct link.

### Exclusions and checks

Of 75 attempts, 66 passed the workload and host-load checks. Nine attempts
exceeded the predeclared three-core limit. Two of those also had extra
chunk deliveries. The first bare NeoForge attempt delivered 8,658 chunks
at 8.38 other busy cores. The first disabled Fabric attempt delivered 8,652
at 11.58 other busy cores. The accepted retries each delivered 8,640.
These attempts are retained separately in the results archive.

The third Fabric Zstd server logged a Mojang public-key service connection
timeout at 01:12:44 local time. The measured window began at 01:12:55.590.
The test used local offline-mode clients and completed its normal packet,
timing and digest checks. That sample is included. All 66 accepted windows
together covered **79,200 ticks and 46,523,592 decoded packets**.

The three Fabric defaults ran at 1.99, 2.76 and 0.53 other busy cores
(rounded). Background activity varies over time, even within the threshold.
The following separate measurement tests how sensitive comparisons are
to a lower host-load threshold.

### Sensitivity to background load

After observing variable background activity in the main matrix, we
specified a second comparison of the nine standard profiles below,
with the host-load limit halved from 3.0 to 1.5 cores. The same server
binaries, build, agent, JVM options, CPU affinity, clients, world and
workload were used. Each profile ran three more times. All 27 attempts
passed, with other processes occupying 0.478–0.854 cores. The
[additional observations](../bench/network/quiet-results.json) account
for 32,400 ticks and 19,049,782 packets. They stay separate from the
22-profile comparison.

| Profile | Runs | MSPT | p95 ms | CPU cores | Heap MB/s | S2C MB | Flushes | Pose ms | p95 gap ms |
|---|---:|---:|---:|---:|---:|---:|---:|---:|---:|
| vanilla | 3 | 0.945 | 1.993 | 0.170 | 34.01 | 50.01 | 28807 | 150.00 | 151.42 |
| fabric | 3 | 0.947 | 2.024 | 0.174 | 34.08 | 50.01 | 28800 | 150.00 | 151.47 |
| krypton | 3 | 0.925 | 1.897 | 0.127 | 29.20 | 51.74 | 28800 | 150.00 | 151.49 |
| off | 3 | 0.963 | 2.051 | 0.203 | 33.89 | 50.01 | 28800 | 150.00 | 151.49 |
| neph | 3 | 0.938 | 1.952 | 0.121 | 14.18 | 50.20 | 19210 | 150.00 | 151.53 |
| neo | 3 | 0.974 | 2.076 | 0.167 | 34.53 | 50.01 | 28794 | 150.00 | 151.54 |
| neb | 3 | 0.969 | 2.173 | 0.097 | 29.56 | 51.84 | 45591 | 150.00 | 152.03 |
| neooff | 3 | 0.970 | 2.060 | 0.210 | 34.33 | 50.01 | 28793 | 150.00 | 151.41 |
| neoneph | 3 | 0.957 | 1.989 | 0.137 | 14.84 | 50.24 | 18917 | 150.00 | 151.44 |

Under these conditions, Nephritis defaults changed median tick time
against the disabled control by −0.025 ms on Fabric (−2.6%) and
−0.013 ms on NeoForge (−1.4%). The sign of the tick-time difference
reversed from the main comparison. Three repetitions per configuration
cannot establish a general MSPT improvement or isolate the cause of
the variation.

The reductions in CPU and allocation held up against the disabled mod.
On Fabric those reductions were 40.6% and 58.2%, respectively. On NeoForge
they were 34.5% and 56.8%. Krypton had slightly lower MSPT than the
Fabric default (0.925 vs 0.938), while the latter allocated 51.4% less
Java heap per second. On NeoForge, NEB used fewer CPU cores than the
Nephritis default in this series (0.097 vs 0.137). The latter sent
3.1% fewer bytes and allocated 49.8% less Java heap per second.

### Earlier comparison

A separate, earlier series used JAR SHA-256
`4029f422d77c4d91486b06b9647c794498a1b568e728b74996ed94d9cb416fb2`.
The retained first comparison has its own 66 samples and 79,200 measured
ticks. The default Fabric profile gave 1.104 MSPT, 0.124 CPU cores,
14.36 MB/s and 50.241 MB sent. The matching disabled control gave
1.199 MSPT, 0.221 cores, 33.94 MB/s and 50.011 MB. The first comparison
stays separate in the raw results archive. Both main comparisons ran
with encryption inactive. Changes in their timings cannot measure the
effect of the newer decryption adapter.

## Encrypted 1.21.1 sockets

The [additional series](../bench/network/encrypted-results.json) used
the same route and observers with a test-only Fabric login handler on
every server. Each synthetic client used a fresh temporary test key on
a loopback connection. After the final login query acknowledgement the
game activated both of its normal cipher handlers. The independent client
used PyCryptodomeX for AES-CFB8 in both directions. This exercises the
encrypted data path without measuring online authentication.

The three controls are Fabric, Fabric with Krypton and Nephritis with
networking off. The pairs `jce/ffm` and `zjce/zffm` change only
`encryption=false/true` within the pair. The first pair uses standard
frames and the second uses Zstd and the exact chunk cache. All seven
profiles use the same test login helper.

[Separate short checks](../bench/network/encrypted-verification.json)
also recorded the original encoded bodies on the server. They matched the
ordered client-side lengths and bytes of **350,285 packets in 24 encrypted
streams**. Combined with the unencrypted checks below this covers 1,054,295
packets in 72 streams. The timing runs omitted this extra instrumentation.

| Profile | Runs | MSPT | p95 ms | CPU cores | Heap MB/s | S2C MB | Flushes | Pose ms | p95 gap ms |
|---|---:|---:|---:|---:|---:|---:|---:|---:|---:|
| fabric | 3 | 0.942 | 2.027 | 0.211 | 34.16 | 50.01 | 28800 | 150.00 | 151.93 |
| krypton | 3 | 0.944 | 1.986 | 0.172 | 29.25 | 51.74 | 28800 | 150.00 | 151.98 |
| off | 3 | 0.957 | 2.009 | 0.215 | 34.04 | 50.01 | 28800 | 150.00 | 151.78 |
| jce | 3 | 0.955 | 1.976 | 0.113 | 14.46 | 50.24 | 18812 | 150.00 | 152.23 |
| ffm | 3 | 0.950 | 1.996 | 0.128 | 16.41 | 50.24 | 18998 | 150.00 | 152.24 |
| zjce | 3 | 0.977 | 2.081 | 0.111 | 13.65 | 47.57 | 19848 | 150.00 | 151.65 |
| zffm | 3 | 0.989 | 2.096 | 0.113 | 13.77 | 47.57 | 19994 | 150.00 | 151.62 |

All 21 timing launches completed with 12 encrypted sockets, yielding
25,200 measured ticks and 14,803,047 decoded packets. The terrain and
pose digests matched the main series. The `verified_streams` field in
the timing files is zero because only the separate checks capture
encoded packet bodies on the server.

The receiver counted frames of at least 8 KiB including length prefixes.
Those accounted for 1.25% of bytes in each standard Nephritis profile,
96.48% in `zjce` and 96.47% in `zffm`. These are frame sizes observed
by the client. Handler boundaries, direct-buffer availability and inbound
TCP fragmentation affect actual native calls.

With standard frames the optional native cipher increased median CPU
use by 12.6% and JVM allocation by 13.5% relative to JCE. With the Zstd
cache, the changes were +1.9% CPU and +0.9% allocation. These results
support keeping the native cipher disabled by default. A large-buffer
decryption gain in isolation does not imply a faster server when most
received messages are short. The test used a Python receiver, so it
provides no client-side game FPS or CPU measurement.

## Tick duration outliers

The raw results archive contains a per-tick CSV for each launch. The
table below uses only the measured windows. The 50 ms threshold is the
duration of a single tick at 20 TPS. One long tick can be followed by
shorter ticks, so this count alone cannot establish a sustained TPS loss.

| Study | Ticks | Longest tick (ms) | Above 50 ms |
|---|---:|---:|---:|
| Main | 79,200 | 38.858 | 0 |
| Lower host load | 32,400 | 15.153 | 0 |
| Encrypted | 25,200 | 17.333 | 0 |
| DSIW | 5,400 | 41.925 | 0 |

## Byte and lifecycle checks

The [verification records](../bench/network/verification.json) describe
separate runs with probes. Those probes were absent from the timing suite.

* Four PLAY sessions with twelve sockets each compared the length and bytes
  of every measured packet after Minecraft encoding and after independent
  decoding by the receiver. SHA-256 was updated in order and compared per
  stream. All **704,010 packets across 48 streams** matched. Each session
  delivered 2,160 chunks and 76,800 stand updates. The sessions covered the
  disabled module, standard framing with the cache, Zstd with tick flush and
  cache, and LZ4 with the cache. Both negotiated runs decoded 1,434 frames,
  including 1,200 groups with the column layout.
* A vanilla-format client completed the scenario on a Zstd-enabled server.
  Loading Krypton or NEB beside Nephritis disabled all Nephritis network
  hooks. The NEB combination completed its own negotiation.
* The 1.21.1 cipher probe used the transformed Minecraft cipher handlers
  in both directions with a temporary test key. The 26.1.2 protocol test
  passed typed packets through Minecraft's own encoder, length framing,
  stream cipher, fragmented input and packet decoder. It also exercised
  late handlers on both negotiated codecs. The Netty tests include immediate
  promise completion, writes from inside callbacks, one failed write for
  128 packets, cancellation, removal, invalid frames and channel shutdown.
* All eight universal JARs started on both corresponding loaders. The matrix
  made three status requests and ping exchanges per ready server. In an
  earlier build, four
  first-start Fabric processes closed an early request immediately after
  the startup message. A control with networking disabled reproduced this
  on 1.21.11. The server thread was waiting for Mojang's authentication
  service keys. Waiting for a response to the local `list` command resolved
  the readiness race. These 48 successful exchanges cover startup and
  status. PLAY was tested separately on 1.20.1 and 1.21.1.
* The native code ran on **Windows x64**. The release verifier checked the
  CPU architecture, ABI name, hashes and consistent contents of the Windows,
  Linux x64, Linux ARM64 and macOS ARM64 libraries in all 16 nested mods.
  The non-Windows libraries were cross-built and await native-host execution.
  Java 17, Java 21 and Java 25 with native access denied passed fallback tests.

### Passenger range and visibility

The [visibility fixture](../bench/network/visibility-results.json) compared
Mojang, Fabric, NeoForge, network-disabled Nephritis, both loaders' default
Nephritis configurations and the two negotiated Fabric codecs. Each
30-second run had four clients, two of them observing the same arrow and
item display. The observers recorded 12 checkpoints and 14 ordered spawn,
passenger and removal events each. **All 16 observers matched** the Mojang
run. The five Fabric profiles also compared the full byte stream for each
of their four clients.

An arrow at 68 blocks became visible with a long-range passenger and left
tracking after dismount. At both positive and negative X, the arrow was
visible at 63.99 and 64.00 blocks and absent at 64.01. A diagonal offset
of 50 blocks along each axis was outside the tracking circle. The fixture
uses decimal teleport coordinates to avoid implicit half-block centering.

A candidate tracker based on a fixed 64-block radius and movement masks
would need additional invalidation for these passenger changes. Chunk
readiness, player view distance, per-entity rules and mod callbacks also
affect who should receive updates. The implementation only shortens the
empty-passenger path. It leaves the tracking decision and pairing events
with the game. Synthetic comparisons of distance loops to other server
engines are excluded from the performance tables.

## Large modpack

The compatibility fixture used the server-eligible JARs from
[DSIW 1.0.0](https://modrinth.com/modpack/dsiw-didnt-say-it-worked/version/R04voSwj)
on Minecraft 1.20.1. The original manifest lists 579 such files. The isolated
test kept 571 with matching SHA-512 digests, added the universal Nephritis
JAR and a test-only channel helper, and used Fabric Loader 0.20.1 in place
of 0.16.14. The loader reported 693 entries including nested modules. The
test used its own server settings and no pack overrides. The synthetic
client used the server's owo and Fabric custom ingredient schemas to complete
the login. A full graphical client was outside this test.

Eight exclusions made this a modified server profile.

* Liquid Burner could not resolve FluidStack. Chickens Shed failed during
  configuration. e4mc was excluded to prevent an external tunnel.
* With Nephritis networking disabled, the recipe packet alone reached
  17,170,829 bytes and exceeded Minecraft's 8,388,608-byte limit. Removing
  All The Trims, Sawmill, Cluttered and Handcrafted still left 8,388,945
  bytes. Removing Another Furniture brought the data under the limit.
  The mod retains Minecraft's size checks.

Both final Java 22 connection probes received 77 chunks, one recipe packet
and data on 99 channels. The Zstd client decoded 19 compressed groups with
columns. The disabled control received standard frames throughout. Both
servers stopped normally. Both logged 124 recipe parsing errors, 85 recipe
container read errors, 92 advancement parsing errors, five failed pack
functions and a missing Falling Trees integration for Jade, among other
startup messages. The isolated JVM also could not contact external services.
These runs establish connectivity on this profile, with those limitations.
They do not certify every mod interaction.

The final pack tests used IPv4 loopback, a single allowlisted test player,
disabled web maps and file transfer, and a separate Java guard for socket
access. During early setup e4mc had started a tunnel and MTR had opened an
HTTP listener on all interfaces despite the game server's loopback setting.
Disable such add-ons before starting an offline-mode fixture. The test
guard and channel helper are absent from Nephritis.

### Timed DSIW workload

Each [sample](../bench/network/modpack-results.json) ran in its own JVM
using a fresh copy of the fixture world. This separate test used JDK
22.0.2, a 384–3900 MiB heap, two Netty loops, four logical server CPUs
and two client CPUs. Both distances were three chunks. A single spectator
received the recipes and initial chunk traffic before measurement.
A forced chunk area held 128 armor stands near the observer. The test
rotated them by 12 degrees every two ticks. After 300 warmup ticks we
measured 600 ticks, about 30 seconds. The three passes used the orders
`off/default/zstd`, `zstd/default/off` and `default/off/zstd`.

Here `off` disables the networking module, `default` keeps vanilla framing
and `zstd` enables the negotiated codec with the exact chunk cache. The
load is mostly movement, with no travel during the measurement. The
initial recipe download is outside the window. The table gives medians
of three launches, in the units of the main table.

| Network | MSPT | p95 ms | CPU cores | Heap MB/s | S2C MB | Flushes | Pose ms | p95 gap ms |
|---|---:|---:|---:|---:|---:|---:|---:|---:|
| off | 9.595 | 11.821 | 0.495 | 145.60 | 0.705 | 60160 | 149.966 | 157.70 |
| default | 10.047 | 11.573 | 0.430 | 144.65 | 0.705 | 8659 | 149.965 | 157.83 |
| zstd | 10.312 | 12.632 | 0.453 | 145.17 | 0.508 | 8716 | 149.947 | 159.84 |

All nine runs delivered 77 chunks before the window and zero chunks inside
it. Each run delivered **25,600 pose updates and 25,600 head rotations**
for the test stands. Per stand, the pose updates consisted of 190
rotation-only packets and ten combined position and rotation packets.
The ordered bytes for each stand matched after mapping the assigned entity
ID to its position in the grid. Mean arrival gaps across launches ranged
from 149.933 to 150.004 ms.

The default profile reduced the median flush count by 85.6% and server
CPU by 13.1% against the disabled module. Median allocation changed by
less than 1%. Zstd reduced framed traffic from 705,373 to 508,043 bytes
(28.0%). A server tick took **longer** at the median with both profiles,
by 4.7% and 7.5% respectively. The three observed MSPT ranges overlap
(9.270–10.395 off, 9.780–10.196 default, 9.750–10.455 Zstd).
There is no demonstrated tick-time improvement on this pack. Background
mod messages varied. The client received 59,287–59,610 packets per window.

The exclusion log retains two pilots and one load-related repeat. The
first pilot failed to observe movement at the initial location outside
the active area. The second pilot counted only the dedicated rotation
packet. Both were excluded before measuring with the corrected fixture.
One complete Zstd launch averaged 3.53 other busy cores, above the
predefined limit of three. Its replacement passed at 2.21 cores.

### DSIW stream equality

Two different interleavings of the stands appeared across JVM launches,
including in the disabled configuration. A comparison of different launches
cannot identify reordering in transit. The [additional order checks](../bench/network/modpack-verification.json)
therefore placed a test-only observer after the game's encoder and used
a separate receiver digest in each connection. These checks loaded one more
Fabric module. They did not contribute to the performance table.

Every digest included the four-byte big-endian length and full packet body
with its ID in arrival order. The begin marker reset the digest and the end
marker was included. All **178,660 packets** matched, including mod messages.
The disabled control covered 59,615, the default configuration 59,541 and
the Zstd configuration 59,504. The last run unpacked 475 groups with columns
during the measurement window. This brings the paired stream checks on
1.20.1 and 1.21.1 to **1,232,955 packets across 75 streams**.

## Component results

The [component CSV](../bench/network/components.csv) gives medians from seven
measured rounds after three warmups. Operations used pooled direct buffers.
CPU clocks have coarse resolution on this Windows host. The times below
are wall times. None of these component ratios predicts a server speedup.

| Operation | Reference | Alternative | Observations |
|---|---:|---:|---|
| VarInt, mixed lengths | 1.25 ns | 1.28 ns packed | No material difference in this loop |
| 8 KiB zlib | 38.10 µs, byte array | 25.37 µs, libdeflate | 8,208 B vs 0 B of measured Java heap per operation |
| 64 KiB zlib | 632.15 µs, byte array | 239.17 µs, libdeflate | 65,552 B vs 0 B of measured Java heap per operation |
| 64 KiB zlib | 632.15 µs, byte array | 615.76 µs, NIO | NIO also removed the measured per-operation array allocation |
| 64 KiB AES-CFB8 encryption | 965.91 µs, JCE | 793.75 µs, Panama | 0 B vs 248 B of measured Java heap per operation |
| 64 KiB AES-CFB8 decryption | 910.18 µs, JCE | 73.59 µs, Panama | Native cipher stays opt-in |

The [Rust adapter comparison](../bench/network/decrypt-adapters.csv) used
the same bytes and fresh decoder state in every trial. At 64 KiB, the
serial RustCrypto path took 811.90 µs per buffer and the batched Ghast path
took 72.43 µs. The batched measurement includes its input copy and decoder
setup. The Java results above include the Panama adapter. The native
decryptor also uses 1 KiB of temporary blocks, outside JVM heap counters.
The clientbound and serverbound traffic mixes differ. A server receiving
small movement packets can spend most of its decryption time in Java.

The 256 captured short groups contained 32,768 packets. Each alternative
encoded the **same** bodies. Including the inner envelope, Zstd went from
96,856 to 57,049 bytes with the column transform, with 4.38 to 4.91 µs per
group. LZ4 went from 138,429 to 73,407 bytes, with 0.85 to 1.15 µs per group.
These are the `trace_2`, `trace_10`, `trace_3` and `trace_11` rows respectively.
Changes in whole-session traffic are smaller because the transfer also
contains chunks and other packet types.

A [separate replay](../bench/network/terrain-levels.csv) covered 543 real
chunk and light packet bodies totalling 15,424,742 bytes in 64 groups.
Zstd level 1 produced 2,735,847 bytes and level 6 produced 2,402,110.
Independent zlib streams at libdeflate level 4 produced 2,483,893 bytes.
Level 5 produced 2,398,944 bytes. The implementation uses level 5 for
standard large zlib frames, Zstd 6 for groups of at least 8 KiB and Zstd 1
for smaller groups. The replay excludes outer framing. The server suite
counts wire bytes with the selected levels and all enclosing frames.

## Distribution verification

The [distribution manifest](../bench/network/distribution.json) lists the
original measured hash and delivered hash of every JAR and network library.
After collecting the timing samples, we rebuilt the Rust libraries with
the same source, lockfile and Rust 1.100.0, remapping diagnostic paths
to remove the local Windows user directory. The universal archives retain
the exact bytes of all Java classes and other entries in each nested mod
except the four rebuilt network libraries.

The Windows DLL's entire executable section (603,648 bytes) is identical.
After accounting for path strings, only linker timestamps and the CodeView
debug identifier differ. Linux and macOS were cross-built. Their code is
not claimed to be byte-identical. They have not been tested on those hosts.
The [verification command](BUILDING.md#checking-the-network-distribution)
checks the distribution hashes, embedded libraries and Windows code section.

The packaged JARs underwent a separate functional run on Windows. One
immediate 1.20.1 Fabric status request ended early. After waiting for the
server console to answer, all 16 loader targets completed three status and
ping exchanges each. The two 26.1.2 nested JARs also passed the protocol
775 codec and Netty lifecycle tests directly. The 1.21.1 sessions repeated
the checks for optional encryption, incompatible peer configuration, and
coexistence with Krypton and NEB.

The additional ordered comparisons matched **1,116,155
packets in 73 streams** on the delivered JARs. The
four unencrypted 1.21.1 runs covered 703,660
packets. Two encrypted runs covered 352,932.
The guarded 1.20.1 DSIW run with Zstd covered 59,563.
These checks are separate from the timed studies and the earlier 75 streams.
