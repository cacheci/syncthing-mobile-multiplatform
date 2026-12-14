# SyncthingMP

[![License: MIT](https://img.shields.io/badge/License-MIT-blue.svg)](https://opensource.org/licenses/MIT)
<a href="https://github.com/cacheci/syncthing-mobile-multiplatform/releases/latest" alt="GitHub release"><img src="https://img.shields.io/github/v/release/cacheci/syncthing-mobile-multiplatform" /></a>
[![Build App](https://github.com/cacheci/syncthing-mobile-multiplatform/actions/workflows/alpha-preview.yml/badge.svg)](https://github.com/cacheci/syncthing-mobile-multiplatform/actions/workflows/alpha-preview.yml)

[English](../README.md) | **简体中文**

**SyncthingMP** 是基于 Kotlin Multiplatform 与 Compose Multiplatform 开发的非官方 [Syncthing](https://syncthing.net/) 客户端，与 Syncthing 官方项目无隶属关系，也未获其官方背书。

> [!NOTE]
> `androidApp` 是当前主要可用客户端并内置 Syncthing Core；`iosApp` 目前仅为 UI Demo，Android 业务能力与核心集成尚未在 iOS 生效。

## 界面截图

| 主页 | 连接 | 设置 |
| :---: | :---: | :---: |
| <img src="screenshots/home.png" width="240" alt="主页截图" /> | <img src="screenshots/connections.png" width="240" alt="连接页截图" /> | <img src="screenshots/settings.png" width="240" alt="设置页截图" /> |

## 特性

- **跨平台现代界面**：基于 Compose Multiplatform 与 Miuix 构建，支持自适应导航栏、可选顶栏/底栏模糊效果、浅色/深色/跟随系统主题以及 Android Monet 动态取色。
- **内置 Syncthing Core（Android）**：支持多 ABI 架构内置核心，提供核心生命周期控制、自动启动条件配置以及核心切换/导入能力。
- **完整同步管理**：在应用内管理设备、文件夹、最近变更、核心日志及内置 Syncthing Web UI。
- **备份与恢复**：支持应用与核心配置的安全导出和导入。

## 与其他 Android 客户端对比

| 功能 / 维度             | **SyncthingMP**（本项目）                                 | [Syncthing-Fork](https://github.com/researchxxl/syncthing-android) | [BasicSync](https://github.com/chenxiaolong/BasicSync) |
|:------------------------|:----------------------------------------------------------|:-------------------------------------------------------------------|:-------------------------------------------------------|
| **开源协议**            | MIT（应用）+ MPL-2.0（核心）                              | MPL-2.0                                                            | GPL-3.0-only（应用）+ MPL-2.0（核心）                  |
| **UI 与架构**           | KMP + Compose Multiplatform（Miuix）                      | 原生 Android Views                                                 | Android + Web UI                                       |
| **核心集成方式**        | 内置原生二进制（支持核心版本选择）                        | 内置原生二进制封装                                                 | 集成在主进程中（含定制补丁）                           |
| **原生管理界面**        | ✅（主页、连接、文件夹、最近变更、设置）                  | ✅（设备、文件夹、状态、设置）                                     | ❌（通过 Syncthing Web UI 配置）                       |
| **内置 Web UI**         | ✅（集成 WebView）                                        | ✅（WebView / 外部浏览器）                                         | ✅（作为主配置界面）                                   |
| **自动启动 / 运行条件** | ✅                                                        | ✅                                                                 | ✅                                                     |
| **SAF / 外置存储同步**  | ❌                                                        | ⚠️（原生存储权限 / 只读 SD 卡支持）                                | ✅                                                     |
| **备份与恢复**          | ✅                                                        | ✅                                                                 | ⚠️（通过标准 Syncthing 配置 / Web UI）                 |
| **诊断与日志**          | ⚠️（诊断包导出、Trace 分类、环境变量、重置数据库在 TODO） | ✅                                                                 | ✅                                                     |
| **广播 / 自动化接口**   | ❌                                                        | ✅                                                                 | ❌                                                     |

## 下载

预构建 APK 可在 [GitHub Releases](https://github.com/cacheci/syncthing-mobile-multiplatform/releases/latest) 页面获取。

### Android 规格

- **Application ID**：`moe.https.syncthing`
- **`compileSdk`**：`37`
- **`targetSdk`**：`37`
- **`minSdk`**：`28`
- **支持的核心架构**：`arm64-v8a`、`armeabi-v7a`、`x86`、`x86_64`

## 支持与反馈

如遇到问题或异常行为：

1. 请先在 [GitHub Issues](https://github.com/cacheci/syncthing-mobile-multiplatform/issues) 中检索是否已有相同反馈。
2. 提交新 Issue 时，请尽量附上应用版本、Android 系统版本与机型、Syncthing Core 版本、复现步骤以及脱敏后的相关日志。

## 从源码构建

### 环境要求

- **JDK**：21
- **Android SDK**：API 37（`compileSdk 37`）
- **Android NDK**：`28.2.13676358`
- **Go**：`1.27.1`（用于编译内置 Syncthing Core）
- **Python 3**（供 `androidApp/build-syncthing.py` 调用）

### 克隆与子模块

本仓库在 `third_party/` 下使用了 Git 子模块（`syncthing`、`scripta`、`miuix`），克隆时请一并初始化子模块：

```bash
git clone --recursive https://github.com/cacheci/syncthing-mobile-multiplatform.git
cd syncthing-mobile-multiplatform
```

如果此前未使用 `--recursive` 克隆，可执行：

```bash
git submodule update --init --recursive
```

### 构建与测试命令

```bash
# 构建 Android Debug APK
./gradlew :androidApp:assembleDebug

# 运行共享模块主机单元测试
./gradlew :shared:testAndroidHostTest

# 运行 Android 单元测试
./gradlew :androidApp:testDebugUnitTest
```

### iOS（UI Demo）

- **Xcode 工程**：`iosApp/iosApp.xcodeproj`
- **Deployment Target**：iOS 16.0
- **Kotlin Target**：`iosArm64`
- Xcode 构建时会通过 Gradle 的 `:shared:embedAndSignAppleFrameworkForXcode` 任务生成并链接 `Shared.framework`。

> 当前 iOS target 仅为 UI Demo，业务代码尚未生效。

## 项目结构

- `shared/` — 共享 Compose Multiplatform UI、ViewModel、状态模型、业务逻辑与平台抽象。
- `androidApp/` — Android 客户端入口、后台服务、系统集成及内置 Syncthing Core 构建脚本。
- `iosApp/` — iOS Xcode 宿主工程（UI Demo）。
- `third_party/` — 上游子模块（`syncthing`、`scripta`、`miuix`）。

## 路线图

### Android

- [ ] 文件夹高级功能
  - [ ] 支持同步完成后运行脚本
  - [ ] 支持为单个文件夹配置独立运行条件
- [ ] Android 系统集成
  - [ ] 同步来自 SAF 的文件
  - [ ] 支持通过受控广播触发器
  - [ ] 提供文件夹同步完成广播接口
- [ ] 完善故障排查工具
  - [ ] 支持导出诊断与支持包
  - [ ] 支持选择 Syncthing Trace 分类和查看详细日志
  - [ ] 支持安全地配置核心环境变量
  - [ ] 支持重置数据库和增量同步状态
  - [ ] 支持清理版本目录及恢复被忽略的设备和文件夹
- [ ] 增加高级网络与 TLS 功能
  - [ ] 支持自定义代理

### iOS
WIP

## 许可与源码

本项目的原创代码采用 [MIT 许可证](../LICENCE)。Syncthing Core、Syncthing 标志及其衍生图标由 [MPL-2.0](https://www.mozilla.org/MPL/2.0/) 单独授权。其他第三方组件保留各自的许可证。

Syncthing Core 和原始标志由 The Syncthing Authors 提供。要获取与发行版对应的源码，请在本仓库切换到该版本的标签或构建提交，然后查看以下文件：

- [third_party/syncthing](../third_party/syncthing) — 指向内置核心源码提交的子模块，其中包含原始标志 `assets/logo-only.svg` 和 MPL-2.0 全文。
- [androidApp/src/main/res/drawable](../androidApp/src/main/res/drawable) — 包含 `app_logo.xml`、`app_logo_foreground.xml` 和 `app_logo_background.xml`，将原标志转换为矢量图并适配了 Android 自适应图标。
- [shared/src/commonMain/composeResources/drawable](../shared/src/commonMain/composeResources/drawable) — 包含 `logo-only.png` 和 `logo-qr.png`。
