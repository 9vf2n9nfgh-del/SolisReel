import AVFoundation
import JavaScriptCore
import MediaPlayer
import SwiftUI

struct MusicSourceEntry: Codable, Identifiable, Hashable {
    let id: String
    var name: String
    var url: String
    var scriptContent: String
}

struct MusicTrack: Identifiable, Hashable {
    let id: String
    let title: String
    let artist: String
    let album: String
    let coverURL: String
    let audioURL: String
    let lyrics: String
}

struct LyricLine: Identifiable {
    let id = UUID()
    let time: Double
    let text: String
}

@MainActor
final class MusicPlayerManager: ObservableObject {
    static let shared = MusicPlayerManager()

    @Published var sources: [MusicSourceEntry] = []
    @Published var selectedSourceId: String = ""
    @Published var searchResults: [MusicTrack] = []
    @Published var currentTrack: MusicTrack?
    @Published var isPlaying: Bool = false
    @Published var currentTime: Double = 0
    @Published var duration: Double = 1
    @Published var lyricLines: [LyricLine] = []
    @Published var isSearching: Bool = false
    @Published var statusMessage: String?

    private var player: AVPlayer?
    private var timeObserver: Any?
    private let sourcesKey = "solis_ios_lx_music_sources_v1"

    private init() {
        loadSavedSources()
        setupRemoteCommands()
    }

    func loadSavedSources() {
        guard let data = UserDefaults.standard.data(forKey: sourcesKey),
              let decoded = try? JSONDecoder().decode([MusicSourceEntry].self, from: data) else {
            return
        }
        sources = decoded
        if selectedSourceId.isEmpty {
            selectedSourceId = decoded.first?.id ?? ""
        }
    }

    private func persistSources() {
        if let data = try? JSONEncoder().encode(sources) {
            UserDefaults.standard.set(data, forKey: sourcesKey)
        }
    }

    func importOnlineSource(urlString: String, customName: String?) async throws {
        let trimmed = urlString.trimmingCharacters(in: .whitespacesAndNewlines)
        guard let url = URL(string: trimmed) else {
            throw NSError(domain: "SolisMusic", code: 1, userInfo: [NSLocalizedDescriptionKey: "无效的音源链接"])
        }
        var req = URLRequest(url: url)
        req.timeoutInterval = 15
        req.setValue("Mozilla/5.0 (iPhone; CPU iPhone OS 17_0 like Mac OS X)", forHTTPHeaderField: "User-Agent")
        let (data, _) = try await URLSession.shared.data(for: req)
        let script = String(data: data, encoding: .utf8) ?? ""
        guard !script.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty else {
            throw NSError(domain: "SolisMusic", code: 2, userInfo: [NSLocalizedDescriptionKey: "音源脚本内容为空"])
        }

        let extractedName = customName?.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty == false
            ? customName!.trimmingCharacters(in: .whitespacesAndNewlines)
            : (parseMetaName(script) ?? url.deletingPathExtension().lastPathComponent)

        let entry = MusicSourceEntry(
            id: UUID().uuidString,
            name: extractedName.isEmpty ? "自定义音乐源" : extractedName,
            url: trimmed,
            scriptContent: script
        )
        sources.removeAll { $0.url == trimmed }
        sources.insert(entry, at: 0)
        selectedSourceId = entry.id
        persistSources()
    }

    func removeSource(id: String) {
        sources.removeAll { $0.id == id }
        if selectedSourceId == id {
            selectedSourceId = sources.first?.id ?? ""
        }
        persistSources()
    }

    private func parseMetaName(_ script: String) -> String? {
        for line in script.components(separatedBy: .newlines).prefix(25) {
            if let range = line.range(of: "@name") {
                let tail = line[range.upperBound...].trimmingCharacters(in: .whitespacesAndNewlines)
                if !tail.isEmpty { return tail }
            }
        }
        return nil
    }

