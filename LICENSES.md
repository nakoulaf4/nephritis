# Third-party Licenses & Credits

Nephritis is licensed under the **GNU General Public License v3.0 (GPL-3.0-only)** — see [LICENSE](LICENSE).

| Project | Author | Use / Inspiration in Nephritis | License |
|---|---|---|---|
| [Ferrite](https://www.curseforge.com/minecraft/mc-mods/ferrite) | VoiceLessQ | Original ported/adapted architecture (entity cramming, spatial entity query index, hopper extract hints, monitoring) | MIT |
| [Accelerated Recoiling](https://www.curseforge.com/minecraft/mc-mods/accelerated-recoiling) | wiyuka | Inspiration and design ideas for native SIMD entity cramming & entity physics acceleration | — |
| OptiTNT | Sentron (Veexxd) | Adapted bit-exact explosion raycast (`ExplosionRayEngine`), `getSeenPercent` DDA (`ExplosionSeenFast`), `ColliderMap`, and `SeenCache` engine (`OptiTNT 1.0.0`) | MIT |
| SectionFlow | Sentron (Veexxd) | Inspiration for the primitive full-cube `Entity#collide` fast-path | — |
| [Gale](https://github.com/GaleMC/Gale) | GaleMC / Leaf / Airplane authors | Adapted runtime micro-optimizations (`TagBitSetIndex`, `MobDespawnMixin`, `EntitySpeedFactorMixin`, `TargetingConditionsMixin`, `LivingEntityEffectsMixin`, `EnderManTeleportMixin`, `MobSensorMixin`, `NearestVisibleMixin`, `EntityGetterNearestPlayerMixin`, `BiomeManagerMixin`, plus Lithium-yielded `GateBehaviorMixin`, `SecondaryPoiSensorMixin`, `CubePointRangeMixin`) | GPL-3.0 |
| [rust-mod-probe](https://github.com/Brayan-724/rust-mod-probe) | Brayan-724 | Origin of the Rust JNI scaffolding adapted via Ferrite | CC0 1.0 Universal |

## Network module

The Java adapter, wire format, Rust JNI bridge, and clean-room Netty optimizations are GPL-3.0-only code.
`BlockCoalescer` (opt-in chunk-level block-update coalescing) is adapted under GPL-3.0 from
[Pulse](https://github.com/Pulse-MC/Pulse) (`PulseBuffer.java`) and modified in Nephritis with
an immediate non-block ordering barrier, fake-block/state-mismatch skip, and version-independent
chunk key packing for Minecraft `1.20.1`–`26.1.2`.
The network module does not link or bundle any mod listed as a reference.

| Design reference / Upstream | Scope reviewed | Upstream license |
|---|---|---|
| [Pulse](https://github.com/Pulse-MC/Pulse) by Pulse-MC | Adapted `PulseBuffer.java` chunk-level block-update coalescing into `BlockCoalescer` (GPL-3.0 compatible) | GPL-3.0 |
| [PulseNet](https://github.com/borisshoes/PulseNet) by borisshoes | Public README optimization concepts only (tick-phase flush windows, server-side `ParticleStatus` filtering & backpressure shedding, opt-in crowded-mob velocity/push pacing, adaptive Netty thread scaling, small-packet batching). **Clean-room reimplementation; zero OSL-3.0 source code, binaries, or assets included or derived.** | OSL-3.0 *(incompatible — no code taken)* |
| [Krypton](https://github.com/astei/krypton/tree/48cba0bceadb7e89937740708516893a67cad4ca) by Andrew Steinborn | Framing, encoder buffer ownership, small writes | LGPL-3.0 |
| [Krypton Hybrid](https://github.com/dreamforSh/KryptonHybrid/tree/f18db6ba666f88ca1df6420f385ad0ff75134036) | Per-connection capabilities, flush windows, tracker work | LGPL-3.0 |
| [VeloNet](https://github.com/Qazcto7/VeloNet/tree/50b6816bc8dc7073d07a60fd6584db3014ee889a) by Qazcto7 | Compression lifecycle and contiguous cipher buffers | LGPL-3.0 |
| [NotEnoughBandwidth](https://github.com/USS-Shenzhou/NotEnoughBandwidth/tree/c83c62568075bd34e7a0b4b29ab6afe5d4b961f2) by USS_Shenzhou | Aggregating packet bodies, Zstd and explicit ordering boundaries | GPL-3.0 |
| [Slipstream](https://github.com/ApogeeProj/Slipstream/tree/0ecac05398d8f5ca96c6ea807e3a5aca4ef309d5) | Binding handles once and avoiding reflective per-packet dispatch | MIT |

The chunk grouping idea was also described by networkop and ZSTD Compresser.
No source, binaries or assets from those projects, `PulseNet` (OSL-3.0), Cobalt Engine, or the supplied
All Rights Reserved sendpacketsrust archive are included. No Velocity JNI library is shipped.

The network library links [ghast-entity](https://crates.io/crates/ghast-entity/0.7.0)
and [ghast-protocol](https://crates.io/crates/ghast-protocol/0.7.0) (both MIT option),
[mcproto-codec](https://crates.io/crates/mcproto-codec/0.10.0)
(MIT), RustCrypto AES and CFB8, libdeflater, zstd and lz4_flex.
[Third-party notices](licenses/network/THIRD-PARTY.txt) cover the native build,
including embedded C sources and generated PrismarineJS data.
Regenerate with `python rust/nephritis_net/notices.py` after updating Cargo.lock.

Local cross-builds may include runtimes from the Zig distribution. Their
notices are in [Zig-MIT.txt](licenses/network/Zig-MIT.txt) and
[LLVM-libunwind.txt](licenses/network/LLVM-libunwind.txt).

## Ferrite (MIT)

MIT License

Copyright (c) 2026 VoiceLessQ / NoZeroG

Permission is hereby granted, free of charge, to any person obtaining a copy
of this software and associated documentation files (the "Software"), to deal
in the Software without restriction, including without limitation the rights
to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
copies of the Software, and to permit persons to whom the Software is
furnished to do so, subject to the following conditions:

The above copyright notice and this permission notice shall be included in all
copies or substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
SOFTWARE.

## OptiTNT (MIT)

MIT License

Copyright (c) Sentron (Veexxd)

Permission is hereby granted, free of charge, to any person obtaining a copy
of this software and associated documentation files (the "Software"), to deal
in the Software without restriction, including without limitation the rights
to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
copies of the Software, and to permit persons to whom the Software is
furnished to do so, subject to the following conditions:

The above copyright notice and this permission notice shall be included in all
copies or substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
SOFTWARE.

## Gale, Leaf & Airplane (GPL-3.0)

In accordance with GNU GPL v3.0 §4, the following upstream copyright notices apply to the optimizations adapted from [Gale](https://github.com/GaleMC/Gale):

### Gale

Copyright (c) 2022–2026 Gale authors and contributors, including but not limited to:
- [Dreeam](https://github.com/Dreeam-qwq)
- [Martijn Muijsers](https://github.com/MartijnMuijsers)
- [noramibu](https://github.com/noramibu)
- [RuleGaed](https://github.com/RuleGaed)

Licensed under the GNU General Public License v3.0 (GPL-3.0).

### Leaf

Copyright (c) 2022–2026 Leaf authors and contributors, including but not limited to:
- [Dreeam](https://github.com/Dreeam-qwq)
- [HaHaWTH](https://github.com/HaHaWTH)
- [hayanesuru](https://github.com/hayanesuru)
- [lilingfengdev](https://github.com/lilingfengdev)
- [MrlingXD](https://github.com/wling-art)
- [OverwriteMC](https://github.com/OverwriteMC)
- [Taiyou](https://github.com/Taiyou06)

Licensed under the GNU General Public License v3.0 (GPL-3.0).

### Airplane

Applies to `TargetingConditionsMixin` (distance pre-check in `TargetingConditions#test`) and `EnderManTeleportMixin` (preventing synchronous chunk loads on Enderman teleport):

```text
Airplane
Copyright (C) 2020 Technove LLC
Licensed under the GNU General Public License v3.0 (GPL-3.0 or later).
```

### Lithium (via Gale, LGPL-3.0)

Concepts for empty-POI short-circuiting (`SecondaryPoiSensorMixin`) and reciprocal scaling (`CubePointRangeMixin`) originate from [Lithium](https://github.com/CaffeineMC/lithium) (LGPL-3.0) via Gale and are automatically yielded whenever any Lithium-family mod is installed.
