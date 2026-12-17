# SolisReel（曜影）

基于 **Rust 共享核心（`solis-core`）** 打造的跨平台个人影音与多源媒体播放器，一套底层核心同时驱动 **Windows 桌面端（Tauri 2 + libmpv）** 与 **Android 手机 / TV / 车机三端（Kotlin + Jetpack Compose + ExoPlayer / libmpv 双内核）**，主打高兼容性、杜比视界 / HDR 流畅解码、4K 网盘播放与原生级交互体验。

## 交流与反馈

- **Telegram 交流反馈群**：[点击加入 SolisReel 交流群](https://t.me/+Q-VmBQPgyOo1YWI1)（问题反馈、版本动态与使用交流）

## 下载安装

前往 **[GitHub Releases（最新版）](../../releases/tag/latest)** 下载对应平台安装包（阶段性聚合修复后统一发布，减少频繁弹窗打扰）：

- **Windows 全内置开箱版（x64，推荐新手）**：[SolisReel-Windows-x64-Full.zip](../../releases/download/latest/SolisReel-Windows-x64-Full.zip) — 已内置 JRE 17、Node.js、Python、dex2jar、Unidbg、VC++、Vulkan 与 WebView2 引导安装程序，兼容老版/精简 Win10，解压即用。
- **Windows 精简便携版（x64）**：[SolisReel-Windows-x64-Portable.zip](../../releases/download/latest/SolisReel-Windows-x64-Portable.zip) — 体积更小（同样内置 VC++、Vulkan 与 WebView2 启动检测引导），适合本机已有环境或按需下载组件的用户。
- **Android 移动端**：[64位 arm64-v8a](../../releases/download/latest/SolisReel-Android-arm64-v8a.apk) / [32位 armeabi-v7a](../../releases/download/latest/SolisReel-Android-armeabi-v7a.apk) — 支持 Android 7.0+（双内核完整体验推荐 Android 8.0+），自动匹配架构检查更新。
- **Android TV 电视版**：[64位 arm64-v8a](../../releases/download/latest/SolisReel-TV-arm64-v8a.apk) / [32位 armeabi-v7a](../../releases/download/latest/SolisReel-TV-armeabi-v7a.apk) — 独立包名 `com.solisreel.tv`，适配电视大屏左侧栏、遥控器播控与手机扫码推源。
- **Android 车机版**：[64位 arm64-v8a](../../releases/download/latest/SolisReel-Car-arm64-v8a.apk) / [32位 armeabi-v7a](../../releases/download/latest/SolisReel-Car-armeabi-v7a.apk) — 独立包名 `com.solisreel.car`，强制横屏、大触控热区左侧栏、宽屏多列海报、方向盘媒体键与手机扫码推源，同时兼容 32 位老车机。

## 核心特性

- **Rust 共享核心与极速流媒体引擎**：统一支持 TVBox、多仓配置、MacCMS（JSON/XML）、T4 及 M3U/TXT 直播列表解析与常见加密配置离线解密；内置多源并发搜索、详情 TTL 缓存、本地 HTTP 4 路并发 Range 预读中继（支持蓝光 ISO 主流识别、单包超时检测与精确字节断点续传）、运行日志缓冲及 JSON 一键备份恢复。
- **全栈扩展运行时与多网盘联动**：同时兼容 JAR、JS（CatVod / DrPy / CatPaw）、Python 多类扩展源；Windows 端内置运行时一键部署向导，Android 端通过原生 `DexClassLoader`、Python、JS 与 CatPaw 桥接直接运行；支持夸克、UC（含扫码授权）、阿里、百度、115、123、天翼、迅雷等主流网盘凭证配置与双向同步。
- **Windows 桌面端（4K 高刷影院体验）**：基于 Tauri 2 + 原生 `libmpv`，支持 4K 高刷新率平滑渲染、键盘快捷键操控、全屏自动隐藏透传浮层、内置网页媒体嗅探、外挂字幕/音轨/外部播放器气泡切换、片头片尾跳过与播放防息屏。
- **Android 手机 / TV / 车机（ExoPlayer + libmpv 双内核）**：基于 Kotlin + Jetpack Compose Material 3 构建，内置 **ExoPlayer 轻量硬解** 与 **libmpv（`gpu-next` / `libplacebo`）** 双播放内核，播放页支持一键热切换并保留进度；原生支持杜比视界（Profile 5/7/8 自动色调映射不偏色）、HDR10/HLG、10-bit HEVC、ASS 字幕与 DDP5.1/DTS 音频；支持双击暂停、长按 2.0x 倍速、左右进度与亮度/音量防误触手势、分辨率自适应横竖屏全屏、锁屏防误触、弹幕、200% 音量增益、演职员反查搜索、主题与字号/海报列数自定义、分组式订阅管理及多节点防卡顿应用内更新。

## 仓库目录结构

| 目录路径 | 职责说明 |
| --- | --- |
| `crates/solis-core` | Rust 共享核心库，负责配置管理、多源并发搜索、直播列表解析（M3U/M3U8/TXT）、本地 HTTP 缓冲中继、运行日志缓冲与 JSON 配置备份/恢复。 |
| `crates/solis-android-jni` | Android 原生 JNI 桥接层，将 `solis-core` 核心能力暴露给 Kotlin 层调用。 |
| `apps/desktop` | Windows 桌面端应用，基于 Tauri 2 与原生 `libmpv` 实现 4K 高刷视频渲染及桌面端交互界面。 |
| `apps/android` | Android 手机 / TV / 车机多风味应用，基于 Kotlin + Jetpack Compose + Material 3 构建，内置 ExoPlayer 与 libmpv 双内核。 |
| `runtimes` | 插件运行时与桥接环境相关组件，支撑桌面端与移动端的扩展脚本执行。 |
| `.github/workflows` | GitHub Actions 手动测试包与标签发版工作流配置。 |

## 本地编译与 CI 构建说明

### Windows 桌面端

```powershell
cargo build --release -p solis-reel
```

### Android 移动端

使用 `cargo-ndk` 编译 Rust 原生动态库，并通过 Gradle 构建 Debug APK：

```bash
cargo ndk -t arm64-v8a -o apps/android/app/src/main/jniLibs build --release -p solis-android-jni
gradle -p apps/android assembleMobileDebug
```

### GitHub Actions 构建与发版模式

仓库 `.github/workflows` 包含 4 条独立构建工作流（`build-windows.yml`、`build-android.yml`、`build-tv.yml`、`build-car.yml`），统一采用**手动测试包 + 聚合发版**模式：

- **日常测试构建**：在 Actions 页面手动触发 `Run workflow`，保持 `publish_release = false`（默认），仅输出 Actions Artifacts 测试包，不发布 Release 也不推送更新。
- **正式统一推送更新**：在手动触发时勾选 `publish_release = true`（可填写 `release_notes`），或推送 `v*` 标签自动同步更新 `latest` Release 与应用内更新清单。

## 免责声明

本项目仅为本地跨平台媒体播放与接口管理工具，不内置或提供任何第三方媒体资源内容。
