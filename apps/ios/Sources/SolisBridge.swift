import Foundation
import SwiftUI

// MARK: - Rust FFI Bridge

enum SolisBridgeError: LocalizedError {
    case encodingFailed
    case emptyResponse
    case coreError(String)
    case decodeFailed(String)

    var errorDescription: String? {
        switch self {
        case .encodingFailed: return "请求参数编码失败"
        case .emptyResponse: return "Rust 内核返回空数据"
        case .coreError(let msg): return msg
        case .decodeFailed(let msg): return "数据解析失败: \(msg)"
        }
    }
}

final class SolisBridge {
    static let shared = SolisBridge()
    private let queue = DispatchQueue(label: "com.solisreel.ios.ffi", qos: .userInitiated, attributes: .concurrent)
    private(set) var relayPort: Int = 0
    private var initialized = false

    private init() {}

    func initialize() async throws {
        if initialized { return }
        let docs = FileManager.default.urls(for: .documentDirectory, in: .userDomainMask).first!
        let storeDir = docs.appendingPathComponent("solis_store", isDirectory: true)
        try? FileManager.default.createDirectory(at: storeDir, withIntermediateDirectories: true)
        let storePath = storeDir.appendingPathComponent("store.json").path

        let raw: String = try await withCheckedThrowingContinuation { cont in
            queue.async {
                let ptr = storePath.withCString { cPath in
                    solis_ios_init(cPath)
                }
                guard let ptr else {
                    cont.resume(throwing: SolisBridgeError.emptyResponse)
                    return
                }
                let str = String(cString: ptr)
                solis_ios_free_string(ptr)
                cont.resume(returning: str)
            }
        }

        let data = Data(raw.utf8)
        let obj = (try? JSONSerialization.jsonObject(with: data) as? [String: Any]) ?? [:]
        if (obj["ok"] as? Bool) == true {
            if let inner = obj["data"] as? [String: Any], let p = inner["relay_port"] as? Int {
                self.relayPort = p
            }
            self.initialized = true
        } else {
            throw SolisBridgeError.coreError((obj["error"] as? String) ?? "内核初始化失败")
        }
    }

    func callRaw(method: String, payload: [String: Any] = [:]) async throws -> Data {
        if !initialized {
            try await initialize()
        }
        guard let payloadData = try? JSONSerialization.data(withJSONObject: payload),
              let payloadStr = String(data: payloadData, encoding: .utf8) else {
            throw SolisBridgeError.encodingFailed
        }

        let raw: String = try await withCheckedThrowingContinuation { cont in
            queue.async {
                let ptr = method.withCString { cMethod in
                    payloadStr.withCString { cPayload in
                        solis_ios_call(cMethod, cPayload)
                    }
                }
                guard let ptr else {
                    cont.resume(throwing: SolisBridgeError.emptyResponse)
                    return
                }
                let str = String(cString: ptr)
                solis_ios_free_string(ptr)
                cont.resume(returning: str)
            }
        }

        let respData = Data(raw.utf8)
        guard let envelope = try? JSONSerialization.jsonObject(with: respData) as? [String: Any] else {
            throw SolisBridgeError.decodeFailed("非 JSON 返回")
        }
        if (envelope["ok"] as? Bool) != true {
            throw SolisBridgeError.coreError((envelope["error"] as? String) ?? "未知内核错误")
        }
        guard let innerObj = envelope["data"] else {
            return Data("{}".utf8)
        }
        return try JSONSerialization.data(withJSONObject: innerObj)
    }

    func call<T: Decodable>(_ type: T.Type, method: String, payload: [String: Any] = [:]) async throws -> T {
        let data = try await callRaw(method: method, payload: payload)
        do {
            return try JSONDecoder().decode(T.self, from: data)
        } catch {
            throw SolisBridgeError.decodeFailed(error.localizedDescription)
        }
    }
}

// MARK: - Core Data Models

struct SourceSite: Codable, Identifiable, Hashable {
    let id: String
    let name: String
    let api: String
    let enabled: Bool
    let avg_latency_ms: UInt64?
    let source_type: String?
    let searchable: Bool?
    let group_name: String?

    var isDirectHttp: Bool {
        let t = source_type ?? "maccms_v10"
        return t == "maccms_v10" || t == "maccms_xml" || t == "tvbox_t4"
    }

