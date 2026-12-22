"""Local-only Fabric 26.1.2 (protocol 775) benchmark:
1) Head-to-head comparison: Fabric Vanilla vs PulseNet 1.1.0 vs Nephritis v3 (vanilla & Zstd).
2) Targeted feature stress benchmarks: particleFilter, coalesceBlockUpdates, mob pen, phaseFlush.

Requires Java 25, Python 3.14+ (compression.zstd), meter.jar, and local loopback only.
"""
import argparse
import asyncio
import collections
import csv
import hashlib
import json
import math
import os
import re
import shutil
import statistics
import struct
import sys
import time
import zlib
from pathlib import Path

BENCH = Path(__file__).resolve().parent
REPO = BENCH.parents[1]
LAB = REPO / "build/lab"
sys.path.insert(0, str(BENCH))
import load
import paired
import paired_report

HOST = "127.0.0.1"
PORT = 32659
PROTO = 775


def props_26(world, max_players=16, view=6):
    return f"""server-ip={HOST}
server-port={PORT}
online-mode=false
enforce-secure-profile=false
white-list=false
enable-query=false
enable-rcon=false
enable-status=true
level-name={world}
level-type=minecraft:flat
generator-settings={{"layers":[{{"block":"minecraft:bedrock","height":1}},{{"block":"minecraft:stone","height":3}},{{"block":"minecraft:grass_block","height":1}}],"biome":"minecraft:plains"}}
level-seed=261200
generate-structures=false
gamemode=spectator
max-players={max_players}
simulation-distance={view}
view-distance={view}
spawn-protection=0
difficulty=peaceful
max-tick-time=120000
network-compression-threshold=256
"""


def safe_props():
    return (props_26("idle")
            .replace("online-mode=false", "online-mode=true")
            .replace("enforce-secure-profile=false", "enforce-secure-profile=true")
            .replace("white-list=false", "white-list=true") + "enforce-whitelist=true\n")


def encode_client_info(view_dist=6, particle_status=0):
    # Protocol 775 ClientInformation: lang, viewDist(byte), chatVis(varint), chatColors(bool),
    # skinParts(ubyte), mainHand(varint), textFilter(bool), allowListing(bool), particleStatus(varint)
    return (load.string("en_us")
            + struct.pack(">b", view_dist)
            + load.varint(0)
            + b"\x01"
            + b"\x7f"
            + load.varint(1)
            + b"\x00\x01"
            + load.varint(particle_status))


