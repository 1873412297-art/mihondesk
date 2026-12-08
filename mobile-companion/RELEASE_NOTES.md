### Android 伴侣应用（0.2.22）

- `mihondesk-companion-0.2.22.apk`（正式签名，配置签名密钥后自动生成）：手机端伴侣应用。自动读取 Mihon 的备份，通过 Google Drive 与桌面端同步书架、分类和阅读进度；也可以手动导入 / 导出 Mihon 备份（`.tachibk`）。
- `mihondesk-companion-0.2.22-debug.apk`（测试签名，可直接安装）：当前 CI 构建产物，包含完整功能。

**0.2.22 更新内容**

- **首页封面修复**：修复书架卡片封面未撑满 2:3 容器与防盗链图床 403 导致的白板/占位问题，新增 Coil 3 内存与 100 MB 磁盘缓存、浏览器请求头与同源 `Referer`（遇严格 CDN 自动回退重试）及明文 `http://` 封面兼容。
- **应用内更新管线**：支持前台 24 小时自动检查与手动检查 GitHub Releases 新版伴侣 APK、顶部更新横幅、实时下载进度、SHA-256 完整性校验以及系统安装器权限闭环。
- **同步与命名**：同步集成最新 `:sync` 核心修复（书签取消语义、手动标未读页码重置、防回声推送），应用名统一为 `Mihondesk 伴侣` / `Mihondesk Companion`。

**使用方法**

1. 在 Mihon 中开启「设置 → 数据与存储 → 自动备份」。
2. 在伴侣应用的「同步」页选择 Mihon 的数据目录（包含 `autobackup` 的那个文件夹），并用 Google 账号登录。
3. 之后每次打开应用，都会读取 Mihon 最新的自动备份并同步到 Google Drive；桌面端在「书架同步」中登录同一个 Google 账号即可看到。

**说明**

- 需要 Google Play 服务和手机上已登录的 Google 账号。
- 手机端看到的是 Mihon 上一次自动备份时的状态；电脑上的改动不会自动写回 Mihon，需要时可用「导出为 Mihon 备份」再在 Mihon 中恢复。
- 当前为测试签名，以后换成正式签名时需要先卸载再安装。
- 详细说明见 [mobile-companion/README.md](https://github.com/1873412297-art/mihondesk/blob/main/mobile-companion/README.md)。