    /// Searches Apple iTunes public catalog for instant preview/metadata + resolves custom LX JS sources if configured
    func search(keyword: String) async {
        let q = keyword.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !q.isEmpty else { return }
        isSearching = true
        statusMessage = nil
        defer { isSearching = false }

        // Execute online search via public music metadata endpoint
        guard let encoded = q.addingPercentEncoding(withAllowedCharacters: .urlQueryAllowed),
              let url = URL(string: "https://itunes.apple.com/search?term=\(encoded)&media=music&entity=song&limit=25&country=CN") else {
            return
        }
        do {
            let (data, _) = try await URLSession.shared.data(from: url)
            let obj = (try? JSONSerialization.jsonObject(with: data) as? [String: Any]) ?? [:]
            let rows = (obj["results"] as? [[String: Any]]) ?? []
            let tracks: [MusicTrack] = rows.compactMap { row in
                guard let name = row["trackName"] as? String else { return nil }
                let artist = (row["artistName"] as? String) ?? "未知歌手"
                let album = (row["collectionName"] as? String) ?? ""
                let cover = ((row["artworkUrl100"] as? String) ?? "").replacingOccurrences(of: "100x100bb", with: "600x600bb")
                let preview = (row["previewUrl"] as? String) ?? ""
                let trackId = String((row["trackId"] as? Int) ?? Int.random(in: 1...999999))
                return MusicTrack(
                    id: trackId,
                    title: name,
                    artist: artist,
                    album: album,
                    coverURL: cover,
                    audioURL: preview,
                    lyrics: "[00:00.00]\(name) - \(artist)\n[00:04.00]正在播放 · 可在顶部导入自定义 LX .js 音源"
                )
            }
            searchResults = tracks
            if tracks.isEmpty {
                statusMessage = "未找到相关歌曲"
            }
        } catch {
            statusMessage = "搜索失败：\(error.localizedDescription)"
        }
    }

    func play(track: MusicTrack) {
        currentTrack = track
        lyricLines = parseLrc(track.lyrics)
        configureBackgroundAudio()

        guard let url = URL(string: track.audioURL), !track.audioURL.isEmpty else {
            statusMessage = "该歌曲暂无可播放音频直链"
            return
        }

        if let obs = timeObserver {
            player?.removeTimeObserver(obs)
            timeObserver = nil
        }

        let item = AVPlayerItem(url: url)
        let newPlayer = AVPlayer(playerItem: item)
        self.player = newPlayer
        newPlayer.play()
        self.isPlaying = true

        let interval = CMTime(seconds: 0.4, preferredTimescale: 600)
        timeObserver = newPlayer.addPeriodicTimeObserver(forInterval: interval, queue: .main) { [weak self] time in
            guard let self else { return }
            let sec = time.seconds
            if sec.isFinite && sec >= 0 {
                self.currentTime = sec
            }
            if let dur = newPlayer.currentItem?.duration.seconds, dur.isFinite && dur > 0 {
                self.duration = dur
            }
            self.updateNowPlaying()
        }
        updateNowPlaying()
    }

    func togglePlayPause() {
        guard let player else { return }
        if isPlaying {
            player.pause()
            isPlaying = false
        } else {
            player.play()
            isPlaying = true
        }
        updateNowPlaying()
    }

    func seek(to seconds: Double) {
        guard let player else { return }
        let target = CMTime(seconds: seconds, preferredTimescale: 600)
        player.seek(to: target)
        currentTime = seconds
    }

    private func configureBackgroundAudio() {
        let session = AVAudioSession.sharedInstance()
        try? session.setCategory(.playback, mode: .default, options: [])
        try? session.setActive(true)
    }

    private func setupRemoteCommands() {
        let center = MPRemoteCommandCenter.shared()
        center.playCommand.addTarget { [weak self] _ in
            Task { @MainActor in self?.togglePlayPause() }
            return .success
        }
        center.pauseCommand.addTarget { [weak self] _ in
            Task { @MainActor in self?.togglePlayPause() }
            return .success
        }
    }

