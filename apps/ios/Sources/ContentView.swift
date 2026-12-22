import SwiftUI
import UniformTypeIdentifiers

@main
struct SolisReelApp: App {
    @StateObject private var store = AppStore()

    var body: some Scene {
        WindowGroup {
            MainTabView()
                .environmentObject(store)
                .preferredColorScheme(.dark)
                .task {
                    await store.bootstrap()
                }
        }
    }
}

struct MainTabView: View {
    @EnvironmentObject var store: AppStore

    var body: some View {
        ZStack(alignment: .bottom) {
            TabView(selection: $store.selectedTab) {
                HomeView()
                    .tabItem { Label("首页", systemImage: "film.stack") }
                    .tag(0)

                SearchView()
                    .tabItem { Label("搜索", systemImage: "magnifyingglass") }
                    .tag(1)

                LiveView()
                    .tabItem { Label("直播", systemImage: "tv") }
                    .tag(2)

                MusicHubView()
                    .tabItem { Label("音乐", systemImage: "music.note") }
                    .tag(3)

                SettingsView()
                    .tabItem { Label("设置", systemImage: "gearshape") }
                    .tag(4)
            }
            .tint(store.theme.accent)

            if let toast = store.toastMessage {
                Text(toast)
                    .font(.caption.bold())
                    .foregroundColor(.black)
                    .padding(.horizontal, 16)
                    .padding(.vertical, 10)
                    .background(store.theme.accent, in: Capsule())
                    .shadow(radius: 8)
                    .padding(.bottom, 64)
                    .transition(.move(edge: .bottom).combined(with: .opacity))
            }
        }
        .animation(.easeInOut(duration: 0.2), value: store.toastMessage)
    }
}

// MARK: - Shared Poster Card (Same 0.72 ratio + 16pt radius + bottom scrim as Android Home)

struct VodPosterCard: View {
    @EnvironmentObject var store: AppStore
    let item: VodItem

    var body: some View {
        VStack(alignment: .leading, spacing: 6) {
            ZStack(alignment: .bottomLeading) {
                AsyncImage(url: URL(string: item.vod_pic)) { phase in
                    switch phase {
                    case .success(let image):
                        image.resizable().scaledToFill()
                    default:
                        store.theme.surface
                            .overlay(
                                Image(systemName: "film")
                                    .foregroundColor(.white.opacity(0.25))
                            )
                    }
                }
                .aspectRatio(0.72, contentMode: .fill)
                .clipped()

                LinearGradient(
                    colors: [.clear, .black.opacity(0.82)],
                    startPoint: .top,
                    endPoint: .bottom
                )
                .frame(height: 50)

                if !item.vod_remarks.isEmpty {
                    Text(item.vod_remarks)
                        .font(.system(size: 10, weight: .semibold))
                        .foregroundColor(.white)
                        .lineLimit(1)
                        .padding(.horizontal, 6)
                        .padding(.vertical, 3)
                        .background(Color.black.opacity(0.55), in: RoundedRectangle(cornerRadius: 6))
                        .padding(6)
                }
            }
            .clipShape(RoundedRectangle(cornerRadius: 16))
            .overlay(
                RoundedRectangle(cornerRadius: 16)
                    .stroke(Color.white.opacity(0.12), lineWidth: 0.8)
            )

            Text(item.vod_name)
                .font(.caption.bold())
                .foregroundColor(.white)
                .lineLimit(1)
                .padding(.horizontal, 2)
        }
    }
}

// MARK: - Home Screen

struct HomeView: View {
    @EnvironmentObject var store: AppStore

    @State private var showImportSheet = false
    @State private var showSourcePicker = false
    @State private var importURL = ""
    @State private var importName = ""
    @State private var isImporting = false
    @State private var showPyImporter = false

    private let columns = [
        GridItem(.flexible(), spacing: 10),
        GridItem(.flexible(), spacing: 10),
        GridItem(.flexible(), spacing: 10)
    ]

