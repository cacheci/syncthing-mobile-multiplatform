# SyncthingMP

[![License: MIT](https://img.shields.io/badge/License-MIT-blue.svg)](https://opensource.org/licenses/MIT)
<a href="https://github.com/cacheci/syncthing-mobile-multiplatform/releases/latest" alt="GitHub release"><img src="https://img.shields.io/github/v/release/cacheci/syncthing-mobile-multiplatform" /></a>
[![Build App](https://github.com/cacheci/syncthing-mobile-multiplatform/actions/workflows/alpha-preview.yml/badge.svg)](https://github.com/cacheci/syncthing-mobile-multiplatform/actions/workflows/alpha-preview.yml)

**English** | [简体中文](docs/README.zh-CN.md)

**SyncthingMP** is an unofficial [Syncthing](https://syncthing.net/) client built with Kotlin Multiplatform and Compose Multiplatform. It is not affiliated with, maintained by, or endorsed by the official Syncthing project.

> [!NOTE]
> `androidApp` is currently the primary functional client with embedded Syncthing Core support. `iosApp` is a UI demo only — Android business logic and core integration are not yet available on iOS.

## Screenshots

| Home | Connections | Settings |
| :---: | :---: | :---: |
| <img src="docs/screenshots/home.png" width="240" alt="Home screen" /> | <img src="docs/screenshots/connections.png" width="240" alt="Connections screen" /> | <img src="docs/screenshots/settings.png" width="240" alt="Settings screen" /> |

## Features

- **Modern Multiplatform UI**: Built with Compose Multiplatform and Miuix, featuring adaptive navigation, optional bar blur, light/dark/system themes, and Monet dynamic color support on Android.
- **Embedded Syncthing Core (Android)**: Manages the built-in Syncthing binary across multiple ABIs, with support for core lifecycle control, auto-start conditions, and core switching/importing.
- **Full Sync Management**: Manage devices, folders, recent changes, core logs, and the built-in Syncthing Web UI directly from the app.
- **Backup & Restore**: Export and import app/core configurations safely.

## Comparison with Other Android Clients

| Feature / Aspect | **SyncthingMP** (This App) | [Syncthing-Fork](https://github.com/researchxxl/syncthing-android) | [BasicSync](https://github.com/chenxiaolong/BasicSync) |
| :--- | :--- | :--- | :--- |
| **License** | MIT (App) + MPL-2.0 (Core) | MPL-2.0 | GPL-3.0-only (App) + MPL-2.0 (Core) |
| **UI & Architecture** | KMP + Compose Multiplatform (Miuix) | Native Android Views | Android + Web UI |
| **Core Integration** | Embedded native binary (supports core version selection) | Embedded native binary wrapper | Integrated in main process (with custom patches) |
| **Native Management UI** | ✅ (Home, Connections, Folders, Recent Changes, Settings) | ✅ (Devices, Folders, Status, Settings) | ❌ (configured via Syncthing Web UI) |
| **Built-in Web UI** | ✅ (integrated WebView) | ✅ (WebView / external browser) | ✅ (primary configuration UI) |
| **Auto-Start / Run Conditions** | ✅ | ✅ | ✅ |
| **SAF / External Storage** | ❌ | ⚠️ (native storage permissions / read-only SD card) | ✅ |
| **Backup & Restore** | ✅ | ✅ | ⚠️ (via standard Syncthing config / Web UI) |
| **Diagnostics & Logs** | ⚠️ (diagnostic bundle, trace facilities, env vars, DB reset in TODO) | ✅ | ✅ |
| **Broadcast / Automation API** | ❌ | ✅ | ❌ |

## Downloads

Pre-built APKs are available on the [GitHub Releases](https://github.com/cacheci/syncthing-mobile-multiplatform/releases/latest) page.

### Android Specifications

- **Application ID**: `moe.https.syncthing`
- **compileSdk**: `37`
- **targetSdk**: `37`
- **minSdk**: `28`
- **Supported ABIs**: `arm64-v8a`, `armeabi-v7a`, `x86`, `x86_64`

## Support & Issues

If you run into a bug or unexpected behavior:

1. Search existing [GitHub Issues](https://github.com/cacheci/syncthing-mobile-multiplatform/issues) to see if it has already been reported.
2. When opening a new issue, include your app version, Android version/device model, Syncthing Core version, steps to reproduce, and relevant logs (with sensitive IDs or paths redacted).

## Building from Source

### Prerequisites

- **JDK**: 21
- **Android SDK**: API 37 (`compileSdk 37`)
- **Android NDK**: `28.2.13676358`
- **Go**: `1.27.1` (required to build the embedded Syncthing Core)
- **Python 3** (used by `androidApp/build-syncthing.py`)

### Clone & Submodules

This repository uses Git submodules under `third_party/` (`syncthing`, `scripta`, `miuix`). Clone with submodules initialized:

```bash
git clone --recursive https://github.com/cacheci/syncthing-mobile-multiplatform.git
cd syncthing-mobile-multiplatform
```

If you already cloned without `--recursive`:

```bash
git submodule update --init --recursive
```

### Build & Test Commands

```bash
# Build Android Debug APK
./gradlew :androidApp:assembleDebug

# Run shared host unit tests
./gradlew :shared:testAndroidHostTest

# Run Android unit tests
./gradlew :androidApp:testDebugUnitTest
```

### iOS (UI Demo)

- **Xcode Project**: `iosApp/iosApp.xcodeproj`
- **Deployment Target**: iOS 16.0
- **Kotlin Target**: `iosArm64`
- Xcode builds invoke Gradle's `:shared:embedAndSignAppleFrameworkForXcode` task to generate and link `Shared.framework`.

> As noted above, the iOS target is currently a UI demo only and business logic is not active.

## Project Structure

- `shared/` — Shared Compose Multiplatform UI, ViewModels, state models, business logic, and platform abstractions.
- `androidApp/` — Android entry point, background service, system integration, and embedded Syncthing Core build scripts.
- `iosApp/` — iOS Xcode host project (UI demo).
- `third_party/` — Upstream submodules (`syncthing`, `scripta`, `miuix`).

## Roadmap

### Android

- [ ] Advanced folder features
  - [ ] Run scripts after sync completes
  - [ ] Per-folder independent run conditions
- [ ] Android system integration
  - [ ] Sync files via SAF (Storage Access Framework)
  - [ ] Controlled broadcast triggers
  - [ ] Folder sync completion broadcast API
- [ ] Troubleshooting & diagnostics
  - [ ] Export diagnostic & support bundles
  - [ ] Select Syncthing trace facilities and view detailed logs
  - [ ] Safely configure core environment variables
  - [ ] Reset database and delta sync state
  - [ ] Clean version directories and restore ignored devices/folders
- [ ] Advanced networking & TLS
  - [ ] Custom proxy support

### iOS

WIP

## License & Source Code

Original code in this repository is licensed under the [MIT License](LICENCE). Syncthing Core, the Syncthing logo, and derivative icons are separately licensed under [MPL-2.0](https://www.mozilla.org/MPL/2.0/). Other third-party components retain their respective licenses.

Syncthing Core and the original logo are provided by The Syncthing Authors. To inspect the exact source corresponding to a release, check out the tag or commit for that release in this repository and refer to:

- [third_party/syncthing](third_party/syncthing) — Submodule pointing to the embedded Syncthing Core commit, containing the original logo `assets/logo-only.svg` and the full MPL-2.0 license text.
- [androidApp/src/main/res/drawable](androidApp/src/main/res/drawable) — Contains `app_logo.xml`, `app_logo_foreground.xml`, and `app_logo_background.xml`, adapting the original logo into vector drawables and Android adaptive icons.
- [shared/src/commonMain/composeResources/drawable](shared/src/commonMain/composeResources/drawable) — Contains `logo-only.png` and `logo-qr.png`.