    var displayGroup: String {
        let g = (group_name ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
        return g.isEmpty ? "默认分组" : g
    }
}

struct VodCategory: Codable, Identifiable, Hashable {
    let type_id: String
    let type_name: String
    var id: String { type_id }
}

struct VodItem: Codable, Identifiable, Hashable {
    let vod_id: String
    let vod_name: String
    let vod_pic: String
    let vod_remarks: String
    let type_name: String?
    let vod_year: String?
    let vod_area: String?
    let source_id: String
    let source_name: String

    var id: String { "\(source_id)_\(vod_id)" }
}

struct HomeBundle: Codable {
    let classes: [VodCategory]
    let items: [VodItem]
}

struct Episode: Codable, Identifiable, Hashable {
    let name: String
    let url: String
    var id: String { "\(name)|\(url)" }
}

struct PlayRoute: Codable, Identifiable, Hashable {
    let name: String
    let episodes: [Episode]
    var id: String { name }
}

struct VodDetail: Codable {
    let vod_id: String
    let vod_name: String
    let vod_pic: String
    let vod_remarks: String
    let vod_year: String
    let vod_area: String
    let vod_actor: String
    let vod_director: String
    let vod_content: String
    let source_id: String
    let source_name: String
    let routes: [PlayRoute]
}

struct SourceHealth: Codable, Identifiable {
    let source_id: String
    let source_name: String
    let ok: Bool
    let latency_ms: UInt64
    let count: Int
    let error: String?
    var id: String { source_id }
}

struct SearchResponse: Codable {
    let items: [VodItem]
    let sources: [SourceHealth]
}

struct ResolvedPlayResult: Codable {
    let url: String
    let headers: [String: String]?
    let needs_sniff: Bool?
    let errMsg: String?
}

struct RelayResult: Codable {
    let relay_url: String
}

struct LiveSource: Codable, Identifiable, Hashable {
    let id: String
    let name: String
    let url: String
    let ua: String?
    let enabled: Bool
}

struct LiveChannel: Codable, Identifiable, Hashable {
    let name: String
    let group: String
    let url: String
    let logo: String
    let ua: String?
    var id: String { "\(group)|\(name)|\(url)" }
}

struct HistoryRecord: Codable, Identifiable, Hashable {
    let key: String
    let vod_id: String
    let source_id: String
    let source_name: String
    let vod_name: String
    let vod_pic: String
    let route_name: String
    let episode_index: Int
    let episode_name: String
    let play_url: String
    let position_secs: Double
    let duration_secs: Double
    let skip_intro_secs: Double
    let skip_outro_secs: Double
    let updated_at: Int64
    var id: String { key }
}

struct FavoriteRecord: Codable, Identifiable, Hashable {
    let key: String
    let vod_id: String
    let source_id: String
    let source_name: String
    let vod_name: String
    let vod_pic: String
    let vod_remarks: String
    let added_at: Int64
    var id: String { key }
}

struct ImportSubscriptionResult: Codable {
    let source_count: Int
    let live_count: Int
    let parse_count: Int
    let spider_jar_count: Int?
    let spider_js_count: Int?
    let spider_py_count: Int?
}

struct BackupExportResult: Codable {
    let filename: String
    let content: String
}

struct LogsExportResult: Codable {
    let content: String
}

// MARK: - Unified Dark & Neon Theme System (Synced across Video & Music)

enum SolisThemeId: String, CaseIterable, Identifiable {
    case obsidian = "obsidian"
    case cyberNeon = "cyber_neon"
    case phantomNeon = "phantom_neon"
    case emeraldNight = "emerald_night"
    case crimsonShadow = "crimson_shadow"
    case pureOled = "pure_oled"

    var id: String { rawValue }

    var title: String {
        switch self {
        case .obsidian: return "曜影暗黑"
        case .cyberNeon: return "赛博霓虹"
        case .phantomNeon: return "幻夜霓虹"
        case .emeraldNight: return "暗夜翡翠"
        case .crimsonShadow: return "绯红暗影"
        case .pureOled: return "纯黑极夜"
        }
    }

    var background: Color {
        switch self {
        case .obsidian: return Color(hex: 0x0B0E14)
        case .cyberNeon: return Color(hex: 0x070B16)
        case .phantomNeon: return Color(hex: 0x0D0718)
        case .emeraldNight: return Color(hex: 0x061210)
        case .crimsonShadow: return Color(hex: 0x13080C)
        case .pureOled: return Color(hex: 0x000000)
        }
    }

