# SyncthingMP

[![License: MIT](https://img.shields.io/badge/License-MIT-blue.svg)](https://opensource.org/licenses/MIT)
<a href="https://github.com/cacheci/syncthing-mobile-multiplatform/releases/latest" alt="GitHub release"><img src="https://img.shields.io/github/v/release/cacheci/syncthing-mobile-multiplatform" /></a>
[![Build App](https://github.com/cacheci/syncthing-mobile-multiplatform/actions/workflows/alpha-preview.yml/badge.svg)](https://github.com/cacheci/syncthing-mobile-multiplatform/actions/workflows/alpha-preview.yml)

SyncthingMP 是使用 Kotlin Multiplatform 开发的非官方 Syncthing 客户端，与 Syncthing 项目无隶属关系，也未获其官方背书。

## 许可与源码

本项目的原创代码采用 [MIT 许可证](LICENCE)。Syncthing Core、Syncthing 标志及其衍生图标由 [MPL-2.0](https://www.mozilla.org/MPL/2.0/) 单独授权。其他第三方组件保留各自的许可证。

Syncthing Core 和原始标志由 The Syncthing Authors 提供。要获取与发行版对应的源码，请在本仓库切换到该版本的标签或构建提交，然后查看以下文件。

- [Syncthing Core](third_party/syncthing) 子模块指向内置核心的源码提交，其中包含原始标志 `assets/logo-only.svg` 和 MPL-2.0 全文。
- [Android 图标资源](androidApp/src/main/res/drawable) 中的 `app_logo.xml`、`app_logo_foreground.xml` 和 `app_logo_background.xml` 将原标志转换为矢量图并适配了 Android 自适应图标。
- [共享图标资源](shared/src/commonMain/composeResources/drawable) 包含 `logo-only.png` 和 `logo-qr.png`。

## Android

- Application ID：`moe.https.syncthing`
- `compileSdk`：37
- `targetSdk`：37
- `minSdk`：28
- 支持的核心架构：`arm64-v8a`、`armeabi-v7a`、`x86`、`x86_64`

### Android TODO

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

## iOS

- Xcode 工程：`iosApp/iosApp.xcodeproj`
- Deployment target：iOS 16.0
- Kotlin target：`iosArm64`
- Xcode 构建时会通过 Gradle 的 `:shared:embedAndSignAppleFrameworkForXcode` 任务生成并链接 `Shared.framework`

当前 iOS target 仅为 UI Demo。业务代码未生效。
