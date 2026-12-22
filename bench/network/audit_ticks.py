"""Validate the published comparisons, shipped JAR identities and optional raw tick windows."""
import argparse
import hashlib
import json
import math
from pathlib import Path
import re

import pack_report
import paired_report
import report
from verify_release import require


BENCH = Path(__file__).resolve().parent


def read(path):
    return json.loads(path.read_bytes())


def digest(release, version):
    entries = [v["distributed_sha256"] for k, v in release["jars"].items()
               if k.endswith(f"+mc{version}-universal.jar")]
    require(len(entries) == 1 and re.fullmatch("[0-9a-f]{64}", entries[0]), f"Missing JAR for {version}")
    return entries[0]


def launches(release):
    matrix = release["matrix"]
    targets = {p.parent.name for p in (BENCH.parents[1] / "versions").glob("*/gradle.properties")}
    require(len(matrix) == len(targets) == 16 and {r["target"] for r in matrix} == targets,
            "Incomplete loader matrix")
    for row in matrix:
        version = row["target"].split("-")[0]
        require(row["jar_sha256"] == digest(release, version) and row["replies"] == 3,
                f"Wrong artifact or missing ping in {row['target']}")


def wires(data, release):
    verify = read(data / "wire.json")
    require(verify["jar_sha256"] == digest(release, "1.21.1"), "Unexpected wire test artifact")
    streams = packets = 0
    for row in verify["runs"]:
        if "verified_streams" not in row:
            continue
        hashes = row["server_hashes"]
        require(row["complete"] and len(hashes) == row["verified_streams"] == row["clients"] == 12,
                "Missing verified clients")
        require(sum(int(n) for n, _ in hashes) == row["packets"], "Server/client packet totals differ")
        ordered = "".join(h for _, h in sorted(hashes)).encode("ascii")
        require(hashlib.sha256(ordered).hexdigest() == row["streams_sha256"], "Wire stream hashes differ")
        packets += row["packets"]
        streams += len(hashes)
    require(streams > 0 and packets > 0, "Missing wire probes")
    print(f"Matched {packets:,} packets across {streams} Fabric 1.21.1 streams.")


def attempts(rows, extra, limit, directory=None, *, dsiw=False, travel=False):
    """Account for each skipped attempt and independently check the CPU exclusion rule."""
    expected = set()
    for row in rows:
        block, profile = row["block"], row["profile"]
        for i in range(1, 8):
            if dsiw or travel:
                label = ("travel" if travel else "mspt") + f"{block}{i}-{profile}"
            else:
                label = f"r{block}" + (f"_try{i}" if i > 1 else "")
            if label == row["label"]:
                break
            expected.add((profile, label))
        else:
            raise ValueError("Attempt label does not match its block")
    rejected = [(r["profile"], r["label"]) for r in extra["over_limit"]]
    for item in extra["interrupted"]:
        rejected.append((item.split("-", 1)[1], item) if dsiw or travel else tuple(item))
    require(len(rejected) == len(expected) and set(rejected) == expected, "Unaccounted or duplicate attempt")
    for row in rows + extra["over_limit"]:
        require(all(math.isfinite(row[k]) and row[k] > 0 for k in ("cpu_cores", "client_cores", "host_cores")),
                "Incomplete CPU counters")
        other = row["host_cores"] - row["cpu_cores"] - row["client_cores"]
        require(math.isclose(other, row["other_cores"], abs_tol=1e-10), "Incorrect background CPU")
        require((other > limit) == ((row["profile"], row["label"]) in expected), "Wrong host-load exclusion")
    if directory:
        for row in extra["over_limit"]:
            report.check_ticks(directory, row)