    var surface: Color {
        switch self {
        case .obsidian: return Color(hex: 0x151B26)
        case .cyberNeon: return Color(hex: 0x10182E)
        case .phantomNeon: return Color(hex: 0x19102D)
        case .emeraldNight: return Color(hex: 0x0E221D)
        case .crimsonShadow: return Color(hex: 0x221118)
        case .pureOled: return Color(hex: 0x101014)
        }
    }

    var accent: Color {
        switch self {
        case .obsidian: return Color(hex: 0xF59E0B)
        case .cyberNeon: return Color(hex: 0x00F0FF)
        case .phantomNeon: return Color(hex: 0xD946EF)
        case .emeraldNight: return Color(hex: 0x10B981)
        case .crimsonShadow: return Color(hex: 0xFB7185)
        case .pureOled: return Color(hex: 0x38BDF8)
        }
    }

    var secondaryAccent: Color {
        switch self {
        case .obsidian: return Color(hex: 0xFBBF24)
        case .cyberNeon: return Color(hex: 0xFF2E93)
        case .phantomNeon: return Color(hex: 0x38BDF8)
        case .emeraldNight: return Color(hex: 0x34D399)
        case .crimsonShadow: return Color(hex: 0xF43F5E)
        case .pureOled: return Color(hex: 0x818CF8)
        }
    }
}

extension Color {
    init(hex: UInt32, alpha: Double = 1.0) {
        let r = Double((hex >> 16) & 0xFF) / 255.0
        let g = Double((hex >> 8) & 0xFF) / 255.0
        let b = Double(hex & 0xFF) / 255.0
        self.init(.sRGB, red: r, green: g, blue: b, opacity: alpha)
    }
}

enum ExternalPlayerOption: String, CaseIterable, Identifiable {
    case builtin = "builtin"
    case infuse = "infuse"
    case vidhub = "vidhub"
    case vlc = "vlc"
    case senplayer = "senplayer"
    case nplayer = "nplayer"

    var id: String { rawValue }

    var title: String {
        switch self {
        case .builtin: return "内置播放器"
        case .infuse: return "Infuse"
        case .vidhub: return "VidHub"
        case .vlc: return "VLC"
        case .senplayer: return "SenPlayer"
        case .nplayer: return "nPlayer"
        }
    }

    func launchURL(for streamURL: String, title: String) -> URL? {
        let encoded = streamURL.addingPercentEncoding(withAllowedCharacters: .urlQueryAllowed) ?? streamURL
        let encodedTitle = title.addingPercentEncoding(withAllowedCharacters: .urlQueryAllowed) ?? title
        switch self {
        case .builtin:
            return nil
        case .infuse:
            return URL(string: "infuse://x-callback-url/play?url=\(encoded)")
        case .vidhub:
            return URL(string: "vidhub://x-callback-url/open?url=\(encoded)")
        case .vlc:
            return URL(string: "vlc-x-callback://x-callback-url/stream?url=\(encoded)")
        case .senplayer:
            return URL(string: "senplayer://x-callback-url/play?url=\(encoded)&title=\(encodedTitle)")
        case .nplayer:
            if streamURL.lowercased().hasPrefix("https://") {
                return URL(string: "nplayer-\(streamURL)")
            } else if streamURL.lowercased().hasPrefix("http://") {
                return URL(string: "nplayer-\(streamURL)")
            }
            return URL(string: "nplayer-http://\(streamURL)")
        }
    }
}

// MARK: - Central Reactive AppStore

@MainActor
final class AppStore: ObservableObject {
    @AppStorage("solis_ios_theme") var themeRaw: String = SolisThemeId.obsidian.rawValue
    @AppStorage("solis_ios_external_player") var externalPlayerRaw: String = ExternalPlayerOption.builtin.rawValue
    @AppStorage("solis_ios_active_source_id") var activeSourceId: String = ""

    @Published var isReady = false
    @Published var sources: [SourceSite] = []
    @Published var lives: [LiveSource] = []
    @Published var history: [HistoryRecord] = []
    @Published var favorites: [FavoriteRecord] = []
    @Published var driveCookies: [String: String] = [:]

    @Published var homeClasses: [VodCategory] = []
    @Published var homeItems: [VodItem] = []
    @Published var selectedCategoryId: String = ""
    @Published var homePage: Int = 1
    @Published var isLoadingHome = false
    @Published var homeError: String?

    @Published var pendingSearchKeyword: String?
    @Published var selectedTab: Int = 0
    @Published var toastMessage: String?

    var theme: SolisThemeId {
        get { SolisThemeId(rawValue: themeRaw) ?? .obsidian }
        set {
            themeRaw = newValue.rawValue
            objectWillChange.send()
        }
    }

