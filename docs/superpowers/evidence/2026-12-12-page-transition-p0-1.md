# Page-transition frame pacing after P0-1 (2026-12-12)

P0-1 changed only the **shell page switch** (fadeThrough, used by ShellDestinationContent).

## Change

| | Before | After |
| --- | --- | --- |
| Enter | fadeIn(200 ms, delay 60 ms) + slideInVertically(300 ms, delay 60 ms, up to 24 px) + scaleIn(0.985, 300 ms, delay 60 ms) | fadeIn(140 ms), no delay |
| Exit | fadeOut(90 ms) | fadeOut(140 ms) |
| Reduced motion | instant | instant (unchanged) |
| Total duration | about 360 ms, with the enter starting 60 ms after the exit began | 140 ms, enter and exit overlap from the first frame |

## Compositing: ModulateAlpha was **not** applied

The audit proposed graphicsLayer { compositingStrategy = CompositingStrategy.ModulateAlpha } on the
transition container. Two findings ruled it out for this step:

1. **It would not reach the fading layer.** In Compose 1.12.0, AnimatedContent applies the enter/exit
   fade on its own layer for each child (EnterExitTransitionModifierNode places the child with
   placeWithLayer, and the layer block sets alpha). A graphicsLayer on the AnimatedContent
   modifier belongs to the parent container, which stays at alpha 1, so the child layers would keep
   the default Auto strategy. On Skiko desktop, GraphicsLayer.requiresLayer() returns true whenever
   alpha < 1 unless the strategy is ModulateAlpha, so both pages still render through an offscreen
   layer. Avoiding that would mean driving the alpha ourselves on a layer inside each page and keeping
   the outgoing page alive without the built-in fade. That is a bigger redesign than this step allows.
2. **It would change how the pages look while fading.** The shell pages contain overlapping
   translucent drawing: card shadowElevation (1-6 dp), translucent card borders and selected-card
   fills (primaryContainer at 0.45), the 0.35 black progress track on covers, the compact-grid
   title gradient (0x88/0xD9 black over the cover), 0.92 alpha selection checkboxes, stats
   progress tracks, and covers fading in from alpha 0. With ModulateAlpha each of these blends on its
   own instead of as a group. During a cross-fade, where the outgoing page shows through, translucent
   areas and shadows would look different from a grouped fade.

So the default grouped (offscreen) fade is kept, and the offscreen-layer cost is still present.
What P0-1 removes is the full-page scale (subpixel resampling), the full-page slide, and the
exit-then-delayed-enter gap. The offscreen cost now lasts 140 ms instead of about 360 ms.

Reader cross-fade (AppWindowContent.kt), detail phase cross-fade (MangaDetailScreen.kt) and browse
drill-in (BrowseContentView.kt) are **unchanged**. The same compositing problem applies to them, and
the drill-in also keeps its slide and scale because this step does not redesign those transitions.

## Method

Same as the baseline (2026-12-12-page-transition-baseline.md): Dill, default ANGLE backend, display
180 Hz (vsync about 5.56 ms), gradlew :desktop-app:run against the real profile %APPDATA%/MihonW
(1586 manga, 726 favorites), 600 ms withFrameNanos sample after each change, automated cycle
(MIHON_PAGE_TRANSITION_REPORT, MIHON_PAGE_TRANSITION_CYCLE=1, MIHON_PAGE_TRANSITION_EXIT=1).
Detail opened manga id 1586, as in the baseline.

The cycle ran **3 times** after the change. The baseline was a single run. "Median" below is the
median of the 3 P0-1 runs.

Raw JSONL (not committed): %LOCALAPPDATA%/Temp/page-transition-probe/p0-1-run1.jsonl,
p0-1-run2.jsonl, p0-1-run3.jsonl; baseline baseline-2026-12-12-v2.jsonl.

## Baseline vs P0-1 median (ms)

