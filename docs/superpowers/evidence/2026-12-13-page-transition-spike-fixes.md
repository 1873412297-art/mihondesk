# Page transition: single-frame spike fixes (2026-12-13)

Base: `ff9257544` (P0-1, P0-2, P0-4, P0-3).

## Changes

### Browse
- `DesktopPreferenceStore.snapshotProperties()` (new): an immutable copy of all properties under one lock with one file stat.
- `BrowseSourceSnapshot.kt` (new; `buildSourceStateSnapshot` moved out of `BrowsePresenterRefresh.kt`): source enabled/incognito flags, extension incognito and local source-preference values all come from **one** snapshot instead of one `@Synchronized property()` + stat per key (~170–200 per refresh with 14 extensions / ~34 sources). Remote (extension-host) preference values still take precedence, same as `getSourcePreferenceValue`.
- `BrowsePresenter.refresh()`: `getRepositories()`, `getInstalledExtensions()` and the source snapshot run on `computeDispatcher` (default `Dispatchers.Default`); after the network fetch, `selectAvailableStoreItems` runs **once** off the UI thread and the pending-update count reuses its result (`countPendingUpdatesInSelected`) instead of grouping/sorting the store again.
- A toggle that lands while a background snapshot is being built is not overwritten (`sourceStateGeneration`; the fresher local state is re-applied).
- Auto-refresh TTL: `refreshIfStale()` (10 min, `BROWSE_AUTO_REFRESH_TTL_MILLIS`) is called on every P0-3 page activation together with `reloadPreferences()`; within the TTL it neither refetches repositories nor rebuilds state. The Refresh button / add/remove repository / migration still call `refresh()` and always reload.
- `BrowseSourcesView`: NSFW source ids are precomputed once per `(installed, available)` (`nsfwSourceIdSet`, a `HashSet`) instead of `isSourceNsfw` scanning all extensions for every row and in the filter.

### Stats
- `DesktopStatsService.refresh()` is stale-while-revalidate: only the initial state shows loading; later refreshes keep the current numbers on screen and swap in place. The result goes through `StateFlow` equality, so an unchanged library (the repository has no revision counter) emits nothing and the Stats page does not recompose at all. The page no longer tears down to a spinner and rebuilds on every visit.

### Detail
- `MangaBackdropBanner`: requests the cover thumbnail (`maxThumbnailSize = DEFAULT_COVER_THUMBNAIL_SIZE`, same memory key as `MangaCover`) and checks `peekMemory` synchronously; a warm cover is drawn on frame 1 at its final alpha with no fade and no extra full-resolution decode. Misses still load asynchronously and fade in.
- `MangaDetailLoaded`: `hasCustomCover` is no longer a filesystem check during composition; `rememberHasCustomCover` (new `MangaDetailCustomCover.kt`) runs it on `Dispatchers.IO` via `produceState` (only the cover dialog/menu reads it). `MangaDetailLoaded.kt` is 392 lines (was 394).

## Tests (TDD)

- `DesktopPreferenceStoreSnapshotTest` (2): snapshot equals per-key reads and is a point-in-time copy; sees writes from another store instance.
- `BrowsePresenterRefreshTest` (4): auto refresh within TTL does not call `fetchRepository`, after TTL it does, explicit `refresh()` always does; the snapshot is built on the compute dispatcher (observed thread), never on the UI-thread dispatcher; snapshot flags match persisted values; `nsfwSourceIdSet` matches `isSourceNsfw`.
- `DesktopStatsServiceRefreshTest` (1): across two refreshes after the first load `isLoading` is never emitted, unchanged data is not re-emitted, a changed library swaps in place.
- `MangaBackdropBannerMemoryHitTest` (2): a warm thumbnail renders on the first frame (source file and disk cache deleted, so only memory can satisfy it) without the fading path; a miss starts empty.

## Machine load (not clean)

The Bilibili client (哔哩哔哩, 7 processes) was running during all runs and was left open, and kept the GPU 3D engine at 50–69%. CPU 8–16%. (The load script now matches the Chinese process name.)