    var externalPlayer: ExternalPlayerOption {
        get { ExternalPlayerOption(rawValue: externalPlayerRaw) ?? .builtin }
        set {
            externalPlayerRaw = newValue.rawValue
            objectWillChange.send()
        }
    }

    // iOS currently has no JVM / Python spider bridge. Never auto-select an
    // unsupported spider source as the home source; doing so makes the whole
    // home screen fail with "no bridge registered for runtime kind 'jvm'".
    var activeSource: SourceSite? {
        if let found = sources.first(where: {
            $0.id == activeSourceId && $0.enabled && $0.isDirectHttp
        }) {
            return found
        }
        return sources.first(where: { $0.enabled && $0.isDirectHttp })
    }

    var directHttpSources: [SourceSite] {
        sources.filter { $0.enabled && $0.isDirectHttp }
    }

    func showToast(_ message: String) {
        toastMessage = message
        Task {
            try? await Task.sleep(nanoseconds: 2_600_000_000)
            if self.toastMessage == message {
                self.toastMessage = nil
            }
        }
    }

    func bootstrap() async {
        do {
            try await SolisBridge.shared.initialize()
            isReady = true
            await refreshAllMetadata()
            await loadHome(resetPage: true)
        } catch {
            homeError = "内核启动失败：\(error.localizedDescription)"
        }
    }

    func refreshAllMetadata() async {
        if let s = try? await SolisBridge.shared.call([SourceSite].self, method: "list_sources") {
            sources = s
            if let selected = s.first(where: {
                $0.id == activeSourceId && $0.enabled && $0.isDirectHttp
            }) {
                activeSourceId = selected.id
            } else {
                activeSourceId = s.first(where: { $0.enabled && $0.isDirectHttp })?.id ?? ""
            }
        }
        if let l = try? await SolisBridge.shared.call([LiveSource].self, method: "list_lives") {
            lives = l
        }
        if let h = try? await SolisBridge.shared.call([HistoryRecord].self, method: "list_history") {
            history = h
        }
        if let f = try? await SolisBridge.shared.call([FavoriteRecord].self, method: "list_favorites") {
            favorites = f
        }
        if let c = try? await SolisBridge.shared.call([String: String].self, method: "get_drive_cookies") {
            driveCookies = c
        }
    }

    func loadHome(resetPage: Bool = true) async {
        guard let src = activeSource else {
            homeClasses = []
            homeItems = []
            let enabledCount = sources.filter(\.enabled).count
            homeError = enabledCount == 0
                ? "请先导入影视订阅源。"
                : "当前订阅主要包含 JAR / Guard（Java Spider）源。此 iOS 版本尚未提供 JVM Bridge，暂时无法运行这些源。请切换到 MacCMS / T4（HTTP）源。"
            return
        }
        if resetPage {
            homePage = 1
            selectedCategoryId = ""
        }
        isLoadingHome = true
        homeError = nil
        defer { isLoadingHome = false }

        do {
            if selectedCategoryId.isEmpty {
                let bundle = try await SolisBridge.shared.call(
                    HomeBundle.self,
                    method: "cms_home_bundle",
                    payload: ["source_id": src.id, "page": homePage]
                )
                homeClasses = bundle.classes
                if homePage == 1 {
                    homeItems = bundle.items
                } else {
                    homeItems.append(contentsOf: bundle.items)
                }
            } else {
                let items = try await SolisBridge.shared.call(
                    [VodItem].self,
                    method: "cms_category",
                    payload: [
                        "source_id": src.id,
                        "type_id": selectedCategoryId,
                        "page": homePage
                    ]
                )
                if homePage == 1 {
                    homeItems = items
                } else {
                    homeItems.append(contentsOf: items)
                }
            }
        } catch {
            homeError = error.localizedDescription
        }
    }

    func importSubscription(url: String, name: String?) async throws -> ImportSubscriptionResult {
        var payload: [String: Any] = ["input": url.trimmingCharacters(in: .whitespacesAndNewlines)]
        if let name, !name.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
            payload["custom_name"] = name.trimmingCharacters(in: .whitespacesAndNewlines)
        }
        let res = try await SolisBridge.shared.call(ImportSubscriptionResult.self, method: "import_subscription", payload: payload)
        await refreshAllMetadata()
        await loadHome(resetPage: true)
        return res
    }

    func jumpToSearch(keyword: String) {
        pendingSearchKeyword = keyword
        selectedTab = 1
    }
}
