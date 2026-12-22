"""Check the generated universal JARs, their nested mods and network native resources."""
import argparse
import hashlib
import io
import json
import struct
from pathlib import Path
from zipfile import ZipFile


ROOT = Path(__file__).resolve().parents[2]
LIBRARIES = {
    "windows": "nephritis_net.dll",
    "linux": "libnephritis_net.so",
    "linux-aarch64": "libnephritis_net.so",
    "macos-aarch64": "libnephritis_net.dylib",
}
PACKAGE = "me/nakoulaf4/nephritis/"


def require(ok, reason):
    if not ok:
        raise ValueError(reason)


def check_architecture(platform, binary):
    """Reject accidentally relabelled libraries even when their exported ABI matches."""
    if platform == "windows":
        offset = int.from_bytes(binary[60:64], "little")
        valid = binary.startswith(b"MZ") and binary[offset:offset + 6] == b"PE\0\0\x64\x86"
    elif platform == "macos-aarch64":
        valid = binary.startswith(bytes.fromhex("cffaedfe 0c000001"))
    else:
        machine = 62 if platform == "linux" else 183
        valid = binary.startswith(b"\x7fELF\x02\x01") and int.from_bytes(binary[18:20], "little") == machine
    require(valid, f"Unexpected architecture for {platform}")


def windows_code(data):
    """Return the single executable section in the measured PE layout."""
    offset = int.from_bytes(data[60:64], "little")
    count = struct.unpack_from("<H", data, offset + 6)[0]
    header = offset + 24 + struct.unpack_from("<H", data, offset + 20)[0]
    sections = []
    for i in range(count):
        start = header + i * 40
        flags = struct.unpack_from("<I", data, start + 36)[0]
        if flags & 0x20000000:
            size, pos = struct.unpack_from("<II", data, start + 16)
            require(data[start:start + 8].rstrip(b"\0") == b".text", "Unexpected code section")
            require(0 < size <= len(data) - pos, "Invalid code section size")
            sections.append(data[pos:pos + size])
    require(len(sections) == 1, "Expected one executable PE section")
    return sections[0]


def check(directory, targets, distribution=None):
    checksums = {}
    for line in (directory / "SHA256SUMS.txt").read_text().splitlines():
        digest, name = line.split()
        require(name not in checksums, f"Duplicate checksum for {name}")
        checksums[name] = digest.lower()
    jars = sorted(directory.glob("*.jar"))
    require({p.name for p in jars} == set(checksums), "JAR and checksum lists differ")
    if distribution:
        expected_hashes = {k: v["distributed_sha256"] for k, v in distribution["jars"].items()}
        require(checksums == expected_hashes, "JARs differ from the published distribution")
    expected = {path.parent.name for path in (ROOT / "versions").glob("*/gradle.properties")}
    seen = set()
    fingerprints = {}
    for path in jars:
        require(hashlib.sha256(path.read_bytes()).hexdigest() == checksums[path.name], path.name)
        with ZipFile(path) as outer:
            entries = [s for s in outer.namelist() if s.endswith(".jar")]
            require(len(entries) == 2, f"Expected two nested loaders in {path.name}")
            declared = {json.loads(outer.read("fabric.mod.json"))["jars"][0]["file"],
                        json.loads(outer.read("META-INF/jarjar/metadata.json"))["jars"][0]["path"]}
            require(set(entries) == declared, f"Invalid loader links in {path.name}")
            for name in entries:
                target = name.split("+mc", 1)[1].removesuffix(".jar")
                require(target not in seen and target in expected, target)
                seen.add(target)
                require(path.name.endswith("+mc" + target.split("-")[0] + "-universal.jar"), target)
                with ZipFile(io.BytesIO(outer.read(name))) as jar:
                    require(jar.testzip() is None, f"CRC failure in {name}")
                    for notice in ["LICENSE", "LICENSES.md", "licenses/network/THIRD-PARTY.txt",
                                   "licenses/network/LLVM-libunwind.txt", "licenses/network/Zig-MIT.txt"]:
                        bundled = jar.read(notice).replace(b"\r\n", b"\n")
                        require(bundled == (ROOT / notice).read_bytes().replace(b"\r\n", b"\n"), f"{name} {notice}")
                    mixins = json.loads(jar.read("nephritis.mixins.json"))["mixins"]
                    require("network.ConnectionMixin" in mixins, f"Network Mixins absent from {name}")
                    if distribution:
                        for hook in distribution.get("required_network_mixins", []):
                            require(hook in mixins, f"{name} is missing {hook}")
                    for cls in mixins:
                        if cls.startswith("network."):
                            jar.getinfo(PACKAGE + "mixin/" + cls.replace(".", "/") + ".class")
                    jar.getinfo(PACKAGE + "network/NetworkNative.class")
                    require(not any(p.startswith("netbench/") for p in jar.namelist()), name)
                    for platform in targets:
                        binary = jar.read("assets/nephritis/natives/" + platform + "/" + LIBRARIES[platform])
                        check_architecture(platform, binary)
                        require(b"nephritis_net_v1" in binary, f"No network entry point in {platform}")
                        require(b"Java_me_nakoulaf4_nephritis_network_NetworkNative_callNative" in binary,
                                f"No JNI entry point in {platform}")
                        digest = hashlib.sha256(binary).hexdigest()
                        require(digest == fingerprints.setdefault(platform, digest), f"Mixed builds on {platform}")
                        if distribution:
                            expected_lib = distribution["libraries"][platform]
                            require(digest == expected_lib["distributed_sha256"], platform)
                            if platform == "windows":
                                code = windows_code(binary)
                                require(len(code) == expected_lib["executable_bytes"], "Windows code size changed")
                                require(hashlib.sha256(code).hexdigest() == expected_lib["executable_sha256"],
                                        "Windows machine code differs from the measured build")
    require(seen == expected and seen, f"Missing targets {expected - seen}")
    print(f"Checked {len(jars)} universal JARs and {len(seen)} nested mods")
    for platform, digest in fingerprints.items():
        print(platform, digest)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--directory", type=Path, default=ROOT / "build/releases")
    parser.add_argument("--target", action="append", choices=LIBRARIES)
    parser.add_argument("--distribution", type=Path, help="Also check the specific handoff against distribution.json")
    args = parser.parse_args()
    check(args.directory, args.target or LIBRARIES,
          json.loads(args.distribution.read_bytes()) if args.distribution else None)
