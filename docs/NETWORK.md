# Network module

## Choosing a configuration

On a normal server, leave `codec=vanilla`. Clients need no extra mod or
handshake for this path. It retains the configured Minecraft compression
threshold, packet types, tracking distances and update schedule. A vanilla
client may receive different valid DEFLATE bytes for the same packet.

For a direct connection between two Nephritis installations, use the same
`codec=zstd` or `codec=lz4` in both copies of
`config/nephritis-network.properties`. Both ends need a matching bundled native
JNI library (supported on Java 17, 21, and 25) and an active Minecraft compression pipeline. See
[building and native access](BUILDING.md). A missing capability, different
codecs or an unmodified peer keeps the connection on the standard protocol.
Keep the vanilla codec behind a proxy, packet translator or any middlebox
that terminates Minecraft framing. Plugin messages may traverse those hops
even when the new frames cannot.

All switches are independent of the entity presets. Restart after editing.
A JVM property such as `-Dnephritis.network.flush=false` overrides the file
for that process. Use `-Dnephritis.network.enabled=false` to compare against
the rest of Nephritis with all network changes disabled. Separate the effect
of the pre-existing mod from the network module when measuring performance.

| Key | Default | Effect |
|---|---|---|
| `enabled` | true | Master switch for network Mixins and negotiation |
| `serialization` | true | VarInt and VarLong size and packed writes |
| `packedLongs` | true | Write long arrays into pre-sized heap buffers in network byte order (remains active even when VarInt/VarLong serialization yields to Krypton) |
| `tracking` | true | Avoid the indirect passenger traversal on empty vanilla vehicles |
| `bitsetTracking` | true | 3-Tier BitsetSoA entity tracker replacing $O(E \times P)$ `ChunkMap` scans with incremental per-tier `AreaMap`s, dynamic `long[]` bitsets, `AND-NOT` despawns, and `TZCNT` dirty loops. Requires `tracking` (auto-yields to Moonrise/VMP/Async/Skein/Sable/Valkyrien Skies/C2ME-tracking) |
| `flush` | true | Consolidate consecutive eligible flush requests on the socket event loop |
| `deferWakeups` | true | Submit all non-terminal buffered server-thread writes via `lazyExecute` without a selector wakeup per packet. Requires `flush` and Minecraft 1.21+ |
| `phaseFlush` | true | Lazy server-thread flush-hold windows outside `tickChildren` (`beforeTick`, `afterTick`, `pollTask` on `1.21.1`–`1.21.8` with 1 ms cap, and `PacketProcessor.processQueuedPackets()` on `1.21.10+`). Requires `flush` and Minecraft 1.21+ |
| `tickFlush` | false | Also group eligible writes within a server tick, with a 2 ms scheduled escape |
| `compression` | true | Enable the buffer-based zlib path and allow optional codecs |
| `nativeZlib` | true | Use libdeflate on eligible large direct buffers |
| `encryption` | false | Allow native AES-128/CFB8 for large contiguous writes and reads |
| `codec` | vanilla | Choose the optional clientbound codec, either `zstd` or `lz4` |
| `batching` | true | Allow multiple encoded packets per negotiated frame (including small-packet groups) |
| `entityColumns` | true | Enable reversible columns for eligible short entity groups |
| `chunkCache` | false | Reuse compression results on exact repeated chunk or light bytes |
| `particleFilter` | true | Filter non-forced `ClientboundLevelParticlesPacket` server-side according to each client's `ParticleStatus` (`ALL` untouched, `MINIMAL` drop, `DECREASED` drop 1/3 and promote kept 2/3 to `alwaysShow=true`). Minecraft 1.21.4+ |
| `particleBackpressure` | false | Drop non-forced particles when a connection's Netty outbound buffer exceeds `backlogShedKilobytes` for >= 250 ms |
| `backlogShedKilobytes` | 256 | Outbound Netty buffer threshold in KiB for `particleBackpressure` |
| `coalesceBlockUpdates` | false | Opt-in chunk-level block-update coalescing (`BlockCoalescer`, adapted from Pulse GPL-3.0) with strict non-block ordering barrier and fake-block safety |
| `blockCoalesceThreshold` | 512 | Minimum consecutive changed blocks in a single chunk before replacing them with one `ClientboundLevelChunkWithLightPacket` |
| `thinMobVelocity` | false | Opt-in velocity packet thinning for crowded vanilla mobs (never alters players, vehicles/passengers, gliding/boss/velocity-visual/modded mobs, knockback, jumps, falls, or stops) |
| `mobVelocityInterval` | 10 | Minimum tick interval between routine horizontal velocity packets when `thinMobVelocity=true` |
| `pacePushedMobs` | false | Opt-in push-impulse sync pacing for crowded vanilla mob pens (covers vanilla `Entity.push(Entity)` and Nephritis `CrammingDispatcher`) without changing server physics |
| `networkThreadPerPlayer` | auto | Adaptive Netty event-loop scaling (`auto`, `true`, `false`) with `LeastLoadedChooser` per-loop balancing. `auto` keeps vanilla sizing on Windows, integrated servers, high-core hosts, and whenever `-Dio.netty.eventLoopThreads` is set |
| `networkThreads` | 0 | Explicit Netty event-loop thread count (`> 0` overrides `networkThreadPerPlayer`; capped at 64) |

