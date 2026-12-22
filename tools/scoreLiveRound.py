"""Scores a live Android round against peaks marked on a video of the same round.

The default video is the phone's own recording (Record the camera in rounds, under Advanced): the round folder
holds `round-<start>.mp4` and `round-<start>.video.json`, whose `firstFrameLogSec` ties the video's clock to the
log's exactly. The sidecar is looked up as `<video stem>.video.json` next to the video (rename it with the video),
else next to the log when the video still has the name the log's `clip` gives. The video shows the frames the
detector saw, so the marks' positions count too: matching gates on 0.15 s and 2.5 ball diameters, as eval:peaks
does, and the position error is printed. The offset is not refined, so the timing line shows the app's own lag.

  python tools/scoreLiveRound.py <round-log.json> <phone-video.mp4> [marks.json] [--sidecar FILE]

Without a sidecar the video is taken to be a SECOND camera's. Its audio hears the app's round tones, which
gives the clock offset:

  * the start of a round: 660 Hz (0.15 s) then 990 Hz (0.30 s); the round log's first frame is that moment;
  * the end: 880 Hz (0.4 s) then 440 Hz (0.8 s); 60.4 s later in a 1-minute round.

Marks are placed in /peaks.html on the second camera's video (put it in fixtures-private/ with a name without
spaces, e.g. fixtures-private/20261220_android-room1_secondcam_01.mp4). Positions in the marks are meaningless here (another camera), so
matching is by time only. After the tones fix the offset to about 0.1 s, it is refined (+-0.12 s) to the
value that minimizes the median time difference of the matched pairs, and printed.

  python tools/scoreLiveRound.py <round-log.json> <second-cam.mp4> [marks.json] [--offset SEC]

`--offset SEC` (video time minus log time) skips the tone search, e.g. when the tones are inaudible.
Every missed mark is attributed to a stage: no detection near it (detector), detections but no live track
(tracker), a track but no peak (peak detector). Needs: pip install av numpy.
"""

import argparse
import json
import sys
from collections.abc import Callable
from pathlib import Path

import numpy as np

SAMPLE_RATE = 16000
START_HZ = (660.0, 990.0)
END_HZ = (880.0, 440.0)
MATCH_GATE_SEC = 0.15  # as src/peaks/peakEval.ts defaultMatchOptions
HOP_SEC = 0.01
WIN_SEC = 0.04


def read_audio(path: Path) -> np.ndarray:
    import av

    out: list[np.ndarray] = []
    with av.open(str(path)) as container:
        stream = next((s for s in container.streams if s.type == "audio"), None)
        if stream is None:
            raise SystemExit(f"{path} has no audio track: pass --offset")
        resampler = av.AudioResampler(format="flt", layout="mono", rate=SAMPLE_RATE)
        for frame in container.decode(stream):
            for r in resampler.resample(frame):
                out.append(r.to_ndarray().reshape(-1))
        for r in resampler.resample(None):
            out.append(r.to_ndarray().reshape(-1))
    return np.concatenate(out)


def band_energy(audio: np.ndarray, hz: float) -> np.ndarray:
    """Energy at `hz` relative to the whole window, per hop (a narrow-band detector for a pure tone)."""
    win = int(WIN_SEC * SAMPLE_RATE)
    hop = int(HOP_SEC * SAMPLE_RATE)
    n = (len(audio) - win) // hop
    idx = np.arange(win)
    carrier = np.exp(-2j * np.pi * hz * idx / SAMPLE_RATE) * np.hanning(win)
    frames = np.lib.stride_tricks.as_strided(
        audio, shape=(n, win), strides=(audio.strides[0] * hop, audio.strides[0])
    )
    tone = np.abs(frames @ carrier) ** 2
    total = np.sum(frames**2, axis=1) * np.sum(np.hanning(win) ** 2) + 1e-12
    return tone / total


def find_pair(audio: np.ndarray, first_hz: float, second_hz: float, first_sec: float) -> list[tuple[float, float]]:
    """(time, score) of each place where `first_hz` is followed right away by `second_hz`, best first."""
    a = band_energy(audio, first_hz)
    b = band_energy(audio, second_hz)
    k = int(round(first_sec / HOP_SEC))
    m = int(round(0.08 / HOP_SEC))
    n = min(len(a), len(b)) - k - m
    if n <= 0:
        return []
    score = np.array([a[i + 2 : i + k - 2].mean() * b[i + k + 2 : i + k + m].mean() for i in range(n)])
    found: list[tuple[float, float]] = []
    for i in np.argsort(score)[::-1]:
        t = float(i * HOP_SEC)
        if score[i] < 0.05 * 0.05:
            break
        if all(abs(t - f[0]) > 1.0 for f in found):
            found.append((t, float(score[i])))
        if len(found) >= 5:
            break
    return found