class Player775:
    def __init__(self, number, codec=0, particle_status=0):
        self.number = number
        self.name = f"Bench{number}"
        self.codec = codec
        self.particle_status = particle_status
        self.ready = asyncio.Event()
        self.compressed = False
        self.phase = "login"
        self.announced = False
        self.wire = 0
        self.packets = 0
        self.packet_bytes = 0
        self.chunks = 0
        self.particles = 0
        self.block_updates = 0
        self.section_updates = 0
        self.mob_moves = 0
        self.mob_velocities = 0
        self.compressed_frames = 0
        self.start = self.end = None
        self.before = self.after = None
        self.pos = (0.0, 10.0, 0.0)

    def send(self, packet_id, data=b""):
        payload = load.varint(packet_id) + data
        if self.compressed:
            payload = b"\x00" + payload
        self.writer.write(load.varint(len(payload)) + payload)

    async def run(self):
        reader, self.writer = await asyncio.open_connection(HOST, PORT)
        # Handshake -> Login
        self.send(0x00, load.varint(PROTO) + load.string(HOST) + struct.pack(">H", PORT) + b"\x02")
        # Login hello
        self.send(0x00, load.string(self.name) + hashlib.md5(("OfflinePlayer:" + self.name).encode()).digest())
        while True:
            n = prefix = 0
            for shift in range(0, 21, 7):
                b = (await reader.readexactly(1))[0]
                prefix += 1
                n |= (b & 127) << shift
                if b < 128:
                    break
            data = await reader.readexactly(n)
            self.wire += n + prefix
            if self.compressed:
                if data.startswith(bytes.fromhex("ffffffff0f4e5001")):
                    assert self.announced and self.codec == data[8] and data[14] in (0, 1)
                    size = int.from_bytes(data[10:14], "big")
                    if self.codec == 1:
                        from compression import zstd
                        decoded = zstd.decompress(data[15:])
                    else:
                        decoded = load.lz4_block(data[15:], size)
                    assert len(decoded) == size
                    if data[14] == 1:
                        decoded = load.unpack_columns(decoded, data[9])
                    pos = 0
                    for _ in range(data[9]):
                        plen, pos = load.parse(decoded, pos)
                        self.handle(decoded[pos:pos + plen])
                        pos += plen
                    assert pos == len(decoded)
                    self.compressed_frames += 1
                    continue
                length, pos = load.parse(data)
                data = zlib.decompress(data[pos:]) if length else data[pos:]
                assert not length or length == len(data)
            self.handle(data)

    def handle(self, data):
        kind, start = load.parse(data)
        body = data[start:]
        if self.phase == "login":
            if kind == 0x00:
                raise RuntimeError(f"Login disconnect: {body[:200]}")
            if kind == 0x03:
                self.compressed = True
            elif kind == 0x02:
                self.send(0x03)  # login_acknowledged
                self.phase = "config"
                self.send(0x00, encode_client_info(6, self.particle_status))
            return
        if self.phase == "config":
            if kind == 0x02:
                raise RuntimeError(f"Config disconnect: {body[:200]}")
            if kind == 0x0E:  # select_known_packs
                self.send(0x07, b"\x00")
            elif kind == 0x04:  # keep_alive
                self.send(0x04, body)
            elif kind == 0x05:  # ping (Fabric networking barrier)
                self.send(0x05, body)
            elif kind == 0x03:  # finish_configuration
                self.send(0x03)
                self.phase = "play"
            return
        # PLAY phase (protocol 775)
        self.packets += 1
        self.packet_bytes += len(data)
        if kind == 0x20:
            raise RuntimeError(f"Play disconnect: {body[:200]}")
        if kind == 0x31:  # login (join game)
            self.send(0x0E, encode_client_info(6, self.particle_status))
            if self.codec > 0:
                self.send(0x16, load.string("nephritis:frames_v1") + bytes([self.codec]))
                self.announced = True
        elif kind == 0x2C:  # keep_alive
            self.send(0x1C, body)
        elif kind == 0x0B:  # chunk_batch_finished
            self.send(0x0B, struct.pack(">f", 16.0))
        elif kind == 0x48:  # player_position
            tp_id, off = load.parse(body)
            x, y, z = struct.unpack_from(">ddd", body, off)
            self.pos = (x, y, z)
            self.send(0x00, load.varint(tp_id))
            self.send(0x1F, struct.pack(">dddffB", x, y, z, 0.0, 0.0, 0))
        elif kind == 0x2D:  # level_chunk_with_light
            self.chunks += 1
            if self.chunks >= 25:
                self.ready.set()
        elif kind == 0x2F:  # level_particles
            self.particles += 1
        elif kind == 0x08:  # block_update
            self.block_updates += 1
        elif kind == 0x54:  # section_blocks_update
            self.section_updates += 1
        elif kind in (0x35, 0x36, 0x38, 0x7D):  # move_entity / teleport_entity
            self.mob_moves += 1
        elif kind == 0x65:  # set_entity_motion
            self.mob_velocities += 1
        elif kind == 0x79:  # system_chat
            if b"NB26_BEGIN" in body:
                self.start = time.time_ns() // 1_000_000
                self.before = self.totals()
            elif b"NB26_END" in body:
                self.end = time.time_ns() // 1_000_000
                self.after = self.totals()

    def totals(self):
        return collections.Counter(
            wire=self.wire, packets=self.packets, packet_bytes=self.packet_bytes,
            chunks=self.chunks, particles=self.particles,
            block_updates=self.block_updates, section_updates=self.section_updates,
            mob_moves=self.mob_moves, mob_velocities=self.mob_velocities,
            compressed_frames=self.compressed_frames,
        )