```
[2026-12-13 13:30:07] before run1 cpu%=10.9,12.2 gpu3d%=68.6 heavy=[哔哩哔哩,哔哩哔哩,哔哩哔哩,哔哩哔哩,哔哩哔哩,哔哩哔哩,哔哩哔哩] topCPU=哔哩哔哩(2642) 哔哩哔哩(1604) 哔哩哔哩(1189) Grok Bot(1044) Everything(964) Grok Bot(923) java(496) magpie-bun(454)
[2026-12-13 13:31:38] after run1 cpu%=15.5,15.7 gpu3d%=50.5 heavy=[哔哩哔哩,哔哩哔哩,哔哩哔哩,哔哩哔哩,哔哩哔哩,哔哩哔哩,哔哩哔哩] topCPU=哔哩哔哩(2658) 哔哩哔哩(1608) 哔哩哔哩(1200) Grok Bot(1059) Everything(965) Grok Bot(940) java(565) magpie-bun(463)
[2026-12-13 13:33:03] after run2 cpu%=12.1,12.3 gpu3d%=51.3 heavy=[哔哩哔哩,哔哩哔哩,哔哩哔哩,哔哩哔哩,哔哩哔哩,哔哩哔哩,哔哩哔哩] topCPU=哔哩哔哩(2672) 哔哩哔哩(1611) 哔哩哔哩(1209) Grok Bot(1075) Everything(966) Grok Bot(956) java(622) magpie-bun(471)
[2026-12-13 13:34:31] after run3 cpu%=11.5,10.8 gpu3d%=68 heavy=[哔哩哔哩,哔哩哔哩,哔哩哔哩,哔哩哔哩,哔哩哔哩,哔哩哔哩,哔哩哔哩] topCPU=哔哩哔哩(2686) 哔哩哔哩(1614) 哔哩哔哩(1219) Grok Bot(1090) Grok Bot(970) Everything(967) java(681) magpie-bun(480)
[2026-12-13 13:36:10] after jfr run cpu%=9.6,7.9 gpu3d%=67.8 heavy=[哔哩哔哩,哔哩哔哩,哔哩哔哩,哔哩哔哩,哔哩哔哩,哔哩哔哩,哔哩哔哩] topCPU=哔哩哔哩(2702) 哔哩哔哩(1619) 哔哩哔哩(1231) Grok Bot(1106) Grok Bot(986) Everything(968) java(777) magpie-bun(489)
```

## Probe runs

Three runs with `run_probe.ps1` (`MIHON_PAGE_TRANSITION_CYCLE=1`, `EXIT=1`), raw JSONL not committed: `%LOCALAPPDATA%/Temp/page-transition-probe/spike-fix-run1.jsonl .. spike-fix-run3.jsonl`, plus one JFR/GC run (`spike-fix-jfr.jsonl`).

### Comparison (ms, P50 / P95 / max; Spike-Fix = median of 3 runs, P50 range in brackets, worst max in brackets)

