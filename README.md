# SolisReel（曜影）

基于 **Rust 共享核心（`solis-core`）** 打造的跨平台个人影音、音乐与多源媒体播放器。一套底层引擎同时驱动 **Windows 桌面端** 与 **Android 手机 / TV / 车机** 四大终端，兼顾 4K 杜比视界影院画质、全栈多源解析、独立音乐专区与无缝跨端同步体验。

> **iOS 移植进行中**：已新增 `crates/solis-ios-ffi`（UniFFI 桥接）与 `apps/ios`（SwiftUI 工程骨架）。当前为开发骨架，不含音乐板块，详见下方「iOS 移植」章节。

## 交流与反馈

- **Telegram 交流反馈群**：[点击加入 SolisReel 交流群](https://t.me/+Q-VmBQPgyOo1YWI1)（问题反馈、版本动态与使用交流）

## 下载安装

前往 **[GitHub Releases（最新版）](../../releases/tag/latest)** 下载对应平台安装包（阶段性聚合修复后统一发布，减少频繁弹窗打扰）：

| 平台版本 | 安装包下载 | 适用场景与说明 |
| --- | --- | --- |
| **Windows 全内置开箱版（推荐）** | [SolisReel-Windows-x64-Full.zip](../../releases/download/latest/SolisReel-Windows-x64-Full.zip) | 已内置 JRE 17、Node.js、Python、dex2jar、Unidbg、VC++、Vulkan 与 WebView2 引导程序，兼容老版/精简 Win10，解压即用。 |
| **Windows 精简便携版** | [SolisReel-Windows-x64-Portable.zip](../../releases/download/latest/SolisReel-Windows-x64-Portable.zip) | 体积更小（含 VC++、Vulkan 与 WebView2 启动检测引导），适合本机已有环境或按需下载组件的用户。 |
| **Android 手机版** | [64位 arm64-v8a](../../releases/download/latest/SolisReel-Android-arm64-v8a.apk) / [32位 armeabi-v7a](../../releases/download/latest/SolisReel-Android-armeabi-v7a.apk) | 支持 Android 7.0+（双内核完整体验推荐 Android 8.0+），自动匹配架构检查更新。 |
| **Android TV 电视版** | [64位 arm64-v8a](../../releases/download/latest/SolisReel-TV-arm64-v8a.apk) / [32位 armeabi-v7a](../../releases/download/latest/SolisReel-TV-armeabi-v7a.apk) | 独立包名 `com.solisreel.tv`，适配电视大屏左侧栏、遥控器焦点播控与手机扫码推源。 |
| **Android 车机版** | [64位 arm64-v8a](../../releases/download/latest/SolisReel-Car-arm64-v8a.apk) / [32位 armeabi-v7a](../../releases/download/latest/SolisReel-Car-armeabi-v7a.apk) | 独立包名 `com.solisreel.car`，强制横屏大触控热区、主题同步左侧栏、方向盘媒体键与扫码推源，兼容 32 位老车机。 |
| **iOS（开发中）** | 暂无正式包 | 见下方「iOS 移植」；需自行用 Xcode 编译，优先企业签 / TestFlight / 侧载。 |

---

## 特色功能详解

### 1. 独立「曜影音乐」跨端音乐中心

- **影音源彻底隔离**：音乐源拥有独立分组与导入入口，绝不混入影视首页、选源器或影视搜索结果。
- **洛雪（LX Music）与多源兼容**：支持通过在线链接或本地 `.js` 文件直接导入洛雪自定义音源（内置 GitHub 多镜像加速与回退），同时原生支持汽水音乐（`qs` / `qsvip`）等音源协议。
- **四端一致的完整体验**：手机、TV、车机、Windows 桌面端均提供 **发现 / 搜歌 / 我的收藏 / 音源管理** 完整视图；左侧榜单与右侧歌曲列表分离浏览、热门歌手/榜单支持触底自动分页加载；支持无损音质（FLAC / 320k / 128k）切换、全局悬浮迷你播放条与沉浸式歌词封面页；横屏与宽窄屏自动切换紧凑布局并支持全区流畅滚动。

### 2. 双内核专业播控与杜比视界 / HDR 影院画质

- **Android ExoPlayer + libmpv 双内核热切换**：内置 **ExoPlayer 轻量硬解** 与 **libmpv（`gpu-next` / `libplacebo`）** 双引擎，支持「智能切换 / EXO / MPV」策略与「硬解 / 硬解映射 / 软解」三档解码，播放页一键切换内核并自动保留当前进度。
- **杜比视界与 HDR 自动色调映射**：在无杜比视界硬件授权的安卓设备上也能流畅播放 Profile 5 / 7 / 8 杜比视界片源（自动色调映射不偏绿），完整支持 HDR10 / HLG、10-bit HEVC、ASS 特效中文字幕与 DDP5.1 / DTS 多声道音轨。
- **Windows 4K 高刷影院体验**：基于 Tauri 2 + 原生 `libmpv`，支持 4K 高刷新率平滑输出、全屏透明控制栏自动隐藏、全键盘快捷键（空格暂停、回车全屏、`Esc` 退出/返回）、内置网页媒体嗅探、外挂字幕/音轨/外部播放器气泡菜单、片头片尾跳过与播放防息屏。
- **细节拉满的观影交互**：支持弹幕（兼容 `danmu_api` / 弹弹play v2 协议，自定义接口地址与 30fps 渲染）、200% 音量增益、双击暂停 / 长按 2.0x 倍速 / 防误触滑动手势、分辨率自适应横竖屏全屏、锁屏防误触、无痕播放与演职员反查搜索。

### 3. Rust 共享核心与极速网盘流媒体中继

- **全栈多源解析与离线解密**：统一支持 TVBox 单仓/多仓、MacCMS（JSON / XML）、T4、JAR、JS（CatVod / DrPy / CatPaw）、Python、海阔（`.hiker`）及 M3U / TXT 直播源；内置多种常见加密配置离线解密（`**Base64`、纯 Base64、图片尾隐写、`$#key#$` AES-128-CBC）。
- **4 路并发 Range 预读中继**：针对网盘大文件直链自动启用本地 HTTP 4 路并发 Range 预读与 48MB LRU 缓存，支持蓝光原盘 ISO 主流识别、单包超时重连与精确字节断点续传，显著提升 4K 高码率片源起播与拖动速度；常规直链零开销直通播放。
- **高并发流式聚合搜索**：多源 12 并发流式搜索、详情 10 分钟 TTL 内存缓存与聚合结果侧栏筛选，找片切源更快更稳。
- **八大主流网盘深度联动**：支持夸克、UC（含扫码授权）、阿里、百度、115、123、天翼、迅雷等主流网盘凭证配置、内置 WebView 登录与跨组件双向同步。

### 4. 全量 JSON 备份与跨端无缝同步（在线源 + 本地脚本全生效）

- **一键全量导出/恢复**：完整备份订阅源、音乐源、直播源、解析接口、观看历史、收藏记录、网盘 Cookie 与界面外观设置。
- **本地源脚本自动内嵌跨端还原**：导出备份时自动将本机导入的 `.js` 洛雪音源、`.hiker`、`.py` 等本地源脚本内嵌至备份文件；导入到手机、TV、车机或 Windows 任意一端时自动解包到应用持久目录并重写路径，**在线源与本地源文件跨端恢复全部开箱即用**。
- **局域网扫码推源**：TV 端与车机端内置局域网推送服务，手机扫码即可快速推送订阅链接、音乐源或完整备份 JSON，告别大屏输入烦恼。

### 5. 四端专属形态与高度可定制外观

- **7 套精致 Material 3 主题**：内置晨雾琉璃、晴空薄荷、暖阳米白、樱云浅紫、极简纯白、曜石金辉、深海极光，支持字号缩放、海报列数自定义、分组折叠式订阅管理与线路自定义排序。
- **车机 / TV 专属精简交互**：车机版侧边栏实时跟随主题配色、移除冗余设置项并强化横屏大触控热区；TV 版针对遥控器方向键全面优化焦点路径。

---

## 仓库目录结构

| 目录路径 | 职责说明 |
| --- | --- |
| `crates/solis-core` | Rust 共享核心库，负责多源与直播解析、离线解密、多源并发搜索、4 路本地 HTTP 缓冲中继、运行日志缓冲及跨端备份（含本地脚本内嵌还原）。 |
| `crates/solis-android-jni` | Android 原生 JNI 桥接层，将 `solis-core` 核心能力暴露给 Kotlin 层调用。 |
| `crates/solis-ios-ffi` | **新增** iOS UniFFI 桥接层，将 `solis-core` 暴露给 Swift。 |
| `apps/desktop` | Windows 桌面端应用，基于 Tauri 2 与原生 `libmpv` 实现 4K 高刷渲染、音乐中心及桌面端交互界面。 |
| `apps/android` | Android 手机 / TV / 车机多风味应用，基于 Kotlin + Jetpack Compose Material 3 构建，内置 ExoPlayer 与 libmpv 双内核及独立音乐中心。 |
| `apps/ios` | **新增** iOS SwiftUI 工程骨架（已去掉音乐板块）。 |
| `runtimes` | 插件运行时与桥接组件（JVM Bridge、Node JS Bridge、Python Bridge），支撑桌面端与移动端的扩展脚本执行。 |
| `.github/workflows` | GitHub Actions 手动测试包与标签发版工作流配置。 |

## 本地编译与 CI 构建说明

### Windows 桌面端

```powershell
cargo build --release -p solis-reel
```

### Android 移动端

使用 `cargo-ndk` 编译 Rust 原生动态库，并通过 Gradle 构建 Debug APK（支持 `Mobile` / `Tv` / `Car` 风味）：

```bash
cargo ndk -t arm64-v8a -o apps/android/app/src/main/jniLibs build --release -p solis-android-jni
gradle -p apps/android assembleMobileDebug
```

### iOS（开发骨架）

```bash
# 在 macOS 上构建 FFI 静态库 / XCFramework
./apps/ios/Scripts/build-ios.sh

# 详细说明见
# - apps/ios/README.md
# - crates/solis-ios-ffi/README.md
```

### GitHub Actions 构建与发版模式

仓库 `.github/workflows` 包含 4 条独立构建工作流（`build-windows.yml`、`build-android.yml`、`build-tv.yml`、`build-car.yml`），统一采用**手动测试包 + 聚合发版**模式：

- **日常测试构建**：在 Actions 页面手动触发 `Run workflow`，保持 `publish_release = false`（默认），仅输出 Actions Artifacts 测试包，不发布 Release 也不推送更新。
- **正式统一推送更新**：在手动触发时勾选 `publish_release = true`（可填写 `release_notes`），或推送 `v*` 标签自动同步更新 `latest` Release 与应用内更新清单。

---

## iOS 移植（当前进度）

| 模块 | 状态 |
|------|------|
| `solis-ios-ffi`（UniFFI） | ✅ 已落地，源管理 / 历史 / 收藏 / 设置 / 备份可用 |
| SwiftUI 工程骨架 | ✅ 首页 / 搜索 / 详情 / 播放器 / 源管理 / 历史 / 设置 |
| 真实多源搜索 & 详情 | 🚧 占位，优先补 HTTP 源 |
| 音乐中心 | ❌ 本移植版本明确去掉 |
| 正式签名 IPA | ❌ 需在 macOS + Xcode + 证书环境下完成 |

**使用方式简述：**

1. `git pull` 拉取最新代码
2. 在 macOS 执行 `./apps/ios/Scripts/build-ios.sh`
3. 用 UniFFI 生成 Swift 绑定
4. 在 Xcode 中创建工程，引入 `apps/ios/SolisReel` 源码与 XCFramework
5. 将 `SolisCoreService` 中的 stub 调用替换为真实 UniFFI 函数后编译运行

更细的步骤见 [`apps/ios/README.md`](apps/ios/README.md) 与 [`crates/solis-ios-ffi/README.md`](crates/solis-ios-ffi/README.md)。

## 免责声明

本项目仅为本地跨平台媒体播放与接口管理工具，不内置或提供任何第三方媒体资源内容。