| Transition | Visit | P95 base -> median | Max base -> median | Early max base -> median | >1.5x base -> median | >2x base -> median | P50 base -> median |
| --- | --- | --- | --- | --- | --- | --- | --- |
| shell:Library | cold | 105.94 -> 17.26 | 136.61 -> 28.83 | 136.61 -> 28.83 | 19 -> 35 | 13 -> 21 | 8.96 -> 9.40 |
| shell:History | cold | 16.22 -> 15.58 | 34.23 -> 26.67 | 34.23 -> 16.26 | 35 -> 36 | 8 -> 7 | 5.80 -> 6.04 |
| shell:Updates | cold | 10.65 -> 10.05 | 16.79 -> 17.48 | 9.25 -> 10.64 | 28 -> 36 | 4 -> 2 | 5.63 -> 5.68 |
| shell:Browse | cold | 33.04 -> 18.40 | 95.53 -> 79.90 | 95.53 -> 79.90 | 22 -> 28 | 8 -> 8 | 7.55 -> 5.82 |
| shell:Downloads | cold | 15.95 -> 11.13 | 25.51 -> 21.26 | 25.51 -> 21.26 | 29 -> 36 | 13 -> 5 | 5.65 -> 5.68 |
| shell:Stats | cold | 15.76 -> 11.27 | 92.09 -> 103.04 | 17.16 -> 103.04 | 31 -> 19 | 9 -> 4 | 5.78 -> 5.60 |
| shell:Settings | cold | 16.46 -> 11.09 | 24.80 -> 23.43 | 24.80 -> 23.43 | 35 -> 35 | 9 -> 4 | 5.97 -> 5.65 |
| shell:Library | warm | 27.35 -> 15.98 | 40.49 -> 18.16 | 40.49 -> 16.97 | 35 -> 36 | 16 -> 22 | 9.08 -> 9.77 |
| shell:History | warm | 17.57 -> 12.43 | 29.93 -> 18.04 | 29.93 -> 12.93 | 25 -> 37 | 9 -> 9 | 5.72 -> 5.83 |
| shell:Updates | warm | 10.57 -> 11.01 | 17.98 -> 16.86 | 11.33 -> 11.09 | 29 -> 37 | 2 -> 1 | 5.66 -> 5.66 |
| shell:Browse | warm | 16.91 -> 11.28 | 43.38 -> 36.49 | 43.38 -> 36.49 | 31 -> 33 | 7 -> 6 | 5.68 -> 5.57 |
| shell:Downloads | warm | 10.70 -> 10.85 | 16.78 -> 17.39 | 16.78 -> 11.10 | 31 -> 37 | 4 -> 3 | 5.72 -> 5.70 |
| shell:Stats | warm | 11.52 -> 11.28 | 252.04 -> 17.82 | 252.04 -> 14.19 | 21 -> 35 | 4 -> 7 | 5.72 -> 5.71 |
| shell:Settings | warm | 11.32 -> 11.01 | 19.83 -> 17.22 | 19.83 -> 16.17 | 27 -> 36 | 5 -> 4 | 5.64 -> 5.65 |
| shell:Library | warm (revisit) | 18.53 -> 15.80 | 37.08 -> 19.15 | 37.08 -> 15.18 | 34 -> 39 | 23 -> 20 | 9.54 -> 9.92 |
| library-detail | cold | 42.94 -> 44.42 | 102.31 -> 117.21 | 102.31 -> 117.21 | 25 -> 23 | 19 -> 14 | 10.94 -> 9.22 |

## Every run

