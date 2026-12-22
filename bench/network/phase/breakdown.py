"""Summarize inclusive server timings from optional Fabric diagnostic runs."""
import argparse
import csv
import json
from pathlib import Path
from statistics import mean


DURATIONS = ("total", "level", "chunks", "tracker", "connections", "chunk_sender",
             "select", "size", "extract", "construct", "light")
COUNTS = ("buffered", "immediate", "wake", "selector", "packed")


def measure(path):
    sample = json.loads(path.read_bytes())
    if not sample["complete"] or sample["ticks"] <= 0:
        raise ValueError(f"Incomplete run in {path}")
    phases = path.with_name(path.stem + "-phases.csv")
    if not phases.exists():
        phases = path.with_name("phases.csv")
    with phases.open(encoding="ascii") as stream:
        rows = list(csv.DictReader(stream))
    with path.with_name(path.stem + "-ticks.csv").open(encoding="ascii") as stream:
        ticks = list(csv.DictReader(stream))
    if len(rows) != len(ticks) or any(int(row["tick"]) != i for i, row in enumerate(rows)):
        raise ValueError("Phase and timing agents did not see the same tick sequence")
    first = sample["first_tick"]
    window = rows[first:first + sample["ticks"]]
    if len(window) != sample["ticks"] or first < 1:
        raise ValueError("Incomplete tick window")
    if any(int(row["selector"]) > int(row["wake"]) for row in window):
        raise ValueError("Inconsistent selector counters")
    return {**{key + "_us": mean(int(row[key]) for row in window) / 1000 for key in DURATIONS},
            **{key: mean(int(row[key]) for row in window) for key in COUNTS}}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("samples", nargs="+", type=Path, help="load.py JSON files from phase diagnostics")
    args = parser.parse_args()
    for path in args.samples:
        print(path.parent.name, path.stem, " ".join(f"{k}={v:.3f}" for k, v in measure(path).items()))


if __name__ == "__main__":
    main()
