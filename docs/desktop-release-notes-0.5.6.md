## Mihondesk 0.5.6

修复 Windows 安装版无法启动图源扩展宿主的问题，支持安装版按原目录静默升级，并优化阅读器触屏拖拽与书架详情联动体验。

- **图源可以再次打开**：安装版内置的 JetBrains Runtime 21 在打开单实例命名管道时会先探测文件属性，把唯一的管道实例连上又立刻关掉，扩展宿主握手因此失败（界面显示 `Sandbox pipe handshake failed`，`java.io.EOFException`）。拷贝漫画等图源都会受影响。现改为用 NIO 直接打开管道，并修正关闭顺序，避免握手和退出时卡住。
- **安装版静默原地更新**：发布里同时有 `.msi` 和 `.exe` 时，应用内更新优先使用已校验的 MSI，在当前安装目录静默升级（`msiexec /qn`），并记住上次选择的安装路径，下次安装向导会回到该目录。只有 `.exe` 时仍打开安装向导。
- **阅读器触屏拖拽优化**：触屏翻页拖拽改为 1:1 跟手移动，松手后再提交翻页，减少误翻与跟手偏移（#4）。
- **书架「继续阅读」与顶栏稳定**：打开右侧漫画详情面板时，保持「继续阅读」区块的折叠状态并避免书架顶栏布局跳动（#4）。

### 安装

- `mihondesk-0.5.6.exe`：推荐，下载后按向导安装
- `mihondesk-0.5.6.msi`：需要 MSI 安装方式时使用；已安装用户的应用内更新会走这一包并保持原安装目录
- `mihondesk-0.5.6-windows-x64-portable.zip`：便携版，完整解压到可写目录后运行其中的 `Mihondesk.exe`
- `mihondesk-0.5.6-macos-arm64.dmg`：macOS（Apple Silicon）版。未签名、未公证；首次打开请在 Finder 中右键选择“打开”
- [Android 伴侣应用（手机端助手 APK）](https://github.com/1873412297-art/mihondesk/releases/latest)：通过 Google Drive 与桌面端同步书架、分类和阅读进度
- 下载后请使用 `SHA256SUMS.txt` 校验文件完整性