| Transition | Baseline | P0-2 median | P0-4 clean median | P0-3 median (Bilibili) | **Spike-Fix median (range)** (Bilibili + GPU 50–69%) |
|---|---|---|---|---|---|
| Library cold | 8.96 / 105.94 / 136.61 | 9.70 (6.12–10.17) / 18.02 / 30.57 | 10.96 (10.27–11.16) / 18.54 / 20.63 | 9.98 (7.69–12.09) / 19.44 / 22.33 | **10.35** (8.40–11.84) / **18.80** / **19.11** (max 25.86) |
| Library return #1 | 9.08 / 27.35 / 40.49 | 9.19 (6.51–9.57) / 14.71 / 18.07 | 6.64 (5.93–9.73) / 17.13 / 17.82 | 12.17 (7.95–13.64) / 19.63 / 20.31 | **10.77** (9.97–11.10) / **18.25** / **19.73** (max 23.43) |
| Library return #2 | 9.54 / 18.53 / 37.08 | 7.76 (7.52–10.47) / 17.37 / 18.77 | n/a | 11.93 (5.69–13.84) / 15.89 / 19.46 | **10.17** (9.99–10.75) / **17.42** / **18.27** (max 18.92) |
| Detail -> Library | 7.59 / 17.22 / 21.60 | 6.41 (5.88–6.91) / 17.17 / 20.79 | 9.56 (5.86–9.63) / 17.30 / 18.00 | 12.26 (9.24–12.34) / 18.31 / 47.10 | **6.50** (5.88–9.33) / **16.18** / **22.36** (max 23.43) |
| Library -> Detail | 10.94 / 42.94 / 102.31 | 9.38 (5.95–9.98) / 46.86 / 110.21 | 10.91 (10.61–11.49) / 125.05 / 126.82 | 12.41 (10.83–67.14) / 180.40 / 213.94 | **9.44** (8.42–10.31) / **74.71** / **140.96** (max 178.09) |
| History cold | 5.80 / 16.22 / 34.23 | 5.76 (5.68–5.79) / 12.36 / 23.84 | 5.94 (5.74–6.65) / 16.59 / 19.19 | 9.37 (6.00–10.43) / 17.38 / 21.92 | **6.27** (5.87–6.37) / **15.09** / **20.07** (max 21.23) |
| History warm | 5.72 / 17.57 / 29.93 | 6.20 (6.18–7.17) / 11.83 / 15.57 | 5.79 (5.76–6.12) / 16.55 / 27.13 | 9.03 (5.84–9.72) / 17.24 / 20.25 | **6.57** (6.20–8.85) / **15.55** / **19.13** (max 23.76) |
| Updates cold | 5.63 / 10.65 / 16.79 | 5.60 (5.52–5.66) / 10.23 / 11.92 | 5.78 (5.67–5.80) / 11.93 / 17.53 | 6.23 (5.80–6.80) / 13.94 / 18.25 | **5.78** (5.75–5.83) / **13.81** / **15.17** (max 18.21) |
| Updates warm | 5.66 / 10.57 / 17.98 | 5.57 (5.56–5.63) / 9.75 / 10.80 | 5.75 (5.72–5.90) / 11.69 / 17.54 | 8.08 (5.62–9.70) / 12.44 / 19.46 | **6.96** (5.91–6.97) / **11.27** / **17.87** (max 18.63) |
| Browse cold | 7.55 / 33.04 / 95.53 | 5.80 (5.63–8.38) / 17.09 / 108.44 | 5.68 (5.65–5.80) / 19.23 / 102.24 | 6.46 (6.45–9.73) / 26.08 / 150.52 | **6.07** (5.78–9.44) / **19.84** / **194.48** (max 204.50) |
| Browse warm | 5.68 / 16.91 / 43.38 | 5.87 (5.64–5.97) / 11.20 / 49.94 | 5.75 (5.67–8.54) / 15.62 / 64.06 | 7.67 (5.83–9.83) / 16.07 / 19.68 | **6.88** (6.22–8.52) / **14.06** / **17.31** (max 17.56) |
| Downloads cold | 5.65 / 15.95 / 25.51 | 5.64 (5.54–5.71) / 10.61 / 18.24 | 6.00 (5.77–7.18) / 16.75 / 28.81 | 6.72 (5.67–9.17) / 19.70 / 60.04 | **7.60** (5.61–8.68) / **13.05** / **20.76** (max 65.73) |
| Downloads warm | 5.72 / 10.70 / 16.78 | 5.73 (5.57–5.81) / 11.00 / 17.45 | 5.62 (5.62–6.00) / 11.38 / 17.36 | 7.20 (5.69–7.73) / 13.38 / 21.57 | **6.08** (6.00–8.63) / **16.87** / **17.53** (max 17.91) |
| Stats cold | 5.78 / 15.76 / 92.09 | 5.65 (5.57–5.69) / 11.24 / 125.49 | 6.90 (5.77–8.59) / 17.35 / 150.71 | 8.07 (6.08–8.27) / 19.17 / 221.91 | **8.43** (7.55–9.26) / **17.11** / **203.82** (max 223.29) |
| Stats warm | 5.72 / 11.52 / 252.04 | 5.64 (5.63–5.65) / 10.58 / 17.50 | 5.87 (5.84–5.96) / 12.16 / 17.59 | 7.69 (5.71–9.36) / 15.62 / 63.91 | **6.09** (5.62–7.96) / **12.01** / **16.84** (max 17.29) |
| Settings cold | 5.97 / 16.46 / 24.80 | 5.65 (5.64–5.67) / 11.14 / 29.01 | 5.68 (5.67–6.03) / 11.88 / 40.10 | 6.94 (5.87–8.09) / 14.40 / 45.25 | **8.74** (5.74–8.96) / **16.25** / **19.26** (max 26.64) |
| Settings warm | 5.64 / 11.32 / 19.83 | 5.57 (5.55–5.74) / 11.15 / 15.53 | 5.70 (5.62–5.75) / 11.30 / 17.28 | 6.74 (6.38–6.96) / 12.89 / 18.41 | **7.97** (5.95–8.52) / **14.18** / **18.46** (max 19.37) |