def write_datapack(world, scenario, clients, seconds):
    root = world / "datapacks/nb26/data/nb26/function"
    root.mkdir(parents=True, exist_ok=True)
    (world / "datapacks/nb26/pack.mcmeta").write_text(
        json.dumps({"pack": {"min_format": 100, "max_format": 110, "description": "NB26"}}),
        encoding="ascii",
    )

    def fn(name, lines):
        (root / f"{name}.mcfunction").write_text("\n".join(lines) + "\n", encoding="ascii")

    ticks = seconds * 20
    fn("begin", ['tellraw @a {"text":"NB26_BEGIN"}', f"schedule function nb26:end {ticks}t"])
    fn("end", ['tellraw @a {"text":"NB26_END"}'])

    if scenario == "head2head":
        # 8 clients: 4 client-driven flyers crossing chunk borders + 4 observers watching 128 stands & particles
        setup = [f"tp Bench{i} 0 12 {i * 4}" for i in range(clients)]
        setup += [f"summon minecraft:armor_stand {x * 2} 6 {z * 2} {{NoGravity:1b}}"
                  for x in range(-4, 4) for z in range(-8, 8)]
        fn("spin", [
            "execute as @e[type=minecraft:armor_stand] at @s run tp @s ~ ~ ~ ~12 ~",
            "schedule function nb26:spin 3t",
        ])
        fn("burst", [
            *(f"particle minecraft:flame {(k - 5) * 0.5} 8 0 0.5 0.5 0.5 0.01 1 normal @a" for k in range(12)),
            "schedule function nb26:burst 2t",
        ])
        fn("start", setup + [
            "schedule function nb26:spin 2t",
            "schedule function nb26:burst 2t",
            "schedule function nb26:begin 200t",
        ])
    elif scenario == "particles_filter":
        setup = [f"tp Bench{i} 0 10 0" for i in range(clients)]
        fn("burst", [
            *(f"particle minecraft:flame {(k - 10) * 0.3} 8 0 0.5 0.5 0.5 0.01 1 normal @a" for k in range(25)),
            "schedule function nb26:burst 1t",
        ])
        fn("start", setup + ["schedule function nb26:burst 2t", "schedule function nb26:begin 80t"])
    elif scenario == "block_coalesce":
        setup = [f"tp Bench{i} 8 32 8" for i in range(clients)]
        # Toggle 16x16x16 = 4096 blocks spanning 2 sections in chunk (0, 0) every 10 ticks
        fn("fill_a", ["fill 0 8 0 15 23 15 minecraft:stone", "schedule function nb26:fill_b 10t"])
        fn("fill_b", ["fill 0 8 0 15 23 15 minecraft:air", "schedule function nb26:fill_a 10t"])
        fn("start", setup + ["schedule function nb26:fill_a 4t", "schedule function nb26:begin 80t"])
    elif scenario == "mob_pen":
        # Tight 2x2 interior pen so all 64 sheep stay continuously crammed every tick (deterministic)
        setup = [
            f"tp Bench{i} 0 12 8" for i in range(clients)
        ] + [
            "fill -1 5 -1 2 8 2 minecraft:stone hollow",
            "fill 0 6 0 1 8 1 minecraft:air",
            "fill 0 5 0 1 5 1 minecraft:grass_block",
        ] + [
            f"summon minecraft:sheep {0.5 + (i % 2) * 0.5} 6 {0.5 + ((i // 2) % 2) * 0.5}" for i in range(64)
        ]
        fn("start", setup + ["schedule function nb26:begin 100t"])
    elif scenario == "phase_flush":
        setup = [f"tp Bench{i} 0 12 {i * 4}" for i in range(clients)]
        fn("start", setup + ["schedule function nb26:begin 80t"])
    elif scenario == "tracking_heavy":
        # 24 moving players across 384x384 world + 900 tracked armor stands (30x30 grid every 12 blocks)
        setup = [f"tp Bench{i} {(i % 6) * 64 - 160} 12 {(i // 6) * 64 - 96}" for i in range(clients)]
        setup += [f"summon minecraft:armor_stand {x * 12} 6 {z * 12} {{NoGravity:1b}}"
                  for x in range(-15, 15) for z in range(-15, 15)]
        fn("start", setup + ["schedule function nb26:begin 120t"])
    else:
        raise ValueError(scenario)