    var body: some View {
        NavigationStack {
            ZStack {
                store.theme.background.ignoresSafeArea()

                VStack(spacing: 10) {
                    // Header: Source Selector + Import
                    HStack(spacing: 10) {
                        Button {
                            showSourcePicker = true
                        } label: {
                            HStack(spacing: 6) {
                                Image(systemName: "play.rectangle.fill")
                                    .foregroundColor(store.theme.accent)
                                Text(store.activeSource?.name ?? "请选择/导入订阅源")
                                    .font(.subheadline.bold())
                                    .foregroundColor(.white)
                                    .lineLimit(1)
                                Image(systemName: "chevron.down")
                                    .font(.caption2.bold())
                                    .foregroundColor(store.theme.accent)
                            }
                            .padding(.horizontal, 12)
                            .padding(.vertical, 8)
                            .background(store.theme.surface, in: Capsule())
                            .overlay(Capsule().stroke(store.theme.accent.opacity(0.35), lineWidth: 1))
                        }

                        Spacer()

                        Button {
                            showImportSheet = true
                        } label: {
                            Label("订阅", systemImage: "plus")
                                .font(.caption.bold())
                                .foregroundColor(.black)
                                .padding(.horizontal, 12)
                                .padding(.vertical, 8)
                                .background(store.theme.accent, in: Capsule())
                        }
                    }
                    .padding(.horizontal, 14)
                    .padding(.top, 6)

                    // Category Capsules
                    if !store.homeClasses.isEmpty {
                        ScrollView(.horizontal, showsIndicators: false) {
                            HStack(spacing: 8) {
                                categoryPill(id: "", title: "推荐")
                                ForEach(store.homeClasses) { cat in
                                    categoryPill(id: cat.type_id, title: cat.type_name)
                                }
                            }
                            .padding(.horizontal, 14)
                        }
                    }

                    // Poster Grid
                    if store.sources.isEmpty {
                        Spacer()
                        VStack(spacing: 14) {
                            Image(systemName: "sparkles.tv")
                                .font(.system(size: 46))
                                .foregroundColor(store.theme.accent)
                            Text("欢迎使用 曜影 SolisReel iOS")
                                .font(.headline)
                                .foregroundColor(.white)
                            Text("点击右上角「+ 订阅」导入 TVBox / CMS / M3U 订阅链接即可开始观影")
                                .font(.caption)
                                .foregroundColor(.white.opacity(0.68))
                                .multilineTextAlignment(.center)
                                .padding(.horizontal, 32)
                            Button("立即导入订阅") {
                                showImportSheet = true
                            }
                            .buttonStyle(.borderedProminent)
                            .tint(store.theme.accent)
                            .foregroundColor(.black)
                        }
                        Spacer()
                    } else if store.isLoadingHome && store.homeItems.isEmpty {
                        Spacer()
                        ProgressView("正在加载片单...")
                            .tint(store.theme.accent)
                            .foregroundColor(.white.opacity(0.8))
                        Spacer()
                    } else if let err = store.homeError, store.homeItems.isEmpty {
                        Spacer()
                        VStack(spacing: 12) {
                            Text("加载失败：\(err)")
                                .font(.caption)
                                .foregroundColor(.white.opacity(0.8))
                                .multilineTextAlignment(.center)
                                .padding(.horizontal, 24)
                            HStack(spacing: 12) {
                                Button("重试") {
                                    Task { await store.loadHome(resetPage: true) }
                                }
                                .buttonStyle(.borderedProminent)
                                .tint(store.theme.accent)
                                .foregroundColor(.black)

                                Button("切换线路") {
                                    showSourcePicker = true
                                }
                                .buttonStyle(.bordered)
                                .tint(.white)
                            }
                        }
                        Spacer()
                    } else {
                        ScrollView {
                            LazyVGrid(columns: columns, spacing: 12) {
                                ForEach(store.homeItems) { item in
                                    NavigationLink(value: item) {
                                        VodPosterCard(item: item)
                                    }
                                    .buttonStyle(.plain)
                                }
                            }
                            .padding(.horizontal, 14)
                            .padding(.top, 4)

                            if !store.homeItems.isEmpty {
                                Button {
                                    store.homePage += 1
                                    Task { await store.loadHome(resetPage: false) }
                                } label: {
                                    if store.isLoadingHome {
                                        ProgressView().tint(store.theme.accent)
                                    } else {
                                        Text("加载更多")
                                            .font(.caption.bold())
                                            .foregroundColor(store.theme.accent)
                                    }
                                }
                                .frame(maxWidth: .infinity)
                                .padding(.vertical, 14)
                            }
                        }
                        .refreshable {
                            await store.loadHome(resetPage: true)
                        }
                    }
                }
            }
            .navigationBarHidden(true)
            .navigationDestination(for: VodItem.self) { item in
                VodDetailView(item: item)
            }
            .sheet(isPresented: $showImportSheet) {
                NavigationStack {
                    Form {
                        Section("导入订阅链接（支持 TVBox JSON / 苹果 CMS / M3U 直播）") {
                            TextField("分组名称（可选）", text: $importName)
                            TextField("https://...", text: $importURL)
                                .textInputAutocapitalization(.never)
                                .autocorrectionDisabled()
                        }
                        Section("本地 Python 源") {
                            Button {
                                showImportSheet = false
                                showPyImporter = true
                            } label: {
                                Label("从文件中选择 .py", systemImage: "doc.badge.plus")
                            }
                            Text("可导入并登记 Python 源文件；但当前 iOS 版本尚未集成 Python 运行环境，导入成功不代表源已能运行或播放。")
                                .font(.caption)
                                .foregroundColor(.secondary)
                        }
                        Section {
                            Text("iOS 原生支持 CMS/JSON 源、M3U 直播源、网盘直链及 LX 音乐源；Android 专属 .jar/.so 源在 iOS 沙盒中无法原生执行。")
                                .font(.caption)
                                .foregroundColor(.secondary)
                        }
                    }
                    .navigationTitle("导入订阅")
                    .toolbar {
                        ToolbarItem(placement: .cancellationAction) {
                            Button("取消") { showImportSheet = false }
                        }
                        ToolbarItem(placement: .confirmationAction) {
                            Button(isImporting ? "导入中..." : "导入") {
                                Task {
                                    isImporting = true
                                    defer { isImporting = false }
                                    do {
                                        let res = try await store.importSubscription(url: importURL, name: importName)
                                        store.showToast("已导入 \(res.source_count) 个影视源、\(res.live_count) 个直播源")
                                        importURL = ""
                                        importName = ""
                                        showImportSheet = false
                                    } catch {
                                        store.showToast("导入失败：\(error.localizedDescription)")
                                    }
                                }
                            }
                            .disabled(isImporting || importURL.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)
                        }
                    }
                }
            }
            .fileImporter(
                isPresented: $showPyImporter,
                allowedContentTypes: [UTType(filenameExtension: "py") ?? .plainText],
                allowsMultipleSelection: false
            ) { result in
                switch result {
                case .success(let urls):
                    guard let pickedURL = urls.first else { return }
                    Task {
                        let accessed = pickedURL.startAccessingSecurityScopedResource()
                        defer { if accessed { pickedURL.stopAccessingSecurityScopedResource() } }
                        do {
                            let fileName = pickedURL.lastPathComponent
                            guard fileName.lowercased().hasSuffix(".py") else {
                                store.showToast("请选择 .py 文件")
                                return
                            }
                            let destination = FileManager.default.temporaryDirectory
                                .appendingPathComponent("SolisReel-\(UUID().uuidString)-\(fileName)")
                            try FileManager.default.copyItem(at: pickedURL, to: destination)
                            let imported = try await store.importSubscription(
                                url: destination.path,
                                name: importName.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ? nil : importName
                            )
                            store.showToast("已登记 \(imported.spider_py_count) 个 Python 源；当前版本尚不能执行 PY 插件。")
                            importName = ""
                            showImportSheet = false
                        } catch {
                            store.showToast("PY 文件导入失败：\(error.localizedDescription)")
                        }
                    }
                case .failure(let error):
                    store.showToast("文件选择失败：\(error.localizedDescription)")
                }
            }
            .sheet(isPresented: $showSourcePicker) {
                NavigationStack {
                    List {
                        let grouped = Dictionary(grouping: store.sources.filter { $0.enabled }, by: { $0.isDirectHttp ? "可用直连源" : "暂不支持的 Spider 源" })
                        if store.directHttpSources.isEmpty {
                            Section("当前订阅状态") {
                                Label("已导入 \\(store.sources.filter { $0.enabled }.count) 个源，但没有 iOS 可直接运行的 HTTP 源", systemImage: "exclamationmark.triangle.fill")
                                    .foregroundColor(.orange)
                                Text("这个订阅中的 Guard / JAR 源需要 JVM Bridge。当前 iOS 版本尚未集成该运行环境，因此不能通过重试或重新导入解决。原订阅仍然保留。")
                                    .font(.caption)
                                    .foregroundColor(.secondary)
                            }
                        }
                        ForEach(grouped.keys.sorted(), id: \.self) { group in
                            Section(group) {
                                ForEach(grouped[group] ?? []) { src in
                                    Button {
                                        guard src.isDirectHttp else {
                                            store.showToast("该源需要 \\(src.source_type ?? "Spider") 运行环境，当前 iOS 版本暂不支持")
                                            return
                                        }
                                        store.activeSourceId = src.id
                                        showSourcePicker = false
                                        Task { await store.loadHome(resetPage: true) }
                                    } label: {
                                        HStack {
                                            VStack(alignment: .leading, spacing: 2) {
                                                Text(src.name)
                                                    .foregroundColor(.white)
                                                Text(src.isDirectHttp ? "CMS / HTTP（可在 iOS 运行）" : "\\(src.source_type ?? "Spider") · 当前版本不支持")
                                                    .font(.caption2)
                                                    .foregroundColor(src.isDirectHttp ? store.theme.accent : .secondary)
                                            }
                                            Spacer()
                                            if !src.isDirectHttp {
                                                Image(systemName: "lock.fill")
                                                    .font(.caption)
                                                    .foregroundColor(.secondary)
                                            } else if store.activeSource?.id == src.id {
                                                Image(systemName: "checkmark.circle.fill")
                                                    .foregroundColor(store.theme.accent)
                                            }
                                        }
                                    }
                                    .disabled(!src.isDirectHttp)
                                }
                            }
                        }
                    }
                    .navigationTitle("选择影视线路")
                    .navigationBarTitleDisplayMode(.inline)
                }
                .presentationDetents([.medium, .large])
            }
        }
    }

