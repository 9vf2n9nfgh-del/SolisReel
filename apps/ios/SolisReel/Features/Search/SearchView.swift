import SwiftUI

struct SearchView: View {
    @EnvironmentObject private var core: SolisCoreService
    @State private var keyword = ""
    @State private var results: [VodItem] = []
    @State private var isSearching = false
    @State private var errorMessage: String?

    var body: some View {
        NavigationStack {
            List {
                if let errorMessage {
                    Text(errorMessage)
                        .foregroundStyle(.red)
                }

                ForEach(results) { item in
                    NavigationLink {
                        DetailView(sourceId: item.sourceId, vodId: item.vodId, title: item.vodName)
                    } label: {
                        HStack(spacing: 12) {
                            AsyncImage(url: URL(string: item.vodPic)) { phase in
                                switch phase {
                                case .success(let image):
                                    image.resizable().scaledToFill()
                                default:
                                    Color.gray.opacity(0.2)
                                }
                            }
                            .frame(width: 56, height: 80)
                            .clipShape(RoundedRectangle(cornerRadius: 6))

                            VStack(alignment: .leading, spacing: 4) {
                                Text(item.vodName)
                                    .font(.headline)
                                    .lineLimit(2)
                                Text(item.sourceName)
                                    .font(.caption)
                                    .foregroundStyle(.secondary)
                                if !item.vodRemarks.isEmpty {
                                    Text(item.vodRemarks)
                                        .font(.caption2)
                                        .foregroundStyle(.secondary)
                                }
                            }
                        }
                    }
                }
            }
            .navigationTitle("搜索")
            .searchable(text: $keyword, prompt: "输入影片名称")
            .onSubmit(of: .search) {
                Task { await runSearch() }
            }
            .overlay {
                if isSearching {
                    ProgressView()
                } else if results.isEmpty && !keyword.isEmpty && errorMessage == nil {
                    ContentUnavailableView.search(text: keyword)
                }
            }
        }
    }

    private func runSearch() async {
        let q = keyword.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !q.isEmpty else { return }
        isSearching = true
        errorMessage = nil
        defer { isSearching = false }
        do {
            let response = try await core.search(keyword: q)
            results = response.items
            if response.items.isEmpty && !response.sources.isEmpty {
                errorMessage = "已搜索 \(response.sources.count) 个源，暂无结果（或源暂不支持）"
            }
        } catch {
            errorMessage = error.localizedDescription
            results = []
        }
    }
}