Disabling `compression` restores the original Minecraft compression handlers.
Minecraft still negotiates compression according to server.properties.
Disabling `encryption` leaves the original cipher active on encrypted sessions.
The mod never changes online mode, authentication, keys or the cipher suite.
Disabling `batching` still permits single large negotiated operations.
Disabling `flush` also turns off `tickFlush`, `deferWakeups`, and `phaseFlush`. Compression and flush control
do not require each other. Live counters are available via `/nephritis network [status|reset]`.

## Hot paths and ordering

* The writer emits ordinary two's-complement Minecraft VarInts. It combines
  up to four bytes in a little-endian store, including continuation bits.
  Negative values still take five or ten bytes. Decoding of standard packets
  remains in Minecraft.
* For at least 32 longs, an ordinary FriendlyByteBuf wrapping exactly an
  UnpooledHeapByteBuf can write directly into its backing byte array. A
  big-endian Java VarHandle supports unaligned fields. The fast path requires
  space for the entire write including its VarInt prefix on older protocols.
  Newer fixed-length fields have no prefix. A short array, custom wrapper,
  read-only view, slice, direct buffer or required resize keeps the original
  implementation. This code does not cache mutable world or chunk objects.
* For a vanilla entity with an empty passenger list, the tracked range is
  the original scaled range. With `bitsetTracking=true` (default unless Moonrise,
  VMP, Async, Skein, Sable, Valkyrien Skies, or C2ME entity tracking is installed), `BitsetEntityTracker` replaces vanilla's
  $O(E \times P)$ `ChunkMap.move()`, `addEntity()`, `removeEntity()`, and
  `tick()` visibility loops with a pure-Java 3-Tier SoA spatial index (`r=5` for
  <= 64-block mobs, `r=9` for <= 128-block entities, `r=vd+1` for > 128-block
  entities and passenger-elevated vehicles), dynamically sized `long[]` bitsets
  (1 word up to 64 players, growing seamlessly beyond 512 with `free_list` slot
  reuse), `AND-NOT` bulk despawns, `Long.numberOfTrailingZeros` dirty-filtered
  candidate loops, `spectatorMask` filtering, and `PlayerChunkSender` chunk
  sent/drop invalidation on `1.21+`. It preserves exact vanilla visibility
  (cylindrical `ChunkTrackingView` on `1.21+`, Chebyshev on `1.20.1`, custom
  `broadcastToPlayer` overrides, and `entityMap.values()` `sendChanges()` order).
  Live oracle verification is available via `-Dnephritis.network.verifyTracking=true`.
* A single server-side gate classifies movement, head rotation, velocity,
  metadata, chunk-with-light and light packets before the original encoder.
  Other packet types form ordering boundaries. The gate only consolidates
  explicit flush requests. It drains at an event-loop boundary, a barrier,
  backpressure, 128 requests, handler removal or disconnect. The optional
  tick window uses markers on the same event loop. Its scheduled escape
  depends on the loop being runnable. No timer controls the update rate.
