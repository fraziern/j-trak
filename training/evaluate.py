"""Scores ball models on held-out and test-only clips (SPEC 4.3).

Each model finds balls in every labeled frame of each clip, scored as in
experiments/detector_inputs.py: score >= 0.25, IoU >= 0.5, one box per ball whatever its
class. Prints per clip and model the detection scores (recall, precision, center error,
colors ignored) and, apart from them, color naming over the balls labeled red, green or
blue (per color: found, named right, and what they were called), and writes both to
fixtures-private/runs/eval-<name>.json. Pretrained COCO models are limited
to "sports ball", the class the app uses before fine-tuning.

Which head is scored matters (2026-12-22): YOLO26 has a one-to-many head (needs NMS) and a
one-to-one, NMS-free head, and on hard clips the one-to-one head finds far fewer balls. A
`.pt` is scored with the one-to-many head plus NMS, which is what train.py exports since
then (raw layout, NMS in the apps). To score exactly what an app ships, give the exported
`.onnx`: an older end-to-end export (output [1, 300, 6]) runs the one-to-one head, as the
apps do. Each model's line in the output names its head.

    python training/evaluate.py --clip A2=_A2_ --clip G3=_G3_ \\
        --model pretrained=training/weights/yolo26n.pt \\
        --model ball=fixtures-private/runs/ball-color-h1-g4/weights/best.pt \\
        --model shipped=public/models/ball-416.onnx
"""

from __future__ import annotations

import argparse
import json
import os
import sys
from pathlib import Path

os.environ["YOLO_OFFLINE"] = "1"  # before ultralytics is imported: no analytics, no downloads
os.environ["YOLO_AUTOINSTALL"] = "false"  # loading an .onnx must not pip-install onnxruntime-gpu

TRAINING = Path(__file__).resolve().parent
sys.path.append(str(TRAINING / "experiments"))
import detector_inputs as di  # noqa: E402  (same scoring as the detector-input experiment)
from label_check import ball_count_of_clip, check_labels, label_check_lines  # noqa: E402

COCO_SPORTS_BALL = 32


class SportsBallOnly:
    """A COCO-pretrained model limited to 'sports ball'."""

    def __init__(self, model) -> None:
        self.model = model

    def predict(self, *args, **kwargs):
        return self.model.predict(*args, classes=[COCO_SPORTS_BALL], **kwargs)


def head_of(path: Path) -> str:
    """Which detection head a model file is scored with (see the module docstring)."""
    if path.suffix != ".onnx":
        return "one-to-many head + NMS (.pt)"
    import onnx

    dims = [d.dim_value for d in onnx.load(path, load_external_data=False).graph.output[0].type.tensor_type.shape.dim]
    return "one-to-one head, NMS-free (end-to-end .onnx)" if dims[-1] == 6 else "one-to-many head + NMS (raw .onnx)"


def is_coco(names: dict[int, str]) -> bool:
    """A COCO-pretrained model (class 32 is 'sports ball'), not one of our ball models."""
    return names.get(COCO_SPORTS_BALL) == "sports ball"


def color_summary(confusion: list[list[int]], classes: list[str] | None = None) -> dict:
    """Color naming apart from detection, over balls labeled with a color (every class but unknown).

    `confusion` is detector_inputs.evaluate()'s: a row per labeled class, a column per
    predicted class, then missed. Balls labeled 'unknown' have no true color, so they count
    toward detection only. `classes` defaults to the labeler's list. found_acc: of the balls found, the share named right;
    right_recall: of all the balls, the share both found and named right.
    """
    classes = classes if classes is not None else di.COLOR_CLASSES
    columns = [*classes, "missed"]
    per_color = {}
    for i, name in enumerate(classes):
        if name == "unknown":
            continue
        row = dict(zip(columns, confusion[i]))
        labeled = sum(row.values())
        found = labeled - row["missed"]
        per_color[name] = {
            "labeled": labeled,
            "found": found,
            "right": row[name],
            "recall": found / labeled if labeled else None,
            "found_acc": row[name] / found if found else None,
            "right_recall": row[name] / labeled if labeled else None,
            "called": row,
        }
    labeled, found, right = (sum(c[k] for c in per_color.values()) for k in ("labeled", "found", "right"))
    return {
        "labeled": labeled,
        "found": found,
        "right": right,
        "recall": found / labeled if labeled else None,
        "found_acc": right / found if found else None,
        "right_recall": right / labeled if labeled else None,
        "per_color": per_color,
    }


