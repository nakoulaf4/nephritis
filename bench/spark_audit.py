#!/usr/bin/env python3
"""Nephritis Spark Profile & Static Mixin Auditor (zero external dependencies).

Usage:
  python bench/spark_audit.py <profile_or_url> [--mspt 14.5] [--min-pct 1.0]
  python bench/spark_audit.py <base_profile_or_url> <new_profile_or_url> [--mspt-a X] [--mspt-b Y]
  python bench/spark_audit.py --check-code
"""

import argparse
import gzip
import os
import re
import struct
import sys
import urllib.request
from collections import defaultdict


# ---------------------------------------------------------------------------
# Spark protobuf decoder
# ---------------------------------------------------------------------------

def _read_varint(buf, i):
    shift = 0
    val = 0
    while True:
        b = buf[i]
        i += 1
        val |= (b & 0x7F) << shift
        if not (b & 0x80):
            return val, i
        shift += 7


def _parse_fields(buf):
    i = 0
    n = len(buf)
    out = []
    while i < n:
        tag, i = _read_varint(buf, i)
        fn = tag >> 3
        wt = tag & 7
        if wt == 0:
            v, i = _read_varint(buf, i)
        elif wt == 1:
            v = struct.unpack("<d", buf[i : i + 8])[0]
            i += 8
        elif wt == 2:
            ln, i = _read_varint(buf, i)
            v = buf[i : i + ln]
            i += ln
        elif wt == 5:
            v = struct.unpack("<f", buf[i : i + 4])[0]
            i += 4
        else:
            raise ValueError(f"unknown wire type {wt} at offset {i}")
        out.append((fn, wt, v))
    return out


def _unpack_doubles(b):
    return [struct.unpack("<d", b[i : i + 8])[0] for i in range(0, len(b), 8)]


def _unpack_varints(b):
    i = 0
    res = []
    while i < len(b):
        v, i = _read_varint(b, i)
        res.append(v)
    return res


def _load_raw_profile(source):
    m = re.search(r"(?:spark|bytebin)\.lucko\.me/([A-Za-z0-9_-]+)", source)
    if m:
        code = m.group(1)
        url = f"https://bytebin.lucko.me/{code}"
        req = urllib.request.Request(url, headers={"User-Agent": "nephritis-spark-audit/1.0"})
        with urllib.request.urlopen(req, timeout=30) as resp:
            data = resp.read()
    else:
        with open(source, "rb") as f:
            data = f.read()

    if len(data) >= 2 and data[0] == 0x1F and data[1] == 0x8B:
        data = gzip.decompress(data)
    return data


def _parse_rolling(buf):
    out = {}
    for fn, wt, v in _parse_fields(buf):
        if fn == 1 and wt == 1:
            out["mean"] = v
        elif fn == 2 and wt == 1:
            out["max"] = v
        elif fn == 3 and wt == 1:
            out["min"] = v
        elif fn == 4 and wt == 1:
            out["median"] = v
        elif fn == 5 and wt == 1:
            out["p95"] = v
    return out


def _parse_metadata(buf):
    meta = {
        "ticks": 0,
        "tps_1m": None,
        "mspt_1m": {},
        "total_entities": None,
        "entity_counts": {},
    }
    for fn, wt, v in _parse_fields(buf):
        if fn == 12 and wt == 0:
            meta["ticks"] = v
        elif fn == 8 and wt == 2:
            for pfn, pwt, pv in _parse_fields(v):
                if pfn == 4 and pwt == 2:
                    for tfn, twt, tv in _parse_fields(pv):
                        if tfn == 2 and twt == 1:
                            meta["tps_1m"] = tv
                elif pfn == 5 and pwt == 2:
                    for mfn, mwt, mv in _parse_fields(pv):
                        if mfn == 2 and mwt == 2:
                            meta["mspt_1m"] = _parse_rolling(mv)
                elif pfn == 8 and pwt == 2:
                    for wfn, wwt, wv in _parse_fields(pv):
                        if wfn == 1 and wwt == 0:
                            meta["total_entities"] = wv
                        elif wfn == 2 and wwt == 2:
                            k, c = "", 0
                            for efn, ewt, ev in _parse_fields(wv):
                                if efn == 1 and ewt == 2:
                                    k = ev.decode("utf-8", "ignore")
                                elif efn == 2 and ewt == 0:
                                    c = ev
                            if k:
                                meta["entity_counts"][k] = c
    return meta


