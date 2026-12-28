# Data formats

Files the app writes and reads, and that the web app and the Android app share. All are JSON, made and read on the
device; nothing is sent anywhere.

## History export (`j-trak-history-<date>.json`)

Written by **Export** in Round history and read by **Import**, in both apps. Code: `src/game/roundDetail.ts` (web) and
`android/core/.../game/RoundDetail.kt` (Android). A history exported from one app imports into the other, with the same
rounds and totals.

```json
{ "version": 1, "rounds": [{ "record": { ... }, "detail": { ... } | null }] }
```

- Rounds are oldest first. Import skips a round whose `endedAtMs` is already in the history.
- A file with another `version`, or that is not JSON, gives no rounds. A bad `record` skips that round; a bad `detail`
  is dropped and the round keeps its record (it has no dashboard to open).

### `record` (`src/game/history.ts`, `History.kt`)

`endedAtMs`, `durationSec`, `plannedSec` (0 for an untimed run), `points`, `hits`, `throws`, `bestStreak`, and the
optional `metronome` (`bpm`, `onTempo`, `fast`, `slow`), `balls` (1 to 9), `pattern` (text, up to 24 characters),
`analysis` (the round's key metrics; a number may be `null`) and **`app`**.

`app` is `"web"` or `"android"`: which app played the round. The two apps' scores are not comparable (the cameras,
frame rates and detectors differ), so the Android app keeps totals, bests and comparisons per app. A record with no
`app` was played on the web, which never writes the field; both apps keep the field through an import and an export.

`steadiness` marks an Android round whose points go by the distance in centimeters (`android/SPEC.md` N12), which do not
compare with other rounds' points: `spreadCm` (or `null`), `stops`, `nonstopSec` and `nonstopMultiplier`. The web does not
use it, and keeps it through an import and an export.

### `detail` (`RoundDetail`)

What the round dashboard shows: `throws` (time, segment, side, hit, score, position, offsets in target radii, and on Android
`multiplier` when it is not 1), `endSec`,
`mode` (`"points"` or `"hits"`), `mirrored`, `targets` (two circles in video pixels, or `null`), `frame` (`widthPx`,
`heightPx`), `stillUrl` (a `data:image/...` URL of the frame at the round's start, or `null`), `arcs` (each throw's peak,
direction `"ltr"` or `"rtl"`, points, start and end time), `summary` (the stats at the end of the round) and the
optional `metronomeBpm`.

All coordinates are unmirrored video pixels; `mirrored` says how the round was shown.

### Checking the two apps against each other

`npx vite-node tools/exportHistoryGolden.ts` writes `android/golden/history-export.json` with the web app's own
`serializeExport`. `RoundDetailTest` (Kotlin) reads it and checks that it imports with every field and writes back as the
same JSON. A file the Android app writes can be imported on the web by choosing it in **Import…**.

A history that passes through a web build older than the `app` field loses it: those rounds come back marked as web rounds.
