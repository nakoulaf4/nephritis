"""Regression tests for the benchmark design and run-level comparisons."""
import unittest
from pathlib import Path
from tempfile import TemporaryDirectory

import load
import pack_report
from audit_ticks import attempts
from paired import schedule
from paired_report import option_effects, paired, same_packet_counts, validate


def fixture(n=3, stands=128):
    names = [f"mode{i}" for i in range(n)]
    rounds = n * (2 if n % 2 else 1)
    order = schedule(names, rounds, seed=146773)
    spec = dict(rounds=rounds, order=order, max_other_cores=1.5, stands=stands)
    rows = []
    for block, group in enumerate(order, 1):
        for pos, name in enumerate(group, 1):
            rows.append(dict(profile=name, label=f"r{block}", block=block, position=pos,
                             mspt=1.0, p95=2.0, cpu_cores=0.1, alloc_MB_s=10, other_cores=0.5,
                             clients=12, stands=stands, ticks=1200, seconds=60, complete=True,
                             chunks=8640, stand_updates=6 * stands * 400,
                             flush_calls=24000, wire=50000000, pose_gap_ms=150, pose_gap_p95_ms=151,
                             ordered_sha256="d" * 64, poses_sha256="a" * 64, terrain_sha256="e" * 64))
    return rows, spec


class PairedTests(unittest.TestCase):
    def test_travel_requires_chunk_traffic(self):
        row = dict(teleports=30, measured_chunks=810, chunk_bytes=50000000,
                   coords_sha256="a" * 64, terrain_sha256="b" * 64)
        self.assertNotEqual(pack_report.travel_signature(row),
                            pack_report.travel_signature(dict(row, terrain_sha256="c" * 64)))
        for change in (dict(measured_chunks=0), dict(teleports=29), dict(chunk_bytes=0), dict(coords_sha256="")):
            with self.assertRaises(ValueError):
                pack_report.travel_signature(dict(row, **change))

    def test_retries(self):
        kept = dict(block=3, profile="neph", label="r3_try3", host_cores=0.9, cpu_cores=0.3,
                    client_cores=0.1, other_cores=0.5)
        over = dict(kept, label="r3", host_cores=2.0, other_cores=1.6)
        extra = dict(over_limit=[over], interrupted=[["neph", "r3_try2"]])
        attempts([kept], extra, 1.5)
        with self.assertRaisesRegex(ValueError, "Unaccounted"):
            attempts([kept], dict(extra, interrupted=[]), 1.5)
        with self.assertRaisesRegex(ValueError, "Unaccounted"):
            attempts([kept], dict(extra, over_limit=[over, over]), 1.5)
        with self.assertRaisesRegex(ValueError, "Incorrect background"):
            attempts([dict(kept, host_cores=2)], extra, 1.5)
        with self.assertRaisesRegex(ValueError, "Wrong host-load"):
            attempts([kept], extra, 1.7)
        attempts([dict(kept, label="mspt33-default", profile="default")],
                 dict(over_limit=[dict(over, label="mspt31-default", profile="default")],
                      interrupted=["mspt32-default"]), 1.5, dsiw=True)

    def test_schedule(self):
        for n in range(2, 9):
            rows, spec = fixture(n)
            self.assertEqual(len(validate(rows, spec)), spec["rounds"])
        for names, rounds in ((["a"], 6), (["a", "a"], 2), (["a", "b", "c"], 3)):
            with self.assertRaises(ValueError):
                schedule(names, rounds, 0)

    def test_rejects_unbalanced_order(self):
        rows, spec = fixture()
        spec["order"][-1] = spec["order"][0]
        with self.assertRaisesRegex(ValueError, "Unbalanced"):
            validate(rows, spec)

    def test_rejects_mismatched_data(self):
        for change in (dict(position=2), dict(label="r20"), dict(ticks=600), dict(other_cores=1.51),
                       dict(poses_sha256="f" * 64), dict(stand_updates=307199), dict(chunks=8639),
                       dict(other_cores=float("nan")),
                       dict(stands=512, stand_updates=1228800), dict(complete=False)):
            with self.subTest(change=change):
                rows, spec = fixture()
                rows[0].update(change)
                with self.assertRaises(ValueError):
                    validate(rows, spec)

    def test_matched_deltas(self):
        groups = [{"a": {"mspt": 2.0}, "b": {"mspt": 1.0}} for _ in range(12)]
        score = paired(groups, "a", "b", "mspt")
        self.assertEqual(score["lower"], 12)
        self.assertEqual(score["sign_p"], 2 / (2 ** 12))
        self.assertEqual(score["interval"], [-50.0, -50.0])
        self.assertEqual(paired(groups, "b", "a", "mspt")["median_percent"], 100)
        score = paired(groups[:4], "a", "a", "mspt")
        self.assertIsNone(score["interval"])
        self.assertEqual((score["equal"], score["sign_p"]), (4, 1.0))

    def test_independent_options(self):
        block = {"oldwrites": {"mspt": 10}, "eager": {"mspt": 6},
                 "scalar": {"mspt": 12}, "neph": {"mspt": 8}}
        effects = option_effects([block] * 8, ["mspt"])
        self.assertEqual(effects["packedLongs"]["mspt"]["median_delta"], -4)
        self.assertEqual(effects["deferWakeups"]["mspt"]["median_delta"], 2)
        self.assertEqual(effects["deferWakeups"]["mspt"]["lower"], 0)

    def test_sensitivity_keeps_full_comparison(self):
        rows, spec = fixture()
        for row in rows:
            row.update(movement=342840, head=342840, packets=705780)
        rows[0]["packets"] += 1
        blocks = validate(rows, spec)
        a, b = spec["order"][0][:2]
        self.assertEqual(len(same_packet_counts(blocks, a, b)), 5)
        self.assertEqual(len(blocks), 6)

    def test_workload(self):
        for count in (128, 512):
            rows, spec = fixture(2, count)
            validate(rows, spec)
            with TemporaryDirectory() as world:
                load.workload(Path(world), 12, 60, True, count)
                root = Path(world) / "datapacks/nephritis_bench/data/netbench/function"
                start = (root / "start.mcfunction").read_text()
                self.assertEqual(start.count("summon minecraft:armor_stand "), count)
                self.assertIn("schedule function netbench:begin 400t", start)
                self.assertIn("netbench:close 1200t", (root / "begin.mcfunction").read_text())


if __name__ == "__main__":
    unittest.main()
