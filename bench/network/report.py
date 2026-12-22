"""Validate benchmark samples and print per-profile medians. No third-party modules."""
import argparse
from collections import defaultdict
import csv
import json
import math
from pathlib import Path
import re
from statistics import mean, median


def check(row):
    ticks = row["ticks"]
    players = row["clients"]
    if (ticks <= 0 or ticks % 300 or not 2 <= players <= 16 or not math.isfinite(row["seconds"])
            or abs(row["seconds"] - ticks / 20) > 1 or not row["complete"]):
        raise ValueError("Expected complete, real-time samples in multiples of 300 ticks")
    if row["chunks"] != (players // 2) * (ticks // 100) * 120:
        raise ValueError("Chunk count mismatch")
    stands = row.get("stands", 128)
    if stands not in (128, 512) or row["stand_updates"] != (players - players // 2) * stands * (ticks // 3):
        raise ValueError("Entity update count mismatch")
    if not all(math.isfinite(row[k]) and row[k] > 0 for k in (
            "mspt", "p95", "cpu_cores", "alloc_MB_s", "flush_calls", "wire", "pose_gap_ms", "pose_gap_p95_ms")):
        raise ValueError("Missing tick, CPU, allocation, flush or wire counters")
    for key in ("ordered_sha256", "poses_sha256", "terrain_sha256"):
        if not re.fullmatch("[0-9a-f]{64}", row[key]):
            raise ValueError(f"Missing workload signature {key}")


def check_ticks(directory, sample):
    """Recompute every server metric from the retained agent counters."""
    if not all(re.fullmatch(r"[A-Za-z0-9_-]+", sample[key]) for key in ("profile", "label")):
        raise ValueError("Invalid sample path")
    path = directory / sample["profile"] / (sample["label"] + "-ticks.csv")
    with path.open(encoding="ascii") as source:
        data = list(csv.DictReader(source))
    first, count = sample["first_tick"], sample["ticks"]
    if first < 1 or first + count > len(data):
        raise ValueError(f"Missing tick rows in {path}")
    window = data[first:first + count]
    times = sorted(int(row["tick_ns"]) / 1e6 for row in window)

    def delta(field):
        return int(window[-1][field]) - int(data[first - 1][field])

    seconds = delta("epoch_ms") / 1000
    expected = dict(mspt=mean(times), p95=times[math.ceil(0.95 * count) - 1],
                    cpu_cores=delta("cpu_ns") / seconds / 1e9,
                    alloc_MB_s=delta("allocated_bytes") / seconds / 1e6,
                    flush_calls=delta("flush_calls"))
    for field, value in expected.items():
        if not math.isclose(value, sample[field], rel_tol=1e-10):
            raise ValueError(f"Unexpected {field} in {path}")


def summarize(rows, strict=False):
    groups = defaultdict(list)
    seen = set()
    fixture = set()
    for row in rows:
        check(row)
        key = (row["profile"], row["label"])
        if key in seen:
            raise ValueError(f"Duplicate measurement {key}")
        seen.add(key)
        fixture.add((row["clients"], row["ticks"], row.get("stands", 128)))
        groups[row["profile"]].append(row)
    if len(fixture) != 1:
        raise ValueError("Provide one consistent workload")
    if strict:
        if len({len(group) for group in groups.values()}) != 1:
            raise ValueError("Profile sample counts differ")
        for key in ("ordered_sha256", "poses_sha256", "terrain_sha256"):
            if len({row[key] for row in rows}) != 1:
                raise ValueError(f"Workload signatures differ for {key}")
    print("| Profile | Runs | MSPT | p95 ms | CPU cores | Heap MB/s | S2C MB | Flushes | Pose ms | p95 gap ms |")
    print("|---|---:|---:|---:|---:|---:|---:|---:|---:|---:|")
    for profile, runs in groups.items():
        def mid(field):
            return median(row[field] for row in runs)

        print(f"| {profile} | {len(runs)} | {mid('mspt'):.3f} | {mid('p95'):.3f}"
              f" | {mid('cpu_cores'):.3f} | {mid('alloc_MB_s'):.2f} | {mid('wire') / 1e6:.2f}"
              f" | {mid('flush_calls'):.0f} | {mid('pose_gap_ms'):.2f} | {mid('pose_gap_p95_ms'):.2f} |")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("files", type=Path, nargs="*", help="JSON samples, one directory per profile")
    parser.add_argument("--out", type=Path, help="Save merged samples for later review")
    parser.add_argument("--strict", action="store_true", help="Require matching schedules, terrain and sample counts")
    parser.add_argument("--ticks", type=Path, help="Verify server metrics from <root>/<profile>/<label>-ticks.csv")
    args = parser.parse_args()
    rows = []
    for path in args.files or [Path(__file__).with_name("results.json")]:
        sample = json.loads(path.read_text(encoding="utf-8"))
        if isinstance(sample, list):
            rows.extend(sample)
        else:
            rows.append(dict(profile=path.parent.name, **sample))
    if args.ticks:
        for row in rows:
            check_ticks(args.ticks, row)
    summarize(rows, strict=args.strict or not args.files)
    if args.out:
        with args.out.open("x", encoding="utf-8") as output:
            json.dump(rows, output, indent=2)
            output.write("\n")


if __name__ == "__main__":
    main()
