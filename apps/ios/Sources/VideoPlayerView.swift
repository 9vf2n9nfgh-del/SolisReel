import AVFoundation
import AVKit
import SwiftUI

struct PlaySession: Identifiable {
    let id = UUID()
    let title: String
    let vodId: String
    let sourceId: String
    let sourceName: String
    let poster: String
    let routeName: String
    let episodes: [Episode]
    let startIndex: Int
    let isLive: Bool
    let customHeaders: [String: String]
}

struct AVPlayerViewControllerWrapper: UIViewControllerRepresentable {
    let player: AVPlayer

    func makeUIViewController(context: Context) -> AVPlayerViewController {
        let vc = AVPlayerViewController()
        vc.player = player
        vc.allowsPictureInPicturePlayback = true
        vc.canStartPictureInPictureAutomaticallyFromInline = true
        vc.entersFullScreenWhenPlaybackBegins = false
        vc.exitsFullScreenWhenPlaybackEnds = false
        return vc
    }

    func updateUIViewController(_ uiViewController: AVPlayerViewController, context: Context) {
        if uiViewController.player !== player {
            uiViewController.player = player
        }
    }
}

struct VideoPlayerView: View {
    @EnvironmentObject var store: AppStore
    @Environment(\.dismiss) private var dismiss

    let session: PlaySession

    @State private var currentIndex: Int = 0
    @State private var player: AVPlayer = AVPlayer()
    @State private var isResolving = true
    @State private var errorMessage: String?
    @State private var resolvedStreamURL: String = ""
    @State private var playbackRate: Float = 1.0
    @State private var showEpisodeSheet = false
    @State private var showExternalSheet = false

    private let rates: [Float] = [0.75, 1.0, 1.25, 1.5, 2.0]

    var currentEpisode: Episode? {
        guard currentIndex >= 0 && currentIndex < session.episodes.count else { return nil }
        return session.episodes[currentIndex]
    }