def parse_profile(source, mspt_override=None):
    raw = _load_raw_profile(source)
    top = _parse_fields(raw)
    meta = {"ticks": 0, "tps_1m": None, "mspt_1m": {}, "total_entities": None, "entity_counts": {}}
    threads = []
    for fn, wt, v in top:
        if fn == 1 and wt == 2:
            meta = _parse_metadata(v)
        elif fn == 2 and wt == 2:
            threads.append(v)

    best_thread = None
    thread_name = ""
    for tr in threads:
        tf = _parse_fields(tr)
        tname = ""
        for fn, wt, v in tf:
            if fn == 1 and isinstance(v, bytes):
                tname = v.decode("utf-8", "ignore")
        if tname == "Server thread":
            best_thread = tf
            thread_name = tname
            break
    if best_thread is None and threads:
        best_thread = _parse_fields(threads[0])
        thread_name = "<thread-0>"
    if best_thread is None:
        raise RuntimeError(f"No threads found in {source}")

    root_times = []
    nodes = []
    for fn, wt, v in best_thread:
        if fn == 4:
            root_times = _unpack_doubles(v)
        elif fn == 3:
            nd = {"cls": "", "m": "", "t": 0.0, "ch": []}
            for a, b, c in _parse_fields(v):
                if a == 3:
                    nd["cls"] = c.decode("utf-8", "ignore")
                elif a == 4:
                    nd["m"] = c.decode("utf-8", "ignore")
                elif a == 8:
                    nd["t"] = sum(_unpack_doubles(c))
                elif a == 9:
                    nd["ch"] = _unpack_varints(c)
            nodes.append(nd)

    root_total = sum(root_times)
    tick_candidates = [
        i for i, n in enumerate(nodes)
        if ("tickServer" in n["m"] or "m_5705_" in n["m"] or "method_3748" in n["m"])
        and n["t"] > root_total * 0.01
    ]
    if not tick_candidates:
        raise RuntimeError(f"No tickServer node found in {source} (root_total={root_total:.1f}ms)")

    ti = max(tick_candidates, key=lambda k: nodes[k]["t"])
    bt = nodes[ti]["t"] or 1.0

    self_t = defaultdict(float)
    incl_t = defaultdict(float)

    def walk(idx, seen):
        n = nodes[idx]
        short_cls = n["cls"].rsplit(".", 1)[-1]
        key = f"{short_cls}.{n['m']}"
        ch_sum = sum(nodes[c]["t"] for c in n["ch"])
        st = max(0.0, n["t"] - ch_sum)
        if st > 0.0:
            self_t[key] += st
        if key not in seen:
            incl_t[key] += n["t"]
            seen.add(key)
            for c in n["ch"]:
                walk(c, seen)
            seen.remove(key)
        else:
            for c in n["ch"]:
                walk(c, seen)

    walk(ti, set())

    mspt = mspt_override
    if mspt is None:
        if meta["mspt_1m"].get("mean"):
            mspt = meta["mspt_1m"]["mean"]
        elif meta["ticks"] > 0:
            mspt = bt / meta["ticks"]
        else:
            mspt = 0.0

    self_pct = {k: 100.0 * v / bt for k, v in self_t.items()}
    incl_pct = {k: 100.0 * v / bt for k, v in incl_t.items()}

    return {
        "source": source,
        "thread": thread_name,
        "meta": meta,
        "mspt": mspt,
        "root_ms": root_total,
        "tick_ms": bt,
        "tick_share_pct": 100.0 * bt / root_total if root_total else 0.0,
        "self_pct": self_pct,
        "incl_pct": incl_pct,
    }


# ---------------------------------------------------------------------------
# Anti-pattern detector (unfiltered Spark inspection)
# ---------------------------------------------------------------------------

