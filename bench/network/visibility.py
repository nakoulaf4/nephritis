"""Minecraft 1.21.1 PLAY regression for exact range, passengers and stationary watchers."""
import asyncio
import json
from pathlib import Path
import re
import sys
from unittest.mock import patch

import load

# The arrow's normal tracking range is 4 chunks. An item display has a 10-chunk range.
ARROW = "@e[type=minecraft:arrow,tag=nb_arrow,limit=1]"
RIDER = "@e[type=minecraft:item_display,tag=nb_rider,limit=1]"
OBSERVERS = "@a[tag=!traveller]"
STEPS = [
    ("outside", [
        'summon minecraft:arrow 68.0 220 0.0 {NoGravity:1b,Invulnerable:1b,Tags:["nb_arrow"]}',
        'summon minecraft:item_display 70.0 220 0.0 {NoGravity:1b,Invulnerable:1b,Tags:["nb_rider"]}',
    ]),
    ("mount", [f"ride {RIDER} mount {ARROW}"]),
    ("dismount", [f"ride {RIDER} dismount"]),
    ("positive-edge", [f"tp {ARROW} 64.0 220 0.0"]),
    ("positive-far", [f"tp {ARROW} 64.01 220 0.0"]),
    ("positive-near", [f"tp {ARROW} 63.99 220 0.0"]),
    ("negative-edge", [f"tp {ARROW} -64.0 220 0.0"]),
    ("negative-far", [f"tp {ARROW} -64.01 220 0.0"]),
    ("negative-near", [f"tp {ARROW} -63.99 220 0.0"]),
    ("corner", [f"tp {ARROW} 50.0 220 50.0"]),
    ("inside", [f"tp {ARROW} 40.0 220 40.0"]),
    ("removed", [f"kill {ARROW}", f"kill {RIDER}"]),
]
base_workload = load.workload


def workload(world, clients, seconds, terrain, stands=128):
    if not terrain:
        raise ValueError("Requires the normal pre-generated terrain")
    base_workload(world, clients, seconds, terrain, stands)
    folder = world / "datapacks/nephritis_bench/data/netbench/function"
    with (folder / "begin.mcfunction").open("a", encoding="ascii") as out:
        for k, (_, commands) in enumerate(STEPS):
            # A vertical section transition triggers the real player tracking pass.
            # The horizontal position, distance and observed terrain stay unchanged.
            y = 191 if k % 2 == 0 else 192
            # Integral x and z literals would add half a block in a teleport command.
            content = [*commands, f"tp {OBSERVERS} 0.0 {y} 0.0"]
            (folder / f"view{k}.mcfunction").write_text("\n".join(content) + "\n", encoding="ascii")
            (folder / f"read{k}.mcfunction").write_text(
                f'tellraw {OBSERVERS} {{"text":"NB_VIEW_{k:02d}"}}\n', encoding="ascii")
            print(f"schedule function netbench:view{k} {10 + k * 45}t", file=out)
            print(f"schedule function netbench:read{k} {40 + k * 45}t", file=out)


class Observer(load.Player):
    instances = []

    def __init__(self, number, codec):
        super().__init__(number, codec)
        self.ids = {}
        self.visible = set()
        self.events = []
        self.states = {}
        if number >= 2:
            self.instances.append(self)

    def handle(self, data):
        super().handle(data)
        if not self.start or self.end:
            return
        kind, offset = load.parse(data)
        if kind == 0x01:  # Add Entity
            entity, pos = load.parse(data, offset)
            entity_type, _ = load.parse(data, pos + 16)
            name = {4: "arrow", 59: "display"}.get(entity_type)
            if name:
                if entity in self.visible:
                    raise ValueError(f"Duplicate spawn for {name}")
                self.ids[entity] = name
                self.visible.add(entity)
                self.events.append("+" + name)
        elif kind == 0x42:  # Remove Entities
            count, pos = load.parse(data, offset)
            for _ in range(count):
                entity, pos = load.parse(data, pos)
                if entity in self.ids:
                    self.visible.remove(entity)
                    self.events.append("-" + self.ids[entity])
        elif kind == 0x5F:  # Set Passengers
            entity, pos = load.parse(data, offset)
            count, pos = load.parse(data, pos)
            if self.ids.get(entity) == "arrow":
                self.events.append("passengers=" + str(count))
        elif kind == 0x6C:
            stage = re.search(rb"NB_VIEW_([0-9]{2})", data)
            if stage:
                name = STEPS[int(stage[1])][0]
                if self.position[0] != 0.0 or self.position[2] != 0.0:
                    raise ValueError(f"Unexpected observer coordinates at {name}")
                if name in self.states:
                    raise ValueError("Duplicate checkpoint")
                self.states[name] = sorted(self.ids[i] for i in self.visible)


async def main():
    label, codec, *cmd = sys.argv[1:]
    with patch.object(load, "Player", Observer), patch.object(load, "workload", workload):
        await load.run(cmd, label, 4, 30, int(codec))
    traces = [{"states": p.states, "events": p.events} for p in Observer.instances]
    if len(traces) != 2:
        raise ValueError("Missing observers")
    Path(label + "-view.json").write_text(json.dumps(traces, indent=2) + "\n", encoding="utf-8")
    if traces[0] != traces[1]:
        raise ValueError("The two observers received different tracking transitions")
    expected_arrow = {"mount", "positive-edge", "positive-near", "negative-edge", "negative-near", "inside"}
    for trace in traces:
        states = trace["states"]
        if list(states) != [label for label, _ in STEPS] or states["removed"]:
            raise ValueError("Incomplete visibility test")
        if not {"passengers=1", "passengers=0"}.issubset(trace["events"]):
            raise ValueError("Incomplete passenger transitions")
        for checkpoint, entities in states.items():
            if ("arrow" in entities) != (checkpoint in expected_arrow) or ("display" in entities) != (checkpoint != "removed"):
                raise ValueError(f"Unexpected visibility at {checkpoint}")


if __name__ == "__main__":
    asyncio.run(main())
