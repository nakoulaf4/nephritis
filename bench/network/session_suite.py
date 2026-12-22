"""Extra loopback AES-CFB8 tests. Reuse the verified Fabric 1.21.1 fixture."""
import argparse
import json
import os
from pathlib import Path
import random
import shutil
import subprocess
import sys

import Cryptodome
import report
from settings import properties
from suite import BENCH, counters, quiet, sha256


# Reuse a clean loader directory from the main comparison for each profile.
# Only "encryption" changes within the JCE/JNI pairs.
CASES = {
    "fabric": ("fabric", 0, []),
    "krypton": ("krypton", 0, []),
    "off": ("off", 0, ["enabled=false"]),
    "jce": ("neph", 0, ["encryption=false"]),
    "ffm": ("neph", 0, ["encryption=true"]),
    "zjce": ("zcache", 1, ["codec=zstd", "chunkCache=true", "encryption=false"]),
    "zffm": ("zcache", 1, ["codec=zstd", "chunkCache=true", "encryption=true"]),
}


def prepare(args, base, profile):
    seed, codec, flags = CASES[profile]
    source = args.series / seed
    work = args.out / profile
    files = {p.name: p for p in (source / "mods").glob("*.jar")}
    selected = {"api"}
    if seed != "fabric":
        selected.add("krypton" if seed == "krypton" else "nephritis")
    hashes = base["sha256"]
    if sorted(sha256(p) for p in files.values()) != sorted(hashes[k] for k in selected):
        raise ValueError("Unexpected source mods")
    files["SessionProbe.jar"] = args.session_probe
    if args.wire_probe:
        files["WireProbe.jar"] = args.wire_probe
    if not work.exists():
        work.mkdir()
        for name in ("eula.txt", "server.jar", "fabric.jar"):
            shutil.copyfile(source / name, work / name)
        if (source / "libraries").exists():
            shutil.copytree(source / "libraries", work / "libraries")
        (work / "mods").mkdir()
        for name, path in files.items():
            shutil.copyfile(path, work / "mods" / name)
    if {p.name: sha256(p) for p in (work / "mods").glob("*.jar")} != {k: sha256(p) for k, p in files.items()}:
        raise ValueError("Unexpected session mods")
    if sha256(work / "server.jar") != hashes["server"] or sha256(work / "fabric.jar") != hashes["launcher"]:
        raise ValueError("Unexpected server version")
    if "eula=true" not in (work / "eula.txt").read_text().splitlines():
        raise ValueError("Use an EULA-configured disposable test installation")
    command = [args.java, "-Xms512m", "-Xmx1600m", "-XX:ActiveProcessorCount=4", "-Djava.awt.headless=true",
               f"-javaagent:{args.meter.resolve()}", "--enable-native-access=ALL-UNNAMED", "-Dio.netty.eventLoopThreads=2"]
    command.extend("-Dnephritis.network." + flag for flag in flags)
    return work, codec, command + ["-jar", "fabric.jar", "nogui"]


def measure(args, base, profile, run):
    work, codec, command = prepare(args, base, profile)
    duration = 15 if args.wire_probe else 60
    for attempt in range(1, 8):
        label = f"c{run}" + ("" if attempt == 1 else f"_try{attempt}")
        sample = work / (label + ".json")
        client = work / (label + "-client.log")
        process = None
        if not sample.exists():
            if client.exists() or (work / ("bench-" + label)).exists():
                print("Incomplete attempt", profile, label, flush=True)
                continue
            quiet(base["max_other_cores"])
            print("Starting", profile, label, flush=True)
            (work / "server.properties").write_text(properties(label), encoding="ascii")
            with client.open("xb") as out:
                process = subprocess.run(
                    [sys.executable, "-B", str(BENCH / "session_load.py"), label, "12", str(duration),
                     str(codec), *command], cwd=work, stdout=out, stderr=subprocess.STDOUT)
        row = counters(sample, profile, args.out, base["max_other_cores"], process)
        if row is None:
            continue
        log = sample.with_suffix(".log").read_text(encoding="utf-8", errors="replace")
        if log.count("NetBench local cipher active") != 12 or (args.wire_probe and row["verified_streams"] != 12):
            raise ValueError(f"Missing encrypted clients in {sample}")
        if bool(row.get("compressed_frames")) != bool(codec):
            raise ValueError(f"Unexpected wire codec in {sample}")
        if profile in ("ffm", "zffm") and (
            "encryption=true" not in log
            or ("network JNI ready" not in log and "network FFM ready" not in log)
        ):
            raise ValueError(f"Missing native cipher configuration in {sample}")
        if base["max_other_cores"] is not None and row["other_cores"] > base["max_other_cores"]:
            print("Excluded due to host load", profile, label, flush=True)
            continue
        print(profile, label, "MSPT", round(row["mspt"], 3), "CPU", round(row["cpu_cores"], 3),
              "heap", round(row["alloc_MB_s"], 2), "bytes", row["wire"], "large", row.get("large_bytes", 0), flush=True)
        return row
    raise RuntimeError(f"No complete attempt for {profile} round {run}")


