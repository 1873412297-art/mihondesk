# Page-transition frame pacing after P0-2 (2026-12-12)

P0-2 targeted the per-card cost of the library grid (the user's profile uses ComfortableGrid, grid size 180).

## What the inspection found

| Suspect | Finding | Action |
| --- | --- | --- |
| LibraryMangaContextMenu composed on every card | Already returns early when not expanded; no DropdownMenu/popup exists for closed cards | None needed |
| Resting shadowElevation (1 dp comfortable, 2 dp compact) on every card | A Skia shadow pass per visible card on every frame | Resting cards now draw no shadow; hover keeps 6 dp (libraryCardShadowElevation) |
| Nested Surface + clip in MangaCover | MangaCover applied modifier.clip(shape) and then a Surface with the same shape, which clips again | Removed the redundant outer clip; Surface still clips to the same shape |
| hoverLift / coverZoom / animateColorAsState / collectIsHoveredAsState per card | Animated values are read in graphicsLayer lambdas; at rest the animations are idle and add no per-frame work | None |
| LazyVerticalGrid / LibraryContent recomposition | No per-frame recomposition visible in the code path at rest | None in this step |

Cold-entry spikes in Browse (about 80-113 ms, early) and Stats (about 103-129 ms, sometimes late): not changed.
The Stats spike is often in the late part of the window, so it lines up with data arriving after the page has
appeared, not with the first composed frame. A one-frame withFrameNanos deferral would only move the cost and
would show a blank page during the 140 ms cross-fade. No first-frame gating was applied.

## Result: no measurable improvement on the library grid

The changes are cheap and visually minimal, but the library numbers stay inside run-to-run noise.
A control run at P0-1 HEAD on the same session (p0-2-ctl.jsonl) gave cold/warm/revisit Library P50
9.95 / 9.57 / 9.94 ms, and back-from-detail library-grid P50 5.92 ms.

The important clue is that last number. When the library grid is rebuilt after closing a detail page, the frame
P50 sits near vsync (5.9-6.9 ms). When it is rebuilt after a shell switch from other cover-heavy pages, the P50 is
9-10 ms for the whole 600 ms window, well after the 140 ms fade has finished. Both paths compose the same grid with
the same cards, so per-card structure is not what makes Library slow. What differs is the cover cache. A detail
visit loads one or two covers, so the library covers stay in the 120-entry memory cache. History, Updates and Browse
load many covers and evict them, so a shell return to Library re-decodes about 30-40 thumbnails from disk and runs a
200 ms alpha fade (an offscreen layer per cover) staggered over the window. This is a hypothesis that fits the data;
it was not profiled directly.

## Method

Same as baseline and P0-1: Dill, default ANGLE backend, 180 Hz (vsync about 5.56 ms), gradlew :desktop-app:run
against %APPDATA%/MihonW (1586 manga, 726 favorites), 600 ms withFrameNanos sample per change, automated cycle
(MIHON_PAGE_TRANSITION_REPORT, MIHON_PAGE_TRANSITION_CYCLE=1, MIHON_PAGE_TRANSITION_EXIT=1). Probe code unchanged.
3 runs after the change. Medians are the median of 3 runs. Baseline is the single baseline run.

Raw JSONL (not committed): %LOCALAPPDATA%/Temp/page-transition-probe/p0-2-run1.jsonl .. p0-2-run3.jsonl,
control p0-2-ctl.jsonl.

## Baseline vs P0-1 median vs P0-2 median (ms)

| Transition | Visit | P50 base / P0-1 / P0-2 (P0-2 range) | P95 base / P0-1 / P0-2 (P0-2 range) | Max base / P0-1 / P0-2 (P0-2 range) | >2x base / P0-1 / P0-2 |
| --- | --- | --- | --- | --- | --- |
| shell:Library | cold | 8.96 / 9.40 / **9.70** (6.12–10.17) | 105.94 / 17.26 / **18.02** (17.33–18.82) | 136.61 / 28.83 / **30.57** (24.75–31.84) | 13 / 21 / 21 |
| shell:History | cold | 5.80 / 6.04 / **5.76** (5.68–5.79) | 16.22 / 15.58 / **12.36** (11.72–15.02) | 34.23 / 26.67 / **23.84** (22.06–26.68) | 8 / 7 / 8 |
| shell:Updates | cold | 5.63 / 5.68 / **5.60** (5.52–5.66) | 10.65 / 10.05 / **10.23** (9.57–10.30) | 16.79 / 17.48 / **11.92** (11.18–13.14) | 4 / 2 / 1 |
| shell:Browse | cold | 7.55 / 5.82 / **5.80** (5.63–8.38) | 33.04 / 18.40 / **17.09** (14.27–17.62) | 95.53 / 79.90 / **108.44** (87.37–112.85) | 8 / 8 / 6 |
| shell:Downloads | cold | 5.65 / 5.68 / **5.64** (5.54–5.71) | 15.95 / 11.13 / **10.61** (10.51–10.99) | 25.51 / 21.26 / **18.24** (17.31–21.47) | 13 / 5 / 3 |
| shell:Stats | cold | 5.78 / 5.60 / **5.65** (5.57–5.69) | 15.76 / 11.27 / **11.24** (11.09–11.87) | 92.09 / 103.04 / **125.49** (123.94–129.47) | 9 / 4 / 5 |
| shell:Settings | cold | 5.97 / 5.65 / **5.65** (5.64–5.67) | 16.46 / 11.09 / **11.14** (11.06–11.54) | 24.80 / 23.43 / **29.01** (23.88–35.98) | 9 / 4 / 6 |
| shell:Library | warm | 9.08 / 9.77 / **9.19** (6.51–9.57) | 27.35 / 15.98 / **14.71** (13.08–18.10) | 40.49 / 18.16 / **18.07** (16.07–18.73) | 16 / 22 / 20 |
| shell:History | warm | 5.72 / 5.83 / **6.20** (6.18–7.17) | 17.57 / 12.43 / **11.83** (11.53–14.18) | 29.93 / 18.04 / **15.57** (13.38–18.00) | 9 / 9 / 8 |
| shell:Updates | warm | 5.66 / 5.66 / **5.57** (5.56–5.63) | 10.57 / 11.01 / **9.75** (9.45–10.79) | 17.98 / 16.86 / **10.80** (10.33–14.30) | 2 / 1 / 0 |
| shell:Browse | warm | 5.68 / 5.57 / **5.87** (5.64–5.97) | 16.91 / 11.28 / **11.20** (10.88–12.02) | 43.38 / 36.49 / **49.94** (39.33–55.40) | 7 / 6 / 5 |
| shell:Downloads | warm | 5.72 / 5.70 / **5.73** (5.57–5.81) | 10.70 / 10.85 / **11.00** (9.28–11.01) | 16.78 / 17.39 / **17.45** (11.14–17.51) | 4 / 3 / 3 |
| shell:Stats | warm | 5.72 / 5.71 / **5.64** (5.63–5.65) | 11.52 / 11.28 / **10.58** (10.54–10.85) | 252.04 / 17.82 / **17.50** (15.55–17.73) | 4 / 7 / 2 |
| shell:Settings | warm | 5.64 / 5.65 / **5.57** (5.55–5.74) | 11.32 / 11.01 / **11.15** (10.74–11.22) | 19.83 / 17.22 / **15.53** (11.32–17.59) | 5 / 4 / 5 |
| shell:Library | warm (revisit) | 9.54 / 9.92 / **7.76** (7.52–10.47) | 18.53 / 15.80 / **17.37** (17.00–17.49) | 37.08 / 19.15 / **18.77** (18.10–19.61) | 23 / 20 / 19 |
| library-detail | cold | 10.94 / 9.22 / **9.38** (5.95–9.98) | 42.94 / 44.42 / **46.86** (46.21–109.58) | 102.31 / 117.21 / **110.21** (105.15–115.15) | 19 / 14 / 14 |
| library-grid | warm (back from detail) | 7.59 / 7.63 / **6.41** (5.88–6.91) | 17.22 / 17.91 / **17.17** (12.71–18.66) | 21.60 / 19.13 / **20.79** (19.38–23.08) | 20 / 17 / 15 |

## Every P0-2 run

| Transition | Visit | Run | Frames | P50 | P95 | Max | >1.5x | >2x | Early max | Late max |
| --- | --- | --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| shell:Library | cold | 1 | 65 | 10.17 | 17.33 | 30.57 | 34 | 21 | 30.57 | 18.14 |
| shell:Library | cold | 2 | 61 | 9.70 | 18.82 | 31.84 | 34 | 22 | 31.84 | 18.82 |
| shell:Library | cold | 3 | 75 | 6.12 | 18.02 | 24.75 | 27 | 12 | 24.75 | 18.02 |
| shell:History | cold | 1 | 91 | 5.68 | 11.72 | 23.84 | 31 | 7 | 16.90 | 23.84 |
| shell:History | cold | 2 | 87 | 5.76 | 15.02 | 22.06 | 28 | 9 | 17.72 | 22.06 |
| shell:History | cold | 3 | 85 | 5.79 | 12.36 | 26.68 | 35 | 8 | 12.37 | 26.68 |
| shell:Updates | cold | 1 | 99 | 5.60 | 10.30 | 11.18 | 34 | 1 | 11.18 | 10.94 |
| shell:Updates | cold | 2 | 105 | 5.52 | 9.57 | 11.92 | 32 | 1 | 11.92 | 11.09 |
| shell:Updates | cold | 3 | 98 | 5.66 | 10.23 | 13.14 | 33 | 3 | 13.14 | 11.66 |
| shell:Browse | cold | 1 | 77 | 5.63 | 17.62 | 87.37 | 20 | 5 | 87.37 | 21.61 |
| shell:Browse | cold | 2 | 67 | 5.80 | 14.27 | 108.44 | 26 | 6 | 108.44 | 41.18 |
| shell:Browse | cold | 3 | 63 | 8.38 | 17.09 | 112.85 | 31 | 6 | 112.85 | 56.89 |
| shell:Downloads | cold | 1 | 96 | 5.64 | 10.51 | 18.24 | 35 | 3 | 14.78 | 18.24 |
| shell:Downloads | cold | 2 | 99 | 5.54 | 10.61 | 17.31 | 33 | 4 | 16.14 | 17.31 |
| shell:Downloads | cold | 3 | 93 | 5.71 | 10.99 | 21.47 | 33 | 2 | 18.27 | 21.47 |
| shell:Stats | cold | 1 | 70 | 5.69 | 11.09 | 129.47 | 27 | 3 | 129.47 | 51.13 |
| shell:Stats | cold | 2 | 68 | 5.65 | 11.87 | 123.94 | 27 | 5 | 123.94 | 52.80 |
| shell:Stats | cold | 3 | 70 | 5.57 | 11.24 | 125.49 | 20 | 5 | 15.55 | 125.49 |
| shell:Settings | cold | 1 | 91 | 5.65 | 11.14 | 23.88 | 35 | 6 | 23.88 | 16.88 |
| shell:Settings | cold | 2 | 89 | 5.67 | 11.06 | 35.98 | 34 | 3 | 35.98 | 15.55 |
| shell:Settings | cold | 3 | 94 | 5.64 | 11.54 | 29.01 | 30 | 7 | 29.01 | 12.05 |
| shell:Library | warm | 1 | 70 | 9.19 | 13.08 | 16.07 | 38 | 20 | 16.07 | 13.08 |
| shell:Library | warm | 2 | 75 | 6.51 | 14.71 | 18.07 | 30 | 15 | 16.02 | 18.07 |
| shell:Library | warm | 3 | 68 | 9.57 | 18.10 | 18.73 | 39 | 21 | 18.73 | 18.50 |
| shell:History | warm | 1 | 78 | 7.17 | 14.18 | 18.00 | 38 | 8 | 14.18 | 18.00 |
| shell:History | warm | 2 | 87 | 6.20 | 11.83 | 13.38 | 36 | 6 | 13.38 | 13.05 |
| shell:History | warm | 3 | 89 | 6.18 | 11.53 | 15.57 | 40 | 9 | 15.57 | 14.90 |
| shell:Updates | warm | 1 | 95 | 5.63 | 10.79 | 14.30 | 30 | 4 | 14.30 | 11.44 |
| shell:Updates | warm | 2 | 102 | 5.57 | 9.75 | 10.80 | 30 | 0 | 10.15 | 10.80 |
| shell:Updates | warm | 3 | 102 | 5.56 | 9.45 | 10.33 | 37 | 0 | 9.47 | 10.33 |
| shell:Browse | warm | 1 | 90 | 5.64 | 10.88 | 55.40 | 26 | 3 | 55.40 | 11.54 |
| shell:Browse | warm | 2 | 88 | 5.87 | 12.02 | 39.33 | 30 | 6 | 39.33 | 17.42 |
| shell:Browse | warm | 3 | 85 | 5.97 | 11.20 | 49.94 | 33 | 5 | 49.94 | 16.98 |
| shell:Downloads | warm | 1 | 106 | 5.57 | 9.28 | 11.14 | 23 | 1 | 9.02 | 11.14 |
| shell:Downloads | warm | 2 | 91 | 5.73 | 11.00 | 17.51 | 36 | 3 | 11.39 | 17.51 |
| shell:Downloads | warm | 3 | 90 | 5.81 | 11.01 | 17.45 | 36 | 4 | 17.45 | 11.91 |
| shell:Stats | warm | 1 | 95 | 5.64 | 10.85 | 17.50 | 33 | 4 | 17.26 | 17.50 |
| shell:Stats | warm | 2 | 97 | 5.65 | 10.58 | 17.73 | 35 | 2 | 14.36 | 17.73 |
| shell:Stats | warm | 3 | 101 | 5.63 | 10.54 | 15.55 | 24 | 2 | 15.55 | 11.34 |
| shell:Settings | warm | 1 | 98 | 5.55 | 10.74 | 11.32 | 32 | 3 | 11.32 | 11.32 |
| shell:Settings | warm | 2 | 96 | 5.57 | 11.22 | 15.53 | 30 | 5 | 10.07 | 15.53 |
| shell:Settings | warm | 3 | 90 | 5.74 | 11.15 | 17.59 | 32 | 5 | 17.58 | 17.59 |
| shell:Library | warm (revisit) | 1 | 71 | 7.76 | 17.00 | 18.77 | 32 | 19 | 18.77 | 17.43 |
| shell:Library | warm (revisit) | 2 | 65 | 10.47 | 17.49 | 19.61 | 41 | 26 | 19.61 | 18.03 |
| shell:Library | warm (revisit) | 3 | 73 | 7.52 | 17.37 | 18.10 | 35 | 18 | 17.77 | 18.10 |
| library-detail | cold | 1 | 48 | 5.95 | 46.21 | 115.15 | 22 | 14 | 115.15 | 83.63 |
| library-detail | cold | 2 | 44 | 9.98 | 46.86 | 105.15 | 25 | 15 | 105.15 | 76.95 |
| library-detail | cold | 3 | 39 | 9.38 | 109.58 | 110.21 | 22 | 14 | 109.58 | 110.21 |
| library-grid | warm (back from detail) | 1 | 85 | 5.88 | 12.71 | 19.38 | 22 | 10 | 19.38 | 16.81 |
| library-grid | warm (back from detail) | 2 | 71 | 6.41 | 18.66 | 23.08 | 32 | 15 | 23.08 | 19.01 |
| library-grid | warm (back from detail) | 3 | 76 | 6.91 | 17.17 | 20.79 | 35 | 15 | 13.85 | 20.79 |

## Next step

The highest-leverage next step for the library is P0-4: a synchronous memory-cache peek in MangaCover, so a cached
cover draws on the first frame with no fade; a byte-sized cover cache instead of 120 entries; and de-duplication of
in-flight loads. P0-3 (keep-alive) would also hide the issue for top-level revisits. The cold Browse/Stats spikes
and the library-detail spike need their own investigation; card slimming does not touch them.