    private func categoryPill(id: String, title: String) -> some View {
        let selected = store.selectedCategoryId == id
        return Button {
            store.selectedCategoryId = id
            store.homePage = 1
            Task { await store.loadHome(resetPage: false) }
        } label: {
            Text(title)
                .font(.caption.bold())
                .foregroundColor(selected ? .black : .white)
                .padding(.horizontal, 14)
                .padding(.vertical, 7)
                .background(selected ? store.theme.accent : store.theme.surface, in: Capsule())
        }
    }
}

// MARK: - Detail Screen

struct VodDetailView: View {
    @EnvironmentObject var store: AppStore
    let item: VodItem

    @State private var detail: VodDetail?
    @State private var isLoading = true
    @State private var errorMessage: String?
    @State private var selectedRouteIndex = 0
    @State private var activeSession: PlaySession?

    private var isFavorited: Bool {
        let key = "\(item.source_id)_\(item.vod_id)"
        return store.favorites.contains { $0.key == key }
    }

    var body: some View {
        ZStack {
            store.theme.background.ignoresSafeArea()

            ScrollView {
                VStack(alignment: .leading, spacing: 16) {
                    // Hero Info
                    HStack(alignment: .top, spacing: 14) {
                        AsyncImage(url: URL(string: detail?.vod_pic ?? item.vod_pic)) { phase in
                            if let img = phase.image {
                                img.resizable().scaledToFill()
                            } else {
                                store.theme.surface
                            }
                        }
                        .frame(width: 112, height: 156)
                        .clipShape(RoundedRectangle(cornerRadius: 14))

                        VStack(alignment: .leading, spacing: 6) {
                            Text(detail?.vod_name ?? item.vod_name)
                                .font(.headline)
                                .foregroundColor(.white)
                            Text("来源：\(detail?.source_name ?? item.source_name)")
                                .font(.caption)
                                .foregroundColor(store.theme.accent)
                            if let d = detail {
                                let meta = [d.vod_year, d.vod_area, d.vod_remarks].filter { !$0.isEmpty }.joined(separator: " · ")
                                if !meta.isEmpty {
                                    Text(meta)
                                        .font(.caption)
                                        .foregroundColor(.white.opacity(0.7))
                                }
                            }
                            Spacer()
                            HStack(spacing: 10) {
                                if let d = detail, !d.routes.isEmpty {
                                    Button {
                                        startPlaying(routeIdx: selectedRouteIndex, epIdx: 0)
                                    } label: {
                                        Label("立即播放", systemImage: "play.fill")
                                            .font(.caption.bold())
                                            .foregroundColor(.black)
                                            .padding(.horizontal, 14)
                                            .padding(.vertical, 8)
                                            .background(store.theme.accent, in: Capsule())
                                    }
                                } else if !isLoading {
                                    Button {
                                        store.jumpToSearch(keyword: item.vod_name)
                                    } label: {
                                        Label("全源搜索其他线路", systemImage: "magnifyingglass")
                                            .font(.caption.bold())
                                            .foregroundColor(.black)
                                            .padding(.horizontal, 12)
                                            .padding(.vertical, 8)
                                            .background(store.theme.accent, in: Capsule())
                                    }
                                }

                                Button {
                                    toggleFavorite()
                                } label: {
                                    Image(systemName: isFavorited ? "heart.fill" : "heart")
                                        .foregroundColor(isFavorited ? .pink : .white)
                                        .padding(8)
                                        .background(store.theme.surface, in: Circle())
                                }
                            }
                        }
                    }
                    .padding(.horizontal, 16)

                    if isLoading {
                        HStack {
                            Spacer()
                            ProgressView("正在解析线路与选集...")
                                .tint(store.theme.accent)
                                .foregroundColor(.white.opacity(0.8))
                            Spacer()
                        }
                        .padding(.vertical, 24)
                    } else if let d = detail {
                        if !d.vod_content.isEmpty {
                            Text(d.vod_content.replacingOccurrences(of: "<[^>]+>", with: "", options: .regularExpression))
                                .font(.caption)
                                .foregroundColor(.white.opacity(0.78))
                                .padding(.horizontal, 16)
                        }

                        if d.routes.isEmpty {
                            VStack(alignment: .leading, spacing: 8) {
                                Text("暂无可用播放线路")
                                    .font(.subheadline.bold())
                                    .foregroundColor(.white)
                                Text("当前线路未返回可播放选集，可点击上方「全源搜索其他线路」切换其他可用片源。")
                                    .font(.caption)
                                    .foregroundColor(.white.opacity(0.7))
                            }
                            .padding(14)
                            .frame(maxWidth: .infinity, alignment: .leading)
                            .background(store.theme.surface, in: RoundedRectangle(cornerRadius: 14))
                            .padding(.horizontal, 16)
                        } else {
                            // Route Capsules
                            ScrollView(.horizontal, showsIndicators: false) {
                                HStack(spacing: 8) {
                                    ForEach(Array(d.routes.enumerated()), id: \.offset) { idx, route in
                                        Button {
                                            selectedRouteIndex = idx
                                        } label: {
                                            Text("\(route.name) (\(route.episodes.count))")
                                                .font(.caption.bold())
                                                .foregroundColor(selectedRouteIndex == idx ? .black : .white)
                                                .padding(.horizontal, 14)
                                                .padding(.vertical, 8)
                                                .background(
                                                    selectedRouteIndex == idx ? store.theme.accent : store.theme.surface,
                                                    in: Capsule()
                                                )
                                        }
                                    }
                                }
                                .padding(.horizontal, 16)
                            }

                            // Episode Grid
                            let eps = d.routes[min(selectedRouteIndex, d.routes.count - 1)].episodes
                            LazyVGrid(columns: [GridItem(.adaptive(minimum: 84), spacing: 10)], spacing: 10) {
                                ForEach(Array(eps.enumerated()), id: \.offset) { idx, ep in
                                    Button {
                                        startPlaying(routeIdx: selectedRouteIndex, epIdx: idx)
                                    } label: {
                                        Text(ep.name)
                                            .font(.caption.bold())
                                            .foregroundColor(.white)
                                            .lineLimit(1)
                                            .frame(maxWidth: .infinity)
                                            .padding(.vertical, 10)
                                            .padding(.horizontal, 8)
                                            .background(store.theme.surface, in: RoundedRectangle(cornerRadius: 10))
                                    }
                                }
                            }
                            .padding(.horizontal, 16)
                        }
                    } else if let err = errorMessage {
                        Text("详情解析失败：\(err)")
                            .font(.caption)
                            .foregroundColor(.red.opacity(0.9))
                            .padding(.horizontal, 16)
                    }
                }
                .padding(.vertical, 12)
            }
        }
        .navigationTitle(item.vod_name)
        .navigationBarTitleDisplayMode(.inline)
        .task {
            await loadDetail()
        }
        .fullScreenCover(item: $activeSession) { session in
            VideoPlayerView(session: session)
                .environmentObject(store)
        }
    }