### Reading
- Library -> Detail: P95 180.40 -> 74.71 ms and median max 213.94 -> 140.96 ms versus P0-3 (similar CPU load, GPU heavier now). Detail -> Library P50 12.26 -> 6.50 ms.
- Stats cold and Browse cold still show one 190–205 ms frame per cold visit (Stats: early frame in the JFR run 184.61 ms; Browse: early 120.39 ms). Warm visits to both are clean (max ≤ 17.3 ms), so the remaining cost is first-composition / first-draw only.
- Settings cold P50 8.74 ms versus 5.68 ms clean shows that this whole session is inflated by the background load; P50/P95 rows are not directly comparable to the clean P0-4 rerun.

## JFR + GC/safepoint (one probe cycle)

`-XX:StartFlightRecording=settings=profile` + `-Xlog:gc*,safepoint`, passed through a temporary, uncommitted `MIHON_PROBE_JVM_ARGS` hook in `desktop-app/build.gradle.kts` (reverted with `git checkout` right after the run).

GC (G1, max heap 8096 MB):
- 16 pauses in the cycle, total 53.4 ms; **max pause 8.36 ms** (`GC(11) Pause Young (Concurrent Start) (Metadata GC Threshold) 63M->59M`), next 7.44 ms (also Metadata GC Threshold), all others ≤ 5.1 ms. JFR `gc-pauses`: median 3.14 ms, P95 8.28 ms.
- Heap after GC peaks at ~59 MB; no Full GC, no allocation stall, no humongous pressure in the log.
- Safepoints: 48, max total 8.62 ms (the same metadata-triggered GC), 4 over 5 ms.
- Verdict: **P0-4's 128 MB bitmap cache does not cause GC pressure** here. A ≤ 8 ms pause cannot explain 120–200 ms frames; the two largest pauses are triggered by class metadata growth (class loading), not bitmap allocation.

Hot frames:
- Over the whole cycle JFR got only 27 Java execution samples on `AWT-EventQueue-0` (52 in total), spread over Compose composition/measure (`LazyGridMeasuredItemProvider.getAndMeasure`, `TextStringSimpleNode.<init>`, `SlotWriter.close`, color-space conversion), with no dominant Java method. The `selectAvailableStoreItems` sample now appears on a `DefaultDispatcher` worker, not on the UI thread.
- Native samples on the UI thread: `Direct3DRedrawer.createDirectXDevice` / `chooseAdapter` (window/redrawer creation), `Inflater.inflate` (resource/font/class decompression during first use), `PictureRecorder.finishRecordingAsPicture`, `Paragraph.paint`, `Direct3DContextHandler.flush`.
- Conclusion: the remaining 120–200 ms cold-visit frames are not Java computation on the UI thread (and not GC). They line up with first-use native work — Skia/Direct3D pipeline and shader setup for new draw types (blur, Canvas charts, new text runs), first paragraph shaping, resource inflation — which is amplified by the GPU being shared with Bilibili. `jdk.ClassLoad` is disabled in the `profile` settings, so class-loading counts are not available from this recording; the metadata-threshold GCs show class loading continues into the cycle.

## Verification

- `spotlessCheck`, `detekt`, `checkFileLength`: BUILD SUCCESSFUL (after splitting `BackdropImage` out of `MangaBackdropBanner` for detekt's cognitive-complexity rule).
- `:desktop-app:test` full run (after the probe runs, Bilibili still open): BUILD SUCCESSFUL, 371 suites / 1702 tests / 0 failures / 0 errors / 22 skipped. The first full run during development had the known flaky `DecodedReaderPageSyncTest` "cropBorders suppresses uncropped probed pageSizes…" failing once under load; it passed in this run.

## Next step

1. Warm the first-use native paths at idle after startup (render Stats chart/progress, a blurred backdrop and the Browse list once off-screen, or pre-compose those pages in the P0-3 keep-alive host while idle), then re-probe.
2. Re-run the probe on an idle GPU (Bilibili closed) for clean numbers, with `jdk.ClassLoad` + `jdk.NativeMethodSample` at a higher rate to pin the first-frame cost per page.
