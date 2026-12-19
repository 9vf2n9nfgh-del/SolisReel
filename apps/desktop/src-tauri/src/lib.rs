pub mod mpv_host;
mod drive_login;
mod runtime_host;
mod sniffer;

use anyhow::Result;
use chrono::Utc;
use mpv_host::{download_latest_libmpv, EngineStatus, MpvHost};
use raw_window_handle::{HasWindowHandle, RawWindowHandle};
use serde::{Deserialize, Serialize};
use solis_core::{
    cms, quark, AppSettings, FavoriteRecord, HistoryRecord, HomeFeed, ImportSummary, LiveChannel,
    LiveSource, ParseEndpoint, PlayerTelemetry, QuarkAccountInfo, QuarkDirResponse, SearchResponse,
    SolisCore, SourceSite, VodDetail, VodItem,
};
use std::collections::HashMap;
use std::path::PathBuf;
use std::sync::Arc;
use tauri::{Emitter, Manager, State};
use tokio::sync::RwLock;

fn unescape_xml_entities(raw: &str) -> String {
    raw.replace("&amp;", "&")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&quot;", "\"")
        .replace("&#39;", "'")
        .replace("&apos;", "'")
}

fn extract_tag_inner(block: &str, tag: &str) -> Option<String> {
    let open = format!("<{tag}>");
    let start = block.find(&open)? + open.len();
    let close = format!("</{tag}>");
    let end = block[start..].find(&close)? + start;
    Some(block[start..end].trim().to_string())
}

fn extract_dash_mpd_tracks(xml: &str) -> Option<(String, Option<String>)> {
    let mut best_video: Option<(u8, String)> = None;
    let mut best_audio: Option<String> = None;

    for raw_block in xml.split("<AdaptationSet").skip(1) {
        let lower = raw_block.to_ascii_lowercase();
        let is_video = lower.contains("contenttype=\"video\"") || lower.contains("mimetype=\"video/");
        let is_audio = lower.contains("contenttype=\"audio\"") || lower_block_is_audio(&lower);
        let Some(base_raw) = extract_tag_inner(raw_block, "BaseURL") else {
            continue;
        };
        let url = unescape_xml_entities(&base_raw).trim().to_string();
        if !url.starts_with("http://") && !url.starts_with("https://") {
            continue;
        }
        if is_video {
            let prio = if lower.contains("codecs=\"avc1") {
                3
            } else if lower.contains("codecs=\"hvc1") || lower.contains("codecs=\"hev1") {
                2
            } else {
                1
            };
            if best_video.as_ref().map(|(p, _)| prio > *p).unwrap_or(true) {
                best_video = Some((prio, url));
            }
        } else if is_audio && best_audio.is_none() {
            best_audio = Some(url);
        }
    }

    best_video.map(|(_, v)| (v, best_audio))
}

fn lower_block_is_audio(lower: &str) -> bool {
    lower.contains("contenttype=\"audio\"") || lower.contains("mimetype=\"audio/")
}

fn base64_decode_bytes(input: &str) -> Option<Vec<u8>> {
    fn val(b: u8) -> Option<u8> {
        match b {
            b'A'..=b'Z' => Some(b - b'A'),
            b'a'..=b'z' => Some(b - b'a' + 26),
            b'0'..=b'9' => Some(b - b'0' + 52),
            b'+' | b'-' => Some(62),
            b'/' | b'_' => Some(63),
            _ => None,
        }
    }
    let clean: Vec<u8> = input
        .bytes()
        .filter(|b| !b.is_ascii_whitespace())
        .collect();
    let mut out = Vec::with_capacity((clean.len() * 3) / 4);
    let mut buf: u32 = 0;
    let mut bits: u8 = 0;
    for b in clean {
        if b == b'=' {
            break;
        }
        let v = val(b)?;
        buf = (buf << 6) | (v as u32);
        bits += 6;
        if bits >= 8 {
            bits -= 8;
            out.push(((buf >> bits) & 0xFF) as u8);
        }
    }
    Some(out)
}

fn base64_encode_bytes(data: &[u8]) -> String {
    const TABLE: &[u8; 64] = b"ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/";
    let mut out = String::with_capacity(((data.len() + 2) / 3) * 4);
    for chunk in data.chunks(3) {
        let b0 = chunk[0] as usize;
        let b1 = if chunk.len() > 1 { chunk[1] as usize } else { 0 };
        let b2 = if chunk.len() > 2 { chunk[2] as usize } else { 0 };
        out.push(TABLE[(b0 >> 2) & 0x3F] as char);
        out.push(TABLE[((b0 & 0x03) << 4) | ((b1 >> 4) & 0x0F)] as char);
        if chunk.len() > 1 {
            out.push(TABLE[((b1 & 0x0F) << 2) | ((b2 >> 6) & 0x03)] as char);
        } else {
            out.push('=');
        }
        if chunk.len() > 2 {
            out.push(TABLE[b2 & 0x3F] as char);
        } else {
            out.push('=');
        }
    }
    out
}

fn percent_decode_component(raw: &str) -> String {
    let bytes = raw.as_bytes();
    let mut out = Vec::with_capacity(bytes.len());
    let mut i = 0;
    while i < bytes.len() {
        if bytes[i] == b'%' && i + 2 < bytes.len() {
            if let (Some(h), Some(l)) = (
                (bytes[i + 1] as char).to_digit(16),
                (bytes[i + 2] as char).to_digit(16),
            ) {
                out.push(((h << 4) | l) as u8);
                i += 3;
                continue;
            }
        }
        out.push(bytes[i]);
        i += 1;
    }
    String::from_utf8_lossy(&out).to_string()
}

fn decode_bytedance_spade_a(spade_a: &str) -> Option<String> {
    let raw = base64_decode_bytes(spade_a)?;
    if raw.len() < 6 {
        return None;
    }
    let pad = ((raw[0] ^ raw[1] ^ raw[2]) as i32) - 48;
    if pad < 0 || (1 + pad as usize) >= raw.len() {
        return None;
    }
    let inner = &raw[1..raw.len() - (pad as usize)];
    let mut buf = Vec::with_capacity(2 + inner.len());
    buf.push(0xFA);
    buf.push(0x55);
    buf.extend_from_slice(inner);
    let mut out = Vec::with_capacity(inner.len());
    for i in 0..inner.len() {
        let mut v = (buf[i] ^ buf[i + 2]) as i32 - (i.count_ones() as i32) - 0x15;
        while v < 0 {
            v += 0xFF;
        }
        out.push(v as u8);
    }
    let dec = String::from_utf8(out).ok()?;
    let candidate = if dec.len() == 34 && dec.starts_with('1') && dec.ends_with('1') {
        &dec[1..33]
    } else if dec.len() > 32 && pad == 2 {
        &dec[1..33]
    } else if dec.len() >= 32 {
        &dec[..32]
    } else {
        return None;
    };
    if candidate.len() == 32 && candidate.bytes().all(|b| b.is_ascii_hexdigit()) {
        Some(candidate.to_ascii_lowercase())
    } else {
        None
    }
}

fn parse_hongguo_proxy_url(url: &str) -> Option<(String, String)> {
    let lower = url.to_ascii_lowercase();
    if !lower.contains("/hongguo?") {
        return None;
    }
    let query = url.split_once('?')?.1.split('#').next()?;
    let mut src_url: Option<String> = None;
    let mut spade_a: Option<String> = None;
    for pair in query.split('&') {
        let Some((k, v)) = pair.split_once('=') else {
            continue;
        };
        if k == "src" {
            src_url = Some(percent_decode_component(v));
        } else if k == "spade_a" {
            spade_a = Some(percent_decode_component(v));
        }
    }
    let src = src_url?;
    if !src.starts_with("http://") && !src.starts_with("https://") {
        return None;
    }
    let key_hex = decode_bytedance_spade_a(&spade_a?)?;
    Some((src, key_hex))
}

fn extract_m3u8_proxy_inner_url(url: &str) -> Option<String> {
    let lower = url.to_ascii_lowercase();
    if !lower.contains("/proxy") || !lower.contains("do=m3u8") {
        return None;
    }
    let parsed = tauri::Url::parse(url).ok()?;
    for (k, v) in parsed.query_pairs() {
        if k.eq_ignore_ascii_case("url") {
            let trimmed = v.trim();
            if trimmed.starts_with("http://") || trimmed.starts_with("https://") {
                return Some(solis_core::relay::encode_non_ascii_url(trimmed));
            }
        }
    }
    None
}

