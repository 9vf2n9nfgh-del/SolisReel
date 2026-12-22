import SwiftUI

struct HistoryView: View {
    @EnvironmentObject private var core: SolisCoreService
    @State private var segment = 0

    var body: some View {
        NavigationStack {
            VStack {
                Picker("", selection: $segment) {
                    Text("历史").tag(0)
                    Text("收藏").tag(1)
                }
                .pickerStyle(.segmented)
                .padding(.horizontal)

                if segment == 0 {
                    historyList
                } else {
                    favoriteList
                }
            }
            .navigationTitle(segment == 0 ? "观看历史" : "我的收藏")
            .task {
                try? await core.refreshHistory()
                try? await core.refreshFavorites()
            }
        }
    }

    private var historyList: some View {
        Group {
            if core.history.isEmpty {
                ContentUnavailableView("暂无历史", systemImage: "clock")
            } else {
                List(core.history) { item in
                    NavigationLink {
                        DetailView(sourceId: item.sourceId, vodId: item.vodId, title: item.vodName)
                    } label: {
                        VStack(alignment: .leading, spacing: 4) {
                            Text(item.vodName).font(.headline)
                            Text("\(item.sourceName) · \(item.episodeName)")
                                .font(.caption)
                                .foregroundStyle(.secondary)
                        }
                    }
                }
            }
        }
    }

    private var favoriteList: some View {
        Group {
            if core.favorites.isEmpty {
                ContentUnavailableView("暂无收藏", systemImage: "star")
            } else {
                List(core.favorites) { item in
                    NavigationLink {
                        DetailView(sourceId: item.sourceId, vodId: item.vodId, title: item.vodName)
                    } label: {
                        VStack(alignment: .leading, spacing: 4) {
                            Text(item.vodName).font(.headline)
                            Text(item.sourceName)
                                .font(.caption)
                                .foregroundStyle(.secondary)
                        }
                    }
                }
            }
        }
    }
}
