"""Generate the notices packaged with the optional native network library."""
from pathlib import Path
import subprocess
import json

root = Path(__file__).resolve().parent
targets = ["x86_64-pc-windows-msvc", "x86_64-unknown-linux-gnu", "aarch64-unknown-linux-gnu",
           "aarch64-apple-darwin", "x86_64-apple-darwin", "aarch64-pc-windows-msvc"]
flags = [s for target in targets for s in ("--filter-platform", target)]
metadata = json.loads(subprocess.check_output(["cargo", "metadata", "--locked", "--format-version=1", *flags], cwd=root))
groups = {}
for package in sorted(metadata["packages"], key=lambda p: p["name"]):
    if not package["source"]:
        continue
    folder = Path(package["manifest_path"]).parent
    name = package["name"]
    # Choose MIT where offered as an alternative. Include bundled C sources
    # and generated data, which can have licenses separate from the wrapper.
    notices = ["LICENSE-MIT" if (folder / "LICENSE-MIT").exists() else "LICENSE"]
    notices.extend({
        "libdeflate-sys": ["libdeflate/COPYING"],
        "zstd-sys": ["LICENSE.BSD-2-Clause", "LICENSE.BSD-3-Clause", "zstd/LICENSE"],
        "ghast-data": ["src/generated/NOTICE"],
        "ghast-protocol": ["src/generated/NOTICE"],
        "unicode-ident": ["LICENSE-UNICODE"],
    }.get(name, []))
    for notice in notices:
        text = (folder / notice).read_text(encoding="utf-8").strip()
        text = "\n".join(line.rstrip() for line in text.splitlines())
        groups.setdefault(text, []).append(f"{name} {package['version']} ({notice})")

out = root.parents[1] / "licenses" / "network" / "THIRD-PARTY.txt"
out.parent.mkdir(parents=True, exist_ok=True)
with out.open("w", encoding="utf-8", newline="\n") as stream:
    stream.write("nephritis_net build and runtime dependencies from Cargo.lock\n")
    for text, names in groups.items():
        stream.write("\n" + "=" * 70 + "\n" + "\n".join(names) + "\n\n" + text + "\n")
