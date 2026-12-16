# TuneBridge — QQ 音乐 ⇄ Apple Music 歌单双向全自动迁移 (Android)

## 功能特性
- **双向歌单互导**：顶部一键切换 **「QQ 音乐 → Apple Music」** 与 **「Apple Music → QQ 音乐」**，两个方向的迁移进度、去重记录与待确认清单相互独立。
- **QQ 音乐多通道读写**：支持 App 内嵌 PC 通道 WebView 登录（QQ 账号/快捷登录/微信），可读取私密「我喜欢」歌单、解析分享链接，也支持将 Apple Music 歌单自动创建为「Apple Music 导入」歌单或直接写入 QQ 音乐「我喜欢」。
- **Apple Music 免开发者账号双向读写**：通过内嵌 WebView 登录普通 Apple Music 网页端账户（`music.apple.com`），无感捕获授权凭证与地区 Storefront，支持写入资料库/歌单，也支持读取资料库全部歌曲或任意自建歌单。
- **智能分级匹配引擎**：支持简繁转换、括号/Live/DJ/伴奏版本识别、中英文歌手别名容错与时长容差评分；高置信度自动写入，低置信度进入「待处理」列表供手动选定。
- **后台保活与断点续传**：基于 Android `ForegroundService` + `Room` 数据库持久化进度，支持切后台运行、429 限流退避重试、增量去重与随时暂停恢复。
- **纯本地加密存储**：所有 Cookie 与 Token 均通过 `EncryptedSharedPreferences` 加密保存于手机本地，零后端服务器。

## 打开与构建
1. 使用 **Android Studio (Ladybug 或更高版本)** 打开 `TuneBridge` 目录。
2. 运行单元测试：`./gradlew testDebugUnitTest`
3. 编译调试包：`./gradlew assembleDebug`