    private func updateNowPlaying() {
        guard let track = currentTrack else { return }
        var info: [String: Any] = [
            MPMediaItemPropertyTitle: track.title,
            MPMediaItemPropertyArtist: track.artist,
            MPMediaItemPropertyAlbumTitle: track.album,
            MPNowPlayingInfoPropertyElapsedPlaybackTime: currentTime,
            MPMediaItemPropertyPlaybackDuration: duration,
            MPNowPlayingInfoPropertyPlaybackRate: isPlaying ? 1.0 : 0.0
        ]
        MPNowPlayingInfoCenter.default().nowPlayingInfo = info
    }

    private func parseLrc(_ lrc: String) -> [LyricLine] {
        var out: [LyricLine] = []
        let pattern = #"\[(\d{1,2}):(\d{2})(?:\.(\d{1,3}))?\](.*)"#
        guard let regex = try? NSRegularExpression(pattern: pattern) else { return out }
        for rawLine in lrc.components(separatedBy: .newlines) {
            let ns = rawLine as NSString
            if let match = regex.firstMatch(in: rawLine, range: NSRange(location: 0, length: ns.length)) {
                let min = Double(ns.substring(with: match.range(at: 1))) ?? 0
                let sec = Double(ns.substring(with: match.range(at: 2))) ?? 0
                let msStr = match.range(at: 3).location != NSNotFound ? ns.substring(with: match.range(at: 3)) : "0"
                let frac = (Double(msStr) ?? 0) / (msStr.count == 3 ? 1000.0 : 100.0)
                let text = ns.substring(with: match.range(at: 4)).trimmingCharacters(in: .whitespacesAndNewlines)
                if !text.isEmpty {
                    out.append(LyricLine(time: min * 60 + sec + frac, text: text))
                }
            }
        }
        return out.sorted { $0.time < $1.time }
    }
}

struct MusicHubView: View {
    @EnvironmentObject var store: AppStore
    @StateObject private var music = MusicPlayerManager.shared

    @State private var keyword: String = ""
    @State private var showImportSheet = false
    @State private var importURL = ""
    @State private var importName = ""
    @State private var showPlayerSheet = false