def compare(data, release, previous, ticks):
    series = read(data / "plan.json")["series"]
    turns = read(data / "turns/plan.json")
    require(turns["name"] == "turns", "Missing client rotation control")
    decoders = read(data / "decoders/plan.json")
    require(decoders["name"] == "decoders", "Missing client decoder control")
    portable = read(data / "portable/plan.json")
    require(portable["name"] == "portable" and portable["java"] == 21, "Missing Java 21 control")
    series.extend((turns, decoders, portable))
    require(len({s["name"] for s in series}) == len(series) and any(s["name"] == "fabric" for s in series),
            "Duplicate or missing comparison")
    total = 0
    for plan in series:
        name = plan["name"]
        require(re.fullmatch("[a-z]+", name), "Invalid series name")
        root = data / name
        spec = read(root / "suite.json")
        rows = read(root / "results.json")
        for k in ("seed", "rounds", "stands", "max_other_cores"):
            require(plan[k] == spec[k], f"Unexpected {k} in {name}")
        require(sorted(plan["profiles"]) == sorted(spec["order"][0]), f"Wrong profiles in {name}")
        java = 21 if name == "portable" else 25
        require(f'version "{java}.' in spec["java"], f"Unexpected runtime in {name}")
        require(spec["sha256"]["nephritis"] == digest(release, "1.21.1"), f"Wrong current JAR in {name}")
        require(spec["sha256"]["previous"] == digest(previous, "1.21.1"), f"Wrong previous JAR in {name}")
        if name == "turns":
            require(spec["sha256"]["load.py"] == turns["load_sha256"], "Unexpected turn driver")
        blocks = paired_report.validate(rows, spec, root if ticks else None)
        attempts(rows, read(root / "exclusions.json"), spec["max_other_cores"], root if ticks else None)
        total += len(rows)
        if name == "decoders":
            require(spec["sha256"]["client_library"] == release["libraries"]["windows"]["distributed_sha256"],
                    "Wrong client library")
            require(all(spec["sha256"][k] == v for k, v in decoders["sha256"].items()),
                    "Wrong decoder client inputs")
            for row in rows:
                decoder = "rust" if row["profile"].endswith("rust") else "reference"
                require(row["client_decoder"] == decoder and row["compressed_frames"] > 0,
                        "Missing decoder or uncompressed run")
            for codec in ("zstd", "lz4"):
                require(spec["profiles"][codec] == spec["profiles"][codec + "rust"],
                        "Different server configurations in decoder comparison")
                for key in ("client_cores", "pose_gap_p95_ms"):
                    m = paired_report.paired(blocks, codec, codec + "rust", key)
                    print(f"{codec} Rust/reference client {key} median change {m['change_of_medians']:+.2f}%")
            continue
        candidate = "neoneph" if "neoneph" in blocks[0] else "neph"
        for baseline in sorted(set(blocks[0]) - {candidate}):
            m = paired_report.paired(blocks, baseline, candidate, "mspt")
            print(f"{name} {candidate}/{baseline} MSPT median change {m['change_of_medians']:+.2f}%, "
                  f"paired {m['median_percent']:+.2f}%, lower in {m['lower']}/{len(blocks)} blocks")
    print(f"Checked {total} independent JVM launches on Minecraft 1.21.1.")


def pack(root, release, previous, ticks, travel=False):
    spec = read(root / "suite.json")
    rows = read(root / "results.json")
    probes = read(root / "wire.json")
    require(spec["sha256"]["nephritis"] == probes["jar_sha256"] == digest(release, "1.20.1"),
            "DSIW JAR differs from release")
    require(spec["sha256"]["previous"] == digest(previous, "1.20.1"), "Wrong previous DSIW JAR")
    require(len(spec["order"]) == (12 if travel else 4) and
            all(sorted(g) == sorted(pack_report.PAIRED) for g in spec["order"]),
            "Invalid pack schedule")
    if travel:
        require(spec["sha256"]["client"] == probes["client_sha256"], "Mismatched travel clients")
        require((spec["world_seed"], spec["stands"], spec["forced_chunks"], spec["teleports"])
                == (203003, 128, 208, 30), "Unexpected travel parameters")
    paired_report.validate_schedule(rows, spec)
    pack_report.validate(rows, root if ticks else None, paired=True, travel=travel)
    require(spec["max_other_cores"] == 1.5, "Unexpected DSIW background limit")
    attempts(rows, read(root / "exclusions.json"), spec["max_other_cores"], root if ticks else None,
             dsiw=True, travel=travel)
    pack_report.check_order(rows, probes, paired=True, travel=travel)
    pack_report.summarize(rows, paired=True)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("directory", nargs="?", type=Path, default=BENCH / "ticks")
    parser.add_argument("--ticks", action="store_true", help="Also verify raw CSVs from the evidence archive")
    args = parser.parse_args()
    current = read(args.directory / "distribution.json")
    former = read(BENCH / "distribution.json")
    launches(current)
    wires(args.directory, current)
    compare(args.directory, current, former, args.ticks)
    pack(args.directory / "dsiw", current, former, args.ticks)
    pack(args.directory / "travel", current, former, args.ticks, travel=True)