    private func loadDetail() async {
        isLoading = true
        errorMessage = nil
        defer { isLoading = false }
        do {
            detail = try await SolisBridge.shared.call(
                VodDetail.self,
                method: "cms_detail",
                payload: [
                    "source_id": item.source_id,
                    "vod_id": item.vod_id
                ]
            )
            selectedRouteIndex = 0
        } catch {
            errorMessage = error.localizedDescription
        }
    }

    private func startPlaying(routeIdx: Int, epIdx: Int) {
        guard let d = detail, routeIdx < d.routes.count else { return }
        let route = d.routes[routeIdx]
        guard epIdx < route.episodes.count else { return }
        activeSession = PlaySession(
            title: d.vod_name,
            vodId: d.vod_id,
            sourceId: d.source_id,
            sourceName: d.source_name,
            poster: d.vod_pic,
            routeName: route.name,
            episodes: route.episodes,
            startIndex: epIdx,
            isLive: false,
            customHeaders: [:]
        )
    }

    private func toggleFavorite() {
        let key = "\(item.source_id)_\(item.vod_id)"
        let fav: [String: Any] = [
            "key": key,
            "vod_id": item.vod_id,
            "source_id": item.source_id,
            "source_name": item.source_name,
            "vod_name": detail?.vod_name ?? item.vod_name,
            "vod_pic": detail?.vod_pic ?? item.vod_pic,
            "vod_remarks": detail?.vod_remarks ?? item.vod_remarks,
            "added_at": Int64(Date().timeIntervalSince1970)
        ]
        Task {
            _ = try? await SolisBridge.shared.callRaw(method: "toggle_favorite", payload: ["favorite": fav])
            await store.refreshAllMetadata()
            store.showToast(isFavorited ? "已收藏" : "已取消收藏")
        }
    }
}

