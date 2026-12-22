# TwiXive Reels（Android 去广告自用版）

基于原生 Android `WebView` 封装的轻量级自用客户端，加载 `https://twixive.net/reels`，内置三层去广告、防跳转以及 **App 内在线升级**。零第三方依赖，直接通过 Android SDK 编译，安装包极小。

## 主要功能

- **三层去广告**：
  1. **网络层拦截**：在 `shouldInterceptRequest` 中屏蔽常见广告、弹窗与统计域名（内置 [`adblock_hosts.txt`](app/src/main/assets/adblock_hosts.txt)）。
  2. **跳转与弹窗拦截**：阻止 `window.open` 新窗口弹窗、非 HTTPS 协议唤起外部 App，以及非用户点击触发的异常跳转；点击外部域名时弹窗确认，可一键加入屏蔽列表。
  3. **页面元素清理**：通过 [`cosmetic.js`](app/src/main/assets/cosmetic.js) 注入 CSS 与 `MutationObserver`，持续隐藏滚动过程中动态插入的广告容器和浮窗，并保持视频内联播放（`playsinline`）。
- **App 内在线升级**：
  - 启动时静默检查 GitHub Releases 最新版本，也可点击右上角 `⋮` →「检查更新」手动检查。
  - 发现新版本后在 App 内直接下载（带进度条）并调起系统安装器完成覆盖安装。
  - 支持公开仓库免配置升级，也支持在「在线更新设置」中填入只读 **GitHub Token** 用于私有仓库升级。
- **App 内自定义规则**：点击右上角半透明悬浮按钮 `⋮` →「自定义屏蔽域名」，无需重新编译即可添加新域名（支持子域名自动匹配）。
- **实用功能**：全屏视频播放、长按链接/视频下载与复制、清理缓存、拦截次数统计、返回键历史导航、双击返回退出。
- **核心域名白名单**：默认放行 `twixive.net`、`twimg.com`、`x.com`、`twitter.com`，避免误伤视频流。

## 首次获取 APK

1. 打开仓库的 **Actions** 页面（或 **Releases** 页面）。
2. 点击最新一次成功的 **Build Android APK** 运行记录。
3. 在底部 **Artifacts** 下载并解压 `.apk`，传到安卓手机安装。

## 后续发布新版本（触发 App 内升级）

1. **配置固定签名（重要！只需做一次）**  
   如果每次 CI 都临时生成随机签名密钥，安卓系统会拒绝覆盖安装。建议生成一个固定 keystore 并存入仓库 **Settings → Secrets and variables → Actions**：
   ```bash
   keytool -genkeypair -v -keystore release.keystore -alias release -keyalg RSA -keysize 2048 -validity 10000
   base64 -w0 release.keystore
   ```
   添加以下 Secrets：
   - `ANDROID_KEYSTORE_BASE64`（上一步输出的 base64 字符串）
   - `ANDROID_KEYSTORE_PASS`（keystore 密码）
   - `ANDROID_KEY_ALIAS`（如 `release`）
   - `ANDROID_KEY_PASS`（密钥密码，可与 keystore 密码相同）

2. **打 Tag 推送自动发版**：
   ```bash
   git tag v1.0.1
   git push origin v1.0.1
   ```
   GitHub Actions 会自动编译 `TwiXiveReels-v1.0.1.apk` 并发布到 **Releases**，手机上的 App 打开后即可检测到新版本并一键在线升级。

3. **私有仓库说明**：
   - 若仓库保持私有：在 App 菜单「在线更新设置」中填入一个仅包含该仓库 `Contents: Read-only` 权限的 Fine-grained Personal Access Token。
   - 若不想配 Token：将仓库改为公开即可免 Token 直接检查与下载升级。

## 本地构建 APK

需要 JDK 17+ 与 Android SDK（`android-35`、`build-tools 35.0.0`）：

```bash
export ANDROID_HOME=/path/to/android-sdk
export VERSION_NAME=1.0.0
chmod +x build_apk.sh
./build_apk.sh
```

输出文件位于 `build/TwiXiveReels-v1.0.0.apk`。

## 目录结构

```text
.
├── .github/workflows/build-apk.yml   # GitHub Actions 自动构建与 Release 发版
├── build_apk.sh                      # 零 Gradle 依赖的 APK 构建与签名脚本
└── app/src/main/
    ├── AndroidManifest.xml
    ├── assets/
    │   ├── adblock_hosts.txt         # 内置广告域名屏蔽列表
    │   └── cosmetic.js               # CSS/JS 页面元素清理与防弹窗脚本
    ├── java/com/personal/twixivereels/
    │   ├── AdBlocker.java            # 拦截引擎 + 自定义规则持久化
    │   ├── ApkFileProvider.java      # 更新包 FileProvider（零依赖实现）
    │   ├── AppUpdater.java           # GitHub Releases 在线检查/下载/安装器
    │   └── MainActivity.java         # 全屏 WebView 容器与悬浮菜单
    └── res/                          # 图标与暗色主题资源
```
