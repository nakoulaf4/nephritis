"""Audit the balanced schedule and report run-level paired differences, including slowdowns."""
import argparse
from collections import Counter
import json
import math
from pathlib import Path
import re
from statistics import mean, median

import report


METRICS = ("mspt", "p95", "cpu_cores", "client_cores", "alloc_MB_s", "wire", "flush_calls",
           "pose_gap_ms", "pose_gap_p95_ms", "other_cores")


def validate_schedule(rows, spec):
    order = spec["order"]
    if not order:
        raise ValueError("Missing run order")
    groups = len(order)
    n = len(order[0])
    if n < 2 or len(rows) != n * groups or groups != spec["rounds"]:
        raise ValueError("Incomplete comparison")
    names = set(order[0])
    if len(names) != n or any(sorted(block) != sorted(names) for block in order):
        raise ValueError("Mismatched profiles in block")
    slots = Counter((i, name) for block in order for i, name in enumerate(block))
    edges = Counter(pair for block in order for pair in zip(block, block[1:]))
    if len(slots) != n * n or len(edges) != n * (n - 1) or set(slots.values()) != {groups // n} or (
            set(edges.values()) != {groups // n}):
        raise ValueError("Unbalanced run order")
    for i, row in enumerate(rows):
        block, pos = divmod(i, n)
        if (row["block"], row["position"], row["profile"]) != (block + 1, pos + 1, order[block][pos]):
            raise ValueError("Results do not match the planned order")


def validate(rows, spec, ticks=None):
    validate_schedule(rows, spec)
    order = spec["order"]
    n = len(order[0])
    blocks = []
    for block, sequence in enumerate(order, 1):
        group = {}
        for pos, name in enumerate(sequence, 1):
            row = rows[(block - 1) * n + pos - 1]
            if not re.fullmatch(f"r{block}(_try[2-7])?", row["label"]):
                raise ValueError("Incorrect sample identifier")
            if row["clients"] != 12 or row["ticks"] != 1200:
                raise ValueError("Expected the 60 second, 12 client route")
            if row.get("stands", 128) != spec.get("stands", 128):
                raise ValueError("Unexpected number of armor stands")
            if spec["max_other_cores"] is not None and (
                    not math.isfinite(row["other_cores"]) or row["other_cores"] > spec["max_other_cores"]):
                raise ValueError("Background load exceeded the prespecified limit")
            report.check(row)
            if ticks:
                report.check_ticks(ticks, row)
            group[name] = row
        blocks.append(group)
    for key in ("ordered_sha256", "poses_sha256", "terrain_sha256"):
        if len({r[key] for r in rows}) != 1:
            raise ValueError("Workload signatures differ")
    return blocks


def paired(blocks, control, candidate, key):
    x = [group[control][key] for group in blocks]
    y = [group[candidate][key] for group in blocks]
    diffs = [b - a for a, b in zip(x, y)]
    changes = sorted(100 * (b - a) / a for a, b in zip(x, y)) if min(x) > 0 else []
    faster = sum(d < 0 for d in diffs)
    slower = sum(d > 0 for d in diffs)
    n = faster + slower
    # Descriptive paired sign test. Blocks, not individual ticks, are the sampling units.
    tail = sum(math.comb(n, j) for j in range(min(faster, slower) + 1))
    p = min(1.0, 2 * tail / (1 << n))
    # Non-parametric interval from the paired percent changes. Omit it for very few blocks.
    size = len(changes)
    cut = 0
    cumulative = 0
    for i in range(size // 2):
        cumulative += math.comb(size, i)
        if 2 * cumulative / (1 << size) > 0.05:
            break
        cut += 1
    return dict(baseline=median(x), candidate=median(y), change_of_medians=100 * (median(y) / median(x) - 1)
                if median(x) > 0 else None, mean_delta=mean(diffs), median_delta=median(diffs),
                median_percent=median(changes) if changes else None, lower=faster, higher=slower,
                equal=len(x) - n, sign_p=p, interval=[changes[cut - 1], changes[-cut]] if cut else None)


def same_packet_counts(blocks, control, candidate):
    """Secondary comparison. The primary estimate always includes every accepted block."""
    keys = ("packets", "movement", "head", "chunks", "stand_updates")
    return [group for group in blocks if all(group[control][k] == group[candidate][k] for k in keys)]


def option_effects(blocks, keys):
    """Within each block, give each setting of the other option equal weight."""
    effects = {}
    for option, off, on in (
            ("packedLongs", ("oldwrites", "scalar"), ("eager", "neph")),
            ("deferWakeups", ("oldwrites", "eager"), ("scalar", "neph"))):
        averaged = []
        for block in blocks:
            pair = {}
            for label, profiles in (("off", off), ("on", on)):
                pair[label] = {k: mean(block[profile][k] for profile in profiles) for k in keys}
            averaged.append(pair)
        effects[option] = {k: paired(averaged, "off", "on", k) for k in keys}
    return effects


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("data", type=Path, help="Directory with suite.json and results.json")
    parser.add_argument("candidate")
    parser.add_argument("--ticks", action="store_true", help="Verify every measured tick window")
    parser.add_argument("--json", type=Path, help="Write a derived comparison")
    args = parser.parse_args()
    spec = json.loads((args.data / "suite.json").read_bytes())
    rows = json.loads((args.data / "results.json").read_bytes())
    blocks = validate(rows, spec, args.data if args.ticks else None)
    if args.candidate not in blocks[0]:
        parser.error("Unknown candidate")
    report.summarize(rows, strict=True)
    computed = {}
    for control in sorted(set(blocks[0]) - {args.candidate}):
        stats = {k: paired(blocks, control, args.candidate, k) for k in METRICS if k in rows[0]}
        computed[control] = stats
        ms = stats["mspt"]
        print(f"{args.candidate} vs {control}, paired MSPT {ms['median_percent']:+.2f}%, "
              f"lower in {ms['lower']} of {len(blocks)} blocks, two-sided sign p={ms['sign_p']:.5f}")
        exact = same_packet_counts(blocks, control, args.candidate)
        if exact:
            sensitivity = paired(exact, control, args.candidate, "mspt")
            stats["equal_packet_counts_mspt"] = sensitivity
            print(f"  Equal packet counts in {len(exact)} pairs, paired MSPT {sensitivity['median_percent']:+.2f}%")
        else:
            print("  No pair with identical packet counts")
    result = dict(candidate=args.candidate, comparisons=computed)
    if set(blocks[0]) == {"oldwrites", "eager", "scalar", "neph"}:
        effects = option_effects(blocks, [k for k in METRICS if k in rows[0]])
        result["option_effects"] = effects
        for option, stats in effects.items():
            for key in ("mspt", "p95", "flush_calls", "pose_gap_p95_ms"):
                m = stats[key]
                print(f"{option} averaged over the other setting, {key} {m['median_percent']:+.2f}%, "
                      f"lower in {m['lower']} of {len(blocks)} blocks")
    if args.json:
        args.json.write_text(json.dumps(result, indent=2, allow_nan=False) + "\n", encoding="utf-8")


if __name__ == "__main__":
    main()