// MARK: - Search Screen (Capsule source bar + Homepage-style posters)

struct SearchView: View {
    @EnvironmentObject var store: AppStore

    @State private var keyword = ""
    @State private var isSearching = false
    @State private var results: [VodItem] = []
    @State private var selectedSourceName: String? = nil

    private let columns = [
        GridItem(.flexible(), spacing: 10),
        GridItem(.flexible(), spacing: 10),
        GridItem(.flexible(), spacing: 10)
    ]

    private var groupedSourceCounts: [(String, Int)] {
        let grouped = Dictionary(grouping: results, by: { $0.source_name })
        return grouped.map { ($0.key, $0.value.count) }.sorted { $0.1 > $1.1 }
    }

    private var filteredResults: [VodItem] {
        guard let filter = selectedSourceName else { return results }
        return results.filter { $0.source_name == filter }
    }

    var body: some View {
        NavigationStack {
            ZStack {
                store.theme.background.ignoresSafeArea()

                VStack(spacing: 10) {
                    // Search Bar
                    HStack(spacing: 8) {
                        HStack(spacing: 8) {
                            Image(systemName: "magnifyingglass")
                                .foregroundColor(.white.opacity(0.6))
                            TextField("输入片名、演员或关键词", text: $keyword)
                                .foregroundColor(.white)
                                .submitLabel(.search)
                                .onSubmit { Task { await runSearch() } }
                            if !keyword.isEmpty {
                                Button { keyword = "" } label: {
                                    Image(systemName: "xmark.circle.fill")
                                        .foregroundColor(.white.opacity(0.5))
                                }
                            }
                        }
                        .padding(.horizontal, 12)
                        .padding(.vertical, 10)
                        .background(store.theme.surface, in: Capsule())

                        Button("搜索") {
                            Task { await runSearch() }
                        }
                        .font(.caption.bold())
                        .foregroundColor(.black)
                        .padding(.horizontal, 14)
                        .padding(.vertical, 10)
                        .background(store.theme.accent, in: Capsule())
                        .disabled(isSearching || keyword.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)
                    }
                    .padding(.horizontal, 14)

                    // Source Filter Capsules
                    if !groupedSourceCounts.isEmpty {
                        ScrollView(.horizontal, showsIndicators: false) {
                            HStack(spacing: 8) {
                                sourceFilterPill(name: nil, label: "全部 (\(results.count))")
                                ForEach(groupedSourceCounts, id: \.0) { pair in
                                    sourceFilterPill(name: pair.0, label: "\(pair.0) (\(pair.1))")
                                }
                            }
                            .padding(.horizontal, 14)
                        }
                    }

                    if isSearching {
                        Spacer()
                        ProgressView("正在全源并发搜索...")
                            .tint(store.theme.accent)
                            .foregroundColor(.white.opacity(0.8))
                        Spacer()
                    } else if filteredResults.isEmpty {
                        Spacer()
                        Text("输入关键词搜索全网影视资源")
                            .font(.subheadline)
                            .foregroundColor(.white.opacity(0.6))
                        Spacer()
                    } else {
                        ScrollView {
                            LazyVGrid(columns: columns, spacing: 12) {
                                ForEach(filteredResults) { item in
                                    NavigationLink(value: item) {
                                        VodPosterCard(item: item)
                                    }
                                    .buttonStyle(.plain)
                                }
                            }
                            .padding(.horizontal, 14)
                        }
                    }
                }
            }
            .navigationTitle("全源搜索")
            .navigationBarTitleDisplayMode(.inline)
            .navigationDestination(for: VodItem.self) { item in
                VodDetailView(item: item)
            }
            .onChange(of: store.pendingSearchKeyword) { pending in
                if let kw = pending, !kw.isEmpty {
                    keyword = kw
                    store.pendingSearchKeyword = nil
                    Task { await runSearch() }
                }
            }
        }
    }

