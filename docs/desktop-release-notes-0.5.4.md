## Mihondesk 0.5.4

修复多设备同步的删除与回弹问题，补全扩展图像兼容层，改进图源浏览与书架分类体验；应用名称统一为 Mihondesk。

- **同步更可靠**：新增删除记录（分类、历史、追踪），分类与书签按最新操作合并，取消已读时页码一并回退；只拉取不再回传未改动的数据；分类与历史修改后自动触发延迟同步，检测到对端时钟相差超过 5 分钟会在日志中警告。
- **扩展兼容**：补全 `android.graphics`（Bitmap 编码、区域解码、Canvas、Matrix、Paint、Rect），更多依赖图像处理的 Tachiyomi 扩展可以正常加载与解析。
- **图源浏览**：返回后保留图源的搜索、筛选与滚动位置；支持图源镜像切换与可用性探测；区分 HTTP 4xx / 5xx 失败并给出更准确的提示。
- **书架与详情**：新增“未分类”筛选与标签；详情页加入书架时可直接选择分类。
- **窗口与操作**：记住窗口大小与位置；鼠标侧键支持“后退”。
- **名称统一**：应用显示名、窗口标题、桌面图标与安装目录统一为 Mihondesk，发布包文件名保持小写 `mihondesk-<版本>` 以兼容旧版应用内更新；数据目录 `%APPDATA%\MihonW` 不变，升级不会丢失书架、图源、设置与登录数据。

### 安装

- `mihondesk-0.5.4.exe`：推荐，下载后按向导安装
- `mihondesk-0.5.4.msi`：需要 MSI 安装方式时使用
- `mihondesk-0.5.4-windows-x64-portable.zip`：便携版，完整解压到可写目录后运行其中的 `Mihondesk.exe`
- `mihondesk-0.5.4-macos-arm64.dmg`：macOS（Apple Silicon）版。未签名、未公证；首次打开请在 Finder 中右键选择“打开”
- [Android 伴侣应用（手机端助手 APK）](https://github.com/1873412297-art/mihondesk/releases/latest)：通过 Google Drive 与桌面端同步书架、分类和阅读进度
- 下载后请使用 `SHA256SUMS.txt` 校验文件完整性
