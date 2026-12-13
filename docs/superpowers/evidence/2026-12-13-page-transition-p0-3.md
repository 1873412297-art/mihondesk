# Page transition P0-3: keep visited shell pages alive (2026-12-13)

## Change

- `ui/common/KeepAlivePages.kt` (new): `KeepAlivePages(activeKey)` replaces the shell `AnimatedContent`.
  - A page is composed the first time it becomes active (cold start composes only the landing page) and is never disposed afterwards.
  - Switching keeps the P0-1 feel: a 140 ms alpha-only cross-fade (`PAGE_CROSSFADE`, same easings), snap under reduced motion.
  - A custom host `Layout` measures and places only the active page and a page that is still fading out (active on top via zIndex). Hidden pages are not measured or placed, so they do not draw, are not hit-tested, are not eligible for focus search and do not appear in the placed semantics tree.
  - During the fade the active page is hit-testable over its whole area, so a click never falls through to the page fading out.
  - Leaving a page clears focus held inside it (`clearFocus(force = true)`), as disposal did before.
  - Hidden pages are frozen: they keep the content lambda from when they were last active and do not recompose on shell state changes; they catch up in one recomposition when shown again. Nothing in the shell pages runs an infinite animation or polling loop.
  - `KeepAliveLayer(visible)`: the same mechanism for a single layer, without a fade.
- `navigation/ShellPageActive.kt` (new): `LocalShellPageActive`, false inside a hidden page.
- `DesktopBackHandler` registers only while its page is active, so a hidden Library (selection, filter dialog, open detail) never consumes Back.
- `BrowseContentView` reloads preferences on every activation instead of once per composition (it used to be recreated per visit).
- `ShellDestinationContent`: Settings and About share one kept-alive page (`shellPageKey`), as with the old contentKey.
- `LibraryScreen`: the library grid row is a `KeepAliveLayer`, kept composed (hidden) under a full-page detail, so closing the detail shows the same grid instead of rebuilding it. Back handlers, mouse-back and scroll states are unchanged (`LibraryScrollStates` was already hoisted).
- Probe: the `shell:*` probe is unchanged. Because Library is no longer recomposed from scratch on a sidebar return, `PageTransitionFrameProbe` gained `enabled`; `LibraryScreen` passes `LocalShellPageActive` so every return to Library is sampled as `library-grid` again and nothing is sampled while hidden. This fix landed after the three probe runs below, so in those runs `library-grid` only appears for the detail close (the `shell:Library` rows cover the sidebar returns with the same sample window).

## Tests

- `KeepAlivePagesTest` (7): state and composition survive A->B->A (no dispose); lazy mount on first visit only; hidden pages unplaced and never clicked, including mid-fade; reduced motion snaps; focus cleared on leave; hidden pages report inactive and their back handlers stop consuming Back; `KeepAliveLayer` lazy mount and hide without dispose.
- `DesktopShellKeepAliveTest` (3): sidebar return reuses the same `library-screen` node; only one page headline placed and Settings/About share a page; closing a full-page detail shows the same `library-grid-pane` node.

## Probe runs

Three runs, `run_probe.ps1` (`gradlew :desktop-app:run`, `MIHON_PAGE_TRANSITION_CYCLE=1`, `EXIT=1`), raw JSONL (not committed): `%LOCALAPPDATA%/Temp/page-transition-probe/p0-3-run1.jsonl .. p0-3-run3.jsonl`.

Machine load (not clean): the Bilibili desktop client (哔哩哔哩, 3 processes) was running during all three runs and was left open; total CPU 13-23% versus 6-16% for the clean P0-4 rerun. The heavy-process filter in the load script does not match the Chinese process name, so `heavy=[]` below is wrong; the top-CPU column shows it.

```
[2026-12-13 12:28:30] before run1 cpu%=22.8,19.2 heavy=[] topCPU=Grok Bot(496) Grok Bot(464) Everything(454) java(416) 哔哩哔哩(408) 哔哩哔哩(197) 哔哩哔哩(159) java(132)
[2026-12-13 12:30:49] after run1 cpu%=18,16.7 heavy=[] topCPU=Everything(640) Grok Bot(536) java(528) Grok Bot(503) 哔哩哔哩(498) 哔哩哔哩(247) 哔哩哔哩(199) magpie-bun(133)
[2026-12-13 12:33:01] after run2 cpu%=12.9,13.5 heavy=[] topCPU=Everything(655) java(632) 哔哩哔哩(574) Grok Bot(572) Grok Bot(537) 哔哩哔哩(297) 哔哩哔哩(240) magpie-bun(144)
[2026-12-13 12:35:22] after run3 cpu%=22,21.1 heavy=[] topCPU=java(743) 哔哩哔哩(665) Everything(656) Grok Bot(611) Grok Bot(573) 哔哩哔哩(381) 哔哩哔哩(292) magpie-bun(156)
```

