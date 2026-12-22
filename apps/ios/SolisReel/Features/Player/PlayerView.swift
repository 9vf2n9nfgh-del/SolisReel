import SwiftUI
import AVKit

struct PlayerView: View {
    @EnvironmentObject private var core: SolisCoreService

    let title: String
    let sourceId: String
    let vodId: String
    let routeName: String
    let episodeUrl: String

    @State private var player: AVPlayer?
    @State private var statusText = "准备播放…"
    @State private var errorMessage: String?

    var body: some View {
        VStack {
            if let errorMessage {
                ContentUnavailableView("无法播放", systemImage: "play.slash", description: Text(errorMessage))
            } else if let player {
                VideoPlayer(player: player)
                    .onAppear { player.play() }
                    .onDisappear { player.pause() }
            } else {
                ProgressView(statusText)
            }
        }
        .navigationTitle(title)
        .navigationBarTitleDisplayMode(.inline)
        .task {
            await prepare()
        }
    }

    private func prepare() async {
        do {
            statusText = "解析播放地址…"
            let stream = try await core.resolvePlayUrl(
                sourceId: sourceId,
                vodId: vodId,
                routeName: routeName,
                episodeUrl: episodeUrl
            )

            guard let url = URL(string: stream.url), !stream.url.isEmpty else {
                errorMessage = "播放地址为空"
                return
            }

            // Apply custom headers if needed via AVURLAsset options later.
            let item = AVPlayerItem(url: url)
            player = AVPlayer(playerItem: item)
            statusText = "开始播放"
        } catch {
            errorMessage = error.localizedDescription
        }
    }
}
