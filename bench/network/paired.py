"""Repeat the 1.21.1 workload in counterbalanced blocks, with the former mod as a control."""
import argparse
import json
import math
import os
from pathlib import Path
import random
import shutil

import report
import suite
from settings import properties


MORE = {
    "previous": ("fabric", "previous", 0, []),
    "neoprevious": ("neo", "previous", 0, []),
    "eager": ("fabric", "nephritis", 0, ["deferWakeups=false"]),
    "scalar": ("fabric", "nephritis", 0, ["packedLongs=false"]),
    "oldwrites": ("fabric", "nephritis", 0, ["deferWakeups=false", "packedLongs=false"]),
}


def schedule(names, rounds, seed):
    """Williams design. Balance each position and every within-block predecessor."""
    n = len(names)
    if n < 2 or len(set(names)) != n:
        raise ValueError("Use at least two distinct profiles")
    cycle = n if n % 2 == 0 else 2 * n
    if rounds <= 0 or rounds % cycle:
        raise ValueError(f"Use a positive multiple of {cycle} rounds")
    rng = random.Random(seed)
    order = []
    for _ in range(rounds // cycle):
        pool = names.copy()
        rng.shuffle(pool)
        step = [0]
        for i in range(1, n):
            step.append((i + 1) // 2 if i % 2 else n - i // 2)
        block = [[pool[(pos + shift) % n] for pos in step] for shift in range(n)]
        if n % 2:
            block.extend([row[::-1] for row in block])
        rng.shuffle(block)
        order.extend(block)
    return order


def fingerprint(args, order):
    spec = suite.fingerprint(args)
    spec["sha256"]["previous"] = suite.sha256(args.previous)
    spec["sha256"]["paired.py"] = suite.sha256(Path(__file__))
    spec.update(order=order, seed=args.seed, rounds=args.rounds)
    return json.loads(json.dumps(spec))


def seed_loader(args, work):
    # The installer can otherwise download an identical server and libraries on every first start.
    cache = args.fabric / ".fabric/server"
    if not cache.is_dir() or (work / ".fabric").exists():
        return
    server = cache / "1.21.1-server.jar"
    if not server.exists() or suite.sha256(server) != suite.sha256(args.vanilla / "server.jar"):
        return
    files = [server, *cache.glob("fabric-loader-server-*-minecraft-1.21.1.jar")]
    if len(files) != 2 or any(f.is_symlink() for f in files):
        return
    target = work / ".fabric/server"
    target.mkdir(parents=True)
    for src in files:
        shutil.copyfile(src, target / src.name)


def main():
    suite.PROFILES.update(MORE)
    parser = argparse.ArgumentParser(description=__doc__)
    for path in ("vanilla", "fabric", "neo", "meter", "terrain", "api", "krypton", "neb",
                 "previous", "nephritis", "out"):
        parser.add_argument("--" + path, type=Path, required=True)
    parser.add_argument("--java", default="java")
    parser.add_argument("--profiles", nargs="+", choices=suite.PROFILES, default=["off", "previous", "neph"])
    parser.add_argument("--rounds", default=12, type=int)
    parser.add_argument("--seed", default=146773, type=int)
    parser.add_argument("--stands", default=128, type=int, choices=(128, 512))
    parser.add_argument("--max-other-cores", type=float)
    parser.add_argument("--resume", action="store_true")
    parser.add_argument("--prepare-only", action="store_true")
    args = parser.parse_args()
    if args.max_other_cores is not None and (
            not math.isfinite(args.max_other_cores) or args.max_other_cores <= 0):
        parser.error("Provide a positive host-load limit")
    if any("NEPH_BENCH_" + v in os.environ for v in ("RECORD", "VERIFY", "CHUNK_DUMP", "CHANNELS")):
        parser.error("Disable diagnostic probes before timing")
    os.environ["NEPH_BENCH_TERRAIN"] = str(args.terrain.resolve())
    os.environ["NEPH_BENCH_STANDS"] = str(args.stands)
    order = schedule(args.profiles, args.rounds, args.seed)
    spec = fingerprint(args, order)
    manifest = args.out / "suite.json"
    if args.resume:
        if json.loads(manifest.read_bytes()) != spec:
            raise ValueError("Benchmark inputs have changed")
    else:
        args.out.mkdir(parents=True)
        manifest.write_text(json.dumps(spec, indent=2) + "\n", encoding="utf-8")
    for name in args.profiles:
        work, _, _ = suite.prepare(args, name)
        if suite.PROFILES[name][0] == "fabric":
            seed_loader(args, work)
    if args.prepare_only:
        return
    rows = []
    for block, names in enumerate(order, 1):
        for position, name in enumerate(names, 1):
            try:
                sample = suite.sample(args, name, block)
            finally:
                # These directories only contain the disposable benchmark installations.
                config = args.out / name / "server.properties"
                if config.is_file():
                    safe = properties("idle").replace("online-mode=false", "online-mode=true")
                    safe = safe.replace("enforce-secure-profile=false", "enforce-secure-profile=true")
                    config.write_text(safe + "white-list=true\n", encoding="ascii")
            sample.update(block=block, position=position)
            rows.append(sample)
            if len({tuple(row[k] for k in ("ordered_sha256", "poses_sha256", "terrain_sha256"))
                    for row in rows}) != 1:
                raise ValueError("Workload signatures diverged")
    if fingerprint(args, order) != spec:
        raise ValueError("Inputs changed during measurement")
    report.summarize(rows, strict=True)
    (args.out / "results.json").write_text(json.dumps(rows, indent=2) + "\n", encoding="utf-8")


if __name__ == "__main__":
    main()
