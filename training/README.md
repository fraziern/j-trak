# training/

Python tooling for the detector: ONNX export, the ball dataset and fine-tuning (M4). Nothing here ships to the browser except the `.onnx` files it writes to `shared/models/`.

## Setup

Python 3.10 or newer (developed and tested on 3.12). Any env works (venv, conda); `python` below means that env's interpreter.

```bash
python -m pip install -r training/requirements.txt
```

On Windows, onnxruntime ≥ 1.2x crashes on `import` (segfault, no message) if the env ships an old MSVC runtime (`msvcp140.dll` < 14.40). Fix in a conda env: `conda install -n <env> "vc14_runtime>=14.40"`; elsewhere, install the current Microsoft Visual C++ Redistributable.

### GPU training (optional)

On **Windows**, `pip install -r training/requirements.txt` gets the CPU-only PyTorch from PyPI (`torch.__version__` ends in `+cpu`). Training works on it, just slowly. With an NVIDIA GPU, replace torch and torchvision with a CUDA build from PyTorch's own index:

1. `python -m pip show torch torchvision` gives the installed versions; keep them.
2. `nvidia-smi` shows the highest CUDA version the driver supports. Pick a CUDA tag at or below it that PyTorch publishes for that torch version (e.g. `cu132` is CUDA 13.2; not every tag exists for every version: `pip install --dry-run` with the pins below tells you).
3. Install with the tag in all three places (here `cu132`):

```bash
python -m pip install --force-reinstall --no-deps "torch==<torch-version>+cu132" "torchvision==<torchvision-version>+cu132" --index-url https://download.pytorch.org/whl/cu132
python -c "import torch; print(torch.__version__, torch.cuda.is_available())"
```

`--no-deps` is safe on Windows, where the CUDA wheels bundle their CUDA libraries. On x86-64 Linux, PyPI's torch already includes CUDA; if you install from PyTorch's index there, leave out `--no-deps` (those wheels depend on `nvidia-*` packages).

`train.py` then uses the GPU automatically (Ultralytics' banner shows `CUDA:0`); the ONNX export still runs on the CPU. **License:** PyTorch itself is BSD-3, but every CUDA build of it comes with NVIDIA's CUDA libraries (cuBLAS, cuDNN, ...), proprietary but redistributable under NVIDIA's license terms (the CUDA EULA and cuDNN's license agreement). That includes PyPI's default torch on x86-64 Linux, which pulls them in as `nvidia-*` packages; for a proprietary-free install there, use PyTorch's CPU index (`--index-url https://download.pytorch.org/whl/cpu`). PyPI's torch for Windows (CPU-only) and macOS (CPU, or Apple GPU via MPS) has no CUDA and is free of them. Either way they're a local training tool only: nothing from them ships to the browser or into the repo, and the trained weights aren't affected. Don't add a CUDA index URL to `requirements.txt`: the right CUDA tag depends on each machine's driver (step 2), the index has no macOS builds, and on Windows it would add a multi-GB download for machines without an NVIDIA GPU.

## Export (SPEC step 1.1)

```bash
python training/export.py        # yolo11n + yolo26n at 320 and 416
python training/smoke_test.py    # onnxruntime run on a sample image
```

`export.py` downloads the official COCO-pretrained `.pt` weights into `training/weights/` (gitignored) and writes `shared/models/<model>-<imgsz>.onnx`. Settings: opset 17, static batch 1, fp32, no onnxslim (it segfaulted on Windows; ORT optimizes the graph at load anyway).

The `.onnx` files are **not committed** (~10 MB each, and reproducible from this script). Run `export.py` after cloning.

## Model I/O

All models take `images`: `float32 [1, 3, S, S]`, RGB, values 0–1, letterboxed to S×S with gray (114/255) padding. S is 320 or 416.

| File               | Output `output0` | Layout                                                                                 | Needs NMS          |
| ------------------ | ---------------- | -------------------------------------------------------------------------------------- | ------------------ |
| `yolo11n-320.onnx` | `[1, 84, 2100]`  | per anchor (column): `cx, cy, w, h` (input px), then 80 class scores (already sigmoid) | yes                |
| `yolo11n-416.onnx` | `[1, 84, 3549]`  | as above                                                                               | yes                |
| `yolo26n-320.onnx` | `[1, 300, 6]`    | per row: `x1, y1, x2, y2` (input px), `score`, `class`; unused rows have score ≈ 0     | no (NMS-free head) |
| `yolo26n-416.onnx` | `[1, 300, 6]`    | as above                                                                               | no                 |

Anchor counts: S²/8² + S²/16² + S²/32² (2100 at 320, 3549 at 416). Box coordinates are in letterboxed input pixels; undo the letterbox (subtract padding, divide by scale) to get video pixels. COCO class 32 is `sports ball`; class 0 is `person`.

Smoke-test results on Ultralytics' `bus.jpg` (score ≥ 0.25): every model finds the people in the image. YOLO11 gives 42–45 raw candidates before NMS (32–35 of them `person`); YOLO26 gives 5–6 final detections (4–5 `person`). Boxes are checked to lie inside the input.

## Dataset (SPEC step 4.1)

Ball labels come from the dev-only labeler: run `npm run dev` (from `web/`) and open `/labeler.html`. Accepted frames are saved in `fixtures-private/labels/` (one JSON per clip plus the frame JPEGs). Build the YOLO dataset from them:

