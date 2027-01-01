"""Check a clip's labels before scoring with them (same check as web/src/labeler/labelCheck.ts).

Reports `unknown` boxes (an unlit LED ball, or a box never given its color) and frames with more
boxes than the clip has balls (a stray or double box). The ball count is the clip name's `4b` in
`..._M1_plain_4b_01.mp4`, 3 for older clips. CLAUDE.md: always tell the user what this prints.
"""

from __future__ import annotations

import re

LISTED = 8


def ball_count_of_clip(clip: str, fallback: int = 3) -> int:
    m = re.search(r"_(\d)b_", clip)
    n = int(m.group(1)) if m else 0
    return n if n >= 1 else fallback


def check_labels(frames: list[dict], balls: int) -> dict:
    unknown_boxes = 0
    unknown_frames: list[float] = []
    over_frames: list[tuple[float, int]] = []
    for f in frames:
        unknown = sum(1 for b in f["boxes"] if b["ball"] == "unknown")
        if unknown:
            unknown_boxes += unknown
            unknown_frames.append(f["tSec"])
        if len(f["boxes"]) > balls:
            over_frames.append((f["tSec"], len(f["boxes"])))
    return {
        "balls": balls,
        "frames": len(frames),
        "unknown_boxes": unknown_boxes,
        "unknown_frames": unknown_frames,
        "over_frames": over_frames,
    }


def _at(items: list[str]) -> str:
    return ", ".join(items[:LISTED]) + (", ..." if len(items) > LISTED else "")


def label_check_lines(check: dict) -> list[str]:
    lines = []
    if check["unknown_boxes"]:
        lines.append(
            f"label check: {check['unknown_boxes']} unknown box(es) in {len(check['unknown_frames'])} frame(s), "
            f"at {_at([f'{t:.2f} s' for t in check['unknown_frames']])}"
        )
    if check["over_frames"]:
        lines.append(
            f"label check: {len(check['over_frames'])} frame(s) with more than {check['balls']} boxes, "
            f"at {_at([f'{t:.2f} s ({n})' for t, n in check['over_frames']])}"
        )
    if not lines:
        lines.append(
            f"label check: ok, no unknown boxes and no frame with more than {check['balls']} boxes "
            f"({check['frames']} frames)"
        )
    return lines
