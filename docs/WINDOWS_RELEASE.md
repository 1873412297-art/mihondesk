# mihondesk — Windows 发行与升级

mihondesk 是 AI 辅助开发的 Windows 漫画阅读器，基于 Mihon。当前发行版本由 `desktop-version.txt` 管理。

## 发行文件

| 文件 | 用途 |
| --- | --- |
| `mihondesk-<版本>.exe` | Windows 安装向导（保留为兼容桥：0.5.5 及更早的安装版应用内更新只识别 `.exe`，0.5.6 起优先 MSI） |
| `mihondesk-<版本>.msi` | MSI 安装包 |
| `mihondesk-<版本>-windows-x64-portable.zip` | 便携版，解压后运行 `mihondesk/mihondesk.exe` |
| `mihondesk-<版本>-windows-x64-portable-app.zip` | 便携版**应用层增量包**：便携布局去掉 `runtime/`（内置 JBR）后的全部文件，只供应用内更新在本地运行时指纹匹配时使用（见下文“分层增量更新”） |
| `mihondesk-<版本>-macos-arm64.dmg` | macOS（Apple Silicon）版，未签名、未公证；由发布工作流在草稿创建后附加 |
| `mihon-build-info.properties` | 版本、源码提交和工作树状态 |
| `SHA256SUMS.txt` | 文件摘要；列出随 Release 上传的 EXE、MSI、便携 ZIP、两个版本文件以及（如有）macOS DMG，每个文件恰好一行 |
| `latest.json` | 应用内更新的静态版本信息（schema 1：`schemaVersion`、`version`、`tag`、`notes`、`assets[{name,size,sha256}]`，资产与 `SHA256SUMS.txt` 条目完全一致）；通过 `releases/latest/download/latest.json` 读取，不消耗 GitHub API 匿名配额。应用层增量包条目额外带可选字段 `runtimeSha256`（旧版读取器忽略未知字段） |