def main():
    if not __debug__:
        raise RuntimeError("Run with validation enabled")
    parser = argparse.ArgumentParser(description=__doc__)
    for key in ("series", "out", "meter", "terrain", "session-probe"):
        parser.add_argument("--" + key, required=True, type=Path)
    parser.add_argument("--wire-probe", type=Path, help="Run shorter order checks instead of timing")
    parser.add_argument("--java", default="java")
    parser.add_argument("--resume", action="store_true")
    args = parser.parse_args()
    base = json.loads((args.series / "suite.json").read_bytes())
    if any(key.startswith("NEPH_BENCH_") for key in os.environ):
        parser.error("Start without NEPH_BENCH_ variables. The parent run supplies the settings")
    if args.wire_probe:
        os.environ["NEPH_BENCH_VERIFY"] = "1"
    os.environ["NEPH_BENCH_TERRAIN"] = str(args.terrain.resolve())
    for key in ("server_cpus", "client_cpus"):
        if base[key]:
            os.environ["NEPH_BENCH_" + key.upper()] = base[key]
    hashes = base["sha256"]
    files = {"level": args.terrain / "level.dat", "meter": args.meter, "asm": args.meter.with_name("asm.jar"),
             "counters": args.meter.with_name("counters.jar")}
    files.update({f.name: f for f in (args.terrain / "region").glob("*.mca")})
    files.update({k: BENCH / k for k in ("load.py", "settings.py", "report.py", "suite.py")})
    if any(sha256(file) != hashes[key] for key, file in files.items()):
        raise ValueError("Terrain, workload or meter changed")
    version = subprocess.check_output([args.java, "-version"], stderr=subprocess.STDOUT, text=True)
    if base["java"] not in version.splitlines():
        raise ValueError("JVM changed since the primary measurement")
    rounds = 1 if args.wire_probe else 3
    order = ["ffm", "zffm"] if args.wire_probe else list(CASES)
    spec = dict(parent=sha256(args.series / "suite.json"), session_probe=sha256(args.session_probe),
                wire_probe=sha256(args.wire_probe) if args.wire_probe else None, pycryptodomex=Cryptodome.__version__,
                client=sha256(BENCH / "session_load.py"), suite=sha256(Path(__file__)), order=order, rounds=rounds)
    metadata = args.out / "suite.json"
    if args.resume:
        if json.loads(metadata.read_bytes()) != spec:
            raise ValueError("Use a fresh output directory for the new configuration")
    else:
        args.out.mkdir(parents=True)
        metadata.write_text(json.dumps(spec, indent=2) + "\n", encoding="utf-8")
    rows = []
    for run in range(1, rounds + 1):
        sequence = order.copy()
        if run == 2:
            sequence.reverse()
        if run == 3:
            random.Random(146772 + run).shuffle(sequence)
        for profile in sequence:
            rows.append(measure(args, base, profile, run))
    report.summarize(rows, strict=True)
    (args.out / "results.json").write_text(json.dumps(rows, indent=2, allow_nan=False) + "\n", encoding="utf-8")


if __name__ == "__main__":
    main()