    private func sourceFilterPill(name: String?, label: String) -> some View {
        let selected = selectedSourceName == name
        return Button {
            selectedSourceName = name
        } label: {
            Text(label)
                .font(.caption.bold())
                .foregroundColor(selected ? .black : .white)
                .padding(.horizontal, 12)
                .padding(.vertical, 7)
                .background(selected ? store.theme.accent : store.theme.surface, in: Capsule())
        }
    }

    private func runSearch() async {
        let kw = keyword.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !kw.isEmpty else { return }
        isSearching = true
        selectedSourceName = nil
        defer { isSearching = false }
        do {
            let resp = try await SolisBridge.shared.call(
                SearchResponse.self,
                method: "cms_search",
                payload: ["keyword": kw, "timeout_secs": 8]
            )
            results = resp.items
        } catch {
            store.showToast("搜索失败：\(error.localizedDescription)")
        }
    }
}

// MARK: - Live Screen

struct LiveView: View {
    @EnvironmentObject var store: AppStore

    @State private var selectedLiveId: String = ""
    @State private var channels: [LiveChannel] = []
    @State private var selectedGroup: String = "全部"
    @State private var isLoading = false
    @State private var activeSession: PlaySession?

    private var groups: [String] {
        var seen = Set<String>()
        var out = ["全部"]
        for ch in channels {
            let g = ch.group.isEmpty ? "默认频道" : ch.group
            if !seen.contains(g) {
                seen.insert(g)
                out.append(g)
            }
        }
        return out
    }

    private var filteredChannels: [LiveChannel] {
        if selectedGroup == "全部" { return channels }
        return channels.filter { ($0.group.isEmpty ? "默认频道" : $0.group) == selectedGroup }
    }