fn unwrap_local_spider_proxy_url(url: &str) -> Option<(String, HashMap<String, String>)> {
    let lower = url.to_ascii_lowercase();
    let http_prefix = concat!("http", "://");
    let https_prefix = concat!("https", "://");
    if !(lower.starts_with(&format!("{http_prefix}127.0.0.1:"))
        || lower.starts_with(&format!("{http_prefix}localhost:")))
    {
        return None;
    }
    let path_part = lower.split('?').next().unwrap_or("");
    if path_part.contains("hongguo") || path_part.contains("stream") || !lower.contains("url=") {
        return None;
    }
    let query = url.split_once('?')?.1.split('#').next()?;
    let is_dead_android_port = lower.contains(":6677/") || lower.contains(":5266/");
    let mut do_param: Option<String> = None;
    let mut target_url: Option<String> = None;
    let mut headers = HashMap::new();
    for pair in query.split('&') {
        let Some((k, v)) = pair.split_once('=') else {
            continue;
        };
        if k.eq_ignore_ascii_case("do") {
            do_param = Some(percent_decode_component(v).trim().to_ascii_lowercase());
        } else if k == "url" {
            let decoded = percent_decode_component(v).trim().to_string();
            if decoded.starts_with(http_prefix) || decoded.starts_with(https_prefix) {
                target_url = Some(decoded);
            }
        } else if k == "header" || k == "headers" {
            let decoded = percent_decode_component(v);
            if let Ok(serde_json::Value::Object(map)) =
                serde_json::from_str::<serde_json::Value>(decoded.trim())
            {
                for (hk, hv) in map {
                    if let Some(s) = hv.as_str() {
                        let sv = s.trim();
                        if !sv.is_empty() {
                            headers.insert(hk, sv.to_string());
                        }
                    }
                }
            }
        }
    }
    // 禁止拆包蜘蛛自定义功能代理（如 do=hxq / do=m3u8 等动态防盗链签名或解密代理），
    // 仅在死端口（6677/5266）或纯直链转发（无 do 或 do=proxy/down/download）时拆包
    if !is_dead_android_port {
        if let Some(ref d) = do_param {
            if !d.is_empty() && !matches!(d.as_str(), "proxy" | "down" | "download" | "redirect") {
                return None;
            }
        }
    }
    Some((target_url?, headers))
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct PlayRequest {
    pub key: String,
    pub vod_id: String,
    pub source_id: String,
    pub source_name: String,
    pub vod_name: String,
    #[serde(default)]
    pub vod_pic: String,
    #[serde(default)]
    pub route_name: String,
    #[serde(default)]
    pub episode_index: usize,
    #[serde(default)]
    pub episode_name: String,
    pub url: String,
    #[serde(default)]
    pub start_pos_secs: f64,
    #[serde(default)]
    pub skip_intro_secs: f64,
    #[serde(default)]
    pub skip_outro_secs: f64,
    #[serde(default)]
    pub is_quark: bool,
    #[serde(default)]
    pub quark_fid: Option<String>,
    #[serde(default)]
    pub custom_headers: HashMap<String, String>,
    #[serde(default)]
    pub use_relay: bool,
    #[serde(default)]
    pub incognito: bool,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct PlayResponse {
    pub relay_url: String,
    pub start_pos_secs: f64,
    pub effective_url: String,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
#[serde(default)]
pub struct DesktopWindowPrefs {
    /// "remember" (记忆上次大小) | "custom" (固定自定义宽高) | "maximized" (启动时最大化)
    pub mode: String,
    pub width: u32,
    pub height: u32,
    pub maximized: bool,
}

impl Default for DesktopWindowPrefs {
    fn default() -> Self {
        Self {
            mode: "remember".to_string(),
            width: 1360,
            height: 840,
            maximized: false,
        }
    }
}

fn normalize_desktop_window_prefs(mut prefs: DesktopWindowPrefs) -> DesktopWindowPrefs {
    let mode = prefs.mode.trim().to_ascii_lowercase();
    prefs.mode = match mode.as_str() {
        "custom" => "custom".to_string(),
        "maximized" => "maximized".to_string(),
        _ => "remember".to_string(),
    };
    prefs.width = prefs.width.clamp(640, 7680);
    prefs.height = prefs.height.clamp(480, 4320);
    if prefs.mode == "custom" {
        prefs.maximized = false;
    } else if prefs.mode == "maximized" {
        prefs.maximized = true;
    }
    prefs
}

fn load_desktop_window_prefs(path: &std::path::Path) -> DesktopWindowPrefs {
    if let Ok(raw) = std::fs::read_to_string(path) {
        if let Ok(parsed) = serde_json::from_str::<DesktopWindowPrefs>(&raw) {
            return normalize_desktop_window_prefs(parsed);
        }
    }
    DesktopWindowPrefs::default()
}

fn save_desktop_window_prefs_sync(path: &std::path::Path, prefs: &DesktopWindowPrefs) -> Result<()> {
    if let Some(parent) = path.parent() {
        std::fs::create_dir_all(parent)?;
    }
    let norm = normalize_desktop_window_prefs(prefs.clone());
    let json = serde_json::to_string_pretty(&norm)?;
    let tmp = path.with_extension("json.tmp");
    std::fs::write(&tmp, json.as_bytes())?;
    if path.exists() {
        let _ = std::fs::remove_file(path);
    }
    std::fs::rename(&tmp, path)?;
    Ok(())
}

fn compute_logical_size(
    phys: tauri::Result<tauri::PhysicalSize<u32>>,
    scale: tauri::Result<f64>,
) -> Option<(u32, u32)> {
    let phys = phys.ok()?;
    let scale = scale.unwrap_or(1.0).max(0.5);
    let w = ((phys.width as f64) / scale).round() as u32;
    let h = ((phys.height as f64) / scale).round() as u32;
    if w >= 320 && h >= 240 {
        Some((w.clamp(640, 7680), h.clamp(480, 4320)))
    } else {
        None
    }
}

fn apply_desktop_window_prefs(window: &tauri::WebviewWindow, prefs: &DesktopWindowPrefs, center_if_resized: bool) {
    if window.is_fullscreen().unwrap_or(false) {
        return;
    }
    let norm = normalize_desktop_window_prefs(prefs.clone());
    if norm.mode == "maximized" || (norm.mode == "remember" && norm.maximized) {
        let _ = window.maximize();
        return;
    }
    if window.is_maximized().unwrap_or(false) {
        let _ = window.unmaximize();
    }
    let _ = window.set_size(tauri::LogicalSize::new(norm.width as f64, norm.height as f64));
    if center_if_resized {
        let _ = window.center();
    }
}

pub struct AppState {
    pub core: Arc<SolisCore>,
    pub mpv: Arc<MpvHost>,
    pub active_session: Arc<RwLock<Option<HistoryRecord>>>,
    pub embedded_hwnd: Arc<RwLock<Option<isize>>>,
    pub runtime_host: Arc<runtime_host::RuntimeHost>,
    pub sniffer: Arc<sniffer::SnifferState>,
    pub window_prefs_path: PathBuf,
    pub window_prefs: std::sync::Mutex<DesktopWindowPrefs>,
    pub window_resize_seq: std::sync::atomic::AtomicU64,
    pub startup_instant: std::time::Instant,
}

/// 数据文件路径：exe 同目录存在 portable.flag 时走便携模式，否则走 %APPDATA%/SolisReel/data.json
pub fn resolve_store_path() -> PathBuf {
    if let Ok(exe) = std::env::current_exe() {
        if let Some(dir) = exe.parent() {
            if dir.join("portable.flag").exists() {
                return dir.join("solis_data").join("data.json");
            }
        }
    }
    dirs::config_dir()
        .unwrap_or_else(|| PathBuf::from("."))
        .join("SolisReel")
        .join("data.json")
}

async fn flush_active_history(state: &AppState) {
    let mut active_guard = state.active_session.write().await;
    let Some(mut rec) = active_guard.clone() else {
        return;
    };
    let relay_stats = state.core.relay.stats().await;
    let tel = state.mpv.read_telemetry(
        relay_stats.speed_mbps,
        relay_stats.prefetch_hits,
        relay_stats.active,
    );
    if tel.time_pos > 0.5 {
        rec.position_secs = tel.time_pos;
    }
    if tel.duration > 1.0 {
        rec.duration_secs = tel.duration;
    }
    rec.updated_at = Utc::now().timestamp();
    *active_guard = Some(rec.clone());
    drop(active_guard);

    let _ = state.core.store.upsert_history(rec).await;
}

// ---------- 引擎与窗口控制 Commands ----------

#[tauri::command]
async fn get_engine_status(state: State<'_, AppState>) -> Result<EngineStatus, String> {
    Ok(state.mpv.status())
}

#[tauri::command]
async fn reload_mpv_engine(state: State<'_, AppState>) -> Result<EngineStatus, String> {
    let settings = state.core.store.get_settings().await;
    state.mpv.reload(Some(settings)).map_err(|e| e.to_string())
}

#[tauri::command]
async fn download_libmpv(
    app: tauri::AppHandle,
    state: State<'_, AppState>,
) -> Result<EngineStatus, String> {
    let target_dir = MpvHost::expected_dll_dir();
    let app_emit = app.clone();
    download_latest_libmpv(&target_dir, |prog| {
        let _ = app_emit.emit("mpv-download-progress", prog);
    })
    .await
    .map_err(|e| e.to_string())?;

    let settings = state.core.store.get_settings().await;
    state.mpv.reload(Some(settings)).map_err(|e| e.to_string())
}

#[tauri::command]
async fn player_set_viewport(
    window: tauri::WebviewWindow,
    x: i32,
    y: i32,
    w: i32,
    h: i32,
    visible: bool,
    hud_visible: Option<bool>,
) -> Result<(), String> {
    let (tx, rx) = tokio::sync::oneshot::channel();
    let win_handle = window.clone();
    let show_hud = hud_visible.unwrap_or(true);
    let _ = window.run_on_main_thread(move || {
        let state = win_handle.state::<AppState>();
        state.mpv.set_viewport(x, y, w, h, visible, show_hud);
        let _ = tx.send(());
    });
    let _ = rx.await;
    Ok(())
}

#[tauri::command]
async fn window_toggle_fullscreen(window: tauri::WebviewWindow) -> Result<bool, String> {
    let is_fs = window.is_fullscreen().map_err(|e| e.to_string())?;
    let next = !is_fs;
    window.set_fullscreen(next).map_err(|e| e.to_string())?;
    Ok(next)
}
#[tauri::command]
async fn window_set_fullscreen(window: tauri::WebviewWindow, fullscreen: bool) -> Result<bool, String> {
    window.set_fullscreen(fullscreen).map_err(|e| e.to_string())?;
    Ok(fullscreen)
}

#[tauri::command]
async fn trigger_boss_key(
    window: tauri::WebviewWindow,
    state: State<'_, AppState>,
) -> Result<(), String> {
    let _ = state.mpv.set_pause(true);
    let _ = window.minimize();
    Ok(())
}

#[derive(Debug, Clone, Serialize)]
struct CacheClearResult {
    deleted_files: u64,
    freed_bytes: u64,
}

fn clear_dir_contents(dir: &PathBuf) -> (u64, u64) {
    let mut files = 0u64;
    let mut bytes = 0u64;
    let Ok(entries) = std::fs::read_dir(dir) else {
        return (0, 0);
    };
    for entry in entries.flatten() {
        let path = entry.path();
        if path.is_dir() {
            let (f, b) = clear_dir_contents(&path);
            files += f;
            bytes += b;
            let _ = std::fs::remove_dir(&path);
        } else if path.is_file() {
            let sz = entry.metadata().map(|m| m.len()).unwrap_or(0);
            if std::fs::remove_file(&path).is_ok() {
                files += 1;
                bytes += sz;
            }
        }
    }
    (files, bytes)
}

#[tauri::command]
async fn clear_app_caches() -> Result<CacheClearResult, String> {
    let mut deleted_files = 0u64;
    let mut freed_bytes = 0u64;

    let tmp = std::env::temp_dir();
    let jvm_cache = tmp.join("solisreel-jvm-cache");
    if jvm_cache.exists() {
        let (f, b) = clear_dir_contents(&jvm_cache);
        deleted_files += f;
        freed_bytes += b;
    }

    if let Some(parent) = resolve_store_path().parent() {
        let jar_cache = parent.join("jar_cache");
        if jar_cache.exists() {
            let (f, b) = clear_dir_contents(&jar_cache);
            deleted_files += f;
            freed_bytes += b;
        }
    }

    Ok(CacheClearResult {
        deleted_files,
        freed_bytes,
    })
}

// ---------- 播放控制与遥测 Commands ----------

#[tauri::command]
async fn player_play(
    app: tauri::AppHandle,
    state: State<'_, AppState>,
    mut req: PlayRequest,
) -> Result<PlayResponse, String> {
    // 切集前先把上一集进度落盘并清理中继预读缓存
    flush_active_history(&state).await;

    // 针对 TVBox T4 源或官采网页地址执行自动直链解析
    if !req.is_quark {
        let sources = state.core.store.list_sources().await;
        let parses = state.core.store.list_parses().await;
        let mut resolved_via_parses = false;
        if let Some(src) = sources.iter().find(|s| s.id == req.source_id) {
            if src.source_type == "tvbox_t4" {
                if let Ok(resolved) =
                    cms::resolve_t4_play(&state.core.client, src, &req.route_name, &req.url).await
                {
                    req.url = resolved.url;
                    for (k, v) in resolved.headers {
                        req.custom_headers.entry(k).or_insert(v);
                    }
                }
            } else if src.is_spider() {
                if let Some(kind) = solis_core::SpiderRuntimeManager::kind_for_source_type(&src.source_type) {
                    let _ = state
                        .runtime_host
                        .ensure_runtime_running(kind, &state.core.spider, &state.core.client)
                        .await;
                }
                match state.core.spider.resolve_play(src, &req.route_name, &req.url).await {
                    Ok(resolved) => {
                        if !resolved.url.trim().is_empty() {
                            req.url = resolved.url;
                        }
                        for (k, v) in resolved.headers {
                            req.custom_headers.entry(k).or_insert(v);
                        }
                        if resolved.needs_sniff && (req.url.starts_with("http://") || req.url.starts_with("https://")) {
                            if !parses.is_empty() {
                                if let Some(parsed) =
                                    cms::resolve_via_parses_ex(&state.core.client, &parses, &req.url, true).await
                                {
                                    req.url = parsed.url;
                                    for (k, v) in parsed.headers {
                                        req.custom_headers.entry(k).or_insert(v);
                                    }
                                    resolved_via_parses = true;
                                }
                            }
                            if !resolved_via_parses {
                                let mut sniffed_ok = None;
                                let mut last_err = String::new();
                                let web_candidates = cms::build_web_parse_candidates(&parses, &req.url);
                                for cand in web_candidates {
                                    match state
                                        .sniffer
                                        .sniff_media_url(&app, &state.core.logs, &state.core.relay, &cand, 8)
                                        .await
                                    {
                                        Ok(s) => {
                                            sniffed_ok = Some(s);
                                            break;
                                        }
                                        Err(e) => {
                                            last_err = e.to_string();
                                        }
                                    }
                                }
                                if sniffed_ok.is_none() {
                                    match state
                                        .sniffer
                                        .sniff_media_url(&app, &state.core.logs, &state.core.relay, &req.url, 12)
                                        .await
                                    {
                                        Ok(s) => sniffed_ok = Some(s),
                                        Err(e) => last_err = e.to_string(),
                                    }
                                }
                                match sniffed_ok {
                                    Some(sniffed) => {
                                        req.url = sniffed.url;
                                        for (k, v) in sniffed.headers {
                                            req.custom_headers.entry(k).or_insert(v);
                                        }
                                        resolved_via_parses = true;
                                    }
                                    None => {
                                        return Err(format!("该线路网页嗅探未捕获到有效视频流，请切换其他线路或稍后重试 ({last_err})"));
                                    }
                                }
                            }
                        }
                    }
                    Err(err) => {
                        state.core.logs.push("warn", "player", format!("spider resolve_play failed ({}): {err}", src.name));
                        if !req.url.starts_with("http://") && !req.url.starts_with("https://") {
                            return Err(format!("蜘蛛/网盘解析播放地址失败: {err}"));
                        }
                    }
                }
            }
        }
        if !resolved_via_parses && !parses.is_empty() {
            if let Some(resolved) =
                cms::resolve_via_parses_ex(&state.core.client, &parses, &req.url, false).await
            {
                req.url = resolved.url;
                for (k, v) in resolved.headers {
                    req.custom_headers.entry(k).or_insert(v);
                }
            } else if cms::is_web_vip_url(&req.url) {
                for cand in cms::build_web_parse_candidates(&parses, &req.url) {
                    if let Ok(sniffed) = state
                        .sniffer
                        .sniff_media_url(&app, &state.core.logs, &state.core.relay, &cand, 8)
                        .await
                    {
                        req.url = sniffed.url;
                        for (k, v) in sniffed.headers {
                            req.custom_headers.entry(k).or_insert(v);
                        }
                        break;
                    }
                }
            }
        }
    }
    let lower_resolved = req.url.to_ascii_lowercase();
let prefix_127 = format!("http://{}:9978/proxy", "127.0.0.1");
let prefix_local = format!("http://{}:9978/proxy", "localhost");
if lower_resolved.starts_with("proxy://") || lower_resolved.starts_with(&prefix_127) || lower_resolved.starts_with(&prefix_local) { if let Some(bridge) = state.core.spider.get_bridge("jvm").or_else(|| state.core.spider.get_bridge("js")).or_else(|| state.core.spider.get_bridge("python")) { let bridge_base = bridge.trim_end_matches('/'); if !bridge_base.is_empty() { if lower_resolved.starts_with("proxy://") { let rest = req.url[8..].trim_start_matches('?').trim_start_matches('/'); req.url = if rest.is_empty() { format!("{}/proxy", bridge_base) } else { format!("{}/proxy?{}", bridge_base, rest) }; } else if lower_resolved.starts_with(&prefix_127) { req.url = format!("{}/proxy{}", bridge_base, &req.url[prefix_127.len()..]); } else if lower_resolved.starts_with(&prefix_local) { req.url = format!("{}/proxy{}", bridge_base, &req.url[prefix_local.len()..]); } } } }
let lower_final = req.url.to_ascii_lowercase();
if lower_final.contains("mpvideo") && lower_final.contains("qpic") && !req.custom_headers.keys().any(|k| k.eq_ignore_ascii_case("referer")) { req.custom_headers.insert("Referer".to_string(), format!("https://{}/", "mp.weixin.qq.com")); }

    let mut extra_audio_url: Option<String> = None;
    if lower_final.contains("type=mpd") || lower_final.contains(".mpd") {
        if let Ok(local_client) = reqwest::Client::builder()
            .no_proxy()
            .timeout(std::time::Duration::from_secs(12))
            .build()
        {
            if let Ok(resp) = local_client.get(&req.url).send().await {
                if let Ok(xml) = resp.text().await {
                    if let Some((video_url, audio_url)) = extract_dash_mpd_tracks(&xml) {
                        state.core.logs.push(
                            "info",
                            "player",
                            format!(
                                "resolved DASH MPD into direct video{} track",
                                if audio_url.is_some() { "+audio" } else { "" }
                            ),
                        );
                        req.url = video_url;
                        extra_audio_url = audio_url;
                        if req.url.to_ascii_lowercase().contains("bilivideo.com")
                            && !req.custom_headers.keys().any(|k| k.eq_ignore_ascii_case("referer"))
                        {
                            req.custom_headers
                                .insert("Referer".to_string(), "https://www.bilibili.com".to_string());
                        }
                    }
                }
            }
        }
    }
    
    let settings = state.core.store.get_settings().await;
    let effective_intro = if req.skip_intro_secs > 0.0 {
        req.skip_intro_secs
    } else {
        settings.skip_intro_secs
    };
    let effective_outro = if req.skip_outro_secs > 0.0 {
        req.skip_outro_secs
    } else {
        settings.skip_outro_secs
    };
    let mut resumed_pos = 0.0_f64;
    let mut prev_duration = 0.0_f64;
    if req.source_id != "live" && req.start_pos_secs <= 1.0 {
        let history_list = state.core.store.list_history().await;
        if let Some(saved) = history_list.iter().find(|h| {
            let same_item = (!req.key.is_empty() && h.key == req.key)
                || (req.quark_fid.is_some() && h.quark_fid == req.quark_fid)
                || (!req.url.is_empty() && h.play_url == req.url);
            if !same_item {
                return false;
            }
            h.episode_index == req.episode_index
                || (!req.episode_name.is_empty() && h.episode_name == req.episode_name)
                || (!req.url.is_empty() && h.play_url == req.url)
        }) {
            let not_finished = saved.duration_secs <= 1.0
                || saved.position_secs < (saved.duration_secs - 10.0).max(5.0);
            if saved.position_secs > 3.0 && not_finished {
                resumed_pos = saved.position_secs;
                prev_duration = saved.duration_secs;
            }
        }
    }
    let start_pos = if req.start_pos_secs > 1.0 {
        req.start_pos_secs
    } else if resumed_pos > 1.0 {
        resumed_pos.max(effective_intro)
    } else {
        effective_intro
    };

    // 直播流与 HLS(.m3u8) 不走 Range 分段中继，直接由 libmpv 原生跟随 302 与拉取分片；
    // 夸克直链及普通点播视频走本机 Axum 8MB+32MB 预读中继
    let mut decryption_key: Option<String> = None;
    let mut unwrapped_spider_proxy = false;
    if let Some((real_src, key_hex)) = parse_hongguo_proxy_url(&req.url) {
        state.core.logs.push(
            "info",
            "player",
            "resolved HongGuo CENC stream key via spade_a",
        );
        req.url = real_src;
        decryption_key = Some(key_hex);
    } else if let Some((real_url, proxy_headers)) = unwrap_local_spider_proxy_url(&req.url) {
        req.url = real_url;
        for (k, v) in proxy_headers {
            req.custom_headers.insert(k, v);
        }
        unwrapped_spider_proxy = true;
    }

    req.url = solis_core::relay::encode_non_ascii_url(&req.url);
    let lower_url = req.url.to_ascii_lowercase();
    let lower_ep = req.episode_name.to_ascii_lowercase();
    let is_live_or_hls = req.source_id == "live" || lower_url.contains(".m3u8") || lower_url.contains("do=m3u8") || lower_url.contains(".mpd") || lower_url.contains("type=mpd") || lower_url.contains("/live.") || lower_url.contains("live.php");
    let is_loopback = ["127.0.0.1", "localhost", "[::1]"].iter().any(|h| lower_url.starts_with(&format!("http://{h}")) || lower_url.starts_with(&format!("https://{h}")));
    let is_cloud_drive = req.is_quark || unwrapped_spider_proxy || ["quark", "ucweb", "pds.uc.cn", "drive.uc.cn", "uc.cn", "drive-pc", "alipan", "aliyundrive", "115cdn", "115", "189", "xunlei", "baidupcs", "123pan"].iter().any(|kw| lower_url.contains(kw));
    let is_iso_media = lower_url.contains(".iso") || lower_ep.contains(".iso");
    let is_vod_hls_candidate = req.source_id != "live"
        && (lower_url.contains(".m3u8")
            || lower_url.contains("do=m3u8")
            || lower_url.contains("do=hxq")
            || lower_url.contains("getm3u8"))
        && !lower_url.contains("/baidu_concat/")
        && !lower_url.contains("/range_proxy")
        && !lower_url.contains("/live.")
        && !lower_url.contains("live.php");
    let should_relay = !is_live_or_hls && !is_loopback && (is_iso_media || (is_cloud_drive && (req.use_relay || req.is_quark)));

    let mut used_local_relay = false;
    let playback_url = if should_relay {
        used_local_relay = true;
        state
            .core
            .relay
            .register_stream_with_hint(req.url.clone(), req.custom_headers.clone(), is_iso_media)
            .await
    } else if is_vod_hls_candidate {
        match state
            .core
            .relay
            .register_hls_stream(req.url.clone(), req.custom_headers.clone())
            .await
        {
            Ok(hls_url) => {
                used_local_relay = true;
                hls_url
            }
            Err(first_err) => {
                // 若蜘蛛内置 /proxy?do=m3u8&url=... 返回空或超时，自动拆包原始上游 M3U8 再次注册
                let mut fallback_url = None;
                if let Some(inner_url) = extract_m3u8_proxy_inner_url(&req.url) {
                    if let Ok(hls_url) = state
                        .core
                        .relay
                        .register_hls_stream(inner_url.clone(), req.custom_headers.clone())
                        .await
                    {
                        state.core.logs.push(
                            "info",
                            "player",
                            format!("unwrapped dead /proxy?do=m3u8 to local HLS prefetch ({first_err})"),
                        );
                        used_local_relay = true;
                        fallback_url = Some(hls_url);
                    }
                }
                if let Some(u) = fallback_url {
                    u
                } else {
                    state.core.relay.clear_session().await;
                    req.url.clone()
                }
            }
        }
    } else {
        state.core.relay.clear_session().await;
        req.url.clone()
    };

    let pass_headers = if used_local_relay {
        HashMap::new()
    } else {
        req.custom_headers.clone()
    };

    state
        .mpv
        .load_media_with_options(
            &playback_url,
            extra_audio_url.as_deref(),
            decryption_key.as_deref(),
            start_pos,
            &pass_headers,
        )
        .map_err(|e| e.to_string())?;

    if !req.incognito && req.source_id != "live" {
        let history = HistoryRecord {
            key: req.key,
            vod_id: req.vod_id,
            source_id: req.source_id,
            source_name: req.source_name,
            vod_name: req.vod_name,
            vod_pic: req.vod_pic,
            route_name: req.route_name,
            episode_index: req.episode_index,
            episode_name: req.episode_name,
            play_url: req.url.clone(),
            position_secs: start_pos,
            duration_secs: prev_duration,
            skip_intro_secs: effective_intro,
            skip_outro_secs: effective_outro,
            updated_at: Utc::now().timestamp(),
            is_quark: req.is_quark,
            quark_fid: req.quark_fid,
            custom_headers: req.custom_headers,
        };

        *state.active_session.write().await = Some(history.clone());
        let _ = state.core.store.upsert_history(history).await;
    } else {
        *state.active_session.write().await = None;
    }

    Ok(PlayResponse {
        relay_url: playback_url,
        start_pos_secs: start_pos,
        effective_url: req.url,
    })
}

#[tauri::command]
async fn player_stop(window: tauri::WebviewWindow, state: State<'_, AppState>) -> Result<(), String> {
    flush_active_history(&state).await;
    *state.active_session.write().await = None;
    state.mpv.stop();
    let win_handle = window.clone();
    let _ = window.run_on_main_thread(move || {
        let st = win_handle.state::<AppState>();
        st.mpv.set_viewport(0, 0, 1, 1, false, false);
    });
    state.core.relay.clear_session().await;
    Ok(())
}

#[tauri::command]
async fn player_toggle_pause(state: State<'_, AppState>) -> Result<bool, String> {
    state.mpv.toggle_pause().map_err(|e| e.to_string())
}

#[tauri::command]
async fn player_set_pause(state: State<'_, AppState>, paused: bool) -> Result<(), String> {
    state.mpv.set_pause(paused).map_err(|e| e.to_string())
}

#[tauri::command]
async fn player_seek(state: State<'_, AppState>, position: f64) -> Result<(), String> {
    state.mpv.seek_absolute(position).map_err(|e| e.to_string())
}

#[tauri::command]
async fn player_seek_relative(state: State<'_, AppState>, delta: f64) -> Result<(), String> {
    state.mpv.seek_relative(delta).map_err(|e| e.to_string())
}

#[tauri::command]
async fn player_set_volume(state: State<'_, AppState>, volume: f64) -> Result<f64, String> {
    let val = state.mpv.set_volume(volume).map_err(|e| e.to_string())?;
    let mut settings = state.core.store.get_settings().await;
    settings.default_volume = val;
    let _ = state.core.store.save_settings(settings).await;
    Ok(val)
}

#[tauri::command]
async fn player_set_speed(state: State<'_, AppState>, speed: f64) -> Result<f64, String> {
    let val = state.mpv.set_speed(speed).map_err(|e| e.to_string())?;
    let mut settings = state.core.store.get_settings().await;
    settings.default_speed = val;
    let _ = state.core.store.save_settings(settings).await;
    Ok(val)
}

#[tauri::command]
async fn player_set_interpolation(
    state: State<'_, AppState>,
    enabled: bool,
) -> Result<bool, String> {
    let val = state
        .mpv
        .set_interpolation(enabled)
        .map_err(|e| e.to_string())?;
    let mut settings = state.core.store.get_settings().await;
    settings.interpolation_240hz = val;
    let _ = state.core.store.save_settings(settings).await;
    Ok(val)
}

#[tauri::command]
async fn player_set_hwdec(state: State<'_, AppState>, hwdec: String) -> Result<String, String> {
    let val = state.mpv.set_hwdec(&hwdec).map_err(|e| e.to_string())?;
    let mut settings = state.core.store.get_settings().await;
    settings.hwdec = val.clone();
    let _ = state.core.store.save_settings(settings).await;
    Ok(val)
}

#[tauri::command]
async fn player_set_audio_track(state: State<'_, AppState>, aid: i64) -> Result<(), String> {
    state.mpv.set_audio_track(aid).map_err(|e| e.to_string())
}

#[tauri::command]
async fn player_set_subtitle_track(state: State<'_, AppState>, sid: i64) -> Result<(), String> {
    state.mpv.set_subtitle_track(sid).map_err(|e| e.to_string())
}

#[tauri::command]
async fn player_set_aspect_mode(state: State<'_, AppState>, mode: String) -> Result<String, String> {
    state.mpv.set_aspect_mode(&mode).map_err(|e| e.to_string())
}

#[tauri::command]
async fn player_load_external_subtitle(
    state: State<'_, AppState>,
    path: Option<String>,
) -> Result<Option<String>, String> {
    let picked = match path.filter(|s| !s.trim().is_empty()) {
        Some(p) => Some(p),
        None => pick_local_source_file(Some("subtitle".to_string())).await?,
    };
    let Some(file_path) = picked else {
        return Ok(None);
    };
    state
        .mpv
        .add_external_subtitle(&file_path)
        .map_err(|e| e.to_string())?;
    Ok(Some(file_path))
}

#[tauri::command]
async fn player_fetch_music_visuals(
    state: State<'_, AppState>,
    vod_name: String,
    episode_name: Option<String>,
    fallback_poster: Option<String>,
) -> Result<solis_core::media_extras::MusicVisualResult, String> {
    let res = solis_core::media_extras::fetch_music_visuals(
        &state.core.client,
        &vod_name,
        episode_name.as_deref().unwrap_or(""),
        fallback_poster.as_deref().unwrap_or(""),
    )
    .await;
    Ok(res)
}

#[tauri::command]
async fn player_fetch_danmaku(
    state: State<'_, AppState>,
    danmaku_url: Option<String>,
    title: String,
    episode_name: Option<String>,
) -> Result<solis_core::media_extras::DanmakuResult, String> {
    let res = solis_core::media_extras::fetch_danmaku(
        &state.core.client,
        danmaku_url.as_deref(),
        &title,
        episode_name.as_deref().unwrap_or(""),
        None,
    )
    .await
    .map_err(|e| e.to_string())?;
    if let Some(ass) = res.ass_path.as_deref() {
        let _ = state.mpv.add_external_subtitle(ass);
    }
    Ok(res)
}

#[tauri::command]
async fn subtitle_search_online(
    state: State<'_, AppState>,
    keyword: String,
) -> Result<Vec<solis_core::media_extras::OnlineSubtitleItem>, String> {
    solis_core::media_extras::search_online_subtitles(&state.core.client, &keyword)
        .await
        .map_err(|e| e.to_string())
}

#[tauri::command]
async fn subtitle_download_and_load(
    state: State<'_, AppState>,
    url: String,
) -> Result<String, String> {
    let path = solis_core::media_extras::download_online_subtitle(&state.core.client, &url, None)
        .await
        .map_err(|e| e.to_string())?;
    state
        .mpv
        .add_external_subtitle(&path)
        .map_err(|e| e.to_string())?;
    Ok(path)
}

#[tauri::command]
async fn dlna_discover(
    state: State<'_, AppState>,
) -> Result<Vec<solis_core::media_extras::DlnaDevice>, String> {
    solis_core::media_extras::dlna_discover(&state.core.client, 2200)
        .await
        .map_err(|e| e.to_string())
}

#[tauri::command]
async fn dlna_cast(
    state: State<'_, AppState>,
    control_url: String,
    media_url: String,
    title: String,
) -> Result<(), String> {
    solis_core::media_extras::dlna_cast(&state.core.client, &control_url, &media_url, &title)
        .await
        .map_err(|e| e.to_string())
}

#[tauri::command]
async fn open_in_external_player(
    state: State<'_, AppState>,
    url: String,
    custom_path: Option<String>,
) -> Result<String, String> {
    let target_url = url.trim().to_string();
    if target_url.is_empty() {
        return Err("当前没有可外部播放的流地址".to_string());
    }
    let settings = state.core.store.get_settings().await;
    let configured = custom_path
        .unwrap_or_else(|| settings.external_player_path.clone())
        .trim()
        .to_string();

    let mut candidates: Vec<PathBuf> = Vec::new();
    if !configured.is_empty() {
        candidates.push(PathBuf::from(&configured));
    }
    #[cfg(windows)]
    {
        for p in [
            r"C:\Program Files\DAUM\PotPlayer\PotPlayerMini64.exe",
            r"C:\Program Files (x86)\DAUM\PotPlayer\PotPlayerMini.exe",
            r"D:\Program Files\DAUM\PotPlayer\PotPlayerMini64.exe",
            r"C:\Program Files\VideoLAN\VLC\vlc.exe",
            r"C:\Program Files (x86)\VideoLAN\VLC\vlc.exe",
            r"C:\Program Files\MPC-HC\mpc-hc64.exe",
            r"C:\Program Files\mpv\mpv.exe",
        ] {
            candidates.push(PathBuf::from(p));
        }
    }

    let resolved = candidates
        .into_iter()
        .find(|p| p.is_file())
        .ok_or_else(|| {
            if configured.is_empty() {
                "未检测到本机 PotPlayer / VLC / mpv / MPC-HC，请在「设置 -> 播放设置」中指定外部播放器 .exe 路径".to_string()
            } else {
                format!("指定的外部播放器不存在: {configured}")
            }
        })?;

    let _ = state.mpv.set_pause(true);
    std::process::Command::new(&resolved)
        .arg(&target_url)
        .spawn()
        .map_err(|e| format!("启动外部播放器失败: {e}"))?;

    Ok(resolved
        .file_name()
        .and_then(|n| n.to_str())
        .unwrap_or("外部播放器")
        .to_string())
}

#[tauri::command]
async fn open_in_external_downloader(
    url: String,
    custom_path: Option<String>,
) -> Result<String, String> {
    let target_url = url.trim().to_string();
    if target_url.is_empty() {
        return Err("当前没有可下载的视频直链".to_string());
    }
    let configured = custom_path.unwrap_or_default().trim().to_string();
    let mut candidates: Vec<PathBuf> = Vec::new();
    if !configured.is_empty() {
        candidates.push(PathBuf::from(&configured));
    }
    #[cfg(windows)]
    {
        if let Ok(local_app) = std::env::var("LOCALAPPDATA") {
            candidates.push(PathBuf::from(&local_app).join("Programs").join("Motrix").join("Motrix.exe"));
        }
        for p in [
            r"C:\Program Files (x86)\Internet Download Manager\IDMan.exe",
            r"C:\Program Files\Internet Download Manager\IDMan.exe",
            r"D:\Program Files (x86)\Internet Download Manager\IDMan.exe",
            r"C:\Program Files\Neat Download Manager\NeatDM.exe",
            r"C:\Program Files (x86)\Neat Download Manager\NeatDM.exe",
            r"C:\Program Files\Softdeluxe\Free Download Manager\fdm.exe",
            r"C:\Program Files\Motrix\Motrix.exe",
            r"C:\Program Files (x86)\Thunder Network\Thunder\Program\Thunder.exe",
            r"C:\Program Files\Thunder Network\Thunder\Program\Thunder.exe",
        ] {
            candidates.push(PathBuf::from(p));
        }
    }
    let resolved = candidates
        .into_iter()
        .find(|p| p.is_file())
        .ok_or_else(|| {
            if configured.is_empty() {
                "未检测到本机 IDM / FDM / Motrix / NeatDM / 迅雷，请在「设置 -> 播放设置」中添加第三方下载软件 .exe 路径".to_string()
            } else {
                format!("指定的下载软件不存在: {configured}")
            }
        })?;
    let exe_name = resolved
        .file_name()
        .and_then(|n| n.to_str())
        .unwrap_or("下载软件")
        .to_string();
    let lower_name = exe_name.to_ascii_lowercase();
    let mut cmd = std::process::Command::new(&resolved);
    if lower_name.contains("idman") {
        cmd.arg("/d").arg(&target_url);
    } else {
        cmd.arg(&target_url);
    }
    cmd.spawn().map_err(|e| format!("启动下载软件失败: {e}"))?;
    Ok(exe_name)
}

#[tauri::command]
async fn player_set_window_mode(
    state: State<'_, AppState>,
    mode: String,
) -> Result<EngineStatus, String> {
    let mut settings = state.core.store.get_settings().await;
    settings.player_window_mode = if mode == "standalone" {
        "standalone".into()
    } else {
        "embedded".into()
    };
    let _ = state.core.store.save_settings(settings.clone()).await;
    state
        .mpv
        .set_window_mode(&settings.player_window_mode)
        .map_err(|e| e.to_string())
}

#[tauri::command]
async fn player_get_telemetry(state: State<'_, AppState>) -> Result<PlayerTelemetry, String> {
    let relay = state.core.relay.stats().await;
    Ok(state
        .mpv
        .read_telemetry(relay.speed_mbps, relay.prefetch_hits, relay.active))
}

#[tauri::command]
async fn player_update_skip_times(
    state: State<'_, AppState>,
    skip_intro_secs: f64,
    skip_outro_secs: f64,
) -> Result<(), String> {
    if let Some(rec) = state.active_session.write().await.as_mut() {
        rec.skip_intro_secs = skip_intro_secs.max(0.0);
        rec.skip_outro_secs = skip_outro_secs.max(0.0);
        let _ = state.core.store.upsert_history(rec.clone()).await;
    }
    Ok(())
}

// ---------- 订阅源与影视 CMS Commands ----------

#[tauri::command]
async fn list_sources(state: State<'_, AppState>) -> Result<Vec<SourceSite>, String> {
    Ok(state.core.store.list_sources().await)
}

#[tauri::command]
async fn import_subscription(
    state: State<'_, AppState>,
    input: String,
    mut custom_name: Option<String>,
) -> Result<ImportSummary, String> {
    let trimmed_input = input.trim();
    let mut normalized_input = if trimmed_input
        .get(..8)
        .map(|p| p.eq_ignore_ascii_case("https://"))
        .unwrap_or(false)
    {
        format!("https://{}", &trimmed_input[8..])
    } else if trimmed_input
        .get(..7)
        .map(|p| p.eq_ignore_ascii_case("http://"))
        .unwrap_or(false)
    {
        format!("http://{}", &trimmed_input[7..])
    } else {
        trimmed_input.to_string()
    };
let lower_input = normalized_input.to_ascii_lowercase();
if !lower_input.starts_with("http://") && !lower_input.starts_with("https://") && lower_input.ends_with(".zip") {
let mut local_zip_str = normalized_input.as_str();
if local_zip_str
    .get(..7)
    .map(|p| p.eq_ignore_ascii_case("file://"))
    .unwrap_or(false)
{
    local_zip_str = &local_zip_str[7..];
    let bytes = local_zip_str.as_bytes();
    if bytes.len() >= 3
        && bytes[0] == b'/'
        && bytes[1].is_ascii_alphabetic()
        && bytes[2] == b':'
    {
        local_zip_str = &local_zip_str[1..];
    }
}
let zip_path = std::path::PathBuf::from(local_zip_str);
if !zip_path.exists() {
    return Err(format!("本地 ZIP 文件不存在: {}", zip_path.display()));
}
let zip_stem = zip_path
    .file_stem()
    .and_then(|s| s.to_str())
    .filter(|s| !s.trim().is_empty())
    .unwrap_or("local_zip");
let sanitized_name: String = zip_stem
    .chars()
    .map(|c| {
        if c.is_alphanumeric() || c == '-' || c == '_' {
            c
        } else {
            '_'
        }
    })
    .collect();
let safe_dir_name = if sanitized_name.trim_matches('_').is_empty() {
    "local_zip".to_string()
} else {
    sanitized_name
};
let store_parent = state
    .core
    .store
    .file_path()
    .parent()
    .map(|p| p.to_path_buf())
    .unwrap_or_else(|| std::path::PathBuf::from("."));
let extract_dir = store_parent.join("local_sources").join(&safe_dir_name);
if extract_dir.exists() {
    std::fs::remove_dir_all(&extract_dir)
        .map_err(|e| format!("清理旧解压目录失败: {e}"))?;
}
std::fs::create_dir_all(&extract_dir)
    .map_err(|e| format!("创建解压目录失败: {e}"))?;
runtime_host::extract_zip(&zip_path, &extract_dir).await
    .map_err(|e| format!("解压 ZIP 压缩包失败: {e}"))?;
let mut json_files: Vec<(usize, std::path::PathBuf)> = Vec::new();
let mut stack: Vec<(std::path::PathBuf, usize)> = vec![(extract_dir.clone(), 0)];
while let Some((dir, depth)) = stack.pop() {
    let Ok(entries) = std::fs::read_dir(&dir) else {
        continue;
    };
    for entry in entries.flatten() {
        let path = entry.path();
        if path.is_dir() {
            stack.push((path, depth + 1));
        } else if path
            .extension()
            .and_then(|e| e.to_str())
            .map(|e| e.eq_ignore_ascii_case("json"))
            .unwrap_or(false)
        {
            json_files.push((depth, path));
        }
    }
}
json_files.sort_by(|(depth_a, path_a), (depth_b, path_b)| {
    let stem_a = path_a
        .file_stem()
        .and_then(|s| s.to_str())
        .unwrap_or("")
        .to_ascii_lowercase();
    let stem_b = path_b
        .file_stem()
        .and_then(|s| s.to_str())
        .unwrap_or("")
        .to_ascii_lowercase();
    let prio_a: u8 = if matches!(stem_a.as_str(), "api" | "config" | "tv" | "tvbox" | "easy") {
        0
    } else {
        1
    };
    let prio_b: u8 = if matches!(stem_b.as_str(), "api" | "config" | "tv" | "tvbox" | "easy") {
        0
    } else {
        1
    };
    let name_a = path_a
        .file_name()
        .and_then(|s| s.to_str())
        .unwrap_or("")
        .to_ascii_lowercase();
    let name_b = path_b
        .file_name()
        .and_then(|s| s.to_str())
        .unwrap_or("")
        .to_ascii_lowercase();
    depth_a
        .cmp(depth_b)
        .then_with(|| prio_a.cmp(&prio_b))
        .then_with(|| name_a.cmp(&name_b))
});
let Some((_, main_json)) = json_files.into_iter().next() else {
    return Err("ZIP 压缩包中未找到任何 .json 配置文件".to_string());
};
normalized_input = main_json.to_string_lossy().into_owned();
if custom_name
    .as_deref()
    .map(|s| s.trim().is_empty())
    .unwrap_or(true)
{
    custom_name = Some(zip_stem.to_string());
}
}

    // 本地单个源文件（.py / .js / .json / .txt / .m3u / .m3u8 / .jar）自动复制到 solis_data/local_sources/，避免原文件被删除或移动后失效
    let lower_input = normalized_input.to_ascii_lowercase();
    let is_remote_url = lower_input.starts_with("http://") || lower_input.starts_with("https://");
    if !is_remote_url {
        let mut local_str = normalized_input.as_str();
        if local_str
            .get(..7)
            .map(|p| p.eq_ignore_ascii_case("file://"))
            .unwrap_or(false)
        {
            local_str = &local_str[7..];
            let bytes = local_str.as_bytes();
            if bytes.len() >= 3
                && bytes[0] == b'/'
                && bytes[1].is_ascii_alphabetic()
                && bytes[2] == b':'
            {
                local_str = &local_str[1..];
            }
        }
        let src_path = std::path::PathBuf::from(local_str);
        let is_local_source_file = src_path
            .extension()
            .and_then(|e| e.to_str())
            .map(|e| {
                matches!(
                    e.to_ascii_lowercase().as_str(),
                    "py" | "js" | "json" | "txt" | "m3u" | "m3u8" | "jar" | "hiker" | "mkz"
                )
            })
            .unwrap_or(false);
        if is_local_source_file && src_path.is_file() {
            let store_parent = state
                .core
                .store
                .file_path()
                .parent()
                .map(|p| p.to_path_buf())
                .unwrap_or_else(|| std::path::PathBuf::from("."));
            let local_sources_dir = store_parent.join("local_sources");
            std::fs::create_dir_all(&local_sources_dir)
                .map_err(|e| format!("创建本地源目录失败: {e}"))?;
            let already_in_local_sources = std::fs::canonicalize(&src_path)
                .ok()
                .zip(std::fs::canonicalize(&local_sources_dir).ok())
                .map(|(s, d)| s.starts_with(&d))
                .unwrap_or(false);
            if !already_in_local_sources {
                let orig_name = src_path
                    .file_name()
                    .and_then(|n| n.to_str())
                    .filter(|s| !s.trim().is_empty())
                    .unwrap_or("local_source");
                let safe_file_name: String = orig_name
                    .chars()
                    .map(|c| {
                        if matches!(c, '\\' | '/' | ':' | '*' | '?' | '"' | '<' | '>' | '|') {
                            '_'
                        } else {
                            c
                        }
                    })
                    .collect();
                let dest_path = local_sources_dir.join(&safe_file_name);
                std::fs::copy(&src_path, &dest_path)
                    .map_err(|e| format!("复制本地源文件到软件目录失败: {e}"))?;
                if custom_name
                    .as_deref()
                    .map(|s| s.trim().is_empty())
                    .unwrap_or(true)
                {
                    if let Some(stem) = src_path
                        .file_stem()
                        .and_then(|s| s.to_str())
                        .filter(|s| !s.trim().is_empty())
                    {
                        custom_name = Some(stem.to_string());
                    }
                }
                normalized_input = dest_path.to_string_lossy().into_owned();
            }
        }
    }
    let clean_path = normalized_input
        .split(['?', '#'])
        .next()
        .unwrap_or(&normalized_input)
        .to_ascii_lowercase();
    let is_catpaw_md5 = clean_path.ends_with(".js.md5");
    let is_js_url = clean_path.ends_with(".js");

    let bundle = if is_catpaw_md5 {
        let bridge_url = state
            .runtime_host
            .ensure_runtime_running("catpaw", &state.core.spider, &state.core.client)
            .await
            .map_err(|e| format!("猫爪源需要 JS 运行环境：{e}"))?;
        match cms::import_catpaw_subscription(&bridge_url, &normalized_input, custom_name.as_deref()).await {
            Ok(b) => b,
            Err(catpaw_err) => {
                match cms::import_subscription_bundle(&state.core.client, &normalized_input, custom_name.as_deref()).await {
                    Ok(b) => b,
                    Err(_) => return Err(catpaw_err.to_string()),
                }
            }
        }
    } else {
        match cms::import_subscription_bundle(&state.core.client, &normalized_input, custom_name.as_deref()).await {
            Ok(b) => b,
            Err(orig_err) if is_js_url => {
                if let Ok(bridge_url) = state
                    .runtime_host
                    .ensure_runtime_running("catpaw", &state.core.spider, &state.core.client)
                    .await
                {
                    match cms::import_catpaw_subscription(&bridge_url, &normalized_input, custom_name.as_deref()).await {
                        Ok(b) => b,
                        Err(_) => return Err(orig_err.to_string()),
                    }
                } else {
                    return Err(orig_err.to_string());
                }
            }
            Err(e) => return Err(e.to_string()),
        }
    };

    let sources_added = bundle.sources.len();
    let lives_added = bundle.lives.len();
    let parses_added = bundle.parses.len();
    let skipped_android_dex = bundle.skipped_android_dex;
    let spider_jar_count = bundle.spider_jar_count;
    let spider_js_count = bundle.spider_js_count;
    let spider_py_count = bundle.spider_py_count;
    let sources = state
        .core
        .store
        .upsert_sources(bundle.sources)
        .await
        .map_err(|e| e.to_string())?;
    let lives = state
        .core
        .store
        .upsert_lives(bundle.lives)
        .await
        .map_err(|e| e.to_string())?;
    let _ = state
        .core
        .store
        .upsert_parses(bundle.parses)
        .await
        .map_err(|e| e.to_string())?;

    let message = if spider_jar_count + spider_js_count + spider_py_count > 0 {
       format!(
               "导入完成：点播源 {} 个（含 JAR {} / JS {} / Python {} 蜘蛛源）、直播源 {} 个、解析接口 {} 个。",
           sources_added, spider_jar_count, spider_js_count, spider_py_count, lives_added, parses_added
           )
           } else if skipped_android_dex > 0 {
        format!(
            "导入完成：点播源 {} 个、直播源 {} 个、解析接口 {} 个；另有 {} 个为 Android 专用 DEX 爬虫（type=3），Windows 端暂跳过（待安卓版复用）。",
            sources_added, lives_added, parses_added, skipped_android_dex
        )
    } else {
        format!(
            "导入完成：点播源 {} 个、直播源 {} 个、解析接口 {} 个。",
            sources_added, lives_added, parses_added
        )
    };

    Ok(ImportSummary {
        sources_added,
        lives_added,
        parses_added,
        spider_jar_count,
        spider_js_count,
        spider_py_count,
        skipped_android_dex,
        sources,
        lives,
        message,
    })
}

#[tauri::command]
async fn list_lives(state: State<'_, AppState>) -> Result<Vec<LiveSource>, String> {
    Ok(state.core.store.list_lives().await)
}

#[tauri::command]
async fn remove_live(state: State<'_, AppState>, id: String) -> Result<Vec<LiveSource>, String> {
    state
        .core
        .store
        .remove_live(&id)
        .await
        .map_err(|e| e.to_string())
}

#[tauri::command]
async fn remove_lives_batch(
    state: State<'_, AppState>,
    ids: Vec<String>,
) -> Result<Vec<LiveSource>, String> {
    state
        .core
        .store
        .remove_lives_batch(&ids)
        .await
        .map_err(|e| e.to_string())
}

#[tauri::command]
async fn live_fetch_channels(
    state: State<'_, AppState>,
    live_id: String,
) -> Result<Vec<LiveChannel>, String> {
    let lives = state.core.store.list_lives().await;
    let live = lives
        .into_iter()
        .find(|l| l.id == live_id)
        .ok_or_else(|| format!("未找到直播源 {}", live_id))?;
    cms::fetch_live_channels(&state.core.client, &live)
        .await
        .map_err(|e| e.to_string())
}

#[tauri::command]
async fn list_parses(state: State<'_, AppState>) -> Result<Vec<ParseEndpoint>, String> {
    Ok(state.core.store.list_parses().await)
}

#[tauri::command]
async fn remove_source(state: State<'_, AppState>, id: String) -> Result<Vec<SourceSite>, String> {
    state
        .core
        .store
        .remove_source(&id)
        .await
        .map_err(|e| e.to_string())
}

#[tauri::command]
async fn remove_sources_batch(
    state: State<'_, AppState>,
    ids: Vec<String>,
) -> Result<Vec<SourceSite>, String> {
    state
        .core
        .store
        .remove_sources_batch(&ids)
        .await
        .map_err(|e| e.to_string())
}
#[tauri::command]
async fn reorder_source_groups(state: State<'_, AppState>, groups: Vec<String>) -> Result<Vec<SourceSite>, String> {
    state.core.store.reorder_source_groups(groups).await.map_err(|e| e.to_string())
}

#[tauri::command]
async fn toggle_source(
    state: State<'_, AppState>,
    id: String,
    enabled: bool,
) -> Result<Vec<SourceSite>, String> {
    state
        .core
        .store
        .toggle_source(&id, enabled)
        .await
        .map_err(|e| e.to_string())
}

#[tauri::command]
async fn rename_source_group(
    state: State<'_, AppState>,
    old_group: String,
    new_group: String,
) -> Result<Vec<SourceSite>, String> {
    state
        .core
        .store
        .rename_source_group(&old_group, &new_group)
        .await
        .map_err(|e| e.to_string())
}

#[tauri::command]
async fn remove_source_group(
    state: State<'_, AppState>,
    group_name: String,
) -> Result<Vec<SourceSite>, String> {
    state
        .core
        .store
        .remove_source_group(&group_name)
        .await
        .map_err(|e| e.to_string())
}

#[tauri::command]
async fn set_source_enabled(
    state: State<'_, AppState>,
    id: String,
    enabled: bool,
) -> Result<Vec<SourceSite>, String> {
    state
        .core
        .store
        .set_source_enabled(&id, enabled)
        .await
        .map_err(|e| e.to_string())
}

#[derive(Debug, Clone, Serialize)]
struct SourceProbeResult {
    id: String,
    ok: bool,
    latency_ms: u64,
    item_count: usize,
    category_count: usize,
    error: Option<String>,
}

async fn probe_search_fallback(state: &AppState, src: &SourceSite) -> Result<usize, String> {
    if !src.searchable {
        return Ok(0);
    }
    for kw in ["斗罗", "爱"] {
        if src.is_spider() {
            let (items, health) = state.core.spider.search_single(src, kw, 10).await;
            if !items.is_empty() {
                return Ok(items.len());
            }
            if !health.ok {
                return Err(health.error.unwrap_or_else(|| "搜索探测失败".to_string()));
            }
        } else {
            let resp = cms::search_concurrent(&state.core.client, std::slice::from_ref(src), kw, 10).await;
            if !resp.items.is_empty() {
                return Ok(resp.items.len());
            }
            if let Some(sh) = resp.sources.first() {
                if !sh.ok {
                    return Err(sh.error.clone().unwrap_or_else(|| "搜索探测失败".to_string()));
                }
            }
        }
    }
    Ok(0)
}

#[tauri::command]
async fn probe_source_health(
    state: State<'_, AppState>,
    id: String,
    timeout_secs: Option<u64>,
) -> Result<SourceProbeResult, String> {
    let sources = state.core.store.list_sources().await;
    let Some(src) = sources.into_iter().find(|s| s.id == id) else {
        return Err(format!("未找到点播源: {id}"));
    };

    // Cold runtime startup (JVM/Node/Python) must not count against the per-source probe timeout.
    if src.is_spider() {
        if let Some(kind) = solis_core::SpiderRuntimeManager::kind_for_source_type(&src.source_type) {
            if let Err(err) = state
                .runtime_host
                .ensure_runtime_running(kind, &state.core.spider, &state.core.client)
                .await
            {
                let msg = err.to_string();
                let _ = state
                    .core
                    .store
                    .record_source_results(&[(id.clone(), 0, false)])
                    .await;
                return Ok(SourceProbeResult {
                    id,
                    ok: false,
                    latency_ms: 0,
                    item_count: 0,
                    category_count: 0,
                    error: Some(format!("运行时启动失败: {msg}")),
                });
            }
        }
    }

    let default_secs = if src.is_spider() { 15 } else { 10 };
    let timeout = std::time::Duration::from_secs(timeout_secs.unwrap_or(default_secs).clamp(4, 30));
    let started = std::time::Instant::now();

    let fut = async {
        let home_res = if src.is_spider() {
            state
                .core
                .spider
                .fetch_home_bundle(&src, 1)
                .await
                .map_err(|e| e.to_string())
        } else {
            cms::fetch_home_bundle(&state.core.client, &src, 1)
                .await
                .map_err(|e| e.to_string())
        };

        match home_res {
            Ok(bundle) if !bundle.items.is_empty() || !bundle.classes.is_empty() => {
                Ok((bundle.items.len(), bundle.classes.len()))
            }
            Ok(_) => match probe_search_fallback(&state, &src).await {
                Ok(n) if n > 0 => Ok((n, 0)),
                Ok(_) => Err("返回空片单与空分类".to_string()),
                Err(se) => Err(format!("首页空且搜索失败: {se}")),
            },
            Err(home_err) => {
                let lower = home_err.to_ascii_lowercase();
                let maybe_search_only = src.searchable
                    && (lower.contains("404")
                        || lower.contains("not found")
                        || lower.contains("unsupported action")
                        || lower.contains("站点或操作不存在"));
                if maybe_search_only {
                    if let Ok(n) = probe_search_fallback(&state, &src).await {
                        if n > 0 {
                            return Ok((n, 0));
                        }
                    }
                }
                Err(home_err)
            }
        }
    };

    let (ok, item_count, category_count, error) = match tokio::time::timeout(timeout, fut).await {
        Ok(Ok((items, cats))) => (true, items, cats, None),
        Ok(Err(e)) => (false, 0, 0, Some(e)),
        Err(_) => (false, 0, 0, Some(format!("探测超时 ({}s)", timeout.as_secs()))),
    };

    let latency_ms = started.elapsed().as_millis().max(1) as u64;
    let _ = state
        .core
        .store
        .record_source_results(&[(id.clone(), latency_ms, ok)])
        .await;

    Ok(SourceProbeResult {
        id,
        ok,
        latency_ms,
        item_count,
        category_count,
        error,
    })
}

#[tauri::command]
async fn get_relay_base_url(state: State<'_, AppState>) -> Result<String, String> {
    Ok(state.core.relay.base_url())
}

#[tauri::command]
async fn cms_home_feed(
    state: State<'_, AppState>,
    source_id: Option<String>,
    page: Option<u32>,
) -> Result<HomeFeed, String> {
    let sources = state.core.store.list_sources().await;
    let ordered = cms::sort_sources_by_health(&sources);
    let target = if let Some(sid) = source_id {
        ordered.into_iter().find(|s| s.id == sid)
    } else {
        ordered.iter().find(|s| s.is_direct_http()).cloned().or_else(|| ordered.into_iter().next())
    };

    let Some(src) = target else {
        return Ok(HomeFeed::default());
    };
    let started = std::time::Instant::now();
    let res = if src.is_spider() {
        if let Some(kind) = solis_core::SpiderRuntimeManager::kind_for_source_type(&src.source_type) {
            state
                .runtime_host
                .ensure_runtime_running(kind, &state.core.spider, &state.core.client)
                .await
                .map_err(|e| e.to_string())?;
        }
        state
            .core
            .spider
            .fetch_home_feed(&src, page.unwrap_or(1))
            .await
            .map_err(|e| {
                let msg = e.to_string();
                state.core.logs.push("warn", "spider", format!("home_feed failed ({}): {msg}", src.name));
                msg
            })
    } else {
        cms::fetch_home_feed(&state.core.client, &src, page.unwrap_or(1))
            .await
            .map_err(|e| e.to_string())
    };
    if let Ok(ref feed) = res {
        if !feed.list.is_empty() || !feed.classes.is_empty() {
            let ms = started.elapsed().as_millis().max(1) as u64;
            let _ = state.core.store.record_source_results(&[(src.id.clone(), ms, true)]).await;
        }
    }
    res
}

#[tauri::command]
async fn cms_home_bundle(
    state: State<'_, AppState>,
    source_id: Option<String>,
    page: Option<u32>,
) -> Result<solis_core::HomeBundle, String> {
    let sources = state.core.store.list_sources().await;
    let ordered = cms::sort_sources_by_health(&sources);
    let target = if let Some(sid) = source_id {
        ordered.into_iter().find(|s| s.id == sid)
    } else {
        ordered.iter().find(|s| s.is_direct_http()).cloned().or_else(|| ordered.into_iter().next())
    };

    let Some(src) = target else {
        return Ok(solis_core::HomeBundle::default());
    };
    let started = std::time::Instant::now();
    let res = if src.is_spider() {
        if let Some(kind) = solis_core::SpiderRuntimeManager::kind_for_source_type(&src.source_type) {
            state
                .runtime_host
                .ensure_runtime_running(kind, &state.core.spider, &state.core.client)
                .await
                .map_err(|e| e.to_string())?;
        }
        state
            .core
            .spider
            .fetch_home_bundle(&src, page.unwrap_or(1))
            .await
            .map_err(|e| {
                let msg = e.to_string();
                state.core.logs.push("warn", "spider", format!("home_bundle failed ({}): {msg}", src.name));
                msg
            })
    } else {
        cms::fetch_home_bundle(&state.core.client, &src, page.unwrap_or(1))
            .await
            .map_err(|e| e.to_string())
    };
    if let Ok(ref bundle) = res {
        if !bundle.items.is_empty() || !bundle.classes.is_empty() {
            let ms = started.elapsed().as_millis().max(1) as u64;
            let _ = state.core.store.record_source_results(&[(src.id.clone(), ms, true)]).await;
        }
    }
    res
}

#[tauri::command]
async fn cms_category(
    state: State<'_, AppState>,
    source_id: String,
    type_id: String,
    page: Option<u32>,
    extend: Option<HashMap<String, String>>,
) -> Result<Vec<VodItem>, String> {
    let sources = state.core.store.list_sources().await;
    let src = sources
        .into_iter()
        .find(|s| s.id == source_id)
        .ok_or_else(|| format!("未找到源 {}", source_id))?;
    if src.is_spider() {
        if let Some(kind) = solis_core::SpiderRuntimeManager::kind_for_source_type(&src.source_type) {
            state
                .runtime_host
                .ensure_runtime_running(kind, &state.core.spider, &state.core.client)
                .await
                .map_err(|e| e.to_string())?;
        }
        state
            .core
            .spider
            .fetch_category_with_filters(&src, &type_id, page.unwrap_or(1), extend.as_ref())
            .await
            .map_err(|e| {
                let msg = e.to_string();
                state.core.logs.push("warn", "spider", format!("category failed ({} tid={}): {msg}", src.name, type_id));
                msg
            })
    } else {
        cms::fetch_category(&state.core.client, &src, &type_id, page.unwrap_or(1))
            .await
            .map_err(|e| e.to_string())
    }
}

#[tauri::command]
async fn cms_home(
    state: State<'_, AppState>,
    source_id: Option<String>,
    page: Option<u32>,
) -> Result<Vec<VodItem>, String> {
    Ok(cms_home_feed(state, source_id, page).await?.list)
}

#[tauri::command]
async fn cms_detail(
    state: State<'_, AppState>,
    source_id: String,
    vod_id: String,
) -> Result<VodDetail, String> {
    let sources = state.core.store.list_sources().await;
    let src = sources
        .into_iter()
        .find(|s| s.id == source_id)
        .ok_or_else(|| format!("未找到源 {}", source_id))?;
    if src.is_spider() {
        if let Some(kind) = solis_core::SpiderRuntimeManager::kind_for_source_type(&src.source_type) {
            state
                .runtime_host
                .ensure_runtime_running(kind, &state.core.spider, &state.core.client)
                .await
                .map_err(|e| e.to_string())?;
        }
        state
            .core
            .spider
            .fetch_detail(&src, &vod_id)
            .await
            .map_err(|e| {
                let msg = e.to_string();
                state.core.logs.push("warn", "spider", format!("detail failed ({} vod={}): {msg}", src.name, vod_id));
                msg
            })
    } else {
        cms::fetch_detail(&state.core.client, &src, &vod_id)
            .await
            .map_err(|e| e.to_string())
    }
}

#[tauri::command]
async fn cms_spider_action(
    state: State<'_, AppState>,
    source_id: String,
    action: String,
) -> Result<serde_json::Value, String> {
    let sources = state.core.store.list_sources().await;
    let src = sources
        .into_iter()
        .find(|s| s.id == source_id)
        .ok_or_else(|| format!("未找到源 {}", source_id))?;
    if !src.is_spider() {
        return Err("当前源不支持蜘蛛动作".to_string());
    }
    if let Some(kind) = solis_core::SpiderRuntimeManager::kind_for_source_type(&src.source_type) {
        state
            .runtime_host
            .ensure_runtime_running(kind, &state.core.spider, &state.core.client)
            .await
            .map_err(|e| e.to_string())?;
    }
    state
        .core
        .spider
        .run_action(&src, &action)
        .await
        .map_err(|e| e.to_string())
}

#[tauri::command]
async fn cms_spider_dialog_reply(
    state: State<'_, AppState>,
    source_id: String,
    payload: serde_json::Value,
) -> Result<serde_json::Value, String> {
    let sources = state.core.store.list_sources().await;
    let src = sources
        .into_iter()
        .find(|s| s.id == source_id)
        .ok_or_else(|| format!("未找到源 {}", source_id))?;
    if !src.is_spider() {
        return Err("当前源不支持蜘蛛弹窗交互".to_string());
    }
    if let Some(kind) = solis_core::SpiderRuntimeManager::kind_for_source_type(&src.source_type) {
        state
            .runtime_host
            .ensure_runtime_running(kind, &state.core.spider, &state.core.client)
            .await
            .map_err(|e| e.to_string())?;
    }
    state
        .core
        .spider
        .reply_dialog(&src, payload)
        .await
        .map_err(|e| e.to_string())
}

fn normalize_search_text(s: &str) -> String {
    s.chars()
        .filter(|c| {
            !c.is_whitespace()
                && !c.is_ascii_punctuation()
                && !"·：:，,。！？!?.、—–-_~～()（）【】[]《》<>\"'“”‘’/|".contains(*c)
        })
        .flat_map(|c| c.to_lowercase())
        .collect()
}

fn search_relevance_score(item: &VodItem, keyword: &str) -> u32 {
    let name = normalize_search_text(&item.vod_name);
    let kw = normalize_search_text(keyword);
    if kw.is_empty() || name.is_empty() {
        return 0;
    }
    if name == kw {
        return 100;
    }
    if name.contains(&kw) {
        return 70;
    }
    let kw_chars: Vec<char> = kw.chars().collect();
    if kw_chars.len() >= 2 {
        let matched = kw_chars.iter().filter(|c| name.contains(**c)).count();
        if matched * 10 >= kw_chars.len() * 6 {
            return 35;
        }
    }
    0
}

#[tauri::command]
async fn cms_search(
    state: State<'_, AppState>,
    keyword: String,
    source_id: Option<String>,
    group_name: Option<String>,
) -> Result<SearchResponse, String> {
    let sources = state.core.store.list_sources().await;
    let settings = state.core.store.get_settings().await;
    let single_mode = source_id.as_deref().map(str::trim).filter(|s| !s.is_empty()).is_some();
    let per_source_timeout = if single_mode { 12 } else { 8 };

    let scoped_sources: Vec<SourceSite> =
        if let Some(sid) = source_id.as_deref().map(str::trim).filter(|s| !s.is_empty()) {
            sources.into_iter().filter(|s| s.id == sid).collect()
        } else if let Some(grp) = group_name.as_deref().map(str::trim).filter(|s| !s.is_empty()) {
            sources.into_iter().filter(|s| s.group_name.as_deref() == Some(grp)).collect()
        } else {
            sources
        };

    if scoped_sources.is_empty() {
        return Ok(SearchResponse {
            items: Vec::new(),
            sources: Vec::new(),
        });
    }

    let mut res = cms::search_concurrent(
        &state.core.client,
        &scoped_sources,
        &keyword,
        per_source_timeout,
    )
    .await;

    let mut spider_candidates: Vec<SourceSite> = if single_mode {
        scoped_sources.into_iter().filter(|s| s.is_spider()).collect()
    } else {
        let is_group_scoped = group_name.as_deref().map(str::trim).filter(|s| !s.is_empty()).is_some();
        let filtered = cms::sort_sources_by_health(&scoped_sources)
            .into_iter()
            .filter(|s| {
                if !s.enabled || !s.searchable || !s.is_spider() {
                    return false;
                }
                let api_lower = s.api.to_lowercase();
                let id_lower = s.id.to_lowercase();
                let name = s.name.as_str();
                if api_lower.contains("douban")
                    || api_lower.contains("mydrive")
                    || api_lower.contains("panconfig")
                    || api_lower.contains("fishconfig")
                    || api_lower == "csp_config"
                    || api_lower.contains("push")
                    || id_lower == "push_agent"
                    || name.contains("配置")
                    || name.contains("设置")
                    || name.contains("云盘") && name.contains("配置")
                    || name.contains("听书")
                    || name.contains("直播")
                {
                    return false;
                }
                true
            });
        if is_group_scoped {
            filtered.collect()
        } else {
            filtered.take(60).collect()
        }
    };

    let mut started_kinds = std::collections::HashSet::new();
    for src in &spider_candidates {
        if let Some(kind) = solis_core::SpiderRuntimeManager::kind_for_source_type(&src.source_type) {
            if started_kinds.insert(kind) {
                let _ = state
                    .runtime_host
                    .ensure_runtime_running(kind, &state.core.spider, &state.core.client)
                    .await;
            }
        }
    }

    if !spider_candidates.is_empty() {
        let sem = std::sync::Arc::new(tokio::sync::Semaphore::new(24));
        let mut join_set = tokio::task::JoinSet::new();
        for src in spider_candidates.drain(..) {
            let sem_clone = sem.clone();
            let spider_mgr = state.core.spider.clone();
            let kw = keyword.clone();
            join_set.spawn(async move {
                let _permit = sem_clone.acquire_owned().await.ok();
                spider_mgr.search_single(&src, &kw, per_source_timeout).await
            });
        }

        let deadline = tokio::time::Instant::now() + std::time::Duration::from_secs(15);
        while let Ok(Some(joined)) = tokio::time::timeout_at(deadline, join_set.join_next()).await {
            if let Ok((s_items, s_health)) = joined {
                res.items.extend(s_items);
                res.sources.push(s_health);
            }
        }
        join_set.abort_all();
    }

    // 过滤掉爬虫在搜索失效时错误吐出的无关首页推荐，并按关键词相关性优先、延迟次之排序
    let mut scored: Vec<(u32, VodItem)> = res
        .items
        .into_iter()
        .map(|item| (search_relevance_score(&item, &keyword), item))
        .collect();
    let has_relevant = scored.iter().any(|(score, _)| *score >= 35);
    if has_relevant {
        scored.retain(|(score, _)| *score >= 35);
    }
    scored.sort_by(|a, b| b.0.cmp(&a.0).then_with(|| a.1.latency_ms.cmp(&b.1.latency_ms)));
    res.items = scored.into_iter().map(|(_, item)| item).collect();

    // 更新各源命中条数为过滤后的真实相关结果数
    for sh in &mut res.sources {
        if sh.ok {
            sh.count = res.items.iter().filter(|it| it.source_id == sh.source_id).count();
        }
    }

    // Only record positive search completions so short global-search timeouts
    // do not permanently mark slow-but-healthy sources as failed.
    let metrics: Vec<(String, u64, bool)> = res
        .sources
        .iter()
        .filter(|s| s.ok)
        .map(|s| (s.source_id.clone(), s.latency_ms, true))
        .collect();
    if !metrics.is_empty() {
        let _ = state.core.store.record_source_results(&metrics).await;
    }
    Ok(res)
}

// ---------- 夸克网盘 Commands ----------

#[tauri::command]
async fn quark_check_account(
    state: State<'_, AppState>,
    cookie: Option<String>,
) -> Result<QuarkAccountInfo, String> {
    let effective_cookie = match cookie {
        Some(c) if !c.trim().is_empty() => c,
        _ => state.core.store.get_settings().await.quark_cookie,
    };
    quark::check_account(&state.core.client, &effective_cookie)
        .await
        .map_err(|e| e.to_string())
}

#[tauri::command]
async fn quark_list_dir(
    state: State<'_, AppState>,
    pdir_fid: String,
    page: Option<u32>,
) -> Result<QuarkDirResponse, String> {
    let cookie = state.core.store.get_settings().await.quark_cookie;
    quark::list_dir(&state.core.client, &cookie, &pdir_fid, page.unwrap_or(1), 100)
        .await
        .map_err(|e| e.to_string())
}

#[tauri::command]
async fn quark_play_file(app: tauri::AppHandle, 
    state: State<'_, AppState>,
    fid: String,
    file_name: String,
    start_pos_secs: Option<f64>,
) -> Result<PlayResponse, String> {
    let settings = state.core.store.get_settings().await;
    let link = quark::get_direct_link(
        &state.core.client,
        &settings.quark_cookie,
        &fid,
        Some(&file_name),
    )
    .await
    .map_err(|e| e.to_string())?;

    let req = PlayRequest {
        key: format!("quark:{}", fid),
        vod_id: fid.clone(),
        source_id: "quark".into(),
        source_name: "夸克网盘".into(),
        vod_name: link.file_name.clone(),
        vod_pic: String::new(),
        route_name: "夸克直连".into(),
        episode_index: 0,
        episode_name: link.file_name,
        url: link.url,
        start_pos_secs: start_pos_secs.unwrap_or(0.0),
        skip_intro_secs: settings.skip_intro_secs,
        skip_outro_secs: settings.skip_outro_secs,
        is_quark: true,
        quark_fid: Some(fid),
        custom_headers: link.headers,
        use_relay: true,
        incognito: false,
    };

    player_play(app, state, req).await
}

// ---------- 历史 / 收藏 / 设置 Commands ----------

#[tauri::command]
async fn list_history(state: State<'_, AppState>) -> Result<Vec<HistoryRecord>, String> {
    Ok(state.core.store.list_history().await)
}

#[tauri::command]
async fn remove_history(
    state: State<'_, AppState>,
    key: String,
) -> Result<Vec<HistoryRecord>, String> {
    state
        .core
        .store
        .remove_history(&key)
        .await
        .map_err(|e| e.to_string())
}

#[tauri::command]
async fn clear_history(state: State<'_, AppState>) -> Result<(), String> {
    state
        .core
        .store
        .clear_history()
        .await
        .map_err(|e| e.to_string())
}

#[tauri::command]
async fn list_favorites(state: State<'_, AppState>) -> Result<Vec<FavoriteRecord>, String> {
    Ok(state.core.store.list_favorites().await)
}

#[tauri::command]
async fn toggle_favorite(
    state: State<'_, AppState>,
    favorite: FavoriteRecord,
) -> Result<(bool, Vec<FavoriteRecord>), String> {
    state
        .core
        .store
        .toggle_favorite(favorite)
        .await
        .map_err(|e| e.to_string())
}

#[tauri::command]
async fn get_settings(state: State<'_, AppState>) -> Result<AppSettings, String> {
    Ok(state.core.store.get_settings().await)
}

#[tauri::command]
async fn save_settings(
    state: State<'_, AppState>,
    mut settings: AppSettings,
) -> Result<AppSettings, String> {
    let current = state.core.store.get_settings().await;
    settings.auto_start_runtimes = current.auto_start_runtimes;
    let saved = state
        .core
        .store
        .save_settings(settings)
        .await
        .map_err(|e| e.to_string())?;
    state.mpv.apply_settings(&saved);
    Ok(saved)
}

/// 命令行 `--verify` 端到端实测验证入口（检查 libmpv、Axum 中继、公开测试流起播/暂停/拖动/150%音量/倍速/240Hz插值/遥测）
pub async fn run_cli_verification() -> Result<()> {
    println!("=== SolisReel（曜影）端到端实测开始 ===");
    let tmp_store = std::env::temp_dir().join(format!("solis_verify_{}.json", std::process::id()));
    let core = Arc::new(SolisCore::init(&tmp_store).await?);
    let mut settings = core.store.get_settings().await;
    settings.player_window_mode = "standalone".to_string(); // 无头 CLI 验证允许独立初始化而不绑定 GUI HWND
    let mpv = Arc::new(MpvHost::new(settings, None));

    let st = mpv.status();
    println!("[1/5] 引擎状态: loaded={}, dll_path={:?}, msg={}", st.loaded, st.dll_path, st.message);
    if !st.loaded {
        anyhow::bail!("libmpv-2.dll 未加载: {}", st.message);
    }

    // 检查夸克模块未配置 Cookie 时的优雅提示
    let q_res = quark::check_account(&core.client, "").await?;
    println!("[2/5] 夸克会话校验(无Cookie): logged_in={}, msg={}", q_res.logged_in, q_res.message);

    // 验证通用 TVBox 在线接口解包（以 newwex.json 为例）
    let bundle = cms::import_subscription_bundle(&core.client, "https://9280.kstore.vip/newwex.json", None).await?;
    println!(
        "[2.5/5] 在线订阅解包: sources={}, lives={}, parses={}, skipped_android_dex={}",
        bundle.sources.len(),
        bundle.lives.len(),
        bundle.parses.len(),
        bundle.skipped_android_dex
    );
    if let Some(first_live) = bundle.lives.first() {
        let chans = cms::fetch_live_channels(&core.client, first_live).await.unwrap_or_default();
        println!("[2.6/5] 直播源「{}」解析频道数: {}", first_live.name, chans.len());
        if let Some(ch) = chans.first() {
            let mut h = HashMap::new();
            if let Some(ua) = &ch.ua {
                h.insert("User-Agent".to_string(), ua.clone());
            }
            println!("[2.7/5] 尝试直连起播直播频道「{}」(UA={:?}): {}", ch.name, ch.ua, ch.url);
            mpv.load_media(&ch.url, 0.0, &h)?;
            let mut live_ok = false;
            for _ in 0..20 {
                tokio::time::sleep(std::time::Duration::from_millis(500)).await;
                let tel = mpv.read_telemetry(0.0, 0, false);
                if tel.video_width > 0 {
                    println!(
                        "[2.8/5] 直播起播成功: {}x{} {} | {:.2}fps",
                        tel.video_width, tel.video_height, tel.video_codec, tel.estimated_vf_fps
                    );
                    live_ok = true;
                    break;
                }
            }
            if !live_ok {
                println!("[2.8/5] 提示：首个直播频道超时未出帧（可能当前节点限流），继续后续测试");
            }
            mpv.stop();
        }
    }

    // 注册公开测试视频流经过本机 Axum 8MB+32MB 预读中继
    let test_stream = "https://vjs.zencdn.net/v/oceans.mp4";
    let relay_url = core
        .relay
        .register_stream(test_stream.to_string(), HashMap::new())
        .await;
    println!("[3/5] 本机 HTTP 中继已注册: {}", relay_url);

    mpv.load_media(&relay_url, 0.0, &HashMap::new())?;

    // 等待起播并解析出视频参数（最多 20 秒）
    let mut started_tel = None;
    for _ in 0..40 {
        tokio::time::sleep(std::time::Duration::from_millis(500)).await;
        let r = core.relay.stats().await;
        let tel = mpv.read_telemetry(r.speed_mbps, r.prefetch_hits, r.active);
        if tel.video_width > 0 && tel.duration > 0.0 {
            started_tel = Some(tel);
            break;
        }
    }

    let tel1 = started_tel.ok_or_else(|| anyhow::anyhow!("超时未获取到视频解码遥测"))?;
    println!(
        "[4/5] 公开流起播成功: {}x{} {} | {:.2}fps | pos={:.2}s / {:.2}s | speed_mbps={:.2} MB/s | prefetch_hits={}",
        tel1.video_width, tel1.video_height, tel1.video_codec, tel1.estimated_vf_fps,
        tel1.time_pos, tel1.duration, tel1.speed_mbps, tel1.prefetch_hits
    );

    // 测试 150% 音量、1.5x 倍速、240Hz 插值实时切换、拖动与暂停
    let vol = mpv.set_volume(150.0)?;
    let spd = mpv.set_speed(1.5)?;
    let interp_off = mpv.set_interpolation(false)?;
    let interp_on = mpv.set_interpolation(true)?;
    mpv.seek_absolute(30.0)?;
    tokio::time::sleep(std::time::Duration::from_millis(1200)).await;
    let paused = mpv.toggle_pause()?;
    let r2 = core.relay.stats().await;
    let tel2 = mpv.read_telemetry(r2.speed_mbps, r2.prefetch_hits, r2.active);
    println!(
        "[5/5] 播控实测: vol={:.0}% (exp 150), speed={:.2}x, interp_toggle=({}->{}), paused={}, seek_pos={:.2}s, relay_hits={}, speed_mbps={:.2} MB/s",
        tel2.volume, spd, interp_off, interp_on, paused, tel2.time_pos, tel2.prefetch_hits, tel2.speed_mbps
    );
    assert!((vol - 150.0).abs() < 0.1);
    assert!(tel2.time_pos >= 25.0);

    mpv.stop();
    core.relay.clear_session().await;
    let _ = tokio::fs::remove_file(&tmp_store).await;
    println!("=== SolisReel（曜影）端到端实测全部通过 ===");
    Ok(())
}
fn normalize_runtime_kind(kind: &str) -> String {
    let trimmed = kind.trim().to_ascii_lowercase();
    if trimmed == "java" {
        "jvm".to_string()
    } else {
        trimmed
    }
}

async fn set_runtime_autostart(store: &solis_core::LocalStore, kind: &str, enabled: bool) {
    let norm = normalize_runtime_kind(kind);
    if norm.is_empty() {
        return;
    }
    let mut settings = store.get_settings().await;
    if enabled {
        if !settings.auto_start_runtimes.iter().any(|k| k == &norm) {
            settings.auto_start_runtimes.push(norm);
        }
    } else {
        settings.auto_start_runtimes.retain(|k| k != &norm);
    }
    let _ = store.save_settings(settings).await;
}

#[tauri::command]
async fn start_runtime_component(
    state: State<'_, AppState>,
    kind: String,
) -> Result<Vec<solis_core::RuntimeComponentInfo>, String> {
    let norm = normalize_runtime_kind(&kind);
    state
        .runtime_host
        .start_runtime(&norm, &state.core.spider, &state.core.client)
        .await
        .map_err(|e| e.to_string())?;
    set_runtime_autostart(&state.core.store, &norm, true).await;
    Ok(state.core.spider.inspect_components())
}

#[tauri::command]
async fn stop_runtime_component(
    state: State<'_, AppState>,
    kind: String,
) -> Result<Vec<solis_core::RuntimeComponentInfo>, String> {
    let norm = normalize_runtime_kind(&kind);
    state
        .runtime_host
        .stop_runtime(&norm, &state.core.spider)
        .await
        .map_err(|e| e.to_string())?;
    set_runtime_autostart(&state.core.store, &norm, false).await;
    Ok(state.core.spider.inspect_components())
}

#[tauri::command]
async fn install_runtime_component(
    app: tauri::AppHandle,
    state: State<'_, AppState>,
    kind: String,
) -> Result<serde_json::Value, String> {
    let norm = normalize_runtime_kind(&kind);
    let stop_kind = if norm == "unidbg" { "jvm" } else { norm.as_str() };
    let _ = state
        .runtime_host
        .stop_runtime(stop_kind, &state.core.spider)
        .await;
    let msg = state
        .runtime_host
        .install_runtime_with_progress(&norm, &state.core.spider.runtimes_dir(), &state.core.client, |pct, msg| { let _ = app.emit("runtime-install-progress", serde_json::json!({ "kind": norm, "percent": pct, "message": msg })); })
        .await
        .map_err(|e| e.to_string())?;
    let final_msg = if norm == "unidbg" {
        let jvm_installed = state
            .core
            .spider
            .inspect_components()
            .into_iter()
            .any(|c| c.kind == "jvm" && c.installed);
        if jvm_installed {
            match state
                .runtime_host
                .start_runtime("jvm", &state.core.spider, &state.core.client)
                .await
            {
                Ok(url) => format!("{msg}，已自动重启 JVM Bridge ({url}) 使加固壳支持生效"),
                Err(err) => format!("{msg}（自动重启 JVM 提示: {err}）"),
            }
        } else {
            format!("{msg}，请确保已安装「JVM 运行时」即可自动启用")
        }
    } else {
        match state
            .runtime_host
            .start_runtime(&norm, &state.core.spider, &state.core.client)
            .await
        {
            Ok(url) => {
                set_runtime_autostart(&state.core.store, &norm, true).await;
                format!("{msg}，并已自动启动 Bridge: {url}（后续启动软件将自动运行）")
            }
            Err(err) => format!("{msg}（自动启动提示: {err}）"),
        }
    };
    let components = state.core.spider.inspect_components();
    Ok(serde_json::json!({ "message": final_msg, "components": components }))
}

#[tauri::command]
async fn list_runtime_components(
    state: State<'_, AppState>,
) -> Result<Vec<solis_core::RuntimeComponentInfo>, String> {
    let _ = state
        .runtime_host
        .ensure_bridge_scripts(&state.core.spider.runtimes_dir());
    Ok(state.core.spider.inspect_components())
}

#[tauri::command]
async fn register_runtime_bridge(
    state: State<'_, AppState>,
    kind: String,
    bridge_url: String,
) -> Result<Vec<solis_core::RuntimeComponentInfo>, String> {
    state.core.spider.register_bridge(&kind, bridge_url);
    Ok(state.core.spider.inspect_components())
}
#[tauri::command]
async fn export_app_logs(state: State<'_, AppState>) -> Result<serde_json::Value, String> {
    let sources_len = state.core.store.list_sources().await.len();
    let lives_len = state.core.store.list_lives().await.len();
    let rt_len = state.core.spider.inspect_components().len();
    state.core.logs.push(
        "INFO",
        "export",
        format!("snapshot sources={} lives={} runtimes={}", sources_len, lives_len, rt_len),
    );
    let logs_dir = dirs::download_dir()
.map(|d| d.join("SolisReel"))
.unwrap_or_else(|| {
state
.core
.store
.file_path()
.parent()
.unwrap_or_else(|| std::path::Path::new("."))
.join("logs")
});
    let (path, line_count, content) = state
        .core
        .logs
        .export_to_dir(&logs_dir)
        .map_err(|e| e.to_string())?;
    Ok(serde_json::json!({
        "path": path.display().to_string(),
        "line_count": line_count,

        "content": content,
    }))
}

#[tauri::command]
async fn export_backup_json(state: State<'_, AppState>) -> Result<serde_json::Value, String> {
    let content = state
        .core
        .store
        .export_backup_json()
        .await
        .map_err(|e| e.to_string())?;
    let backup_dir = state
        .core
        .store
        .file_path()
        .parent()
        .unwrap_or_else(|| std::path::Path::new("."))
        .join("backups");
    let _ = tokio::fs::create_dir_all(&backup_dir).await;
    let file_name = format!(
        "SolisReel-backup-{}.json",
        chrono::Local::now().format("%Y%m%d-%H%M%S")
    );
    let backup_path = backup_dir.join(file_name);
    let _ = tokio::fs::write(&backup_path, content.as_bytes()).await;
    state
        .core
        .logs
        .push("INFO", "backup", format!("exported to {}", backup_path.display()));
    Ok(serde_json::json!({
        "path": backup_path.display().to_string(),
        "content": content,
    }))
}

#[tauri::command]
async fn import_backup_json(state: State<'_, AppState>, raw: String) -> Result<String, String> {
    let unwrapped = serde_json::from_str::<serde_json::Value>(&raw)
        .ok()
        .and_then(|v| {
            v.as_object()
                .and_then(|o| o.get("content"))
                .and_then(|c| c.as_str())
                .map(|s| s.to_string())
        });
    let payload = unwrapped.as_deref().unwrap_or(&raw);
    let summary = state
        .core
        .store
        .import_backup_json(payload)
        .await
        .map_err(|e| e.to_string())?;
    let settings = state.core.store.get_settings().await;
let mut synced_cookies = settings.drive_cookies.clone();
if !settings.quark_cookie.trim().is_empty() && !synced_cookies.contains_key("quark") {
synced_cookies.insert("quark".to_string(), settings.quark_cookie.clone());
}
if let Some(data_dir) = state.core.store.file_path().parent() {
sync_all_drive_cookies_to_desktop_disk(data_dir, &synced_cookies);
}
    state.core.spider.set_drive_cookies(settings.drive_cookies);
    state.core.logs.push("INFO", "backup", &summary);
    Ok(summary)
}
struct DriveSyncSpec {
id: &'static str,
aliases: &'static [&'static str],
files: &'static [&'static str],
tokenm_keys: &'static [&'static str],
}

