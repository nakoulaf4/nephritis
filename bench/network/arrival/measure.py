"""One-way server-construction to client-decode movement latency diagnostic (Fabric 1.21.1 only).

Runs outside the timing suites and keeps load.py untouched. Pairs each server
movement packet construction timestamp (from arrival-agent.jar) with the client
decode timestamp using before/after clock-offset calibration.
"""
import asyncio
import json
import os
import statistics
import struct
import subprocess
import sys
import threading
import time
from pathlib import Path

BENCH = Path(__file__).resolve().parent.parent
sys.path.insert(0, str(BENCH))
import load
import settings
import suite


def calibrate(work, label, phase, stop_event=None):
    req = work / f"{label}-{phase}.ping"
    rsp = work / f"{label}-{phase}.pong"
    samples = []
    with req.open("wb", buffering=0) as out:
        deadline = time.monotonic() + 20.0
        while not rsp.exists():
            if stop_event and stop_event.is_set():
                return None
            if time.monotonic() > deadline:
                raise TimeoutError(f"Timed out waiting for {rsp.name}")
            time.sleep(0.001)
        with rsp.open("rb", buffering=0) as inp:
            for i in range(64):
                t0 = time.monotonic_ns()
                out.write(bytes([i]))
                buf = bytearray()
                while len(buf) < 8:
                    chunk = inp.read(8 - len(buf))
                    if chunk:
                        buf.extend(chunk)
                    elif time.monotonic() > deadline:
                        raise TimeoutError(f"Calibration read timeout at step {i}")
                t1 = time.monotonic_ns()
                java_ns = struct.unpack(">q", buf)[0]
                rtt = t1 - t0
                offset = ((t0 + t1) // 2) - java_ns
                samples.append((rtt, offset, t0, t1, java_ns))
    samples.sort(key=lambda x: x[0])
    best = samples[:16]
    return {
        "offset_ns": int(statistics.median(s[1] for s in best)),
        "min_rtt_us": round(samples[0][0] / 1000.0, 2),
        "p50_rtt_us": round(statistics.median(s[0] for s in samples) / 1000.0, 2),
        "mid_mono_ns": int(statistics.median((s[2] + s[3]) // 2 for s in best)),
    }


def load_server_events(path):
    data = path.read_bytes()
    assert len(data) % 13 == 0 and len(data) > 0, f"Unexpected binary length {len(data)}"
    events = {}
    for off in range(0, len(data), 13):
        eid, yaw, ts = struct.unpack_from(">Ibq", data, off)
        events.setdefault(eid, []).append((yaw & 0xFF, ts))
    return events


class ArrivalPlayer(load.Player):
    def __init__(self, number, codec):
        super().__init__(number, codec)
        self.arrivals = []

    def handle(self, data):
        now = time.monotonic_ns()
        kind, start = load.parse(data)
        body = data[start:]
        if self.phase == "play" and kind in (0x2E, 0x2F, 0x30, 0x70) and self.start and not self.end:
            eid, off = load.parse(body)
            if eid in self.stands:
                if kind == 0x2F:  # PosRot: dx(2), dy(2), dz(2), yaw(1)
                    yaw = body[off + 6]
                elif kind == 0x30:  # Rot: yaw(1)
                    yaw = body[off]
                elif kind == 0x70:  # Teleport: x(8), y(8), z(8), yaw(1)
                    yaw = body[off + 24]
                else:
                    yaw = None
                if yaw is not None:
                    self.arrivals.append((eid, yaw & 0xFF, now))
        super().handle(data)


async def run_one(work, label, seconds, cmd):
    for suffix in ("-before.ping", "-before.pong", "-after.ping", "-after.pong", "-movement.bin"):
        p = work / f"{label}{suffix}"
        if p.exists():
            p.unlink()
    if (work / "ticks.csv").exists():
        (work / "ticks.csv").unlink()
    world = work / f"bench-{label}"
    import shutil
    if world.exists():
        shutil.rmtree(world)
    base = Path(os.environ["NEPH_BENCH_TERRAIN"])
    load.workload(world, 12, seconds, True, 128)
    shutil.copyfile(base / "level.dat", world / "level.dat")
    shutil.copytree(base / "region", world / "region")
    (work / "server.properties").write_text(settings.properties(label), encoding="ascii")

    cal = {}
    cal_err = []
    stop_cal = threading.Event()
    ready_for_after = threading.Event()

    def cal_thread():
        try:
            cal["before"] = calibrate(work, label, "before", stop_cal)
            while not ready_for_after.is_set() and not stop_cal.is_set():
                ready_for_after.wait(0.05)
            if not stop_cal.is_set():
                cal["after"] = calibrate(work, label, "after", stop_cal)
        except Exception as exc:
            cal_err.append(exc)

    t = threading.Thread(target=cal_thread, daemon=True)
    t.start()
    log_path = work / f"{label}.log"
    log = log_path.open("wb")
    proc = await asyncio.create_subprocess_exec(
        *cmd, cwd=work, stdin=asyncio.subprocess.PIPE, stdout=log, stderr=asyncio.subprocess.STDOUT
    )
    load.affinity(proc.pid, os.environ.get("NEPH_BENCH_SERVER_CPUS"))

    async def command(line):
        proc.stdin.write((line + "\n").encode())
        await proc.stdin.drain()

    try:
        deadline = time.monotonic() + 180
        while True:
            if proc.returncode is not None:
                raise RuntimeError(f"Server exited early ({proc.returncode})")
            if cal_err:
                raise cal_err[0]
            if "Done (" in log_path.read_text(errors="replace"):
                break
            if time.monotonic() > deadline:
                raise TimeoutError("Server startup timeout")
            await asyncio.sleep(0.5)
        for line in [
            "gamerule doMobSpawning false", "gamerule doDaylightCycle false",
            "gamerule doWeatherCycle false", "gamerule doTraderSpawning false",
            "gamerule sendCommandFeedback false", "gamerule randomTickSpeed 0",
            "gamerule spawnRadius 0", "setworldspawn 0 192 0",
            "time set noon", "weather clear",
        ]:
            await command(line)
        players = [ArrivalPlayer(i, 0) for i in range(12)]
        tasks = []
        for p in players:
            tasks.append(asyncio.create_task(p.run()))
            await asyncio.sleep(0.25)
        await asyncio.wait_for(asyncio.gather(*(p.ready.wait() for p in players)), timeout=90)
        await command("schedule function netbench:start 5t")
        clock = asyncio.get_running_loop()
        step_deadline = clock.time()
        for i in range(20 * (50 + seconds * 2)):
            if proc.returncode is not None:
                raise RuntimeError("Server stopped during run")
            if all(p.end is not None for p in players):
                break
            for k, p in enumerate(players):
                if tasks[k].done():
                    tasks[k].result()
                p.send(0x1C, struct.pack(">ff?", (i + k) % 360, 0.0, False))
            step_deadline += 0.05
            await asyncio.sleep(max(0, step_deadline - clock.time()))
        else:
            raise TimeoutError("Timed out waiting for NB_SAMPLE_CLOSE")
        await asyncio.sleep(0.25)
        for task in tasks:
            task.cancel()
        await asyncio.gather(*tasks, return_exceptions=True)
        ready_for_after.set()
        await command("stop")
        await asyncio.wait_for(proc.wait(), timeout=60)
    finally:
        if proc.returncode is None:
            proc.kill()
            await proc.wait()
        log.close()
        safe = settings.properties("idle").replace("online-mode=false", "online-mode=true")
        safe = safe.replace("enforce-secure-profile=false", "enforce-secure-profile=true")
        (work / "server.properties").write_text(safe + "white-list=true\n", encoding="ascii")

    t.join(timeout=25)
    stop_cal.set()
    if cal_err:
        raise cal_err[0]
    assert cal.get("before") and cal.get("after"), "Missing clock calibration"

    b, a = cal["before"], cal["after"]
    # Linear interpolation of offset_ns over monotonic time to remove any clock drift
    dt = max(1, a["mid_mono_ns"] - b["mid_mono_ns"])
    slope = (a["offset_ns"] - b["offset_ns"]) / dt

    server_events = load_server_events(work / f"{label}-movement.bin")
    latencies_ms = []
    matched = 0
    unmatched = 0
    for p in players[6:]:  # 6 observer clients watching the 128 stands
        cursors = {}
        for eid, yaw, recv_ns in p.arrivals:
            seq = server_events.get(eid)
            if not seq:
                unmatched += 1
                continue
            idx = cursors.get(eid, 0)
            # Advance to matching yaw with closest server timestamp <= recv_ns + 5ms
            best_idx = None
            while idx < len(seq):
                syaw, sts = seq[idx]
                est_off = b["offset_ns"] + slope * (recv_ns - b["mid_mono_ns"])
                delta_ns = recv_ns - (sts + est_off)
                if syaw == yaw and -5_000_000 <= delta_ns <= 200_000_000:
                    best_idx = idx
                    break
                if delta_ns < -5_000_000:
                    break
                idx += 1
            if best_idx is not None:
                syaw, sts = seq[best_idx]
                est_off = b["offset_ns"] + slope * (recv_ns - b["mid_mono_ns"])
                latencies_ms.append((recv_ns - (sts + est_off)) / 1e6)
                cursors[eid] = best_idx + 1
                matched += 1
            else:
                unmatched += 1

    latencies_ms.sort()
    assert matched >= 300_000 and unmatched == 0, f"Match mismatch: matched={matched}, unmatched={unmatched}"
    n = len(latencies_ms)
    return {
        "label": label,
        "matched": matched,
        "unmatched": unmatched,
        "before_rtt_us": b["min_rtt_us"],
        "after_rtt_us": a["min_rtt_us"],
        "drift_us": round((a["offset_ns"] - b["offset_ns"]) / 1000.0, 2),
        "min_ms": round(latencies_ms[0], 3),
        "p50_ms": round(latencies_ms[n // 2], 3),
        "p95_ms": round(latencies_ms[int(n * 0.95)], 3),
        "p99_ms": round(latencies_ms[int(n * 0.99)], 3),
        "max_ms": round(latencies_ms[-1], 3),
        "mean_ms": round(statistics.mean(latencies_ms), 3),
    }


def main():
    repo = BENCH.parents[1]
    lab = repo / "build/lab"
    ticks = lab / "ticks"
    out = ticks / "arrival"
    out.mkdir(parents=True, exist_ok=True)
    agent = (ticks / "arrival-agent/arrival-agent.jar").resolve()
    os.environ["NEPH_BENCH_TERRAIN"] = str((ticks / "base/bench-base").resolve())
    load.affinity(os.getpid(), os.environ.get("NEPH_BENCH_CLIENT_CPUS"))

    from types import SimpleNamespace
    import shutil
    profiles = [
        ("off", next((repo / "build/releases").glob("*+mc1.21.1-universal.jar")), ["-Dnephritis.network.enabled=false"]),
        ("previous", next((ticks / "v1").glob("*+mc1.21.1-universal.jar")), []),
        ("eager", next((repo / "build/releases").glob("*+mc1.21.1-universal.jar")), ["-Dnephritis.network.deferWakeups=false"]),
        ("neph", next((repo / "build/releases").glob("*+mc1.21.1-universal.jar")), []),
    ]
    api = next((lab / "mods").glob("fabric-api*.jar"))
    meter = lab / "meter3/meter.jar"
    fabric_base = ticks / "pilot/current"
    results = []
    for name, mod_jar, extra_flags in profiles:
        work = out / name
        if work.exists():
            shutil.rmtree(work)
        work.mkdir(parents=True)
        for item in ("fabric.jar", "server.jar", "eula.txt"):
            shutil.copyfile(fabric_base / item, work / item)
        shutil.copytree(fabric_base / ".fabric/server", work / ".fabric/server")
        mods = work / "mods"
        mods.mkdir()
        shutil.copyfile(api, mods / api.name)
        shutil.copyfile(mod_jar, mods / mod_jar.name)
        label = "r1"
        cmd = [
            "java", "-Xms512m", "-Xmx1600m", "-XX:ActiveProcessorCount=4",
            "-Djava.awt.headless=true",
            f"-javaagent:{meter.resolve()}",
            f"-javaagent:{agent}",
            f"-Dnetbench.arrival={label}",
            "--enable-native-access=ALL-UNNAMED",
            "-Dio.netty.eventLoopThreads=2",
            *extra_flags,
            "-jar", "fabric.jar", "nogui",
        ]
        print(f"Measuring arrival latency: {name}...", flush=True)
        row = asyncio.run(run_one(work, label, 60, cmd))
        row["profile"] = name
        results.append(row)
        print(f"  {name}: matched={row['matched']} p50={row['p50_ms']}ms p95={row['p95_ms']}ms p99={row['p99_ms']}ms max={row['max_ms']}ms (rtt {row['before_rtt_us']}/{row['after_rtt_us']}us, drift {row['drift_us']}us)", flush=True)
    summary = {
        "note": "Diagnostic one-way movement packet delivery latency on Fabric 1.21.1 (12 clients, 128 stands, 60s). Excluded from MSPT timing comparisons.",
        "jar_sha256": suite.sha256(next((repo / "build/releases").glob("*+mc1.21.1-universal.jar"))),
        "runs": results,
    }
    (out / "results.json").write_text(json.dumps(summary, indent=2) + "\n", encoding="utf-8")
    (BENCH / "ticks/arrival.json").write_text(json.dumps(summary, indent=2) + "\n", encoding="utf-8")
    print("Saved arrival latency results to bench/network/ticks/arrival.json")


if __name__ == "__main__":
    main()