* On supported Netty socket loops, `deferWakeups` uses `lazyExecute` for all
  non-terminal packets that the server thread sends while flushing is already
  suspended (by vanilla `tickChildren` or by `phaseFlush`). The very same
  `Runnable` goes into the same FIFO. The next regular task, including vanilla's
  flush at the end of the window, wakes the selector. Terminal packets, flush
  requests, other threads, and unknown loops use ordinary `execute()`. Removing
  the gate detaches the optimization. Minecraft 1.20.1 has no suspension scope.
* `phaseFlush` (1.21+) lazily extends flush suspension outside `tickChildren` to
  before-tick hooks (`tickServer` HEAD -> handoff into `tickChildren`), after-tick
  hooks (`tickChildren` RETURN -> `tickServer` RETURN at priority 1500, after
  Fabric `END_SERVER_TICK`), inter-tick client-packet tasks (`waitUntilNextTick`
  / `pollTask` on `1.21.1`–`1.21.8`, bounded by a 1 ms cap), and Mojang's
  `PacketProcessor.processQueuedPackets()` batch on `1.21.10+`. Only connections
  that actually send a non-terminal packet during a phase enter the held list,
  so idle connections incur zero work and zero empty wakeups.
* `particleFilter` (1.21.4+) inspects each recipient's `ClientInformation.particleStatus()`
  before encoding non-forced `ClientboundLevelParticlesPacket`s: `ALL` is untouched,
  `MINIMAL` is dropped server-side, and `DECREASED` drops 1/3 deterministically
  and marks the kept 2/3 `alwaysShow=true` so the client does not thin them a
  second time. Optional `particleBackpressure` drops non-forced particles only
  when a channel's outbound queue exceeds `backlogShedKilobytes` continuously
  for at least 250 ms.
* Optional `coalesceBlockUpdates` buffers consecutive real-world single-block
  and multi-block updates per chunk on a connection, immediately draining in
  exact FIFO order before any non-block packet (or when flushing resumes). When a
  single loaded chunk accumulates at least `blockCoalesceThreshold` changes (and
  all states match the live world, preserving fake/plugin blocks untouched), it
  emits one `ClientboundLevelChunkWithLightPacket` instead of individual updates.
* Optional `thinMobVelocity` and `pacePushedMobs` stay off by default so vanilla
  mob motion cadence is unchanged unless opted in. When enabled, a `ClassValue`
  filter restricts them strictly to ordinary vanilla `Mob` classes (excluding
  players, vehicles/passengers, gliding/boss/velocity-visual mobs, and modded
  mobs), always forwarding knockback (`hurtMarked`), stops, and vertical motion
  (`|vy| > 0.08`) immediately without changing server physics.
* Adaptive Netty thread scaling (`networkThreadPerPlayer` / `networkThreads`)
  replaces Netty's round-robin loop chooser with `LeastLoadedChooser` tracking
  live connections per event loop. In `auto` mode it remains inactive on Windows,
  integrated servers, high-core hosts, and whenever `-Dio.netty.eventLoopThreads`
  is explicitly set.
* The zlib writer uses NIO views when possible. Direct inputs of at least
  8 KiB can use an independent libdeflate stream. Each standard frame still
  carries its original uncompressed length. Small writes stay in Java.
  Incompatible buffers and thresholds fall back to Minecraft. Native JNI failure
  before commit leaves the input available to the Java deflater.
* AES-128/CFB8 uses RustCrypto for sending and the batched
  `ghast_protocol::crypto::Cfb8Decryptor` for receiving. The receiver
  copies ciphertext to the output for in-place decoding, preserving the
  source for feedback and fallback. Each large read constructs a decoder
  with the connection's existing key and that direction's current IV.
  Ghast allocates 1 KiB of native scratch blocks for this operation.
  A large direct operation can switch back to JCE on the next small fragment.
  Feedback is committed after a successful update. Temporary parameter
  buffers are cleared. No key or IV is part of a compression cache.
