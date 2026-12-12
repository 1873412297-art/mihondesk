# Page-transition frame pacing after P0-4 (2026-12-12)

P0-4 targets the cover pipeline: synchronous memory hits, a byte-budget memory cache and in-flight request
de-duplication. Probe code (c59c56cdc) is unchanged.

## What changed

| Area | Before | After |
| --- | --- | --- |
| Memory lookup order | `load` computed the thumbnail key first (CDN mirror list, sha256, `Files.isRegularFile`, `getLastModifiedTime`) and only then looked in memory | `load` looks up a request-level `ImageMemoryKey` (uri, mangaId, localMangaPath, maxThumbnailSize) before any disk work |
| UI-thread lookup | none | `DesktopImageLoader.peekMemory(request)`: memory only, no filesystem access, no hashing |
| MangaCover | always started with `bitmap = null`, launched `load`, ran a 200 ms fade | on a sync hit the bitmap is set on frame 1 with no placeholder, no `load` and no fade layer; misses keep the async load and fade |
| Memory cache | 120-entry LRU | `ImageMemoryCache`: 128 MB byte-budget LRU (w x h x 4, floor of 1 px), configurable via `maxMemoryBytes`; a bitmap held under several keys is counted once |
| Concurrent loads | each caller decoded/fetched separately | `ImageLoadCoalescer` shares one job per request; a cancelled waiter does not cancel it for others; the job is cancelled when the last waiter leaves; HTTP-error callbacks of all waiters are fanned out |
| Invalidation | custom-cover UI paths called `clearMemoryCache()`; the reader's "set as cover" relied on the mtime in the thumbnail key | `CustomCoverManager` notifies listeners on set/remove; the loader evicts that manga's request and custom_ entries (`invalidate(mangaId)`). An epoch counter stops loads that started before an invalidation from repopulating the cache |

Headers and the error callback are not part of the memory key, matching the existing disk keys. Known trade-off:
an external edit to a local cover file during a session is no longer noticed until the entry is evicted,
`clearMemoryCache()` runs or the app restarts (thumbnail requests used to re-check the file mtime on every load).

## Measurement caveat: these runs are not comparable to earlier ones

The three P0-4 runs were taken while another program started at 19:42 (PetitPlanet, about 3000 s of CPU
within the hour) and Bilibili were running on Dill. Every page got 2-3x slower, including pages with no covers at
all (Settings cold P50 5.65 -> 13.37 ms, Updates warm 5.57 -> 11.84 ms). P0-4 touches only cover loading, so this
uniform regression comes from the machine load, not from the change. A same-session control run at P0-2 is needed
before drawing any conclusion. This table records the raw numbers only.

Ordering note: in these runs the probe did not emit a separate first `shell:Library` cold record at startup; the
rows were matched by their position in the cycle (startup grid, first return from sidebar, second return, detail,
back from detail).

## Method

Dill, default ANGLE backend, 180 Hz (vsync about 5.56 ms), gradlew :desktop-app:run against %APPDATA%/MihonW,
600 ms withFrameNanos sample per change, automated cycle (MIHON_PAGE_TRANSITION_REPORT, MIHON_PAGE_TRANSITION_CYCLE=1,
MIHON_PAGE_TRANSITION_EXIT=1). Medians are the median of 3 runs; baseline is the single baseline run.
Raw JSONL (not committed): %LOCALAPPDATA%/Temp/page-transition-probe/p0-4-run1.jsonl .. p0-4-run3.jsonl.

## Baseline / P0-1 median / P0-2 median / P0-4 median (P0-4 range), ms