const DRIVE_SYNC_SPECS: &[DriveSyncSpec] = &[
DriveSyncSpec {
id: "quark",
aliases: &["quark"],
files: &["quark_cookie.txt", ".quark", "quark.txt", ".quarkcookie"],
tokenm_keys: &["quark_cookie", "quark"],
},
DriveSyncSpec {
id: "uc",
aliases: &["uc"],
files: &["uc_cookie.txt", ".uc", "uc.txt", ".ucpancookie"],
tokenm_keys: &["uc_cookie", "uc"],
},
DriveSyncSpec {
id: "uc_tv",
aliases: &["uc_tv", "uctv", "uc_token"],
files: &["uc_token.txt", "uctv_token.txt", "uc_tv.txt", "uc_tv_token.txt"],
tokenm_keys: &["uc_token", "uc_tv", "uctv_token", "uc_tv_token"],
},
DriveSyncSpec {
id: "baidu",
aliases: &["baidu"],
files: &["baidu_cookie.txt", "bd_cookie.txt", ".baidu", "baidu.txt", "pan_baidu_cookie.txt", ".baiducookie"],
tokenm_keys: &["baidu_cookie", "baidu", "bd_cookie", "pan_baidu_cookie"],
},
DriveSyncSpec {
id: "aliyun",
aliases: &["aliyun", "ali", "aliyundrive", "ali_token"],
files: &["ali_token.txt", "aliyun_token.txt", "token.txt", "aliyundrive.txt", "aliyun.txt", ".alitoken", "ali_refresh_token.txt", "aliyun_refresh_token.txt"],
tokenm_keys: &["ali_token", "aliyun_token", "token", "aliyundrive_token", "ali", "ali_refresh_token", "aliyun_refresh_token", "ali_open_token"],
},
DriveSyncSpec {
id: "115",
aliases: &["115", "pan115"],
files: &["115_cookie.txt", "pan115_cookie.txt", "115.txt", ".115cookie"],
tokenm_keys: &["115_cookie", "pan115_cookie", "pan115", "115"],
},
DriveSyncSpec {
id: "tianyi",
aliases: &["tianyi", "189", "pan189", "cloud189"],
files: &["tianyi_cookie.txt", "cloud189_cookie.txt", "189_cookie.txt", "tianyi.txt"],
tokenm_keys: &["tianyi_cookie", "cloud189_cookie", "189_cookie", "tianyi"],
},
DriveSyncSpec {
id: "yidong",
aliases: &["yidong", "139", "yd", "pan139", "cloud139"],
files: &["yd_cookie.txt", "yidong_cookie.txt", "139_cookie.txt", "yidong.txt"],
tokenm_keys: &["yd_cookie", "yidong_cookie", "139_cookie", "yidong"],
},
DriveSyncSpec {
id: "123pan",
aliases: &["123pan", "pan123", "cloud123", "123"],
files: &["123_cookie.txt", "pan123_cookie.txt", "123pan.txt", "cloud123.txt"],
tokenm_keys: &["123_cookie", "pan123_cookie", "123pan", "pan123"],
},
DriveSyncSpec {
id: "xunlei",
aliases: &["xunlei", "thunder", "xunlei_token"],
files: &["xunlei_cookie.txt", "thunder_cookie.txt", "xunlei.txt", "xunlei_token.txt", ".xunleicookie", ".xunleitoken", ".thundertoken", "thunder_token.txt"],
tokenm_keys: &["xunlei_cookie", "thunder_cookie", "xunlei", "xunlei_token", "thunder_token", "thunder"],
},
DriveSyncSpec {
id: "bili",
aliases: &["bili", "bilibili", "bili_cookie", "bili_token", "bilibili_token"],
files: &["bili_cookie.txt", "bilibili_cookie.txt", ".bilicookie", "bili_token.txt", "bilibili_token.txt"],
tokenm_keys: &["bili_cookie", "bilibili_cookie", "bili", "bili_token", "bilibili_token", "bili_access_key"],
},
DriveSyncSpec {
id: "guangya",
aliases: &["guangya"],
files: &["guangya_cookie.txt", "guangya.txt"],
tokenm_keys: &["guangya_cookie", "guangya"],
},
DriveSyncSpec {
id: "pikpak",
aliases: &["pikpak", "pikpak_cookie", "pikpak_token"],
files: &["pikpak_cookie.txt", "pikpak_token.txt", "pikpak.txt", ".pikpak"],
tokenm_keys: &["pikpak_cookie", "pikpak_token", "pikpak"],
},
];
fn extract_raw_credential(raw: &str) -> String {
let trimmed = raw.trim();
if trimmed.is_empty() {
return String::new();
}
if trimmed.starts_with('{') && trimmed.ends_with('}') {
if let Ok(serde_json::Value::Object(map)) = serde_json::from_str::<serde_json::Value>(trimmed) {
for key in ["cookie", "token"] {
if let Some(val) = map.get(key).and_then(|v| v.as_str()) {
let s = val.trim();
if !s.is_empty() {
return s.to_string();
}
}
}
}
}
trimmed.to_string()
}