* The optional chunk cache stores a copy of serialized bytes and the
  independent compressed output in one bounded arena per active event-loop
  thread. It compares length, codec and **every input byte**. Each packet is
  still serialized for its recipient. A hit only replaces the compression
  calculation. Entries become ineligible after 50 ms, 32 entries or 1 MiB
  of input plus output. Storage is reused until thread exit. No world or
  packet object is retained, and there is no delayed chunk queue.

## Negotiated frames v1

The server registers an optional PLAY payload, `nephritis:frames_v1`.
The client waits for the channel, installs its decoder first and announces
one codec byte. The server enables the matching outbound encoder only on
that connection, only next to the original Minecraft compression handler.
Local in-memory connections, login, configuration and serverbound gameplay
continue to use Minecraft framing. The client keeps accepting standard
frames throughout the connection. The server can fall back to them at
any outbound boundary without another handshake.

The outer Minecraft length prefix and stream encryption remain intact.
The inner envelope replaces the zlib body only on the negotiated path.

| Offset | Bytes | Value |
|---|---:|---|
| 0 | 5 | Canonical VarInt −1, invalid as a vanilla uncompressed length |
| 5 | 3 | ASCII NP and version 1 |
| 8 | 1 | 1 for Zstd, 2 for a raw LZ4 block |
| 9 | 1 | Packet count, 1 through 128 |
| 10 | 4 | Uncompressed size, big-endian, up to 512 KiB |
| 14 | 1 | Layout 0 for rows or 1 for short entity columns |
| 15 | variable | Independent compressed payload |

Rows contain a canonical VarInt length followed by the exact Minecraft
packet ID and body. At most 32 chunk/light writes share a group. Small gameplay
packets (particles, sounds, block updates, entity events, animations, attributes,
equipment) form `SMALL` row groups that compress whenever at least 2 packets
reach 128 bytes and compress strictly smaller than raw; other multi-packet groups
require 256 bytes, and a single record must reach 8 KiB for a native call.
Oversized packets, non-beneficial encodings and
unsupported handlers take the ordinary path. Coalesced promises complete
with the transport write. No gameplay packet is replaced with a synthetic
entity event. Closing a channel fails and releases pending unflushed writes.

The optional short layout transposes 16–128 records of 2–31 bytes into a
length column and ragged byte columns. The second body byte uses a reversible
delta modulo 256. The mapping is lossless even when the entity ID takes more
than one byte. For Minecraft 26.1.x the `ghast-entity` protocol 775 filter
also checks packet IDs. Older versions use the Minecraft class filter without
guessing a protocol table. A length or type outside this layout uses ordinary
rows. Rust checks the decoded size, row count, lengths and entire input
before Java gets the offsets and lengths as separate contiguous arrays.
Malformed negotiated frames fail closed. Reinterpreting their bytes as a
vanilla packet would risk partial dispatch and desynchronization.

The network library exports a zero-dependency direct-`ByteBuffer` JNI entry point
(`Java_me_nakoulaf4_nephritis_network_NetworkNative_callNative`) backed by one
synchronous C ABI entry point (`nephritis_net_v1`). The Java adapter extracts
and loads the library once via `System.load` (content-addressed in `java.io.tmpdir`)
and passes direct `ByteBuffer` slices with explicit `(position, remaining)` bounds
on Java 17, 21, and 25. The library borrows disjoint ranges only while the call is
active via `GetDirectBufferAddress`/`GetDirectBufferCapacity`. No Rust thread,
world pointer, Java callback, server loop or connection state is required. The
existing entity simulation library has a separate lifecycle.

## Compatibility and source review

The Mixin plugin uses **surgical per-subsystem compatibility** instead of disabling the whole network stack when another optimization mod is installed:

* **Krypton / Krypton FNP / Krypton Reprocessing / KryptonPlus**: yield only Netty pipeline codecs and VarInt/VarLong serialization; keep `BitsetEntityTracker`, `packedLongs`, `deferWakeups`, `phaseFlush`, `particleFilter`, event-loop scaling, and all entity engines active.
* **Krypton Hybrid / VeloNet**: yield pipeline codecs, VarInt/VarLong, and flush consolidation; keep `BitsetEntityTracker`, `packedLongs`, and `particleFilter` active.
* **NEB (`nebw`) / ViaFabric / ViaForge / ZSTD Compresser / `sendpacketsrust`**: yield only pipeline codecs; keep `BitsetEntityTracker`, VarInt/VarLong, `packedLongs`, `deferWakeups`, `phaseFlush`, and `particleFilter` active.
* **PulseNet (`pulsenet`)**: yield flush, particles, mob traffic, event loop, and negotiated batching/codec; keep `BitsetEntityTracker`, VarInt/VarLong, `packedLongs`, and `compression`/`nativeZlib` active.
* **VMP (`vmp`)**: yield `tracking`/`bitsetTracking`, `deferWakeups`, and `eventLoop`; keep `phaseFlush`, serialization, `packedLongs`, `compression`/`nativeZlib`, and `particleFilter` active.
* **Moonrise / Async / Skein / Sable / Valkyrien Skies / Aeronautics / C2ME entity tracking**: yield only `tracking`/`bitsetTracking` (plus any physics/entity hooks where required); keep Netty flush, compression, and serialization active.
* **Connectivity / ServerCore**: no overlap with Nephritis's network or entity-tracking hooks; all Nephritis network optimizations remain active.

An existing Netty `FlushConsolidationHandler` prevents adding another gate. The startup log
and `/nephritis status` record the exact active flags and yielded subsystems. A mod that rewrites the pipeline after
negotiation may require `codec=vanilla`. Verify each modpack's combination
of network Mixins before deployment.

The [source references and notices](../LICENSES.md) pin the inspected
revisions. The choices below apply to those revisions.

| Reference | Decision |
|---|---|
| Krypton and Krypton Hybrid | Use one gate, explicit barriers, bounded groups, pooled buffers and class-based eligibility. Hybrid's reviewed compression enum offers zlib and Zstd. Keep tracking semantics in Minecraft. |
| VeloNet | Its cipher Mixin uses JCE buffer updates. Use direct buffers and direction-specific state. The network library uses zero-copy direct-`ByteBuffer` JNI throughout. |
| NotEnoughBandwidth | Group already encoded packet bodies around flush boundaries. Avoid stateful chunk deltas and changes to the player's loading radius. |
| [networkop](https://www.curseforge.com/minecraft/mc-mods/networkop) and [ZSTD Compresser](https://modrinth.com/plugin/zstd-compresser/version/IeJnb2hx) | Public ideas about grouping and compression only. The envelope and grouping logic are independent. |
| Supplied sendpacketsrust archive | Static inspection of the bundled classes showed JNI LZ4 entry points and a Java fallback. This overlaps with block compression. No archive code, library or UI is used. |
| ghast-entity, ghast-protocol, mcproto-codec and Slipstream | Use the Rust crates for their supported packet filter, batched stream decryption and VarInt parser. Resolve adapter handles once. No Paper dependency. |
| [Pulse](https://github.com/Pulse-MC/Pulse) | GPL-3.0 server core. Adapted `PulseBuffer.java` chunk-level block-update coalescing into opt-in `BlockCoalescer` with an explicit non-block FIFO ordering barrier and fake-block safety across `1.20.1`–`26.1.2`. |
| [PulseNet](https://github.com/borisshoes/PulseNet) | OSL-3.0 mod (license-incompatible — **zero code copied or read**). Public README ideas motivated clean-room GPL-3.0 implementations of `PhaseFlush`, `ParticleFilter`, opt-in `MobTrafficControl`, `NetworkEventLoops`, and expanded `SMALL` packet batching; binary JAR used locally only for coexistence and head-to-head comparison benchmarks ([NETWORK_PULSE.md](NETWORK_PULSE.md)). |
| [Pumpkin](https://docs.pumpkinmc.org/about/benchmarks), [Horizon](https://github.com/horizon-rust/horizon/blob/main/docs/performance/server-benchmarks.md) and [Soulshale](https://docs.soulshale.org/benchmarks/players-and-tick-time) | Their full-server experiments inform the choice of metrics. They use different software, worlds and workloads. The [local comparisons](NETWORK_BENCHMARKS.md) use the same Minecraft version and test fixture. |