| Transition | Visit | Run | Frames | P50 | P95 | Max | >1.5x | >2x | Early max | Late max |
| --- | --- | --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| shell:Library | cold | baseline | 39 | 8.96 | 105.94 | 136.61 | 19 | 13 | 136.61 | 105.94 |
| shell:Library | cold | P0-1 run 1 | 65 | 9.40 | 17.26 | 25.22 | 35 | 22 | 25.22 | 17.71 |
| shell:Library | cold | P0-1 run 2 | 63 | 9.77 | 17.42 | 28.83 | 36 | 21 | 28.83 | 17.47 |
| shell:Library | cold | P0-1 run 3 | 69 | 7.82 | 17.26 | 29.64 | 32 | 20 | 29.64 | 18.05 |
| shell:Library | cold | **P0-1 median** | 65 | 9.40 | 17.26 | 28.83 | 35 | 21 | 28.83 | 17.71 |
| shell:History | cold | baseline | 80 | 5.80 | 16.22 | 34.23 | 35 | 8 | 34.23 | 33.91 |
| shell:History | cold | P0-1 run 1 | 86 | 6.71 | 11.39 | 26.67 | 40 | 9 | 15.68 | 26.67 |
| shell:History | cold | P0-1 run 2 | 86 | 5.69 | 16.26 | 28.05 | 29 | 6 | 16.26 | 28.05 |
| shell:History | cold | P0-1 run 3 | 83 | 6.04 | 15.58 | 24.44 | 36 | 7 | 18.67 | 24.44 |
| shell:History | cold | **P0-1 median** | 86 | 6.04 | 15.58 | 26.67 | 36 | 7 | 16.26 | 26.67 |
| shell:Updates | cold | baseline | 98 | 5.63 | 10.65 | 16.79 | 28 | 4 | 9.25 | 16.79 |
| shell:Updates | cold | P0-1 run 1 | 96 | 5.82 | 10.64 | 11.64 | 40 | 2 | 9.69 | 11.64 |
| shell:Updates | cold | P0-1 run 2 | 98 | 5.67 | 9.84 | 18.01 | 34 | 1 | 10.64 | 18.01 |
| shell:Updates | cold | P0-1 run 3 | 98 | 5.68 | 10.05 | 17.48 | 36 | 2 | 17.48 | 11.12 |
| shell:Updates | cold | **P0-1 median** | 98 | 5.68 | 10.05 | 17.48 | 36 | 2 | 10.64 | 11.64 |
| shell:Browse | cold | baseline | 53 | 7.55 | 33.04 | 95.53 | 22 | 8 | 95.53 | 33.04 |
| shell:Browse | cold | P0-1 run 1 | 73 | 5.62 | 17.51 | 79.34 | 26 | 8 | 79.34 | 25.65 |
| shell:Browse | cold | P0-1 run 2 | 71 | 5.82 | 18.42 | 79.90 | 29 | 8 | 79.90 | 22.32 |
| shell:Browse | cold | P0-1 run 3 | 64 | 7.70 | 18.40 | 101.82 | 28 | 8 | 101.82 | 49.72 |
| shell:Browse | cold | **P0-1 median** | 71 | 5.82 | 18.40 | 79.90 | 28 | 8 | 79.90 | 25.65 |
| shell:Downloads | cold | baseline | 85 | 5.65 | 15.95 | 25.51 | 29 | 13 | 25.51 | 18.48 |
| shell:Downloads | cold | P0-1 run 1 | 99 | 5.64 | 10.87 | 17.50 | 33 | 4 | 17.15 | 17.50 |
| shell:Downloads | cold | P0-1 run 2 | 93 | 5.68 | 11.33 | 21.26 | 36 | 6 | 21.26 | 17.74 |
| shell:Downloads | cold | P0-1 run 3 | 88 | 5.81 | 11.13 | 21.83 | 36 | 5 | 21.83 | 17.47 |
| shell:Downloads | cold | **P0-1 median** | 93 | 5.68 | 11.13 | 21.26 | 36 | 5 | 21.26 | 17.50 |
| shell:Stats | cold | baseline | 75 | 5.78 | 15.76 | 92.09 | 31 | 9 | 17.16 | 92.09 |
| shell:Stats | cold | P0-1 run 1 | 81 | 5.57 | 11.27 | 108.36 | 19 | 4 | 108.36 | 41.41 |
| shell:Stats | cold | P0-1 run 2 | 68 | 8.38 | 17.03 | 103.04 | 34 | 5 | 103.04 | 54.98 |
| shell:Stats | cold | P0-1 run 3 | 78 | 5.60 | 11.01 | 94.27 | 18 | 3 | 94.27 | 54.66 |
| shell:Stats | cold | **P0-1 median** | 78 | 5.60 | 11.27 | 103.04 | 19 | 4 | 103.04 | 54.66 |
| shell:Settings | cold | baseline | 83 | 5.97 | 16.46 | 24.80 | 35 | 9 | 24.80 | 19.34 |
| shell:Settings | cold | P0-1 run 1 | 88 | 5.73 | 11.04 | 32.09 | 39 | 3 | 32.09 | 16.66 |
| shell:Settings | cold | P0-1 run 2 | 96 | 5.59 | 11.09 | 23.43 | 35 | 4 | 23.43 | 17.94 |
| shell:Settings | cold | P0-1 run 3 | 89 | 5.65 | 11.81 | 21.83 | 35 | 8 | 21.83 | 17.40 |
| shell:Settings | cold | **P0-1 median** | 89 | 5.65 | 11.09 | 23.43 | 35 | 4 | 23.43 | 17.40 |
| shell:Library | warm | baseline | 61 | 9.08 | 27.35 | 40.49 | 35 | 16 | 40.49 | 28.50 |
| shell:Library | warm | P0-1 run 1 | 68 | 9.77 | 15.98 | 18.16 | 37 | 22 | 14.57 | 18.16 |
| shell:Library | warm | P0-1 run 2 | 86 | 5.69 | 11.43 | 16.97 | 22 | 12 | 16.97 | 12.39 |
| shell:Library | warm | P0-1 run 3 | 64 | 10.40 | 17.40 | 22.70 | 36 | 26 | 22.70 | 18.05 |
| shell:Library | warm | **P0-1 median** | 68 | 9.77 | 15.98 | 18.16 | 36 | 22 | 16.97 | 18.05 |
| shell:History | warm | baseline | 81 | 5.72 | 17.57 | 29.93 | 25 | 9 | 29.93 | 21.53 |
| shell:History | warm | P0-1 run 1 | 85 | 6.25 | 12.43 | 17.97 | 37 | 9 | 12.43 | 17.97 |
| shell:History | warm | P0-1 run 2 | 86 | 5.76 | 12.11 | 18.04 | 33 | 12 | 12.93 | 18.04 |
| shell:History | warm | P0-1 run 3 | 85 | 5.83 | 13.05 | 19.79 | 37 | 9 | 18.19 | 19.79 |
| shell:History | warm | **P0-1 median** | 85 | 5.83 | 12.43 | 18.04 | 37 | 9 | 12.93 | 18.04 |
| shell:Updates | warm | baseline | 101 | 5.66 | 10.57 | 17.98 | 29 | 2 | 11.33 | 17.98 |
| shell:Updates | warm | P0-1 run 1 | 99 | 5.68 | 11.01 | 17.40 | 37 | 1 | 11.09 | 17.40 |
| shell:Updates | warm | P0-1 run 2 | 97 | 5.63 | 11.15 | 16.86 | 33 | 5 | 16.86 | 16.81 |
| shell:Updates | warm | P0-1 run 3 | 101 | 5.66 | 9.83 | 10.92 | 39 | 0 | 10.20 | 10.92 |
| shell:Updates | warm | **P0-1 median** | 99 | 5.66 | 11.01 | 16.86 | 37 | 1 | 11.09 | 16.81 |
| shell:Browse | warm | baseline | 81 | 5.68 | 16.91 | 43.38 | 31 | 7 | 43.38 | 30.67 |
| shell:Browse | warm | P0-1 run 1 | 89 | 5.57 | 11.37 | 36.49 | 34 | 6 | 36.49 | 17.11 |
| shell:Browse | warm | P0-1 run 2 | 89 | 5.53 | 11.28 | 61.82 | 33 | 6 | 61.82 | 16.88 |
| shell:Browse | warm | P0-1 run 3 | 97 | 5.57 | 11.19 | 34.73 | 24 | 5 | 34.73 | 17.31 |
| shell:Browse | warm | **P0-1 median** | 89 | 5.57 | 11.28 | 36.49 | 33 | 6 | 36.49 | 17.11 |
| shell:Downloads | warm | baseline | 95 | 5.72 | 10.70 | 16.78 | 31 | 4 | 16.78 | 15.23 |
| shell:Downloads | warm | P0-1 run 1 | 100 | 5.63 | 10.06 | 17.39 | 30 | 1 | 10.73 | 17.39 |
| shell:Downloads | warm | P0-1 run 2 | 97 | 5.72 | 10.85 | 17.08 | 37 | 3 | 11.10 | 17.08 |
| shell:Downloads | warm | P0-1 run 3 | 92 | 5.70 | 10.98 | 18.54 | 37 | 3 | 16.61 | 18.54 |
| shell:Downloads | warm | **P0-1 median** | 97 | 5.70 | 10.85 | 17.39 | 37 | 3 | 11.10 | 17.39 |
| shell:Stats | warm | baseline | 56 | 5.72 | 11.52 | 252.04 | 21 | 4 | 252.04 | 31.54 |
| shell:Stats | warm | P0-1 run 1 | 88 | 5.77 | 11.28 | 17.82 | 35 | 9 | 13.90 | 17.82 |
| shell:Stats | warm | P0-1 run 2 | 98 | 5.61 | 10.92 | 14.19 | 31 | 3 | 14.19 | 11.38 |
| shell:Stats | warm | P0-1 run 3 | 91 | 5.71 | 11.29 | 18.88 | 37 | 7 | 18.24 | 18.88 |
| shell:Stats | warm | **P0-1 median** | 91 | 5.71 | 11.28 | 17.82 | 35 | 7 | 14.19 | 17.82 |
| shell:Settings | warm | baseline | 95 | 5.64 | 11.32 | 19.83 | 27 | 5 | 19.83 | 16.47 |
| shell:Settings | warm | P0-1 run 1 | 94 | 5.65 | 10.30 | 17.64 | 35 | 4 | 17.00 | 17.64 |
| shell:Settings | warm | P0-1 run 2 | 96 | 5.69 | 11.01 | 16.17 | 39 | 1 | 16.17 | 11.11 |
| shell:Settings | warm | P0-1 run 3 | 97 | 5.58 | 11.05 | 17.22 | 36 | 4 | 11.34 | 17.22 |
| shell:Settings | warm | **P0-1 median** | 96 | 5.65 | 11.01 | 17.22 | 36 | 4 | 16.17 | 17.22 |
| shell:Library | warm (revisit) | baseline | 65 | 9.54 | 18.53 | 37.08 | 34 | 23 | 37.08 | 22.10 |
| shell:Library | warm (revisit) | P0-1 run 1 | 62 | 10.34 | 15.80 | 19.11 | 41 | 20 | 14.90 | 19.11 |
| shell:Library | warm (revisit) | P0-1 run 2 | 66 | 9.92 | 17.84 | 19.51 | 38 | 21 | 15.18 | 19.51 |
| shell:Library | warm (revisit) | P0-1 run 3 | 66 | 9.83 | 13.73 | 19.15 | 39 | 19 | 15.61 | 19.15 |
| shell:Library | warm (revisit) | **P0-1 median** | 66 | 9.92 | 15.80 | 19.15 | 39 | 20 | 15.18 | 19.15 |
| library-detail | cold | baseline | 47 | 10.94 | 42.94 | 102.31 | 25 | 19 | 102.31 | 59.53 |
| library-detail | cold | P0-1 run 1 | 47 | 9.37 | 33.07 | 117.21 | 27 | 14 | 117.21 | 76.60 |
| library-detail | cold | P0-1 run 2 | 44 | 9.22 | 44.42 | 106.67 | 23 | 14 | 106.67 | 90.68 |
| library-detail | cold | P0-1 run 3 | 44 | 6.65 | 57.59 | 118.83 | 20 | 13 | 118.83 | 81.28 |
| library-detail | cold | **P0-1 median** | 44 | 9.22 | 44.42 | 117.21 | 23 | 14 | 117.21 | 81.28 |