fn resolve_drive_cookie_value(
drive_cookies: &std::collections::HashMap<String, String>,
spec: &DriveSyncSpec,
) -> Option<String> {
if let Some(v) = drive_cookies.get(spec.id) {
let s = extract_raw_credential(v);
if !s.is_empty() {
return Some(s);
}
}
for alias in spec.aliases {
if let Some(v) = drive_cookies.get(*alias) {
let s = extract_raw_credential(v);
if !s.is_empty() {
return Some(s);
}
}
}
for (k, v) in drive_cookies {
let kl = k.trim().to_ascii_lowercase();
if kl == spec.id || spec.aliases.iter().any(|a| *a == kl) {
let s = extract_raw_credential(v);
if !s.is_empty() {
return Some(s);
}
}
}
None
}

fn sync_all_drive_cookies_to_desktop_disk(
data_dir: &std::path::Path,
drive_cookies: &std::collections::HashMap<String, String>,
) {
let target_dirs = [
data_dir.to_path_buf(),
data_dir.join("TV"),
data_dir.join("cookie"),
data_dir.join("runtimes").join("jvm"),
data_dir.join("runtimes").join("jvm").join("TV"),
];
for dir in &target_dirs {
let tokenm_path = dir.join("tokenm.json");
let mut tokenm_map = std::fs::read_to_string(&tokenm_path)
.ok()
.and_then(|raw| serde_json::from_str::<serde_json::Value>(&raw).ok())
.and_then(|v| v.as_object().cloned())
.unwrap_or_default();
let mut has_write = false;
let mut tokenm_changed = false;
for spec in DRIVE_SYNC_SPECS {
if let Some(val) = resolve_drive_cookie_value(drive_cookies, spec) {
let _ = std::fs::create_dir_all(dir);
for file_name in spec.files {
let _ = std::fs::write(dir.join(file_name), &val);
}
for key in spec.tokenm_keys {
if tokenm_map.get(*key).and_then(|v| v.as_str()) != Some(val.as_str()) {
tokenm_map.insert((*key).to_string(), serde_json::Value::String(val.clone()));
tokenm_changed = true;
}
}
has_write = true;
} else {
for file_name in spec.files {
let p = dir.join(file_name);
if p.exists() {
let _ = std::fs::remove_file(p);
}
}
for key in spec.tokenm_keys {
if tokenm_map.remove(*key).is_some() {
tokenm_changed = true;
}
}
}
}
if has_write || (tokenm_path.exists() && tokenm_changed) {
let _ = std::fs::create_dir_all(dir);
if let Ok(json) = serde_json::to_string_pretty(&serde_json::Value::Object(tokenm_map)) {
let _ = std::fs::write(&tokenm_path, json);
}
}
}
}