ANTI_PATTERNS = [
    (
        "MAP_CLEAR_PER_TICK",
        "self",
        0.45,
        re.compile(r"(Object2DoubleArrayMap|IntOpenHashSet|Object2ObjectOpenHashMap)\.clear$"),
        "Per-tick collection clear hotspot; avoid inserting default 0.0D or empty-set churn.",
    ),
    (
        "VIEWER_ITERATOR_ALLOC",
        "self",
        0.45,
        re.compile(r"SetFromMap\.iterator$|IdentityHashMap\$KeySet\.iterator$"),
        "Set iterator allocation in broadcast/viewer loop; use soleViewer / flat array fast-path.",
    ),
    (
        "STREAM_PIPELINE_LEAK",
        "self",
        0.25,
        re.compile(r"(ReferencePipeline|AbstractPipeline|MatchOps|Spliterators)\."),
        "Java Stream pipeline overhead on hot entity path; short-circuit terminal op (noneMatch/anyMatch).",
    ),
    (
        "REDUNDANT_ARRAYS_FILL",
        "self",
        0.45,
        re.compile(r"Arrays\.fill$"),
        "Arrays.fill hotspot; check if native/JNI call overwrites the slice or clear lazily.",
    ),
    (
        "MIXIN_HANDLER_OVERHEAD",
        "self",
        0.65,
        re.compile(r"(CallbackInfoReturnable|DirectMethodHandle|MethodHandle|nephritis\$effectiveRange|handler\$|redirect\$)"),
        "Mixin CIR/MethodHandle/wrapper self-time; avoid @Inject(cancellable=true) on tiny/hot methods.",
    ),
    (
        "GOAL_EVERY_TICK_DISPATCH",
        "self",
        0.45,
        re.compile(r"WrappedGoal\.requiresUpdateEveryTick$"),
        "Polymorphic WrappedGoal.requiresUpdateEveryTick; ensure per-goal byte[] cache covers vanilla goals.",
    ),
    (
        "SENSING_TICK_COST",
        "incl",
        0.60,
        re.compile(r"Sensing\.tick$"),
        "Sensing.tick clearing IntOpenHashSet every tick; ensure 1-slot inline cache stays active.",
    ),
    (
        "ENTITY_QUERY_SCAN_REGRESSION",
        "incl",
        1.50,
        re.compile(r"(AabbGrid\.anyMatch|SectionSpatialGrid\.query)"),
        "Spatial query scan cost; verify ClassInstanceMultiMap / cell-count threshold isn't bypassed.",
    ),
    (
        "PATH_REGION_ALLOC",
        "incl",
        1.00,
        re.compile(r"PathNavigationRegion\.<init>$"),
        "PathNavigationRegion allocation before cache/GoalField hit.",
    ),
    (
        "THREADLOCAL_MAP_COLLISION",
        "self",
        0.50,
        re.compile(r"ThreadLocalMap\.getEntryAfterMiss$"),
        "ThreadLocalMap hash collisions on Server thread; consolidate hot ThreadLocals into NephritisThreadScratch.",
    ),
    (
        "PALETTE_READ_HOTSPOT",
        "self",
        2.50,
        re.compile(r"(PalettedContainer\.get|SimpleBitStorage\.get|LinearPalette\.idFor)$"),
        "High palette read self-time; check call-site megamorphism or redundant block reads.",
    ),
    (
        "COLLISION_FALLBACK_SPIKE",
        "incl",
        2.50,
        re.compile(r"(BlockCollisions\.computeNext|Entity\.checkSupportingBlock)$"),
        "High vanilla collision / supporting-block fallback rate; check CubeCollision / SupportingBlock fast-paths.",
    ),
]


