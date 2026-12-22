"""Verify the separate, single-observer 1.20.1 measurements and summarize medians."""
import argparse
from collections import Counter
import json
import math
from pathlib import Path
import re
from statistics import median

from report import check_ticks


PROFILES = ("off", "default", "zstd")
PAIRED = ("off", "previous", "default", "zstd")


def travel_signature(row):
    if row["teleports"] != 30 or row["measured_chunks"] != 30 * 27 or row["chunk_bytes"] <= 0:
        raise ValueError("Missing travel or terrain workload")
    for key in ("terrain_sha256", "coords_sha256"):
        if not re.fullmatch("[0-9a-f]{64}", row[key]):
            raise ValueError(f"Missing terrain signature {key}")
    return tuple(row[k] for k in ("measured_chunks", "chunk_bytes", "terrain_sha256", "coords_sha256"))


def validate(rows, ticks=None, paired=False, travel=False):
    profiles, runs, prefix, limit = (PAIRED, 4, "mspt", 1.5) if paired else (PROFILES, 3, "large", 3)
    if travel:
        profiles, runs, prefix, limit = PAIRED, 12, "travel", 1.5
    if Counter(row["profile"] for row in rows) != {name: runs for name in profiles}:
        raise ValueError(f"Expected {runs} independent launches for each pack profile")
    if len({row["label"] for row in rows}) != len(rows):
        raise ValueError("Duplicate pack launch")
    for row in rows:
        label = row["label"]
        if not re.fullmatch(prefix + r"[0-9]+-" + row["profile"], label):
            raise ValueError(f"Invalid sample name {label}")
        if (not row["complete"] or row["clients"] != 1 or row["ticks"] != 600
                or not 29 < row["seconds"] < 31 or not row["other_cores"] <= limit):
            raise ValueError(f"Incomplete or overloaded launch {label}")
        if (row["recipe_packets"] != 1 or row["joined_chunks"] < 50
                or row["least_updates"] != 200 or row["most_updates"] != 200
                or row["stand_updates"] != 128 * 200 or row["stand_heads"] != 128 * 200
                or row["min_heads"] != 200 or row["max_heads"] != 200
                or row["pose_types"] != {"0x2c": 128 * 10, "0x2d": 128 * 190}):
            raise ValueError(f"Unexpected workload in {label}")
        frames, columns = row["compressed_frames"], row["columns"]
        if (not 0 <= columns <= frames or (columns > 0) != (row["profile"] == "zstd")
                or (frames > 0) != (row["profile"] == "zstd")):
            raise ValueError(f"Unexpected frame format in {label}")
        for field in ("mspt", "p95", "cpu_cores", "alloc_MB_s", "flush_calls", "wire",
                      "pose_gap_ms", "pose_gap_p95_ms", "stand_heads", "packet_bytes"):
            if not math.isfinite(row[field]) or row[field] <= 0:
                raise ValueError(f"Missing {field} in {label}")
        for key in ("ordered_sha256", "poses_sha256"):
            if not re.fullmatch("[0-9a-f]{64}", row[key]):
                raise ValueError(f"Missing {key} in {label}")
        if ticks:
            check_ticks(ticks, row)
    if len({row["poses_sha256"] for row in rows}) != 1:
        raise ValueError("Per-stand update streams differ between launches")
    if travel:
        if len({travel_signature(row) for row in rows}) != 1:
            raise ValueError("Travel workload differs between launches")
    elif any(row["measured_chunks"] for row in rows):
        raise ValueError("Unexpected terrain in stationary run")


def check_order(rows, evidence, paired=False, travel=False):
    """Check the paired digests from separate instrumented runs."""
    probes = evidence["runs"]
    if sorted(p["profile"] for p in probes) != sorted(PROFILES):
        raise ValueError("Missing probe or duplicate profile")
    for probe in probes:
        label = probe["label"]
        prefix = "handoff" if paired else "packetorder"
        if travel:
            prefix = "tripcheck"
            if travel_signature(probe) != travel_signature(rows[0]):
                raise ValueError(f"Different travel workload in {label}")
        if not re.fullmatch(prefix + r"[0-9]+-" + probe["profile"], label):
            raise ValueError(f"Invalid probe label {label}")
        if (probe["server_sha256"] != probe["client_sha256"]
                or not re.fullmatch("[0-9a-f]{64}", probe["server_sha256"])):
            raise ValueError(f"Ordered stream mismatch in {label}")
        if (probe["ticks"] != 600 or probe["stand_updates"] != 128 * 200
                or probe["stand_heads"] != 128 * 200 or probe["packets"] < 2 * 128 * 200
                or probe["poses_sha256"] != rows[0]["poses_sha256"]):
            raise ValueError(f"Unexpected workload in {label}")
        if (not 0 <= probe["columns"] <= probe["compressed_frames"]
                or (probe["columns"] > 0) != (probe["profile"] == "zstd")
                or (probe["compressed_frames"] > 0) != (probe["profile"] == "zstd")):
            raise ValueError(f"Unexpected forwarding format in {label}")
    print(f"Matched {sum(p['packets'] for p in probes):,} packets across {len(probes)} DSIW streams.")


def summarize(rows, paired=False):
    print("| Network | MSPT | p95 ms | CPU cores | Heap MB/s | S2C MB | Flushes | Pose ms | p95 gap ms |")
    print("|---|---:|---:|---:|---:|---:|---:|---:|---:|")
    for profile in PAIRED if paired else PROFILES:
        def mid(key):
            return median(r[key] for r in rows if r["profile"] == profile)

        print(f"| {profile} | {mid('mspt'):.3f} | {mid('p95'):.3f} | {mid('cpu_cores'):.3f}"
              f" | {mid('alloc_MB_s'):.2f} | {mid('wire') / 1e6:.3f} | {mid('flush_calls')}"
              f" | {mid('pose_gap_ms'):.3f} | {mid('pose_gap_p95_ms'):.2f} |")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("file", type=Path, nargs="?", default=Path(__file__).with_name("modpack-results.json"))
    parser.add_argument("--ticks", type=Path, help="pack directory containing off, default and zstd CSV folders")
    parser.add_argument("--order", type=Path, help="modpack-verification.json from the separate wire checks")
    parser.add_argument("--paired", action="store_true", help="Four balanced rounds including the previous JAR")
    parser.add_argument("--travel", action="store_true", help="Twelve balanced rounds with movement and terrain")
    args = parser.parse_args()
    data = json.loads(args.file.read_bytes())
    validate(data, args.ticks, args.paired, args.travel)
    if args.order:
        check_order(data, json.loads(args.order.read_bytes()), args.paired, args.travel)
    summarize(data, args.paired or args.travel)