fn pickup_drive_cookies_from_desktop_disk(
data_dir: &std::path::Path,
drive_cookies: &mut std::collections::HashMap<String, String>,
) -> bool {
let tmp_root = std::env::temp_dir().join("solisreel");
    let tmp_sd = tmp_root.join("sdcard");
    let tmp_files = tmp_root.join("files");
    let scan_dirs = [
tmp_sd.join("TV"), tmp_sd.join("tvfan"), tmp_sd.join("TVBox"), tmp_sd.join("cookie"),
        tmp_sd.join("TV").join("cookie"), tmp_sd, tmp_files.join("TV"), tmp_files.join("tvfan"),
        tmp_files.join("TVBox"), tmp_files.join("cookie"), tmp_files.join("TV").join("cookie"), tmp_files,
        data_dir.join("runtimes").join("jvm"),
data_dir.join("runtimes").join("jvm").join("TV"),
data_dir.to_path_buf(),
data_dir.join("TV"),
data_dir.join("cookie"),
];
let mut picked_up = false;
for spec in DRIVE_SYNC_SPECS {
if resolve_drive_cookie_value(drive_cookies, spec).is_some() {
continue;
}
let mut found: Option<String> = None;
for dir in &scan_dirs {
for file_name in spec.files {
if let Ok(content) = std::fs::read_to_string(dir.join(file_name)) {
let val = extract_raw_credential(&content);
if !val.is_empty() {
found = Some(val);
break;
}
}
}
if found.is_some() {
break;
}
}
if found.is_none() {
let camel_keys: &[&str] = match spec.id {
    "quark" => &["quarkCookie"], "uc" => &["ucCookie"], "uc_tv" => &["ucToken"],
    "baidu" => &["baiduCookie"], "aliyun" => &["aliToken", "aliRefreshToken"],
    "115" => &["115Cookie", "pan115Cookie"], "123pan" => &["pan123Cookie"],
    "xunlei" => &["xunleiCookie", "xunleiToken"], "tianyi" => &["tianyiCookie"],
    "yidong" => &["yidongCookie"], _ => &[],
    };
    for dir in &scan_dirs {
for json_name in ["tokenm.json", "Cloud-drive.txt"] {
    if let Ok(raw) = std::fs::read_to_string(dir.join(json_name)) {
if let Ok(serde_json::Value::Object(map)) = serde_json::from_str::<serde_json::Value>(&raw) {
for key in spec.tokenm_keys.iter().chain(camel_keys.iter()) {
if let Some(v) = map.get(*key).and_then(|v| v.as_str()) {
let val = extract_raw_credential(v);
if !val.is_empty() {
found = Some(val);
break;
}
}
}
}
}
if found.is_some() { break; }
}
        if found.is_some() {
break;
}
}
}
if let Some(val) = found {
drive_cookies.insert(spec.id.to_string(), val);
picked_up = true;
}
}
picked_up
}


#[tauri::command]
async fn get_drive_cookies(state: State<'_, AppState>) -> Result<HashMap<String, String>, String> {
    let mut settings = state.core.store.get_settings().await;
    let mut cookies = settings.drive_cookies.clone();
    if !settings.quark_cookie.trim().is_empty() && !cookies.contains_key("quark") {
        cookies.insert("quark".to_string(), settings.quark_cookie.clone());
    }
    if let Some(data_dir) = state.core.store.file_path().parent() {
        if pickup_drive_cookies_from_desktop_disk(data_dir, &mut cookies) {
            settings.drive_cookies = cookies.clone();
            if settings.quark_cookie.trim().is_empty() {
                if let Some(q) = cookies.get("quark") {
                    settings.quark_cookie = q.clone();
                }
            }
            let _ = state.core.store.save_settings(settings).await;
            state.core.spider.set_drive_cookies(cookies.clone());
            sync_all_drive_cookies_to_desktop_disk(data_dir, &cookies);
        }
    }
    Ok(cookies)
}

async fn persist_drive_cookie(
    core: &SolisCore,
    provider: &str,
    cookie: &str,
) -> Result<HashMap<String, String>, String> {
    let key = provider.trim().to_ascii_lowercase();
    let val = cookie.trim().to_string();
    let mut settings = core.store.get_settings().await;
    if val.is_empty() {
        settings.drive_cookies.remove(&key);
    } else {
        settings.drive_cookies.insert(key.clone(), val.clone());
    }
    if key == "quark" {
        settings.quark_cookie = val;
    }
    let updated = core
        .store
        .save_settings(settings)
        .await
        .map_err(|e| e.to_string())?;
    core.spider.set_drive_cookies(updated.drive_cookies.clone());
let mut synced_cookies = updated.drive_cookies.clone();
if !updated.quark_cookie.trim().is_empty() && !synced_cookies.contains_key("quark") {
synced_cookies.insert("quark".to_string(), updated.quark_cookie.clone());
}
if let Some(data_dir) = core.store.file_path().parent() {
sync_all_drive_cookies_to_desktop_disk(data_dir, &synced_cookies);
}
    core.logs
        .push("INFO", "drive", format!("updated cookie for {}", key));
    Ok(updated.drive_cookies)
}

#[tauri::command]
async fn save_drive_cookie(
    state: State<'_, AppState>,
    provider: String,
    cookie: String,
) -> Result<HashMap<String, String>, String> {
    persist_drive_cookie(&state.core, &provider, &cookie).await
}

#[tauri::command]
async fn drive_qr_start(provider: String) -> Result<drive_login::QrStartResult, String> {
    drive_login::start(&provider)
        .await
        .map_err(|e| e.to_string())
}

#[tauri::command]
async fn drive_qr_poll(
    state: State<'_, AppState>,
    session_id: String,
) -> Result<drive_login::QrPollResult, String> {
    let res = drive_login::poll(&session_id)
        .await
        .map_err(|e| e.to_string())?;
    if res.status == "done" {
        if let (Some(key), Some(val)) = (res.save_key.as_deref(), res.value.as_deref()) {
            let _ = persist_drive_cookie(&state.core, key, val).await;
            if let (Some(ekey), Some(eval)) = (res.extra_save_key.as_deref(), res.extra_value.as_deref()) {
                let _ = persist_drive_cookie(&state.core, ekey, eval).await;
            }
        }
    }
    Ok(res)
}

fn extra_provider_urls(provider: &str) -> Vec<tauri::Url> {
    let raw: &[&str] = match provider {
        "guangya" => &[
            "https://www.guangyapan.com/",
            "https://guangyapan.com/",
            "https://pan.guangyapan.com/",
            "https://api.guangyapan.com/",
        ],
        "123pan" | "pan123" => &[
            "https://www.123pan.com/",
            "https://123pan.com/",
            "https://login.123pan.com/",
            "https://www.123684.com/",
            "https://www.123865.com/",
        ],
        "aliyun" | "ali" => &[
            "https://www.alipan.com/",
            "https://www.aliyundrive.com/",
            "https://auth.alipan.com/",
        ],
        "quark" => &["https://pan.quark.cn/", "https://uop.quark.cn/"],
        "uc" | "uc_tv" => &["https://drive.uc.cn/", "https://api.open.uc.cn/"],
        "baidu" => &["https://pan.baidu.com/", "https://passport.baidu.com/"],
        "xunlei" => &["https://pan.xunlei.com/", "https://xluser-ssl.xunlei.com/"],
        "bilibili" | "bili" => &["https://www.bilibili.com/", "https://passport.bilibili.com/"],
        "pan115" | "115" => &["https://115.com/", "https://passportapi.115.com/"],
        "tianyi" | "189" => &["https://cloud.189.cn/", "https://m.cloud.189.cn/"],
        "yidong" | "139" => &["https://yun.139.com/", "https://caiyun.139.com/"],
        _ => &[],
    };
    raw.iter()
        .filter_map(|s| tauri::Url::parse(s).ok())
        .collect()
}

