"""Print a server.properties file for an empty, isolated 1.21.1 test installation."""
import argparse
import re


def properties(label, flat=False):
    if not re.fullmatch("[a-zA-Z0-9_-]+", label):
        raise ValueError("Bad world identifier")
    generator = ('level-type=minecraft:flat\ngenerator-settings={"layers":['
                 '{"block":"minecraft:bedrock","height":1},{"block":"minecraft:dirt","height":2},'
                 '{"block":"minecraft:grass_block","height":1}],"biome":"minecraft:plains"}'
                 if flat else "level-type=minecraft:normal")
    return f"""level-name=bench-{label}
{generator}
server-ip=127.0.0.1
server-port=32658
online-mode=false
enforce-secure-profile=false
enable-rcon=false
enable-query=false
max-tick-time=90000
max-players=16
view-distance=6
simulation-distance=4
level-seed=146772
difficulty=peaceful
spawn-protection=0
spawn-animals=false
spawn-npcs=false
spawn-monsters=false
generate-structures=false
network-compression-threshold=256
sync-chunk-writes=false
"""


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("label")
    parser.add_argument("--flat", action="store_true")
    args = parser.parse_args()
    print(properties(args.label, args.flat), end="")