>1.5x / >2x count frames longer than 1.5x / 2x the vsync interval (about 8.33 ms / 11.11 ms).
Early max = worst interval starting within the first 100 ms; late max = afterwards.

## Reading the results

- **Cold Library improved clearly and consistently.** Baseline P95 105.94 / max 136.61 ms; the three
  P0-1 runs had P95 17.3-17.4 and max 25.2-29.6 ms, and frames in the 600 ms window rose from 39 to
  63-69. The old enter animation lasted 360 ms and included scale and slide, so the cold library
  composition and first cover draws landed inside a long animated window. Caveat: the baseline is one
  run, and the cold Library entry is the first recorded transition after warmup, so part of this gap
  could be first-use effects. All three new runs agree, which makes a real improvement likely.
- **Warm Library and the Library revisit** have lower P95 (27.35 -> 15.98, 18.53 -> 15.80) and max
  (40.49 -> 18.16, 37.08 -> 19.15), but P50 is unchanged at about 9-10 ms (run 2 warm Library was
  5.69, an outlier). The steady per-frame cost of rebuilding the library grid is still there.
- **Smaller but consistent P95 drops** on cold/warm History, Downloads, Settings and Browse
  (for example warm History 17.57 -> 12.43, cold Downloads 15.95 -> 11.13).