Settings cold P50 sanity check: 6.94 ms median (5.87-8.09) versus 5.68 ms in the clean P0-4 rerun, so these runs are inflated by load and are not directly comparable.

## Comparison (ms, P50 / P95 / max; medians of 3 runs, P50 range in brackets)

| Transition | Baseline | P0-1 median | P0-2 median | P0-4 clean median | P0-2 control (12-13 12:06) | **P0-3 median (range)** |
|---|---|---|---|---|---|---|
| Library cold | 8.96 / 105.94 / 136.61 | 9.40 (7.82–9.77) / 17.26 / 28.83 | 9.70 (6.12–10.17) / 18.02 / 30.57 | 10.96 (10.27–11.16) / 18.54 / 20.63 | 6.68 / 10.83 / 19.80 | 9.98 (7.69–12.09) / 19.44 / 22.33 |
| Library return #1 | 9.08 / 27.35 / 40.49 | 9.77 (5.69–10.40) / 15.98 / 18.16 | 9.19 (6.51–9.57) / 14.71 / 18.07 | 6.64 (5.93–9.73) / 17.13 / 17.82 | 7.69 / 13.63 / 21.41 | 12.17 (7.95–13.64) / 19.63 / 20.31 |
| Library return #2 | 9.54 / 18.53 / 37.08 | 9.92 (9.83–10.34) / 15.80 / 19.15 | 7.76 (7.52–10.47) / 17.37 / 18.77 | n/a | 8.02 / 11.01 / 15.88 | 11.93 (5.69–13.84) / 15.89 / 19.46 |
| Detail -> Library | 7.59 / 17.22 / 21.60 | 7.63 (5.74–8.96) / 17.91 / 19.13 | 6.41 (5.88–6.91) / 17.17 / 20.79 | 9.56 (5.86–9.63) / 17.30 / 18.00 | 6.37 / 11.09 / 17.16 | 12.26 (9.24–12.34) / 18.31 / 47.10 |
| Library -> Detail | 10.94 / 42.94 / 102.31 | 9.22 (6.65–9.37) / 44.42 / 117.21 | 9.38 (5.95–9.98) / 46.86 / 110.21 | 10.91 (10.61–11.49) / 125.05 / 126.82 | 8.41 / 36.13 / 91.80 | 12.41 (10.83–67.14) / 180.40 / 213.94 |
| History cold | 5.80 / 16.22 / 34.23 | 6.04 (5.69–6.71) / 15.58 / 26.67 | 5.76 (5.68–5.79) / 12.36 / 23.84 | 5.94 (5.74–6.65) / 16.59 / 19.19 | 5.67 / 12.72 / 18.76 | 9.37 (6.00–10.43) / 17.38 / 21.92 |
| Updates cold | 5.63 / 10.65 / 16.79 | 5.68 (5.67–5.82) / 10.05 / 17.48 | 5.60 (5.52–5.66) / 10.23 / 11.92 | 5.78 (5.67–5.80) / 11.93 / 17.53 | 5.54 / 9.90 / 14.69 | 6.23 (5.80–6.80) / 13.94 / 18.25 |
| Browse cold | 7.55 / 33.04 / 95.53 | 5.82 (5.62–7.70) / 18.40 / 79.90 | 5.80 (5.63–8.38) / 17.09 / 108.44 | 5.68 (5.65–5.80) / 19.23 / 102.24 | 5.71 / 13.87 / 61.26 | 6.46 (6.45–9.73) / 26.08 / 150.52 |
| Downloads cold | 5.65 / 15.95 / 25.51 | 5.68 (5.64–5.81) / 11.13 / 21.26 | 5.64 (5.54–5.71) / 10.61 / 18.24 | 6.00 (5.77–7.18) / 16.75 / 28.81 | 5.75 / 11.58 / 14.02 | 6.72 (5.67–9.17) / 19.70 / 60.04 |
| Stats cold | 5.78 / 15.76 / 92.09 | 5.60 (5.57–8.38) / 11.27 / 103.04 | 5.65 (5.57–5.69) / 11.24 / 125.49 | 6.90 (5.77–8.59) / 17.35 / 150.71 | 5.76 / 12.94 / 65.23 | 8.07 (6.08–8.27) / 19.17 / 221.91 |
| Settings cold | 5.97 / 16.46 / 24.80 | 5.65 (5.59–5.73) / 11.09 / 23.43 | 5.65 (5.64–5.67) / 11.14 / 29.01 | 5.68 (5.67–6.03) / 11.88 / 40.10 | 5.72 / 9.99 / 14.65 | 6.94 (5.87–8.09) / 14.40 / 45.25 |
| History warm | 5.72 / 17.57 / 29.93 | 5.83 (5.76–6.25) / 12.43 / 18.04 | 6.20 (6.18–7.17) / 11.83 / 15.57 | 5.79 (5.76–6.12) / 16.55 / 27.13 | 5.61 / 10.58 / 14.21 | 9.03 (5.84–9.72) / 17.24 / 20.25 |
| Updates warm | 5.66 / 10.57 / 17.98 | 5.66 (5.63–5.68) / 11.01 / 16.86 | 5.57 (5.56–5.63) / 9.75 / 10.80 | 5.75 (5.72–5.90) / 11.69 / 17.54 | 5.56 / 12.72 / 14.15 | 8.08 (5.62–9.70) / 12.44 / 19.46 |
| Browse warm | 5.68 / 16.91 / 43.38 | 5.57 (5.53–5.57) / 11.28 / 36.49 | 5.87 (5.64–5.97) / 11.20 / 49.94 | 5.75 (5.67–8.54) / 15.62 / 64.06 | 5.97 / 10.47 / 31.70 | 7.67 (5.83–9.83) / 16.07 / 19.68 |
| Downloads warm | 5.72 / 10.70 / 16.78 | 5.70 (5.63–5.72) / 10.85 / 17.39 | 5.73 (5.57–5.81) / 11.00 / 17.45 | 5.62 (5.62–6.00) / 11.38 / 17.36 | 5.96 / 10.62 / 13.87 | 7.20 (5.69–7.73) / 13.38 / 21.57 |
| Stats warm | 5.72 / 11.52 / 252.04 | 5.71 (5.61–5.77) / 11.28 / 17.82 | 5.64 (5.63–5.65) / 10.58 / 17.50 | 5.87 (5.84–5.96) / 12.16 / 17.59 | 5.84 / 9.94 / 13.54 | 7.69 (5.71–9.36) / 15.62 / 63.91 |
| Settings warm | 5.64 / 11.32 / 19.83 | 5.65 (5.58–5.69) / 11.01 / 17.22 | 5.57 (5.55–5.74) / 11.15 / 15.53 | 5.70 (5.62–5.75) / 11.30 / 17.28 | 5.76 / 10.54 / 15.07 | 6.74 (6.38–6.96) / 12.89 / 18.41 |

Rows: "Library return #1/#2" are the warm-pass `shell:Library` visits from the rail; "Detail -> Library" is the last `library-grid` record (detail close); "Library -> Detail" is `library-detail`.

## Assessment

- Functionally the keep-alive works as designed (tests above): the library tree is reused on sidebar return and on detail close.
- Under this load the probe does not show a frame-pacing gain: Library return P50 12.17 / P95 19.63 versus 6.64 / 17.13 (P0-4 clean), but every page, including the coverless Settings page, is slower by a similar factor, so the run cannot separate P0-3 from the background load.
- Library -> Detail single-frame spikes remain (median max 214 ms) and look worse under load; they are not addressed by keep-alive (detail is still composed cold).
- A clean rerun (no Bilibili) plus a same-session P0-4 control is needed before concluding.

## Verification

- `spotlessCheck`, `detekt`, `checkFileLength`: BUILD SUCCESSFUL.
- `:desktop-app:test` full run: 1692 tests, 1 failed, 21 skipped. The failure was `DecodedReaderPageSyncTest` "cropBorders suppresses uncropped probed pageSizes and keeps visible frame on toggle" (reader, outside the shell, isDisplayed timing check under load); it passed on an immediate rerun of that class.
