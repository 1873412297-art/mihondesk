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
