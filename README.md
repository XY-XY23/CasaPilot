# CasaPilot

CasaPilot 是一个面向家庭局域网/自托管场景的极简 **CasaOS** Android 封装应用。基于 Kotlin + Jetpack Compose (Material 3) 构建，提供沉浸式全屏浏览、边缘助手侧滑控制台、多服务器管理、HTML5 全屏播放和内置离线错误页。

CasaPilot is a minimal, open-source Android WebView shell for **CasaOS** on your local network, built with Kotlin and Jetpack Compose (Material 3).

## Screenshots

| CasaOS Home | Control Center | Server Editor |
| --- | --- | --- |
| _Screenshot coming soon_ | _Screenshot coming soon_ | _Screenshot coming soon_ |

## Features

- Full edge-to-edge immersive WebView with transparent system bars (Android 10–15).
- Narrow translucent edge handle with vertical drag, auto fade, left/right side switch.
- Material 3 side control center: server status & latency, quick actions, server list, server editor, about.
- Onboarding flow instead of system dialogs; out-lined Material 3 server form with connection test and address hints.
- Multiple server profiles: switch, edit, delete, test connection, set default.
- Optional native CasaOS auto sign-in: username and password are entered with the server profile, exchanged via `/v1/users/login`, and injected into WebView localStorage (`access_token`, `refresh_token`, `expires_at`, `user`, `version`). 2FA accounts fall back to the login page.
- Native Compose error overlay with retry / open init page / edit server actions — never a blank white screen.
- Proper `onShowCustomView` / `onHideCustomView` implementation for HTML5 video fullscreen, orientation and system bar restore.
- CasaOS dashboard `target="_blank"` / `window.open` app launches are loaded in the main WebView (Emby etc. open inside the app and Back returns to CasaOS).
- File upload (`onShowFileChooser`), downloads via `DownloadManager`, cookies, DOM storage, mixed content, cleartext LAN HTTP.
- Adaptive vector icon with Android 13 monochrome themed icon support.
- English and Simplified Chinese resources.

## Installation

### Download from GitHub Actions

1. Push the repository or run the **Android Release Build** workflow manually.
2. Open the run summary and download the `casapilot-debug-apk` artifact. It is debug-signed and can be installed directly (the workflow no longer uploads an unsigned release APK).
3. Install the APK on an Android 10+ device (allow installing unknown apps if prompted).

### Build locally

Requirements: JDK 17, Android SDK Platform 35, Gradle 8.9+.

```bash
gradle assembleDebug
# APK: app/build/outputs/apk/debug/app-debug.apk
```

Or open the project in Android Studio and run the `app` configuration.

## Usage

- First launch: fill in your CasaOS address (for example `http://192.168.1.10:80`). `http://` is added automatically and trailing slashes are removed.
- Optional automatic sign-in: fill in the CasaOS username and password in the same server form. On save CasaPilot calls `/v1/users/login` natively, writes the token into WebView localStorage, and enters the dashboard. Accounts with 2FA stop on the login page for the verification code.
- Normal browsing hides every overlay control. Tap or drag the narrow capsule at the screen edge to open the control center.
- Long-press the system Back key as a fallback to open the control center.
- In the control center you can go back to the CasaOS home page, reload, toggle immersive mode, clear WebView cache, switch mobile/desktop User-Agent, manage servers and change the edge handle side.
- Errors are shown as a native Compose overlay (never a blank WebView page) with Retry / Open init page / Edit server.

## Disclaimer

CasaPilot is an unofficial open-source client and is not affiliated with, endorsed by, or sponsored by CasaOS or its maintainers. CasaOS is a trademark of its respective owners. Use at your own risk.

## License

[MIT](LICENSE)