def detect_findings(prof):
    findings = []
    for code, mode, thresh, regex, hint in ANTI_PATTERNS:
        table = prof["self_pct"] if mode == "self" else prof["incl_pct"]
        hits = [(m, p) for m, p in table.items() if regex.search(m) and p >= thresh]
        if hits:
            hits.sort(key=lambda x: -x[1])
            total_pct = sum(p for _, p in hits)
            findings.append({
                "code": code,
                "mode": mode,
                "pct": total_pct,
                "ms": prof["mspt"] * total_pct / 100.0,
                "hits": hits[:4],
                "hint": hint,
            })

    # Blind-spot check: 0 connected players (headless server) hides tracking/broadcast cost
    track_incl = sum(
        p for m, p in prof["incl_pct"].items()
        if "TrackedEntity.broadcast" in m or "ServerEntity.sendChanges" in m or "BitsetTrackerCore.tick" in m
    )
    if track_incl < 0.15:
        findings.append({
            "code": "BLIND_SPOT_NO_PLAYERS",
            "mode": "warn",
            "pct": track_incl,
            "ms": prof["mspt"] * track_incl / 100.0,
            "hits": [],
            "hint": "0 connected players detected (broadcast/sendChanges < 0.15%): tracking & network mixins were NOT exercised!",
        })
    return findings


def _fmt_ms(pct, mspt):
    if mspt > 0:
        return f"{mspt * pct / 100.0:5.2f} ms"
    return "  n/a  "


def print_single(prof, min_pct=1.0):
    m = prof["meta"]
    print(f"=== Spark Audit: {prof['source']} ===")
    mspt_info = f"MSPT={prof['mspt']:.2f} ms"
    if m["mspt_1m"]:
        r = m["mspt_1m"]
        mspt_info += f" (med={r.get('median', 0):.2f}, p95={r.get('p95', 0):.2f}, max={r.get('max', 0):.2f})"
    tps_info = f"TPS={m['tps_1m']:.2f}" if m["tps_1m"] is not None else "TPS=n/a"
    ent_info = f"Entities={m['total_entities']}" if m["total_entities"] is not None else "Entities=n/a"
    print(f"  {mspt_info} | {tps_info} | {ent_info} | ticks={m['ticks']} | tickServer={prof['tick_share_pct']:.1f}% of {prof['thread']}")
    if m["entity_counts"]:
        top_e = sorted(m["entity_counts"].items(), key=lambda x: -x[1])[:5]
        print("  Top entities: " + ", ".join(f"{k.replace('minecraft:', '')}={v}" for k, v in top_e))

    print(f"\n[1] ALL methods under tickServer with self >= {min_pct:.1f}% (unfiltered):")
    rows = [(k, p) for k, p in prof["self_pct"].items() if p >= min_pct]
    rows.sort(key=lambda x: -x[1])
    for k, p in rows:
        print(f"  {p:5.2f}% ({_fmt_ms(p, prof['mspt'])})  {k}")
    if not rows:
        print("  (none)")

    print("\n[2] Anti-pattern & blind-spot checks:")
    findings = detect_findings(prof)
    if not findings:
        print("  PASS: no flagged anti-patterns.")
    for f in findings:
        tag = "WARN" if f["mode"] == "warn" else "FLAG"
        hit_s = ", ".join(f"{h}={p:.2f}%" for h, p in f["hits"]) if f["hits"] else ""
        print(f"  [{tag}] {f['code']}: {f['pct']:.2f}% ({_fmt_ms(f['pct'], prof['mspt'])}) {hit_s}")
        print(f"         -> {f['hint']}")


