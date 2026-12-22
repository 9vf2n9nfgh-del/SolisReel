import SwiftUI

struct HomeView: View {
    @EnvironmentObject private var core: SolisCoreService

    var body: some View {
        NavigationStack {
            Group {
                if core.sources.isEmpty {
                    ContentUnavailableView(
                        "还没有订阅源",
                        systemImage: "server.rack",
                        description: Text("请到「源」页面添加或导入订阅")
                    )
                } else {
                    List {
                        Section("已启用的源") {
                            ForEach(core.sources.filter(\.enabled)) { source in
                                NavigationLink(value: source) {
                                    VStack(alignment: .leading, spacing: 4) {
                                        Text(source.name)
                                            .font(.headline)
                                        Text(source.sourceType)
                                            .font(.caption)
                                            .foregroundStyle(.secondary)
                                    }
                                }
                            }
                        }
                    }
                    .navigationDestination(for: SourceSite.self) { source in
                        Text("源首页：\(source.name)\n（home feed 接口待完善）")
                            .padding()
                    }
                }
            }
            .navigationTitle("首页")
            .toolbar {
                ToolbarItem(placement: .topBarTrailing) {
                    Button {
                        Task { try? await core.refreshSources() }
                    } label: {
                        Image(systemName: "arrow.clockwise")
                    }
                }
            }
        }
    }
}