    var body: some View {
        NavigationStack {
            ZStack {
                store.theme.background.ignoresSafeArea()

                if store.lives.isEmpty {
                    VStack(spacing: 10) {
                        Image(systemName: "tv.slash")
                            .font(.system(size: 40))
                            .foregroundColor(store.theme.accent.opacity(0.75))
                        Text("暂无直播源")
                            .foregroundColor(.white)
                        Text("在首页「+ 订阅」中导入包含 M3U/TXT 直播源的订阅即可观看")
                            .font(.caption)
                            .foregroundColor(.white.opacity(0.6))
                    }
                    .padding()
                } else {
                    VStack(spacing: 10) {
                        // Live Source Selector
                        ScrollView(.horizontal, showsIndicators: false) {
                            HStack(spacing: 8) {
                                ForEach(store.lives) { live in
                                    Button {
                                        selectedLiveId = live.id
                                        Task { await loadChannels(live: live) }
                                    } label: {
                                        Text(live.name)
                                            .font(.caption.bold())
                                            .foregroundColor(selectedLiveId == live.id ? .black : .white)
                                            .padding(.horizontal, 12)
                                            .padding(.vertical, 7)
                                            .background(selectedLiveId == live.id ? store.theme.accent : store.theme.surface, in: Capsule())
                                    }
                                }
                            }
                            .padding(.horizontal, 14)
                        }

                        // Group Capsules
                        if groups.count > 1 {
                            ScrollView(.horizontal, showsIndicators: false) {
                                HStack(spacing: 8) {
                                    ForEach(groups, id: \.self) { g in
                                        Button {
                                            selectedGroup = g
                                        } label: {
                                            Text(g)
                                                .font(.caption)
                                                .foregroundColor(selectedGroup == g ? .black : .white.opacity(0.9))
                                                .padding(.horizontal, 11)
                                                .padding(.vertical, 6)
                                                .background(selectedGroup == g ? store.theme.secondaryAccent : store.theme.surface, in: Capsule())
                                        }
                                    }
                                }
                                .padding(.horizontal, 14)
                            }
                        }

                        if isLoading {
                            Spacer()
                            ProgressView("加载直播频道...").tint(store.theme.accent)
                            Spacer()
                        } else {
                            List {
                                ForEach(filteredChannels) { ch in
                                    Button {
                                        var headers: [String: String] = [:]
                                        if let ua = ch.ua, !ua.isEmpty { headers["User-Agent"] = ua }
                                        activeSession = PlaySession(
                                            title: ch.name,
                                            vodId: "",
                                            sourceId: selectedLiveId,
                                            sourceName: "电视直播",
                                            poster: ch.logo,
                                            routeName: ch.group,
                                            episodes: [Episode(name: ch.name, url: ch.url)],
                                            startIndex: 0,
                                            isLive: true,
                                            customHeaders: headers
                                        )
                                    } label: {
                                        HStack {
                                            Text(ch.name)
                                                .foregroundColor(.white)
                                            Spacer()
                                            Text(ch.group)
                                                .font(.caption2)
                                                .foregroundColor(.white.opacity(0.55))
                                        }
                                    }
                                    .listRowBackground(store.theme.surface.opacity(0.6))
                                }
                            }
                            .listStyle(.plain)
                            .scrollContentBackground(.hidden)
                        }
                    }
                }
            }
            .navigationTitle("电视直播")
            .navigationBarTitleDisplayMode(.inline)
            .onAppear {
                if selectedLiveId.isEmpty, let first = store.lives.first {
                    selectedLiveId = first.id
                    Task { await loadChannels(live: first) }
                }
            }
            .fullScreenCover(item: $activeSession) { session in
                VideoPlayerView(session: session)
                    .environmentObject(store)
            }
        }
    }

    private func loadChannels(live: LiveSource) async {
        isLoading = true
        selectedGroup = "全部"
        defer { isLoading = false }
        do {
            channels = try await SolisBridge.shared.call(
                [LiveChannel].self,
                method: "live_fetch_channels",
                payload: ["live_id": live.id, "url": live.url]
            )
        } catch {
            store.showToast("直播源加载失败：\(error.localizedDescription)")
        }
    }
}

// MARK: - Settings Screen

struct SettingsView: View {
    @EnvironmentObject var store: AppStore

    @State private var quarkCookie = ""
    @State private var ucCookie = ""
    @State private var showLogs = false
    @State private var logsText = ""
    @State private var showBackupImport = false
    @State private var backupJSON = ""