def parse_ticks(csv_path, start_ms, end_ms):
    rows = list(csv.DictReader(csv_path.open()))
    chosen = [r for r in rows if start_ms <= int(r["epoch_ms"]) <= end_ms]
    assert len(chosen) >= 100, f"Too few ticks measured: {len(chosen)}"
    times = [int(r["tick_ns"]) / 1e6 for r in chosen]
    times_sorted = sorted(times)
    i0 = rows.index(chosen[0])
    i1 = rows.index(chosen[-1])
    base = rows[max(0, i0 - 1)]
    tail = rows[i1]
    secs = max(0.001, (int(tail["epoch_ms"]) - int(base["epoch_ms"])) / 1000.0)
    return {
        "ticks": len(chosen),
        "mspt": round(statistics.mean(times), 3),
        "p95": round(times_sorted[int(len(times_sorted) * 0.95)], 3),
        "cpu_cores": round((int(tail["cpu_ns"]) - int(base["cpu_ns"])) / 1e9 / secs, 3),
        "alloc_MB_s": round((int(tail["allocated_bytes"]) - int(base["allocated_bytes"])) / 1e6 / secs, 2),
        "flush_calls": int(tail["flush_calls"]) - int(base["flush_calls"]),
    }


def prepare_26(work, mods):
    src = LAB / "mspt-matrix/26.1.2-fabric"
    if work.exists():
        shutil.rmtree(work)
    work.mkdir(parents=True)
    for item in ("fabric.jar", "eula.txt"):
        shutil.copyfile(src / item, work / item)
    for d in ("libraries", "versions", ".fabric"):
        if (src / d).exists():
            shutil.copytree(src / d, work / d)
    (work / "mods").mkdir()
    api26 = next((src / "mods").glob("fabric-api-*.jar"))
    shutil.copyfile(api26, work / "mods" / api26.name)
    for m in mods:
        shutil.copyfile(m, work / "mods" / m.name)


