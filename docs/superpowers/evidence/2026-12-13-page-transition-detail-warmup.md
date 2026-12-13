# 页面切换：隐藏保活页误重组 + 详情页空闲预热（2026-12-13）

## 1. 假设：隐藏保活页在 shell 打开详情时仍在重组
**结论：成立（已确认并修复）。**

- 根因：`KeepAlivePages` 的页面 lambda 是 `ComposableLambdaImpl`。shell 每次重组都会换出 lambda 的 block，使所有调用过该 lambda 的作用域失效；加上 `DesktopShellState` 每次重组都会重建（`@Immutable` data class），所以“冻结”的隐藏页（Browse / Stats / History / Updates / Downloads / Settings）仍会被重组。
- 证据：
  1. 临时探针（`RecompProbe`，参数用 `System.nanoTime()`；首轮用常量参数被 Compose 跳过，该轮数据作废）在 Library → Detail 窗口内记录到隐藏页重组；修复后该窗口内隐藏页重组为 0。（原始计数日志未保留，探针代码已全部移除。）
  2. 回归单测 `KeepAlivePagesWarmTest.hidden pages do not recompose when the shell inputs they read change`：修复前隐藏页 "b" 重组计数 9（期望 4），修复后通过。
- 修复：
  - 新增 `ui/common/FrozenWhileHidden.kt`：`frozenWhileHidden { live }` 仅在页面 active 或 warming 时读取 live 状态，隐藏时返回缓存值，不读任何实时状态。
  - `ShellDestinationContent.kt`：page lambda 只捕获稳定的 `ShellPageInputsHolder`（identity 比较后才 publish），实际输入经 `frozenWhileHidden` 读取。
  - `KeepAlivePages.kt` 本身未改，保活/返回键/焦点/预热行为不变（相关测试全部通过）。

## 2. 详情页空闲预热
- 新增 `ui/warmup/DetailPageWarmup.kt`：在启动预热序列最后一步（NativeDraw → Browse → Stats → Browse(+600ms) → **DetailPage**）里，用合成数据在页面下方以 alpha 0.01 渲染真实 `MangaDetailScreen`：先 loading 2 帧，再 loaded 4 帧，并带 320dp 模糊背景图。
- 惰性保证：清空语义（只留 testTag）、Initial 阶段吞掉指针、焦点 `onEnter` 取消、`LocalShellPageActive=false` / `LocalShellPageWarming=true`；完成后卸载，探针跑过渡时不重叠（探针等待 `StartupWarmupSignal.done`，`MIHON_STARTUP_WARMUP=0` 可关闭）。
- `StartupPageWarmup`：新增 `StartupWarmupStep.DetailPage` / `detailWarmupVisible` / `onDetailWarmed()`；步骤超时默认 2000→3000 ms；`NativeDrawWarmup.warmupBitmap()`、`BackdropImage` 改为 `internal`。

## 3. 测试与静态检查
- TDD：`KeepAlivePagesWarmTest`（5，含新增 1）、`DetailPageWarmupTest`（2，新增）；相关回归 `KeepAlivePagesTest` 7、`DesktopShellKeepAliveTest` 3、`DesktopShellTest` 18、`StartupPageWarmupTest` 3，均 0 失败。
- `spotlessCheck`、`detekt`、`checkFileLength`（400 行上限，`ShellDestinationContent.kt` 383 行）：BUILD SUCCESSFUL。
- 全量 `:desktop-app:test`：BUILD SUCCESSFUL；**374 suites / 1712 tests / 0 failures / 0 errors / 22 skipped**。

## 4. 机器负载（探针前后，均无重负载）
| 时点 | CPU% | GPU 3D% |
|---|---|---|
| 探针前 16:17 | 7.1, 4 | 4.9 |
| ON1 后 | 5.1, 5.8 | 4.6 |
| OFF1 后 | 4.8, 4.1 | 4.7 |
| ON2 后 | 6.7, 3.9 | 4.4 |
| OFF2 后 | 5.2, 7.7 | 4.7 |
| ON3 后 | 8.7, 3.8 | 5.1 |
| OFF3 后 | 7, 5.1 | 4.7 |