```bash
<python> training/build_dataset.py --val A2 --preview 12
```

This writes `fixtures-private/datasets/ball/` (`images/`, `labels/`, `data.yaml`; classes below). Clips whose name contains a `--val` substring form the validation split, so neighboring frames never land on both sides. Clips in `fixtures-private/test/` (and any matching an ad hoc `--exclude` substring) go in neither split: the test-only clips (G1–G3; G4 is for training) must not train the model, and putting them in `--val` would still let them pick its checkpoint. Substrings match anywhere in the clip file name, case-sensitive: `_G` would catch every G shot, G4 included, hence one `--exclude` per test clip; a clip matching both `--val` and `--exclude` is an error. `experiments/detector_inputs.py` takes the same `--exclude` and shares the rule (`split_of`/`check_split`, tested by `python -m pytest training`); an `--exclude` that matches no clip prints a note, so a typo doesn't quietly train on test clips. `--preview N` saves N images with the boxes drawn, to check they sit on the balls. All of it stays in `fixtures-private/` (gitignored, SPEC D12).

## Fine-tune (SPEC step 4.3)

```bash
<python> training/build_dataset.py --val A2
<python> training/train.py                 # YOLO26n, 100 epochs at 416 (stops early after 30 without improvement)
```

`build_dataset.py` writes one class per ball identity, in the labeler's order: the list in `shared/ballClasses.json`: 0 red, 1 green, 2 blue, 3 unknown (an unlit LED ball, or any other color), 4 purple, 5 white, 6 lightblue (plain balls take their own color; only append to the list, so earlier class ids and labels keep their meaning); `--classes ball` writes a single `ball` class instead (SPEC 4.3 chose the colors). `train.py` fine-tunes the COCO-pretrained YOLO26n on whichever classes the dataset has, prints the val split's precision, recall and mAP, and exports the best weights to `fixtures-private/models/ball-416.onnx` (same input as `yolo26n-416.onnx`; since 2026-12-22 the raw one-to-many output `[1, 4 + classes, 3549]`, `[1, 11, 3549]` for the 7 classes, which needs NMS like YOLO11's: the apps decode it and run NMS; see **Which head ships** below) plus `ball-416.json` with the class names, which the labeler reads to color its suggestions. The run itself (`best.pt`, plots, `results.csv`) is in `fixtures-private/runs/<name>/`. Both stay in `fixtures-private/` because the weights are trained on private footage; publishing them is step 4.4.

Ultralytics runs with `YOLO_OFFLINE=1`, so it sends no usage analytics and downloads no weights (Ultralytics still fetches its plot font, Arial.ttf, once into its settings folder if it's missing; no frames are sent); run `export.py` once first so `training/weights/yolo26n.pt` exists. If the val split is empty, it validates on the training frames and warns that the metrics overstate the model: fine for a first trial, not for 4.3's result. On a CPU (Ryzen 9 5900HS) an epoch takes about 0.13 s per training frame at 416 (109 frames: ~14 s per epoch, 24 min for 100 epochs); on a laptop RTX 3070, also at 416 with 109 frames, an epoch takes ~3 s after ~15 s of startup (about 5 min for 100 epochs).

**Which head ships (2026-12-22).** YOLO26 has two detection heads: a one-to-many head that needs NMS, and a one-to-one head that is NMS-free (the "end-to-end" export, `[1, 300, 6]`). Ultralytics predicts with the one-to-many head when given a `.pt`, so `evaluate.py` scored that head, while every model shipped until then was an end-to-end export running the one-to-one head. On hard clips the one-to-one head finds far fewer balls, and that was the whole gap between Python and the phone (the phone's own image path scores within a point of the labeler JPEGs). On the same `white2-s1` weights, dark-shirt clip: one-to-one 70.3%, one-to-many 94.6%; over 19 clips 94.1% / 98.7% → 96.3% / 98.4% recall / precision. `train.py` therefore exports the raw one-to-many head (`end2end=False`); the web and Android postprocess already decode it and run NMS (score ≥ 0.25, per-class IoU 0.7, then the cross-class merge), at no measurable cost on the Fold (post 1.6 ms either way). `evaluate.py` takes an exported `.onnx` too (`--model shipped=shared/models/ball-416.onnx`) and prints which head each model runs, so a model can be scored exactly as shipped. `ball-320` and `ball-outdoor-*` are still end-to-end exports.

`evaluate.py` runs every `--model` at its one `--imgsz` (default 416), so score a model trained at another size in its own run, e.g. `--imgsz 320 --model ball-320=fixtures-private/runs/ball-color-h1-g4-320/weights/best.pt`.

Options: `--epochs`, `--patience`, `--imgsz` (train and export size), `--batch`, `--device` (`cpu`, `0`), `--name` (run folder), `--base` (another `.pt` in `training/weights/`), `--seed` (default 0; train a second seed to tell a real change from run-to-run noise).

### Evaluate (SPEC step 4.3)

```bash
<python> training/evaluate.py --name 4.3   --clip A2=_A2_ --clip G1-farther=_G1_lights-on_01 --clip G1-closer=_G1_lights-on_02 --clip G2=_G2_ --clip G3=_G3_   --model pretrained=training/weights/yolo26n.pt   --model a-e=fixtures-private/runs/ball-color/weights/best.pt   --model h1=fixtures-private/runs/ball-color-h1/weights/best.pt   --model h1-g4=fixtures-private/runs/ball-color-h1-g4/weights/best.pt
```

Scores each model on every labeled frame of each clip (score ≥ 0.25, IoU ≥ 0.5, one box per ball whatever its class; the same scoring as `experiments/detector_inputs.py`) and writes `fixtures-private/runs/eval-<name>.json`; the table below is `eval-4.3.json` from this command (runs `ball-color`, `ball-color-h1`, `ball-color-h1-g4`). A COCO-pretrained model is held to its `sports ball` class. Recall and precision ignore color; for a color model a table under each line (and `color` in the JSON) scores naming separately, over the balls labeled red, green or blue: how many were found, the share named right of those found and of all labeled, and what each color was called. Balls labeled `unknown` count toward detection only.

**Results (2026-12-01).** Recall / precision, at 416. A2 is the val clip; G1–G3 are test-only (never trained on or used to pick a checkpoint), filmed on the Insta360 Link in another room, while training was the phone in the A–E room plus H1 and G4 below.

| Clip (balls)                     | Pretrained YOLO26n | Color model, A–E only | + H1 (empty, bookshelf wall) | **+ H1 + G4 (balls, bookshelf wall)** |
| -------------------------------- | ------------------ | --------------------- | ---------------------------- | ------------------------------------- |
| A2 (108)                         | 0.000 / –          | 0.907 / 0.990         | 0.907 / 0.990                | **0.907 / 0.990**                     |
| G1 farther, onewheel wall (106)  | 0.000 / –          | 1.000 / 1.000         | 1.000 / 1.000                | **1.000 / 1.000**                     |
| G1 closer, onewheel wall (72)    | 0.069 / 1.000      | 0.819 / 0.797         | 0.778 / 0.824                | **0.972 / 0.933**                     |
| G2 tilted up, onewheel wall (99) | 0.000 / –          | 1.000 / 0.971         | 1.000 / 1.000                | **1.000 / 1.000**                     |
| G3 bookshelf wall (93)           | 0.000 / –          | 0.925 / 0.915         | 0.269 / 0.862                | **1.000 / 0.939**                     |

The last model (`runs/ball-color-h1-g4`) was the best of these (the shipped weights are its F1 retrain, below); it names the color right for 100% of the balls it finds on every clip, and its median center error is 1.6–3.3 px. **Lesson:** empty frames must come from a place that also has ball frames in training. H1 alone (all empty, all at the bookshelf wall) taught the model that wall means no balls, and G3 at the same wall fell to 27% recall; adding G4 (balls, same wall, with backlights left unboxed) fixed it. A second empty clip at the onewheel wall (`H1_lights-dim_02`) is labeled but kept out of training (`--exclude _H1_lights-dim_02` in the commands above) until that wall has ball frames in training too.

**F1 (clothing false positive, 2026-12-01).** The model drew a fourth box on a light patch of a shirt. `20261201_F1_lights-on_01.mp4` (cascade in that shirt at the bookshelf wall; 52 labeled frames with the patch left unboxed) was added to training with the same build command (`runs/ball-color-f1`, `runs/ball-color-f1-320`; the earlier models are in `fixtures-private/models/backup/pre-f1-20261201/`). Recall / precision, h1-g4 → f1, at each model's own size (`evaluate.py --name f1-416` and `f1-320`):

| Clip          | 416                               | 320                               |
| ------------- | --------------------------------- | --------------------------------- |
| A2 (val)      | 0.907 / 0.990 → 0.898 / 0.980     | 0.917 / 0.990 → 0.917 / 0.990     |
| G1 farther    | 1.000 / 1.000 → same              | 1.000 / 0.991 → same              |
| G1 closer     | 0.972 / 0.933 → 0.986 / 0.947     | 0.944 / 0.958 → 0.972 / 0.986     |
| G2            | 1.000 / 1.000 → same              | 1.000 / 1.000 → same              |
| G3 (held out) | 1.000 / 0.939 → **1.000 / 1.000** | 1.000 / 0.969 → **1.000 / 1.000** |

G3's false boxes drop from 6 to 0 (416) and from 3 to 0 (320) with no recall lost there; the only loss is one ball on A2 at 416. The F1 models (`ball-color-f1`, `ball-color-f1-320`) are the ones to ship. Their color accuracy is 0.990–1.000.

**Shipped models against pretrained (SPEC 4.4, 2026-12-05).** `evaluate.py --name 4.4-416` (and `--imgsz 320 --name 4.4-320`) with `--model pretrained=training/weights/yolo26n.pt` and `--model shipped=fixtures-private/runs/ball-color-f1/weights/best.pt` (`ball-color-f1-320` at 320) over the five clips above. Recall / precision:

| Clip       | Pretrained 416 | Shipped `ball-416` | Pretrained 320 | Shipped `ball-320` |
| ---------- | -------------- | ------------------ | -------------- | ------------------ |
| A2 (val)   | 0.000 / –      | 0.898 / 0.980      | 0.000 / –      | 0.917 / 0.990      |
| G1 farther | 0.000 / –      | 1.000 / 1.000      | 0.000 / –      | 1.000 / 0.991      |
| G1 closer  | 0.069 / 1.000  | 0.986 / 0.947      | 0.056 / 1.000  | 0.972 / 0.986      |
| G2         | 0.000 / –      | 1.000 / 1.000      | 0.000 / –      | 1.000 / 1.000      |
| G3         | 0.000 / –      | 1.000 / 1.000      | 0.000 / –      | 1.000 / 1.000      |

**Overcast outdoors (J1, 2026-12-05).** Two phone clips against a brick wall, LEDs on. `_02` (76 frames) was added to training (`runs/ball-color-j1`, `runs/ball-color-j1-320`) and `_01` (51 frames, labeled without model suggestions) is test-only, so **add `--exclude _J1_overcast_01` to the build commands above**. Shipped (F1) → J1 models on `_01`:

| `_01`                 | 416           | 320           |
| --------------------- | ------------- | ------------- |
| Recall                | 0.797 → 0.987 | 0.876 → 0.980 |
| Precision             | 0.792 → 0.744 | 0.705 → 0.987 |
| Color, of balls found | 0.566 → 0.987 | 0.761 → 0.980 |

51 of the 416 model's 52 false boxes are the end of a downspout, which is not in `_02`'s framing. Indoors (A2, G1–G3) most scores are unchanged; the drops are G1 closer (416 recall 0.986 → 0.944, 320 precision 0.986 → 0.908) and 320 color on A2 (0.990 → 0.970) and G1 farther (1.000 → 0.981). Both J1 clips share one place and session, so this says little about other outdoor scenes. **The J1 models are an alternative, `ball-outdoor-416` and `ball-outdoor-320` in `shared/models/` (2026-12-06, user decision, SPEC D14):** the default stays the F1 models, since indoor performance comes first and the J1 models lose a little on some indoor clips. Recall / precision, F1 models → J1 models, with the right color of the balls found in brackets, at each model's own size (K1 is a second indoor clip, labeled without model suggestions as test-only, `--exclude _K1_`):

| Clip        | 416 F1 → J1                                   | 320 F1 → J1                                   |
| ----------- | --------------------------------------------- | --------------------------------------------- |
| A2 (val)    | 0.898 / 0.980 → 0.907 / 0.990 (0.990 → 0.990) | 0.917 / 0.990 → 0.917 / 0.990 (0.990 → 0.970) |
| G1 farther  | 1.000 / 1.000 → same (1.000 → 1.000)          | 1.000 / 0.991 → 1.000 / 1.000 (1.000 → 0.981) |
| G1 closer   | 0.986 / 0.947 → 0.944 / 0.986 (1.000 → 1.000) | 0.972 / 0.986 → 0.958 / 0.908 (1.000 → 1.000) |
| G2          | 1.000 / 1.000 → same (1.000 → 1.000)          | 1.000 / 1.000 → same (1.000 → 1.000)          |
| G3          | 1.000 / 1.000 → same (1.000 → 1.000)          | 1.000 / 1.000 → 1.000 / 1.000 (1.000 → 1.000) |
| J1 `_01`    | 0.797 / 0.792 → 0.987 / 0.744 (0.566 → 0.987) | 0.876 / 0.705 → 0.980 / 0.987 (0.761 → 0.980) |
| K1 (indoor) | 0.993 / 0.993 → 0.993 / 1.000 (0.980 → 0.993) | 0.980 / 0.993 → 0.987 / 1.000 (1.000 → 1.000) |

The J1 `_01` precision of 0.744 at 416 is the end of a downspout boxed as a green ball in every frame that shows it (51 of 52 false boxes); without those it is 0.99. The regressions are small counts: G1 closer 416 misses 4 of 72 balls (was 1), and 320 has 7 false boxes (was 1).

**Throw peaks (live logs, `eval:peaks`, user runs 2026-12-06).** Peaks matched of 50 marks, J1 `_01` overcast and K1 indoor; the full table and the experiments that did not help are in SPEC 3.9.

| Setup                           | J1 overcast | K1 indoor |
| ------------------------------- | ----------- | --------- |
| Shipped F1 `ball-416`           | 17          | 50        |
| J1 `ball-416`                   | 35          | 50        |
| J1 `ball-416`, color search off | 47          | 49        |

Peak scores are only stored in each run's own track log (saved to your Downloads folder by **Save track log**) and in `fixtures-private/eval/peaks-<clip>.json`, which holds the last saved run per clip, not a history.

### Default `ball-416` replaced by the M7 model (2026-12-09)

The shipped `ball-416` is now the `m1-55550` fine-tune (7 classes: red, green, blue, unknown, purple, white, lightblue; trained on all `train/` clips including the plain-ball M1 clips). `ball-320` (the WASM fallback) and the outdoor models are unchanged and still have 4 classes. `eval:detections --rate 0.25`, recall / precision, published F1 `ball-416` → M7:

| Clip                   | Recall      | Precision   |
| ---------------------- | ----------- | ----------- |
| G1 `_01`               | 100 → 100   | 99.1 → 100  |
| G1 `_02`               | 100 → 97.2  | 96.0 → 97.2 |
| G2                     | 100 → 100   | 100 → 100   |
| G3                     | 100 → 100   | 100 → 98.9  |
| K1                     | 98.7 → 99.3 | 100 → 97.4  |
| L2                     | 100 → 100   | 99.3 → 98.7 |
| E1 (unlit, train clip) | 100 → 97.3  | 99.3 → 100  |
| A2 (train clip)        | 89.8 → 90.7 | 99.0 → 100  |
| J1 `_01` (overcast)    | 76.5 → 97.4 | 72.2 → 99.3 |

Small indoor losses (G1 `_02` and E1 recall, K1, L2 and G3 precision) were accepted for the overcast gain (one run per cell; D14). Detector time on the RTX 3070 Laptop, WebGPU, 100 frames of G3 (`benchmark.html?trialmodels`, 3 runs each): model 20.6 ms → 22.0 ms, round trip 24.1 ms → 25.6 ms (41 → 39 detections/s). Peak recall with it (3 headless runs, `--trial`): L2 50, K1 49.7, J1 49.3, G3 49.7 of 50 (SPEC 3.9).

### Default `ball-416` retrained with `M1_plain_4b_07` (2026-12-09)

The shipped `ball-416` became `m1-07` (`runs/ball-color-m1-07`): the `m1-55550` recipe (fine-tuned from `yolo26n-m1draft`, 100 epochs at 416, `--val A2`) plus the 60 labeled frames of `20261209_M1_plain_4b_07.mp4` (875 training frames; the previous model is `fixtures-private/models/backup/pre-m1-07-ball-416.onnx`). Same 7 classes. `evaluate.py --name m1-07`, recall / precision, `m1-55550` → `m1-07`:

| Clip                 | Recall      | Precision   | Color       |
| -------------------- | ----------- | ----------- | ----------- |
| `M1_07` (trained on) | 83.1 → 97.2 | 72.2 → 99.5 | 99.4 → 100  |
| G1 `_01`, G2, K1     | unchanged   | unchanged   | unchanged   |
| G1 `_02`             | 97.2 → 97.2 | 94.6 → 89.7 | 100 → 100   |
| G3                   | 100 → 100   | 98.9 → 97.9 | 100 → 100   |
| L2                   | 100 → 100   | 98.7 → 98.0 | 99.3 → 99.3 |
| J1 `_01`             | 98.7 → 98.7 | 98.7 → 99.3 | 98.0 → 98.0 |
| `M1_05`              | 96.9 → 96.4 | 98.9 → 100  | 99.5 → 99.5 |
| `M1_552_02`          | 91.4 → 90.9 | 97.1 → 96.6 | 92.9 → 96.4 |
| `M1_552_06`          | 86.7 → 86.2 | 94.0 → 94.5 | 92.3 → 95.5 |
| A2 (val)             | 90.7 → 90.7 | 99.0 → 98.0 | 99.0 → 99.0 |

Peaks (3 headless `live:round --eval peaks` runs per clip, matched / extra): L2 49.0 / 0.3 → 50 / 0, K1 50 / 0 → 50 / 0, J1 50 / 0.7 → 49.7 / 2.3, G3 51 / 4.7 → 51 / 4.0, A1 45.7 / 1.0 → 45.7 / 1.0; mean error 0.06–0.10 diameters on both. The 4-ball clips were not rerun. The one loss is G1 `_02` precision (about 3 more false boxes of 72 balls). Label check: clean on every clip but `M1_552_06`, which has 1 `unknown` box at 36.71 s (not new).

### Default `ball-416` retrained with the N1 and O1 rooms (2026-12-19)

The shipped `ball-416` is now `n1` (`runs/ball-color-n1`): the `m1-07` recipe plus the labeled frames of `20261219_N1_plain_3b_01.mp4` (60) and `20261219_O1_plain_3b_01.mp4` (59), phone recordings of 3 plain balls (red, blue, purple) in two rooms where the old model tracked poorly (994 training frames; the previous model is `fixtures-private/models/backup/pre-n1-ball-416.onnx`). Same 7 classes. `ball-320` was not retrained. `evaluate.py --name n1`, `m1-07` → `n1`:

| Clip                         | Recall      | Precision   | Color       |
| ---------------------------- | ----------- | ----------- | ----------- |
| `N1_plain_3b_02` (test only) | 65.2 → 96.3 | 77.9 → 98.5 | 100 → 98.5  |
| G1 `_01`, G2                 | unchanged   | unchanged   | unchanged   |
| G1 `_02`                     | 97.2 → 95.8 | 89.7 → 92.0 | 100 → 100   |
| G3                           | 100 → 100   | 97.9 → 97.9 | 100 → 97.8  |
| K1                           | 99.3 → 98.7 | 97.4 → 100  | 100 → 100   |
| L2                           | 100 → 100   | 98.0 → 99.3 | 99.3 → 99.3 |
| J1 `_01`                     | 98.7 → 97.4 | 99.3 → 99.3 | 98.0 → 96.6 |
| `M1_05`                      | 96.4 → 96.4 | 100 → 98.4  | 99.5 → 98.9 |
| `M1_552_02`                  | 90.9 → 90.9 | 96.6 → 97.7 | 96.4 → 95.3 |
| `M1_552_06`                  | 86.2 → 86.7 | 94.5 → 94.0 | 95.5 → 94.9 |
| A2 (val)                     | 90.7 → 90.7 | 98.0 → 99.0 | 99.0 → 98.0 |

On every sixth frame of the juggling in the unlabeled videos, all 3 balls are found in 12 → 85% of frames of `N1_plain_3b_02` and 84 → 94% of a video in a third room that was not trained on. Purple recall with the right name on `N1_plain_3b_02` goes from 16 to 40 of 44.

Peaks (3 headless `live:round --eval peaks` runs per clip, matched / extra; the `m1-07` numbers are from 2026-12-09): L2 50 / 0 → 50 / 0.3, K1 50 / 0 → 50 / 0.3, J1 49.7 / 2.3 → 49.3 / 2.7, G3 51 / 4.0 → 51 / 4.7, A1 45.7 / 1.0 → 45.7 / 1.3; mean error 0.06–0.10 diameters. The 4-ball clips' peaks were not rerun.

Losses: purple is called red more often (`M1_552_06`: 41 → 36 of 48 named right), green on J1 51 → 47 of 51, and a green bag in the third room is boxed as a green ball in 84 → 95% of frames (train on that video to fix it). `N1_plain_3b_02` shares its room and the player's clothes with a training clip, so it does not show how the model does in a new place. Label check: clean on every clip but `M1_552_06`, which has 1 `unknown` box at 36.71 s (not new).

### Default `ball-416` retrained with phone recordings (2026-12-21)

The shipped `ball-416` is now `phone1` (`runs/ball-color-phone1`): the `n1` recipe plus the labeled frames of two rounds the Android app recorded in room 1 (low light, 1280x720 detector frames): `20261220_android-room1-lowlight_phonecam_3b_01.mp4` (84 frames, solid blue shirt) and `20261220_android-room1-lowlight-checkedshirt_phonecam_3b_02.mp4` (67 frames, white-and-blue checked shirt, with the red highlight on the player's head left unboxed). 1145 training frames, A2 as val; the previous model is `fixtures-private/models/backup/pre-phone1-ball-416.onnx`. Same 7 classes. `ball-320` was not retrained. `evaluate.py`, `n1` → `phone1`:

| Clip                                             | Recall      | Precision   |
| ------------------------------------------------ | ----------- | ----------- |
| Second camera, checked shirt (test only, 70 fr.) | 67.3 → 90.3 | 99.2 → 96.7 |
| Phone round, solid shirt (trained on)            | 98.0 → 98.8 | 99.2 → 99.6 |
| Phone round, checked shirt (trained on)          | 91.4 → 98.4 | 91.9 → 100  |
| `N1_plain_3b_02`                                 | 96.3 → 95.6 | 98.5 → 95.6 |
| G1 `_01`, G2                                     | unchanged   | unchanged   |
| G1 `_02`                                         | 95.8 → 97.2 | 92.0 → 87.5 |
| G3                                               | 100 → 100   | 97.9 → 96.9 |
| K1                                               | 98.7 → 99.3 | 100 → 97.4  |
| L2                                               | 100 → 100   | 99.3 → 99.3 |
| J1 `_01`                                         | 97.4 → 98.7 | 99.3 → 99.3 |
| `M1_05`                                          | 96.4 → 95.8 | 98.4 → 77.0 |
| `M1_552_02`                                      | 90.9 → 87.1 | 97.7 → 96.4 |
| `M1_552_06`                                      | 86.7 → 86.2 | 94.0 → 94.5 |
| A2 (val)                                         | 90.7 → 89.8 | 99.0 → 98.0 |

Purple named right: second camera 40 → 62 of 68, solid phone round 65 → 83 of 84. False boxes on the empty dim clip H1: 40 → 29.

On the phone (a recorded 1-minute round in the checked shirt, room 1, compared with the same shirt on `n1` the day before), detector frames with no box of a color: blue 15.9 → 6.8%, purple 19.4 → 6.0%, red 2.7 → 5.1%; frames with 2+ red boxes (the head highlight) 327 → 4; peaks scored as misses 8 → 1, no gaps in the peak sequence.

Peaks (headless `live:round --eval peaks`, 3-6 runs per clip on the same day, matched / extra): L2 50 / 0 → 49.7 / 0.3, K1 49.3 / 0 → 49.4 / 0, J1 49.0 / 3.7 → 47.5 / 0.3 (2 of 6 runs lost one ball for 3-5 s; `n1` loses it for a shorter stretch), G3 51 / 4.7 → 51 / 6.7, A1 45 / 1 → 45.5 / 0.25.

Losses: 52 of the 55 false boxes on `M1_05` are a static yellow object at the bottom-left edge called green (0.32-0.43), and G3 has 2 more extra peaks per run (at 12.06 and 14.82 s); labeling frames from those rooms' training clips should fix both. Label check: clean on every clip but `M1_552_06` (1 `unknown` box at 36.71 s, not new) and the second-camera clip (2 frames with 4 boxes, at 11.83 and 15.83 s).

### Default `ball-416`: backlit by a window, dark jacket (2027-01-01)

The shipped `ball-416` is now `backlit1-s0` (`runs/backlit1-s0`, exported raw). The `white3-s0` recipe plus 68 labeled frames of `20261229_sent-wr77j9vwym_phonecam_3b_01.mp4` (plain red, blue and purple balls, black jacket, a bright window behind the player). 1596 training frames, A2 as val, `--exclude "18-30-27"`, `--base yolo26n-m1draft`; three seeds trained. `-s1` had many more false boxes (51 on H1, 29 on the night clip), and `-s2` found almost nothing in the dark (9.5% and 2.1% recall on two clips). The previous model is `fixtures-private/models/backup/pre-backlit1-ball-416.onnx`. Same 7 classes. `ball-320` was not retrained.

Recall % / false boxes, exported ONNX as the apps decode it (`runs/eval-backlit1-p*.json`), and on the Fold (clip mode, every frame detected):

| Clip                                        | `white3-s0` | `backlit1-s0` | Fold, `white3-s0` | Fold, `backlit1-s0` |
| ------------------------------------------- | ----------- | ------------- | ----------------- | ------------------- |
| Same spot at night, white shirt (test only) | 71.5 / 9    | 84.1 / 10     | 66.9 / 8          | 82.1 / 10           |
| Window, black jacket (trained on), recall   | 63.7        | 94.3          |                   |                     |
| J1 `_01`                                    | 98.0 / 1    | 98.7 / 41     | 98.0 / 1          | 98.7 / 27           |
| `N1_plain_3b_02`                            | 97.8 / 2    | 95.6 / 3      | 97.0 / 2          | 95.6 / 17           |
| `M1_552_06`                                 | 85.6 / 9    | 86.7 / 13     | 86.2 / 9          | 86.2 / 13           |
| `M1_552_02`                                 | 88.2 / 5    | 89.8 / 6      |                   |                     |
| `M1_05`                                     | 96.4 / 4    | 96.9 / 3      |                   |                     |
| G1 `_02`                                    | 94.4 / 4    | 95.8 / 8      |                   |                     |
| Dark shirt, room 1, white (test only)       |             |               | 100 / 0           | 100 / 0             |
| H1 (empty, dim), false boxes                | 26          | 33            | 39                | 41                  |

Recall on the other clips is within about a point. Colors named right on the night clip: 72 → 87% (Fold 72 → 86%); blue in the black-jacket round 0 of 48 → 66 of 67 (trained on).

Peaks on the Fold (matched / extra): night clip 59 / 1 → 60 / 3, J1 50 / 0 with both, `M1_552_06` 33 / 5 → 33 / 4, dark shirt 51 / 0 with both. Web app, `live:round --eval peaks`, 1-3 good runs per clip: night clip 55 and 56 → 60 and 59 of 60 (extra 4 and 2 → 5 and 5); L2, K1, J1, G3 and A1 together 477 → 474 matched of 503, 17 → 19 extra. Some runs of both models failed at "Suggest targets", so most clips have fewer than 3.

Losses: new static false boxes called green, on the end of a white downspout (J1) and on a green cloth beside the player (N1). On the Fold, J1 had no extra peaks and N1 gave the same 93 peaks with both models. Labeling empty frames with such objects may fix them. Live on the Fold, a new daytime round in a black jacket at the same spot (`20270101_android-backlit-window-blackjacket_phonecam_3b_01.mp4`, test only): 65 of 67 marked peaks (97%), no extras; the earlier round on `white3-s0` had 22 of 35 (63%) and 3 extras. Label check: clean on every clip but `M1_552_06` (1 `unknown` box at 36.71 s, not new).

### Earlier default `ball-416`: white on a dark shirt, and light blue (2026-12-23)

The shipped `ball-416` was then `white3-s0` (`runs/white3-s0`, exported raw). The `white2-s1` recipe plus four rounds recorded by the Android app: `20261222_android-room1-darkshirt_phonecam_white_3b_02.mp4` (three white balls, dark shirt, room 1), `20261222_android-breakfast_phonecam_4b_01.mp4` (4 balls at the breakfast table, blue and light blue together), and two empty rooms (`20261222_android-room1_phonecam_empty_01.mp4`, `20261222_android-breakfast_phonecam_empty_01.mp4`, 40 frames each). The light-blue ball had been labeled `blue` in four earlier rounds (the room-1 4-ball, low-light and checked-shirt rounds and the second-camera clip `2026-12-20 18-30-27`); those boxes are now `lightblue` (the webcam clips' blue LED ball stays `blue`). 1528 training frames, A2 as val, `--exclude "18-30-27"`, `--base yolo26n-m1draft`; three seeds trained, `-s0` chosen: the fewest false boxes and the most even on the older clips. `-s1` stopped early, naming light blue right only 36% of the time on the 4-ball breakfast round; `-s2` had the most false boxes. The previous model is `fixtures-private/models/backup/pre-white3-ball-416.onnx`. Same 7 classes.

Recall / precision, exported ONNX as the apps decode it (`runs/eval-white3.json`):

| Clip                                    | `white2-s1`    | `white3-s0`    |
| --------------------------------------- | -------------- | -------------- |
| Dark shirt, room 1, white (test only)   | 95.3 / 98.6    | 100 / 100      |
| Breakfast table, white (test only)      | 95.8 / 100     | 97.9 / 100     |
| Breakfast table, 4 balls (trained on)   | 52.2 / 94.1    | 96.2 / 100     |
| Room 1, 4 balls (trained on, relabeled) | 98.4 / 97.4    | 99.5 / 99.5    |
| `M1_552_02`                             | 89.8 / 96.0    | 88.2 / 97.0    |
| `M1_552_06`                             | 87.3 / 96.9    | 85.6 / 94.5    |
| `M1_05`                                 | 97.4 / 98.9    | 96.4 / 97.9    |
| Test clips and A2 (tp / fp / fn)        | 1832 / 67 / 83 | 1835 / 54 / 80 |

White balls found on the dark shirt are named white 100% of the time (77% before). False boxes on the empty dim clip H1: 38 → 26. The other clips are within about a point. On the Fold (clip mode, every frame detected) the numbers agree within a point: dark shirt 93.2 → 100%, breakfast white 96.5 → 97.9%, `M1_552_06` 5 → 10 false boxes; every marked peak matched on all 9 clips with peak marks, with both models. Web app, `live:round --eval peaks --runs 3` on L2, K1, J1, G3 and A1 in the same session: 743 of 753 peaks matched and 12 extra with both models (all 12 on G3). Label check: clean on every clip but `M1_552_06` (1 `unknown` box at 36.71 s, not new).

### Earlier default `ball-416`: white balls, exported with the one-to-many head (2026-12-22)

The shipped `ball-416` was then `white2-s1` (`runs/white2-s1`), exported raw (`ball-416-raw.onnx` in the run; see **Which head ships** above). The `phone1` recipe plus the labeled frames of two rounds of three white balls recorded by the Android app: `20261221_android-room1_phonecam_white_3b_01.mp4` (room 1, 50 frames) and `20261222_android-breakfast_phonecam_white_3b_01.mp4` (the breakfast table, 50 frames). 1297 training frames, A2 as val, `--exclude "18-30-27"`; three seeds trained (`white2-s0`, `-s1`, `-s2`), `-s1` chosen as the most even on the older clips. The previous model is `fixtures-private/models/backup/pre-white2-ball-416.onnx`. Same 7 classes. `ball-320` was not retrained. Before it, `phone1` named no white ball white (they were called purple, red or unknown), and a first retrain with one white round named white with one seed of two only.

Recall / precision, exported ONNX scored the way the apps decode it (19 clips; `phone1` as shipped, end-to-end):

| Clip                                     | `phone1` (shipped) | `white2-s1` raw |
| ---------------------------------------- | ------------------ | --------------- |
| Dark shirt, room 1, white (test only)    | 78.4 / 100         | 95.3 / 98.6     |
| Breakfast table, white (test only)       | 56.2 / 96.5        | 96.6 / 100      |
| Room 1, white (trained on)               | 64.0 / 97.0        | 99.3 / 100      |
| `M1_552_02`                              | 84.4 / 98.1        | 89.8 / 96.0     |
| `M1_552_06`                              | 84.0 / 96.2        | 87.3 / 96.9     |
| Second camera, checked shirt (test only) | 90.3 / 98.9        | 92.9 / 96.8     |
| `M1_05`                                  | 95.8 / 97.4        | 97.4 / 98.9     |
| All 19 clips                             | 90.7 / 98.5        | 96.3 / 98.4     |

The other clips (G1-G3, K1, N1b, A2, J1, L2, the room-1 solid and checked rounds, the room-1 4-ball round) are within about a point. White balls found are named white on every white clip but the dark shirt, where 68% are (the rest purple or red: a dark background is new to the model; more data needed). Purple named right on `M1_552_06` drops (Fold clip mode: 96.1 → 91.1%).

On the Fold (clip mode, every frame detected, `phone1` → `white2-s1` raw): breakfast 54.1 → 96.6% (98.8 → 100%), room-1 white 66.7 → 99.3%, `M1_552_02` 84.4 → 89.8% (98.7 → 95.4%, 6 more false boxes), `M1_05` 95.8 → 96.4%, `M1_552_06` 84.0 → 87.3%, room-1 4-ball 94.1 → 98.4%. Peaks: breakfast and dark shirt 50/50 and 51/51 (`phone1` 43/50 on breakfast). The same weights end-to-end → raw, dark shirt: 66.2 → 93.2% recall (precision 98.0 → 98.6%). Post-processing with the raw head: 1.3-2.9 ms per frame, as before. Live, dark shirt, `white2-s1` end-to-end (before the raw export): 42 of 51 peaks (82%).

Web app, `npm run live:round -- <clip> --eval peaks --runs 3` on the 5 clips with peak marks (L2, K1, J1, G3, A1; 251 marks a run): peaks matched 717 of 753 against phone1's 719, and extra peaks 14 against 26 (G3: 10 against 21). Hits are within a point per clip. Both models lose 5-10 peaks on the first run of L2, K1 and J1 and none on the next two, so that dip comes from the harness, not from the model. These runs also found a race in the web app: a model that became ready before the video had decoded a frame failed its first detection ("The image source is not usable") and was turned off. Detection now waits for a decoded frame (`detectionController.ts`, `main.ts`).

## Licenses

Ultralytics code and the YOLO11/YOLO26 weights are AGPL-3.0 (per Ultralytics' license for its released weights), which matches this project. The weights are trained on COCO: its annotations are CC BY 4.0, and its images are Flickr photos under their own terms. We don't redistribute any COCO images. torch is BSD-3, onnx and opencv-python are Apache-2.0, and onnxruntime is MIT.
