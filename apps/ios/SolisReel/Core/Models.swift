import Foundation

// MARK: - Core models (mirror of solis-core JSON shapes)

struct SourceSite: Codable, Identifiable, Hashable {
    var id: String
    var name: String
    var api: String
    var enabled: Bool
    var avgLatencyMs: UInt64
    var failureCount: UInt32
    var lastOkAt: Int64?
    var sourceType: String
    var ext: String?
    var jarUrl: String?
    var jarMd5: String?
    var searchable: Bool
    var quickSearch: Bool
    var baseUrl: String?
    var groupName: String?

    enum CodingKeys: String, CodingKey {
        case id, name, api, enabled, ext
        case avgLatencyMs = "avg_latency_ms"
        case failureCount = "failure_count"
        case lastOkAt = "last_ok_at"
        case sourceType = "source_type"
        case jarUrl = "jar_url"
        case jarMd5 = "jar_md5"
        case searchable
        case quickSearch = "quick_search"
        case baseUrl = "base_url"
        case groupName = "group_name"
    }

    var isDirectHttp: Bool {
        ["maccms_v10", "maccms_xml", "tvbox_t4"].contains(sourceType)
    }
}

struct VodItem: Codable, Identifiable, Hashable {
    var id: String { "\(sourceId)::\(vodId)" }
    var vodId: String
    var vodName: String
    var vodPic: String
    var vodRemarks: String
    var typeName: String
    var vodYear: String
    var vodArea: String
    var sourceId: String
    var sourceName: String
    var action: String
    var vodTag: String
    var latencyMs: UInt64

    enum CodingKeys: String, CodingKey {
        case vodId = "vod_id"
        case vodName = "vod_name"
        case vodPic = "vod_pic"
        case vodRemarks = "vod_remarks"
        case typeName = "type_name"
        case vodYear = "vod_year"
        case vodArea = "vod_area"
        case sourceId = "source_id"
        case sourceName = "source_name"
        case action
        case vodTag = "vod_tag"
        case latencyMs = "latency_ms"
    }
}

struct Episode: Codable, Hashable {
    var name: String
    var url: String
}

struct PlayRoute: Codable, Hashable {
    var name: String
    var episodes: [Episode]
}

struct VodDetail: Codable {
    var vodId: String
    var vodName: String
    var vodPic: String
    var vodRemarks: String
    var vodYear: String
    var vodArea: String
    var vodActor: String
    var vodDirector: String
    var vodContent: String
    var sourceId: String
    var sourceName: String
    var routes: [PlayRoute]
    var toast: String?

    enum CodingKeys: String, CodingKey {
        case vodId = "vod_id"
        case vodName = "vod_name"
        case vodPic = "vod_pic"
        case vodRemarks = "vod_remarks"
        case vodYear = "vod_year"
        case vodArea = "vod_area"
        case vodActor = "vod_actor"
        case vodDirector = "vod_director"
        case vodContent = "vod_content"
        case sourceId = "source_id"
        case sourceName = "source_name"
        case routes, toast
    }
}

struct HistoryRecord: Codable, Identifiable, Hashable {
    var id: String { key }
    var key: String
    var vodId: String
    var sourceId: String
    var sourceName: String
    var vodName: String
    var vodPic: String
    var routeName: String
    var episodeIndex: Int
    var episodeName: String
    var playUrl: String
    var positionSecs: Double
    var durationSecs: Double
    var updatedAt: Int64

    enum CodingKeys: String, CodingKey {
        case key
        case vodId = "vod_id"
        case sourceId = "source_id"
        case sourceName = "source_name"
        case vodName = "vod_name"
        case vodPic = "vod_pic"
        case routeName = "route_name"
        case episodeIndex = "episode_index"
        case episodeName = "episode_name"
        case playUrl = "play_url"
        case positionSecs = "position_secs"
        case durationSecs = "duration_secs"
        case updatedAt = "updated_at"
    }
}

struct FavoriteRecord: Codable, Identifiable, Hashable {
    var id: String { key }
    var key: String
    var vodId: String
    var sourceId: String
    var sourceName: String
    var vodName: String
    var vodPic: String
    var vodRemarks: String
    var addedAt: Int64

    enum CodingKeys: String, CodingKey {
        case key
        case vodId = "vod_id"
        case sourceId = "source_id"
        case sourceName = "source_name"
        case vodName = "vod_name"
        case vodPic = "vod_pic"
        case vodRemarks = "vod_remarks"
        case addedAt = "added_at"
    }
}

struct AppSettings: Codable {
    var theme: String
    var defaultVolume: Double
    var defaultSpeed: Double
    var skipIntroSecs: Double
    var skipOutroSecs: Double
    var autoNext: Bool
    var searchTimeoutSecs: UInt64
    var fontScale: UInt32
    var posterColumns: UInt32
    var autoResume: Bool

    enum CodingKeys: String, CodingKey {
        case theme
        case defaultVolume = "default_volume"
        case defaultSpeed = "default_speed"
        case skipIntroSecs = "skip_intro_secs"
        case skipOutroSecs = "skip_outro_secs"
        case autoNext = "auto_next"
        case searchTimeoutSecs = "search_timeout_secs"
        case fontScale = "font_scale"
        case posterColumns = "poster_columns"
        case autoResume = "auto_resume"
    }

    static let `default` = AppSettings(
        theme: "dark",
        defaultVolume: 100,
        defaultSpeed: 1.0,
        skipIntroSecs: 0,
        skipOutroSecs: 0,
        autoNext: true,
        searchTimeoutSecs: 6,
        fontScale: 100,
        posterColumns: 3,
        autoResume: true
    )
}

struct SearchResponse: Codable {
    var items: [VodItem]
    var sources: [SourceHealth]
}

struct SourceHealth: Codable, Identifiable {
    var id: String { sourceId }
    var sourceId: String
    var sourceName: String
    var ok: Bool
    var latencyMs: UInt64
    var count: Int
    var error: String?

    enum CodingKeys: String, CodingKey {
        case sourceId = "source_id"
        case sourceName = "source_name"
        case ok
        case latencyMs = "latency_ms"
        case count, error
    }
}

struct ResolvedStream: Codable {
    var url: String
    var headers: [String: String]
}
