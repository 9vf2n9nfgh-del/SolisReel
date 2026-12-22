import SwiftUI

@main
struct SolisReelApp: App {
    @StateObject private var core = SolisCoreService.shared

    var body: some Scene {
        WindowGroup {
            ContentView()
                .environmentObject(core)
                .preferredColorScheme(core.colorScheme)
                .task {
                    await core.bootstrap()
                }
        }
    }
}