    var body: some View {
        ZStack {
            Color.black.ignoresSafeArea()

            VStack(spacing: 0) {
                // Top Bar
                HStack(spacing: 12) {
                    Button {
                        saveProgress()
                        player.pause()
                        dismiss()
                    } label: {
                        Image(systemName: "chevron.backward")
                            .font(.system(size: 16, weight: .bold))
                            .foregroundColor(.white)
                            .padding(8)
                            .background(Color.white.opacity(0.14), in: Circle())
                    }

                    VStack(alignment: .leading, spacing: 2) {
                        Text(session.title)
                            .font(.subheadline.bold())
                            .foregroundColor(.white)
                            .lineLimit(1)
                        if let ep = currentEpisode, !session.isLive {
                            Text("\(session.routeName) · \(ep.name)")
                                .font(.caption)
                                .foregroundColor(.white.opacity(0.75))
                                .lineLimit(1)
                        }
                    }

                    Spacer()

                    if !session.isLive && session.episodes.count > 1 {
                        Button {
                            showEpisodeSheet = true
                        } label: {
                            Label("选集", systemImage: "list.bullet")
                                .font(.caption.bold())
                                .foregroundColor(.white)
                                .padding(.horizontal, 10)
                                .padding(.vertical, 6)
                                .background(Color.white.opacity(0.16), in: Capsule())
                        }
                    }

                    Menu {
                        ForEach(rates, id: \.self) { rate in
                            Button {
                                playbackRate = rate
                                player.rate = rate
                            } label: {
                                Label(String(format: "%.2gx", rate), systemImage: playbackRate == rate ? "checkmark" : "")
                            }
                        }
                    } label: {
                        Text(String(format: "%.2gx", playbackRate))
                            .font(.caption.bold())
                            .foregroundColor(.white)
                            .padding(.horizontal, 10)
                            .padding(.vertical, 6)
                            .background(Color.white.opacity(0.16), in: Capsule())
                    }

                    Button {
                        showExternalSheet = true
                    } label: {
                        Image(systemName: "arrow.up.forward.app")
                            .font(.system(size: 14, weight: .semibold))
                            .foregroundColor(.white)
                            .padding(8)
                            .background(Color.white.opacity(0.16), in: Circle())
                    }
                }
                .padding(.horizontal, 14)
                .padding(.vertical, 10)
                .background(Color.black.opacity(0.85))

                // Player Canvas
                ZStack {
                    AVPlayerViewControllerWrapper(player: player)
                        .ignoresSafeArea(edges: .bottom)

                    if isResolving {
                        VStack(spacing: 12) {
                            ProgressView()
                                .tint(store.theme.accent)
                                .scaleEffect(1.2)
                            Text("正在解析播放地址...")
                                .font(.subheadline)
                                .foregroundColor(.white.opacity(0.9))
                        }
                        .padding(20)
                        .background(.ultraThinMaterial, in: RoundedRectangle(cornerRadius: 16))
                    } else if let err = errorMessage {
                        VStack(spacing: 12) {
                            Image(systemName: "exclamationmark.triangle.fill")
                                .font(.largeTitle)
                                .foregroundColor(store.theme.accent)
                            Text(err)
                                .font(.subheadline)
                                .foregroundColor(.white)
                                .multilineTextAlignment(.center)
                            HStack(spacing: 12) {
                                Button("重试") {
                                    Task { await loadEpisode(index: currentIndex) }
                                }
                                .buttonStyle(.borderedProminent)
                                .tint(store.theme.accent)

                                if !resolvedStreamURL.isEmpty {
                                    Button("外部播放器打开") {
                                        showExternalSheet = true
                                    }
                                    .buttonStyle(.bordered)
                                    .tint(.white)
                                }
                            }
                        }
                        .padding(22)
                        .background(Color.black.opacity(0.82), in: RoundedRectangle(cornerRadius: 16))
                        .padding(.horizontal, 24)
                    }
                }
            }
        }
        .onAppear {
            configureAudioSession()
            currentIndex = session.startIndex
            Task { await loadEpisode(index: session.startIndex) }
        }
        .onDisappear {
            saveProgress()
            player.pause()
        }
        .sheet(isPresented: $showEpisodeSheet) {
            NavigationStack {
                ScrollView {
                    LazyVGrid(columns: [GridItem(.adaptive(minimum: 84), spacing: 10)], spacing: 10) {
                        ForEach(Array(session.episodes.enumerated()), id: \.offset) { idx, ep in
                            Button {
                                showEpisodeSheet = false
                                currentIndex = idx
                                Task { await loadEpisode(index: idx) }
                            } label: {
                                Text(ep.name)
                                    .font(.caption.bold())
                                    .lineLimit(1)
                                    .frame(maxWidth: .infinity)
                                    .padding(.vertical, 10)
                                    .padding(.horizontal, 8)
                                    .background(
                                        idx == currentIndex ? store.theme.accent : store.theme.surface,
                                        in: Capsule()
                                    )
                                    .foregroundColor(idx == currentIndex ? .black : .white)
                            }
                        }
                    }
                    .padding()
                }
                .background(store.theme.background.ignoresSafeArea())
                .navigationTitle("选集 (\(session.episodes.count))")
                .navigationBarTitleDisplayMode(.inline)
            }
            .presentationDetents([.medium, .large])
        }
        .confirmationDialog("使用外部播放器打开", isPresented: $showExternalSheet, titleVisibility: .visible) {
            ForEach(ExternalPlayerOption.allCases.filter { $0 != .builtin }) { opt in
                Button(opt.title) {
                    openExternal(option: opt)
                }
            }
            Button("复制播放链接") {
                UIPasteboard.general.string = resolvedStreamURL
                store.showToast("已复制直链地址")
            }
            Button("取消", role: .cancel) {}
        }
    }

    private func configureAudioSession() {
        let audio = AVAudioSession.sharedInstance()
        try? audio.setCategory(.playback, mode: .moviePlayback, options: [])
        try? audio.setActive(true)
    }

