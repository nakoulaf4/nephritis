# Network module

## Choosing a configuration

On a normal server, leave `codec=vanilla`. Clients need no extra mod or
handshake for this path. It retains the configured Minecraft compression
threshold, packet types, tracking distances and update schedule. A vanilla
client may receive different valid DEFLATE bytes for the same packet.

For a direct connection between two Nephritis installations, use the same
`codec=zstd` or `codec=lz4` in both copies of
`config/nephritis-network.properties`. Both ends need Java 22 or newer, a
matching library and an active Minecraft compression pipeline. See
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
| `packedLongs` | true | Write long arrays into pre-sized heap buffers in network byte order. Requires `serialization` |
| `tracking` | true | Avoid the indirect passenger traversal on empty vanilla vehicles |
| `flush` | true | Consolidate consecutive eligible flush requests on the socket event loop |
| `deferWakeups` | true | Submit buffered movement writes without a selector wakeup per packet. Requires `flush` and Minecraft 1.21+ |
| `tickFlush` | false | Also group eligible writes within a server tick, with a 2 ms scheduled escape |
| `compression` | true | Enable the buffer-based zlib path and allow optional codecs |
| `nativeZlib` | true | Use libdeflate on eligible large direct buffers |
| `encryption` | false | Allow native AES-128/CFB8 for large contiguous writes and reads |
| `codec` | vanilla | Choose the optional clientbound codec, either `zstd` or `lz4` |
| `batching` | true | Allow multiple encoded packets per negotiated frame |
| `entityColumns` | true | Enable reversible columns for eligible short entity groups |
| `chunkCache` | false | Reuse compression results on exact repeated chunk or light bytes |

Disabling `compression` restores the original Minecraft compression handlers.
Minecraft still negotiates compression according to server.properties.
Disabling `encryption` leaves the original cipher active on encrypted sessions.
The mod never changes online mode, authentication, keys or the cipher suite.
Disabling `batching` still permits single large negotiated operations.
Disabling `flush` also turns off tick grouping and deferred wakeups. Compression and flush control
do not require each other.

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
  the original scaled range. Passenger chains, custom classes, visibility,
  distance tests, tracking pairs, removal, metadata and pairing events stay
  in the original game. No client-facing position or rotation is predicted
  or suppressed.
* A single server-side gate classifies movement, head rotation, velocity,
  metadata, chunk-with-light and light packets before the original encoder.
  Other packet types form ordering boundaries. The gate only consolidates
  explicit flush requests. It drains at an event-loop boundary, a barrier,
  backpressure, 128 requests, handler removal or disconnect. The optional
  tick window uses markers on the same event loop. Its scheduled escape
  depends on the loop being runnable. No timer controls the update rate.
* On supported Netty socket loops, `deferWakeups` uses `lazyExecute` for
  vanilla movement, head rotation and velocity tasks that the server thread
  already sends with flushing suspended. The very same Runnable goes into
  the same FIFO. The next regular task, including vanilla's flush at the end
  of the interval, can wake the selector. Flush requests, listener callbacks,
  other threads, unknown loops and custom packet classes use ordinary
  submission. Removing the gate detaches the optimization. Minecraft 1.20.1
  has no such suspension scope. This setting is independent of `tickFlush`.
* The zlib writer uses NIO views when possible. Direct inputs of at least
  8 KiB can use an independent libdeflate stream. Each standard frame still
  carries its original uncompressed length. Small writes stay in Java.
  Incompatible buffers and thresholds fall back to Minecraft. FFM failure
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
packet ID and body. At most 32 chunk/light writes share a group. A single
record must reach 8 KiB for a native call. Multiple records must reach
256 bytes together. Oversized packets, non-beneficial encodings and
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

The network library exports one synchronous C ABI entry point. The Java
adapter resolves the stable Panama methods once and invokes a bound method
handle with direct buffers. The library borrows disjoint ranges only while
the call is active. No Rust thread, JNI network bridge, world pointer,
Java callback, server loop or connection state is required. The existing
entity simulation library has a separate lifecycle.

## Compatibility and source review

The Mixin plugin yields to known competing networking implementations,
including Krypton variants, VeloNet, NEB (`nebw`), networkop, sendpacketsrust
and ViaFabric variants. Tracker replacements such as Moonrise, VMP and
ServerCore disable the range shortcut. An existing Netty
`FlushConsolidationHandler` prevents adding another gate. The startup log
records the effective flags. A mod that rewrites the pipeline after
negotiation may require `codec=vanilla`. Verify each modpack's combination
of network Mixins before deployment.

The [source references and notices](../LICENSES.md) pin the inspected
revisions. The choices below apply to those revisions.

| Reference | Decision |
|---|---|
| Krypton and Krypton Hybrid | Use one gate, explicit barriers, bounded groups, pooled buffers and class-based eligibility. Hybrid's reviewed compression enum offers zlib and Zstd. Keep tracking semantics in Minecraft. |
| VeloNet | Its cipher Mixin uses JCE buffer updates. Use direct buffers and direction-specific state. The network library uses FFM throughout. |
| NotEnoughBandwidth | Group already encoded packet bodies around flush boundaries. Avoid stateful chunk deltas and changes to the player's loading radius. |
| [networkop](https://www.curseforge.com/minecraft/mc-mods/networkop) and [ZSTD Compresser](https://modrinth.com/plugin/zstd-compresser/version/IeJnb2hx) | Public ideas about grouping and compression only. The envelope and grouping logic are independent. |
| Supplied sendpacketsrust archive | Static inspection of the bundled classes showed JNI LZ4 entry points and a Java fallback. This overlaps with block compression. No archive code, library or UI is used. |
| ghast-entity, ghast-protocol, mcproto-codec and Slipstream | Use the Rust crates for their supported packet filter, batched stream decryption and VarInt parser. Resolve adapter handles once. No Paper dependency. |
| [Pumpkin](https://docs.pumpkinmc.org/about/benchmarks), [Horizon](https://github.com/horizon-rust/horizon/blob/main/docs/performance/server-benchmarks.md) and [Soulshale](https://docs.soulshale.org/benchmarks/players-and-tick-time) | Their full-server experiments inform the choice of metrics. They use different software, worlds and workloads. The [local comparisons](NETWORK_BENCHMARKS.md) use the same Minecraft version and test fixture. |
