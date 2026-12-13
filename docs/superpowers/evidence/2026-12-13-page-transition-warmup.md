# Page transition: post-startup idle warmup (2026-12-13)

Base: `a66804db0` (P0-1, P0-2, P0-4, P0-3, Spike-Fix).

## Changes

- `KeepAlivePages`: new `warmKey` / `onWarmed`. A warming page (not the active key) is composed if new, then measured, placed **under** the active page (`zIndex = -1`) and drawn at `KEEP_ALIVE_WARM_ALPHA = 0.01f` (Skia drops alpha-0 layers, so 0 would build nothing) for `KEEP_ALIVE_WARM_FRAMES = 2` frames; then `onWarmed` fires and the caller clears `warmKey`, leaving an ordinary unplaced hidden page. While warming the page sees `LocalShellPageActive = false` (no back handler, no probe, no on-enter effects) and the new `LocalShellPageWarming = true`; all pointer changes are consumed in the Initial pass before its children; `focusProperties.onEnter` cancels any focus entering it (plus a clear-focus fallback after the warm frames). Selecting the page while it warms activates the same composition (no second mount) and reports it warmed.
- `ui/warmup/NativeDrawWarmup.kt` (new): a 48dp, 1% alpha, semantics-cleared, non-focusable overlay drawing a small bitmap with `Modifier.blur(24.dp)` (backdrop blur), bold/semibold/regular/medium Material3 text with the CJK page/stat glyphs, Canvas arcs + round rect and a `LinearProgressIndicator`; reports done after 2 frames and is then removed (not composed any more).
- `ui/warmup/StartupPageWarmup.kt` (new): `StartupPageWarmupState` runs ordered steps (settle 3 frames + 600 ms, 200 ms pause between steps, per-step ready timeout 1.5 s and step timeout 2 s); `StartupWarmupSignal` runs it once per process, exposes `done`, and `MIHON_STARTUP_WARMUP=0` disables it (A/B probing); `LocalStartupWarmupEnabled` (default false, so tests/previews are unaffected).
- `ShellDestinationContent`: once the splash is gone (`AppWindowContent` provides `LocalStartupWarmupEnabled = !showFirstRunSplash`) it calls `onRefreshStats` (stats are computed on `Dispatchers.IO`), then runs NativeDraw → Browse → Stats (after stats data is loaded) → Browse again (600 ms later, to draw the loaded list).
- `BrowseContentView`: the on-visit reload (`reloadPreferences` + TTL `refreshIfStale`) also runs while the page is warming, so the warm draw covers real content. Note: this moves Browse's first repository fetch from the first visit to ~1 s after the splash.
- `PageTransitionProbeCycle`: after its startup wait it also waits (≤10 s) for `StartupWarmupSignal.done`, so cold visits measure warmed pages and the warmup never overlaps a recorded transition.

## Tests

- `KeepAlivePagesWarmTest` (4): warming an unvisited page mounts it with `LocalShellPageActive=false`/`LocalShellPageWarming=true`, its `DesktopBackHandler` does not consume Back, it is unplaced after the warm frames and keeps its composition/state on the real visit; a warming page gets no click; selecting a warming page activates the same composition; a warming page that calls `requestFocus()` on first composition does not take focus from the active page.
- `StartupPageWarmupTest` (3): native overlay mounts, reports done and is disposed (no node left); steps run in order after ready and leave nothing warming; once-per-process start + env disable.

## Machine load (heavy, not comparable to clean runs)

PetitPlanet (a game) and the Bilibili client (哔哩哔哩, 6 processes) were running during all three runs and were left open. GPU 3D engines summed 107–125%, CPU 19–31%. Settings cold P50 is ~14 ms here vs 5.68 ms clean and 8.74 ms in the Spike-Fix session, so **every P50/P95 is inflated ~2.5×**; only the per-page max (first-use spikes) is meaningful.

```
[2026-12-13 14:12:31] before run1 cpu%=28.8,30.7 gpu3d%=117.8 heavy=[PetitPlanet,哔哩哔哩 x5]
[2026-12-13 14:17:04] after run1 cpu%=23.5,18.6 gpu3d%=125 heavy=[PetitPlanet,哔哩哔哩 x5]
[2026-12-13 14:21:15] after run2 cpu%=22.8,23.2 gpu3d%=107.5 heavy=[PetitPlanet,哔哩哔哩 x5]
```

## Probe runs

`run_probe.ps1` ×3 (`%LOCALAPPDATA%/Temp/page-transition-probe/warmup-run1..3.jsonl`, not committed).

