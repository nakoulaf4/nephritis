"""Reproduce the local 1.21.1 comparison in a fresh, disposable directory."""
import argparse
import hashlib
import json
import os
from pathlib import Path
import random
import shutil
import subprocess
import sys
import time

from load import cpu_snapshot
from report import check, check_ticks
from settings import properties


# Loader, additional mod, client codec, system property overrides.
PROFILES = {
    "vanilla": ("vanilla", None, 0, []),
    "fabric": ("fabric", None, 0, []),
    "krypton": ("fabric", "krypton", 0, []),
    "neo": ("neo", None, 0, []),
    "neb": ("neo", "neb", -1, []),
    "off": ("fabric", "nephritis", 0, ["enabled=false"]),
    "neph": ("fabric", "nephritis", 0, []),
    "cache": ("fabric", "nephritis", 0, ["chunkCache=true"]),
    "zstd": ("fabric", "nephritis", 1, ["codec=zstd"]),
    "zcache": ("fabric", "nephritis", 1, ["codec=zstd", "chunkCache=true"]),
    "tick": ("fabric", "nephritis", 0, ["tickFlush=true"]),
    "neooff": ("neo", "nephritis", 0, ["enabled=false"]),
    "neoneph": ("neo", "nephritis", 0, []),
    "neozcache": ("neo", "nephritis", 1, ["codec=zstd", "chunkCache=true"]),
    "noffm": ("fabric", "nephritis", 0, ["nativeZlib=false"]),
    "nozlib": ("fabric", "nephritis", 0, ["compression=false"]),
    "noflush": ("fabric", "nephritis", 0, ["flush=false"]),
    "notrack": ("fabric", "nephritis", 0, ["tracking=false"]),
    "noserial": ("fabric", "nephritis", 0, ["serialization=false"]),
    "rows": ("fabric", "nephritis", 1, ["codec=zstd", "entityColumns=false"]),
    "single": ("fabric", "nephritis", 1, ["codec=zstd", "batching=false"]),
    "lz4": ("fabric", "nephritis", 2, ["codec=lz4"]),
}
BENCH = Path(__file__).resolve().parent
NEO = Path("libraries/net/neoforged/neoforge/21.1.268") / (
    "win_args.txt" if os.name == "nt" else "unix_args.txt")


def sha256(path):
    with path.open("rb") as f:
        return hashlib.file_digest(f, "sha256").hexdigest()


def fingerprint(args):
    files = {"server": args.vanilla / "server.jar", "launcher": args.fabric / "fabric.jar",
             "neoforge_args": args.neo / NEO, "neoforge": args.neo / NEO.parent / "neoforge-21.1.268-universal.jar",
             "level": args.terrain / "level.dat", "meter": args.meter,
             "asm": args.meter.with_name("asm.jar"), "counters": args.meter.with_name("counters.jar")}
    files.update({name: getattr(args, name) for name in ("api", "nephritis", "neb", "krypton")})
    files.update({file.name: file for file in (BENCH / "load.py", BENCH / "report.py", BENCH / "settings.py", Path(__file__))})
    files.update({file.name: file for file in sorted((args.terrain / "region").glob("*.mca"))})
    checksums = {name: sha256(path) for name, path in files.items()}
    if sha256(args.fabric / "server.jar") != checksums["server"]:
        raise ValueError("Fabric and vanilla servers differ")
    for seed in (args.vanilla, args.fabric, args.neo):
        if "eula=true" not in (seed / "eula.txt").read_text().splitlines():
            raise ValueError(f"An existing EULA-configured installation is required at {seed}")
    version = subprocess.check_output([args.java, "-version"], stderr=subprocess.STDOUT, text=True)
    return dict(sha256=checksums, profiles=PROFILES, java=next(s for s in version.splitlines() if 'version "' in s),
                server_cpus=os.environ.get("NEPH_BENCH_SERVER_CPUS"), client_cpus=os.environ.get("NEPH_BENCH_CLIENT_CPUS"),
                stands=int(os.environ.get("NEPH_BENCH_STANDS", "128")), max_other_cores=args.max_other_cores)


def prepare(args, name):
    loader, extra, codec, settings = PROFILES[name]
    source = getattr(args, loader)
    work = args.out / name
    mods = ([args.api] if loader == "fabric" else []) + ([getattr(args, extra)] if extra else [])
    if not work.exists():
        work.mkdir()
        # Only copy an existing acceptance, the required loader files and the selected JARs.
        shutil.copyfile(source / "eula.txt", work / "eula.txt")
        if loader != "neo":
            shutil.copyfile(source / "server.jar", work / "server.jar")
        if loader == "fabric":
            shutil.copyfile(source / "fabric.jar", work / "fabric.jar")
        if loader == "neo" or (source / "libraries").exists():
            shutil.copytree(source / "libraries", work / "libraries")
        (work / "mods").mkdir()
        for file in mods:
            shutil.copyfile(file, work / "mods" / file.name)
    if {p.name: sha256(p) for p in (work / "mods").glob("*.jar")} != {p.name: sha256(p) for p in mods}:
        raise ValueError(f"Unexpected mod files in {work}")
    jvm = [args.java, "-Xms512m", "-Xmx1600m", "-XX:ActiveProcessorCount=4", "-Djava.awt.headless=true",
           f"-javaagent:{args.meter.resolve()}", "--enable-native-access=ALL-UNNAMED", "-Dio.netty.eventLoopThreads=2"]
    jvm.extend("-Dnephritis.network." + setting for setting in settings)
    startup = ["@" + NEO.as_posix()] if loader == "neo" else [
        "-jar", "server.jar" if loader == "vanilla" else "fabric.jar"]
    return work, codec, jvm + startup + ["nogui"]