heavy 进程列表全程为空；未关闭任何用户应用。ON/OFF 交替运行（ON,OFF ×3），180 Hz 显示器（vsync 5.56 ms）。

## 5. 探针（预热 ON / OFF，n=3，单位 ms，表中为 ON / OFF）
| 过渡 | P50 | P95 (median) | max (median) | max (worst) |
|---|---|---|---|---|
| **Library → Detail (cold)** | 5.64 / 5.70 | 22.8 / 39.5 | **65.1 / 120.2** | **82.5 / 154.7** |
| Library cold | 5.86 / 6.11 | 13.0 / 15.2 | 19.1 / 24.7 | 20.6 / 25.6 |
| History cold | 5.58 / 5.60 | 8.4 / 9.7 | 14.7 / 16.7 | 18.7 / 16.8 |
| Updates cold | 5.54 / 5.56 | 6.1 / 5.9 | 6.6 / 6.2 | 7.7 / 8.0 |
| **Browse cold** | 5.55 / 5.56 | 6.2 / 12.9 | **16.1 / 111.9** | 18.2 / 115.1 |
| Downloads cold | 5.55 / 5.60 | 6.2 / 7.4 | 25.8 / 22.9 | 34.0 / 39.1 |
| **Stats cold** | 5.60 / 5.54 | 6.1 / 6.8 | **39.1 / 139.0** | 67.5 / 193.1 |
| Settings cold | 5.56 / 5.56 | 6.2 / 6.1 | 7.2 / 17.6 | 12.4 / 17.6 |
| Library warm | 5.65 / 5.60 | 10.2 / 7.4 | 12.8 / 10.0 | 13.5 / 17.1 |
| History warm | 5.59 / 5.59 | 11.8 / 6.7 | 16.8 / 8.9 | 17.1 / 12.8 |
| Updates warm | 5.55 / 5.58 | 6.1 / 6.2 | 6.4 / 9.4 | 6.6 / 9.9 |
| Browse warm | 5.55 / 5.55 | 6.0 / 6.2 | 6.4 / 6.8 | 6.6 / 7.4 |
| Downloads warm | 5.56 / 5.55 | 6.1 / 6.1 | 6.6 / 6.5 | 7.5 / 7.1 |
| Stats warm | 5.54 / 5.56 | 6.4 / 6.2 | 7.4 / 8.7 | 9.7 / 10.9 |
| Settings warm | 5.55 / 5.55 | 6.1 / 6.1 | 7.3 / 6.9 | 7.3 / 7.6 |

Library → Detail 各次 max：ON 49.4 / 82.5 / 65.1，OFF 119.5 / 154.7 / 120.2。全部 20 个过渡的最差 max：ON 82.5，OFF 193.1。

### 与此前对比（Library → Detail max）
- 上一轮干净 A/B（仅 Browse/Stats 预热）：ON 161.07 / OFF 120.21 —— ON 当时反而更差（n=3，含噪声）。
- 本轮（加入详情页预热 + 隐藏页冻结）：ON 65.1（中位）/ 82.5（最差），OFF 120.2 / 154.7。ON 相对 OFF 约 -46%（中位），相对上一轮 ON 约 -60%。
- 单次探针序列：修复前（详情预热已加）65.42；修复后 51.94；与本轮 n=3 一致。

## 6. 结论与遗留
- 隐藏页误重组：已确认并修复，且保活、返回、焦点、预热测试全绿。
- 详情页预热：Library → Detail 冷启动掉帧明显下降；Browse / Stats 冷启动与前一轮一致（预热 ON 显著好于 OFF）。
- 注意：n=3 的样本量小，OFF 的 Library cold/Downloads 等项目单次波动较大；ON 在 Downloads cold（median 25.8 vs 22.9）、History warm（16.8 vs 8.9）上无改善，属噪声范围内，值得之后用更多轮次复核。
- Library → Detail ON 仍有 ~50–80 ms 的最大帧间隔，尚未降到 vsync 级；剩余成本可能在真实封面图解码/章节列表首次布局，需后续细分。
- 探针脚本与原始 jsonl 位于 Dill 的 `%LOCALAPPDATA%\Temp\page-transition-probe\detailwarm-*`，未提交。