### Comparison (ms, P50 / P95 / max; Warmup = median of 3 runs, P50 range in brackets, worst max in brackets)

| Transition | Baseline | P0-2 median | P0-4 clean median | Spike-Fix median (Bilibili, GPU 50–69%) | **Warmup median (range)** (PetitPlanet + Bilibili, GPU 107–125%) |
|---|---|---|---|---|---|
| Library cold | 8.96 / 105.94 / 136.61 | 9.70 / 18.02 / 30.57 | 10.96 / 18.54 / 20.63 | 10.35 / 18.80 / 19.11 | **23.26 (18.07–24.05) / 34.83 / 35.88 (max 37.57)** |
| Library return #1 | 9.08 / 27.35 / 40.49 | 9.19 / 14.71 / 18.07 | 6.64 / 17.13 / 17.82 | 10.77 / 18.25 / 19.73 | **20.38 (20.22–22.40) / 33.45 / 35.03 (max 35.98)** |
| Detail -> Library | 7.59 / 17.22 / 21.60 | 6.41 / 17.17 / 20.79 | 9.56 / 17.30 / 18.00 | 6.50 / 16.18 / 22.36 | **18.12 (14.90–24.61) / 32.74 / 50.35 (max 64.07)** |
| Library -> Detail | 10.94 / 42.94 / 102.31 | 9.38 / 46.86 / 110.21 | 10.91 / 125.05 / 126.82 | 9.44 / 74.71 / 140.96 | **81.83 (20.29–107.11) / 298.71 / 298.71 (max 314.77)** |
| History cold | 5.80 / 16.22 / 34.23 | 5.76 / 12.36 / 23.84 | 5.94 / 16.59 / 19.19 | 6.27 / 15.09 / 20.07 | **13.72 (13.31–17.60) / 30.11 / 30.86 (max 35.54)** |
| Browse cold | 7.55 / 33.04 / 95.53 | 5.80 / 17.09 / 108.44 | 5.68 / 19.23 / 102.24 | 6.07 / 19.84 / 194.48 | **14.49 (12.81–15.58) / 34.24 / 51.93 (max 52.44)** |
| Browse warm | 5.68 / 16.91 / 43.38 | 5.87 / 11.20 / 49.94 | 5.75 / 15.62 / 64.06 | 6.88 / 14.06 / 17.31 | **14.71 (8.62–16.16) / 24.12 / 35.09 (max 39.79)** |
| Stats cold | 5.78 / 15.76 / 92.09 | 5.65 / 11.24 / 125.49 | 6.90 / 17.35 / 150.71 | 8.43 / 17.11 / 203.82 | **15.18 (14.04–15.82) / 32.00 / 64.91 (max 84.23)** |
| Stats warm | 5.72 / 11.52 / 252.04 | 5.64 / 10.58 / 17.50 | 5.87 / 12.16 / 17.59 | 6.09 / 12.01 / 16.84 | **15.77 (13.78–15.97) / 27.53 / 31.36 (max 33.15)** |
| Settings cold | 5.97 / 16.46 / 24.80 | 5.65 / 11.14 / 29.01 | 5.68 / 11.88 / 40.10 | 8.74 / 16.25 / 19.26 | **14.28 (13.78–16.29) / 30.46 / 38.82 (max 46.89)** |

### Reading
- **Browse cold**: max 194.48 → 51.93 ms (worst 52.44; first frame 18–27 ms, was 120–194 ms) even under roughly twice the GPU load. The remaining ~52 ms is a late frame, at the level of the other pages' worst frames in this session.
- **Stats cold**: max 203.82 → 64.91 ms (worst 84.23); first frame 20–30 ms (was up to 184 ms). The late 62–84 ms frame is likely the bars/progress entrance animation or the first real chart draw under GPU contention; Stats warm is 31–33 ms like all pages here.
- **Library cold** (startup): no spike; max 32.6–37.6 ms with every frame inflated (P50 ~23 ms vs ~10 ms) by the load — no warmup work overlaps it (the probe waits for `StartupWarmupSignal.done`). Not comparable in absolute terms to clean runs.
- **Library -> Detail**: **not improved under this load** — 282–315 ms first frame with only 7 frames in a 600 ms window, i.e. the GPU was starved by the game. The detail page itself is still composed cold (only the blur/text/chart native paths are warmed), so this needs a clean rerun before any conclusion.
- Clean (idle GPU) numbers are still outstanding: rerun `warmup-run1..3` with PetitPlanet and Bilibili closed, plus one run with `MIHON_STARTUP_WARMUP=0` as the A/B control.

## Verification

