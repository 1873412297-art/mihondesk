# Page-transition frame pacing baseline (2026-12-12)

Opt-in probe only (`MIHON_PAGE_TRANSITION_REPORT`). Default animation behavior unchanged.

## Method

- Host: Dill (Windows), default ANGLE backend, observed display **180 Hz** (vsync ≈ 5.56 ms).
- App: `gradlew :desktop-app:run` against the real profile `%APPDATA%\\MihonW`.
- Library size: **1586** manga rows, **726** favorites, **9961** chapters, **1475** history rows.
- Sample window: **600 ms** of `withFrameNanos` after each destination change.
- Matrix: shell destinations cold then warm; Library → detail (manga id 1586) → back.
- Reader enter/exit was instrumented but **not driven** by the automated cycle.

Raw JSONL (not committed): `%LOCALAPPDATA%\\Temp\\page-transition-probe\\baseline-2026-12-12-v2.jsonl`.

## Results (ms)

| Transition | Visit | Frames | P50 | P95 | Max | >1.5× | >2× | Early max | Late max |
| --- | --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| shell:Library | cold | 39 | 8.96 | 105.94 | 136.61 | 19 | 13 | 136.61 | 105.94 |
| shell:History | cold | 80 | 5.80 | 16.22 | 34.23 | 35 | 8 | 34.23 | 33.91 |
| shell:Updates | cold | 98 | 5.63 | 10.65 | 16.79 | 28 | 4 | 9.25 | 16.79 |
| shell:Browse | cold | 53 | 7.55 | 33.04 | 95.53 | 22 | 8 | 95.53 | 33.04 |
| shell:Downloads | cold | 85 | 5.65 | 15.95 | 25.51 | 29 | 13 | 25.51 | 18.48 |
| shell:Stats | cold | 75 | 5.78 | 15.76 | 92.09 | 31 | 9 | 17.16 | 92.09 |
| shell:Settings | cold | 83 | 5.97 | 16.46 | 24.80 | 35 | 9 | 24.80 | 19.34 |
| shell:Library | warm | 61 | 9.08 | 27.35 | 40.49 | 35 | 16 | 40.49 | 28.50 |
| shell:History | warm | 81 | 5.72 | 17.57 | 29.93 | 25 | 9 | 29.93 | 21.53 |
| shell:Updates | warm | 101 | 5.66 | 10.57 | 17.98 | 29 | 2 | 11.33 | 17.98 |
| shell:Browse | warm | 81 | 5.68 | 16.91 | 43.38 | 31 | 7 | 43.38 | 30.67 |
| shell:Downloads | warm | 95 | 5.72 | 10.70 | 16.78 | 31 | 4 | 16.78 | 15.23 |
| shell:Stats | warm | 56 | 5.72 | 11.52 | 252.04 | 21 | 4 | 252.04 | 31.54 |
| shell:Settings | warm | 95 | 5.64 | 11.32 | 19.83 | 27 | 5 | 19.83 | 16.47 |
| shell:Library | warm (revisit) | 65 | 9.54 | 18.53 | 37.08 | 34 | 23 | 37.08 | 22.10 |
| library-detail | cold | 47 | 10.94 | 42.94 | 102.31 | 25 | 19 | 102.31 | 59.53 |

>1.5× / >2× count frames longer than 1.5× / 2× the observed vsync interval (≈8.33 ms / 11.11 ms at 180 Hz).
Early max = worst interval whose start is within the first 100 ms of the sample; late max = afterwards.

## Observations vs prior audit hypotheses

- **Supported:** Cold `Library` and `Browse` show large early-window spikes (100 ms+), consistent with cold composition + cover work on first entry. Warm Library is better on P95/max but still far above vsync (P50 ~9 ms, many >1.5×).
- **Supported:** `library-detail` cold open is heavy (P95 43 ms, max 102 ms, early-dominated), matching the hard-swap / detail composition cost hypothesis.
- **Mixed:** `Updates` is among the smoothest pages (cold P95 ~10.7 ms), so the audit's UpdatesFeed-on-main-thread hypothesis is **not** the dominant stutter source in this matrix; Library/Browse/detail dominate.
- **Outlier:** warm `Stats` recorded a 252 ms early spike once; treat as a one-off (GC / disk) unless it reproduces.
- **Not measured:** reader enter/exit automation; multi-backend comparison (ANGLE default only).
