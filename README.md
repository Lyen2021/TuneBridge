# TuneBridge

一款纯本地运行的 Android 歌单迁移工具，用于在 **QQ 音乐** 与 **Apple Music** 之间进行双向歌单迁移（当前版本：`v1.1.2`）。

应用不包含任何自有后端服务器，所有登录、曲目匹配与写入操作均直接在用户的手机与官方音乐平台之间完成。

---

## 核心功能

- **双向歌单迁移**：顶部一键切换「QQ 音乐 → Apple Music」与「Apple Music → QQ 音乐」，两个方向的曲目列表、统计数据、去重记录与待确认清单相互独立。
- **多种源歌单导入方式（含兜底）**：
  - **QQ 音乐 → Apple Music**：
    - 登录后一键拉取 QQ 音乐「我喜欢」歌单（支持私密与公开列表）；
    - **分享链接解析**：支持粘贴 QQ 音乐歌单分享链接（含短链重定向解析，已登录时会附带本地 Cookie 以提升读取成功率）；
    - **本地文件导入**：支持通过系统文件选择器导入 `JSON`、`CSV` 或 `TXT` 歌单文本作为兜底方案。
  - **Apple Music → QQ 音乐**：
    - 通过网页端登录普通 Apple Music 账号（无需 Apple Developer 开发者账号），可选择导入「Apple Music 资料库全部歌曲」或任一自建歌单；
    - 同样支持导入本地 `JSON`、`CSV` 或 `TXT` 歌单文件。
- **灵活的写入目标与增量去重**：
  - **导入到 Apple Music**：写入资料库的同时，可选择同步创建/追加至「`QQ音乐我喜欢`」歌单，迁移前自动读取资料库已有曲目进行增量去重。
  - **导入到 QQ 音乐**：可选择自动创建/追加至「`Apple Music 导入`」歌单，或关闭该开关直接写入 QQ 音乐「我喜欢」，同样支持目标歌单去重。
- **分级匹配与人工复核**：
  - 优先进行 ISRC 精确匹配，其次综合歌名、歌手、时长、专辑相似度与版本标签（自动区分 `Live`、`DJ`/`Remix`、伴奏/纯音乐、翻唱、不插电、`Demo`，内置常用繁简字转换与部分常见华语歌手中英文别名映射）计算置信度。
  - 高置信度曲目自动写入；中/低置信度进入「待确认与未匹配清单」页面，可查看前 3 个候选版本并手动点选导入，也支持将未完成曲目导出为纯文本清单或一键重置失败曲目重试。
- **后台保活与断点续传**：
  - 基于 Android 前台服务（`ForegroundService`）与本地 `Room` 数据库持久化每首曲目的迁移进度，支持切后台运行、通知栏进度展示、随时暂停与断点续传；Apple Music 侧内置 HTTP 429/5xx 退避重试机制。

---

## 隐私与安全说明

由于跨平台歌单迁移涉及音乐账号登录态，本项目在设计上遵循「**纯本地运行、最小权限、代码公开可审计**」原则，所有安全机制均可直接在源码中核实：

1. **官方页面登录，不经手明文密码**
   - 登录流程在应用内嵌系统 `WebView` 中直接打开 QQ 互联官方登录页（`graph.qq.com`）/ QQ 音乐官网（`y.qq.com`）与 Apple Music 网页端（`music.apple.com`），支持拉起本机 QQ / 微信快捷授权。
   - 应用内未注入任何读取输入内容的 JavaScript 脚本，也不存在 JS 桥接接口，不会读取、拦截或保存您的明文账号密码；仅在您完成官方登录后，提取后续调用歌单接口所需的会话凭证（QQ 音乐域名 Cookie 或 Apple Music 请求头中的 `Authorization`、`Media-User-Token` 与地区 Storefront）。
   - 相关源码：`app/src/main/java/com/tunebridge/app/ui/WebViewAuthScreen.kt`

2. **本地加密存储，可随时清除**
   - 捕获到的登录凭证通过 Android Jetpack Security 的 `EncryptedSharedPreferences` 搭配 Android Keystore `MasterKey`（`AES256_GCM` 主密钥，键采用 `AES256_SIV`、值采用 `AES256_GCM`）加密保存在手机应用私有目录中。
   - 清单文件已明确配置 `android:allowBackup="false"`（禁止系统自动云备份/ADB 备份应用私有数据）与 `android:usesCleartextTraffic="false"`（禁止明文 HTTP 请求，强制 HTTPS）。
   - 本地 `Room` 数据库（`tunebridge_migration.db`）仅存储歌单曲目信息与迁移状态，不包含任何登录凭证；源码中未调用日志接口打印 Cookie 或 Token。
   - 主页右上角提供「**清除登录**」按钮，可一键清除应用加密存储中的所有会话凭证（如需同时清理系统 `WebView` 缓存的网页登录态，可在手机系统「应用管理 → TuneBridge → 清除数据」中彻底清理）。
   - 相关源码：`app/src/main/java/com/tunebridge/app/data/local/CredentialStore.kt`、`app/src/main/AndroidManifest.xml`

3. **无自有后端服务器，无遥测与数据收集**
   - 应用没有任何中转服务器、云端数据库或第三方分析/广告/崩溃上报 SDK（可在 `gradle/libs.versions.toml` 与 `app/build.gradle.kts` 中核对全部依赖）。
   - 全部网络请求均由本机直接发往官方域名：
     - QQ 音乐相关：`graph.qq.com`、`y.qq.com`、`c.y.qq.com`、`u.y.qq.com`（及解析用户主动粘贴的分享链接重定向）
     - Apple Music 相关：`music.apple.com`、`amp-api.music.apple.com`
   - 相关源码：`app/src/main/java/com/tunebridge/app/data/qq/QqMusicClient.kt`、`app/src/main/java/com/tunebridge/app/data/apple/AppleMusicApiClient.kt`

