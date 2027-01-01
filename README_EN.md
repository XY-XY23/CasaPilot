# CasaPilot

> **An unofficial, immersive Android WebView client for [CasaOS](https://casaos.io) on your home LAN** — full-screen CasaOS browsing with a game-assistant-style edge-swipe control console.

[![Release](https://img.shields.io/github/v/release/XY-XY23/CasaPilot?label=release&color=22d3ee)](https://github.com/XY-XY23/CasaPilot/releases/latest)
[![License: MIT](https://img.shields.io/github/license/XY-XY23/CasaPilot?color=3fb950)](LICENSE)
![Android API](https://img.shields.io/badge/Android%20API-29%2B-3ddc84?logo=android&logoColor=white)
![Kotlin](https://img.shields.io/badge/Kotlin-2.0.21-7f52ff?logo=kotlin&logoColor=white)

[Download latest](https://github.com/XY-XY23/CasaPilot/releases/latest) · [中文 README](README.md) · [FAQ (中文)](docs/FAQ.md)

---

## What is CasaPilot?

CasaPilot is an **unofficial**, open-source Android shell for CasaOS: it wraps the CasaOS web dashboard into an app that actually feels native on a phone — no address bar, no native title bar or bottom bar, no clutter. Like a game assistant, a hideable edge handle opens a Material 3 control console for switching servers, going back to the CasaOS home page, reloading, toggling the User-Agent and clearing the cache.

It is more than "a WebView around a website": it makes CasaOS and the third-party web apps launched from its dashboard (Emby, EmbyX, Kavita, DeepSeekHarness, …) render, respond to taps, play full-screen HTML5 video and navigate back properly inside the phone's system WebView.

- Stack: Kotlin + Jetpack Compose (Material 3), single Activity + WebView
- Application ID: `io.github.xyxy23.casapilot`
- Minimum: Android 10 (API 29), targetSdk 35
- License: MIT

## Features

- **Immersive full-screen**: edge-to-edge transparent system bars, no native title bar / bottom bar.
- **Edge-swipe drawer**: translucent handle on the screen edge; tap or swipe inward to open the Material 3 control console; switchable between left and right side.
- **Hideable handle**: hide the handle and its swipe strip completely for 100% immersion.
- **Multiple servers**: add / edit / delete / set default / switch between several CasaOS servers.
- **Connection test**: check reachability and latency before saving a server.
- **CasaOS sign-in & onboarding fallback**: optionally store CasaOS credentials; on save the app calls `/v1/users/login` natively and writes the session into the WebView. A native login card appears when the web login page stays blank; the app falls back through the root address, the welcome route and the login route; when nothing renders, a native Compose error overlay (Retry / Open init page / Edit server) is shown instead of a white screen.
- **Third-party apps stay in-app**: `target="_blank"` / `window.open` launches from the CasaOS dashboard (Emby etc.) load in the main WebView; Back returns straight to CasaOS.
- **HTML5 video fullscreen**: proper `onShowCustomView` / `onHideCustomView` with landscape playback, keep-screen-on and state restore.
- **File upload / download**: `onShowFileChooser` for uploads, system `DownloadManager` for downloads.
- **Layered Back handling**: fullscreen video → close drawer → web history → quick double-press Back opens the control console (replaces long-press Back, which does not exist on gesture navigation).
- **Extras**: mobile / desktop User-Agent toggle, clear cache, stale-cache cleanup on app upgrade, adaptive vector icon with Android 13 themed icon support, English / Simplified Chinese UI.

## Installation & Download

Go to **[GitHub Releases (latest)](https://github.com/XY-XY23/CasaPilot/releases/latest)** and download the latest `CasaPilot-v1.0.0.apk`.

- **Minimum Android version**: Android 10 (API 29) or newer.
- **Signature**: official releases are signed in GitHub Actions with the project's release key stored in repository Secrets and verified with `apksigner verify`; later builds signed with the same key can be installed as in-place upgrades.
- v1.0.0 changes the package name from the placeholder `io.github.yourname.casapilot` to `io.github.xyxy23.casapilot` — **uninstall any old test build before installing this release**.

## Screenshots

All photos below are captured on a real Android device (server address and login name are redacted in the screenshots):

| Home (immersive full-screen) | Slide-in control console |
| --- | --- |
| ![Home](docs/screenshots/1_home.png) | ![Control console](docs/screenshots/2_sidebar.png) |

| Server setup (add / edit form) | In-app video playback (Emby) |
| --- | --- |
| ![Server setup](docs/screenshots/3_server_edit.png) | ![Emby player](docs/screenshots/4_fullscreen.png) |

> `docs/screenshots/5_error.png` (the native error overlay shown instead of a white screen when the network is down or the address is wrong) is still to be captured — see [docs/screenshots/README.md](docs/screenshots/README.md).

Social preview cover (1280×640): [`docs/social-preview.png`](docs/social-preview.png) (vector source: [`docs/social-preview.svg`](docs/social-preview.svg)).

## Usage

1. First launch opens the "Connect your first server" form.
2. Enter the **server address** (e.g. `http://192.168.1.10:80`; `http://` is added automatically, trailing slashes are removed).
3. Optionally fill in the **CasaOS username / password** for automatic sign-in (fill both or leave both empty).
4. Tap **Test** to check reachability and latency, then **Save & connect**.
5. The edge handle (tap or swipe inward) opens the control console: server status & latency, CasaOS Home, reload, re-init, clear cache, UA toggle, immersive mode, server list, edge-handle settings and about.
6. **Hide the handle** in Control console → Edge handle → *Hide edge handle (full immersion)*. To get it back, **quickly press Back twice** to open the control console and turn the switch off.
7. **Back button order**: exit fullscreen video → close drawer → web history → quick double-press Back opens the control console.

### LAN HTTP security note

CasaPilot allows cleartext HTTP because most home CasaOS setups run on `http://` LAN addresses. Passwords and session tokens can be sniffed on untrusted Wi-Fi — use it only on your own trusted LAN, and use Tailscale / WireGuard or an HTTPS reverse proxy for remote access. Stored credentials live only in the app's private storage and are removed on uninstall.

More details (2FA, cache, white-screen troubleshooting, multi-server, …) are in [docs/FAQ.md](docs/FAQ.md) (Chinese).

## Build from Source

Requirements: JDK 17, Android SDK Platform 35, Gradle 8.9+ (or Android Studio Ladybug or newer).

```bash
git clone https://github.com/XY-XY23/CasaPilot.git
cd CasaPilot

gradle assembleDebug     # app/build/outputs/apk/debug/app-debug.apk
gradle assembleRelease   # app/build/outputs/apk/release/app-release.apk
```

### Release signing (environment variables)

No keystore or password is stored in this repository. Release signing is injected through environment variables:

| Variable | Meaning |
| --- | --- |
| `CASAPILOT_KEYSTORE` | Absolute path to the decoded keystore file (`.p12` / `.jks`) |
| `KEYSTORE_PASSWORD` | Keystore password |
| `KEY_ALIAS` | Key alias |
| `KEY_PASSWORD` | Key password |

Without `CASAPILOT_KEYSTORE`, `assembleRelease` falls back to the debug signing key (an installable test signature, not meant for long-term distribution).

### GitHub Actions

Workflow: [`.github/workflows/android-release.yml`](.github/workflows/android-release.yml)

- **Triggers**: pushing a `v*` tag (e.g. `v1.0.0`) or manual `workflow_dispatch`.
- **Build**: `gradle assembleRelease`, APK renamed to `CasaPilot-v<versionName>.apk`.
- **Verify**: `apksigner verify --verbose --print-certs` output is written to the run summary.
- **Publish**: on tag pushes, creates / updates the GitHub Release and uploads the APK; release notes come from `.github/release-notes/<tag>.md` when present, otherwise generated automatically.
- **Permissions**: `permissions: contents: write`.
- **Artifact**: also uploaded as the `casapilot-release-apk` Actions artifact (90 days).

#### Required Secrets

| Secret | Value |
| --- | --- |
| `SIGNING_KEY_BASE64` | Base64 of the keystore file (single line: `base64 -w 0 keystore.p12`) |
| `KEYSTORE_PASSWORD` | Keystore password |
| `KEY_ALIAS` | Key alias |
| `KEY_PASSWORD` | Key password |

> If `SIGNING_KEY_BASE64` is not configured, the workflow falls back to an auto-generated **debug keystore** — an **installable test signature** only; builds are not guaranteed to upgrade in place.

To create your own release key:

```bash
keytool -genkeypair -v -keystore casapilot-release.p12 -storetype PKCS12 \
  -alias casapilot -keyalg RSA -keysize 2048 -validity 10000 \
  -dname "CN=CasaPilot"
base64 -w 0 casapilot-release.p12 > keystore.b64   # macOS: base64 -i
```

Add the four Secrets in `Settings → Secrets and variables → Actions`. **Never commit keystores, their Base64 or passwords.**

## Disclaimer

- CasaPilot is an **unofficial** open-source project, not affiliated with, endorsed by, or sponsored by CasaOS or its maintainers. CasaOS is a trademark of its respective owners.
- Intended for personal home-LAN / self-hosted use only; follow your local laws and do not use it for unauthorized access.
- Provided "as is", without warranty of any kind; use at your own risk.

## License

[MIT](LICENSE)