def video_duration(path: Path) -> float:
    import av

    with av.open(str(path)) as container:
        return float(container.duration) / 1_000_000 if container.duration else 0.0


def align_by_peaks(
    marks_v: list[float], found: list[float], t0: float, t1: float, video_sec: float
) -> tuple[float, float, float]:
    """Offset (video minus log time) from the marks and the app's peaks alone, for a video with no usable audio.

    The round lies inside the video, so the offset is within [-t0, -t0 + video_sec - (t1 - t0)]. Every offset in that
    range is scored by the marks that have a peak within +-GATE s; the best wins. Returns (offset, best score, best
    score at an offset more than 0.4 s away): a best score well above the other says the match is not a shift by a
    throw or two. Slightly flatters recall (one parameter fitted on the answer), so the margin is printed.
    """
    gate = 0.05
    peaks = np.sort(np.array(found))
    marks = np.array(marks_v)
    lo = -t0
    hi = -t0 + max(video_sec - (t1 - t0), 0.0)
    offsets = np.arange(lo - 0.5, hi + 0.5, 0.002)
    scores = np.empty(len(offsets))
    for i, off in enumerate(offsets):
        shifted = marks - off
        j = np.clip(np.searchsorted(peaks, shifted), 1, len(peaks) - 1)
        nearest = np.minimum(np.abs(peaks[j] - shifted), np.abs(peaks[j - 1] - shifted))
        scores[i] = np.count_nonzero(nearest <= gate)
    best = int(np.argmax(scores))
    far = np.abs(offsets - offsets[best]) > 0.4
    second = float(scores[far].max()) if far.any() else 0.0
    # The middle of the offsets that tie for the best score.
    tied = offsets[np.abs(offsets - offsets[best]) <= 0.4][scores[np.abs(offsets - offsets[best]) <= 0.4] == scores[best]]
    return float(np.mean(tied)), float(scores[best]), second


