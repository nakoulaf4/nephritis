"""Pre-generate ordinary terrain once on an isolated vanilla 1.21.1 server."""
import json
from pathlib import Path
import subprocess
import sys
import time

from settings import properties


def prepare(command):
    if Path("server.properties").read_text().strip() != properties("base").strip():
        raise ValueError("Use the settings.py base output in a disposable vanilla server directory")
    world = Path("bench-base")
    if world.exists():
        raise FileExistsError(world)
    pack = world / "datapacks/nephritis_bench"
    root = pack / "data" / "netbench" / "function"
    root.mkdir(parents=True)
    (pack / "pack.mcmeta").write_text(json.dumps({"pack": {"pack_format": 48, "description": "Local network load"}}))
    ready = [f"execute unless loaded {x * 16} 100 {z * 16} run return 0"
             for x in range(-9, 36) for z in range(-9, 10)]
    (root / "ready.mcfunction").write_text("\n".join(ready + ["say NB_TERRAIN_READY"]) + "\n")
    (root / "settled.mcfunction").write_text("say NB_TERRAIN_SETTLED\n")
    log = Path("prepare.log")
    with log.open("wb") as out:
        server = subprocess.Popen(command, stdin=subprocess.PIPE, stdout=out, stderr=subprocess.STDOUT)

        def send(line):
            server.stdin.write((line + "\n").encode())
            server.stdin.flush()

        def wait_for(marker, poll_command=None):
            for _ in range(180):
                if server.poll() is not None:
                    raise RuntimeError("Server exited, see prepare.log")
                if marker in log.read_text(errors="replace"):
                    return
                if poll_command:
                    send(poll_command)
                time.sleep(1)
            raise TimeoutError(marker)

        try:
            wait_for("Done (")
            for line in ("gamerule doMobSpawning false", "gamerule doDaylightCycle false", "time set noon",
                         "gamerule doWeatherCycle false", "weather clear", "gamerule randomTickSpeed 0",
                         "gamerule spawnRadius 0", "setworldspawn 0 192 0"):
                send(line)
            # Five strips of 9 x 19 chunks cover all three observation points and their view radii.
            for x in range(-9, 36, 9):
                send(f"forceload add {x*16} -144 {(x+8)*16} 144")
            wait_for("NB_TERRAIN_READY", "function netbench:ready")
            # Let scheduled fluid and lighting updates settle while the entire
            # fixture is loaded, before any measured server is launched.
            send("schedule function netbench:settled 2405t")
            send("tick sprint 2400t")
            wait_for("NB_TERRAIN_SETTLED")
            send("forceload remove all")
            send("save-all flush")
            wait_for("Saved the game")
        finally:
            if server.poll() is None:
                send("stop")
                try:
                    server.wait(90)
                except subprocess.TimeoutExpired:
                    server.terminate()
                    server.wait()
        if server.returncode:
            raise RuntimeError(f"Server exit {server.returncode}")
    print("Prepared 855 chunks in", world.resolve())


if __name__ == "__main__":
    prepare(sys.argv[1:])