- **Cold Browse** still spikes: max 79-102 ms (baseline 95.5). **Cold Stats** still spikes:
  max 94-108 ms in every P0-1 run, now at the start of the window (baseline 92 ms, late in the window).
  These look like page-composition costs, not transition-animation costs.
- **library-detail** (hard swap, not touched by P0-1) is unchanged or worse: max 106.7-118.8 ms vs
  baseline 102.3 ms.
- **>1.5x counts did not go down** and rose on several pages. With fewer long stalls, more frames fit
  in the 600 ms window, and many frames still land between 8.3 and 11 ms. Frames are still often
  slightly over budget even when there is no big stall.
- **Warm Stats 252 ms** from the baseline did not happen again (14.2-18.9 ms in the three runs), so it
  looks like a one-off.
- **Run-to-run variation** is small for P95 on most pages (within about 1-2 ms). It is larger for max
  on Browse (warm max 34.7-61.8 ms) and for warm Library P50 (5.69-10.40 ms).
- Reader enter/exit is still not driven by the automated cycle.

## Checks

- MotionTest: new test asserts that fadeThrough has no slide or scale, no enter delay, and
  120-160 ms fades. It failed before the change (slide present) and passes after.
- :desktop-app:test: 1662 tests, 0 failures, 22 skipped (network) on the rerun. The first full run
  had 1 failure in DecodedReaderPageSyncTest (cropBorders ...), a reader test unrelated to this
  change. It passed when rerun alone twice and in the full rerun, so it looks flaky.
- spotlessCheck, detekt, checkFileLength: passed.