fn collect_window_cookies(
    win: &tauri::WebviewWindow,
    primary_url: &tauri::Url,
    provider: &str,
) -> std::collections::BTreeMap<String, String> {
    let mut map = std::collections::BTreeMap::new();
    let mut urls = vec![primary_url.clone()];
    if let Ok(cur) = win.url() {
        if !urls.iter().any(|u| u == &cur) {
            urls.push(cur);
        }
    }
    for u in extra_provider_urls(provider) {
        if !urls.iter().any(|existing| existing == &u) {
            urls.push(u);
        }
    }
    for u in urls {
        if let Ok(list) = win.cookies_for_url(u) {
            for c in list {
                let name = c.name().trim();
                let val = c.value().trim();
                if !name.is_empty() && !val.is_empty() {
                    map.insert(name.to_string(), val.to_string());
                }
            }
        }
    }
    map
}

fn decode_uri_component_lossy(input: &str) -> String {
    let bytes = input.as_bytes();
    let mut out = Vec::with_capacity(bytes.len());
    let mut i = 0;
    while i < bytes.len() {
        if bytes[i] == b'%' && i + 2 < bytes.len() {
            if let (Some(h), Some(l)) = (
                (bytes[i + 1] as char).to_digit(16),
                (bytes[i + 2] as char).to_digit(16),
            ) {
                out.push(((h << 4) | l) as u8);
                i += 3;
                continue;
            }
        }
        out.push(bytes[i]);
        i += 1;
    }
    String::from_utf8_lossy(&out).into_owned()
}

const DRIVE_STORAGE_PROBE_JS: &str = r#"(function(){
  try {
    var exactKeys = ['authorToken','refresh_token','access_token','credentials','Authorization','authorization','authToken','auth_token','pan_token','token','userToken','jwt','userInfo','user_info'];
    var ignoreRe = /^(theme|lang|locale|device|uuid|client|hm_|_ga|sensors|um_|debug|last_|history)/i;
    function pickVal(raw) {
      if (!raw || typeof raw !== 'string') return '';
      var s = raw.trim();
      if (!s || s === 'null' || s === 'undefined' || s === '{}' || s === '[]') return '';
      if (s.charAt(0) === '{') {
        try {
          var obj = JSON.parse(s);
          var nested = ['authorToken','refresh_token','access_token','token','accessToken','refreshToken','jwt','Authorization'];
          for (var i = 0; i < nested.length; i++) {
            var v = obj[nested[i]] || (obj.data && obj.data[nested[i]]) || (obj.user && obj.user[nested[i]]);
            if (typeof v === 'string' && v.trim().length >= 16) return v.trim();
          }
        } catch (e) {}
      }
      return s.length >= 16 ? s : '';
    }
    var stores = [window.localStorage, window.sessionStorage];
    var found = '';
    for (var si = 0; si < stores.length && !found; si++) {
      var st = stores[si];
      if (!st) continue;
      for (var i = 0; i < exactKeys.length && !found; i++) {
        try {
          var v = pickVal(st.getItem(exactKeys[i]));
          if (v) found = v;
        } catch (e) {}
      }
      if (!found) {
        for (var j = 0; j < st.length && !found; j++) {
          var k = st.key(j) || '';
          if (ignoreRe.test(k)) continue;
          if (/token|auth|jwt|credential|session/i.test(k)) {
            var pv = pickVal(st.getItem(k));
            if (pv) found = pv;
          }
        }
      }
    }
    if (found) {
      document.cookie = '__solis_ls_token=' + encodeURIComponent(found) + '; path=/; max-age=30';
    }
  } catch (e) {}
})();"#;

#[tauri::command]
async fn open_drive_login_window(
    app: tauri::AppHandle,
    state: State<'_, AppState>,
    provider: String,
    login_url: String,
) -> Result<String, String> {
    let key = provider.trim().to_ascii_lowercase();
    let trimmed_url = login_url.trim();
    if !trimmed_url.starts_with("https://") {
        return Err("登录地址必须以 https:// 开头".to_string());
    }
    let label = format!("drive-login-{}", key);
    if let Some(win) = app.get_webview_window(&label) {
        let _ = win.set_focus();
        return Ok(format!("已聚焦 {} 登录窗口", key));
    }
    let parsed = tauri::Url::parse(trimmed_url).map_err(|e| e.to_string())?;
    let win = tauri::WebviewWindowBuilder::new(&app, &label, tauri::WebviewUrl::External(parsed.clone()))
        .title(format!("{} 网盘登录 - 登录成功后自动保存", key.to_uppercase()))
        .inner_size(1024.0, 720.0)
        .build()
        .map_err(|e| format!("打开登录窗口失败: {}", e))?;
    state
        .core
        .logs
        .push("INFO", "drive", format!("opened login window for {}", key));

    let win_closed = Arc::new(std::sync::atomic::AtomicBool::new(false));
    let win_closed_ev = Arc::clone(&win_closed);
    win.on_window_event(move |event| {
        if matches!(
            event,
            tauri::WindowEvent::CloseRequested { .. } | tauri::WindowEvent::Destroyed
        ) {
            win_closed_ev.store(true, std::sync::atomic::Ordering::SeqCst);
        }
    });

    let app_handle = app.clone();
    let core = Arc::clone(&state.core);
    let label_bg = label.clone();
    let key_bg = key.clone();
    let url_bg = parsed;
    tauri::async_runtime::spawn(async move {
        let required = drive_login::login_cookie_keys(&key_bg);
        let mut baseline_keys: Option<std::collections::HashSet<String>> = None;
        tokio::time::sleep(std::time::Duration::from_millis(2500)).await;
        for _ in 0..200 {
            if win_closed.load(std::sync::atomic::Ordering::SeqCst) {
                break;
            }
            let Some(w) = app_handle.get_webview_window(&label_bg) else {
                break;
            };
            let _ = w.eval(DRIVE_STORAGE_PROBE_JS);
            tokio::time::sleep(std::time::Duration::from_millis(120)).await;
            if win_closed.load(std::sync::atomic::Ordering::SeqCst) {
                break;
            }
            let w_for_cookies = w.clone();
            let url_for_cookies = url_bg.clone();
            let key_for_cookies = key_bg.clone();
            let mut jar = match tokio::time::timeout(
                std::time::Duration::from_secs(3),
                tokio::task::spawn_blocking(move || {
                    collect_window_cookies(&w_for_cookies, &url_for_cookies, &key_for_cookies)
                }),
            )
            .await
            {
                Ok(Ok(m)) => m,
                _ => {
                    tokio::time::sleep(std::time::Duration::from_millis(1500)).await;
                    continue;
                }
            };
            let ls_token = jar
                .remove("__solis_ls_token")
                .map(|raw| decode_uri_component_lossy(&raw).trim().to_string())
                .filter(|s| s.len() >= 16);

            let base = baseline_keys.get_or_insert_with(|| jar.keys().cloned().collect());

            let cookie_logged_in = if !required.is_empty() {
                required.iter().all(|k| jar.contains_key(*k))
            } else {
                jar.iter().any(|(k, v)| {
                    if base.contains(k) || v.len() < 8 {
                        return false;
                    }
                    let lk = k.to_ascii_lowercase();
                    lk.contains("token")
                        || lk.contains("session")
                        || lk.contains("sid")
                        || lk.contains("uid")
                        || lk.contains("auth")
                        || lk.contains("jwt")
                        || lk.contains("user")
                        || lk.contains("login")
                        || lk.contains("access")
                        || lk.contains("refresh")
                        || lk.contains("skey")
                })
            };

            let prefer_storage = matches!(
                key_bg.as_str(),
                "123pan" | "pan123" | "guangya" | "aliyun" | "ali" | "xunlei"
            );
            let has_token_credential = ls_token.is_some() && (prefer_storage || required.is_empty());

            if cookie_logged_in || has_token_credential {
                let cookie_str = jar
                    .iter()
                    .map(|(k, v)| format!("{k}={v}"))
                    .collect::<Vec<_>>()
                    .join("; ");
                let credential = if let Some(tok) = ls_token.as_deref() {
                    if cookie_logged_in && !cookie_str.is_empty() && !matches!(key_bg.as_str(), "123pan" | "pan123" | "aliyun" | "ali") {
                        cookie_str
                    } else {
                        tok.to_string()
                    }
                } else {
                    cookie_str
                };
                if !credential.trim().is_empty()
                    && persist_drive_cookie(&core, &key_bg, &credential).await.is_ok()
                {
                    win_closed.store(true, std::sync::atomic::Ordering::SeqCst);
                    let _ = app_handle.emit(
                        "drive-cookie-updated",
                        serde_json::json!({ "provider": key_bg }),
                    );
                    let w_close = w.clone();
                    let _ = w.run_on_main_thread(move || {
                        let _ = w_close.close();
                    });
                    break;
                }
            }
            tokio::time::sleep(std::time::Duration::from_millis(1500)).await;
        }
    });

    Ok(format!("已打开 {} 登录窗口，登录成功后将自动保存凭证", key.to_uppercase()))
} 
#[tauri::command]
async fn pick_local_source_file(kind: Option<String>) -> Result<Option<String>, String> {
    #[cfg(windows)]
    {
        let (title, filter) = match kind.as_deref().unwrap_or("all") {
            "json" => (
                "选择本地 TVBox / 订阅配置文件",
                "配置文件 (*.json;*.txt;*.zip)|*.json;*.txt;*.zip|所有文件 (*.*)|*.*",
            ),
"zip" => (
    "选择本地 ZIP 配置文件包",
    "ZIP 压缩包 (*.zip)|*.zip|所有文件 (*.*)|*.*",
),
            "live" => (
                "选择本地 IPTV 直播源文件",
                "直播源文件 (*.m3u;*.m3u8;*.txt)|*.m3u;*.m3u8;*.txt|所有文件 (*.*)|*.*",
            ),
            "js" => (
                "选择本地 JS / CatVod 爬虫脚本",
                "JS 爬虫 (*.js)|*.js|所有文件 (*.*)|*.*",
            ),
            "py" => (
                "选择本地 Python 爬虫脚本",
                "Python 爬虫 (*.py)|*.py|所有文件 (*.*)|*.*",
            ),
            "jar" => (
                "选择本地 JAR 爬虫包",
                "JAR 爬虫 (*.jar)|*.jar|所有文件 (*.*)|*.*",
            ),
            "subtitle" => (
                "选择外挂字幕文件",
                "字幕文件 (*.srt;*.ass;*.ssa;*.vtt;*.sub)|*.srt;*.ass;*.ssa;*.vtt;*.sub|所有文件 (*.*)|*.*",
            ),
            "exe" => (
                "选择外部播放器可执行文件",
                "可执行文件 (*.exe)|*.exe|所有文件 (*.*)|*.*",
            ),
            _ => (
                "选择本地影视或直播源文件",
                "所有支持源文件 (*.json;*.txt;*.zip;*.m3u;*.m3u8;*.js;*.py;*.jar)|*.json;*.txt;*.zip;*.m3u;*.m3u8;*.js;*.py;*.jar|所有文件 (*.*)|*.*",
            ),
        };
        let ps_script = format!(
            "[Console]::OutputEncoding = [System.Text.Encoding]::UTF8; \
             Add-Type -AssemblyName System.Windows.Forms; \
             $d = New-Object System.Windows.Forms.OpenFileDialog; \
             $d.Title = '{title}'; \
             $d.Filter = '{filter}'; \
             $d.CheckFileExists = $true; \
             if ($d.ShowDialog() -eq [System.Windows.Forms.DialogResult]::OK) {{ [Console]::Out.Write($d.FileName) }}"
        );
        let mut cmd = tokio::process::Command::new("powershell");
        cmd.args(["-NoProfile", "-STA", "-Command", &ps_script]);
        cmd.creation_flags(0x08000000);
        let output = cmd
            .output()
            .await
            .map_err(|e| format!("打开系统文件选择器失败: {e}"))?;
        if !output.status.success() {
            let err = String::from_utf8_lossy(&output.stderr).trim().to_string();
            return Err(if err.is_empty() {
                "系统文件选择器异常退出".to_string()
            } else {
                err
            });
        }
        let picked = String::from_utf8_lossy(&output.stdout).trim().to_string();
        if picked.is_empty() {
            return Ok(None);
        }
        return Ok(Some(picked));
    }

    #[cfg(not(windows))]
    {
        let _ = kind;
        Err("当前平台暂不支持系统文件选择框，请直接粘贴本地文件路径".to_string())
    }
}

#[tauri::command]
async fn report_sniffed_url(
    state: State<'_, AppState>,
    session_id: String,
    media_url: String,
    referer: Option<String>,
    user_agent: Option<String>,
    ) -> Result<(), String> {
    state.sniffer.complete(&session_id, media_url, referer, user_agent).await; Ok(())
}

 pub fn run() {

    tracing_subscriber::fmt()
        .with_env_filter(
            tracing_subscriber::EnvFilter::try_from_default_env()
                .unwrap_or_else(|_| tracing_subscriber::EnvFilter::new("info")),
        )
        .init();

    let rt = tokio::runtime::Builder::new_multi_thread()
        .enable_all()
        .build()
        .expect("创建 Tokio 运行时失败");

    if std::env::args().any(|a| a == "--verify") {
        if let Err(e) = rt.block_on(run_cli_verification()) {
            eprintln!("实测失败: {:#}", e);
            std::process::exit(1);
        }
        return;
    }

    let store_path = resolve_store_path();
    let core = Arc::new(
        rt.block_on(SolisCore::init(&store_path))
            .expect("初始化 SolisCore 失败"),
    );
    let initial_settings = rt.block_on(core.store.get_settings());
let mut initial_settings = initial_settings;
if let Some(data_dir) = store_path.parent() {
let mut startup_cookies = initial_settings.drive_cookies.clone();
if !initial_settings.quark_cookie.trim().is_empty() && !startup_cookies.contains_key("quark") {
startup_cookies.insert("quark".to_string(), initial_settings.quark_cookie.clone());
}
let picked_up = pickup_drive_cookies_from_desktop_disk(data_dir, &mut startup_cookies);
if picked_up {
initial_settings.drive_cookies = startup_cookies.clone();
if initial_settings.quark_cookie.trim().is_empty() {
if let Some(q) = startup_cookies.get("quark") {
initial_settings.quark_cookie = q.clone();
}
}
if let Ok(saved) = rt.block_on(core.store.save_settings(initial_settings.clone())) {
initial_settings = saved;
}
core.spider.set_drive_cookies(startup_cookies.clone());
}
sync_all_drive_cookies_to_desktop_disk(data_dir, &startup_cookies);
}
    let mpv = Arc::new(MpvHost::new(initial_settings, None));
    let active_session = Arc::new(RwLock::new(None));
    let embedded_hwnd = Arc::new(RwLock::new(None));
    let runtime_host = Arc::new(runtime_host::RuntimeHost::new(core.logs.clone()));
     let _ = runtime_host.ensure_bridge_scripts(&core.spider.runtimes_dir());
     
    let window_prefs_path = store_path.with_file_name("desktop_window.json");
    let initial_window_prefs = load_desktop_window_prefs(&window_prefs_path);

    let app_state = AppState {
        core: core.clone(),
        mpv: mpv.clone(),
        active_session: active_session.clone(),
        embedded_hwnd: embedded_hwnd.clone(),
        runtime_host: runtime_host.clone(),
        sniffer: Arc::new(sniffer::SnifferState::new()),
        window_prefs_path: window_prefs_path.clone(),
        window_prefs: std::sync::Mutex::new(initial_window_prefs.clone()),
        window_resize_seq: std::sync::atomic::AtomicU64::new(0),
        startup_instant: std::time::Instant::now(),
    };

    // 启动 Tauri 异步运行时桥接
    tauri::async_runtime::set(rt.handle().clone());

    // 播放期间每 5 秒自动写回观看历史
    let core_sync = core.clone();
    let mpv_sync = mpv.clone();
    let session_sync = active_session.clone();
    rt.spawn(async move {
        let mut interval = tokio::time::interval(std::time::Duration::from_secs(5));
        loop {
            interval.tick().await;
            let mut guard = session_sync.write().await;
            let Some(mut rec) = guard.clone() else {
                continue;
            };
            let relay_stats = core_sync.relay.stats().await;
            let tel = mpv_sync.read_telemetry(
                relay_stats.speed_mbps,
                relay_stats.prefetch_hits,
                relay_stats.active,
            );
            if tel.playing && tel.time_pos > 0.5 {
                rec.position_secs = tel.time_pos;
                if tel.duration > 1.0 {
                    rec.duration_secs = tel.duration;
                }
                rec.updated_at = Utc::now().timestamp();
                *guard = Some(rec.clone());
                drop(guard);
                let _ = core_sync.store.upsert_history(rec).await;
            }
        }
    });

    tauri::Builder::default()
        .manage(app_state)
        .setup(|app| {
            mpv_host::register_event_app_handle(app.handle().clone());
            if let Some(window) = app.get_webview_window("main") {
                {
                    let state = app.state::<AppState>();
                    let prefs = state
                        .window_prefs
                        .lock()
                        .map(|g| g.clone())
                        .unwrap_or_default();
                    let need_center = (prefs.width != 1360 || prefs.height != 840) && !prefs.maximized && prefs.mode != "maximized";
                    apply_desktop_window_prefs(&window, &prefs, need_center);
                }
                #[cfg(windows)]
                if let Ok(wh) = window.window_handle() {
                    if let RawWindowHandle::Win32(h) = wh.as_raw() {
                        let parent_hwnd = h.hwnd.get();
                        match mpv_host::create_embedded_child_hwnd(parent_hwnd) {
                            Ok(child_hwnd) => {
                                let state = app.state::<AppState>();
                                state.mpv.set_embedded_hwnd(child_hwnd);
                                if let Ok(mut guard) = state.embedded_hwnd.try_write() {
                                    *guard = Some(child_hwnd);
                                }
                                tracing::info!("Win32 原生嵌入式 mpv 子窗口就绪 HWND={}", child_hwnd);
                            }
                            Err(e) => {
                                tracing::warn!("创建嵌入式 mpv 子窗口失败，将自动回退独立窗口: {}", e);
                            }
                        }
                    }
                }
            }
            let app_handle = app.handle().clone();
            let state = app.state::<AppState>();
            let boot_core = state.core.clone();
            let boot_host = state.runtime_host.clone();
            tauri::async_runtime::spawn(async move {
                let settings = boot_core.store.get_settings().await;
                if settings.auto_start_runtimes.is_empty() {
                    return;
                }
                for kind in settings.auto_start_runtimes {
                    let norm = normalize_runtime_kind(&kind);
                    match boot_host
                        .ensure_runtime_running(&norm, &boot_core.spider, &boot_core.client)
                        .await
                    {
                        Ok(url) => {
                            boot_core.logs.push(
                                "INFO",
                                "runtime_autostart",
                                format!("auto-started {norm} bridge at {url}"),
                            );
                            let _ = app_handle.emit(
                                "runtime-components-updated",
                                boot_core.spider.inspect_components(),
                            );
                        }
                        Err(err) => {
                            boot_core.logs.push(
                                "WARN",
                                "runtime_autostart",
                                format!("auto-start {norm} skipped/failed: {err}"),
                            );
                        }
                    }
                }
            });
            Ok(())
        })
        .on_window_event(|window, event| {
            if window.label() != "main" {
                return;
            }
            match event {
            tauri::WindowEvent::CloseRequested { .. } => {
                let state = window.state::<AppState>();
                tauri::async_runtime::block_on(flush_active_history(&state));
                if let Ok(mut guard) = state.window_prefs.lock() {
                    if guard.mode == "remember" && !window.is_fullscreen().unwrap_or(false) && !window.is_minimized().unwrap_or(false) {
                        let is_max = window.is_maximized().unwrap_or(guard.maximized);
                        guard.maximized = is_max;
                        if !is_max {
                            if let Some((w, h)) = compute_logical_size(window.inner_size(), window.scale_factor()) {
                                guard.width = w;
                                guard.height = h;
                            }
                        }
                    }
                    let _ = save_desktop_window_prefs_sync(&state.window_prefs_path, &guard);
                };
            }
            tauri::WindowEvent::Destroyed => {
                let state = window.state::<AppState>();
                state.mpv.stop();
                #[cfg(windows)]
                if let Ok(guard) = state.embedded_hwnd.try_read() {
                    if let Some(hwnd) = *guard {
                        mpv_host::destroy_child_hwnd(hwnd);
                    }
                };
            }
            tauri::WindowEvent::Moved(_) => {
                #[cfg(windows)]
                {
                    let state = window.state::<AppState>();
                    if let Ok(guard) = state.embedded_hwnd.try_read() {
                        if let Some(hwnd) = *guard {
                            mpv_host::sync_embedded_position(hwnd);
                        }
                    };
                }
            }
            tauri::WindowEvent::Resized(_) => {
                let state = window.state::<AppState>();
                #[cfg(windows)]
                if let Ok(guard) = state.embedded_hwnd.try_read() {
                    if let Some(hwnd) = *guard {
                        mpv_host::sync_embedded_position(hwnd);
                    }
                };
                if state.startup_instant.elapsed().as_millis() >= 1200
                    && !window.is_fullscreen().unwrap_or(false)
                    && !window.is_minimized().unwrap_or(false)
                {
                    let mut updated_for_emit: Option<DesktopWindowPrefs> = None;
                    if let Ok(mut guard) = state.window_prefs.lock() {
                        if guard.mode == "remember" {
                            let is_max = window.is_maximized().unwrap_or(false);
                            guard.maximized = is_max;
                            if !is_max {
                                if let Some((w, h)) = compute_logical_size(window.inner_size(), window.scale_factor()) {
                                    guard.width = w;
                                    guard.height = h;
                                }
                            }
                            updated_for_emit = Some(guard.clone());
                        }
                    }
                    if let Some(snapshot) = updated_for_emit {
                        let _ = window.emit("desktop-window-size-changed", &snapshot);
                        let seq = state
                            .window_resize_seq
                            .fetch_add(1, std::sync::atomic::Ordering::Relaxed)
                            + 1;
                        let path = state.window_prefs_path.clone();
                        let app_handle = window.app_handle().clone();
                        tauri::async_runtime::spawn(async move {
                            tokio::time::sleep(std::time::Duration::from_millis(600)).await;
                            let st = app_handle.state::<AppState>();
                            if st.window_resize_seq.load(std::sync::atomic::Ordering::Relaxed) == seq {
                                if let Ok(g) = st.window_prefs.lock() {
                                    let _ = save_desktop_window_prefs_sync(&path, &g);
                                }
                            }
                        });
                    }
                }
            }
            _ => {}
        }
        })
        .invoke_handler(tauri::generate_handler![
            get_engine_status,
            reload_mpv_engine,
            download_libmpv,
            player_set_viewport,
            window_toggle_fullscreen,
            window_set_fullscreen,
            trigger_boss_key,
            clear_app_caches,
            player_play,
            player_stop,
            report_sniffed_url,
            player_toggle_pause,
            player_set_pause,
            player_seek,
            player_seek_relative,
            player_set_volume,
            player_set_speed,
            player_set_interpolation,
            player_set_hwdec,
            player_set_audio_track,
            player_set_subtitle_track,
            player_set_aspect_mode,
            player_load_external_subtitle,
            open_in_external_player,
            open_in_external_downloader,
            player_fetch_danmaku,
            player_fetch_music_visuals,
            subtitle_search_online,
            subtitle_download_and_load,
            dlna_discover,
            dlna_cast,
            player_set_window_mode,
            player_get_telemetry,
            player_update_skip_times,
            list_sources,
            import_subscription,
            remove_source,
            remove_sources_batch,
            reorder_source_groups,
            toggle_source,
            rename_source_group,
            remove_source_group,
            set_source_enabled,
            probe_source_health,
            list_lives,
            remove_live,
            remove_lives_batch,
            live_fetch_channels,
            list_parses,
            get_relay_base_url,
            cms_home_feed,
            cms_home_bundle,
            cms_category,
            cms_home,
            cms_detail,
            cms_spider_action,
            cms_spider_dialog_reply,
            cms_search,
            pick_local_source_file,
            quark_check_account,
            quark_list_dir,
            quark_play_file,
            list_history,
            remove_history,
            clear_history,
            list_favorites,
            toggle_favorite,
            get_settings,
            export_app_logs,
            export_backup_json,
            import_backup_json,
            get_drive_cookies,
            save_drive_cookie,
            drive_qr_start,
            drive_qr_poll,
            open_drive_login_window,
            save_settings, list_runtime_components, register_runtime_bridge, start_runtime_component, stop_runtime_component, install_runtime_component,
            get_app_version, get_desktop_window_prefs, save_desktop_window_prefs, get_current_window_size, fetch_douban_meta, decode_heic_to_data_url, check_app_update, download_and_install_update, open_external_url,
        ])
        .run(tauri::generate_context!())
        .unwrap_or_else(|err| {
            tracing::error!("运行 SolisReel Tauri 应用失败: {err}");
            #[cfg(windows)]
            {
                use std::ffi::OsStr;
                use std::os::windows::ffi::OsStrExt;
                let title: Vec<u16> = OsStr::new("SolisReel 曜影 — 启动失败")
                    .encode_wide()
                    .chain(std::iter::once(0))
                    .collect();
                let msg_text = format!(
                    "SolisReel 界面启动失败：{err}\n\n若为老版本或精简版 Win10，请先运行程序目录内的 MicrosoftEdgeWebview2Setup.exe 安装 WebView2 运行库后重试。"
                );
                let msg: Vec<u16> = OsStr::new(&msg_text)
                    .encode_wide()
                    .chain(std::iter::once(0))
                    .collect();
                unsafe {
                    windows_sys::Win32::UI::WindowsAndMessaging::MessageBoxW(
                        std::ptr::null_mut(),
                        msg.as_ptr(),
                        title.as_ptr(),
                        windows_sys::Win32::UI::WindowsAndMessaging::MB_OK
                            | windows_sys::Win32::UI::WindowsAndMessaging::MB_ICONERROR,
                    );
                }
            }
        });
}
#[tauri::command]
fn get_app_version() -> String {
    format!("v{}", env!("SOLIS_APP_VERSION"))
}

