#!/usr/bin/env python3
"""How smoothly each game runs on the real tablet, from the game-perf events WAKE sends.

    tools/perf-report.py [events.jsonl] [--since 2026-12-06] [--all-devices]

Every time a game closes, WAKE 3.28+ sends a forced `game-perf` event (it arrives with streaming
off) carrying the frame-gap and render-time percentiles for that visit. This prints one row per
game, worst first, combining visits weighted by frames. Emulator events are skipped unless
--all-devices is given: the emulator draws in software and says nothing about the tablet.

Reading it:
  gap p50  ~16-17 ms is a held 60 fps. 33 is 30 fps.
  jank %   share of frames that missed a 60 Hz slot (gap > 25 ms). Under ~5% feels smooth.
  render   ms spent inside the game's render(). With hardware acceleration (the normal case)
           that is only RECORDING the draw calls - the GPU rasterises them later, off this clock -
           so it reads ~0-2 ms even when frames are slow. A high render p90 means CPU work in the
           game (allocation, maths, too many calls); high gaps with low render means the draw
           itself is too heavy for the GPU (too many paths, glows, full-screen layers).
  issue/swap (3.29+, Android FrameMetrics) split that renderer side: issue90 is the render thread
           turning the frame into GPU commands - big anti-aliased/concave paths are rasterised in
           software here, so a path-heavy game reads high. swap90 is waiting on the GPU itself -
           high swap with low issue means fill rate (stacked full-screen layers).
"""
import json
import subprocess
import sys
import tempfile
from collections import defaultdict
from pathlib import Path


_KEEP = []


def live_capture(root):
    """The dashboard's live capture. With a .pi-host file (tools/deploy-pi.sh) the dashboard runs
    there, so its small log of everything but the streamed readings is fetched from it into a temporary file. Without one it is in the
    folder server/events-dir.local names (the Storage card), else server/data, as in server.js."""
    pi = root / ".pi-host"
    if pi.exists() and pi.read_text().strip():
        host, key = pi.read_text().split(None, 1)
        out = tempfile.NamedTemporaryFile(prefix="wake-", suffix=".jsonl")
        subprocess.run(["ssh", "-C", "-o", "BatchMode=yes", "-o", "ConnectTimeout=10", "-i", key.strip(), host,
                        "cat ~/wake/events/events-notable.jsonl"], stdout=out, check=True)
        _KEEP.append(out)  # deleted when the script ends
        return Path(out.name)
    local = root / "server" / "events-dir.local"
    if local.exists() and local.read_text().strip():
        return (root / "server" / local.read_text().strip()) / "events.jsonl"
    return root / "server" / "data" / "events.jsonl"


def main(argv):
    since = None
    all_devices = False
    rest = []
    i = 0
    while i < len(argv):
        a = argv[i]
        if a == "--since":
            since = argv[i + 1]
            i += 2
            continue
        if a == "--all-devices":
            all_devices = True
        else:
            rest.append(a)
        i += 1
    path = Path(rest[0]) if rest else live_capture(Path(__file__).resolve().parent.parent)

    visits = defaultdict(list)
    with open(path, encoding="utf-8", errors="replace") as f:
        for line in f:
            if '"game-perf"' not in line:
                continue
            try:
                e = json.loads(line)
            except ValueError:
                continue
            body = e.get("body") or {}
            if body.get("type") != "game-perf":
                continue
            model = str(body.get("deviceModel", ""))
            if not all_devices and "sdk_gphone" in model:
                continue
            at = e.get("receivedAt", "")
            if since and at < since:
                continue
            p = body.get("payload") or {}
            p["_at"] = at
            p["_version"] = body.get("appVersion", "")
            visits[p.get("game", "?")].append(p)

    if not visits:
        print("No game-perf events yet%s." % ("" if all_devices else " from the tablet"))
        print("Row a game on 3.28+ and go back home; each visit over ~2 s of frames sends one.")
        return

    def wavg(rows, key):
        n = sum(r.get("frames", 0) for r in rows)
        return sum(r.get(key, 0) * r.get("frames", 0) for r in rows) / n if n else 0

    def fm(rows, key):
        have = [r for r in rows if key in r]
        return ("%5.1f" % wavg(have, key)) if have else "    -"

    table = []
    for game, rows in visits.items():
        table.append((
            wavg(rows, "jankPct"), game, len(rows), sum(r.get("frames", 0) for r in rows),
            wavg(rows, "fps"), wavg(rows, "gapP50"), wavg(rows, "gapP90"), wavg(rows, "gapP99"),
            wavg(rows, "renderP50"), wavg(rows, "renderP90"), max(r.get("renderMax", 0) for r in rows),
            max(r["_at"] for r in rows)[:16], rows[-1]["_version"],
            fm(rows, "issueP90"), fm(rows, "swapP90")))
    table.sort(reverse=True)

    print("%-20s %6s %7s %5s %6s %6s %6s %6s %7s %7s %6s %7s %6s  %-16s %s" % (
        "game", "visits", "frames", "fps", "gap50", "gap90", "gap99", "jank%",
        "rend50", "rend90", "rmax", "issue90", "swap90", "last", "version"))
    for (jank, game, n, frames, fps, g50, g90, g99, r50, r90, rmax, last, ver, i90, s90) in table:
        flag = "  <- stutters" if jank >= 10 else ("  <- borderline" if jank >= 5 else "")
        print("%-20s %6d %7d %5.1f %6.1f %6.1f %6.1f %6.1f %7.1f %7.1f %6d %7s %6s  %-16s %s%s" % (
            game.replace("Game", ""), n, frames, fps, g50, g90, g99, jank, r50, r90, rmax,
            i90, s90, last, ver, flag))


if __name__ == "__main__":
    main(sys.argv[1:])