    private func openExternal(option: ExternalPlayerOption) {
        guard !resolvedStreamURL.isEmpty,
              let target = option.launchURL(for: resolvedStreamURL, title: session.title) else {
            store.showToast("暂无可用播放链接")
            return
        }
        player.pause()
        UIApplication.shared.open(target) { ok in
            if !ok {
                store.showToast("未检测到 \(option.title)，请确认已安装")
            }
        }
    }

    private func loadEpisode(index: Int) async {
        guard index >= 0 && index < session.episodes.count else { return }
        let ep = session.episodes[index]
        isResolving = true
        errorMessage = nil
        player.pause()

        do {
            var finalURL = ep.url
            var headers = session.customHeaders

            if !session.isLive {
                let resolved = try await SolisBridge.shared.call(
                    ResolvedPlayResult.self,
                    method: "resolve_play",
                    payload: [
                        "source_id": session.sourceId,
                        "route_name": session.routeName,
                        "url": ep.url
                    ]
                )
                if !resolved.url.isEmpty {
                    finalURL = resolved.url
                }
                if let h = resolved.headers {
                    for (k, v) in h { headers[k] = v }
                }
            }

            // If custom headers exist (Referer / Cookie / Netdisk UA), route through local Rust HTTP Range Relay
            var playURLString = finalURL
            if !headers.isEmpty {
                if let relay = try? await SolisBridge.shared.call(
                    RelayResult.self,
                    method: "register_relay",
                    payload: ["url": finalURL, "headers": headers]
                ), !relay.relay_url.isEmpty {
                    playURLString = relay.relay_url
                }
            }

            resolvedStreamURL = playURLString

            // Respect user's external player preference if selected
            if store.externalPlayer != .builtin,
               let extURL = store.externalPlayer.launchURL(for: playURLString, title: session.title) {
                isResolving = false
                await MainActor.run { UIApplication.shared.open(extURL, options: [:], completionHandler: nil) }
                return
            }

            guard let url = URL(string: playURLString) else {
                errorMessage = "无效的播放地址：\(playURLString)"
                isResolving = false
                return
            }

            var options: [String: Any] = [:]
            if !headers.isEmpty {
                options["AVURLAssetHTTPHeaderFieldsKey"] = headers
            }
            let asset = AVURLAsset(url: url, options: options.isEmpty ? nil : options)
            let item = AVPlayerItem(asset: asset)
            player.replaceCurrentItem(with: item)
            player.play()
            if playbackRate != 1.0 {
                player.rate = playbackRate
            }
            isResolving = false
            saveProgress()
        } catch {
            errorMessage = "解析失败：\(error.localizedDescription)"
            isResolving = false
        }
    }

    private func saveProgress() {
        guard !session.isLive, !session.vodId.isEmpty, let ep = currentEpisode else { return }
        let pos = player.currentTime().seconds
        let dur = player.currentItem?.duration.seconds ?? 0
        let safePos = pos.isFinite && pos >= 0 ? pos : 0
        let safeDur = dur.isFinite && dur > 0 ? dur : 0
        let key = "\(session.sourceId)_\(session.vodId)"
        let record: [String: Any] = [
            "key": key,
            "vod_id": session.vodId,
            "source_id": session.sourceId,
            "source_name": session.sourceName,
            "vod_name": session.title,
            "vod_pic": session.poster,
            "route_name": session.routeName,
            "episode_index": currentIndex,
            "episode_name": ep.name,
            "play_url": ep.url,
            "position_secs": safePos,
            "duration_secs": safeDur,
            "skip_intro_secs": 0.0,
            "skip_outro_secs": 0.0,
            "updated_at": Int64(Date().timeIntervalSince1970)
        ]
        Task {
            _ = try? await SolisBridge.shared.callRaw(method: "upsert_history", payload: ["record": record])
            await store.refreshAllMetadata()
        }
    }
}
