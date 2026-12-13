# UI polish Phase 0–4 evidence (2026-12-13)

## Phase 0 baseline (code + load snapshot)

- Machine load before work: CPU ~24%, GPU 3D ~3.6% (no PetitPlanet / Bilibili).
- Shell pagePadding: Standard 32dp / Compact 16dp (`ContentDensity.kt`).
- Extra 16dp page padding confirmed on Browse / BrowseSource / MigrateSource / Upcoming (removed in Phase 1).
- Settings keeps internal hPad 24/40dp on top of shell padding as a centered settings column (decision: keep for form readability; page rail alignment unchanged).
- Transition gaps confirmed in code: full-page detail hard cut; side pane enter-only; Updates↔Upcoming hard cut; reader used plain crossFade.
- Suspected crossfade bleed: pages without opaque Surface under KeepAlive crossfade (Downloads/Upcoming had Surface). Marked **addressed in Phase 3** via `shell-page-host` Surface.
- Detail loading spinner flash: **addressed in Phase 3** with 120ms delay before spinner.
- Screenshots: not captured as PNG assets this run; margin alignment covered by Compose left-edge tests. Probe scripts now live under `scripts/page-transition/`.

## Phase 1–4 / cleanup summary

See commits after this document and the parent report.

## Settings margin decision

Keep Settings content column inset (24/40dp) for comfortable form reading beside the settings sidebar. Top-level destination pages (History/Updates/Downloads/Stats/Browse) share shell `pagePadding` without a second page inset.

## Verification

- Static: spotlessCheck, detekt, checkFileLength passed.
- Full `:desktop-app:test`: 378 suites / 1717 tests / 0 failures / 0 errors / 22 skipped.
- Idle probe `ui-polish-light-run1` (CPU~15%, GPU 3D~2%):
  - Library cold max 11.88 ms
  - Browse cold max 33.99 ms (early 6.12)
  - Stats cold max 56.80 ms (early 7.29, late chart)
  - Library→Detail cold max **60.22 ms** (early 60.22 / late 33.26) — at/under prior warmed median 65.1 ms after dropping scale on heavy pages.
  - Settings cold max 9.18 ms

## Settings margin decision

Keep Settings content column inset (24/40 dp) for form reading beside the settings sidebar.
Top-level pages share shell `pagePadding` without a second page inset; History/Stats use shared `PageHeader`.

## AI comment cleanup

- Removed numbered section comments in StatsScreen / LibraryMangaCards.
- Trimmed SourcePreferencesScreen KDoc filler; shortened MangaBackdropBanner comment.
- Removed Appearance numbered section comments earlier in the same change set.

## Displayed-text cleanup (UI strings, not source comments)

Removed (restated the label next to it): History page header subtitle; Automated Backups description; Reset hidden sources and Show setup guide again row subtitles; Data & Storage description; onboarding welcome line.
Shortened: Tracking card description, Cross-Platform Backup card description, onboarding backup-step description.
Applied to English, Simplified Chinese and Traditional Chinese; unused string keys removed from the interfaces.

## Left unfinished / follow-ups

- Automated probe still does not drive reader-enter/reader-exit (needs chapter open path).
- Phase 0 PNG screenshot gallery not checked in (Compose left-edge tests cover margin alignment).
- Single-run probe only after light-transition fix; multi-run ON/OFF A/B still useful later.

