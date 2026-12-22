import SwiftUI

struct SettingsView: View {
    @EnvironmentObject private var core: SolisCoreService
    @State private var localSettings = AppSettings.default

    var body: some View {
        NavigationStack {
            Form {
                Section("外观") {
                    Picker("主题", selection: $localSettings.theme) {
                        Text("深色").tag("dark")
                        Text("浅色").tag("light")
                    }
                }

                Section("播放") {
                    HStack {
                        Text("默认音量")
                        Slider(value: $localSettings.defaultVolume, in: 0...200, step: 5)
                        Text("\(Int(localSettings.defaultVolume))")
                            .frame(width: 36)
                    }
                    HStack {
                        Text("默认倍速")
                        Slider(value: $localSettings.defaultSpeed, in: 0.5...2.0, step: 0.25)
                        Text(String(format: "%.2f", localSettings.defaultSpeed))
                            .frame(width: 40)
                    }
                    Toggle("自动播放下一集", isOn: $localSettings.autoNext)
                    Toggle("自动续播", isOn: $localSettings.autoResume)
                }

                Section("搜索") {
                    Stepper("超时 \(localSettings.searchTimeoutSecs) 秒", value: $localSettings.searchTimeoutSecs, in: 3...30)
                }

                Section("关于") {
                    LabeledContent("核心状态", value: core.isReady ? "已就绪" : "未初始化")
                    if let err = core.lastError {
                        Text(err)
                            .font(.footnote)
                            .foregroundStyle(.red)
                    }
                    Text("当前为 iOS 移植骨架版本，音乐板块已移除。真实 FFI 连接后即可使用完整源能力。")
                        .font(.footnote)
                        .foregroundStyle(.secondary)
                }

                Section {
                    Button("保存设置") {
                        Task {
                            try? await core.updateSettings(localSettings)
                        }
                    }
                }
            }
            .navigationTitle("设置")
            .onAppear {
                localSettings = core.settings
            }
        }
    }
}