#[derive(Debug, Clone, Serialize, Deserialize)]
struct RemoteVersionManifest {
    version: String,
    #[serde(default)]
    build: u64,
    #[serde(default)]
    asset: String,
    #[serde(default)]
    download_url: String,
    #[serde(default)]
    updated_at: String,
    #[serde(default)]
    commit: String,
    #[serde(default)]
    notes: String,
}

#[derive(Debug, Clone, Serialize)]
struct AppUpdateInfo {
    current_version: String,
    latest_version: String,
    has_update: bool,
    download_url: String,
    notes: String,
    updated_at: String,
    commit: String,
}

fn parse_version_tuple(v: &str) -> Vec<u64> {
    v.trim()
        .trim_start_matches(['v', 'V'])
        .split('.')
        .map(|part| {
            part.chars()
                .take_while(|c| c.is_ascii_digit())
                .collect::<String>()
                .parse::<u64>()
                .unwrap_or(0)
        })
        .collect()
}

fn is_newer_version(current: &str, latest: &str) -> bool {
    let a = parse_version_tuple(current);
    let b = parse_version_tuple(latest);
    let len = a.len().max(b.len());
    for i in 0..len {
        let av = *a.get(i).unwrap_or(&0);
        let bv = *b.get(i).unwrap_or(&0);
        if bv > av {
            return true;
        }
        if bv < av {
            return false;
        }
    }
    false
}

fn build_release_asset_url(filename: &str) -> String {
    let sep: String = [':', '/', '/'].into_iter().collect();
    let host = ["github", "com"].join(".");
    format!("https{sep}{host}/zxb691222238/SolisReel/releases/download/latest/{filename}")
}

fn update_mirror_prefixes() -> Vec<String> {
    let sep: String = [':', '/', '/'].into_iter().collect();
    vec![
        format!("https{sep}{}/", ["ghfast", "top"].join(".")),
        format!("https{sep}{}/", ["gh-proxy", "com"].join(".")),
        format!("https{sep}{}/", ["hk", "gh-proxy", "com"].join(".")),
        format!("https{sep}{}/", ["gh-proxy", "org"].join(".")),
        format!("https{sep}{}/", ["ghproxy", "net"].join(".")),
        String::new(),
    ]
}

fn strip_update_mirror_prefix(url: &str) -> String {
    let trimmed = url.trim();
    for p in update_mirror_prefixes() {
        if !p.is_empty() && trimmed.starts_with(&p) {
            return trimmed[p.len()..].to_string();
        }
    }
    trimmed.to_string()
}

fn parse_total_from_content_range(cr: &str) -> Option<u64> {
    let slash = cr.rfind('/')?;
    let total_str = cr[slash + 1..].trim();
    if total_str == "*" {
        return None;
    }
    total_str.parse::<u64>().ok().filter(|&v| v > 0)
}

#[tauri::command]
async fn check_app_update(state: State<'_, AppState>) -> Result<AppUpdateInfo, String> {
    let raw_manifest = build_release_asset_url("windows-version.json");
    let fallback_dl = build_release_asset_url("SolisReel-Windows-x64-Portable.zip");
    let mut last_err = String::from("所有更新节点均连接超时");
    let ts = std::time::SystemTime::now()
        .duration_since(std::time::UNIX_EPOCH)
        .map(|d| d.as_millis())
        .unwrap_or(0);
    for prefix in update_mirror_prefixes() {
        let req_url = format!("{prefix}{raw_manifest}?_t={ts}");
        let resp = match state
            .core
            .client
            .get(&req_url)
            .header("User-Agent", "SolisReel-Updater")
            .header("Cache-Control", "no-cache")
            .header("Pragma", "no-cache")
            .timeout(std::time::Duration::from_secs(7))
            .send()
            .await
        {
            Ok(r) if r.status().is_success() => r,
            Ok(r) => {
                last_err = format!("HTTP {}", r.status().as_u16());
                continue;
            }
            Err(e) => {
                last_err = e.to_string();
                continue;
            }
        };
        let manifest: RemoteVersionManifest = match resp.json().await {
            Ok(m) => m,
            Err(e) => {
                last_err = format!("解析更新清单失败：{e}");
                continue;
            }
        };
        let current = env!("SOLIS_APP_VERSION").to_string();
        let latest = manifest.version.trim().trim_start_matches(['v', 'V']).to_string();
        let has_update = is_newer_version(&current, &latest);
        let raw_dl = if manifest.download_url.trim().is_empty() {
            fallback_dl.clone()
        } else {
            manifest.download_url.trim().to_string()
        };
        let download_url = if prefix.is_empty() {
            raw_dl
        } else {
            format!("{prefix}{raw_dl}")
        };
        return Ok(AppUpdateInfo {
            current_version: format!("v{current}"),
            latest_version: format!("v{latest}"),
            has_update,
            download_url,
            notes: manifest.notes,
            updated_at: manifest.updated_at,
            commit: manifest.commit,
        });
    }
    Err(format!("无法连接更新服务器：{last_err}"))
}

#[tauri::command]
fn open_external_url(url: String) -> Result<(), String> {
    let trimmed = url.trim();
    let sep: String = [':', '/', '/'].into_iter().collect();
    let ok = trimmed.starts_with(&format!("https{sep}")) || trimmed.starts_with(&format!("http{sep}"));
    if !ok {
        return Err("仅支持打开网页链接".to_string());
    }
    #[cfg(target_os = "windows")]
    {
        std::process::Command::new("cmd")
            .args(["/C", "start", "", trimmed])
            .spawn()
            .map_err(|e| format!("打开浏览器失败：{e}"))?;
        Ok(())
    }
    #[cfg(not(target_os = "windows"))]
    {
        Err("当前平台暂不支持".to_string())
    }
}

#[tauri::command]
async fn download_and_install_update(
    app: tauri::AppHandle,
    state: State<'_, AppState>,
    download_url: String,
) -> Result<String, String> {
    use futures_util::StreamExt;
    let url = download_url.trim().to_string();
    let sep: String = [':', '/', '/'].into_iter().collect();
    if !url.starts_with(&format!("https{sep}")) {
        return Err("无效的更新包地址".to_string());
    }
    let exe_path = std::env::current_exe().map_err(|e| format!("定位程序目录失败：{e}"))?;
    let app_dir = exe_path
        .parent()
        .ok_or_else(|| "无法获取安装目录".to_string())?
        .to_path_buf();

    let update_dir = std::env::temp_dir().join("solisreel_update");
    let _ = std::fs::remove_dir_all(&update_dir);
    std::fs::create_dir_all(&update_dir).map_err(|e| format!("创建临时更新目录失败：{e}"))?;
    let zip_path = update_dir.join("SolisReel-update.zip");
    let extract_dir = update_dir.join("extracted");

    let _ = app.emit(
        "app-update-progress",
        serde_json::json!({ "percent": 2, "message": "正在并发测速选择最快更新节点..." }),
    );

    let raw_origin = strip_update_mirror_prefix(&url);
    let mut candidate_urls: Vec<(String, String)> = Vec::new();
    for prefix in update_mirror_prefixes() {
        let full = if prefix.is_empty() {
            raw_origin.clone()
        } else {
            format!("{prefix}{raw_origin}")
        };
        let label = if prefix.is_empty() {
            "GitHub 直连".to_string()
        } else {
            prefix
                .trim_start_matches("https://")
                .trim_end_matches('/')
                .to_string()
        };
        if !candidate_urls.iter().any(|(u, _)| u == &full) {
            candidate_urls.push((full, label));
        }
    }
    if !candidate_urls.iter().any(|(u, _)| u == &url) {
        candidate_urls.insert(0, (url.clone(), "默认节点".to_string()));
    }

    // 1. 并发 64KB Range 测速，按吞吐/耗时优选最快支持 206 Range 的节点
    let mut probe_tasks = tokio::task::JoinSet::new();
    for (cand_url, label) in candidate_urls.clone() {
        let client = state.core.client.clone();
        probe_tasks.spawn(async move {
            let t0 = std::time::Instant::now();
            let resp = client
                .get(&cand_url)
                .header("User-Agent", "SolisReel-Updater")
                .header("Range", "bytes=0-65535")
                .timeout(std::time::Duration::from_secs(7))
                .send()
                .await
                .ok()?;
            let status = resp.status().as_u16();
            if status != 206 && status != 200 {
                return None;
            }
            let total = resp
                .headers()
                .get("content-range")
                .and_then(|v| v.to_str().ok())
                .and_then(parse_total_from_content_range)
                .or_else(|| if status == 200 { resp.content_length() } else { None })
                .unwrap_or(0);
            let supports_range = status == 206 && total > 0;
            let bytes = resp.bytes().await.ok()?;
            if bytes.len() < 1024 {
                return None;
            }
            let elapsed_ms = t0.elapsed().as_millis().max(1) as u64;
            Some((cand_url, label, supports_range, total, elapsed_ms))
        });
    }

    let mut probed: Vec<(String, String, bool, u64, u64)> = Vec::new();
    let probe_deadline = tokio::time::Instant::now() + std::time::Duration::from_secs(7);
    while let Ok(Some(res)) = tokio::time::timeout_at(probe_deadline, probe_tasks.join_next()).await {
        if let Ok(Some(item)) = res {
            probed.push(item);
            // 若已有 3 个可用 Range 节点且耗时 < 1.2s，直接开跑不浪费时间等慢节点
            let fast_range_cnt = probed.iter().filter(|x| x.2 && x.4 < 1200).count();
            if fast_range_cnt >= 3 {
                break;
            }
        }
    }
    probe_tasks.abort_all();
    probed.sort_by_key(|x| x.4);

    let range_mirrors: Vec<(String, String)> = probed
        .iter()
        .filter(|x| x.2 && x.3 > 2 * 1024 * 1024)
        .map(|x| (x.0.clone(), x.1.clone()))
        .collect();
    let total_size = probed
        .iter()
        .find(|x| x.2 && x.3 > 2 * 1024 * 1024)
        .map(|x| x.3)
        .unwrap_or(0);

    let start_instant = std::time::Instant::now();
    let mut downloaded_ok = false;

    // 2. 优先走 8 路并发 Range 分片下载（每片 2MB，失败自动切换备用镜像）
    if !range_mirrors.is_empty() && total_size > 2 * 1024 * 1024 {
        let primary_label = range_mirrors[0].1.clone();
        let _ = app.emit(
            "app-update-progress",
            serde_json::json!({
                "percent": 4,
                "message": format!("已优选节点 {}，正在 8 路并发高速下载...", primary_label)
            }),
        );

        let prealloc_path = zip_path.clone();
        tokio::task::spawn_blocking(move || -> Result<(), String> {
            let f = std::fs::File::create(&prealloc_path)
                .map_err(|e| format!("创建更新包失败：{e}"))?;
            f.set_len(total_size)
                .map_err(|e| format!("预分配更新包空间失败：{e}"))?;
            Ok(())
        })
        .await
        .map_err(|e| format!("文件任务异常：{e}"))??;

        const CHUNK_SIZE: u64 = 2 * 1024 * 1024;
        const CONCURRENCY: usize = 8;
        let num_chunks = ((total_size + CHUNK_SIZE - 1) / CHUNK_SIZE) as usize;
        let sem = std::sync::Arc::new(tokio::sync::Semaphore::new(CONCURRENCY));
        let done_bytes = std::sync::Arc::new(std::sync::atomic::AtomicU64::new(0));
        let last_emit_ms = std::sync::Arc::new(std::sync::atomic::AtomicU64::new(0));
        let mirrors_arc = std::sync::Arc::new(range_mirrors);
        let zip_arc = std::sync::Arc::new(zip_path.clone());
        let mut chunk_set = tokio::task::JoinSet::new();

        for idx in 0..num_chunks {
            let start = (idx as u64) * CHUNK_SIZE;
            let end = ((start + CHUNK_SIZE - 1).min(total_size - 1)) as u64;
            let expected_len = (end - start + 1) as usize;
            let permit = sem
                .clone()
                .acquire_owned()
                .await
                .map_err(|e| format!("并发信号量异常：{e}"))?;
            let client = state.core.client.clone();
            let mirrors = mirrors_arc.clone();
            let zip_p = zip_arc.clone();
            let done_ref = done_bytes.clone();
            let emit_ref = last_emit_ms.clone();
            let app_h = app.clone();
            let label_top = primary_label.clone();

            chunk_set.spawn(async move {
                let _permit = permit;
                let mut last_err = String::from("分片下载失败");
                for attempt in 0..4usize {
                    let mirror_idx = (idx + attempt) % mirrors.len();
                    let (m_url, _) = &mirrors[mirror_idx];
                    let res = client
                        .get(m_url)
                        .header("User-Agent", "SolisReel-Updater")
                        .header("Range", format!("bytes={start}-{end}"))
                        .timeout(std::time::Duration::from_secs(45))
                        .send()
                        .await;
                    let resp = match res {
                        Ok(r) if r.status().as_u16() == 206 => r,
                        Ok(r) => {
                            last_err = format!("HTTP {}", r.status().as_u16());
                            continue;
                        }
                        Err(e) => {
                            last_err = e.to_string();
                            continue;
                        }
                    };
                    let mut stream = resp.bytes_stream();
                    let mut buf = Vec::with_capacity(expected_len);
                    let mut chunk_failed = false;
                    let mut local_added: u64 = 0;
                    while let Some(part) = stream.next().await {
                        match part {
                            Ok(bytes) => {
                                buf.extend_from_slice(&bytes);
                                let n = bytes.len() as u64;
                                local_added += n;
                                let total_done = done_ref.fetch_add(n, std::sync::atomic::Ordering::Relaxed) + n;
                                let now_ms = start_instant.elapsed().as_millis() as u64;
                                let prev_ms = emit_ref.load(std::sync::atomic::Ordering::Relaxed);
                                if now_ms >= prev_ms + 300
                                    && emit_ref
                                        .compare_exchange(
                                            prev_ms,
                                            now_ms,
                                            std::sync::atomic::Ordering::Relaxed,
                                            std::sync::atomic::Ordering::Relaxed,
                                        )
                                        .is_ok()
                                {
                                    let pct = ((total_done * 85) / total_size).min(85);
                                    let mb_done = total_done as f64 / (1024.0 * 1024.0);
                                    let mb_total = total_size as f64 / (1024.0 * 1024.0);
                                    let secs = (now_ms as f64 / 1000.0).max(0.2);
                                    let speed = mb_done / secs;
                                    let _ = app_h.emit(
                                        "app-update-progress",
                                        serde_json::json!({
                                            "percent": pct,
                                            "message": format!("8路高速下载中 {mb_done:.1} / {mb_total:.1} MB · {speed:.1} MB/s ({label_top})")
                                        }),
                                    );
                                }
                            }
                            Err(e) => {
                                last_err = e.to_string();
                                chunk_failed = true;
                                break;
                            }
                        }
                    }
                    if !chunk_failed && buf.len() == expected_len {
                        let p_clone = (*zip_p).clone();
                        let write_res = tokio::task::spawn_blocking(move || -> Result<(), String> {
                            use std::io::{Seek, SeekFrom, Write};
                            let mut f = std::fs::OpenOptions::new()
                                .write(true)
                                .open(&p_clone)
                                .map_err(|e| format!("打开更新包写入失败：{e}"))?;
                            f.seek(SeekFrom::Start(start))
                                .map_err(|e| format!("定位写入偏移失败：{e}"))?;
                            f.write_all(&buf)
                                .map_err(|e| format!("写入分片失败：{e}"))?;
                            Ok(())
                        })
                        .await
                        .map_err(|e| format!("写入任务异常：{e}"))?;
                        write_res?;
                        return Ok::<(), String>(());
                    }
                    // 本次尝试失败，回退已累加的字节计数再换镜像重试
                    done_ref.fetch_sub(local_added, std::sync::atomic::Ordering::Relaxed);
                }
                Err(format!("分片 #{idx} 下载失败：{last_err}"))
            });
        }

        let mut all_ok = true;
        while let Some(res) = chunk_set.join_next().await {
            match res {
                Ok(Ok(())) => {}
                _ => {
                    all_ok = false;
                    chunk_set.abort_all();
                    break;
                }
            }
        }
        if all_ok {
            downloaded_ok = true;
        }
    }

    // 3. 若节点不支持 Range 或并发分片失败，自动无缝降级单流下载（按最快测速节点顺序尝试）
    if !downloaded_ok {
        let mut fallback_urls: Vec<String> = probed.iter().map(|x| x.0.clone()).collect();
        for (u, _) in &candidate_urls {
            if !fallback_urls.contains(u) {
                fallback_urls.push(u.clone());
            }
        }
        let mut last_err = String::from("所有更新节点下载失败");
        for try_url in fallback_urls {
            let resp = match state
                .core
                .client
                .get(&try_url)
                .header("User-Agent", "SolisReel-Updater")
                .timeout(std::time::Duration::from_secs(300))
                .send()
                .await
            {
                Ok(r) if r.status().is_success() => r,
                Ok(r) => {
                    last_err = format!("HTTP {}", r.status().as_u16());
                    continue;
                }
                Err(e) => {
                    last_err = e.to_string();
                    continue;
                }
            };
            let total = resp.content_length().unwrap_or(0);
            let mut file = tokio::fs::File::create(&zip_path)
                .await
                .map_err(|e| format!("写入更新包失败：{e}"))?;
            let mut stream = resp.bytes_stream();
            let mut downloaded: u64 = 0;
            let mut last_emit = std::time::Instant::now();
            let dl_t0 = std::time::Instant::now();
            let mut stream_ok = true;
            while let Some(chunk) = stream.next().await {
                let data = match chunk {
                    Ok(d) => d,
                    Err(e) => {
                        last_err = format!("下载中断：{e}");
                        stream_ok = false;
                        break;
                    }
                };
                tokio::io::AsyncWriteExt::write_all(&mut file, &data)
                    .await
                    .map_err(|e| format!("保存更新包失败：{e}"))?;
                downloaded += data.len() as u64;
                if total > 0 && last_emit.elapsed().as_millis() >= 350 {
                    last_emit = std::time::Instant::now();
                    let pct = ((downloaded * 85) / total).min(85);
                    let mb_done = downloaded as f64 / (1024.0 * 1024.0);
                    let mb_total = total as f64 / (1024.0 * 1024.0);
                    let speed = mb_done / dl_t0.elapsed().as_secs_f64().max(0.2);
                    let _ = app.emit(
                        "app-update-progress",
                        serde_json::json!({
                            "percent": pct,
                            "message": format!("正在下载更新包 {mb_done:.1} / {mb_total:.1} MB · {speed:.1} MB/s")
                        }),
                    );
                }
            }
            if stream_ok {
                tokio::io::AsyncWriteExt::flush(&mut file)
                    .await
                    .map_err(|e| format!("刷新文件失败：{e}"))?;
                drop(file);
                downloaded_ok = true;
                break;
            }
        }
        if !downloaded_ok {
            return Err(format!("下载更新包失败：{last_err}"));
        }
    }

    let _ = app.emit(
        "app-update-progress",
        serde_json::json!({ "percent": 90, "message": "下载完成，正在解压更新包..." }),
    );
    let ps_cmd = format!(
        "Expand-Archive -LiteralPath '{}' -DestinationPath '{}' -Force",
        zip_path.display().to_string().replace('\'', "''"),
        extract_dir.display().to_string().replace('\'', "''")
    );
    let status = std::process::Command::new("powershell")
        .args(["-NoProfile", "-WindowStyle", "Hidden", "-Command", &ps_cmd])
        .status()
        .map_err(|e| format!("解压更新包失败：{e}"))?;
    if !status.success() || !extract_dir.join("SolisReel.exe").exists() {
        return Err("更新包解压校验失败（未找到 SolisReel.exe）".to_string());
    }

    let _ = app.emit(
        "app-update-progress",
        serde_json::json!({ "percent": 98, "message": "准备重启并覆盖安装（保留所有个人数据）..." }),
    );
    let apply_cmd = update_dir.join("apply_update.cmd");
    let script = format!(
        "@echo off\r\nchcp 65001 >nul\r\ntimeout /t 2 /nobreak >nul\r\nxcopy /E /Y /I \"{}\\*\" \"{}\" >nul\r\nstart \"\" \"{}\"\r\nrmdir /S /Q \"{}\" >nul 2>&1\r\n",
        extract_dir.display(),
        app_dir.display(),
        exe_path.display(),
        update_dir.display()
    );
    std::fs::write(&apply_cmd, script).map_err(|e| format!("生成更新脚本失败：{e}"))?;

    #[cfg(target_os = "windows")]
    {
        std::process::Command::new("cmd")
            .args(["/C", "start", "/MIN", "", &apply_cmd.display().to_string()])
            .spawn()
            .map_err(|e| format!("启动更新脚本失败：{e}"))?;
    }
    let app_exit = app.clone();
    tokio::spawn(async move {
        tokio::time::sleep(std::time::Duration::from_millis(600)).await;
        app_exit.exit(0);
    });
    Ok("正在重启并完成更新...".to_string())
}

