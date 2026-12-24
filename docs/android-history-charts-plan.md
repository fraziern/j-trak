# Android history: four charts, a practice calendar and a chart picker

_Status: built 2026-12-20 and checked on an emulator; the live test on the Fold is still to do ([LIVE-TESTS.md](../android/LIVE-TESTS.md), N7 slice 5)._

## Context

The Android history screen shows 12 line charts, ported one to one from the web app. That is too many to read. The user wants at most 4, chosen to show consistency improving, drops falling, and how regularly they practice. Less important charts stay available behind switches.

Android only. The web app and its golden files do not change.

## What the screen will show

On by default, in this order:

1. **Spread of peaks** (consistency): the "about their own center" value only
2. **Drops per minute**
3. **Accuracy**
4. **Practice calendar** (new): minutes practiced per day

Off by default, switched on in the panel: **Tempo** (BPM), **Longest run without a drop**, **Beat steadiness**.

- **Charts panel:** a **Charts** button in the history header opens a bottom sheet with a switch for each of the seven. The choice is saved. Four is the default, not a hard cap: switching on extras shows more than four.
- **Trend:** each line chart draws the rounds as faint, unconnected dots, with a bold line for the average of the last 5 rounds that have a value. The line starts at the 3rd such round. The legend gives the latest trend value and the range.
- **Calendar:**
  - Columns of three days in a row (not weeks), today at the bottom right, as many columns as fit, up to 30. (First built with week columns, up to 26; made shorter on 2026-12-21, see below.)
  - One hue in fixed steps: none, under 2, 2 to 5, 5 to 10, and 10 or more minutes, with a legend.
  - Summary line: "12 of the last 30 days · 84 min".
  - Tapping a day shows its date, minutes and rounds.
  - It ignores the Length, Balls and Pattern filters (practice is practice) and says so. It does follow **Played in**.

**No drops per minute (2026-12-24).** The user had the Drops per minute chart removed, so three charts show by default and six can be chosen.

**Shorter (2026-12-21).** The user asked for a more compact calendar with about half the days, without full weeks per column, and round cards of at most two lines with icons. The calendar now has three-day columns and puts a tapped day's details in place of its summary line. A card shows the date, length, balls and pattern, then points, share of hits, drops per minute and spread (`roundCardNumbers`), with icon buttons for Open, Edit and Delete; long lines end in an ellipsis.

Six charts leave the screen entirely: Points, Peak height and width spread, Time juggling, Throws, and the two start-to-end changes. Their data stays in the records and the export, and points and throws still show in the tiles or round cards.

## Changes

**Core: new `android/core/.../game/HistoryTrends.kt`** (pure). `HistoryView.kt` stays as the verified web port, so `CHART_SPECS`, `historyCharts` and `HistoryViewTest` are untouched.

- `HistoryChartId` enum: the seven charts, each with its title, default on/off, and the `CHART_SPECS` title and line it uses.
- `rollingMean(values, window = TREND_WINDOW, minCount = 3)`: skips nulls. Reuses `TREND_WINDOW` from `History.kt`.
- `trendCharts(records, ids)`: the per-round values, the trend, and a scale from the existing `chartScale`.
- `practiceDays(records, zone)`: minutes (from `durationSec`) and rounds per `LocalDate`.
- `calendarColumns(today, columns, rows)` (first `calendarWeeks`), `practiceLevel(minutes)` and the 30-day summary. `today` and the zone are parameters, so tests are deterministic.

**App**

- `settings/AppPrefs` and `SettingsStore.kt`: add `historyCharts: Set<HistoryChartId>`, stored as a string set in DataStore. Unknown names are ignored and a missing key gives the defaults. An empty set is a valid choice. It is not added to the web-shared `Settings` JSON. Reset app restores the defaults, as for the other preferences.
- `ui/history/HistoryCharts.kt`: `LineChartCard` draws dots plus trend. Tapping still marks a round in every chart and in the list, reading out its value and the trend.
- `ui/history/PracticeCalendar.kt` (new): the calendar card on Compose `Canvas`, with a content description carrying the summary.
- `ui/history/HistoryScreen.kt`: take the chosen set and an `onCharts` callback, add the **Charts** button and sheet, and show the calendar even when no round matches the filters.
- `ui/LiveScreen.kt`: pass the preference in and save changes through `game.changeOptions`, as other preferences do. Make `SwitchRow` `internal` and reuse it in the sheet.

Read the `dataviz` skill before writing the drawing code (calendar color steps on the dark card, dot and line contrast).

**Docs**

- `android/SPEC.md`: N7 slice 5, the new chart set as a user decision (2026-12-20) and a difference from the web.
- `android/LIVE-TESTS.md`: replace the "12 charts" step with steps for the four charts, trend, calendar and panel.
- `docs/android.md`: the history description.

## Verification

1. New `HistoryTrendsTest` in core: rolling mean with gaps and with fewer than 3 values; day grouping across midnight and time zones; week layout for Sunday and Monday starts; level boundaries; the 30-day summary; default chart set.
2. `SettingsStoreTest`: the set round-trips, including empty, and unknown names are dropped.
3. `HistoryTest` (update the `HistoryScreen` call):
   - the four defaults show and Tempo does not;
   - switching Tempo on in the panel shows it;
   - the calendar stays when a filter matches no rounds;
   - `savesScreenshots` also captures the calendar and the panel.
4. From `android/`: `./gradlew check :app:assembleDebug`, then the instrumented tests with `ANDROID_SERIAL=emulator-5554` and `-PjtrakEmulatorAbi=x86_64`, so the plugged-in Fold is not wiped.
5. Look at the screenshots at cover and inner widths, and at Huge text.
6. Give the user a short live test for the Fold. The `code-reviewer` run comes with the N8 review, since this is a fix between steps.
