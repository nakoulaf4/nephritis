"""Local-only Minecraft 1.21.1 offline benchmark. Needs Python 3.14+ for Zstd."""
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

from settings import properties

PORT = 32658
HOST = "127.0.0.1"


def varint(n):
    out = bytearray()
    while n >= 128:
        out.append(128 | (n & 127))
        n >>= 7
    out.append(n)
    return bytes(out)


def string(s):
    data = s.encode()
    return varint(len(data)) + data


def parse(data, pos=0):
    n = 0
    for shift in range(0, 35, 7):
        b = data[pos]
        pos += 1
        n |= (b & 127) << shift
        if b < 128:
            return n, pos
    raise ValueError("invalid VarInt")


def lz4_block(data, size):
    """Independent block reader for the local client, with no frame wrapper."""
    pos = 0
    output = bytearray()

    def length(n):
        nonlocal pos
        if n == 15:
            while True:
                b = data[pos]
                pos += 1
                n += b
                if b != 255:
                    break
        return n

    while pos < len(data):
        token = data[pos]
        pos += 1
        n = length(token >> 4)
        assert pos + n <= len(data) and len(output) + n <= size
        output.extend(data[pos:pos + n])
        pos += n
        if pos == len(data):
            break
        offset, = struct.unpack_from("<H", data, pos)
        pos += 2
        n = 4 + length(token & 15)
        assert 0 < offset <= len(output) and len(output) + n <= size
        start = len(output) - offset
        pattern = output[start:start + min(offset, n)]
        output.extend((pattern * ((n + offset - 1) // offset))[:n])
    assert len(output) == size
    return bytes(output)


def unpack_columns(src, count):
    """Independent reversal of the short entity layout, including the delta column."""
    lengths = src[:count]
    assert 16 <= count <= 128 and len(lengths) == count
    assert min(lengths) >= 2 and max(lengths) <= 31 and sum(lengths) + count == len(src)
    rows = [bytearray([n]) for n in lengths]
    offset = count
    for col in range(1, max(lengths) + 1):
        previous = 0
        for row in rows:
            if row[0] < col:
                continue
            value = src[offset]
            offset += 1
            if col == 2:
                value = (previous + value) & 255
                previous = value
            row.append(value)
    assert offset == len(src)
    return b"".join(rows)


class Player:
    def __init__(self, number, codec):
        self.name = f"NetTest{number}"
        self.codec = codec
        self.ready = asyncio.Event()
        self.compressed = False
        self.phase = "login"
        self.wire = self.chunks = self.movement = self.frames = self.packets = 0
        self.compressed_frames = self.packet_bytes = self.head = self.metadata = self.columns = 0
        self.start = self.end = self.before = self.after = None
        self.stands = set()
        self.stand_updates = 0
        self.anchor = None
        self.pose_times = []
        self.ordered = hashlib.sha256()
        self.audit = hashlib.sha256() if "NEPH_BENCH_VERIFY" in os.environ else None
        self.poses = {}
        self.terrain = []
        self.samples = []
        self.chunk_samples = []
        self.chunk_copies = [] if number == 0 and "NEPH_BENCH_CHUNK_DUMP" in os.environ else None
        self.record = "NEPH_BENCH_RECORD" in os.environ
        self.trace_channels = number == 0 and "NEPH_BENCH_CHANNELS" in os.environ
        self.announced = False
        self.position = (0., 0., 0.)

    def send(self, packet, data=b""):
        payload = varint(packet) + data
        if self.compressed:
            payload = b"\x00" + payload  # All messages here are below the 256 byte threshold.
        self.writer.write(varint(len(payload)) + payload)

    async def run(self):
        reader, self.writer = await asyncio.open_connection(HOST, PORT)
        self.send(0, varint(767) + string(HOST) + struct.pack(">H", PORT) + b"\x02")
        self.send(0, string(self.name) + hashlib.md5(("OfflinePlayer:" + self.name).encode()).digest())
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
                    assert 0 < size <= 524288 and 1 <= data[9] <= 128
                    if self.codec == 1:
                        from compression import zstd
                        decoded = zstd.decompress(data[15:])
                    else:
                        decoded = lz4_block(data[15:], size)
                    assert len(decoded) == size
                    if data[14] == 1:
                        decoded = unpack_columns(decoded, data[9])
                        self.columns += 1
                    if self.record and self.start and data[9] >= 16 and size <= 4096 and len(self.samples) < 256:
                        self.samples.append(decoded)
                    if self.record and self.start and size >= 8192 and len(self.chunk_samples) < 64:
                        self.chunk_samples.append(decoded)
                    pos = 0
                    for _ in range(data[9]):
                        size, pos = parse(decoded, pos)
                        self.handle(decoded[pos:pos + size])
                        pos += size
                    assert pos == len(decoded)
                    self.frames += 1
                    self.compressed_frames += 1
                    continue
                length, pos = parse(data)
                data = zlib.decompress(data[pos:]) if length else data[pos:]
                assert not length or length == len(data)
            self.handle(data)

    def handle(self, data):
        kind, start = parse(data)
        body = data[start:]
        if self.trace_channels and (self.phase, kind) in (("config", 1), ("play", 0x19)):
            n, pos = parse(body)
            channel = body[pos:pos+n].decode()
            advertised = b"nephritis:frames_v1" in body[pos+n:]
            print("server channel", self.phase, channel, "offers Nephritis", advertised, flush=True)
        if self.phase == "login":
            if kind == 0:
                raise RuntimeError(body[:240])
            if kind == 3:
                assert parse(body)[0] == 256
                self.compressed = True
            elif kind == 4:
                self.send(2, varint(parse(body)[0]) + b"\x00")
            elif kind == 2:
                self.phase = "config"
                self.send(3)
                self.send(0, string("en_us") + bytes([6, 0, 1, 127, 1, 0, 1]))
            return
        if self.phase == "config":
            if kind == 1 and self.codec == -1:
                length, p = parse(body)
                name = body[p:p+length].decode()
                if name == "neoforge:register":
                    # NeoForge 21.1.268, NEB 0.3.18. One CONFIGURATION table.
                    channels = (bytes([1, 4, 3])
                                + string("nebw:fence") + string("0.3.18") + bytes([0, 0])
                                + string("neoforge:extensible_enum_data") + string("1") + bytes([1, 1, 1])
                                + string("neoforge:extensible_enum_ack") + string("1") + bytes([1, 0, 1]))
                    self.send(2, string(name) + channels)
                elif name == "neoforge:extensible_enum_data":
                    self.send(2, string("neoforge:extensible_enum_ack"))
                elif name == "neoforge:modded_network_setup_failed":
                    raise RuntimeError(body[:300])
            if kind == 2:
                raise RuntimeError(body[:240])
            if kind == 14:
                self.send(7, b"\x00")
            elif kind == 3:
                self.send(3)
                self.phase = "play"
            elif kind in (4, 5):
                self.send(kind, body)
            return
        if self.codec == -1 and kind == 0x7D:
            from compression import zstd
            length, p = parse(body)
            # NEB 0.3.18 configures a magicless Zstd frame.
            data = zstd.decompress(bytes.fromhex("28b52ffd") + body[p:]) if length else body[p:]
            assert not length or length == len(data)
            pos = 0
            while pos < len(data):
                n, pos = parse(data, pos)
                self.handle(data[pos:pos+n])
                pos += n
            assert pos == len(data)
            self.frames += 1
            self.compressed_frames += int(length > 0)
            return
        self.packets += 1
        self.packet_bytes += len(data)
        if self.audit is not None and self.start and not self.end:
            self.audit.update(len(data).to_bytes(4, "big"))
            self.audit.update(data)
        if kind == 0x1D:
            raise RuntimeError(body[:240])
        if kind == 0x2B and self.codec > 0:
            self.send(0x12, string("nephritis:frames_v1") + bytes([self.codec]))
            self.announced = True
        if kind == 0x01:
            entity_id, p = parse(body)
            if parse(body, p + 16)[0] == 3:  # 1.21.1 armor stand
                self.stands.add(entity_id)
        elif kind == 0x26:
            self.send(0x18, body)
        elif kind == 0x35:
            self.send(0x27, body)
        elif kind == 0x40:
            x, y, z, yaw, pitch, flags = struct.unpack_from(">dddffB", body)
            self.position = tuple(value + (self.position[i] if flags & (1 << i) else 0.)
                                  for i, value in enumerate((x, y, z)))
            # A same-tick loopback confirmation races the server's movement snapshot.
            loop = asyncio.get_running_loop()
            loop.call_later(0.125, self.send, 0x00, varint(parse(body, 33)[0]))
            loop.call_later(0.125, self.send, 0x1B, struct.pack(">dddff?", *self.position, yaw, pitch, False))
        elif kind == 0x0C:
            self.send(0x08, struct.pack(">f", 10.0))
        elif kind == 0x27:
            self.chunks += 1
            if self.start and not self.end:
                self.terrain.append(hashlib.sha256(data).digest())
                if self.chunk_copies is not None and len(self.chunk_copies) < 360:
                    self.chunk_copies.append(body)
            if self.chunks >= 49:
                self.ready.set()
        elif kind in (0x2E, 0x2F, 0x30, 0x70):
            self.movement += 1
            entity, offset = parse(body)
            if entity in self.stands:
                self.stand_updates += 1
                if entity == self.anchor:
                    self.pose_times.append(time.monotonic_ns())
                if entity in self.poses and not self.end:
                    # Count ordering separately from content. Entity IDs can
                    # differ between loaders even if each stand behaves identically.
                    self.ordered.update(len(data).to_bytes(2, "big") + data)
                    pose = data[:start] + body[offset:]
                    self.poses[entity].update(len(pose).to_bytes(2, "big") + pose)
        elif kind == 0x48:
            self.head += 1
        elif kind == 0x58:
            self.metadata += 1
        elif kind == 0x6C:
            if b"NB_SAMPLE_BEGIN" in body:
                self.start = time.time_ns() // 1000000
                self.before = self.totals()
                self.anchor = min(self.stands, default=None)
                self.poses = {entity: hashlib.sha256() for entity in self.stands}
            elif b"NB_SAMPLE_CLOSE" in body:
                self.end = time.time_ns() // 1000000
                self.after = self.totals()
                self.anchor = None

    def totals(self):
        return collections.Counter(wire=self.wire, chunks=self.chunks, movement=self.movement,
                                   frames=self.frames, packets=self.packets, packet_bytes=self.packet_bytes,
                                   stand_updates=self.stand_updates, columns=self.columns,
                                   compressed_frames=self.compressed_frames, head=self.head, metadata=self.metadata)


def cpu_snapshot():
    """Wall, client and busy system CPU seconds for a host-load cross-check."""
    if sys.platform == "win32":
        import ctypes
        idle, kernel, user = (ctypes.c_ulonglong() for _ in range(3))
        if not ctypes.windll.kernel32.GetSystemTimes(
                ctypes.byref(idle), ctypes.byref(kernel), ctypes.byref(user)):
            raise ctypes.WinError()
        # GetSystemTimes includes idle time in the kernel counter.
        busy = (kernel.value + user.value - idle.value) / 1e7
    elif sys.platform.startswith("linux"):
        fields = Path("/proc/stat").read_text().splitlines()[0].split()
        busy = sum(int(fields[i]) for i in (1, 2, 3, 6, 7, 8)) / os.sysconf("SC_CLK_TCK")
    else:
        busy = None
    return time.monotonic(), time.process_time(), busy


def affinity(pid, cores):
    """Pin only the two test processes if a CPU list is supplied."""
    if not cores:
        return
    cpus = {int(item) for item in cores.split(",")}
    if sys.platform == "win32":
        import ctypes
        from ctypes import wintypes
        kernel = ctypes.WinDLL("kernel32", use_last_error=True)
        kernel.OpenProcess.restype = wintypes.HANDLE
        kernel.SetProcessAffinityMask.argtypes = (wintypes.HANDLE, ctypes.c_size_t)
        kernel.CloseHandle.argtypes = (wintypes.HANDLE,)
        handle = kernel.OpenProcess(0x0200, False, pid)  # PROCESS_SET_INFORMATION
        if not handle:
            raise ctypes.WinError(ctypes.get_last_error())
        try:
            if not kernel.SetProcessAffinityMask(handle, sum(1 << i for i in cpus)):
                raise ctypes.WinError(ctypes.get_last_error())
        finally:
            kernel.CloseHandle(handle)
    else:
        os.sched_setaffinity(pid, cpus)


def workload(world, clients, seconds, terrain, stands=128):
    """Schedule the identical input using server ticks, independent of host scheduling."""
    if stands not in (128, 512):
        raise ValueError("Use 128 or 512 armor stands")
    pack = world / "datapacks/nephritis_bench"
    root = pack / "data" / "netbench" / "function"
    root.mkdir(parents=True)
    (pack / "pack.mcmeta").write_text(json.dumps({"pack": {"pack_format": 48, "description": "Local network load"}}))

    def function(name, lines):
        (root / (name + ".mcfunction")).write_text("\n".join(lines) + "\n")

    function("spin", ["execute as @e[type=minecraft:armor_stand] at @s run tp @s ~ ~ ~ ~12 ~",
                      "schedule function netbench:spin 2t"])
    y = 192 if terrain else -58
    function("out", [f"tp @a[tag=traveller] 416 {y} 0", "schedule function netbench:back 100t"])
    function("back", [f"tp @a[tag=traveller] 288 {y} 0", "schedule function netbench:out 100t"])
    function("begin", ['tellraw @a {"text":"NB_SAMPLE_BEGIN"}',
                       f"schedule function netbench:close {seconds * 20}t"])
    function("close", ['tellraw @a {"text":"NB_SAMPLE_CLOSE"}'])
    commands = ["gamemode spectator @a"]
    # Independent observer and chunk cohorts avoid variation from sight range
    # changes while a chunk is being generated or sent.
    commands.extend(f"tag NetTest{i} add traveller" for i in range(clients // 2))
    commands.append(f"tp @a[tag=!traveller] 0 {y} 0")
    commands.append(f"tp @a[tag=traveller] 288 {y} 0")
    # One stand per grid cell, all created on the same tick. Scale the number
    # of subjects without changing the update schedule or observer cohort.
    commands.extend(f"summon minecraft:armor_stand {x * 2} {y-2} {z * 2} {{NoGravity:1b}}"
                    for x in range(-(stands // 32), stands // 32) for z in range(-8, 8))
    # Offset the measured interval from teleport boundaries by 20 ticks.
    function("start", commands + ["schedule function netbench:spin 2t",
                                  "schedule function netbench:out 20t",
                                  "schedule function netbench:begin 400t"])


async def run(args, label, clients=6, seconds=60, codec=0):
    config = Path("server.properties").read_text().strip()
    terrain = os.environ.get("NEPH_BENCH_TERRAIN")
    if not re.fullmatch("[a-zA-Z0-9_-]+", label) or not 2 <= clients <= 16 or seconds < 5:
        raise ValueError("Use a new simple run identifier, 2–16 clients and a duration of at least 5 seconds")
    world = Path(f"bench-{label}")
    if world.exists() or Path(label + ".log").exists():
        raise ValueError("Choose an unused label and a fresh world")
    if config != properties(label, flat=not terrain).strip():
        raise ValueError("Generate local settings with settings.py and use the same run label")
    stands = int(os.environ.get("NEPH_BENCH_STANDS", "128"))
    workload(world, clients, seconds, bool(terrain), stands)
    if terrain:
        base = Path(terrain)
        shutil.copyfile(base / "level.dat", world / "level.dat")
        shutil.copytree(base / "region", world / "region")
    affinity(os.getpid(), os.environ.get("NEPH_BENCH_CLIENT_CPUS"))
    log = Path(label + ".log")
    with log.open("wb") as stream:
        server = await asyncio.create_subprocess_exec(
            *args, stdin=asyncio.subprocess.PIPE, stdout=stream, stderr=asyncio.subprocess.STDOUT)

        async def command(line):
            server.stdin.write((line + "\n").encode())
            await server.stdin.drain()

        tasks = []
        players = [Player(i, codec) for i in range(clients)]
        try:
            affinity(server.pid, os.environ.get("NEPH_BENCH_SERVER_CPUS"))
            for _ in range(360):
                if server.returncode is not None:
                    raise RuntimeError(f"server failed, see {log}")
                if "Done (" in log.read_text(errors="replace"):
                    break
                await asyncio.sleep(0.5)
            else:
                raise TimeoutError("server startup")
            for line in ["gamerule doMobSpawning false", "gamerule doDaylightCycle false",
                         "gamerule doWeatherCycle false", "gamerule doTraderSpawning false",
                         "gamerule sendCommandFeedback false", "gamerule randomTickSpeed 0",
                         "gamerule spawnRadius 0", "setworldspawn 0 192 0" if terrain else "setworldspawn 0 -60 0",
                         "time set noon", "weather clear"]:
                await command(line)
            for p in players:
                tasks.append(asyncio.create_task(p.run()))
                await asyncio.sleep(0.25)
            for _ in range(600):
                for task in tasks:
                    if task.done():
                        task.result()
                if all(p.ready.is_set() for p in players):
                    break
                await asyncio.sleep(0.1)
            else:
                raise TimeoutError(str([p.totals() for p in players]))
            await command("schedule function netbench:start 5t")
            print(label, "ready", len(players), flush=True)
            clock = asyncio.get_running_loop()
            deadline = clock.time()
            cpu_start = None
            for i in range(20 * (50 + seconds * 2)):
                if cpu_start is None and all(p.start is not None for p in players):
                    cpu_start = cpu_snapshot()
                if all(p.end is not None for p in players):
                    break
                for k, p in enumerate(players):
                    if tasks[k].done():
                        tasks[k].result()
                    p.send(0x1C, struct.pack(">ff?", (i + k) % 360, 0.0, False))
                deadline += 0.05
                await asyncio.sleep(max(0, deadline - clock.time()))
            else:
                raise TimeoutError("Missing sample markers")
            cpu_end = cpu_snapshot()
            start = min(p.start for p in players)
            end = min(p.end for p in players)
            deltas = [p.after - p.before for p in players]
            totals = sum(deltas, collections.Counter())
            if (any(not d["chunks"] for d in deltas[:clients // 2])
                    or any(not d["stand_updates"] for d in deltas[clients // 2:])
                    or (codec and not totals["compressed_frames"])):
                raise RuntimeError(f"Missing chunks, movement or negotiated frames: {deltas}")
            await asyncio.sleep(0.25)
        finally:
            for task in tasks:
                task.cancel()
            if tasks:
                await asyncio.gather(*tasks, return_exceptions=True)
            for p in players:
                if hasattr(p, "writer"):
                    p.writer.close()
            if server.returncode is None:
                try:
                    await command("stop")
                    await asyncio.wait_for(server.wait(), 90)
                except (BrokenPipeError, TimeoutError, ConnectionResetError):
                    if server.returncode is None:
                        server.terminate()
                        await server.wait()
    if server.returncode or "moved too quickly" in log.read_text(errors="replace"):
        raise RuntimeError(f"Server exit {server.returncode} or movement rejection, see {log}")
    with Path("ticks.csv").open() as f:
        rows = [list(map(int, row.values())) for row in csv.DictReader(f)]
    first = min(range(len(rows)), key=lambda i: abs(rows[i][0] - start))
    rows = rows[first - 1:first + seconds * 20]
    if len(rows) != seconds * 20 + 1 or abs(rows[-1][0] - end) > 150:
        raise RuntimeError("Tick window did not match client timestamps")
    times = sorted(row[1] / 1e6 for row in rows[1:])
    duration = (rows[-1][0] - rows[0][0]) / 1000
    observers = players[clients // 2:]
    gaps = sorted((b - a) / 1e6 for p in observers for a, b in zip(p.pose_times, p.pose_times[1:]))
    if not gaps:
        raise RuntimeError("No tracked entity arrival times")
    # For the 60 second fixture these are 12 trips and 400 pose updates per stand.
    complete = ((seconds % 5 != 0 or all(d['chunks'] == seconds // 5 * 120
                                         for d in deltas[:clients // 2]))
                and (seconds % 3 != 0 or all(d['stand_updates'] == stands * (seconds * 20 // 3)
                                            for d in deltas[clients // 2:]))
                and all(len(p.pose_times) == d['stand_updates'] // stands
                        for p, d in zip(observers, deltas[clients // 2:])))
    result = dict(label=label, clients=clients, stands=stands, ticks=len(times), first_tick=first, seconds=(end - start) / 1000,
                  mspt=statistics.mean(times), p95=times[math.ceil(.95 * len(times)) - 1],
                  complete=complete, pose_gap_ms=statistics.mean(gaps),
                  pose_gap_p95_ms=gaps[math.ceil(.95 * len(gaps)) - 1],
                  cpu_cores=(rows[-1][2] - rows[0][2]) / duration / 1e9,
                  alloc_MB_s=(rows[-1][3] - rows[0][3]) / duration / 1e6,
                  flush_calls=rows[-1][4] - rows[0][4], **totals)
    if result["flush_calls"] <= 0:
        raise RuntimeError("Flush counter unavailable")
    elapsed = cpu_end[0] - cpu_start[0]
    result["client_cores"] = (cpu_end[1] - cpu_start[1]) / elapsed
    if cpu_start[2] is not None:
        result["host_cores"] = (cpu_end[2] - cpu_start[2]) / elapsed
        result["other_cores"] = result["host_cores"] - result["cpu_cores"] - result["client_cores"]
    # Each observer contributes a complete ordered stream. For terrain,
    # independent loading can change the arrival order of chunks on a new JVM.
    def signature(digests):
        return hashlib.sha256(b"".join(digests)).hexdigest()

    result["ordered_sha256"] = signature(p.ordered.digest() for p in observers)
    result["poses_sha256"] = signature(signature(sorted(h.digest() for h in p.poses.values())).encode()
                                       for p in observers)
    result["terrain_sha256"] = signature(signature(sorted(p.terrain)).encode() for p in players[:clients // 2])
    if players[0].audit is not None:
        server_hashes = re.findall(r"NetBenchOrder (\d+) ([a-f0-9]{64})", log.read_text(errors="replace"))
        client_hashes = [(str(d["packets"]), p.audit.hexdigest()) for p, d in zip(players, deltas)]
        if sorted(client_hashes) != sorted(server_hashes):
            raise RuntimeError(f"Packet content or order diverged: {server_hashes=} {client_hashes=}")
        result["verified_streams"] = len(client_hashes)
        result["streams_sha256"] = signature(digest.encode() for _, digest in sorted(client_hashes))
    Path(label + ".json").write_text(json.dumps(result, indent=2))
    if players[0].chunk_copies is not None:
        with Path(f"{label}-terrain.bin").open("xb") as stream:
            for body in players[0].chunk_copies:
                stream.write(len(body).to_bytes(4, "big") + body)
    if players[-1].record:
        for kind, frames in (("entities", players[-1].samples), ("chunks", players[0].chunk_samples)):
            with Path(f"{label}-{kind}.bin").open("xb") as stream:
                for row in frames:
                    stream.write(len(row).to_bytes(4, "big") + row)
        signatures = collections.Counter(zlib.crc32(row) for player in players for row in player.chunk_samples)
        print("Chunk batches recorded", signatures.total(), "distinct CRCs", len(signatures))
    Path("ticks.csv").replace(label + "-ticks.csv")
    print(result, flush=True)
    if not complete:
        raise RuntimeError("Mismatched chunk or pose counts, see saved diagnostics")


if __name__ == "__main__":
    label, clients, seconds, codec, *cmd = sys.argv[1:]
    asyncio.run(run(cmd, label, int(clients), int(seconds), int(codec)))