| Transition | P50 | P95 | Max | >2x vsync frames |
| --- | --- | --- | --- | --- |
| Library first shell entry (cold) | 8.96 / 9.40 / 9.70 / **–** | 105.94 / 17.26 / 18.02 / **–** | 136.61 / 28.83 / 30.57 / **–** | 13 / 21 / 21 / **–** |
| library-grid startup (cold) | 8.96 / 9.40 / 9.70 / **20.77** (20.13–22.95) | 105.94 / 17.26 / 18.02 / **45.19** (39.85–48.91) | 136.61 / 28.83 / 30.57 / **89.12** (74.24–89.62) | 13 / 21 / 21 / **23** (22–26) |
| History cold | 5.80 / 6.04 / 5.76 / **16.04** (13.21–17.01) | 16.22 / 15.58 / 12.36 / **30.62** (30.17–31.77) | 34.23 / 26.67 / 23.84 / **35.75** (34.41–43.59) | 8 / 7 / 8 / **29** (26–32) |
| Updates cold | 5.63 / 5.68 / 5.60 / **13.37** (12.99–14.69) | 10.65 / 10.05 / 10.23 / **28.07** (23.67–28.57) | 16.79 / 17.48 / 11.92 / **33.06** (27.69–34.46) | 4 / 2 / 1 / **26** (25–30) |
| Browse cold | 7.55 / 5.82 / 5.80 / **18.08** (17.28–18.75) | 33.04 / 18.40 / 17.09 / **80.20** (72.30–81.54) | 95.53 / 79.90 / 108.44 / **146.48** (145.29–153.08) | 8 / 8 / 6 / **19** (18–22) |
| Downloads cold | 5.65 / 5.68 / 5.64 / **13.92** (13.32–15.72) | 15.95 / 11.13 / 10.61 / **34.16** (32.47–39.31) | 25.51 / 21.26 / 18.24 / **44.88** (44.86–65.97) | 13 / 5 / 3 / **24** (23–27) |
| Stats cold | 5.78 / 5.60 / 5.65 / **15.79** (14.70–16.84) | 15.76 / 11.27 / 11.24 / **37.45** (30.81–70.73) | 92.09 / 103.04 / 125.49 / **148.15** (146.58–167.89) | 9 / 4 / 5 / **22** (21–24) |
| Settings cold | 5.97 / 5.65 / 5.65 / **13.37** (12.48–13.75) | 16.46 / 11.09 / 11.14 / **34.14** (29.67–34.50) | 24.80 / 23.43 / 29.01 / **83.11** (49.92–86.09) | 9 / 4 / 6 / **23** (22–24) |
| Library return from sidebar #1 | 9.08 / 9.77 / 9.19 / **19.11** (18.14–21.72) | 27.35 / 15.98 / 14.71 / **35.85** (30.84–37.77) | 40.49 / 18.16 / 18.07 / **44.55** (32.85–46.34) | 16 / 22 / 20 / **22** (21–29) |
| History warm | 5.72 / 5.83 / 6.20 / **13.02** (8.72–13.83) | 17.57 / 12.43 / 11.83 / **32.51** (21.83–36.23) | 29.93 / 18.04 / 15.57 / **39.44** (35.11–40.13) | 9 / 9 / 8 / **22** (15–25) |
| Updates warm | 5.66 / 5.66 / 5.57 / **11.84** (9.84–12.93) | 10.57 / 11.01 / 9.75 / **26.62** (24.86–27.95) | 17.98 / 16.86 / 10.80 / **30.92** (30.39–32.23) | 2 / 1 / 0 / **24** (20–27) |
| Browse warm | 5.68 / 5.57 / 5.87 / **13.97** (10.82–14.79) | 16.91 / 11.28 / 11.20 / **36.99** (35.83–47.98) | 43.38 / 36.49 / 49.94 / **83.16** (73.18–89.69) | 7 / 6 / 5 / **23** (17–24) |
| Downloads warm | 5.72 / 5.70 / 5.73 / **14.24** (10.63–16.59) | 10.70 / 10.85 / 11.00 / **27.15** (23.04–28.12) | 16.78 / 17.39 / 17.45 / **34.62** (30.53–35.02) | 4 / 3 / 3 / **26** (23–30) |
| Stats warm | 5.72 / 5.71 / 5.64 / **15.70** (14.94–17.05) | 11.52 / 11.28 / 10.58 / **31.95** (30.89–33.76) | 252.04 / 17.82 / 17.50 / **36.85** (36.31–40.01) | 4 / 7 / 2 / **27** (25–29) |
| Settings warm | 5.64 / 5.65 / 5.57 / **15.47** (14.99–16.32) | 11.32 / 11.01 / 11.15 / **31.59** (27.34–32.96) | 19.83 / 17.22 / 15.53 / **38.26** (38.07–43.11) | 5 / 4 / 5 / **25** (24–26) |
| Library return from sidebar #2 | 9.54 / 9.92 / 7.76 / **20.67** (18.67–21.19) | 18.53 / 15.80 / 17.37 / **39.37** (36.49–39.60) | 37.08 / 19.15 / 18.77 / **40.92** (37.53–42.76) | 23 / 20 / 19 / **25** (22–28) |
| Library -> Detail (cold) | 10.94 / 9.22 / 9.38 / **30.53** (28.63–44.39) | 42.94 / 44.42 / 46.86 / **197.04** (197.02–207.05) | 102.31 / 117.21 / 110.21 / **197.04** (197.02–207.05) | 19 / 14 / 14 / **10** (9–10) |
| library-grid back from Detail | 7.59 / 7.63 / 6.41 / **20.46** (20.13–22.31) | 17.22 / 17.91 / 17.17 / **35.06** (34.17–41.03) | 21.60 / 19.13 / 20.79 / **42.74** (38.97–43.10) | 20 / 17 / 15 / **25** (24–26) |

## Same-session control at P0-2 code (added after commit 0e19a425e)

Main sources were temporarily reverted to 595b35f1e and one probe run taken under the same machine load
(p0-4-ctl-p0-2.jsonl), then restored. It shows the same inflation and the same record ordering, confirming both
are environmental. P0-4 median vs control (P50 / P95, ms):

| Transition | P0-4 median | P0-2 control |
| --- | --- | --- |
| Library return from sidebar #1 | 19.11 / 35.85 | 18.42 / 32.52 |
| Library return from sidebar #2 | 20.67 / 39.37 | 17.21 / 33.43 |
| library-grid back from Detail | 20.46 / 35.06 | 19.13 / 31.89 |
| Settings cold (no covers) | 13.37 / 34.14 | 16.97 / 32.89 |
| Library -> Detail max | 197.04 | 181.35 |

Under this load the app runs near 55-60 fps on every page regardless of covers, so the P0-4 effect cannot be
resolved. The runs must be repeated with the other programs closed.