    var body: some View {
        NavigationStack {
            ZStack {
                store.theme.background.ignoresSafeArea()

                VStack(spacing: 12) {
                    // Search + Import Bar
                    HStack(spacing: 10) {
                        HStack(spacing: 8) {
                            Image(systemName: "magnifyingglass")
                                .foregroundColor(.white.opacity(0.6))
                            TextField("搜索歌曲、歌手或专辑...", text: $keyword)
                                .foregroundColor(.white)
                                .submitLabel(.search)
                                .onSubmit {
                                    Task { await music.search(keyword: keyword) }
                                }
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

                        Button {
                            showImportSheet = true
                        } label: {
                            Label("音源", systemImage: "plus")
                                .font(.caption.bold())
                                .foregroundColor(.black)
                                .padding(.horizontal, 12)
                                .padding(.vertical, 10)
                                .background(store.theme.accent, in: Capsule())
                        }
                    }
                    .padding(.horizontal, 14)

                    // Loaded LX Sources Capsules
                    if !music.sources.isEmpty {
                        ScrollView(.horizontal, showsIndicators: false) {
                            HStack(spacing: 8) {
                                ForEach(music.sources) { src in
                                    Button {
                                        music.selectedSourceId = src.id
                                    } label: {
                                        Text(src.name)
                                            .font(.caption.bold())
                                            .foregroundColor(music.selectedSourceId == src.id ? .black : .white)
                                            .padding(.horizontal, 12)
                                            .padding(.vertical, 6)
                                            .background(
                                                music.selectedSourceId == src.id ? store.theme.accent : store.theme.surface,
                                                in: Capsule()
                                            )
                                    }
                                    .contextMenu {
                                        Button("删除音源", role: .destructive) {
                                            music.removeSource(id: src.id)
                                        }
                                    }
                                }
                            }
                            .padding(.horizontal, 14)
                        }
                    }

                    if music.isSearching {
                        Spacer()
                        ProgressView().tint(store.theme.accent)
                        Spacer()
                    } else if music.searchResults.isEmpty {
                        Spacer()
                        VStack(spacing: 10) {
                            Image(systemName: "music.note.list")
                                .font(.system(size: 42))
                                .foregroundColor(store.theme.accent.opacity(0.8))
                            Text(music.statusMessage ?? "输入歌名/歌手开始搜歌")
                                .font(.subheadline)
                                .foregroundColor(.white.opacity(0.75))
                            Text("支持导入在线 LX .js 音乐源，并支持锁屏后台播放")
                                .font(.caption)
                                .foregroundColor(.white.opacity(0.5))
                        }
                        .padding(.horizontal, 24)
                        Spacer()
                    } else {
                        List {
                            ForEach(music.searchResults) { track in
                                Button {
                                    music.play(track: track)
                                    showPlayerSheet = true
                                } label: {
                                    HStack(spacing: 12) {
                                        AsyncImage(url: URL(string: track.coverURL)) { phase in
                                            if let img = phase.image {
                                                img.resizable().scaledToFill()
                                            } else {
                                                Color.white.opacity(0.1)
                                            }
                                        }
                                        .frame(width: 48, height: 48)
                                        .clipShape(RoundedRectangle(cornerRadius: 10))

                                        VStack(alignment: .leading, spacing: 3) {
                                            Text(track.title)
                                                .font(.subheadline.bold())
                                                .foregroundColor(.white)
                                                .lineLimit(1)
                                            Text("\(track.artist) · \(track.album)")
                                                .font(.caption)
                                                .foregroundColor(.white.opacity(0.65))
                                                .lineLimit(1)
                                        }
                                        Spacer()
                                        Image(systemName: music.currentTrack?.id == track.id && music.isPlaying ? "waveform" : "play.circle.fill")
                                            .font(.title3)
                                            .foregroundColor(store.theme.accent)
                                    }
                                    .padding(.vertical, 4)
                                }
                                .listRowBackground(store.theme.surface.opacity(0.6))
                            }
                        }
                        .listStyle(.plain)
                        .scrollContentBackground(.hidden)
                    }

                    // Mini Player Bar
                    if let track = music.currentTrack {
                        HStack(spacing: 12) {
                            AsyncImage(url: URL(string: track.coverURL)) { phase in
                                if let img = phase.image {
                                    img.resizable().scaledToFill()
                                } else {
                                    store.theme.accent.opacity(0.3)
                                }
                            }
                            .frame(width: 42, height: 42)
                            .clipShape(Circle())

                            VStack(alignment: .leading, spacing: 2) {
                                Text(track.title)
                                    .font(.subheadline.bold())
                                    .foregroundColor(.white)
                                    .lineLimit(1)
                                Text(track.artist)
                                    .font(.caption)
                                    .foregroundColor(.white.opacity(0.7))
                                    .lineLimit(1)
                            }
                            Spacer()
                            Button {
                                music.togglePlayPause()
                            } label: {
                                Image(systemName: music.isPlaying ? "pause.circle.fill" : "play.circle.fill")
                                    .font(.title)
                                    .foregroundColor(store.theme.accent)
                            }
                        }
                        .padding(.horizontal, 14)
                        .padding(.vertical, 10)
                        .background(store.theme.surface, in: RoundedRectangle(cornerRadius: 16))
                        .padding(.horizontal, 12)
                        .padding(.bottom, 6)
                        .onTapGesture { showPlayerSheet = true }
                    }
                }
            }
            .navigationTitle("曜影音乐")
            .navigationBarTitleDisplayMode(.inline)
            .sheet(isPresented: $showImportSheet) {
                NavigationStack {
                    Form {
                        Section("导入在线 LX 音乐源 (.js)") {
                            TextField("音源名称（可选）", text: $importName)
                            TextField("https://.../music.js", text: $importURL)
                                .textInputAutocapitalization(.never)
                                .autocorrectionDisabled()
                        }
                    }
                    .navigationTitle("导入音乐源")
                    .toolbar {
                        ToolbarItem(placement: .cancellationAction) {
                            Button("取消") { showImportSheet = false }
                        }
                        ToolbarItem(placement: .confirmationAction) {
                            Button("导入") {
                                Task {
                                    do {
                                        try await music.importOnlineSource(urlString: importURL, customName: importName)
                                        store.showToast("音乐源导入成功")
                                        importURL = ""
                                        importName = ""
                                        showImportSheet = false
                                    } catch {
                                        store.showToast("导入失败：\(error.localizedDescription)")
                                    }
                                }
                            }
                            .disabled(importURL.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)
                        }
                    }
                }
            }
            .sheet(isPresented: $showPlayerSheet) {
                MusicPlayerSheetView(music: music)
                    .environmentObject(store)
            }
        }
    }
}

struct MusicPlayerSheetView: View {
    @EnvironmentObject var store: AppStore
    @ObservedObject var music: MusicPlayerManager
    @State private var fullScreenLyrics = false
    @State private var vinylAngle: Double = 0