def find_sidecar(video: Path, log_path: Path, log_clip: str | None) -> Path | None:
    """The phone recording's `.video.json`, or None for a second camera's video (see the module docstring)."""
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
    ap.add_argument("--offset", type=float, help="video time minus log time, seconds (a second camera's video)")
    ap.add_argument("--sidecar", help="the phone recording's .video.json, when it is not found by name")
    args = ap.parse_args()

    log_path = Path(args.log)
    log = json.loads(log_path.read_text())
    records = log["records"]
    frame_t = [r["t"] for r in records if r["k"] == "f"]
    t0, t1 = frame_t[0], frame_t[-1]
    peaks = [r for r in records if r["k"] == "p"]

    video = Path(args.video)
    marks_path = Path(args.marks) if args.marks else video.parents[1] / "peaks" / f"{video.stem}.json"
    if not marks_path.exists():
        # the video is not in a fixtures-private/<folder>/: marks live in fixtures-private/peaks/ next to the repo
        marks_path = Path(__file__).resolve().parents[1] / "fixtures-private" / "peaks" / f"{video.stem}.json"
    if not marks_path.exists():
        raise SystemExit(f"No marks at {marks_path}: mark the video in /peaks.html first")
    marks_file = json.loads(marks_path.read_text())
    marks_v = sorted(p["tSec"] for p in marks_file["peaks"])
    if not marks_v:
        raise SystemExit("The marks file is empty")

    sidecar_path = Path(args.sidecar) if args.sidecar else find_sidecar(video, log_path, log["meta"].get("clip"))
    phone_video = sidecar_path is not None and args.offset is None
    span = t1 - t0
    audio = None
    if phone_video:
        sidecar = json.loads(sidecar_path.read_text())
        offset = -float(sidecar["firstFrameLogSec"])
        print(f"phone recording: offset {offset:.3f} s from {sidecar_path.name} (exact; not refined)")
    elif args.offset is not None:
        offset = args.offset
        print(f"offset {offset:.3f} s (given)")
    else:
        audio = read_audio(video)
        if float(np.abs(audio).max()) < 1e-4:
            print("The video's audio is silent: aligning by the marks and the app's peaks instead (less independent).")
            audio = None
            offset, best, second = align_by_peaks(marks_v, [p["t"] for p in peaks], t0, t1, video_duration(video))
            print(
                f"offset {offset:.3f} s: {best:.0f} of {len(marks_v)} marks within 50 ms of a peak; "
                f"best elsewhere (more than 0.4 s away) {second:.0f}"
            )
            if best < 1.5 * second:
                print("WARNING: the best offset is not clearly better than another: check it, or pass --offset")
    if not phone_video and args.offset is None and audio is not None:
        starts = find_pair(audio, START_HZ[0], START_HZ[1], 0.15)
        ends = find_pair(audio, END_HZ[0], END_HZ[1], 0.4)
        if not starts:
            raise SystemExit("No start tone heard in the second camera's audio: move it closer, or pass --offset")
        # A start and an end one round apart is the round; else take the best start.
        best_pair = None
        for s_t, sc in starts:
            for e_t, ec in ends:
                if abs((e_t - s_t) - span) < 1.0 and (best_pair is None or sc * ec > best_pair[2]):
                    best_pair = (s_t, e_t, sc * ec)
        if best_pair is not None:
            drift = (best_pair[1] - best_pair[0]) - span
            offset = best_pair[0] - t0
            print(
                f"tones: start at {best_pair[0]:.3f} s, end at {best_pair[1]:.3f} s of the video; "
                f"end minus start {best_pair[1] - best_pair[0]:.2f} s (the log runs about 0.4 s past the end tone, "
                f"so {drift * 1000:+.0f} ms against its {span:.1f} s span is expected)"
            )
        else:
            offset = starts[0][0] - t0
            print(f"tones: start at {starts[0][0]:.3f} s of the video (no matching end tone found)")
        print(f"coarse offset {offset:.3f} s")

    marks = [m - offset for m in marks_v]  # in log time
    found = [p["t"] for p in peaks]
    if not phone_video:
        # Refine: the offset within +-0.12 s that minimizes the median |dt| of the matched pairs. Less than half the
        # time between throws (about 0.3 s): a wider search can slip to the neighboring throw and match every mark to it.
        best_shift, best_med = 0.0, 1e9
        for shift in np.arange(-0.12, 0.1201, 0.005):
            pairs = match([m + shift for m in marks], found, MATCH_GATE_SEC)
            if len(pairs) >= 0.5 * len(marks):
                med = float(np.median([abs(m - p) for m, p in pairs]))
                if med < best_med:
                    best_shift, best_med = float(shift), med
        marks = [m + best_shift for m in marks]
        print(f"refined by {best_shift * 1000:+.0f} ms (audio output latency and frame timing); median |dt| {best_med * 1000:.0f} ms")

    # Positions count only on the phone's own video, and only when it is the log's frame size.
    near = None
    diameter_px = float("nan")
    mark_xy: dict[float, list[tuple[float, float]]] = {}
    peak_xy: dict[float, list[tuple[float, float]]] = {}
    if phone_video:
        size = (marks_file.get("videoWidthPx"), marks_file.get("videoHeightPx"))
        if size != (log["meta"]["widthPx"], log["meta"]["heightPx"]):
            print(f"marks are on a {size[0]}x{size[1]} video, the log is {log['meta']['widthPx']}x{log['meta']['heightPx']}: time only")
        else:
            for p in marks_file["peaks"]:
                mark_xy.setdefault(p["tSec"] - offset, []).append((p["xPx"], p["yPx"]))
            for p in peaks:
                peak_xy.setdefault(p["t"], []).append((p["x"], p["y"]))
            diameter_px = median_ball_diameter(records, min(marks), max(marks))
            gate_px = 2.5 * diameter_px

            def near(m: float, p: float) -> bool:
                return dist_px(m, p) <= gate_px

    def dist_px(m: float, p: float) -> float:
        return min(float(np.hypot(a[0] - b[0], a[1] - b[1])) for a in mark_xy[m] for b in peak_xy[p])

    # Marks outside the round (the countdown, after the end tones) have no peaks to match: leave them out.
    outside = [m for m in marks if not (t0 - 0.1 <= m <= t1 + 0.1)]
    if outside:
        marks = [m for m in marks if t0 - 0.1 <= m <= t1 + 0.1]
        print(f"{len(outside)} marks lie outside the round ({t1 - t0:.1f} s) and are left out")
    if not marks:
        raise SystemExit("No marks fall inside the round: check the offset")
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
            near = [r for r in rej if r.get("apexSec") is not None and abs(r["apexSec"] - m) <= 0.2]
            near += [r for r in rej if r["reason"] in ("trackEnded", "fitsLost") and abs(r["nowSec"] - m) <= 0.4]
            key = min(near, key=lambda r: abs((r.get("apexSec") or r["nowSec"]) - m))["reason"] if near else "none logged"
            by_reason.setdefault(key, []).append(m)
        print("\nmissed marks, by the reason the peak detector logged near them (\"none logged\": no active fitted track):")
        for key, ts in sorted(by_reason.items(), key=lambda kv: -len(kv[1])):
            print(f"  {key:16s} {len(ts):3d}  {' '.join(f'{t:.1f}' for t in ts)}")
    print("(log time, s; check a few against the video before trusting the number)")


if __name__ == "__main__":
    sys.exit(main())
