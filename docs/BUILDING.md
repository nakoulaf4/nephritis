# Building Nephritis

Nephritis uses **Stonecutter `0.10.1`** on **Gradle `9.9.4`** with **ModDevGradle `2.0.150`** (Forge `1.20.1` + NeoForge `1.21.1`–`26.1.2`) and **Fabric Loom `1.20.2`** (`fabric-loom-remap` for `1.20.1`–`1.21.11`, unobfuscated `fabric-loom` for `26.1.2`).

## Requirements

- **Java 25** to run Gradle and build `26.1.2`
- **Java 21** toolchain for `1.21.1`, `1.21.4`, `1.21.5`, `1.21.8`, `1.21.10`, `1.21.11`
- **Java 17** toolchain for `1.20.1`
- **Rust (`cargo`)** only if rebuilding the native library (`rust/nephritis_native`)

Gradle's Foojay toolchain resolver is enabled in `settings.gradle.kts`, or you can point Gradle directly at local JDK installs with `-Porg.gradle.java.installations.paths=...`.

## Build Commands

Build all 16 loader targets and package the 8 merged universal JARs + `SHA256SUMS.txt`:

```bash
./gradlew buildAllReleases
```

Outputs:

- `build/releases/nephritis-<version>+mc<mc>-universal.jar`
- `build/releases/SHA256SUMS.txt`

Build a single target:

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

Run a local dev server or client for any target:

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