def print_diff(a, b, min_pct=1.0):
    print(f"=== Spark A/B Audit ===")
    print(f"  A (base): {a['source']}  MSPT={a['mspt']:.2f} ms (ticks={a['meta']['ticks']})")
    print(f"  B (new) : {b['source']}  MSPT={b['mspt']:.2f} ms (ticks={b['meta']['ticks']})")
    if a["mspt"] > 0 and b["mspt"] > 0:
        d = b["mspt"] - a["mspt"]
        dp = 100.0 * d / a["mspt"]
        print(f"  Delta   : {d:+.2f} ms ({dp:+.1f}%)")

    all_m = set(a["self_pct"]) | set(b["self_pct"])
    deltas = []
    for k in all_m:
        pa, pb = a["self_pct"].get(k, 0.0), b["self_pct"].get(k, 0.0)
        ma, mb = a["mspt"] * pa / 100.0, b["mspt"] * pb / 100.0
        deltas.append((mb - ma, pb - pa, k, pa, pb, ma, mb))

    print("\n[1] Biggest REGRESSIONS (self time B - A):")
    regs = [x for x in sorted(deltas, key=lambda x: -x[0]) if x[0] >= 0.05 or x[1] >= 0.4][:12]
    for dm, dp, k, pa, pb, ma, mb in regs:
        print(f"  {dm:+6.2f} ms ({dp:+5.2f}%)  {ma:5.2f}->{mb:5.2f} ms  ({pa:4.2f}%->{pb:4.2f}%)  {k}")
    if not regs:
        print("  (none >= +0.05 ms / +0.40%)")

    print("\n[2] Biggest WINS (self time B - A):")
    wins = [x for x in sorted(deltas, key=lambda x: x[0]) if x[0] <= -0.05 or x[1] <= -0.4][:12]
    for dm, dp, k, pa, pb, ma, mb in wins:
        print(f"  {dm:+6.2f} ms ({dp:+5.2f}%)  {ma:5.2f}->{mb:5.2f} ms  ({pa:4.2f}%->{pb:4.2f}%)  {k}")

    print(f"\n[3] Remaining self >= {min_pct:.1f}% in B (unfiltered):")
    rows = [(k, p) for k, p in b["self_pct"].items() if p >= min_pct]
    rows.sort(key=lambda x: -x[1])
    for k, p in rows:
        pa = a["self_pct"].get(k, 0.0)
        print(f"  {p:5.2f}% ({_fmt_ms(p, b['mspt'])}) [was {pa:4.2f}%]  {k}")

    fa = {f["code"]: f for f in detect_findings(a)}
    fb = {f["code"]: f for f in detect_findings(b)}
    print("\n[4] Anti-pattern delta (A -> B):")
    codes = sorted(set(fa) | set(fb))
    if not codes:
        print("  PASS: clean in both A and B.")
    for c in codes:
        pa = fa[c]["pct"] if c in fa else 0.0
        pb = fb[c]["pct"] if c in fb else 0.0
        ma = a["mspt"] * pa / 100.0
        mb = b["mspt"] * pb / 100.0
        status = "FIXED" if (c in fa and c not in fb) else ("NEW!" if (c not in fa and c in fb) else "STILL")
        if c == "BLIND_SPOT_NO_PLAYERS":
            status = "WARN"
        print(f"  [{status:5s}] {c:28s} {pa:5.2f}% ({ma:5.2f}ms) -> {pb:5.2f}% ({mb:5.2f}ms)")


# ---------------------------------------------------------------------------
# Static Mixin / Perf Anti-Pattern Scanner (--check-code)
# ---------------------------------------------------------------------------

