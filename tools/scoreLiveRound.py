"""Scores a live Android round against peaks marked on the phone's own recording of it.

Turn on Record the camera in rounds (Advanced): the round folder then holds `round-<start>.mp4` and
`round-<start>.video.json`, whose `firstFrameLogSec` ties the video's clock to the log's exactly (log time = video
time + firstFrameLogSec). The sidecar is looked up as `<video stem>.video.json` next to the video (rename it with the
video), else next to the log when the video still has the name the log's `clip` gives, or passed with --sidecar.
Marks are placed in /peaks.html on that video. It shows the frames the detector saw, so positions count: marks match
the app's peaks within 0.15 s and 2.5 ball diameters, as eval:peaks does, and the position error is printed. The
offset is exact and not fitted to the marks, so the timing line is the app's own lag.

  python tools/scoreLiveRound.py <round-log.json> <phone-video.mp4> [marks.json] [--sidecar FILE]

Every missed mark is attributed to a stage: no detection near it (detector), detections but no live track
(tracker), a track but no peak (peak detector). Needs numpy.

A video from a second camera is no longer supported (2026-12-21): the phone records its own rounds.
"""

import argparse
import json
import sys
from collections.abc import Callable
from pathlib import Path

import numpy as np

MATCH_GATE_SEC = 0.15  # as src/peaks/peakEval.ts defaultMatchOptions
MATCH_GATE_DIAMETERS = 2.5  # likewise


def find_sidecar(video: Path, log_path: Path, log_clip: str | None) -> Path | None:
    """The phone recording's `.video.json` (see the module docstring), or None."""
    beside_video = video.with_name(f"{video.stem}.video.json")
    if beside_video.exists():
        return beside_video
    if log_clip and video.name == log_clip:
        beside_log = log_path.with_name(f"{Path(log_clip).stem}.video.json")
        if beside_log.exists():
            return beside_log
    return None


def median_ball_diameter(records: list[dict], lo: float, hi: float) -> float:
    """Median box size (mean of width and height) between `lo` and `hi`, px."""
    sizes = [(b[2] - b[0] + b[3] - b[1]) / 2 for r in records if r["k"] == "d" and lo <= r["t"] <= hi for b in r["boxes"]]
    return float(np.median(sizes)) if sizes else float("nan")


def match(
    marks: list[float],
    peaks: list[float],
    gate: float,
    near: Callable[[float, float], bool] | None = None,
) -> list[tuple[float, float]]:
    """Closest pairs in time first, each used once: (mark, peak). `near(mark, peak)` adds a gate (position)."""
    pairs = sorted(
        ((abs(m - p), m, p) for m in marks for p in peaks if abs(m - p) <= gate and (near is None or near(m, p))),
        key=lambda x: x[0],
    )
    used_m: set[float] = set()
    used_p: set[float] = set()
    out = []
    for _, m, p in pairs:
        if m in used_m or p in used_p:
            continue
        used_m.add(m)
        used_p.add(p)
        out.append((m, p))
    return out


