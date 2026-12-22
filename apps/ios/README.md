# SolisReel iOS

基于 `solis-core` + UniFFI 的 iOS 影视播放器（已去掉音乐板块）。

## 当前状态

- ✅ Rust FFI 桥接层（`crates/solis-ios-ffi`）
- ✅ SwiftUI 工程骨架与核心页面
- ✅ 源管理 / 搜索 / 详情 / 播放器 / 历史收藏 / 设置 页面结构
- 🚧 真实多源搜索与详情解析（HTTP 源后续补全）
- ❌ 尚未产出签名 IPA（需 macOS + Xcode + 证书）

## 目录结构

```
apps/ios/
├── README.md
├── SolisReel/
│   ├── SolisReelApp.swift          # App 入口
│   ├── ContentView.swift           # 根 TabView
│   ├── Core/
│   │   ├── SolisCoreService.swift  # FFI 封装
│   │   └── Models.swift            # 对应 Rust 模型的 Swift 结构
│   ├── Features/
│   │   ├── Home/
│   │   ├── Search/
│   │   ├── Detail/
│   │   ├── Player/
│   │   ├── Source/
│   │   ├── History/
│   │   └── Settings/
│   └── Resources/
└── Scripts/
    └── build-ios.sh
```

## 构建 FFI 静态库（在 macOS 上执行）

```bash
# 从仓库根目录
./apps/ios/Scripts/build-ios.sh
```

会生成：
- `target/ios/libsolis_ios.a`（或 xcframework）

## 在 Xcode 中打开

1. 用 Xcode 新建 iOS App 工程（或使用本目录下的源文件手动创建）
2. 把 `SolisReel/` 下的 Swift 文件加入工程
3. 链接编译好的 `libsolis_ios.a` / xcframework
4. 生成 UniFFI 的 Swift 绑定文件并加入工程
5. 真机运行需要开发者证书

## 重要限制

- 第一阶段优先支持 **纯 HTTP 源**（MacCMS / T4）
- Spider（JAR / JS / Python）在 iOS 上支持有限
- 正式上架 App Store 风险较高，建议优先 TestFlight / 企业签 / 侧载
