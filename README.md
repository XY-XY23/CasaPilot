# CasaPilot

> **面向家庭局域网的 CasaOS 非官方 Android 沉浸式 WebView 客户端** —— 全屏无边框浏览 CasaOS，带游戏助手式的边缘侧滑控制台。

[![Release](https://img.shields.io/github/v/release/XY-XY23/CasaPilot?label=release&color=22d3ee)](https://github.com/XY-XY23/CasaPilot/releases/latest)
[![License: MIT](https://img.shields.io/github/license/XY-XY23/CasaPilot?color=3fb950)](LICENSE)
![Android API](https://img.shields.io/badge/Android%20API-29%2B-3ddc84?logo=android&logoColor=white)
![Kotlin](https://img.shields.io/badge/Kotlin-2.0.21-7f52ff?logo=kotlin&logoColor=white)

[下载最新版](https://github.com/XY-XY23/CasaPilot/releases/latest) · [English Summary](#english-summary) · [FAQ](docs/FAQ.md) · [English README](README_EN.md)

---

## 项目定位

CasaPilot 是一个**非官方**、开源的 CasaOS 移动端外壳：它把 CasaOS 的 Web 面板包装成一个真正适合手机上使用的全屏应用 —— 没有地址栏、没有原生标题栏和底栏、没有多余的按钮，像游戏助手一样在屏幕边缘留了一条可隐藏的侧滑控制台，用来切服务器、回首页、刷新、切 UA、清缓存。

它解决的不是“把网页塞进 WebView”这么简单，而是让 CasaOS 以及从面板里打开的 Emby、EmbyX、Kavita、DeepSeekHarness 等第三方 Web 应用，在手机系统 WebView 里都能正常渲染、正常点、正常全屏播放、正常返回。

- 语言 / 技术栈：Kotlin + Jetpack Compose（Material 3），单 Activity + WebView
- 包名：`io.github.xyxy23.casapilot`
- 最低系统：Android 10（API 29），targetSdk 35
- 许可证：MIT

## 功能特性

- **全屏沉浸**：edge-to-edge 透明系统栏，无原生标题栏 / 底栏，Android 10–15 全屏浏览。
- **边缘侧滑抽屉**：屏幕边缘的半透明窄把手，点按或横向内滑呼出 Material 3 控制台；可切换把手在左侧 / 右侧。
- **把手可隐藏**：开启“隐藏边缘把手”后把手与边缘滑动条完全不可见且不响应触摸，实现 100% 沉浸。
- **多服务器管理**：添加 / 编辑 / 删除 / 设为默认 / 一键切换多台 CasaOS 服务器。
- **连接测试**：保存前即可测试服务器是否可达，并显示在线状态与延迟。
- **CasaOS 登录 / 初始化自动兜底**：可选保存 CasaOS 账号密码，保存时原生调用 `/v1/users/login` 并把会话写入 WebView；网页登录页空白时弹出原生登录卡片；页面没有可见内容时按根地址 → welcome → 登录路由依次回退；始终进不去时显示原生错误页（重试 / 打开初始化页 / 修改服务器），永不白屏。
- **应用内打开 Emby 等服务**：CasaOS 面板中 `target="_blank"` / `window.open` 打开的第三方应用都在主 WebView 内加载，返回键直接回到 CasaOS。
- **HTML5 视频全屏**：完整实现 `onShowCustomView` / `onHideCustomView`，横屏全屏播放、保持屏幕常亮，退出后恢复方向与系统栏。
- **文件上传下载**：`onShowFileChooser` 支持网页文件上传，下载交给系统 `DownloadManager`。
- **返回键分层处理**：全屏视频 → 关闭抽屉 → 网页后退 → 连按两次返回键呼出控制台（替代长按返回，适配全面屏手势导航）。
- **其他**：移动 / 桌面 User-Agent 切换、清除缓存、应用升级自动清理过期缓存、自适应矢量图标（Android 13 主题图标）、简体中文 / English 双语界面。

## 安装与下载

### 下载 APK

前往 **[GitHub Releases 最新版本](https://github.com/XY-XY23/CasaPilot/releases/latest)**，下载最新附件 `CasaPilot-v1.0.0.apk` 安装即可。

- **最低系统**：Android 10（API 29）及以上
- **签名**：正式 Release 由 GitHub Actions 使用仓库 Secrets 中保存的项目发布密钥签名，并经 `apksigner verify` 校验；同一密钥签名的后续版本可以直接覆盖升级。
- 由于 v1.0.0 正式把包名从占位的 `io.github.yourname.casapilot` 改为 `io.github.xyxy23.casapilot`，**装过旧测试版（v1.x 测试包）的设备请先卸载旧版再安装**。
- 安装时系统会提示“未知来源应用”，允许本次安装即可。

> 不想装 APK？也可以用 Android 浏览器直接访问 CasaOS，但就没有全屏沉浸、控制台、自动登录和视频全屏这些体验了。

## 截图展示

> 🖼️ **真机截图待补充** —— 仓库目前还没有提交截图，以下为占位说明。补图方式见 [docs/screenshots/README.md](docs/screenshots/README.md)。

| 首页（全屏沉浸） | 侧滑控制台 | 服务器编辑 |
| --- | --- | --- |
| `docs/screenshots/1_home.png`<br>_待补充 · 真机截图_ | `docs/screenshots/2_sidebar.png`<br>_待补充 · 真机截图_ | `docs/screenshots/3_server_edit.png`<br>_待补充 · 真机截图_ |

| HTML5 视频全屏 | 原生错误页 / 诊断 |
| --- | --- |
| `docs/screenshots/4_fullscreen.png`<br>_待补充 · 真机截图_ | `docs/screenshots/5_error.png`<br>_待补充 · 真机截图_ |

<!--
截图就位后（把 5 张 png 放进 docs/screenshots/），把上面两个占位表格删掉，取消下面这段注释：

| 首页 | 控制台 | 服务器编辑 |
| --- | --- | --- |
| ![首页](docs/screenshots/1_home.png) | ![控制台](docs/screenshots/2_sidebar.png) | ![服务器编辑](docs/screenshots/3_server_edit.png) |

| HTML5 视频全屏 | 错误页 |
| --- | --- |
| ![视频全屏](docs/screenshots/4_fullscreen.png) | ![错误页](docs/screenshots/5_error.png) |
-->

Social Preview 封面（1280×640）：[`docs/social-preview.png`](docs/social-preview.png)（矢量源文件 [`docs/social-preview.svg`](docs/social-preview.svg)）。

## 使用说明

### 首次配置

1. 首次启动进入「连接你的第一台服务器」；
2. 填写 **服务器地址**（例如 `http://192.168.1.10:80`，不写 `http://` 会自动补全）；
3. 可选填写 **CasaOS 用户名 / 密码**：两者都填即可自动登录；只填一个会提示需要同时填写或都留空；
4. 点 **测试** 可先检查连通性与延迟，点 **保存并连接** 进入面板。

### 日常使用

- 平时没有任何悬浮按钮，只在屏幕边缘保留一条窄把手；点按或横向内滑呼出 **控制台**：
  - 当前服务器在线状态与延迟
  - 回到首页 / 刷新页面 / 重新初始化页面 / 清除缓存 / 切换 UA / 沉浸模式
  - 服务器列表（切换、编辑、删除、设为默认）与添加服务器
  - 边缘把手设置（左 / 右侧、隐藏把手）与关于
- **返回键**：全屏视频 → 关闭抽屉 → 网页后退 → 连按两次返回键呼出控制台。

### 隐藏边缘把手 & 找回

- 控制台 →「边缘把手」→ 打开 **隐藏边缘把手（完全沉浸）**，把手与滑动条会完全消失且不响应触摸；
- **隐藏后找回**：连续快速按 **两次返回键** 呼出控制台，再关掉开关即可（详见 FAQ）。

### 白屏 / 登录页处理

CasaPilot 不会给你一个白屏：

- 网页登录页空白时，自动弹出原生登录卡片直接输入账号密码；
- 页面只有壁纸没有内容时，依次尝试根地址、welcome 路由、登录路由；
- 依然不可用时显示原生错误页（**重试** / **打开初始化页** / **修改服务器**），并附带版本、URL、页面尺寸、JS 报错等诊断信息。

更详细的情况（2FA、缓存、UA 切换、多服务器等）见 **[docs/FAQ.md](docs/FAQ.md)**。

### 局域网 HTTP 安全提示

CasaPilot 允许明文 HTTP 访问（家庭 CasaOS 绝大多数跑在 `http://` 局域网地址上）。这意味着**在不可信的 Wi-Fi 下，登录密码与会话 token 存在被同网段嗅探的风险**：请只在自家可信局域网内使用，外网访问请走 Tailscale / WireGuard 等 VPN 或配置 HTTPS 反向代理，不要把 CasaOS 面板直接暴露到公网。保存的账号密码仅存在本机应用私有存储，卸载即清除。

## 从源码构建

环境要求：JDK 17、Android SDK Platform 35、Gradle 8.9+（或 Android Studio Ladybug 及以上）。

```bash
git clone https://github.com/XY-XY23/CasaPilot.git
cd CasaPilot

# Debug 构建
gradle assembleDebug
# 产物：app/build/outputs/apk/debug/app-debug.apk

# Release 构建（不配签名环境变量时自动回退用 debug 签名，产物同样可安装）
gradle assembleRelease
# 产物：app/build/outputs/apk/release/app-release.apk
```

### Release 签名（环境变量）

仓库不包含任何 keystore 或密码。Release 签名通过环境变量注入：

| 环境变量 | 说明 |
| --- | --- |
| `CASAPILOT_KEYSTORE` | 解码后的 keystore 文件绝对路径（`.p12` / `.jks`） |
| `KEYSTORE_PASSWORD` | keystore 密码 |
| `KEY_ALIAS` | 密钥别名 |
| `KEY_PASSWORD` | 密钥密码 |

不设置 `CASAPILOT_KEYSTORE` 时，`assembleRelease` 会回退使用 debug 签名（可安装的测试签名，不适合长期升级分发）。

### GitHub Actions 自动发布

工作流：[`.github/workflows/android-release.yml`](.github/workflows/android-release.yml)

- **触发条件**：推送 `v*` 标签（如 `v1.0.0`）或手动 `workflow_dispatch`；
- **构建**：`gradle assembleRelease`，并把产物命名为 `CasaPilot-v<versionName>.apk`；
- **校验**：CI 中用 `apksigner verify --verbose --print-certs` 校验签名并写入运行摘要；
- **发布**：推送标签时自动创建 / 更新 GitHub Release 并上传 APK 附件；Release 说明取 `.github/release-notes/<tag>.md`，没有时自动生成；
- **权限**：工作流声明 `permissions: contents: write`；
- **产物**：同时上传为 Actions artifact `casapilot-release-apk`（保留 90 天）。

#### 需要配置的 Secrets

| Secret 名称 | 内容 |
| --- | --- |
| `SIGNING_KEY_BASE64` | keystore 文件的 Base64（单行：`base64 -w 0 keystore.p12`） |
| `KEYSTORE_PASSWORD` | keystore 密码 |
| `KEY_ALIAS` | 密钥别名 |
| `KEY_PASSWORD` | 密钥密码 |

> 如果未配置 `SIGNING_KEY_BASE64`，workflow 会自动回退到 Android 自动生成的 **debug keystore** 签名 —— 这是**可安装的测试签名**，仅适合自测，不同构建之间不保证能覆盖升级，请勿用它做正式分发。

#### 自己生成一套发布密钥（可选）

```bash
keytool -genkeypair -v -keystore casapilot-release.p12 -storetype PKCS12 \
  -alias casapilot -keyalg RSA -keysize 2048 -validity 10000 \
  -dname "CN=CasaPilot"
base64 -w 0 casapilot-release.p12 > keystore.b64   # macOS 用 base64 -i
```

然后在 GitHub 仓库 `Settings → Secrets and variables → Actions` 新建上面 4 个 Secret。**切勿把 keystore、Base64 或密码提交进仓库。**

## 免责声明

- CasaPilot 是**非官方**开源项目，与 CasaOS 及其维护者没有任何关联，也未获得其认可或赞助；CasaOS 是其各自权利人的商标。
- 本项目仅用于家庭局域网 / 自托管自用场景，请遵守当地法律法规，不要用于未经授权的访问。
- 软件按“原样”提供，不附带任何明示或暗示的担保；使用风险自负。

## 许可证

本项目基于 [MIT License](LICENSE) 开源。

---

## English Summary

**CasaPilot** is an unofficial, open-source Android shell for [CasaOS](https://casaos.io) designed for home LAN / self-hosted use: a full-screen, immersive WebView with a game-assistant-style edge-swipe control console.

- **Immersive full-screen browsing** (edge-to-edge, transparent system bars, no native title bar / bottom bar)
- **Edge-swipe control drawer** with a hideable handle (switchable left / right side)
- **Multiple server profiles** with one-tap switching and connection testing
- **CasaOS auto-login & onboarding fallback**: native `/v1/users/login` with session injected into WebView; native login card when the web login page stays blank; native error overlay (Retry / Open init page / Edit server) instead of a white screen
- **In-app third-party apps**: Emby, EmbyX, Kavita, DeepSeekHarness opened from CasaOS cards stay inside the app, Back walks back to CasaOS
- **HTML5 video fullscreen**, **file upload / download**, **layered Back handling** (fullscreen video → drawer → web history → double-press Back opens the control center)
- Kotlin + Jetpack Compose (Material 3), minSdk 29 (Android 10), targetSdk 35, MIT License

**Download**: grab the latest `CasaPilot-v1.0.0.apk` from [GitHub Releases](https://github.com/XY-XY23/CasaPilot/releases/latest). Requires Android 10 (API 29) or newer.

**Building**: JDK 17 + Android SDK 35 + Gradle 8.9+; run `gradle assembleRelease`. Pushing a `v*` tag triggers the [Android Release workflow](.github/workflows/android-release.yml), which builds a signed release APK, verifies it with `apksigner`, and publishes a GitHub Release with the APK attached. Signing credentials are injected via repository secrets (`SIGNING_KEY_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD`); without them the workflow falls back to an installable debug-keystore test signature.

See [README_EN.md](README_EN.md) for the full English documentation.

**Disclaimer**: CasaPilot is an unofficial community project and is not affiliated with, endorsed by, or sponsored by CasaOS or its maintainers. Provided “as is”, without warranty of any kind. Licensed under the [MIT License](LICENSE).