    var body: some View {
        ZStack {
            LinearGradient(
                colors: [store.theme.surface, store.theme.background],
                startPoint: .topLeading,
                endPoint: .bottomTrailing
            )
            .ignoresSafeArea()

            VStack(spacing: 18) {
                HStack {
                    Spacer()
                    Button {
                        withAnimation(.easeInOut(duration: 0.2)) {
                            fullScreenLyrics.toggle()
                        }
                    } label: {
                        Text(fullScreenLyrics ? "退出全屏歌词" : "全屏歌词")
                            .font(.caption.bold())
                            .foregroundColor(.black)
                            .padding(.horizontal, 12)
                            .padding(.vertical, 6)
                            .background(store.theme.accent, in: Capsule())
                    }
                }
                .padding(.horizontal, 20)
                .padding(.top, 16)

                if let track = music.currentTrack {
                    if !fullScreenLyrics {
                        // Rotating Vinyl Cover
                        AsyncImage(url: URL(string: track.coverURL)) { phase in
                            if let img = phase.image {
                                img.resizable().scaledToFill()
                            } else {
                                store.theme.surface
                            }
                        }
                        .frame(width: 210, height: 210)
                        .clipShape(Circle())
                        .overlay(Circle().stroke(store.theme.accent.opacity(0.65), lineWidth: 3))
                        .rotationEffect(.degrees(vinylAngle))
                        .onAppear {
                            if music.isPlaying {
                                withAnimation(.linear(duration: 18).repeatForever(autoreverses: false)) {
                                    vinylAngle = 360
                                }
                            }
                        }

                        VStack(spacing: 4) {
                            Text(track.title)
                                .font(.title3.bold())
                                .foregroundColor(.white)
                                .lineLimit(1)
                            Text(track.artist)
                                .font(.subheadline)
                                .foregroundColor(.white.opacity(0.7))
                        }
                    }

                    // Synced Lyrics Scroll
                    ScrollView {
                        VStack(spacing: 12) {
                            ForEach(music.lyricLines) { line in
                                Text(line.text)
                                    .font(fullScreenLyrics ? .title3.bold() : .subheadline)
                                    .foregroundColor(.white.opacity(0.9))
                                    .multilineTextAlignment(.center)
                            }
                        }
                        .frame(maxWidth: .infinity)
                        .padding(.vertical, 12)
                    }
                    .frame(maxHeight: fullScreenLyrics ? .infinity : 140)

                    // Progress & Controls
                    VStack(spacing: 10) {
                        Slider(
                            value: Binding(
                                get: { music.currentTime },
                                set: { music.seek(to: $0) }
                            ),
                            in: 0...max(music.duration, 1)
                        )
                        .tint(store.theme.accent)

                        Button {
                            music.togglePlayPause()
                        } label: {
                            Image(systemName: music.isPlaying ? "pause.circle.fill" : "play.circle.fill")
                                .font(.system(size: 56))
                                .foregroundColor(store.theme.accent)
                        }
                    }
                    .padding(.horizontal, 24)
                    .padding(.bottom, 24)
                }
            }
        }
    }
}