async def run_scenario(work, label, scenario, client_specs, seconds, extra_jvm, codec=0):
    world_name = f"w-{label}"
    world = work / world_name
    if world.exists():
        shutil.rmtree(world)
    write_datapack(world, scenario, len(client_specs), seconds)
    if (work / "ticks.csv").exists():
        (work / "ticks.csv").unlink()
    (work / "server.properties").write_text(props_26(world_name, max_players=max(16, len(client_specs) + 4)), encoding="ascii")
    meter = (LAB / "meter3/meter.jar").resolve()
    cmd = [
        "java", "-Xms512m", "-Xmx1600m", "-XX:ActiveProcessorCount=4",
        "-Djava.awt.headless=true",
        f"-javaagent:{meter}",
        "--enable-native-access=ALL-UNNAMED",
        "-Dio.netty.eventLoopThreads=2",
        *extra_jvm,
        "-jar", "fabric.jar", "nogui",
    ]
    log_path = work / f"{label}.log"
    load.affinity(os.getpid(), os.environ.get("NEPH_BENCH_CLIENT_CPUS"))
    with log_path.open("wb") as stream:
        proc = await asyncio.create_subprocess_exec(
            *cmd, cwd=work, stdin=asyncio.subprocess.PIPE, stdout=stream, stderr=asyncio.subprocess.STDOUT
        )
        load.affinity(proc.pid, os.environ.get("NEPH_BENCH_SERVER_CPUS"))

        async def command(line):
            proc.stdin.write((line + "\n").encode())
            await proc.stdin.drain()

        tasks = []
        players = [Player775(i, codec=codec, particle_status=ps) for i, ps in enumerate(client_specs)]
        try:
            for _ in range(240):
                if proc.returncode is not None:
                    raise RuntimeError(f"Server exited early ({proc.returncode})\n" + log_path.read_text(errors="replace")[-1200:])
                if "Done (" in log_path.read_text(errors="replace"):
                    break
                await asyncio.sleep(0.5)
            else:
                raise TimeoutError("Server startup")
            for line in [
                "gamerule spawn_mobs false", "gamerule advance_time false",
                "gamerule advance_weather false", "gamerule send_command_feedback false",
                "gamerule random_tick_speed 0", "gamerule respawn_radius 0",
                "gamerule max_entity_cramming 0",
                "time set noon", "weather clear",
            ]:
                await command(line)
            for p in players:
                tasks.append(asyncio.create_task(p.run()))
                await asyncio.sleep(0.2)
            for _ in range(300):
                for t in tasks:
                    if t.done():
                        t.result()
                if all(p.ready.is_set() for p in players):
                    break
                await asyncio.sleep(0.1)
            else:
                st = [(p.name, p.phase, p.chunks, p.packets) for p in players]
                raise TimeoutError(f"Clients not ready: {st}")
            await command("schedule function nb26:start 5t")
            clock = asyncio.get_running_loop()
            step = clock.time()
            cpu0 = None
            for i in range(20 * (seconds + 45)):
                if cpu0 is None and all(p.start is not None for p in players):
                    cpu0 = load.cpu_snapshot()
                if all(p.end is not None for p in players):
                    break
                fly_count = len(players) if scenario in ("phase_flush", "tracking_heavy") else (len(players) // 2 if scenario == "head2head" else 0)
                for k, p in enumerate(players):
                    if tasks[k].done():
                        tasks[k].result()
                    if k < fly_count and i >= 10:
                        if scenario == "tracking_heavy":
                            bx = float((k % 6) * 64 - 160)
                            bz = float((k // 6) * 64 - 96)
                            phase = (i - 10) % 80
                            dx = float(phase * 1.5 if phase < 40 else (80 - phase) * 1.5)
                            x = bx + dx
                            z = bz + (dx * 0.5)
                            p.pos = (x, 12.0, z)
                            p.send(0x1E, struct.pack(">dddB", x, 12.0, z, 0))
                        else:
                            phase = (i - 10) % 80
                            x = float(phase * 4 if phase < 40 else (80 - phase) * 4)
                            p.pos = (x, 12.0, float(k * 4))
                            p.send(0x1E, struct.pack(">dddB", x, 12.0, float(k * 4), 0))
                    else:
                        p.send(0x20, struct.pack(">ffB", float((6 * i + k) % 360), 0.0, 0))
                step += 0.05
                await asyncio.sleep(max(0.0, step - clock.time()))
            else:
                st = [(p.name, p.phase, p.start, p.end, p.packets) for p in players]
                raise TimeoutError(f"Missing NB26_END: {st}")
            cpu1 = load.cpu_snapshot()
            if any("nephritis" in m.name.lower() for m in (work / "mods").glob("*.jar")):
                await command("nephritis network status")
                await asyncio.sleep(0.3)
        finally:
            for t in tasks:
                t.cancel()
            await asyncio.gather(*tasks, return_exceptions=True)
            if proc.returncode is None:
                try:
                    await command("stop")
                    await asyncio.wait_for(proc.wait(), timeout=45)
                except Exception:
                    proc.kill()
                    await proc.wait()
            (work / "server.properties").write_text(safe_props(), encoding="ascii")

    txt = log_path.read_text(errors="replace")
    assert "Mixin apply failed" not in txt and "Exception in server tick loop" not in txt, txt[-1500:]
    start_ms = min(p.start for p in players)
    end_ms = max(p.end for p in players)
    tick_stats = parse_ticks(work / "ticks.csv", start_ms, end_ms)
    (work / "ticks.csv").rename(work / f"{label}-ticks.csv")
    deltas = [p.after - p.before for p in players]
    tot = sum(deltas, collections.Counter())
    per_client = [{"ps": p.particle_status, **dict(d)} for p, d in zip(players, deltas)]
    wall = max(0.001, cpu1[0] - cpu0[0])
    client_cores = (cpu1[1] - cpu0[1]) / wall
    host_cores = (cpu1[2] - cpu0[2]) / wall if cpu0[2] is not None else 0.0
    other_cores = host_cores - tick_stats["cpu_cores"] - client_cores
    net_line = next((l.strip() for l in reversed(txt.splitlines()) if "Nephritis Network:" in l), "")
    return {
        "label": label,
        "scenario": scenario,
        "clients": len(players),
        **tick_stats,
        "client_cores": round(client_cores, 3),
        "other_cores": round(other_cores, 3),
        "wire": tot["wire"],
        "packets": tot["packets"],
        "chunks": tot["chunks"],
        "particles": tot["particles"],
        "block_updates": tot["block_updates"],
        "section_updates": tot["section_updates"],
        "mob_moves": tot["mob_moves"],
        "mob_velocities": tot["mob_velocities"],
        "compressed_frames": tot["compressed_frames"],
        "per_client": per_client,
        "network_status": net_line,
    }


def run_features(only=None):
    neph = next((REPO / "build/releases").glob("*+mc26.1.2-universal.jar"))
    out = LAB / "ticks/v3-features"
    out.mkdir(parents=True, exist_ok=True)
    res_file = BENCH / "ticks/v3-features.json"
    results = json.loads(res_file.read_text(encoding="utf-8")) if (only and res_file.is_file()) else {}
    cases = [
        ("particles_filter", "off", [0, 0, 1, 1, 2, 2], 15, ["-Dnephritis.network.particleFilter=false"], 0),
        ("particles_filter", "on", [0, 0, 1, 1, 2, 2], 15, ["-Dnephritis.network.particleFilter=true"], 0),
        ("particles_filter", "zstd", [0, 0, 0, 0, 0, 0], 15, ["-Dnephritis.network.codec=zstd"], 1),
        ("block_coalesce", "off", [0, 0], 15, ["-Dnephritis.network.coalesceBlockUpdates=false"], 0),
        ("block_coalesce", "on", [0, 0], 15, ["-Dnephritis.network.coalesceBlockUpdates=true"], 0),
        ("mob_pen", "off", [0, 0], 20, ["-Dnephritis.network.thinMobVelocity=false", "-Dnephritis.network.pacePushedMobs=false"], 0),
        ("mob_pen", "on", [0, 0], 20, ["-Dnephritis.network.thinMobVelocity=true", "-Dnephritis.network.pacePushedMobs=true"], 0),
        ("phase_flush", "off", [0, 0, 0, 0], 15, ["-Dnephritis.network.phaseFlush=false"], 0),
        ("phase_flush", "on", [0, 0, 0, 0], 15, ["-Dnephritis.network.phaseFlush=true"], 0),
    ]
    if only:
        cases = [c for c in cases if c[0] == only]
    for scenario, variant, specs, secs, flags, codec in cases:
        w = out / f"{scenario}_{variant}"
        prepare_26(w, [neph])
        print(f"Feature test: {scenario} [{variant}]...", flush=True)
        r = asyncio.run(run_scenario(w, "r1", scenario, specs, secs, flags, codec=codec))
        results.setdefault(scenario, {})[variant] = r
        print(f"  {scenario}/{variant}: mspt={r['mspt']} flushes={r['flush_calls']} wire={r['wire']} pkts={r['packets']} "
              f"particles={r['particles']} chunks={r['chunks']} secBlk={r['section_updates']} "
              f"mobMove={r['mob_moves']} mobVel={r['mob_velocities']} compFrames={r['compressed_frames']}", flush=True)
        if r["network_status"]:
            print(f"    {r['network_status']}", flush=True)
    (out / "results.json").write_text(json.dumps(results, indent=2) + "\n", encoding="utf-8")
    (BENCH / "ticks/v3-features.json").write_text(json.dumps(results, indent=2) + "\n", encoding="utf-8")
    print("Saved feature stress results to bench/network/ticks/v3-features.json")


def run_head2head(rounds):
    neph = next((REPO / "build/releases").glob("*+mc26.1.2-universal.jar"))
    pulse = LAB / "mods/pulsenet-1.1.0+26.1-BETA.jar"
    assert pulse.is_file(), f"Missing {pulse}"
    out = LAB / "ticks/v3-pulsenet-26"
    if out.exists():
        shutil.rmtree(out)
    out.mkdir(parents=True)
    profiles = {
        "vanilla": ([], [], 0),
        "pulsenet": ([pulse], [], 0),
        "nephritis": ([neph], [], 0),
        "nephritis_zstd": ([neph], ["-Dnephritis.network.codec=zstd", "-Dnephritis.network.chunkCache=true"], 1),
    }
    order = paired.schedule(list(profiles.keys()), rounds, 261277)
    for name, (mods, _, _) in profiles.items():
        prepare_26(out / name, mods)
    rows = []
    for block, seq in enumerate(order, 1):
        for pos, name in enumerate(seq, 1):
            _, flags, codec = profiles[name]
            label = f"b{block}"
            print(f"Head2Head block {block}/{rounds} pos {pos}: {name}...", flush=True)
            r = asyncio.run(run_scenario(out / name, label, "head2head", [0] * 8, 30, flags, codec=codec))
            r.update(profile=name, block=block, position=pos)
            rows.append(r)
            print(f"  {name} b{block}: mspt={r['mspt']} p95={r['p95']} cpu={r['cpu_cores']} "
                  f"alloc={r['alloc_MB_s']} wire={r['wire']/1e6:.2f}MB flushes={r['flush_calls']} "
                  f"particles={r['particles']} chunks={r['chunks']} bg={r['other_cores']}", flush=True)
    summary = {
        "mc": "26.1.2",
        "protocol": PROTO,
        "rounds": rounds,
        "seed": 261277,
        "order": order,
        "pulsenet_jar": pulse.name,
        "nephritis_jar": neph.name,
        "nephritis_sha256": hashlib.sha256(neph.read_bytes()).hexdigest(),
        "pulsenet_sha256": hashlib.sha256(pulse.read_bytes()).hexdigest(),
        "rows": rows,
    }
    (out / "results.json").write_text(json.dumps(summary, indent=2) + "\n", encoding="utf-8")
    (BENCH / "ticks/pulsenet-26.json").write_text(json.dumps(summary, indent=2) + "\n", encoding="utf-8")
    print("\n=== HEAD-TO-HEAD SUMMARY (Fabric 26.1.2, medians across", rounds, "blocks) ===")
    print("| Profile | MSPT ms | p95 ms | CPU cores | Alloc MB/s | Wire MB | Flushes | Particles | Chunks |")
    print("|---|---:|---:|---:|---:|---:|---:|---:|---:|")
    for name in ("vanilla", "pulsenet", "nephritis", "nephritis_zstd"):
        sub = [r for r in rows if r["profile"] == name]
        print(f"| {name} | {statistics.median(r['mspt'] for r in sub):.3f} | "
              f"{statistics.median(r['p95'] for r in sub):.3f} | "
              f"{statistics.median(r['cpu_cores'] for r in sub):.3f} | "
              f"{statistics.median(r['alloc_MB_s'] for r in sub):.2f} | "
              f"{statistics.median(r['wire'] for r in sub)/1e6:.2f} | "
              f"{statistics.median(r['flush_calls'] for r in sub):.0f} | "
              f"{statistics.median(r['particles'] for r in sub):.0f} | "
              f"{statistics.median(r['chunks'] for r in sub):.0f} |")


def run_tracking_bench(rounds):
    neph = next((REPO / "build/releases").glob("*+mc26.1.2-universal.jar"))
    out = LAB / "ticks/v4-tracking-26"
    if out.exists():
        shutil.rmtree(out)
    out.mkdir(parents=True)
    profiles = {
        "bitset_off": ([neph], ["-Dnephritis.network.bitsetTracking=false"], 0),
        "bitset_on": ([neph], ["-Dnephritis.network.bitsetTracking=true"], 0),
    }
    order = paired.schedule(list(profiles.keys()), rounds, 261299)
    for name, (mods, _, _) in profiles.items():
        prepare_26(out / name, mods)
    rows = []
    for block, seq in enumerate(order, 1):
        for pos, name in enumerate(seq, 1):
            _, flags, codec = profiles[name]
            label = f"b{block}"
            print(f"Tracking block {block}/{rounds} pos {pos}: {name}...", flush=True)
            r = asyncio.run(run_scenario(out / name, label, "tracking_heavy", [0] * 24, 20, flags, codec=codec))
            r.update(profile=name, block=block, position=pos)
            rows.append(r)
            print(f"  {name} b{block}: mspt={r['mspt']} p95={r['p95']} cpu={r['cpu_cores']} "
                  f"alloc={r['alloc_MB_s']} wire={r['wire']/1e6:.2f}MB flushes={r['flush_calls']} bg={r['other_cores']}", flush=True)
            if r["network_status"]:
                print(f"    {r['network_status']}", flush=True)
    summary = {
        "mc": "26.1.2",
        "protocol": PROTO,
        "scenario": "tracking_heavy (24 moving players, 900 tracked armor stands, 20s)",
        "rounds": rounds,
        "seed": 261299,
        "order": order,
        "nephritis_jar": neph.name,
        "nephritis_sha256": hashlib.sha256(neph.read_bytes()).hexdigest(),
        "rows": rows,
    }
    (out / "results.json").write_text(json.dumps(summary, indent=2) + "\n", encoding="utf-8")
    (BENCH / "ticks/bitset-26.json").write_text(json.dumps(summary, indent=2) + "\n", encoding="utf-8")
    print("\n=== BITSET TRACKING SUMMARY (Fabric 26.1.2, 24 moving players + 900 entities, medians across", rounds, "blocks) ===")
    for name in ("bitset_off", "bitset_on"):
        sub = [r for r in rows if r["profile"] == name]
        print(f"  {name:10s}: mspt={statistics.median(r['mspt'] for r in sub):.3f}ms "
              f"p95={statistics.median(r['p95'] for r in sub):.3f}ms "
              f"cpu={statistics.median(r['cpu_cores'] for r in sub):.3f} "
              f"alloc={statistics.median(r['alloc_MB_s'] for r in sub):.2f}MB/s "
              f"flushes={statistics.median(r['flush_calls'] for r in sub):.0f}")


if __name__ == "__main__":
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument("--mode", choices=("features", "head2head", "tracking", "both"), default="both")
    p.add_argument("--rounds", type=int, default=4)
    p.add_argument("--only", default=None)
    args = p.parse_args()
    if args.mode in ("features", "both"):
        run_features(args.only)
    if args.mode in ("head2head", "both"):
        run_head2head(args.rounds)
    if args.mode == "tracking":
        run_tracking_bench(args.rounds)