def run_static_code_audit(repo_root):
    src_root = os.path.join(repo_root, "src", "main", "java")
    if not os.path.isdir(src_root):
        print(f"ERROR: {src_root} not found")
        return 1

    issues = []
    hot_tracker_slots = None
    max_goal_field_slots = 0

    for dirpath, _, filenames in os.walk(src_root):
        for fn in filenames:
            if not fn.endswith(".java"):
                continue
            path = os.path.join(dirpath, fn)
            rel = os.path.relpath(path, repo_root).replace("\\", "/")
            text = open(path, "r", encoding="utf-8", errors="ignore").read()

            # 1. Default 0.0D insert into fluidHeight
            if re.search(r"fluidHeight\.put\([^;]*,\s*0\.0[Dd]?\s*\)", text):
                issues.append(("FLUID_HEIGHT_DEFAULT_PUT", rel, "Inserts 0.0D into fluidHeight (causes per-tick Object2DoubleArrayMap.clear). Use removeDouble when !isEmpty()."))

            # 2. MethodHandle in hot mixins
            if "/mixin/" in rel and re.search(r"\bMethodHandle\b", text):
                issues.append(("MIXIN_METHOD_HANDLE", rel, "MethodHandle in mixin class can defeat C2 inlining (DirectMethodHandle$Holder)."))

            # 3. @Inject(cancellable=true) on banned primitive methods
            if "/mixin/" in rel:
                for m in re.finditer(r"@Inject\([^)]*cancellable\s*=\s*true[^)]*\)", text, re.S):
                    ann = m.group(0)
                    for banned in ("SimpleBitStorage", "LinearPalette", "getBlockState", "getEffectiveRange"):
                        if banned in ann or (banned in text and ("idFor" in ann or "method = \"get\"" in ann or "getBlockState" in ann)):
                            if banned in ann:
                                issues.append(("BANNED_CANCELLABLE_INJECT", rel, f"Cancellable @Inject on hot method '{banned}' allocates CIR / blocks C2."))

            # 4. Priority guard for Lithium synergy on EntityCubeCollisionMixin / EntityFluidSkipMixin
            if fn in ("EntityCubeCollisionMixin.java", "EntityFluidSkipMixin.java"):
                if not re.search(r"@Mixin\([^)]*priority\s*=\s*900", text):
                    issues.append(("MISSING_LITHIUM_PRIORITY_900", rel, "Must declare priority = 900 on @Mixin to preserve Lithium synergy."))

            # 5. @Redirect returning Stream.empty() without terminal noneMatch/anyMatch short-circuit
            if "/mixin/" in rel and "@Redirect" in text and "Stream.empty()" in text and "noneMatch" not in text and "anyMatch" not in text:
                issues.append(("STREAM_EMPTY_NO_TERMINAL_SHORTCIRCUIT", rel, "@Redirect returns Stream.empty() without short-circuiting terminal op (ReferencePipeline still executes)."))

            # 6. Capacity check: HOT_TRACKER_SLOTS vs goalFieldSlots
            if fn == "JpsPathEngine.java":
                m = re.search(r"HOT_TRACKER_SLOTS\s*=\s*(\d+)", text)
                if m:
                    hot_tracker_slots = int(m.group(1))
            if fn == "NephritisConfig.java":
                for m in re.finditer(r"goalFieldSlots\s*=\s*(\d+)", text):
                    max_goal_field_slots = max(max_goal_field_slots, int(m.group(1)))

    if hot_tracker_slots is not None and max_goal_field_slots > 0 and hot_tracker_slots < max_goal_field_slots:
        issues.append((
            "HOT_TRACKER_UNDERPROVISIONED",
            "JpsPathEngine.java",
            f"HOT_TRACKER_SLOTS ({hot_tracker_slots}) < max goalFieldSlots ({max_goal_field_slots}); will thrash under multi-target workloads.",
        ))

    print(f"=== Nephritis Static Perf/Mixin Audit ({repo_root}) ===")
    if not issues:
        print("  PASS: 0 static perf/mixin anti-patterns found.")
        return 0
    for code, rel, msg in issues:
        print(f"  [FAIL] {code} ({rel}): {msg}")
    return 1


def main():
    ap = argparse.ArgumentParser(description="Nephritis Spark & Static Mixin Auditor")
    ap.add_argument("profiles", nargs="*", help="1 or 2 .sparkprofile files or spark.lucko.me URLs")
    ap.add_argument("--mspt", type=float, default=None, help="Override MSPT for single profile")
    ap.add_argument("--mspt-a", type=float, default=None, help="Override MSPT for profile A")
    ap.add_argument("--mspt-b", type=float, default=None, help="Override MSPT for profile B")
    ap.add_argument("--min-pct", type=float, default=1.0, help="Minimum self%% to show in unfiltered table")
    ap.add_argument("--check-code", action="store_true", help="Run static Mixin/perf anti-pattern scan on src/main/java")
    args = ap.parse_args()

    rc = 0
    if args.check_code:
        repo_root = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
        rc |= run_static_code_audit(repo_root)

    if len(args.profiles) == 1:
        p = parse_profile(args.profiles[0], args.mspt)
        print_single(p, args.min_pct)
    elif len(args.profiles) == 2:
        pa = parse_profile(args.profiles[0], args.mspt_a)
        pb = parse_profile(args.profiles[1], args.mspt_b)
        print_diff(pa, pb, args.min_pct)
    elif not args.check_code:
        ap.print_help()
        return 2
    return rc


if __name__ == "__main__":
    sys.exit(main())