def quiet(limit):
    if limit is None:
        return
    while True:
        start, _, busy = cpu_snapshot()
        if busy is None:
            raise RuntimeError("Host counters unavailable, omit --max-other-cores")
        time.sleep(4)
        end, _, after = cpu_snapshot()
        if (after - busy) / (end - start) <= limit:
            return
        print("Waiting for a quieter host", flush=True)
        time.sleep(20)


def counters(path, profile, root, limit, process):
    """Keep failed workload checks visible. Only retry an independently overloaded measurement."""
    if process is not None and not path.is_file():
        process.check_returncode()
    row = dict(profile=profile, **json.loads(path.read_bytes()))
    if limit is not None and row["other_cores"] > limit and not row["complete"]:
        # The load driver saves a diagnostic result and returns nonzero for
        # mismatched counts. Retain that file and use a fresh attempt label.
        check_ticks(root, row)
        print(profile, row["label"], "incomplete under host load", round(row["other_cores"], 2), flush=True)
        return None
    if process is not None:
        process.check_returncode()
    check(row)
    check_ticks(root, row)
    return row


def sample(args, name, iteration):
    work, codec, command = prepare(args, name)
    for attempt in range(1, 8):
        label = f"r{iteration}" + ("" if attempt == 1 else f"_try{attempt}")
        path = work / (label + ".json")
        process = None
        if not path.exists():
            if ((work / (label + ".log")).exists() or (work / ("bench-" + label)).exists()
                    or (work / (label + "-client.log")).exists()):
                print(name, label, "previous incomplete attempt", flush=True)
                continue
            quiet(args.max_other_cores)
            print("Starting", name, label, flush=True)
            (work / "server.properties").write_text(properties(label), encoding="ascii")
            with (work / (label + "-client.log")).open("xb") as log:
                process = subprocess.run(
                    [sys.executable, "-B", str(BENCH / "load.py"), label, "12", "60", str(codec), *command],
                    cwd=work, stdout=log, stderr=subprocess.STDOUT)
        row = counters(path, name, args.out, args.max_other_cores, process)
        if row is None:
            continue
        if codec and not row.get("compressed_frames"):
            raise ValueError(f"Missing negotiated compression in {path}")
        if args.max_other_cores is not None and row["other_cores"] > args.max_other_cores:
            print(name, label, "excluded due to host load", round(row["other_cores"], 2), flush=True)
            continue
        print(name, label, "MSPT", round(row["mspt"], 3), "cores", round(row["cpu_cores"], 3),
              "heap", round(row["alloc_MB_s"], 2), "wire", row["wire"], flush=True)
        return row
    raise RuntimeError(f"No usable sample for {name}, round {iteration}")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    for path in ("vanilla", "fabric", "neo", "meter", "terrain", "api", "krypton", "neb", "nephritis", "out"):
        parser.add_argument("--" + path, type=Path, required=True)
    parser.add_argument("--java", default="java")
    parser.add_argument("--profiles", nargs="+", choices=PROFILES, default=list(PROFILES))
    parser.add_argument("--rounds", type=int, default=3)
    parser.add_argument("--max-other-cores", type=float)
    parser.add_argument("--resume", action="store_true")
    parser.add_argument("--prepare-only", action="store_true",
                        help="Prepare loader and mod files for local checks without starting Minecraft")
    args = parser.parse_args()
    if args.rounds < 1 or len(set(args.profiles)) != len(args.profiles):
        parser.error("Use a positive round count and unique profile names")
    if args.max_other_cores is not None and args.max_other_cores <= 0:
        parser.error("Provide a positive host-load limit")
    os.environ["NEPH_BENCH_TERRAIN"] = str(args.terrain.resolve())
    if any("NEPH_BENCH_" + v in os.environ for v in ("RECORD", "VERIFY", "CHUNK_DUMP", "CHANNELS")):
        parser.error("Disable diagnostic probes before timing")
    spec = fingerprint(args)
    spec.update(order=args.profiles, rounds=args.rounds)
    # JSON represents profile tuples as lists. Compare canonical values on resume.
    spec = json.loads(json.dumps(spec))
    metadata = args.out / "suite.json"
    if args.resume:
        if json.loads(metadata.read_bytes()) != spec:
            raise ValueError("A benchmark input changed. Use a fresh --out directory")
    else:
        args.out.mkdir(parents=True)
        metadata.write_text(json.dumps(spec, indent=2) + "\n", encoding="utf-8")
    if args.prepare_only:
        for profile in args.profiles:
            prepare(args, profile)
        return
    rows = []
    for iteration in range(1, args.rounds + 1):
        order = args.profiles.copy()
        if iteration == 2:
            order.reverse()
        elif iteration > 2:
            random.Random(146772 + iteration).shuffle(order)
        for name in order:
            rows.append(sample(args, name, iteration))
    if fingerprint(args)["sha256"] != spec["sha256"]:
        raise RuntimeError("Inputs changed during the run")
    (args.out / "results.json").write_text(json.dumps(rows, indent=2) + "\n", encoding="utf-8")


if __name__ == "__main__":
    main()
