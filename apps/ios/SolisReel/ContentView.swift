import SwiftUI

struct ContentView: View {
    @EnvironmentObject private var core: SolisCoreService

    var body: some View {
        TabView {
            HomeView()
                .tabItem {
                    Label("首页", systemImage: "house.fill")
                }

            SearchView()
                .tabItem {
                    Label("搜索", systemImage: "magnifyingglass")
                }

            SourceManageView()
                .tabItem {
                    Label("源", systemImage: "server.rack")
                }

            HistoryView()
                .tabItem {
                    Label("历史", systemImage: "clock.fill")
                }

            SettingsView()
                .tabItem {
                    Label("设置", systemImage: "gearshape.fill")
                }
        }
        .overlay {
            if !core.isReady {
                ProgressView("正在初始化核心…")
                    .padding()
                    .background(.ultraThinMaterial, in: RoundedRectangle(cornerRadius: 12))
            }
        }
    }
}

#Preview {
    ContentView()
        .environmentObject(SolisCoreService.shared)
}