    var body: some View {
        NavigationStack {
            ZStack {
                store.theme.background.ignoresSafeArea()

                Form {
                    Section("主题配色（影视与音乐同步）") {
                        LazyVGrid(columns: [GridItem(.flexible()), GridItem(.flexible()), GridItem(.flexible())], spacing: 8) {
                            ForEach(SolisThemeId.allCases) { t in
                                Button {
                                    store.theme = t
                                } label: {
                                    HStack(spacing: 6) {
                                        Circle()
                                            .fill(t.accent)
                                            .frame(width: 10, height: 10)
                                        Text(t.title)
                                            .font(.caption.bold())
                                            .lineLimit(1)
                                    }
                                    .frame(maxWidth: .infinity)
                                    .padding(.vertical, 9)
                                    .background(
                                        store.theme == t ? t.accent.opacity(0.25) : store.theme.surface,
                                        in: Capsule()
                                    )
                                    .overlay(
                                        Capsule().stroke(store.theme == t ? t.accent : Color.white.opacity(0.15), lineWidth: 1)
                                    )
                                    .foregroundColor(.white)
                                }
                                .buttonStyle(.plain)
                            }
                        }
                        .padding(.vertical, 4)
                    }

                    Section("播放方式") {
                        Picker("默认播放器", selection: Binding(
                            get: { store.externalPlayer },
                            set: { store.externalPlayer = $0 }
                        )) {
                            ForEach(ExternalPlayerOption.allCases) { opt in
                                Text(opt.title).tag(opt)
                            }
                        }
                    }

                    Section("网盘 Cookie 配置") {
                        TextField("夸克网盘 Cookie", text: $quarkCookie)
                            .textInputAutocapitalization(.never)
                            .autocorrectionDisabled()
                        TextField("UC 网盘 Cookie", text: $ucCookie)
                            .textInputAutocapitalization(.never)
                            .autocorrectionDisabled()
                        Button("保存网盘 Cookie") {
                            Task {
                                _ = try? await SolisBridge.shared.callRaw(method: "save_drive_cookie", payload: ["provider": "quark", "cookie": quarkCookie])
                                _ = try? await SolisBridge.shared.callRaw(method: "save_drive_cookie", payload: ["provider": "uc", "cookie": ucCookie])
                                await store.refreshAllMetadata()
                                store.showToast("网盘 Cookie 已保存")
                            }
                        }
                        .foregroundColor(store.theme.accent)
                    }

                    Section("历史与收藏") {
                        HStack {
                            Text("观看历史")
                            Spacer()
                            Text("\(store.history.count) 条")
                                .foregroundColor(.secondary)
                        }
                        HStack {
                            Text("我的收藏")
                            Spacer()
                            Text("\(store.favorites.count) 条")
                                .foregroundColor(.secondary)
                        }
                        if !store.history.isEmpty {
                            Button("清空观看历史", role: .destructive) {
                                Task {
                                    _ = try? await SolisBridge.shared.callRaw(method: "clear_history")
                                    await store.refreshAllMetadata()
                                    store.showToast("已清空观看历史")
                                }
                            }
                        }
                    }

                    Section("备份与诊断") {
                        Button("复制备份 JSON 到剪贴板") {
                            Task {
                                if let res = try? await SolisBridge.shared.call(BackupExportResult.self, method: "export_backup") {
                                    UIPasteboard.general.string = res.content
                                    store.showToast("已复制全量备份 JSON")
                                }
                            }
                        }
                        Button("从剪贴板 / 文本恢复备份") {
                            backupJSON = UIPasteboard.general.string ?? ""
                            showBackupImport = true
                        }
                        Button("查看内核日志") {
                            Task {
                                if let res = try? await SolisBridge.shared.call(LogsExportResult.self, method: "export_logs") {
                                    logsText = res.content.isEmpty ? "暂无日志" : res.content
                                    showLogs = true
                                }
                            }
                        }
                    }

                    Section("关于曜影 SolisReel iOS") {
                        HStack {
                            Text("安装方式")
                            Spacer()
                            Text("支持巨魔 TrollStore & 自签")
                                .font(.caption)
                                .foregroundColor(.secondary)
                        }
                        HStack {
                            Text("本地中转端口")
                            Spacer()
                            Text(SolisBridge.shared.relayPort > 0 ? "127.0.0.1:\(SolisBridge.shared.relayPort)" : "未启动")
                                .font(.caption)
                                .foregroundColor(.secondary)
                        }
                    }
                }
                .scrollContentBackground(.hidden)
            }
            .navigationTitle("设置")
            .navigationBarTitleDisplayMode(.inline)
            .onAppear {
                quarkCookie = store.driveCookies["quark"] ?? ""
                ucCookie = store.driveCookies["uc"] ?? ""
            }
            .sheet(isPresented: $showLogs) {
                NavigationStack {
                    ScrollView {
                        Text(logsText)
                            .font(.system(.caption2, design: .monospaced))
                            .frame(maxWidth: .infinity, alignment: .leading)
                            .padding()
                    }
                    .navigationTitle("内核日志")
                    .toolbar {
                        ToolbarItem(placement: .confirmationAction) {
                            Button("复制") {
                                UIPasteboard.general.string = logsText
                                store.showToast("日志已复制")
                            }
                        }
                    }
                }
            }
            .sheet(isPresented: $showBackupImport) {
                NavigationStack {
                    VStack(spacing: 12) {
                        TextEditor(text: $backupJSON)
                            .font(.caption.monospaced())
                            .padding(8)
                    }
                    .navigationTitle("恢复 JSON 备份")
                    .toolbar {
                        ToolbarItem(placement: .cancellationAction) {
                            Button("取消") { showBackupImport = false }
                        }
                        ToolbarItem(placement: .confirmationAction) {
                            Button("恢复") {
                                Task {
                                    do {
                                        _ = try await SolisBridge.shared.callRaw(method: "import_backup", payload: ["raw_json": backupJSON])
                                        await store.refreshAllMetadata()
                                        await store.loadHome(resetPage: true)
                                        showBackupImport = false
                                        store.showToast("备份恢复成功")
                                    } catch {
                                        store.showToast("恢复失败：\(error.localizedDescription)")
                                    }
                                }
                            }
                            .disabled(backupJSON.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)
                        }
                    }
                }
            }
        }
    }
}