def main() -> None:
    ap = argparse.ArgumentParser()
    ap.add_argument("log")
    ap.add_argument("video")
    ap.add_argument("marks", nargs="?")
    ap.add_argument("--sidecar", help="the recording's .video.json, when it is not found by name")
    args = ap.parse_args()

    log_path = Path(args.log)
    log = json.loads(log_path.read_text())
    records = log["records"]
    frame_t = [r["t"] for r in records if r["k"] == "f"]
    t0, t1 = frame_t[0], frame_t[-1]
    peaks = [r for r in records if r["k"] == "p"]

    video = Path(args.video)
    sidecar_path = Path(args.sidecar) if args.sidecar else find_sidecar(video, log_path, log["meta"].get("clip"))
    if sidecar_path is None:
        raise SystemExit(
            f"No {video.stem}.video.json next to {video.name}: score the phone's own recording of the round "
            "(Record the camera in rounds) and keep its .video.json under the video's name, or pass --sidecar. "
            "A second camera's video is no longer supported."
        )
    marks_path = Path(args.marks) if args.marks else video.parents[1] / "peaks" / f"{video.stem}.json"
    if not marks_path.exists():
        # the video is not in a fixtures-private/<folder>/: marks live in fixtures-private/peaks/ next to the repo
        marks_path = Path(__file__).resolve().parents[1] / "fixtures-private" / "peaks" / f"{video.stem}.json"
    if not marks_path.exists():
        raise SystemExit(f"No marks at {marks_path}: mark the video in /peaks.html first")
    marks_file = json.loads(marks_path.read_text())
    if not marks_file["peaks"]:
        raise SystemExit("The marks file is empty")

    offset = -float(json.loads(sidecar_path.read_text())["firstFrameLogSec"])  # video time minus log time
    print(f"offset {offset:.3f} s from {sidecar_path.name}")
    marks = sorted(p["tSec"] - offset for p in marks_file["peaks"])  # in log time

    # Positions count when the video is the log's frame size (it is, unless the marks came from another file).
    near = None
    diameter_px = float("nan")
    mark_xy: dict[float, list[tuple[float, float]]] = {}
    peak_xy: dict[float, list[tuple[float, float]]] = {}
    size = (marks_file.get("videoWidthPx"), marks_file.get("videoHeightPx"))
    if size != (log["meta"]["widthPx"], log["meta"]["heightPx"]):
        print(f"marks are on a {size[0]}x{size[1]} video, the log is {log['meta']['widthPx']}x{log['meta']['heightPx']}: time only")
    else:
        for p in marks_file["peaks"]:
            mark_xy.setdefault(p["tSec"] - offset, []).append((p["xPx"], p["yPx"]))
        for p in peaks:
            peak_xy.setdefault(p["t"], []).append((p["x"], p["y"]))
        diameter_px = median_ball_diameter(records, min(marks), max(marks))
        gate_px = MATCH_GATE_DIAMETERS * diameter_px

        def near(m: float, p: float) -> bool:
            return dist_px(m, p) <= gate_px

    def dist_px(m: float, p: float) -> float:
        return min(float(np.hypot(a[0] - b[0], a[1] - b[1])) for a in mark_xy[m] for b in peak_xy[p])

    # The video starts about 0.33 s into the round, so every mark should fall inside it; one outside is an error.
    outside = [m for m in marks if not (t0 - 0.1 <= m <= t1 + 0.1)]
    if outside:
        marks = [m for m in marks if t0 - 0.1 <= m <= t1 + 0.1]
        print(f"{len(outside)} marks lie outside the round ({t1 - t0:.1f} s) and are left out: is it the right log?")
    if not marks:
        raise SystemExit("No marks fall inside the round: check that the log and the video are the same round")
    # Judge only the stretch the marks cover, as eval:peaks does.
    lo, hi = min(marks) - 0.05, max(marks) + 0.05
    inside = [p for p in peaks if lo <= p["t"] <= hi]
    pairs = match(marks, [p["t"] for p in inside], MATCH_GATE_SEC, near)
    matched_m = {m for m, _ in pairs}
    matched_p = {p for _, p in pairs}
    missed = [m for m in marks if m not in matched_m]
    extra = [p for p in inside if p["t"] not in matched_p]
    counted_extra = [p for p in extra if p["res"] != "low"]
    dts = [p - m for m, p in pairs]

    print(f"\nstretch {lo:.1f}-{hi:.1f} s of the log, {len(marks)} marks, {len(inside)} app peaks")
    print(f"recall     {len(pairs)} of {len(marks)} = {100 * len(pairs) / len(marks):.1f}%")
    print(f"extra      {len(extra)} ({len(extra) - len(counted_extra)} ignored as low passes, {len(counted_extra)} counted)")
    if dts:
        print(f"timing     median {np.median(dts) * 1000:+.0f} ms, spread (p5..p95) {np.percentile(dts, 5) * 1000:+.0f}..{np.percentile(dts, 95) * 1000:+.0f} ms")
    if near is not None and pairs:
        errs = np.array([dist_px(m, p) for m, p in pairs])
        print(
            f"position   mean {errs.mean():.1f} px = {errs.mean() / diameter_px:.2f} diameters "
            f"(median {np.median(errs) / diameter_px:.2f}, p90 {np.percentile(errs, 90) / diameter_px:.2f}; ball {diameter_px:.0f} px)"
        )

    det = [(r["t"], len(r["boxes"])) for r in records if r["k"] == "d"]
    tracks = [(r["t"], len(r["tracks"])) for r in records if r["k"] == "f"]
    why = {"detector": [], "tracker": [], "peak detector": []}
    for m in missed:
        d = sum(n for t, n in det if abs(t - m) <= 0.25)
        k = sum(1 for t, n in tracks if abs(t - m) <= 0.25 and n > 0)
        if d == 0:
            why["detector"].append(m)
        elif k == 0:
            why["tracker"].append(m)
        else:
            why["peak detector"].append(m)
    print("\nmissed marks, by the first stage that shows nothing within 0.25 s:")
    for stage, ts in why.items():
        shown = " ".join(f"{t:.1f}" for t in ts)
        print(f"  {stage:14s} {len(ts):3d}  {shown}")
    # The peak detector's own reason, when the log has `peakRejected` records (Android builds from 2026-12-20).
    rej = [r for r in records if r["k"] == "e" and r.get("kind") == "peakRejected"]
    if rej:
        by_reason: dict[str, list[float]] = {}
        for m in missed:
            near_rej = [r for r in rej if r.get("apexSec") is not None and abs(r["apexSec"] - m) <= 0.2]
            near_rej += [r for r in rej if r["reason"] in ("trackEnded", "fitsLost") and abs(r["nowSec"] - m) <= 0.4]
            key = min(near_rej, key=lambda r: abs((r.get("apexSec") or r["nowSec"]) - m))["reason"] if near_rej else "none logged"
            by_reason.setdefault(key, []).append(m)
        print("\nmissed marks, by the reason the peak detector logged near them (\"none logged\": no active fitted track):")
        for key, ts in sorted(by_reason.items(), key=lambda kv: -len(kv[1])):
            print(f"  {key:16s} {len(ts):3d}  {' '.join(f'{t:.1f}' for t in ts)}")
    print("(log time, s; check a few against the video before trusting the number)")


if __name__ == "__main__":
    sys.exit(main())