#[tauri::command]
fn get_desktop_window_prefs(state: State<'_, AppState>) -> Result<DesktopWindowPrefs, String> {
    state
        .window_prefs
        .lock()
        .map(|g| g.clone())
        .map_err(|_| "读取窗口设置锁失败".to_string())
}

#[tauri::command]
fn get_current_window_size(window: tauri::WebviewWindow) -> Result<serde_json::Value, String> {
    let maximized = window.is_maximized().unwrap_or(false);
    let (width, height) = compute_logical_size(window.inner_size(), window.scale_factor()).unwrap_or((1360, 840));
    Ok(serde_json::json!({
        "width": width,
        "height": height,
        "maximized": maximized,
    }))
}

#[tauri::command]
fn save_desktop_window_prefs(
    window: tauri::WebviewWindow,
    state: State<'_, AppState>,
    prefs: DesktopWindowPrefs,
    apply_resize: Option<bool>,
) -> Result<DesktopWindowPrefs, String> {
    let norm = normalize_desktop_window_prefs(prefs);
    let should_apply = apply_resize.unwrap_or(true);
    if should_apply {
        apply_desktop_window_prefs(&window, &norm, false);
    }
    let stored = if should_apply {
        norm.clone()
    } else {
        let mut adjusted = norm.clone();
        if adjusted.mode == "remember" {
            adjusted.maximized = window.is_maximized().unwrap_or(adjusted.maximized);
        }
        adjusted
    };
    {
        let mut guard = state
            .window_prefs
            .lock()
            .map_err(|_| "保存窗口设置锁失败".to_string())?;
        *guard = stored.clone();
    }
    save_desktop_window_prefs_sync(&state.window_prefs_path, &stored)
        .map_err(|e| format!("保存窗口配置文件失败: {e}"))?;
    Ok(stored)
}

static HEIC_CACHE: std::sync::OnceLock<std::sync::Mutex<HashMap<String, String>>> =
    std::sync::OnceLock::new();

#[cfg(windows)]
fn transcode_heic_bytes_to_jpeg(heic_bytes: &[u8]) -> Result<Vec<u8>, String> {
    use windows::Win32::Foundation::HGLOBAL;
    use windows::Win32::Graphics::Imaging::{
        CLSID_WICImagingFactory, GUID_ContainerFormatJpeg, IWICImagingFactory,
        WICBitmapEncoderNoCache, WICDecodeMetadataCacheOnDemand,
    };
    use windows::Win32::System::Com::StructuredStorage::CreateStreamOnHGlobal;
    use windows::Win32::System::Com::{
        CoCreateInstance, CoInitializeEx, CLSCTX_INPROC_SERVER, COINIT_MULTITHREADED,
        STREAM_SEEK_SET,
    };

    unsafe {
        let _ = CoInitializeEx(None, COINIT_MULTITHREADED);
        let factory: IWICImagingFactory =
            CoCreateInstance(&CLSID_WICImagingFactory, None, CLSCTX_INPROC_SERVER)
                .map_err(|e| format!("WIC factory error: {e}"))?;
        let in_stream = factory
            .CreateStream()
            .map_err(|e| format!("WIC CreateStream error: {e}"))?;
        in_stream
            .InitializeFromMemory(heic_bytes)
            .map_err(|e| format!("WIC InitializeFromMemory error: {e}"))?;
        let decoder = factory
            .CreateDecoderFromStream(&in_stream, std::ptr::null(), WICDecodeMetadataCacheOnDemand)
            .map_err(|e| format!("WIC CreateDecoderFromStream error: {e}"))?;
        let frame = decoder
            .GetFrame(0)
            .map_err(|e| format!("WIC GetFrame error: {e}"))?;

        let out_stream = CreateStreamOnHGlobal(HGLOBAL::default(), true)
            .map_err(|e| format!("CreateStreamOnHGlobal error: {e}"))?;
        let encoder = factory
            .CreateEncoder(&GUID_ContainerFormatJpeg, std::ptr::null())
            .map_err(|e| format!("WIC CreateEncoder error: {e}"))?;
        encoder
            .Initialize(&out_stream, WICBitmapEncoderNoCache)
            .map_err(|e| format!("WIC encoder Initialize error: {e}"))?;
        let mut enc_frame = None;
        encoder
            .CreateNewFrame(&mut enc_frame, std::ptr::null_mut())
            .map_err(|e| format!("WIC CreateNewFrame error: {e}"))?;
        let enc_frame = enc_frame.ok_or_else(|| "WIC CreateNewFrame returned null".to_string())?;
        enc_frame
            .Initialize(None)
            .map_err(|e| format!("WIC frame Initialize error: {e}"))?;
        enc_frame
            .WriteSource(&frame, std::ptr::null())
            .map_err(|e| format!("WIC WriteSource error: {e}"))?;
        enc_frame
            .Commit()
            .map_err(|e| format!("WIC frame Commit error: {e}"))?;
        encoder
            .Commit()
            .map_err(|e| format!("WIC encoder Commit error: {e}"))?;

        let mut end_pos: u64 = 0;
        let _ = out_stream.Seek(0, STREAM_SEEK_SET, Some(&mut end_pos));
        let mut jpeg = Vec::new();
        let mut buf = [0u8; 8192];
        loop {
            let mut read = 0u32;
            let hr = out_stream.Read(buf.as_mut_ptr() as *mut _, buf.len() as u32, Some(&mut read));
            if hr.is_err() || read == 0 {
                break;
            }
            jpeg.extend_from_slice(&buf[..read as usize]);
        }
        if jpeg.is_empty() {
            return Err("WIC JPEG output empty".to_string());
        }
        Ok(jpeg)
    }
}

#[cfg(not(windows))]
fn transcode_heic_bytes_to_jpeg(_heic_bytes: &[u8]) -> Result<Vec<u8>, String> {
    Err("HEIC WIC transcoder is Windows-only".to_string())
}

#[tauri::command]
async fn decode_heic_to_data_url(
    state: State<'_, AppState>,
    url: String,
) -> Result<String, String> {
    let trimmed = url.trim().to_string();
    if trimmed.is_empty() {
        return Err("empty image url".to_string());
    }
    let cache = HEIC_CACHE.get_or_init(|| std::sync::Mutex::new(HashMap::new()));
    if let Ok(guard) = cache.lock() {
        if let Some(hit) = guard.get(&trimmed) {
            return Ok(hit.clone());
        }
    }

    let resp = state
        .core
        .client
        .get(&trimmed)
        .header(
            "User-Agent",
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36",
        )
        .send()
        .await
        .map_err(|e| e.to_string())?;
    let bytes = resp.bytes().await.map_err(|e| e.to_string())?;
    let raw = bytes.to_vec();
    if raw.len() >= 12 && &raw[0..3] == b"\xFF\xD8\xFF" {
        let data_url = format!("data:image/jpeg;base64,{}", base64_encode_bytes(&raw));
        return Ok(data_url);
    }
    if raw.len() >= 8 && &raw[0..8] == b"\x89PNG\r\n\x1a\n" {
        let data_url = format!("data:image/png;base64,{}", base64_encode_bytes(&raw));
        return Ok(data_url);
    }
    if raw.len() >= 12 && &raw[0..4] == b"RIFF" && &raw[8..12] == b"WEBP" {
        let data_url = format!("data:image/webp;base64,{}", base64_encode_bytes(&raw));
        return Ok(data_url);
    }

    let jpeg = tokio::task::spawn_blocking(move || transcode_heic_bytes_to_jpeg(&raw))
        .await
        .map_err(|e| e.to_string())??;
    let data_url = format!("data:image/jpeg;base64,{}", base64_encode_bytes(&jpeg));
    if let Ok(mut guard) = cache.lock() {
        if guard.len() > 200 {
            guard.clear();
        }
        guard.insert(trimmed, data_url.clone());
    }
    Ok(data_url)
}
fn clean_douban_title(raw: &str) -> String {
    let mut s = raw.trim().to_string();
    for (open, close) in [('(', ')'), ('（', '）'), ('[', ']'), ('【', '】')] {
        while let Some(start) = s.find(open) {
            if let Some(rel_end) = s[start + open.len_utf8()..].find(close) {
                let end = start + open.len_utf8() + rel_end + close.len_utf8();
                s.replace_range(start..end, " ");
            } else {
                break;
            }
        }
    }
    let cleaned: String = s
        .split_whitespace()
        .take_while(|tok| {
            let lower = tok.to_ascii_lowercase();
            let is_season = (lower.starts_with('s')
                && lower.len() >= 2
                && lower[1..].chars().all(|c| c.is_ascii_digit() || c == 'e'))
                || (tok.starts_with('第') && (tok.ends_with('季') || tok.ends_with('集')));
            let is_tag = matches!(
                lower.as_str(),
                "1080p" | "720p" | "2160p" | "4k" | "bluray" | "bdrip" | "webrip" | "web-dl"
                    | "hd" | "uhd" | "remux" | "x264" | "x265" | "hevc" | "aac"
            );
            !is_season && !is_tag
        })
        .collect::<Vec<_>>()
        .join(" ");
    let result = cleaned.trim().to_string();
    if result.is_empty() {
        raw.trim().to_string()
    } else {
        result
    }
}

#[tauri::command]
async fn fetch_douban_meta(
    state: State<'_, AppState>,
    title: String,
) -> Result<serde_json::Value, String> {
    let query = clean_douban_title(&title);
    if query.is_empty() {
        return Ok(serde_json::json!({}));
    }

    const DOUBAN_ORIGIN: &str = concat!("https://", "m.douban", ".com");
    const MOBILE_UA: &str = "Mozilla/5.0 (iPhone; CPU iPhone OS 17_0 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Mobile/15E148 MicroMessenger/8.0.40(0x1800282a) NetType/WIFI Language/zh_CN";
    const REFERER: &str = concat!("https://", "m.douban", ".com/");
    let timeout = std::time::Duration::from_secs(3);

    let search_url = format!("{}/rexxar/api/v2/search/weixin", DOUBAN_ORIGIN);
    let search_resp = match state
        .core
        .client
        .get(&search_url)
        .timeout(timeout)
        .header("User-Agent", MOBILE_UA)
        .header("Referer", REFERER)
        .query(&[("q", query.as_str()), ("start", "0"), ("count", "5")])
        .send()
        .await
    {
        Ok(r) if r.status().is_success() => match r.json::<serde_json::Value>().await {
            Ok(v) => v,
            Err(_) => return Ok(serde_json::json!({})),
        },
        _ => return Ok(serde_json::json!({})),
    };

    let items = search_resp
        .get("items")
        .and_then(|v| v.as_array())
        .or_else(|| {
            search_resp
                .get("subjects")
                .and_then(|s| s.get("items"))
                .and_then(|v| v.as_array())
        });

    let first_item = match items.and_then(|arr| {
        arr.iter().find(|item| {
            let t = item.get("target_type").and_then(|v| v.as_str()).unwrap_or("");
            t == "movie" || t == "tv" || t.is_empty()
        })
    }) {
        Some(item) => item,
        None => return Ok(serde_json::json!({})),
    };

    let target_type = match first_item.get("target_type").and_then(|v| v.as_str()) {
        Some("tv") => "tv",
        _ => "movie",
    };

    let id_str = first_item
        .get("target")
        .and_then(|t| t.get("id"))
        .or_else(|| first_item.get("target_id"))
        .or_else(|| first_item.get("id"))
        .and_then(|v| {
            v.as_str()
                .map(|s| s.to_string())
                .or_else(|| v.as_i64().map(|n| n.to_string()))
        });

    let id = match id_str {
        Some(id) if !id.is_empty() => id,
        _ => return Ok(serde_json::json!({})),
    };

    let detail_url = format!("{}/rexxar/api/v2/{}/{}", DOUBAN_ORIGIN, target_type, id);
    let credits_url = format!(
        "{}/rexxar/api/v2/{}/{}/credits",
        DOUBAN_ORIGIN, target_type, id
    );

    let (detail_res, credits_res) = tokio::join!(
        state
            .core
            .client
            .get(&detail_url)
            .timeout(timeout)
            .header("User-Agent", MOBILE_UA)
            .header("Referer", REFERER)
            .send(),
        state
            .core
            .client
            .get(&credits_url)
            .timeout(timeout)
            .header("User-Agent", MOBILE_UA)
            .header("Referer", REFERER)
            .send()
    );

    let detail = match detail_res {
        Ok(r) if r.status().is_success() => r.json::<serde_json::Value>().await.unwrap_or_default(),
        _ => return Ok(serde_json::json!({})),
    };

    let credits = match credits_res {
        Ok(r) if r.status().is_success() => r.json::<serde_json::Value>().await.unwrap_or_default(),
        _ => serde_json::Value::Null,
    };

    let rating = detail
        .get("rating")
        .and_then(|r| r.get("value"))
        .and_then(|v| v.as_f64())
        .filter(|&v| v > 0.0);

    let year = detail
        .get("year")
        .and_then(|v| v.as_str())
        .unwrap_or("")
        .to_string();

    let area = detail
        .get("countries")
        .and_then(|v| v.as_array())
        .map(|arr| {
            arr.iter()
                .filter_map(|x| x.as_str())
                .collect::<Vec<_>>()
                .join(" / ")
        })
        .unwrap_or_default();

    let genres: Vec<String> = detail
        .get("genres")
        .and_then(|v| v.as_array())
        .map(|arr| {
            arr.iter()
                .filter_map(|x| x.as_str().map(|s| s.to_string()))
                .collect()
        })
        .unwrap_or_default();

    let summary = detail
        .get("intro")
        .or_else(|| detail.get("summary"))
        .and_then(|v| v.as_str())
        .unwrap_or("")
        .to_string();

    let mut cast = Vec::new();
    if let Some(groups) = credits.get("credits").and_then(|v| v.as_array()) {
        for group in groups {
            let group_title = group.get("title").and_then(|v| v.as_str()).unwrap_or("");
            if let Some(celebs) = group.get("celebrities").and_then(|v| v.as_array()) {
                for c in celebs {
                    if cast.len() >= 12 {
                        break;
                    }
                    let name = c.get("name").and_then(|v| v.as_str()).unwrap_or("").trim();
                    if name.is_empty() {
                        continue;
                    }
                    let role = c
                        .get("character")
                        .and_then(|v| v.as_str())
                        .map(|s| s.trim())
                        .filter(|s| !s.is_empty())
                        .unwrap_or(group_title);
                    let avatar_url = c
                        .get("avatar")
                        .and_then(|a| a.get("normal").or_else(|| a.get("large")))
                        .or_else(|| c.get("cover_url"))
                        .and_then(|v| v.as_str())
                        .unwrap_or("");
                    cast.push(serde_json::json!({
                        "name": name,
                        "role": role,
                        "avatar_url": avatar_url,
                    }));
                }
            }
            if cast.len() >= 12 {
                break;
            }
        }
    }

    Ok(serde_json::json!({
        "rating": rating,
        "year": year,
        "area": area,
        "genres": genres,
        "summary": summary,
        "cast": cast,
    }))
}

#[cfg(test)]
mod tests {
    use super::{
        decode_bytedance_spade_a, extract_dash_mpd_tracks, load_desktop_window_prefs,
        normalize_desktop_window_prefs, parse_hongguo_proxy_url, save_desktop_window_prefs_sync,
        DesktopWindowPrefs,
    };

    #[test]
    fn test_decode_bytedance_spade_a() {
        assert_eq!(
            decode_bytedance_spade_a("rLwi+1i2I+ZuqBPiXpkU40SoDOJCrAjidao+53OcOeF3qj+kpA==").as_deref(),
            Some("a1c7d958f35d2b75136726d1354c1d45")
        );
        assert_eq!(
            decode_bytedance_spade_a("krwc9mexH/1WhhvNVrEsyH2DNcpktx/LY4Mqy2SaKMtngC+eng==").as_deref(),
            Some("34d1a51e645eba85129fcdc110593855")
        );
        assert_eq!(
            decode_bytedance_spade_a("k7wd82W6H/ZOuzfGeL039nuxAPlLhRrMZ4Ec+1W0B854gDCBgQ==").as_deref(),
            Some("29a3c597bf7d7331d13e91d6cb079ae8")
        );
    }

    #[test]
    fn test_parse_hongguo_proxy_url() {
        let u = "http://127.0.0.1:42784/hongguo?action=proxy&src=https%3A%2F%2Fv5-reading-video.qznovelvod.com%2Ftest.mp4%3Fa%3D1%26b%3D2&kid=123&spade_a=rLwi%2B1i2I%2BZuqBPiXpkU40SoDOJCrAjidao%2B53OcOeF3qj%2BkpA%3D%3D&thread=4";
        let (src, key) = parse_hongguo_proxy_url(u).expect("parsed hongguo url");
        assert_eq!(src, "https://v5-reading-video.qznovelvod.com/test.mp4?a=1&b=2");
        assert_eq!(key, "a1c7d958f35d2b75136726d1354c1d45");
    }

    #[test]
    fn test_extract_dash_mpd_tracks_bilibili() {
        let mpd = r#"<MPD type="static">
<Period duration="PT60S">
<AdaptationSet>
<ContentComponent contentType="video"/>
<Representation id="32_13" codecs="av01.0.08M.08" mimeType="video/mp4">
<BaseURL>https://upos-sz-mirrorhw.bilivideo.com/av1.m4s?a=1&amp;b=2</BaseURL>
</Representation>
</AdaptationSet>
<AdaptationSet>
<ContentComponent contentType="video"/>
<Representation id="32_7" codecs="avc1.64001F" mimeType="video/mp4">
<BaseURL>https://upos-sz-mirrorcos.bilivideo.com/avc.m4s?e=1&amp;platform=pc</BaseURL>
</Representation>
</AdaptationSet>
<AdaptationSet>
<ContentComponent contentType="audio"/>
<Representation id="30216_0" codecs="mp4a.40.2" mimeType="audio/mp4">
<BaseURL>https://upos-sz-mirrorcos.bilivideo.com/aud.m4s?mid=0&amp;os=cos</BaseURL>
</Representation>
</AdaptationSet>
</Period>
</MPD>"#;
        let (video, audio) = extract_dash_mpd_tracks(mpd).expect("mpd tracks");
        assert_eq!(video, "https://upos-sz-mirrorcos.bilivideo.com/avc.m4s?e=1&platform=pc");
        assert_eq!(
            audio.as_deref(),
            Some("https://upos-sz-mirrorcos.bilivideo.com/aud.m4s?mid=0&os=cos")
        );
    }

    #[test]
    fn test_desktop_window_prefs_normalize_and_roundtrip() {
        let clamped = normalize_desktop_window_prefs(DesktopWindowPrefs {
            mode: "INVALID".to_string(),
            width: 100,
            height: 99999,
            maximized: true,
        });
        assert_eq!(clamped.mode, "remember");
        assert_eq!(clamped.width, 640);
        assert_eq!(clamped.height, 4320);
        assert!(clamped.maximized);

        let custom = normalize_desktop_window_prefs(DesktopWindowPrefs {
            mode: "custom".to_string(),
            width: 1600,
            height: 900,
            maximized: true,
        });
        assert_eq!(custom.mode, "custom");
        assert!(!custom.maximized);

        let tmp_dir = std::env::temp_dir().join(format!("solis_win_prefs_test_{}", std::process::id()));
        let _ = std::fs::remove_dir_all(&tmp_dir);
        let path = tmp_dir.join("desktop_window.json");
        save_desktop_window_prefs_sync(&path, &custom).expect("save desktop_window.json");
        let loaded = load_desktop_window_prefs(&path);
        assert_eq!(loaded, custom);
        let _ = std::fs::remove_dir_all(&tmp_dir);
    }
}
