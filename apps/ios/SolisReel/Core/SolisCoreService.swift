import Foundation
import SwiftUI

/// Central service that talks to the Rust core via UniFFI.
///
/// NOTE:
/// - When UniFFI generated code is present, replace the stub methods
///   with real calls (initCore, getSources, search, ...).
/// - Until the static library is linked, this service runs in "demo mode"
///   so the UI can be developed and previewed.
@MainActor
final class SolisCoreService: ObservableObject {
    static let shared = SolisCoreService()

    @Published var isReady = false
    @Published var sources: [SourceSite] = []
    @Published var history: [HistoryRecord] = []
    @Published var favorites: [FavoriteRecord] = []
    @Published var settings: AppSettings = .default
    @Published var lastError: String?

    var colorScheme: ColorScheme? {
        settings.theme == "light" ? .light : .dark
    }

    private init() {}

    // MARK: - Bootstrap

    func bootstrap() async {
        guard !isReady else { return }
        do {
            let path = storePath()
            try invokeInit(storePath: path)
            try await refreshSources()
            try await refreshHistory()
            try await refreshFavorites()
            try await refreshSettings()
            isReady = true
            lastError = nil
        } catch {
            lastError = error.localizedDescription
            // Allow UI to continue in demo mode
            isReady = true
        }
    }

    private func storePath() -> String {
        let dir = FileManager.default.urls(for: .documentDirectory, in: .userDomainMask)[0]
        return dir.appendingPathComponent("solis_store.json").path
    }

    // MARK: - Sources

    func refreshSources() async throws {
        let json = try invokeGetSources()
        sources = try decode([SourceSite].self, from: json)
    }

    func importSubscription(_ text: String) async throws {
        _ = try invokeImportSubscription(text)
        try await refreshSources()
    }

    func toggleSource(_ source: SourceSite) async throws {
        _ = try invokeToggleSource(sourceId: source.id, enabled: !source.enabled)
        try await refreshSources()
    }

    func removeSource(_ source: SourceSite) async throws {
        _ = try invokeRemoveSource(sourceId: source.id)
        try await refreshSources()
    }

    // MARK: - Search

    func search(keyword: String) async throws -> SearchResponse {
        let json = try invokeSearch(keyword: keyword, timeoutSecs: settings.searchTimeoutSecs)
        return try decode(SearchResponse.self, from: json)
    }

    // MARK: - Detail

    func detail(sourceId: String, vodId: String) async throws -> VodDetail {
        let json = try invokeGetDetail(sourceId: sourceId, vodId: vodId)
        return try decode(VodDetail.self, from: json)
    }

    func resolvePlayUrl(sourceId: String, vodId: String, routeName: String, episodeUrl: String) async throws -> ResolvedStream {
        let json = try invokeResolvePlayUrl(sourceId: sourceId, vodId: vodId, routeName: routeName, episodeUrl: episodeUrl)
        return try decode(ResolvedStream.self, from: json)
    }

    // MARK: - History & Favorites

    func refreshHistory() async throws {
        let json = try invokeGetHistory()
        history = try decode([HistoryRecord].self, from: json)
    }

    func saveHistory(_ record: HistoryRecord) async throws {
        let data = try JSONEncoder().encode(record)
        let str = String(data: data, encoding: .utf8) ?? "{}"
        _ = try invokeSaveHistory(recordJson: str)
        try await refreshHistory()
    }

    func refreshFavorites() async throws {
        let json = try invokeGetFavorites()
        favorites = try decode([FavoriteRecord].self, from: json)
    }

    // MARK: - Settings

    func refreshSettings() async throws {
        let json = try invokeGetSettings()
        settings = try decode(AppSettings.self, from: json)
    }

    func updateSettings(_ newSettings: AppSettings) async throws {
        let data = try JSONEncoder().encode(newSettings)
        let str = String(data: data, encoding: .utf8) ?? "{}"
        _ = try invokeUpdateSettings(settingsJson: str)
        settings = newSettings
    }

    // MARK: - JSON helper

    private func decode<T: Decodable>(_ type: T.Type, from json: String) throws -> T {
        guard let data = json.data(using: .utf8) else {
            throw NSError(domain: "Solis", code: -1, userInfo: [NSLocalizedDescriptionKey: "Invalid UTF-8"])
        }
        return try JSONDecoder().decode(T.self, from: data)
    }

    // ==========================================================================
    // FFI stubs
    // Replace these with real UniFFI calls after linking libsolis_ios.
    // Example after generation:
    //   try initCore(storePath: storePath)
    //   return try getSources()
    // ==========================================================================

    private var demoMode = true

    private func invokeInit(storePath: String) throws {
        if demoMode { return }
        // try initCore(storePath: storePath)
    }

    private func invokeGetSources() throws -> String {
        if demoMode {
            return "[]"
        }
        // return try getSources()
        return "[]"
    }

    private func invokeImportSubscription(_ text: String) throws -> String {
        if demoMode { return "{}" }
        // return try importSubscription(urlOrContent: text)
        return "{}"
    }

    private func invokeToggleSource(sourceId: String, enabled: Bool) throws -> String {
        if demoMode { return "[]" }
        // return try toggleSource(sourceId: sourceId, enabled: enabled)
        return "[]"
    }

    private func invokeRemoveSource(sourceId: String) throws -> String {
        if demoMode { return "[]" }
        // return try removeSource(sourceId: sourceId)
        return "[]"
    }

    private func invokeSearch(keyword: String, timeoutSecs: UInt64) throws -> String {
        if demoMode {
            return """
            {"items":[],"sources":[]}
            """
        }
        // return try search(keyword: keyword, timeoutSecs: timeoutSecs)
        return "{\"items\":[],\"sources\":[]}"
    }

    private func invokeGetDetail(sourceId: String, vodId: String) throws -> String {
        if demoMode {
            return """
            {
              "vod_id": "\(vodId)",
              "vod_name": "示例影片",
              "vod_pic": "",
              "vod_remarks": "",
              "vod_year": "2024",
              "vod_area": "",
              "vod_actor": "",
              "vod_director": "",
              "vod_content": "这是详情占位内容。连接真实 FFI 后会显示正确数据。",
              "source_id": "\(sourceId)",
              "source_name": "Demo",
              "routes": []
            }
            """
        }
        // return try getDetail(sourceId: sourceId, vodId: vodId)
        return "{}"
    }

    private func invokeResolvePlayUrl(sourceId: String, vodId: String, routeName: String, episodeUrl: String) throws -> String {
        if demoMode {
            return "{\"url\":\"\(episodeUrl)\",\"headers\":{}}"
        }
        // return try resolvePlayUrl(...)
        return "{\"url\":\"\",\"headers\":{}}"
    }

    private func invokeGetHistory() throws -> String {
        if demoMode { return "[]" }
        // return try getHistory()
        return "[]"
    }

    private func invokeSaveHistory(recordJson: String) throws -> String {
        if demoMode { return recordJson }
        // return try saveHistory(recordJson: recordJson)
        return recordJson
    }

    private func invokeGetFavorites() throws -> String {
        if demoMode { return "[]" }
        // return try getFavorites()
        return "[]"
    }

    private func invokeGetSettings() throws -> String {
        if demoMode {
            let data = try JSONEncoder().encode(AppSettings.default)
            return String(data: data, encoding: .utf8) ?? "{}"
        }
        // return try getSettings()
        return "{}"
    }

    private func invokeUpdateSettings(settingsJson: String) throws -> String {
        if demoMode { return settingsJson }
        // return try updateSettings(settingsJson: settingsJson)
        return settingsJson
    }
}