def share(value: float | None) -> str:
    return "–" if value is None else f"{value:.3f}"


def color_lines(summary: dict, classes: list[str] | None = None) -> list[str]:
    """The per-color table printed under a color model's detection line."""
    classes = classes if classes is not None else di.COLOR_CLASSES
    lines = [
        f"    color    labeled  found  named right  of found  of labeled | called: "
        f"{'  '.join(classes)}"
    ]
    for name, c in [*summary["per_color"].items(), ("all", summary)]:
        line = (
            f"    {name:7} {c['labeled']:8} {c['found']:6} {c['right']:12}  "
            f"{share(c['found_acc']):>8}  {share(c['right_recall']):>10}"
        )
        if "called" in c:
            line += " | " + "  ".join(f"{c['called'][k]:{len(k)}}" for k in classes)
        lines.append(line)
    return lines


def pair(text: str) -> tuple[str, str]:
    name, sep, value = text.partition("=")
    if not sep or not name or not value:
        raise argparse.ArgumentTypeError(f"expected name=value, got {text!r}")
    return name, value


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--clip", type=pair, action="append", required=True, help="name=clip-name substring")
    parser.add_argument("--model", type=pair, action="append", required=True, help="name=path to a .pt or an exported .onnx")
    parser.add_argument(
        "--imgsz", type=int, default=416, help="input size for every --model; score models trained at other sizes in separate runs"
    )
    parser.add_argument("--device", default=None)
    parser.add_argument("--name", default="latest", help="output: fixtures-private/runs/eval-<name>.json")
    args = parser.parse_args()

    from ultralytics import YOLO

    models = {}
    for name, path in args.model:
        resolved = Path(path).resolve()
        model = YOLO(str(resolved), task="detect")
        # Our ball models name colors; a COCO model is held to 'sports ball'.
        models[name] = SportsBallOnly(model) if is_coco(model.names) else model
        print(f"model {name}: {resolved.name}, {head_of(resolved)}")

    results: dict[str, dict] = {}
    for clip_name, sub in args.clip:
        samples = di.val_samples("color-416", [sub])
        if not samples:
            print(f"no labeled frames in a clip matching {sub!r}", file=sys.stderr)
            return 2
        balls = sum(len(s["truth"]) for s in samples)
        for label_file in sorted(di.LABELS.glob("*.json")):
            data = json.loads(label_file.read_text(encoding="utf-8"))
            if sub in data["clip"] and data["frames"]:
                check = check_labels(data["frames"], ball_count_of_clip(data["clip"]))
                print(f"{clip_name} ({data['clip']}):")
                print("\n".join("  " + line for line in label_check_lines(check)), flush=True)
        for model_name, model in models.items():
            r = di.evaluate(model, samples, args.imgsz, args.device)
            confusion = r.pop("confusion")
            if isinstance(model, SportsBallOnly):
                r["color_acc"] = None  # its class ids aren't colors
                r["color"] = None
            else:
                r["color"] = color_summary(confusion)
            results[f"{clip_name} | {model_name}"] = {"frames": len(samples), "balls": balls, **r}
            color = share(r["color"]["found_acc"] if r["color"] else None)
            print(
                f"{clip_name:14} {len(samples):3} frames {balls:3} balls | {model_name:24} "
                f"recall {r['recall']:.3f}  precision {r['precision']:.3f}  "
                f"(tp {r['tp']}, fp {r['fp']}, fn {r['fn']})  center {r['center_err_px']:.1f} px  "
                f"color {color}",
                flush=True,
            )
            if r["color"]:
                print("\n".join(color_lines(r["color"])), flush=True)
    out = di.FIXTURES / "runs" / f"eval-{args.name}.json"
    out.parent.mkdir(parents=True, exist_ok=True)
    out.write_text(json.dumps(results, indent=1), encoding="utf-8")
    print(f"wrote {out}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
