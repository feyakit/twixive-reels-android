# TwiXive Reels（Android 去广告自用版）

基于原生 Android `WebView` 封装的轻量级自用客户端，加载 `https://twixive.net/reels`，内置三层去广告与防跳转机制。体积小、零第三方依赖、无需安装庞大的 Android Studio 依赖库即可直接构建 APK。

## 主要功能

- **三层去广告**：
  1. **网络层拦截**：在 `shouldInterceptRequest` 中屏蔽常见广告、弹窗与统计域名（内置 [`adblock_hosts.txt`](app/src/main/assets/adblock_hosts.txt)）。
  2. **跳转与弹窗拦截**：阻止 `window.open` 新窗口弹窗、非 HTTPS 协议唤起外部 App，以及非用户点击触发的异常跳转；点击外部域名时弹窗确认，可一键加入屏蔽列表。
  3. **页面元素清理**：通过 [`cosmetic.js`](app/src/main/assets/cosmetic.js) 注入 CSS 与 `MutationObserver`，持续隐藏滚动过程中动态插入的广告容器和浮窗，并保持视频内联播放（`playsinline`）。
- **App 内自定义规则**：点击右上角半透明悬浮按钮 `⋮` →「自定义屏蔽域名」，无需重新编译即可添加新域名（支持子域名自动匹配）。
- **实用功能**：全屏视频播放、长按链接/视频下载与复制、清理缓存、拦截次数统计、返回键历史导航、双击返回退出。
- **核心域名白名单**：默认放行 `twixive.net`、`twimg.com`、`x.com`、`twitter.com`，避免误伤视频流。

## 获取 APK（推荐方式：GitHub Actions）

1. 打开仓库的 **Actions** 页面。
2. 点击最新一次成功的 **Build Android APK** 运行记录。
3. 在底部 **Artifacts** 区域下载 `TwiXiveReels-debug-apk`，解压后将 `.apk` 传到安卓手机安装即可。

（也可以在 Actions 页面手动点击 **Run workflow** 重新构建。）

## 本地构建 APK

需要 JDK 17+ 与 Android SDK（`android-35`、`build-tools 35.0.0`）：

```bash
export ANDROID_HOME=/path/to/android-sdk
chmod +x build_apk.sh
./build_apk.sh
```

输出文件位于 `build/TwiXiveReels-debug.apk`。

## 目录结构

```text
.
├── .github/workflows/build-apk.yml   # GitHub Actions 自动构建 APK
├── build_apk.sh                      # 零 Gradle 依赖的 APK 构建脚本
└── app/src/main/
    ├── AndroidManifest.xml
    ├── assets/
    │   ├── adblock_hosts.txt         # 内置广告域名屏蔽列表
    │   └── cosmetic.js               # CSS/JS 页面元素清理与防弹窗脚本
    ├── java/com/personal/twixivereels/
    │   ├── AdBlocker.java            # 拦截引擎 + 自定义规则持久化
    │   └── MainActivity.java         # 全屏 WebView 容器与悬浮菜单
    └── res/                          # 图标与暗色主题资源
```

## 注意事项

- 本项目仅供个人学习与自用，请勿用于商业用途或违反目标站点条款的场景。
- 若发现新的漏网广告，可直接长按点击触发拦截弹窗后点「加入屏蔽」，或在菜单「自定义屏蔽域名」中手动添加。
