# Building Nephritis

Nephritis uses **Stonecutter `0.10.1`** on **Gradle `9.9.4`** with **ModDevGradle `2.0.150`** (Forge `1.20.1` + NeoForge `1.21.1`–`26.1.2`) and **Fabric Loom `1.20.2`** (`fabric-loom-remap` for `1.20.1`–`1.21.11`, unobfuscated `fabric-loom` for `26.1.2`).

## Requirements

- **Java 25** to run Gradle and build `26.1.2`
- **Java 21** toolchain for `1.21.1`, `1.21.4`, `1.21.5`, `1.21.8`, `1.21.10`, `1.21.11`
- **Java 17** toolchain for `1.20.1`
- **Rust stable and a C compiler** for `rust/nephritis_net` when packaging the JNI network codecs.
  The existing entity library has its own build under `rust/nephritis_native`.

Gradle's Foojay toolchain resolver is enabled in `settings.gradle.kts`, or you can point Gradle directly at local JDK installs with `-Porg.gradle.java.installations.paths=...`.

## Build Commands

To build with the network codecs for the host and verify them against Minecraft
26.1.2, run the following from the repository root with Java 25.

```bash
./gradlew -PwithNetworkNative :26.1.2-fabric:networkTest buildAllReleases
cargo test --release --locked --manifest-path rust/nephritis_net/Cargo.toml
cargo clippy --release --locked --all-targets --manifest-path rust/nephritis_net/Cargo.toml -- -D warnings
```

After a host build use `python3 bench/network/verify_release.py --target linux`
or substitute `windows`, `linux-aarch64` or `macos-aarch64`. Omit `--target` to
require all four release platforms. This checks the checksums, loader metadata,
Mixin entries, native resources and notices in each nested JAR.

`buildNetworkNative` uses the locked dependencies and writes to
`build/networkResources`. The release workflow assembles native libraries on
separate hosts. A normal Gradle build without the flag includes only the
libraries already present in resources. The network tests require the native
paths to work when the flag is set. The [benchmark harness](../bench/network/README.md)
is separate from the mod and has no runtime dependency on the test agent.

The mod keeps the target Minecraft version's Java baseline. Networking uses
zero-copy direct-`ByteBuffer` JNI across Java 17, 21, and 25, with pure-Java
fallbacks when no matching binary is bundled or native access is denied.
On Java 24+, pass `--enable-native-access=ALL-UNNAMED` to suppress the JVM's
restricted-JNI warning (or grant access to the named module if applicable).
Check the startup log for `Nephritis network JNI ready` on first native use.

### Checking the network distribution

Use the source tree that came with the handoff. Point the command at the
extracted directory containing the eight universal JARs and their checksum
file.

```bash
python3 bench/network/verify_release.py --directory /path/to/build/releases --distribution bench/network/ticks/distribution.json
python3 bench/network/audit_ticks.py
```

These checks verify the release JARs and compare their hashes with the
recorded server installations. The same universal JARs were used for
measurement and delivery. The manifest at `bench/network/distribution.json`
describes the preceding revision `2cfc3ad`. Omit
`--distribution` when checking a new build. Timestamps, compiler paths,
linker metadata and library versions can change the file hashes.

For distributable binaries Rust's diagnostic paths can be remapped with
`--remap-path-prefix`. The handoff used Rust 1.100.0, locked dependencies
and `/nephritis/rust/cargo` in place of the local Cargo home. To remap a
personal build, set the flags for the build process before running Cargo
or Gradle. This Bash example assumes a clean build environment without
existing Rust flags and avoids splitting paths that contain spaces.

```bash
toolchain="$(rustc --print sysroot)"
revision="$(rustc -vV | sed -n 's/^commit-hash: //p')"
home="${CARGO_HOME:-$HOME/.cargo}"
export CARGO_ENCODED_RUSTFLAGS="--remap-path-prefix=$home=/nephritis/rust/cargo"$'\x1f'"--remap-path-prefix=$toolchain/lib/rustlib/src/rust/library=/rustc/$revision/library"
./gradlew -PwithNetworkNative --rerun-tasks buildNetworkNative
```

### Universal JARs and individual targets

The following command builds all 16 loader targets and packages eight universal JARs with `SHA256SUMS.txt`.

```bash
./gradlew buildAllReleases
```

The results are written to these paths.

- `build/releases/nephritis-<version>+mc<mc>-universal.jar`
- `build/releases/SHA256SUMS.txt`

Choose one of these commands to build a single target.

```bash
./gradlew :1.20.1-forge:build
./gradlew :1.20.1-fabric:build
./gradlew :1.21.1-neoforge:build
./gradlew :1.21.1-fabric:build
./gradlew :1.21.4-neoforge:build
./gradlew :1.21.4-fabric:build
./gradlew :1.21.5-neoforge:build
./gradlew :1.21.5-fabric:build
./gradlew :1.21.8-neoforge:build
./gradlew :1.21.8-fabric:build
./gradlew :1.21.10-neoforge:build
./gradlew :1.21.10-fabric:build
./gradlew :1.21.11-neoforge:build
./gradlew :1.21.11-fabric:build
./gradlew :26.1.2-neoforge:build
./gradlew :26.1.2-fabric:build
```

To run a local development server or client, substitute the desired target in either command.

```bash
./gradlew :1.21.8-neoforge:runServer
./gradlew :26.1.2-fabric:runServer
```

## Rebuilding the Native Rust Library

```bash
./gradlew buildRustNative
```

This compiles `rust/nephritis_native` in release mode and copies the platform library (`nephritis_native.dll` / `libnephritis_native.so` / `libnephritis_native.dylib`) into `src/main/resources/assets/nephritis/natives/<platform>/`.

Run the Rust unit tests:

```bash
cd rust/nephritis_native
RUSTFLAGS="-D warnings" cargo test --release
```