4. **最小化权限声明**
   - `INTERNET`：直连 QQ 音乐与 Apple Music 官方服务；
   - `FOREGROUND_SERVICE` / `FOREGROUND_SERVICE_DATA_SYNC`：支持大批次歌单在后台持续迁移；
   - `POST_NOTIFICATIONS`：在系统通知栏展示实时迁移进度（Android 13+ 按需请求）。
   - 不申请通讯录、位置、相机或全盘文件读写权限（本地文件导入使用系统文件选择器 SAF）。

> 如您对安装包来源有顾虑，强烈建议自行审阅上述核心源码，并直接在本地使用 Android Studio / Gradle 从源码编译安装。

---

## 环境要求与构建

### 运行环境
- **系统版本**：Android 8.0（API 26）及以上（`targetSdk = 35`）
- **账号前提**：
  - 写入 Apple Music 资料库或歌单需要具备有效的 Apple Music 订阅，且账号可在网页端正常访问 `music.apple.com`；
  - 写入 QQ 音乐或读取私密「我喜欢」歌单需要登录对应 QQ 音乐账号。

### 从源码构建
- **开发工具**：Android Studio（Ladybug 或更高版本）
- **JDK 版本**：JDK 17（项目内置 Gradle Wrapper `8.11.1`，AGP `8.7.3`，Kotlin `2.1.0`）

```bash
# 运行单元测试
./gradlew testDebugUnitTest

# 编译调试安装包（产物位于 app/build/outputs/apk/debug/）
./gradlew assembleDebug
```

Windows PowerShell / CMD 可将 `./gradlew` 替换为 `.\gradlew.bat`。

---

## 使用方法

### 1. QQ 音乐 → Apple Music
1. 在顶部选择 **「QQ 音乐 → Apple」**。
2. 在「账号连接」中登录 **Apple Music**（必填，作为写入目标）；如需拉取私密「我喜欢」歌单，请同时登录 **QQ 音乐**（支持 QQ 账号直登、桌面官网含微信/扫码登录）。
3. 选择以下任一方式加载源歌单：
   - 点击 **「一键拉取『我喜欢』」**；
   - 点击 **「通过分享链接解析」**，粘贴 QQ 音乐歌单链接；
   - 点击 **「导入本地歌单文件」**，选择本地 `JSON` / `CSV` / `TXT` 文件。
4. 按需开关「同步建『QQ音乐我喜欢』歌单」，点击 **「开始全自动导入 Apple Music」**。
5. 迁移结束后，可进入 **「待确认与未匹配清单」** 手动点选候选曲目导入，或点击右上角「导出」分享未匹配清单。

### 2. Apple Music → QQ 音乐
1. 在顶部切换至 **「Apple → QQ 音乐」**。
2. 登录 **Apple Music** 与 **QQ 音乐** 账号。
3. 点击 **「选择 Apple Music 歌单 / 资料库」** 选取「资料库全部歌曲」或任一自建歌单（也可通过本地文件导入）。
4. 按需开关「同步建『Apple Music 导入』歌单」（关闭则直接写入 QQ 音乐「我喜欢」），点击 **「开始全自动导入 QQ 音乐」**。

### 本地歌单文件兜底格式参考
- **TXT**：每行一首，支持 `歌名 - 歌手`、`歌名 — 歌手` 或制表符分隔，自动忽略 `#` 开头注释行及行首序号（如 `1. 晴天 - 周杰伦`）。
- **CSV**：支持带表头（识别 `title`/`song`/`歌名`、`artist`/`singer`/`歌手`、`album`/`专辑`）或无表头（默认依次为歌名、歌手、专辑）。
- **JSON**：支持曲目数组 `[...]`，或包含 `tracks` / `songs` / `songlist` 数组字段的对象，兼容 `title`/`name`/`songname` 与 `artists`/`artist`/`singer` 等常见字段。

---

## 已知限制

- **依赖第三方网页端接口**：本项目通过 QQ 音乐与 Apple Music 网页端现有接口完成歌单读写，并非官方长期稳定的开放 API。若平台后续调整登录验证机制、风控策略、接口结构或限流规则，部分功能可能失效并需要适配更新。
- **登录态有效期**：网页端会话 Cookie 与 Token 存在平台侧自然过期时间，失效时应用会提示重新登录，重新登录后可从断点继续。
- **QQ 音乐歌单读取范围**：目前账号登录后的一键拉取仅针对 QQ 音乐「我喜欢」歌单；其余自建或收藏歌单请使用「通过分享链接解析」或「导入本地歌单文件」方式迁移。
- **跨平台版权与版本差异**：受限于两平台版权归属、地区曲库（Storefront）及专辑/现场版本命名差异，部分曲目可能无法自动高置信度匹配，需在「待确认与未匹配清单」中手动选择或导出后自行补充。
- **地区探测说明**：Apple Music 登录页默认打开国区入口（`music.apple.com/cn/browse`），开始迁移时会自动调用 `/v1/me/storefront` 探测当前账号实际所属地区。

---

## 免责声明

- 本项目仅作为个人学习交流与歌单整理辅助工具发布，与腾讯 QQ 音乐及 Apple Inc. 无任何隶属、授权或官方合作关系。
- 请仅对您本人合法拥有的账号与歌单数据进行迁移操作，合理控制使用频率，并自觉遵守各音乐平台的用户协议与相关法律法规。
- 本软件按“现状（AS IS）”提供，不作任何明示或暗示的担保；因第三方平台策略变更、账号风控或使用本工具产生的任何直接或间接风险与后果，均由使用者自行承担。