下载入口：[GitHub Releases](https://github.com/1873412297-art/mihondesk/releases/latest)。发行包内置 JetBrains Runtime 21（JBR）。图源网页、登录与网页验证使用本机已安装的 Microsoft Edge 或 Google Chrome（优先 Edge），由应用通过仅监听 127.0.0.1 的 DevTools 协议（CDP）驱动：每次使用独立的临时浏览器配置目录（位于用户数据的 cache/browser 下，用后删除，不读写你自己的浏览器配置），登录或 Cloudflare 验证得到的 Cookie（含 HttpOnly 与 cf_clearance）及对应 User-Agent 会自动写回应用；扩展需要的网页执行 JS 在无界面（headless）的 Edge/Chrome 中完成。安装包不内置也不按需下载任何 JCEF/Chromium 运行时。若本机没有 Edge/Chrome，验证页退回系统默认浏览器打开，需要手动在设置中导入 Cookie；可用环境变量 `MIHON_CDP_BROWSER_BIN` 指定其他 Chromium 内核浏览器。

## 数据与升级兼容

- 安装版是**每台机器**安装（MSI 属性 `ALLUSERS=1`，由 `scripts/verify-msi-package.ps1` 断言）：默认装到 `Program Files` 下的 Mihondesk 目录，向导允许改目录，安装、升级和卸载都需要管理员权限（会弹出 UAC）。
- 安装版继续使用 `%APPDATA%\MihonW` 数据目录，以便从 0.2.4 及以前版本升级时保留书架、图源、设置和登录数据。
- Windows 安装升级识别码保持 `07E02BEA-9179-4E54-A1AF-CFC185C91398`。
- 凭据存储、文件关联 ProgID 与后台任务的内部标识保持兼容，程序显示名和新启动文件为 `mihondesk` / `mihondesk.exe`。
- 便携版数据位于启动文件同目录的 `data` 文件夹。升级时保留该文件夹。

## 当前限制与验证状态

mihondesk 的 Windows 发行产物（EXE、MSI、便携 ZIP）已实现功能可用，但以下事项尚未完成生产级验证，会在后续版本逐步收敛：

- **图源与扩展**：扩展安装和本地加载已验证，部分图源的完整阅读链（搜索→详情→章节→图片）仍在按矩阵实测；需要验证码或登录的站点可能无法自动通过。
- **Tracker**：11 个服务已有实现和本地契约测试，但生产账户的登录→绑定→进度写入→刷新→退出全流程尚未全部验证；新增服务的 OAuth 自动登录配置也未完成。
- **备份**：桌面备份格式与 Mihon 兼容。2026-09-20 已完成与真实 Android mihon 应用的双向往返验证（codec 两方向 + 模拟器应用恢复/再导出），六类字段无丢失；Suwayomi 方向互导仍待验证；下载图片、密钥、SyncYomi uid、Suwayomi 私有设置不随备份迁移。
- **安装/升级/卸载**：功能已实现，干净 Windows 10 22H2 / Windows 11 系统上的完整验收矩阵（安装、旧版升级、卸载、回滚）尚未全部完成；便携版升级使用两次目录重命名的事务保护，但非原子交换。
- **性能**：长阅读内存平台期、帧率 P95、冷启动 P95 仍在测量与优化中。

详细验证状态与证据索引见 [功能覆盖快照](superpowers/evidence/suwayomi-feature-coverage.md)。

## 干净发行规则

发行包不预装图源或扩展仓库，也不包含账号或阅读数据。首次使用请自行添加仓库或安装扩展。

EXE、MSI 和便携 ZIP 都依赖 `verifyCleanDistribution`（复用 CI 镜像时为 `verifyPrebuiltCleanDistribution`），打包前执行 `scripts/verify-release-clean.ps1`。检查会拒绝个人数据目录、已安装扩展包、偏好文件、Cookie 和数据库。用于验证的独立数据目录、日志与升级备份放在发行目录以外。

## 应用层瘦身（AppSlimming）

Windows 的 `createDistributable` 在复制 ANGLE 之后、写 `mihon-image.properties` 之前执行 `build.gradle.kts` 的 `AppSlimming`，只删除 Windows x64 镜像**不可能加载**的字节（`runtime/` 不受影响，指纹不变）：

| jar | 处理 | 体积 |
| --- | --- | --- |
| `sqlite-jdbc` | 只保留 `org/sqlite/native/Windows/x86_64/` 原生库（其他 OS / 架构的 `.so` / `.dylib` / `.dll` 删除） | 14.43 MB → 0.80 MB |
| `jna` | 只保留 `com/sun/jna/win32-x86-64/`（其他平台的 `libjnidispatch` 删除） | 1.95 MB → 0.34 MB |
| `material-icons-extended-desktop` | 只保留镜像内任何类引用到的图标类及其传递引用（图标类按名字静态链接，没有反射加载） | 37.77 MB → 0.26 MB |

- 处理是确定性的（条目顺序与时间戳保留），修改规则时递增 `AppSlimming.REVISION` 让 `createDistributable` 重新运行。
- `scripts/verify-app-slimming.ps1`（任务 `verifyAppSlimming` / `verifyPrebuiltAppSlimming`，所有安装包与便携包都依赖它；CI 也对上传前的镜像执行）**独立**复核：两个 jar 恰好只含 Windows x64 原生库，且镜像内被引用的每个图标类都存在。`scripts/tests/app-slimming.tests.ps1` 用合成镜像验证复核脚本能抓住外来原生库、缺失原生库和被误删的图标。
- 实测（0.5.6 本地构建）：`app/` 225.8 MB → 173.1 MB；完整便携 ZIP 192.4 MB → 141.4 MB；应用层增量包 161.0 MB → 110.0 MB；MSI 193.4 MB → 142.4 MB；EXE 194.0 MB → 143.0 MB。
- 刻意未动：`magick.exe`（30 MB，单文件静态构建，已只暂存 `magick.exe` + 配置 XML / ICC + 许可，WebP / AVIF / JXL / HEIC 解码都在这一个文件里）；`skiko-windows-x64.dll` 与 `icudtl.dat`（Skia 渲染与文本排版）；ANGLE DLL；`r8` / `icu4j` / `antlr4`（dex2jar 的传递依赖，扩展转换路径可能用到，未经逐类证明不删）；`CHROMIUM-CREDITS.html`（ANGLE 的许可归属，14 MB 但压缩率高）。

## 发布流程（GitHub Actions）

发版只需两步：

1. 修改 `desktop-version.txt`、写好 `docs/desktop-release-notes-<版本>.md`，推送到 `main`，等 `Build & Test` 变绿。
2. 在 Actions 里运行 **Desktop release (draft)**（`desktop-release.yml`）。`version` 留空即读取 `desktop-version.txt`，填写时必须与之一致。

该工作流依次执行：

- **preflight**：解析版本，并查询同一提交上 `Build & Test`（`build.yml`）是否有成功的已完成运行；没有（未跑、仍在跑或失败）就直接失败。仅紧急情况下可勾选 `skip_ci_check` 跳过。同时记录该提交最新一次成功的 `main` push 运行 ID（`ci_run_id`）。
- **windows**：先尝试复用 CI 已验证的应用镜像（见下文“CI 与发布去重”），再打包 MSI / EXE / 便携 ZIP / 应用层增量包，执行发行包洁净检查、MSI 门禁、便携版冒烟、便携更新器故障注入，然后创建**草稿** Release，上传 `scripts/stage-release-upload.ps1` 生成的文件集。
- **macos**（可选）：构建 DMG 并附加到草稿，同时把 DMG 的 SHA-256 写入草稿里的 `SHA256SUMS.txt` 和 `latest.json`（格式与 Windows 条目一致，重复运行不会产生重复行）。
- **publish**：仅当所有已请求的构建都成功且 `publish`（默认开启）为真时运行：先对草稿执行 `scripts/verify-release-assets.ps1 -AllowDraft`，通过后 `gh release edit --draft=false --latest` 发布，再对已发布的 Release 完整复验。任何构建失败或被取消，草稿原样保留，不会发布。

仍需在 VM 上手工验证（见下方清单中的 2A 实测、1D、2C）的版本，请把 `publish` 设为 false 只生成草稿，验证完成后用 **Desktop release (publish)**（`desktop-release-publish.yml`）手动发布。重建已有版本需勾选 `replace`。

### CI 与发布去重

同一提交原先会被编译两次：`Build & Test` 的 Windows 任务（`verify-desktop-reader.ps1`）完成单元测试、`spotlessCheck`、打包并实际启动打包后的阅读器做三阶段验证；发布工作流随后又从源码完整编译、jlink、暂存编解码器并重新生成同一个应用镜像。现在：

- `build.yml` 仅在 **push 到 main** 时注入 `GDRIVE_CLIENT_SECRET`（PR 永远拿不到），让 CI 打出与发行版一致的镜像；验证通过后对镜像执行 `verify-release-clean.ps1`，干净才以 `mihondesk-windows-app-image-<sha>` 上传（保留 30 天）。不干净只是不提供复用（`continue-on-error`），CI 不因此变红。
- 发布工作流用 `scripts/restore-ci-app-image.ps1` 复用该镜像，前提全部满足：运行 ID 属于 `build.yml`、`push` 事件、`main` 分支、结论成功、`head_sha` 等于本次发布提交；工件存在且未过期；镜像内 `app/mihon-image.properties` 的 `version`、`revision`（完整 SHA）、`dirty=false`、`gdriveConfigured=true` 全部吻合，且重新计算的 `runtime/` 指纹与声明一致。之后运行 `assembleWindowsReleaseFromPrebuiltImage`：它的任务图里**没有任何编译任务**（无 `compileKotlin` / `compileJava` / `jar` / `createRuntimeImage` / `createDistributable` / `prepareAppResources`，可用 `--dry-run` 核对），只有 `checkPrebuiltImage`（镜像 `version` 等于 `desktop-version.txt`、重新计算的 `runtime/` 指纹等于声明）、`verifyPrebuilt{AppSlimming,CleanDistribution,RuntimeModules}`、`packagePrebuilt{Msi,Exe,PortableZip,PortableAppZip}` 与 `generateDesktopVersion`。MSI / EXE / 便携 ZIP / 增量包直接由 CI 实际启动验证过的同一份字节打包。两条路径由 `build.gradle.kts` 的 `registerWindowsPackaging("")` / `registerWindowsPackaging("Prebuilt")` 注册，共用同一个 `jpackageWindows()`（jpackage 参数、WiX 路径、升级 UUID、图标、版本）、同一套校验脚本、同一归档布局与 `writeReleaseManifest()`（`SHA256SUMS.txt`）；同一镜像两条路径产出的便携 ZIP / 增量包逐字节一致（MSI / EXE 含 jpackage 时间戳，哈希不同）。
- 任何一项不满足（`skip_ci_check`、工件过期或缺失、来源或指纹不符、下载失败）都会给出 `::warning::` 和步骤摘要，并**自动退回从源码完整构建**，不会静默失败。
- 发布侧特有的检查全部保留：洁净镜像检查、MSI 静态门禁、便携版冒烟、便携更新器故障注入、`verify-release-assets.ps1`（草稿与发布后各一次）。

### 分层增量更新（便携版）

便携版由 `runtime/`（jlink 生成的 JBR 21，约占体积大头、很少变化）和应用层（`Mihondesk.exe`、`app/` 下的 jar / 资源 / 配置、`.portable`、`mihondesk-updater.ps1`）组成。

- **运行时指纹**：对 `runtime/` 下所有普通文件按相对路径（`/` 分隔、序数排序）生成 `<sha256>  <路径>\n` 行，再对这些行的 UTF-8 求 SHA-256。同一定义实现于 `RuntimeFingerprint.kt`、`build.gradle.kts` 的 `runtimeFingerprint()`、`scripts/runtime-fingerprint.ps1` 和（自包含的）`mihondesk-updater.ps1`。构建时写入镜像的 `app/mihon-image.properties`（`runtimeSha256=`，同时记录 version / revision / dirty / gdriveConfigured）。
- **发行**：`packagePortableAppZip` 生成 `…-windows-x64-portable-app.zip`（排除 `runtime/`），`assembleWindowsRelease` 收集它；`stage-release-upload.ps1` 重新计算镜像运行时指纹、核对增量包不含 `runtime/` 且声明同一指纹，再把它写入 `SHA256SUMS.txt` 与 `latest.json`（仅该条目带 `runtimeSha256`）；`verify-release-assets.ps1` 强制要求该资产、合法的 `runtimeSha256` 且其他资产不得携带该字段，本地有构建时还与本地镜像比对。
- **选择**：便携模式检查更新时，只有 `latest.json` 提供唯一的增量包且带合法 `runtimeSha256` 时才计算本地 `runtime/` 指纹；完全一致才下载增量包，否则（JDK 升级导致指纹变化、本地运行时缺失 / 含链接 / 无法读取、走 GitHub API 回退路径、旧版本 Release 没有增量包）一律选完整便携 ZIP。安装版从不选它，0.5.x 及更早版本的匹配规则也不会命中它。
- **应用与回滚**：`PortableUpdateHandoff.prepareAppLayer` 给更新器传 `-AppLayerRuntimeSha256`。更新器在校验压缩包 SHA-256 后：拒绝含 `runtime/` 的增量包；要求包内声明的指纹等于参数；重新计算本地 `runtime/` 指纹并比对；把本地运行时**复制**进暂存目录后再算一次指纹。此后暂存目录就是一份完整镜像，沿用原有的验证启动、日志式双重命名、交换后验证与失败回滚（原目录含原 `runtime/` 整体保留为回滚副本）。准备阶段的任何不符都发生在应用退出之前，原安装不受影响。
- **安装版（MSI）不做增量**：MSI 管理的 `Program Files` 文件不能在 Windows Installer 之外改写（会破坏修复 / 卸载 / 版本登记）。若将来要给安装版做增量，需要整体迁移到 Velopack 一类自带增量与回滚的安装框架：新的安装位置（每用户 `%LocalAppData%`）、一次性从 MSI 迁移并卸载旧 MSI、放弃 P1 的 `msiexec /passive` 流程、改写更新器与发布资产，并在 VM 上完整验证升级 / 回滚 / 卸载，属于破坏性迁移，当前不做。

## 发版检查清单（每次发版强制执行，缺一不发）

以下各项必须使用**当版构建**留证，禁止沿用历史版本的验证结果（新包新身份原则）：

- [ ] **2A MSI 门禁**：`scripts/verify-msi-package.ps1` 全断言通过（WiX 升级码、钩子、组件清单）；在 VM 快照上完成 N-1→N 升级与卸载两格实测，日志随版本归档。
- [ ] **2B 便携交接失败注入**：更新进程被杀、目标目录被占用、交接中断电、回滚脚本缺失四类故障注入下事务回滚与启动保护有效；`scripts/tests/portable-updater.tests.ps1` 全绿。
- [ ] **2C 应用内更新真实通道**：对真实已发布 release 资产完成 检查→下载→清单/SHA 校验→交接→启动 端到端一次；断点续传与校验失败路径各一次。
- [ ] **1D 快速回归**：干净 VM 上干净安装 + 启动 + 备份导出冒烟通过。
- [ ] **1F CI 绿**：同一提交上桌面端格式检查与关键测试全绿（CI run 链接附 release 说明）。不要求 Android 单测或 APK。发布工作流的 preflight 会自动强制检查这一项。
- [ ] **2D Release 资产完整**：`scripts/verify-release-assets.ps1 -Tag v<版本>` 通过。该脚本断言 Release 同时带有 `SHA256SUMS.txt`、`latest.json`、`desktop-version.txt`、`mihon-build-info.properties` 与三件与版本号一致的产物，清单对每个产物（含已附加的 macOS DMG）各有一行哈希、且不列出未附加的文件，各资产下载地址为应用内更新器接受的规范形式；`latest.json` 必须为 schema 1、描述本版本，且资产名、SHA-256 与清单逐一一致、大小与附件一致（草稿阶段用 `-AllowDraft`，只跳过地址与“已发布”两项断言）。**缺 `SHA256SUMS.txt` 会让应用内更新直接失败**，即使手动下载一切正常。

历史事故区（`msi-upgrade-rollback`、便携交接、应用内更新反复出现 hotfix 的版本）必须在 release 说明中引用当版本项证据链接。

## 构建与验证

在已配置本仓库构建环境的 Windows PowerShell 中：

```powershell
.\gradlew.bat :desktop-app:assembleWindowsRelease
```

统一产物位于 `desktop-app/build/releases/<版本>/`，其中 `app-image/mihondesk` 为应用目录。发布前核对构建身份、包内容、安装升级和 SHA-256，并运行相关验证：

```powershell
.\scripts\verify-release-clean.ps1 -ImagePath '<应用目录>'
.\scripts\verify-msi-package.ps1 -MsiPath '<MSI 路径>'
.\scripts\verify-desktop-clean-machine.ps1 -PortableZip '<便携 ZIP 路径>' -SkipBuild
```

最后一个脚本验证独立目录中的便携运行、版本、帮助和备份导出。Windows 10 / 11 的全新系统验收需另外执行。

从临时或草稿目录（含上面便携 ZIP 的沙箱）运行过 `mihondesk.exe` 后，Windows 会在 `HKCU\Control Panel\NotifyIconSettings` 为该可执行文件路径留下一条持久记录——**即使只跑了 `--version` 这类无界面命令**，因为运行时对任何命令都会安装托盘图标；目录删掉后托盘图标仍会一直显示，重启资源管理器无效。因此请对该目录执行 `.\scripts\clear-tray-icon-registrations.ps1 -PathPrefix '<目录>'`（默认跳过运行中进程的记录，不会影响正在使用的安装）。

推送代码分支不会发布 Windows 新版本。仓库保留的上游 Release 工作流只为上游 Android 仓库运行。Windows 发布由上文的 **Desktop release (draft)** 工作流完成：把验证后的 EXE、MSI、便携 ZIP、版本与构建信息、SHA-256 清单（以及 DMG）上传到对应版本的 GitHub Release，核对资产后设为最新正式版。清单只列出随 Release 上传的文件。发布还需同步更新首页与更新日志。

## 更新

“关于”页面提供主动检查更新、版本说明和更新包下载。它先读取最新正式 Release 附带的 `latest.json`（经 github.com 的 `releases/latest/download/` 跳转，不走 REST API，不受匿名 60 次/小时限制）；该文件不存在（0.5.6 及更早的 Release 没有它，返回 404）、无法读取或内容不可信时，才回退查询 `1873412297-art/mihondesk` 的 GitHub API，API 被限流（403/429）时提示稍后重试的分钟数。下载地址一律按规范形式重建，`latest.json` 中的 SHA-256 还必须与 `SHA256SUMS.txt` 一致。只选择同版本的 Windows 安装包或 x64 便携包。下载必须具有官方 Release 的 `SHA256SUMS.txt` 唯一匹配条目，并通过文件大小及 SHA-256 校验才会保存到用户选择的位置；下载或校验失败、在保存前取消，均不会替换已有目标文件。Windows 临时占用目标文件时会短暂重试，持续占用则保留原文件并提示失败。切换页面不会取消下载，主动取消会等待网络读取退出及临时文件清理，网络读取最长等待 30 秒。

默认 `data` 目录的便携版下载完成后可选择“退出并更新”：应用使用随自身打包的更新器，先校验归档和试启动新程序，收到准备就绪信号后才正常退出。更新器核对原进程身份、等待安全退出并复制配置；成功后启动新程序，失败且旧目录可用时重新打开旧程序。“关于”显示上次更新结果与日志。准备阶段可取消；程序目录上级的 `.mihon-handoff-<标识>` 保留此次日志和交接记录。

**安装版**：Release 同时带有 `.msi` 和 `.exe` 时，应用内更新优先使用已校验的 MSI。点击“重启以更新”前，界面依次显示下载进度、SHA-256 校验、退出前检查，并提示 Windows 会请求管理员权限；应用退出后，隐藏的 PowerShell 辅助进程以管理员权限（每台机器安装，会弹一次 UAC）执行 `msiexec /i … /passive /norestart INSTALLDIR=<当前安装目录>`，在原目录升级，期间显示 Windows Installer 的进度条窗口，完成后无论结果如何都会重新打开程序，并在“关于”里显示上次更新结果：成功；已安装但需重启 Windows（3010）；在 UAC 提示中点了“否”（1223）或取消了安装程序（1602）——提示未作任何改动、可直接点“重启以更新”重试（已校验的安装包会被复用，无需重新下载）；另一个安装正在进行（1618）；其他失败显示 Windows Installer 代码并可查看日志。MSI 日志保存在数据目录下 `updates` 文件夹的 `installer-msi.log`。只有 `.exe` 时仍打开安装向导。`.exe` 继续随 Release 发布：0.5.5 及更早版本的安装版应用内更新器只匹配 `.exe`，去掉它会让这些用户无法一键升级。开发环境或使用外部配置目录的便携版暂不显示自动更新按钮，仍可打开下载位置和发布页面，便携版也可按下文使用手动更新器。没有匹配附件或有效校验清单时，不能从应用内下载更新。

便携包包含 `mihondesk-updater.ps1`。新更新器会锁住便携版配置、校验暂存 ZIP 的 SHA-256、检查归档路径并验证新程序，再复制完整 `data` 目录。它保留完整旧程序和旧数据，并在新程序成功打开复制后的数据库后确认更新。后续验证失败则恢复旧目录，同时保留失败的新目录供检查。不能把带个人数据、链接或不安全路径的 ZIP 用作更新包。

将**新包中的更新脚本复制到程序目录外**，关闭程序及其后台任务，按 Release 的摘要清单验证下载包，再运行：

```powershell
& '<程序目录外的脚本路径>\mihondesk-updater.ps1' -ZipPath '<新便携 ZIP 的绝对路径>' -TargetDir '<现有便携程序目录>' -ExpectedSha256 '<清单中的 64 位 SHA-256>'
```

`-NoRestart` 可禁止完成后自动启动。`-CallerPid` 仅接受该程序目录中的进程，会等待它退出；不指定时也必须关闭使用该配置的程序。旧目录中的启动文件可以仍叫 `MihonW.exe`，新包默认使用 `mihondesk/mihondesk.exe`。`-ExecutableName` 指定的是新包的启动文件名称。新包必须支持便携更新启动保护；过旧的包会在替换前被拒绝。

替换使用同一磁盘卷上的两次目录重命名，并非两个目录名称的单次原子交换。程序上级目录中的 `.mihon-update-<标识>.json` 记录未完成的事务；新程序遇到更新保护标记时拒绝普通界面/后台启动，只有更新器的版本验证进程可以继续。更新器异常退出后，请先确认更新器、验证进程和应用都已退出，保留恢复记录，再用同一个脚本恢复：

```powershell
& '<程序目录外的脚本路径>\mihondesk-updater.ps1' -TargetDir '<原便携程序目录>' -Recover
```

即使原程序目录在中断时暂时不存在，也使用原路径。恢复未确认完成的替换时会还原旧目录；已记录验证完成的事务只完成清理。重新执行正常更新命令也会先处理未完成的事务。`.mihon-rollback-<标识>` 保留成功更新前的程序与数据，`.mihon-failed-<标识>` 保留失败的新目录；确认数据无误前不要删除它们，也不要同时运行其中的副本。更新与恢复需要足够空间保存旧版、新版、完整数据副本及暂存 ZIP。

配置中存在目录联接/符号链接时，更新器会拒绝自动复制，避免沿链接读写其他位置。这一流程只保护程序目录内的便携 `data`，不复制外部 `--data-dir`、安装版数据或 MSI 安装状态；数据库自身仍有独立的[迁移前快照](database-recovery.md)。它不承诺所有文件系统或故障硬件下的断电持久性。

后台任务卸载清理仅删除指向当前安装程序的任务；升级后启用的后台任务由程序重新绑定到新的启动文件。