- `spotlessCheck`, `detekt`, `checkFileLength`: BUILD SUCCESSFUL (after splitting `KeepAliveSlotEffects` / `slotPointers` out of `KeepAliveSlot` for detekt's cognitive-complexity rule).
- :desktop-app:test full run (after the probes, same load): BUILD SUCCESSFUL in 8m 57s, 373 suites / 1709 tests / 0 failures / 0 errors / 22 skipped.


---

## Clean A/B rerun (idle GPU, 2026-12-13 15:39–15:48 UTC+8)

Same build (`cf3a35c57`). 3 runs with warmup ON (`warmup-clean-run1..3.jsonl`, default) and 3 control runs with warmup OFF (`warmup-off-run1..3.jsonl`, `MIHON_STARTUP_WARMUP=0`), all via `run_probe.ps1`. Raw files are in `%LOCALAPPDATA%/Temp/page-transition-probe/` and are not committed.

### Env propagation check
`run_probe.ps1` sets only the three `MIHON_PAGE_TRANSITION_*` variables and then runs `gradlew.bat :desktop-app:run`. `MIHON_STARTUP_WARMUP` was set in the runner script that calls it, so the child process inherits it. That it reached the app JVM is confirmed by the log: with warmup ON, "cycle cold pass" starts ~6.0–6.2 s after "cycle warmup 4000 ms". With warmup OFF it starts ~15.1 s after, because the disabled warmup never calls `markDone()` and the cycle waits out its 10 s timeout. The OFF frame data agrees: Browse and Stats cold show their old spikes again.

### Machine load (clean)
No PetitPlanet and no 哔哩哔哩 during any run. Steam/steamwebhelper were running but idle. CPU was 3–14%, GPU 3D 2–6%. No user application was closed.

```
[2026-12-13 15:37:23] snapshot (before) cpu%=5.8,9.8 gpu3d%=5.1 heavy=[] topCPU=java(2451) Grok Bot(2273) Grok Bot(1910) magpie-bun(1132) Everything(1094) MHostProcess.dll(579) DeepSeek Harness(438) QQ(401) DeepSeek Harness(367) obsidian-prism-watcher(283)
[2026-12-13 15:39:35] before ON run1 cpu%=10.2,11.3 gpu3d%=5.6 heavy=[] topCPU=java(2451) Grok Bot(2300) Grok Bot(1931) magpie-bun(1144) Everything(1094) MHostProcess.dll(583) DeepSeek Harness(438) QQ(402)
[2026-12-13 15:41:07] after ON run1 cpu%=5.9,7.1 gpu3d%=5.3 heavy=[] topCPU=java(2508) Grok Bot(2320) Grok Bot(1944) magpie-bun(1153) Everything(1095) MHostProcess.dll(587) DeepSeek Harness(438) QQ(403)
[2026-12-13 15:42:33] after ON run2 cpu%=9.4,9.8 gpu3d%=2.4 heavy=[] topCPU=java(2563) Grok Bot(2334) Grok Bot(1958) magpie-bun(1161) Everything(1096) MHostProcess.dll(590) DeepSeek Harness(438) QQ(405)
[2026-12-13 15:44:00] after ON run3 cpu%=13.6,13.4 gpu3d%=2.4 heavy=[] topCPU=java(2618) Grok Bot(2349) Grok Bot(1972) magpie-bun(1170) Everything(1097) MHostProcess.dll(593) DeepSeek Harness(438) QQ(406)
[2026-12-13 15:44:05] before OFF run1 cpu%=8.2,7.2 gpu3d%=3.2 heavy=[] topCPU=java(2618) Grok Bot(2350) Grok Bot(1973) magpie-bun(1170) Everything(1097) MHostProcess.dll(593) DeepSeek Harness(438) QQ(406)
[2026-12-13 15:45:36] after OFF run1 cpu%=9,7.3 gpu3d%=2.6 heavy=[] topCPU=java(2668) Grok Bot(2364) Grok Bot(1987) magpie-bun(1180) Everything(1097) MHostProcess.dll(597) DeepSeek Harness(438) QQ(407)
[2026-12-13 15:47:06] after OFF run2 cpu%=5.7,5.3 gpu3d%=2.5 heavy=[] topCPU=java(2716) Grok Bot(2376) Grok Bot(2000) magpie-bun(1189) Everything(1098) MHostProcess.dll(600) DeepSeek Harness(438) QQ(408)
[2026-12-13 15:48:35] after OFF run3 cpu%=2.8,5.4 gpu3d%=2.5 heavy=[] topCPU=java(2764) Grok Bot(2389) Grok Bot(2013) magpie-bun(1197) Everything(1099) MHostProcess.dll(603) DeepSeek Harness(438) QQ(409)
```

### A/B comparison (ms; P50 / P95 / max = median of 3 runs; P50 range in brackets; worst max in brackets)

| Transition | Baseline | P0-4 clean median | Spike-Fix median (Bilibili) | **Warmup ON, clean** | **Warmup OFF, clean** |
|---|---|---|---|---|---|
| Library cold | 8.96 / 105.94 / 136.61 | 10.96 / 18.54 / 20.63 | 10.35 / 18.80 / 19.11 | **7.13** (5.65–7.64) / **12.16** / **16.11** (21.66) | **5.73** (5.65–6.55) / **12.98** / **18.37** (20.39) |
| Library return #1 | 9.08 / 27.35 / 40.49 | 6.64 / 17.13 / 17.82 | 10.77 / 18.25 / 19.73 | **6.25** (5.59–7.55) / **11.11** / **15.30** (16.44) | **6.09** (5.62–6.40) / **11.53** / **14.46** (16.92) |
| Library return #2 | 9.54 / 18.53 / 37.08 | n/a | 10.17 / 17.42 / 18.27 | **5.72** (5.61–5.74) / **15.03** / **17.16** (19.29) | **5.63** (5.61–5.63) / **8.77** / **10.66** (21.55) |
| Detail -> Library | 7.59 / 17.22 / 21.60 | 9.56 / 17.30 / 18.00 | 6.50 / 16.18 / 22.36 | **5.62** (5.61–5.66) / **10.36** / **20.52** (26.14) | **5.56** (5.56–5.58) / **6.44** / **14.71** (17.29) |
| Library -> Detail | 10.94 / 42.94 / 102.31 | 10.91 / 125.05 / 126.82 | 9.44 / 74.71 / 140.96 | **5.61** (5.59–6.78) / **34.96** / **161.07** (185.28) | **5.59** (5.57–5.63) / **31.25** / **120.21** (147.99) |
| History cold | 5.80 / 16.22 / 34.23 | 5.94 / 16.59 / 19.19 | 6.27 / 15.09 / 20.07 | **5.61** (5.58–5.66) / **11.14** / **16.80** (19.43) | **5.60** (5.59–5.61) / **8.68** / **13.01** (16.02) |
| History warm | 5.72 / 17.57 / 29.93 | 5.79 / 16.55 / 27.13 | 6.57 / 15.55 / 19.13 | **5.58** (5.53–5.59) / **7.26** / **10.47** (16.21) | **5.57** (5.54–5.59) / **7.46** / **9.66** (16.02) |
| Updates cold | 5.63 / 10.65 / 16.79 | 5.78 / 11.93 / 17.53 | 5.78 / 13.81 / 15.17 | **5.55** (5.54–5.57) / **6.00** / **6.97** (15.96) | **5.54** (5.53–5.56) / **6.24** / **7.24** (7.35) |
| Updates warm | 5.66 / 10.57 / 17.98 | 5.75 / 11.69 / 17.54 | 6.96 / 11.27 / 17.87 | **5.55** (5.53–5.56) / **6.03** / **8.22** (10.18) | **5.55** (5.55–5.56) / **6.13** / **6.56** (15.52) |
| Browse cold | 7.55 / 33.04 / 95.53 | 5.68 / 19.23 / 102.24 | 6.07 / 19.84 / 194.48 | **5.59** (5.54–5.59) / **7.12** / **17.17** (24.49) | **5.54** (5.53–5.57) / **6.78** / **114.66** (162.00) |
| Browse warm | 5.68 / 16.91 / 43.38 | 5.75 / 15.62 / 64.06 | 6.88 / 14.06 / 17.31 | **5.56** (5.56–5.58) / **6.04** / **6.62** (7.39) | **5.56** (5.55–5.57) / **6.11** / **6.56** (6.77) |
| Downloads cold | 5.65 / 15.95 / 25.51 | 6.00 / 16.75 / 28.81 | 7.60 / 13.05 / 20.76 | **5.60** (5.57–5.61) / **7.45** / **32.28** (38.75) | **5.59** (5.56–5.59) / **8.26** / **29.53** (32.84) |
| Downloads warm | 5.72 / 10.70 / 16.78 | 5.62 / 11.38 / 17.36 | 6.08 / 16.87 / 17.53 | **5.54** (5.53–5.55) / **6.11** / **6.85** (10.12) | **5.55** (5.54–5.56) / **6.17** / **6.43** (6.47) |
| Stats cold | 5.78 / 15.76 / 92.09 | 6.90 / 17.35 / 150.71 | 8.43 / 17.11 / 203.82 | **5.56** (5.56–5.56) / **6.32** / **43.79** (53.64) | **5.55** (5.53–5.60) / **10.11** / **151.47** (205.08) |
| Stats warm | 5.72 / 11.52 / 252.04 | 5.87 / 12.16 / 17.59 | 6.09 / 12.01 / 16.84 | **5.54** (5.54–5.55) / **5.95** / **6.59** (6.81) | **5.57** (5.54–5.60) / **6.30** / **8.66** (15.11) |
| Settings cold | 5.97 / 16.46 / 24.80 | 5.68 / 11.88 / 40.10 | 8.74 / 16.25 / 19.26 | **5.56** (5.54–5.56) / **6.22** / **18.41** (20.74) | **5.54** (5.52–5.54) / **6.21** / **25.41** (40.40) |
| Settings warm | 5.64 / 11.32 / 19.83 | 5.70 / 11.30 / 17.28 | 7.97 / 14.18 / 18.46 | **5.53** (5.51–5.55) / **6.07** / **6.41** (6.82) | **5.54** (5.54–5.60) / **6.04** / **6.53** (6.62) |

### Early vs late max (ms, per run 1 / 2 / 3)

| Transition | ON early | ON late | OFF early | OFF late |
|---|---|---|---|---|
| Browse cold | 7.83 / 6.13 / 9.12 | 24.49 / 15.59 / 17.17 | 162.00 / 81.69 / 114.66 | 56.12 / 20.31 / 63.88 |
| Stats cold | 8.16 / 7.14 / 9.38 | 43.79 / 53.64 / 36.55 | 205.08 / 128.26 / 10.52 | 35.13 / 41.09 / 151.47 |
| Library -> Detail | 151.38 / 161.07 / 185.28 | 104.46 / 96.77 / 117.67 | 103.97 / 101.12 / 147.99 | 73.20 / 120.21 / 85.00 |
| Library cold | 16.11 / 20.32 / 15.69 | 15.21 / 21.66 / 12.41 | 17.25 / 20.39 / 17.95 | 18.37 / 17.60 / 15.26 |

### Updated verdict
- **Browse cold: fixed.** Max median 114.66 -> 17.17 ms (worst 162.00 -> 24.49). The early first-frame spike (82–162 ms OFF) is gone (6–9 ms ON). The remaining max is a late frame of 16–24 ms.
- **Stats cold: largely fixed.** Max median 151.47 -> 43.79 ms (worst 205.08 -> 53.64). The first frame is 7–9 ms ON. A late frame of 37–54 ms remains, probably the chart/progress entrance animation or data swap.
- **Library cold: no regression in spikes.** Max is 15.7–21.7 ms ON vs 18.0–20.4 ms OFF, and P95 is 12.16 vs 12.98. The P50 median is 7.13 ON vs 5.73 OFF, but run 1 ON was 5.65, so this is run-to-run variance on the library grid, not a warmup overlap (the probe waits for warmup to finish).
- **Library -> Detail: not helped, and looks slightly worse.** Max median 161.07 ms ON (151 / 161 / 185) vs 120.21 ms OFF (104 / 120 / 148). Both the early frame (151–185 vs 101–148) and the late frame (97–118 vs 73–120) are larger with warmup ON. The detail page is still composed cold on first open; the warmup only covers the blur, text and chart draw paths. The suspected cause is that the warmed, kept-alive Browse and Stats trees stay in memory and recompose when shell state changes (for example when the detail opens and the library selection changes), which adds work to the detail's first frames. This is not proven; it would need a JFR or recomposition check.
- **Small costs elsewhere with ON:** Library return #2 P95 15.03 vs 8.77, Detail -> Library P95 10.36 vs 6.44 (max 20.52 vs 14.71), History cold max 16.80 vs 13.01. These are small next to the Browse/Stats gains but point the same way.
- **Detail-page pre-warming: still worth doing.** Library -> Detail is now the only transition with a 100 ms+ spike (151–185 ms with warmup ON). Two options: (a) pre-compose the detail page (loading shell + loaded layout + blurred backdrop) at idle, if the detail can be mounted without a selected manga; (b) first check whether kept-alive hidden pages recomposing on shell-state changes cause the ON regression, e.g. freeze hidden slots' inputs or skip the Browse/Stats re-warm. If (b) explains it, fixing it may bring detail back to the OFF level (~120 ms), which is still a spike, so detail pre-warming remains the real fix.
