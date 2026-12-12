## Mihondesk 0.5.7

图源登录与网页验证改用本机 Edge/Chrome，检查更新不再消耗 GitHub API 配额，安装版更新显示进度并区分取消与失败原因，便携版在运行时一致时只需下载应用层增量包，同时精简了 Windows 发行包体积。

- **图源网页改用本机 Edge/Chrome**：图源登录、网页验证与扩展需要的网页操作改为通过仅监听 127.0.0.1 的调试协议（CDP）驱动本机已安装的 Microsoft Edge 或 Google Chrome（优先 Edge），每次使用独立的临时浏览器配置，登录或验证得到的 Cookie（含 HttpOnly 与 cf_clearance）及对应 User-Agent 会自动写回应用。安装包不再内置浏览器运行时。若本机没有 Edge/Chrome，则改用系统默认浏览器打开，此时无法自动同步 Cookie，需在设置中导入。
- **检查更新不再受 GitHub API 配额限制**：每个发布附带静态 `latest.json`，应用优先通过 `releases/latest/download/latest.json` 读取版本信息；只有该文件缺失、无法读取或不可信时才回退到 GitHub API。
- **安装版更新显示进度，结果更清楚**：安装版应用内更新由静默的 `msiexec /qn` 改为 `/passive /norestart`，会显示 Windows 安装程序的进度窗口，仍在原安装目录升级。更新后再次启动时会分别提示：用户取消了管理员权限提示或安装程序（程序未被改动）、另一个安装程序正在运行、已安装但需要重启 Windows，或失败并给出 Windows Installer 代码。
- **便携版应用层增量更新**：发布新增 `mihondesk-0.5.7-windows-x64-portable-app.zip`，即去掉内置运行时 `runtime/` 后的便携版内容。便携版检查更新时，只有本地 `runtime/` 指纹与该包声明完全一致才下载增量包，否则仍下载完整便携 ZIP；更新过程沿用原有的校验、交换与失败回滚。
- **Windows 发行包瘦身约 51 MB**：打包时移除 Windows x64 不会加载的内容（`sqlite-jdbc`、JNA 中其他平台的原生库，以及未使用的 Material 扩展图标），并由独立脚本复核。0.5.6 本地构建实测：完整便携 ZIP 192.4 MB → 141.4 MB，应用层增量包 161.0 MB → 110.0 MB，MSI 与 EXE 各减少约 51 MB。
- **发布流程加固**：发布前要求同一提交的 Build & Test 已通过，并直接复用该次 CI 已实际启动验证过的应用镜像打包，无需重新编译；macOS DMG 的 SHA-256 会写入 `SHA256SUMS.txt` 与 `latest.json`；所有构建与资产校验通过后自动发布。

### 安装

- `mihondesk-0.5.7.exe`：推荐，下载后按向导安装
- `mihondesk-0.5.7.msi`：需要 MSI 安装方式时使用；已安装用户的应用内更新会走这一包并保持原安装目录
- `mihondesk-0.5.7-windows-x64-portable.zip`：便携版，完整解压到可写目录后运行其中的 `Mihondesk.exe`
- `mihondesk-0.5.7-macos-arm64.dmg`：macOS（Apple Silicon）版。未签名、未公证；首次打开请在 Finder 中右键选择“打开”
- [Android 伴侣应用（手机端助手 APK）](https://github.com/1873412297-art/mihondesk/releases/latest)：通过 Google Drive 与桌面端同步书架、分类和阅读进度
- 下载后请使用 `SHA256SUMS.txt` 校验文件完整性
