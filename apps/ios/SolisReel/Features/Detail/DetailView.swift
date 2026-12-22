import SwiftUI

struct DetailView: View {
    @EnvironmentObject private var core: SolisCoreService
    let sourceId: String
    let vodId: String
    let title: String

    @State private var detail: VodDetail?
    @State private var isLoading = true
    @State private var errorMessage: String?
    @State private var selectedRouteIndex = 0

    var body: some View {
        Group {
            if isLoading {
                ProgressView("加载详情…")
            } else if let errorMessage {
                ContentUnavailableView("加载失败", systemImage: "exclamationmark.triangle", description: Text(errorMessage))
            } else if let detail {
                ScrollView {
                    VStack(alignment: .leading, spacing: 16) {
                        HStack(alignment: .top, spacing: 16) {
                            AsyncImage(url: URL(string: detail.vodPic)) { phase in
                                switch phase {
                                case .success(let image):
                                    image.resizable().scaledToFill()
                                default:
                                    Color.gray.opacity(0.2)
                                }
                            }
                            .frame(width: 120, height: 170)
                            .clipShape(RoundedRectangle(cornerRadius: 8))

                            VStack(alignment: .leading, spacing: 8) {
                                Text(detail.vodName)
                                    .font(.title2.bold())
                                Text(detail.sourceName)
                                    .font(.subheadline)
                                    .foregroundStyle(.secondary)
                                if !detail.vodYear.isEmpty {
                                    Text(detail.vodYear)
                                        .font(.caption)
                                }
                                if !detail.vodRemarks.isEmpty {
                                    Text(detail.vodRemarks)
                                        .font(.caption)
                                        .foregroundStyle(.secondary)
                                }
                            }
                        }

                        if !detail.vodContent.isEmpty {
                            Text(detail.vodContent)
                                .font(.body)
                        }

                        if !detail.routes.isEmpty {
                            Picker("线路", selection: $selectedRouteIndex) {
                                ForEach(Array(detail.routes.enumerated()), id: \.offset) { idx, route in
                                    Text(route.name).tag(idx)
                                }
                            }
                            .pickerStyle(.segmented)

                            let route = detail.routes[selectedRouteIndex]
                            LazyVGrid(columns: [GridItem(.adaptive(minimum: 72), spacing: 8)], spacing: 8) {
                                ForEach(Array(route.episodes.enumerated()), id: \.offset) { _, ep in
                                    NavigationLink {
                                        PlayerView(
                                            title: "\(detail.vodName) - \(ep.name)",
                                            sourceId: detail.sourceId,
                                            vodId: detail.vodId,
                                            routeName: route.name,
                                            episodeUrl: ep.url
                                        )
                                    } label: {
                                        Text(ep.name)
                                            .font(.caption)
                                            .lineLimit(1)
                                            .frame(maxWidth: .infinity)
                                            .padding(.vertical, 8)
                                            .background(Color.secondary.opacity(0.15))
                                            .clipShape(RoundedRectangle(cornerRadius: 6))
                                    }
                                    .buttonStyle(.plain)
                                }
                            }
                        } else {
                            Text("暂无播放线路（详情接口仍在完善中）")
                                .foregroundStyle(.secondary)
                        }
                    }
                    .padding()
                }
            }
        }
        .navigationTitle(title)
        .navigationBarTitleDisplayMode(.inline)
        .task {
            await load()
        }
    }

    private func load() async {
        isLoading = true
        defer { isLoading = false }
        do {
            detail = try await core.detail(sourceId: sourceId, vodId: vodId)
            errorMessage = nil
        } catch {
            errorMessage = error.localizedDescription
        }
    }
}
