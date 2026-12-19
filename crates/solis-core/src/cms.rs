use crate::models::{
    Episode, HomeBundle, HomeFeed, LiveChannel, LiveSource, ParseEndpoint, PlayRoute,
    ResolvedStream, SearchResponse, SourceHealth, SourceSite, VodCategory, VodDetail, VodItem,
};
use aes::cipher::{block_padding::Pkcs7, BlockDecryptMut, KeyIvInit};
use anyhow::{anyhow, Result};
use reqwest::Client;
use serde_json::Value;
use std::collections::HashMap;
use std::sync::{Arc, Mutex, OnceLock};
use std::time::{Duration, Instant};
use tokio::sync::Semaphore;
use tokio::task::JoinSet;
pub const TVBOX_USER_AGENT: &str = "okhttp/3.15";

#[derive(Debug, Clone, Default)]
pub struct ParsedBundle {
    pub sources: Vec<SourceSite>,
    pub lives: Vec<LiveSource>,
    pub parses: Vec<ParseEndpoint>,
    pub sub_repo_urls: Vec<String>,
    pub skipped_android_dex: usize,
    pub spider_jar_url: Option<String>,
    pub spider_jar_md5: Option<String>,
    pub spider_jar_count: usize,
    pub spider_js_count: usize,
    pub spider_py_count: usize,
}

/// 清洗 TVBox 常见的 JSON5（去 UTF-8 BOM、引号外 `//` 与 `/* */` 注释、对象/数组末尾尾逗号）
pub fn clean_json5(raw: &str) -> String {
    let input = raw.trim_start_matches('\u{feff}');
    let chars: Vec<char> = input.chars().collect();
    let len = chars.len();
    let mut no_comments = String::with_capacity(input.len());
    let mut i = 0;
    let mut in_string = false;
    let mut escaped = false;

    while i < len {
        let c = chars[i];
        if in_string {
            no_comments.push(c);
            if escaped {
                escaped = false;
            } else if c == '\\' {
                escaped = true;
            } else if c == '"' {
                in_string = false;
            }
            i += 1;
            continue;
        }

        if c == '"' {
            in_string = true;
            no_comments.push(c);
            i += 1;
            continue;
        }

        if c == '/' && i + 1 < len && chars[i + 1] == '/' {
            i += 2;
            while i < len && chars[i] != '\n' {
                i += 1;
            }
            continue;
        }

        if c == '/' && i + 1 < len && chars[i + 1] == '*' {
            i += 2;
            while i + 1 < len && !(chars[i] == '*' && chars[i + 1] == '/') {
                i += 1;
            }
            i = (i + 2).min(len);
            continue;
        }

        no_comments.push(c);
        i += 1;
    }

    // 去除对象/数组末尾的尾逗号
    let nc: Vec<char> = no_comments.chars().collect();
    let nlen = nc.len();
    let mut out = String::with_capacity(no_comments.len());
    let mut j = 0;
    in_string = false;
    escaped = false;
    while j < nlen {
        let c = nc[j];
        if in_string {
            out.push(c);
            if escaped {
                escaped = false;
            } else if c == '\\' {
                escaped = true;
            } else if c == '"' {
                in_string = false;
            }
            j += 1;
            continue;
        }
        if c == '"' {
            in_string = true;
            out.push(c);
            j += 1;
            continue;
        }
        if c == ',' {
            let mut k = j + 1;
            while k < nlen && nc[k].is_whitespace() {
                k += 1;
            }
            if k < nlen && (nc[k] == '}' || nc[k] == ']') {
                j += 1;
                continue;
            }
        }
        out.push(c);
        j += 1;
    }
    out
}

/// 解析标准 MacCMS v10 播放线路与选集 (`$$$` 分线路，`#` 分集，`$` 分集名与链接)
pub fn parse_play_routes(vod_play_from: &str, vod_play_url: &str) -> Vec<PlayRoute> {
    let from_parts: Vec<&str> = vod_play_from.split("$$$").collect();
    let url_parts: Vec<&str> = vod_play_url.split("$$$").collect();

    let mut routes = Vec::new();
    for (idx, raw_route_urls) in url_parts.iter().enumerate() {
        let route_name = from_parts
            .get(idx)
            .map(|s| s.trim())
            .filter(|s| !s.is_empty())
            .map(|s| s.to_string())
            .unwrap_or_else(|| format!("线路{}", idx + 1));

        let mut episodes = Vec::new();
        for (ep_idx, raw_ep) in raw_route_urls.split('#').enumerate() {
            let trimmed = raw_ep.trim();
            if trimmed.is_empty() {
                continue;
            }
            let (name, url) = if let Some((left, right)) = trimmed.split_once('$') {
                let ep_name = left.trim();
                let ep_url = right.trim();
                if ep_url.is_empty() {
                    continue;
                }
                (
                    if ep_name.is_empty() {
                        format!("第{}集", ep_idx + 1)
                    } else {
                        ep_name.to_string()
                    },
                    ep_url.to_string(),
                )
            } else {
                if !trimmed.starts_with("http://")
                    && !trimmed.starts_with("https://")
                    && !trimmed.contains(".m3u8")
                    && !trimmed.contains(".mp4")
                {
                    continue;
                }
                (format!("第{}集", ep_idx + 1), trimmed.to_string())
            };

            if !url.is_empty() {
                episodes.push(Episode { name, url });
            }
        }

        if !episodes.is_empty() {
            routes.push(PlayRoute {
                name: route_name,
                episodes,
            });
        }
    }
    routes
}

fn stable_id(prefix: &str, key_str: &str) -> String {
    let mut hash: u64 = 0xcbf29ce484222325;
    for b in key_str.trim().trim_end_matches('/').as_bytes() {
        hash ^= *b as u64;
        hash = hash.wrapping_mul(0x100000001b3);
    }
    format!("{}_{:012x}", prefix, hash & 0xffffffffffff)
}

fn ext_to_option(ext: Option<&Value>) -> Option<String> {
    match ext {
        None | Some(Value::Null) => None,
        Some(Value::String(s)) => {
            let t = s.trim();
            if t.is_empty() {
                None
            } else {
                Some(t.to_string())
            }
        }
        Some(other) => Some(other.to_string()),
    }
}

/// 解析完整 TVBox / 多仓 / MacCMS 订阅 JSON（提取可用 HTTP/T4 站点、IPTV 直播源、官采解析接口，统计 Android DEX 源数量）
fn decode_base64_bytes(input: &str) -> Option<Vec<u8>> {
    let mut out = Vec::with_capacity(input.len() * 3 / 4);
    let mut buf: u32 = 0;
    let mut bits: u8 = 0;
    for b in input.bytes() {
        let val = match b {
            b'A'..=b'Z' => b - b'A',
            b'a'..=b'z' => b - b'a' + 26,
            b'0'..=b'9' => b - b'0' + 52,
            b'+' | b'-' => 62,
            b'/' | b'_' => 63,
            b'=' | b'\r' | b'\n' | b' ' | b'\t' => continue,
            _ => return None,
        };
        buf = (buf << 6) | (val as u32);
        bits += 6;
        if bits >= 8 {
            bits -= 8;
            out.push(((buf >> bits) & 0xff) as u8);
        }
    }
    if out.is_empty() {
        None
    } else {
        Some(out)
    }
}

fn decode_embedded_base64_payload(raw: &str) -> Option<String> {
    let bytes = raw.as_bytes();
    let is_b64 = |b: u8| b.is_ascii_alphanumeric() || b == b'+' || b == b'/' || b == b'=';
    let mut end = bytes.len();
    while end > 0 {
        while end > 0 && !is_b64(bytes[end - 1]) {
            end -= 1;
        }
        if end == 0 {
            break;
        }
        let mut start = end;
        while start > 0 && is_b64(bytes[start - 1]) {
            start -= 1;
        }
        let seg_len = end - start;
        if seg_len >= 64 {
            let aligned_len = (seg_len / 4) * 4;
            if aligned_len >= 64 {
                if let Ok(seg) = std::str::from_utf8(&bytes[start..start + aligned_len]) {
                    if let Some(decoded_bytes) = decode_base64_bytes(seg) {
                        let decoded = String::from_utf8_lossy(&decoded_bytes);
                        if decoded.contains('{')
                            && (decoded.contains("\"sites\"") || decoded.contains("\"urls\""))
                        {
                            return Some(decoded.into_owned());
                        }
                    }
                }
            }
        }
        end = start;
    }
    None
}

fn decode_cbc_payload(raw: &str) -> Option<String> {
    let hex_str: String = raw.chars().filter(|c| !c.is_whitespace()).collect();
    if hex_str.len() < 64 || hex_str.len() % 2 != 0 || !hex_str.bytes().all(|b| b.is_ascii_hexdigit()) {
        return None;
    }
    let mut data = Vec::with_capacity(hex_str.len() / 2);
    for chunk in hex_str.as_bytes().chunks_exact(2) {
        let hi = (chunk[0] as char).to_digit(16)? as u8;
        let lo = (chunk[1] as char).to_digit(16)? as u8;
        data.push((hi << 4) | lo);
    }
    if !data.starts_with(&[0x24, 0x23]) {
        return None;
    }
    let sep_rel = data[2..].windows(2).position(|w| w == [0x23, 0x24])?;
    let sep_idx = 2 + sep_rel;
    let key_bytes = &data[2..sep_idx];
    if key_bytes.is_empty() || key_bytes.len() > 16 || !key_bytes.iter().all(|b| b.is_ascii()) {
        return None;
    }
    let rest = &data[sep_idx + 2..];
    if rest.len() < 13 + 16 {
        return None;
    }
    let cipher_len = rest.len() - 13;
    if cipher_len == 0 || cipher_len % 16 != 0 {
        return None;
    }
    let cipher_bytes = &rest[..cipher_len];
    let iv_bytes = &rest[cipher_len..];

    let mut key = [0x30u8; 16];
    key[..key_bytes.len()].copy_from_slice(key_bytes);
    let mut iv = [0x30u8; 16];
    iv[..iv_bytes.len()].copy_from_slice(iv_bytes);

    let decrypted = cbc::Decryptor::<aes::Aes128>::new_from_slices(&key, &iv)
        .ok()?
        .decrypt_padded_vec_mut::<Pkcs7>(cipher_bytes)
        .ok()?;
    let text = String::from_utf8(decrypted).ok()?;
    let trimmed = text.trim_start_matches('\u{feff}').trim_start();
    if trimmed.starts_with('{') || trimmed.starts_with('[') {
        Some(text)
    } else {
        None
    }
}

pub fn extract_tvbox_json_text(raw: &str) -> String {
    let cleaned = clean_json5(raw);
    let trimmed = cleaned.trim();
    if trimmed.starts_with('{') || trimmed.starts_with('[') {
        return trimmed.to_string();
    }
    if let Some(pos) = raw.find("**") {
        let tail = raw.get(pos + 2..).unwrap_or("").trim();
        if let Some(bytes) = decode_base64_bytes(tail) {
            if let Ok(decoded) = String::from_utf8(bytes) {
                let c = clean_json5(&decoded);
                let ct = c.trim();
                if ct.starts_with('{') || ct.starts_with('[') {
                    return ct.to_string();
                }
            }
        }
    }
    if let Some(decoded) = decode_embedded_base64_payload(raw) {
        let c = clean_json5(&decoded);
        let ct = c.trim();
        if ct.starts_with('{') || ct.starts_with('[') {
            return ct.to_string();
        }
    }
    if let Some(decoded) = decode_cbc_payload(raw) {
        let c = clean_json5(&decoded);
        let ct = c.trim();
        if ct.starts_with('{') || ct.starts_with('[') {
            return ct.to_string();
        }
    }
    if let Some(bytes) = decode_base64_bytes(raw.trim()) {
        if let Ok(decoded) = String::from_utf8(bytes) {
            let c = clean_json5(&decoded);
            let ct = c.trim();
            if ct.starts_with('{') || ct.starts_with('[') {
                return ct.to_string();
            }
        }
    }
    trimmed.to_string()
}

pub fn resolve_relative_url(raw: &str, base_url: Option<&str>) -> String {
    let trimmed = raw.trim();
    if trimmed.is_empty()
        || trimmed.starts_with("http://")
        || trimmed.starts_with("https://")
        || trimmed.starts_with("clan://")
        || trimmed.starts_with("file://")
    {
        return trimmed.to_string();
    }
    if (trimmed.starts_with("./") || trimmed.starts_with("../") || trimmed.starts_with('/'))
        && base_url.is_some()
    {
        if let Some(base) = base_url.and_then(|u| url::Url::parse(u).ok()) {
            if let Ok(joined) = base.join(trimmed) {
                return joined.to_string();
            }
        }
    }
    trimmed.to_string()
}

pub fn split_jar_and_md5(raw: &str, base_url: Option<&str>) -> (Option<String>, Option<String>) {
    let trimmed = raw.trim();
    if trimmed.is_empty() {
        return (None, None);
    }
    let lower = trimmed.to_ascii_lowercase();
    let (url_part, md5_part) = if let Some(idx) = lower.find(";md5;") {
        let u = trimmed.get(..idx).unwrap_or("").trim();
        let m = trimmed.get(idx + 5..).unwrap_or("").trim();
        (u, if m.is_empty() { None } else { Some(m.to_string()) })
    } else {
        (trimmed, None)
    };
    if url_part.is_empty() {
        return (None, md5_part);
    }
    (Some(resolve_relative_url(url_part, base_url)), md5_part)
}

fn parse_bool_flag(v: Option<&Value>, default: bool) -> bool {
    match v {
        Some(Value::Bool(b)) => *b,
        Some(Value::Number(n)) => n.as_i64().map(|x| x != 0).unwrap_or(default),
        Some(Value::String(s)) => {
            let t = s.trim().to_ascii_lowercase();
            if t.is_empty() {
                default
            } else {
                matches!(t.as_str(), "1" | "true" | "yes")
            }
        }
        _ => default,
    }
}

fn classify_site_type(
    site_type: i64,
    api: &str,
    ext: Option<&str>,
    has_jar: bool,
) -> Option<&'static str> {
    let api_l = api.to_ascii_lowercase();
    let ext_l = ext.unwrap_or("").to_ascii_lowercase();
    let is_http = api_l.starts_with("http://") || api_l.starts_with("https://");
    match site_type {
        0 if is_http => Some("maccms_xml"),
        4 if is_http => Some("tvbox_t4"),
        1 if is_http => Some("maccms_v10"),
        3 => {
            if api_l.ends_with(".py") || api_l.contains("py_") || ext_l.ends_with(".py") {
                Some("spider_py")
            } else if api_l.ends_with(".js")
                || api_l == "drpy"
                || api_l.contains("drpy")
                || ext_l.ends_with(".js")
            {
                Some("spider_js")
            } else if api_l.starts_with("csp_") || has_jar {
                Some("spider_jar")
            } else if is_http {
                Some("spider_catvod")
            } else {
                Some("spider_jar")
            }
        }
        _ => {
            if api_l.starts_with("csp_") {
                Some("spider_jar")
            } else if is_http {
                Some("maccms_v10")
            } else {
                None
            }
        }
    }
}

pub fn parse_subscription_bundle(raw: &str) -> Result<ParsedBundle> {
    parse_subscription_bundle_with_base(raw, None)
}

pub fn parse_subscription_bundle_with_base(
    raw: &str,
    base_url: Option<&str>,
) -> Result<ParsedBundle> {
    let cleaned = extract_tvbox_json_text(raw.trim_start_matches('\u{FEFF}').trim());
    let trimmed = cleaned.trim_start_matches('\u{FEFF}').trim();
    if trimmed.is_empty() {
        return Err(anyhow!("订阅内容为空"));
    }

    let val: Value =
        serde_json::from_str(trimmed).map_err(|e| anyhow!("订阅 JSON 解析失败: {}", e))?;

    let mut bundle = ParsedBundle::default();
    if let Some(spider_raw) = val.get("spider").and_then(|v| v.as_str()) {
        let (jar_url, jar_md5) = split_jar_and_md5(spider_raw, base_url);
        bundle.spider_jar_url = jar_url;
        bundle.spider_jar_md5 = jar_md5;
    }

    // 1. 多仓 urls 列表
    for key in ["urls", "storeHouse", "storehouse"] {
        if let Some(urls) = val.get(key).and_then(|v| v.as_array()) {
            for u in urls {
               if let Some(repo_url) = u.get("url").and_then(|v| v.as_str()) {
                   let ru = repo_url.trim();
                   let normalized = if ru.get(..7).map_or(false, |p| p.eq_ignore_ascii_case("http://")) {
                      format!("http://{}", ru.get(7..).unwrap_or(""))
                      } else if ru.get(..8).map_or(false, |p| p.eq_ignore_ascii_case("https://")) {
                       format!("https://{}", ru.get(8..).unwrap_or(""))
                           
} else {
                       resolve_relative_url(ru, base_url)
                       };
                   if (normalized.starts_with("http://") || normalized.starts_with("https://"))
                       && !bundle.sub_repo_urls.contains(&normalized) {
                       bundle.sub_repo_urls.push(normalized);
                   }
               }
            }
        }}
        
    // 2. 影视站点 sites
    if let Some(sites) = val.get("sites").and_then(|v| v.as_array()) {
        for site in sites {
     let raw_api = site.get("api").and_then(|v| v.as_str()).unwrap_or("").trim();
            let key_str = site.get("key").and_then(|v| v.as_str()).unwrap_or("").trim(); let name_str = site.get("name").and_then(|v| v.as_str()).unwrap_or("").trim(); if key_str.is_empty() || name_str.is_empty() || raw_api.is_empty() || raw_api.len() > 4096 {
                continue;
            }
            let api = resolve_relative_url(raw_api, base_url);
            let site_type = site.get("type").and_then(|v| v.as_i64()).unwrap_or(1);
            let ext = ext_to_option(site.get("ext")).map(|e| {
                if e.starts_with("./") || e.starts_with("../") {
                    resolve_relative_url(&e, base_url)
                } else {
                    e
                }
            });
            let (site_jar_url, site_jar_md5) = site
                .get("jar")
                .and_then(|v| v.as_str())
                .map(|j| split_jar_and_md5(j, base_url))
                .unwrap_or((None, None));
            let ext = ext.map(|mut s| { if s.len() > 128 * 1024 { let mut end = 128 * 1024; while !s.is_char_boundary(end) { end -= 1; } s.truncate(end); } s }); let has_jar = site_jar_url.is_some() || bundle.spider_jar_url.is_some();

            let Some(source_type) = classify_site_type(site_type, &api, ext.as_deref(), has_jar) else {
                continue;
            };

            let (jar_url, jar_md5) = if source_type == "spider_jar" {
                if site_jar_url.is_some() {
                    (site_jar_url, site_jar_md5)
                } else {
                    (bundle.spider_jar_url.clone(), bundle.spider_jar_md5.clone())
                }
            } else {
                (site_jar_url, site_jar_md5)
            };

            match source_type {
                "spider_jar" => bundle.spider_jar_count += 1,
                "spider_js" => bundle.spider_js_count += 1,
                "spider_py" => bundle.spider_py_count += 1,
                _ => {}
            }
            

            let name = site
                .get("name")
                .and_then(|v| v.as_str())
                .unwrap_or("未命名源")
                .trim()
                .to_string();
            let id = site
                .get("key")
                .and_then(|v| v.as_str())
                .filter(|s| !s.trim().is_empty())
                .map(|s| s.trim().to_string())
              .unwrap_or_else(|| {
                    stable_id(
                        "src",
                        &format!("{}|{}|{}", api, ext.as_deref().unwrap_or(""), name),
                    )
                });
            let searchable = parse_bool_flag(site.get("searchable"), true);
            let quick_search = parse_bool_flag(site.get("quickSearch"), true);

            bundle.sources.push(SourceSite {
                id,
                name,
                api: api.trim_end_matches('/').to_string(),
                enabled: true,
                avg_latency_ms: 800,
                failure_count: 0,
                last_ok_at: None,
                source_type: source_type.to_string(),
                ext,
                jar_url,
                jar_md5,
                searchable,
                quick_search,
                base_url: base_url.map(|s| s.to_string()),
                group_name: None,
            });

        }
    } else if let Some(arr) = val.as_array() {
        for item in arr {
            if let Some(api) = item.get("api").and_then(|v| v.as_str()) {
                let api = api.trim();
                if !api.starts_with("http://") && !api.starts_with("https://") {
                    continue;
                }
                let name = item
                    .get("name")
                    .and_then(|v| v.as_str())
                    .unwrap_or("自定义源")
                    .trim()
                    .to_string();
                let id = item
                    .get("id")
                    .and_then(|v| v.as_str())
                    .filter(|s| !s.is_empty())
                    .map(|s| s.to_string())
                    .unwrap_or_else(|| stable_id("src", api));
                let st = item
                    .get("source_type")
                    .and_then(|v| v.as_str())
                    .unwrap_or("maccms_v10")
                    .to_string();
                bundle.sources.push(SourceSite {
                    id,
                    name,
                    api: api.trim_end_matches('/').to_string(),
                    enabled: item.get("enabled").and_then(|v| v.as_bool()).unwrap_or(true),
                    avg_latency_ms: 800,
                    failure_count: 0,
                    last_ok_at: None,
                    source_type: st,
                    ext: ext_to_option(item.get("ext")),
                jar_url: None,
                jar_md5: None,
                searchable: true,
                quick_search: true,
                base_url: None,
                group_name: None,    
                });
            }
        }
    } else if let Some(api) = val.get("api").and_then(|v| v.as_str()) {
        let api = api.trim();
        if api.starts_with("http://") || api.starts_with("https://") {
            let name = val
                .get("name")
                .and_then(|v| v.as_str())
                .unwrap_or("自定义源")
                .trim()
                .to_string();
            let site_type = val.get("type").and_then(|v| v.as_i64()).unwrap_or(1);
            bundle.sources.push(SourceSite {
                id: stable_id("src", api),
                name,
                api: api.trim_end_matches('/').to_string(),
                enabled: true,
                avg_latency_ms: 800,
                failure_count: 0,
                last_ok_at: None,
                source_type: match site_type {
                    0 => "maccms_xml".to_string(),
                    4 => "tvbox_t4".to_string(),
                    _ => "maccms_v10".to_string(),
                },
                ext: ext_to_option(val.get("ext")),
                jar_url: None,
                jar_md5: None,
                searchable: true,
                quick_search: true,
                base_url: None,
                group_name: None,
            });
        }
    }

    // 3. 直播源 lives
    if let Some(lives) = val.get("lives").and_then(|v| v.as_array()) {
        for live in lives {
            if let Some(url) = live.get("url").and_then(|v| v.as_str()) {
                let u = url.trim();
                if !u.starts_with("http://") && !u.starts_with("https://") {
                    continue;
                }
                let name = live
                    .get("name")
                    .and_then(|v| v.as_str())
                    .unwrap_or("IPTV 直播")
                    .trim()
                    .to_string();
                let ua = live
                    .get("ua")
                    .and_then(|v| v.as_str())
                    .map(|s| s.trim().to_string())
                    .filter(|s| !s.is_empty());
                bundle.lives.push(LiveSource {
                    id: stable_id("live", u),
                    name,
                    url: u.to_string(),
                    ua,
                    enabled: true,
                });
            }
            // 兼容 TVBox channels 嵌套写法
            if let Some(channels) = live.get("channels").and_then(|v| v.as_array()) {
                for ch in channels {
                    if let Some(urls) = ch.get("urls").and_then(|v| v.as_array()) {
                        for item in urls {
                            if let Some(u) = item.as_str() {
                                let trimmed_u = u.trim();
                                if trimmed_u.starts_with("http://") || trimmed_u.starts_with("https://") {
                                    let name = ch
                                        .get("name")
                                        .and_then(|v| v.as_str())
                                        .unwrap_or("直播源")
                                        .trim()
                                        .to_string();
                                    bundle.lives.push(LiveSource {
                                        id: stable_id("live", trimmed_u),
                                        name,
                                        url: trimmed_u.to_string(),
                                        ua: None,
                                        enabled: true,
                                    });
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // 4. 官采解析接口 parses
    if let Some(parses) = val.get("parses").and_then(|v| v.as_array()) {
        for p in parses {
            if let Some(url) = p.get("url").and_then(|v| v.as_str()) {
                let u = url.trim();
                if !u.starts_with("http://") && !u.starts_with("https://") {
                    continue;
                }
                let name = p
                    .get("name")
                    .and_then(|v| v.as_str())
                    .unwrap_or("解析")
                    .trim()
                    .to_string();
                let parse_type = p.get("type").and_then(|v| v.as_i64()).unwrap_or(0);
                bundle.parses.push(ParseEndpoint {
                    name,
                    url: u.to_string(),
                    parse_type,
                });
            }
        }
    }

    Ok(bundle)
}

pub fn is_catpaw_bundle_text(text: &str) -> bool {
    text.contains("globalThis.websiteBundle")
        || text.contains("registerCatpawLogRoutes")
        || (text.contains("catServerFactory") && text.contains("video:{sites:[]}"))
}

pub fn parse_catpaw_config_json(
    config: &Value,
    bundle_url: &str,
    custom_name: Option<&str>,
) -> ParsedBundle {
    let mut bundle = ParsedBundle::default();
    let sites = config
        .get("video")
        .and_then(|v| v.get("sites"))
        .or_else(|| config.get("sites"))
        .and_then(Value::as_array);
    let Some(arr) = sites else {
        return bundle;
    };

    let base_group = custom_name
        .map(str::trim)
        .filter(|s| !s.is_empty())
        .map(str::to_string)
        .unwrap_or_else(|| {
            reqwest::Url::parse(bundle_url)
                .ok()
                .and_then(|u| u.host_str().map(str::to_string))
                .unwrap_or_else(|| "猫爪源".to_string())
        });
    let group_name = if base_group.starts_with("猫爪·") || base_group.starts_with("JS·") {
        base_group
    } else {
        format!("猫爪·{base_group}")
    };

    let mut hasher = std::collections::hash_map::DefaultHasher::new();
    std::hash::Hash::hash(bundle_url, &mut hasher);
    let prefix = format!("catpaw_{:x}", std::hash::Hasher::finish(&hasher));

    for site in arr {
        let key = site
            .get("key")
            .and_then(Value::as_str)
            .map(str::trim)
            .unwrap_or("");
        let name = site
            .get("name")
            .and_then(Value::as_str)
            .map(str::trim)
            .unwrap_or("");
        let api = site
            .get("api")
            .and_then(Value::as_str)
            .map(str::trim)
            .unwrap_or("");
        if key.is_empty() || name.is_empty() || api.is_empty() {
            continue;
        }
        if key.eq_ignore_ascii_case("nodejs_baseset") || key.eq_ignore_ascii_case("baseset") {
            continue;
        }
        let site_type = site.get("type").and_then(Value::as_i64);
        if matches!(site_type, Some(0 | 4 | 7))
            || api.starts_with("/spider/push/")
            || api.starts_with("/spider/webpage/")
            || api.ends_with("/0")
            || api.ends_with("/4")
        {
            continue;
        }
        let ext = ext_to_option(site.get("ext"));
        let searchable = site
            .get("searchable")
            .and_then(Value::as_i64)
            .map(|v| v != 0)
            .unwrap_or(true);
        let quick_search = site
            .get("quickSearch")
            .and_then(Value::as_i64)
            .map(|v| v != 0)
            .unwrap_or(searchable);
        bundle.sources.push(SourceSite {
            id: format!("{prefix}_{key}"),
            name: name.to_string(),
            api: api.to_string(),
            enabled: true,
            avg_latency_ms: 600,
            failure_count: 0,
            last_ok_at: None,
            source_type: "spider_catpaw".to_string(),
            ext,
            jar_url: None,
            jar_md5: None,
            searchable,
            quick_search,
            base_url: Some(bundle_url.to_string()),
            group_name: Some(group_name.clone()),
        });
    }
    bundle.spider_js_count = bundle.sources.len();
    bundle
}

pub async fn import_catpaw_subscription(
    catpaw_bridge_base: &str,
    bundle_url: &str,
    custom_name: Option<&str>,
) -> Result<ParsedBundle> {
    let local_client = reqwest::Client::builder()
        .no_proxy()
        .timeout(Duration::from_secs(90))
        .build()?;
    let endpoint = format!("{}/catpaw/import", catpaw_bridge_base.trim_end_matches('/'));
    let resp = local_client
        .post(&endpoint)
        .json(&serde_json::json!({ "url": bundle_url }))
        .send()
        .await
        .map_err(|e| anyhow!("CatPawOpen 本地托管服务请求失败: {e}"))?;
    let status = resp.status();
    let text = resp.text().await.unwrap_or_default();
    if !status.is_success() {
        return Err(anyhow!("CatPawOpen 导入失败 ({status}): {text}"));
    }
    let val: Value = serde_json::from_str(&text)
        .map_err(|e| anyhow!("CatPawOpen 返回配置解析失败: {e}"))?;
    let config = val.get("config").unwrap_or(&val);
    let bundle = parse_catpaw_config_json(config, bundle_url, custom_name);
    if bundle.sources.is_empty() {
        return Err(anyhow!("CatPawOpen 配置中未发现可用视频站点"));
    }
    Ok(bundle)
}

/// 兼容旧调用：仅返回可点播站点列表
pub fn parse_subscription_json(raw: &str) -> Result<Vec<SourceSite>> {
    Ok(parse_subscription_bundle(raw)?.sources)
}

async fn fetch_text_tvbox(client: &Client, url: &str) -> Result<String> {
   let req = if let Ok(mut parsed) = reqwest::Url::parse(url) {
       let user = parsed.username().to_string();
if !user.is_empty() {
let pass = parsed.password().map(|p| p.to_string());
let _ = parsed.set_username("");
let _ = parsed.set_password(None);
client.get(parsed.as_str()).basic_auth(user, pass)
} else {
    client.get(url)
}
} else {
    client.get(url)
};
    let url_no_query = url.split(['?', '#']).next().unwrap_or(url).to_ascii_lowercase();
    let timeout_secs = if url_no_query.ends_with(".js") || url_no_query.ends_with(".js.md5") {
        60
    } else {
        20
    };
    let resp = req
        .header("User-Agent", TVBOX_USER_AGENT)
        .timeout(Duration::from_secs(timeout_secs))
        .send()
        .await
        .map_err(|e| anyhow!("请求在线订阅失败: {}", e))?;
    if !resp.status().is_success() {
        return Err(anyhow!("请求在线订阅返回状态码 {}", resp.status()));
    }
    let bytes = resp.bytes().await?;
    Ok(String::from_utf8_lossy(&bytes).into_owned())
}

fn try_resolve_local_path(input: &str) -> Option<std::path::PathBuf> {

let trimmed = input.trim();
if let Some(rest) = trimmed.strip_prefix("file://") {
let rest = if rest.starts_with('/') && rest.as_bytes().get(2) == Some(&b':') { &rest[1..] } else { rest };
if rest.is_empty() { return None; }
return Some(std::path::PathBuf::from(rest));
}
if let Some(rest) = trimmed.strip_prefix("clan://localhost/") {
let cleaned = rest.trim_start_matches('/');
if cleaned.is_empty() { return None; }
return Some(std::path::PathBuf::from(format!("/sdcard/{cleaned}")));
}
if trimmed.starts_with('/') {
return Some(std::path::PathBuf::from(trimmed));
}
let bytes = trimmed.as_bytes();
if bytes.len() >= 3 && bytes[0].is_ascii_alphabetic() && bytes[1] == b':' && (bytes[2] == b'\\' || bytes[2] == b'/') {
return Some(std::path::PathBuf::from(trimmed));
}
None
}

/// 智能导入在线订阅（支持 TVBox 单仓/多仓、T4 远程源、MacCMS JSON/XML、M3U/TXT 直播源）
pub async fn import_subscription_bundle(
        client: &Client,
    input: &str,
    custom_name: Option<&str>,
) -> Result<ParsedBundle> {
    let trimmed = input.trim();
    let resolved_group = custom_name
        .map(str::trim)
        .filter(|s| !s.is_empty())
        .map(str::to_string)
        .or_else(|| {
            try_resolve_local_path(trimmed)
                .and_then(|p| p.file_stem().map(|s| s.to_string_lossy().into_owned()))
                .filter(|s| !s.is_empty())
        })
        .or_else(|| {
            reqwest::Url::parse(trimmed)
                .ok()
                .and_then(|u| u.host_str().map(str::to_string))
                .filter(|s| !s.is_empty())
        });
    let mut bundle = import_subscription_bundle_inner(client, input, custom_name).await?;
    let sub_prefix = (!trimmed.is_empty()).then(|| stable_id("sub", trimmed));
    let url_no_query = trimmed.split(['?', '#']).next().unwrap_or(trimmed).to_ascii_lowercase();
    let is_catvod_url = url_no_query.ends_with(".js.md5") || url_no_query.ends_with(".js");
    let has_custom_name = custom_name.map(str::trim).is_some_and(|s| !s.is_empty());
    let all_py_sources = !bundle.sources.is_empty()
            && bundle.sources.iter().all(|s| s.source_type == "spider_py");
    let all_js_sources = !bundle.sources.is_empty()
        && bundle
            .sources
            .iter()
            .all(|s| s.source_type == "spider_js" || s.source_type == "spider_catvod");
    let all_hiker_sources = !bundle.sources.is_empty() && bundle.sources.iter().all(|s| s.api.to_ascii_lowercase().ends_with(".hiker"));
    let all_stremio_sources = !bundle.sources.is_empty() && bundle.sources.iter().all(|s| s.api.to_ascii_lowercase().starts_with("stremio://"));
    let all_kazumi_sources = !bundle.sources.is_empty() && bundle.sources.iter().all(|s| s.api.to_ascii_lowercase().starts_with("kazumi://"));
    let all_uzvideo_sources = !bundle.sources.is_empty() && bundle.sources.iter().all(|s| s.api.to_ascii_lowercase().starts_with("uzvideo://"));
    let type_prefix = if all_hiker_sources {
        "[海阔] "
    } else if all_stremio_sources {
        "[Stremio] "
    } else if all_kazumi_sources {
        "[Kazumi] "
    } else if all_uzvideo_sources {
        "[uz影视] "
    } else if is_catvod_url || all_js_sources {
        "[猫影视] "
        } else if all_py_sources {
        "[PY源] "
    } else if !bundle.sub_repo_urls.is_empty() {
        "[多仓] "
    } else {
        "[单仓] "
    };
    let resolved_group = if all_py_sources && bundle.sources.len() == 1 && !has_custom_name {
        Some("Python 源".to_string())
            } else {
        resolved_group.map(|g| {
        if g.starts_with('[') {
            g
        } else {
            format!("{}{}", type_prefix, g)
        }
    })
    };
    for src in &mut bundle.sources {
        if let Some(ref group) = resolved_group {
            src.group_name = Some(group.clone());
        }
        if let Some(ref sub_prefix) = sub_prefix {
            if !src.id.starts_with(sub_prefix.as_str()) {
                src.id = format!("{}_{}", sub_prefix, src.id);
            }
        }
    }
    Ok(bundle)
}

fn extract_hiker_title(raw: &str) -> Option<String> {
    let trimmed = raw.trim();
    let json_text = if let Some(idx) = trimmed.find("base64://") {
        let mut tail = trimmed[idx + "base64://".len()..].trim();
        if let Some(after_first) = tail.strip_prefix('@') {
            if let Some(second_at) = after_first.find('@') {
                let inline_title = after_first[..second_at].trim();
                let b64 = after_first[second_at + 1..]
                    .split_whitespace()
                    .next()
                    .unwrap_or("");
                if let Some(bytes) = decode_base64_bytes(b64) {
                    if let Ok(s) = String::from_utf8(bytes) {
                        if let Ok(v) = serde_json::from_str::<serde_json::Value>(&s) {
                            if let Some(t) = v.get("title").and_then(|x| x.as_str()).map(str::trim).filter(|x| !x.is_empty()) {
                                return Some(t.to_string());
                            }
                        }
                    }
                }
                if !inline_title.is_empty() {
                    return Some(inline_title.to_string());
                }
            }
        }
        tail = tail.split_whitespace().next().unwrap_or("");
        decode_base64_bytes(tail).and_then(|b| String::from_utf8(b).ok())?
    } else if trimmed.starts_with('{') {
        trimmed.to_string()
    } else {
        return None;
    };
    let v: serde_json::Value = serde_json::from_str(&json_text).ok()?;
    v.get("title")
        .and_then(|x| x.as_str())
        .map(str::trim)
        .filter(|x| !x.is_empty())
        .map(str::to_string)
}

async fn import_subscription_bundle_inner(
    client: &Client,
    input: &str,
    custom_name: Option<&str>,
) -> Result<ParsedBundle> {
    let trimmed = input.trim();
    if trimmed.is_empty() {
        return Err(anyhow!("请输入订阅 URL 或 JSON 内容"));
    }

    if trimmed.starts_with('{') || trimmed.starts_with('[') || trimmed.starts_with("/*") || trimmed.starts_with("//") {
        return parse_subscription_bundle(trimmed);
    }



    if trimmed.contains("home_rule_v2") && trimmed.contains("base64://") {
        let temp_path = std::env::temp_dir().join(format!("solis_hiker_{}.hiker", stable_id("hiker", trimmed)));
        tokio::fs::write(&temp_path, trimmed).await?;
        let path_str = temp_path.display().to_string();
        let name = custom_name
            .filter(|s| !s.trim().is_empty())
            .map(|s| s.trim().to_string())
            .or_else(|| extract_hiker_title(trimmed))
            .unwrap_or_else(|| "海阔规则".to_string());
        return Ok(ParsedBundle {
            sources: vec![SourceSite {
                id: stable_id("src", &path_str),
                name,
                api: path_str,
                enabled: true,
                avg_latency_ms: 800,
                failure_count: 0,
                last_ok_at: None,
                source_type: "spider_js".to_string(),
                ext: None,
                jar_url: None,
                jar_md5: None,
                searchable: true,
                quick_search: true,
                base_url: None,
                group_name: Some("海阔规则".to_string()),
            }],
            spider_js_count: 1,
            ..Default::default()
        });
    }

    if trimmed.starts_with("#EXTM3U") || trimmed.contains(",#genre#") {
let temp_path = std::env::temp_dir().join(format!("solis_local_live_{}.m3u", stable_id("live", trimmed)));
tokio::fs::write(&temp_path, trimmed).await?;
let name = custom_name.filter(|s| !s.trim().is_empty()).map(|s| s.trim().to_string()).unwrap_or_else(|| "本地直播源".to_string());
return Ok(ParsedBundle {
lives: vec![LiveSource {
id: stable_id("live", trimmed),
name,
url: temp_path.display().to_string(),
ua: Some(TVBOX_USER_AGENT.to_string()),
enabled: true,
}],
..Default::default()
});
}

if trimmed.contains("**") {
return parse_subscription_bundle(trimmed);
}

if let Some(path) = try_resolve_local_path(trimmed) {
let ext = path.extension().and_then(|e| e.to_str()).map(|e| e.to_ascii_lowercase()).unwrap_or_default();
let path_str = path.display().to_string();
let default_name = path.file_stem().and_then(|s| s.to_str()).filter(|s| !s.is_empty()).unwrap_or("本地源").to_string();
let name = custom_name.filter(|s| !s.trim().is_empty()).map(|s| s.trim().to_string()).unwrap_or(default_name);
match ext.as_str() {
"hiker" => {
let file_title = tokio::fs::read_to_string(&path).await.ok().and_then(|c| extract_hiker_title(&c));
let resolved_name = custom_name
    .filter(|s| !s.trim().is_empty())
    .map(|s| s.trim().to_string())
    .or(file_title)
    .unwrap_or(name);
return Ok(ParsedBundle {
sources: vec![SourceSite {
id: stable_id("src", &path_str),
name: resolved_name,
api: path_str,
enabled: true,
avg_latency_ms: 800,
failure_count: 0,
last_ok_at: None,
source_type: "spider_js".to_string(),
ext: None,
jar_url: None,
jar_md5: None,
searchable: true,
quick_search: true,
base_url: None,
    group_name: Some("海阔规则".to_string()),
}],
spider_js_count: 1,
..Default::default()
});
}
"js" => {
return Ok(ParsedBundle {
sources: vec![SourceSite {
id: stable_id("src", &path_str),
name,
api: path_str,
enabled: true,
avg_latency_ms: 800,
failure_count: 0,
last_ok_at: None,
source_type: "spider_js".to_string(),
ext: None,
jar_url: None,
jar_md5: None,
searchable: true,
quick_search: true,
base_url: None,
    group_name: None,
}],
spider_js_count: 1,
..Default::default()
});
}
"py" => {
return Ok(ParsedBundle {
sources: vec![SourceSite {
id: stable_id("src", &path_str),
name,
api: path_str,
enabled: true,
avg_latency_ms: 800,
failure_count: 0,
last_ok_at: None,
source_type: "spider_py".to_string(),
ext: None,
jar_url: None,
jar_md5: None,
searchable: true,
quick_search: true,
base_url: None,
    group_name: None,
}],
spider_py_count: 1,
..Default::default()
});
}
"jar" => {
return Ok(ParsedBundle {
sources: vec![SourceSite {
id: stable_id("src", &path_str),
name,
api: "csp_LocalJar".to_string(),
enabled: true,
avg_latency_ms: 800,
failure_count: 0,
last_ok_at: None,
source_type: "spider_jar".to_string(),
ext: None,
jar_url: Some(path_str.clone()),
jar_md5: None,
searchable: true,
quick_search: true,
base_url: None,
    group_name: None,
}],
spider_jar_url: Some(path_str),
spider_jar_count: 1,
..Default::default()
});
}
"m3u" | "m3u8" => {
return Ok(ParsedBundle {
lives: vec![LiveSource {
id: stable_id("live", &path_str),
name,
url: path_str,
ua: Some(TVBOX_USER_AGENT.to_string()),
enabled: true,
}],
..Default::default()
});
}
_ => {
let content = tokio::fs::read_to_string(&path).await?;
let base = url::Url::from_file_path(&path).ok().map(|u| u.to_string());
if let Ok(bundle) = parse_subscription_bundle_with_base(&content, base.as_deref()) {
    if !bundle.sources.is_empty() || !bundle.lives.is_empty() || !bundle.parses.is_empty() || !bundle.sub_repo_urls.is_empty() || bundle.skipped_android_dex > 0 {
            return Ok(bundle);
    }
}
    if content.contains("#EXTM3U") || content.contains(",#genre#") {
return Ok(ParsedBundle {
lives: vec![LiveSource {
id: stable_id("live", &path_str),
name,
url: path_str,
ua: Some(TVBOX_USER_AGENT.to_string()),
enabled: true,
}],
..Default::default()
});
}
let base = url::Url::from_file_path(&path).ok().map(|u| u.to_string());
return parse_subscription_bundle_with_base(&content, base.as_deref());
}
}
    }
    let normalized_stremio_owned;
    let trimmed = if trimmed.to_ascii_lowercase().starts_with("stremio://") {
        normalized_stremio_owned = format!("https://{}", &trimmed[10..]);
        normalized_stremio_owned.as_str()
    } else {
        trimmed
    };
    if !trimmed.starts_with("http://") && !trimmed.starts_with("https://") {
        return Err(anyhow!("订阅地址必须以 http:// 或 https:// 开头"));
    }
    let url_no_query = trimmed.split(['?', '#']).next().unwrap_or(trimmed);
    let lower_path = url_no_query.to_ascii_lowercase();
    let is_js_md5 = lower_path.ends_with(".js.md5");
    let is_catvod_js_url = is_js_md5 || lower_path.ends_with(".js");
    let fetch_url = if is_js_md5 {
        if let Some(q_idx) = trimmed.find(['?', '#']) {
            if let (Some(base), Some(rest)) = (trimmed.get(..q_idx), trimmed.get(q_idx..)) {
                if let Some(stripped) = strip_suffix_ignore_ascii_case(base, ".md5") {
                    format!("{}{}", stripped, rest)
                } else {
                    trimmed.to_string()
                }
            } else {
                trimmed.to_string()
            }
        } else if let Some(stripped) = strip_suffix_ignore_ascii_case(trimmed, ".md5") {
            stripped.to_string()
        } else {
            trimmed.to_string()
        }
    } else {
        trimmed.to_string()
    };
    let text = fetch_text_tvbox(client, &fetch_url).await?;
    let trimmed_text = text.trim();
    if let Some(extra_bundle) = parse_extra_ecosystem_bundle(trimmed_text, &fetch_url, custom_name) {
        return Ok(extra_bundle);
    }
    if is_catvod_js_url {
        if let Ok(bundle) = parse_subscription_bundle_with_base(&text, Some(&fetch_url)) {
            if !bundle.sources.is_empty() {
                return Ok(bundle);
            }
        }
        let catvod_bundle = parse_catvod_js_bundle(&text, &fetch_url);
        if !catvod_bundle.sources.is_empty() {
            return Ok(catvod_bundle);
        }
    }
    // 2. 尝试 JSON / JSON5（TVBox 单仓或多仓）
    if let Ok(mut bundle) = parse_subscription_bundle_with_base(&text, Some(trimmed)) {
        if !bundle.sub_repo_urls.is_empty() {
       use std::collections::{HashSet, VecDeque};
            let mut visited = HashSet::new();
            visited.insert(trimmed.to_string());
            let mut queue: VecDeque<(String, u8)> = VecDeque::new();
            for url in bundle.sub_repo_urls.clone() {
               if visited.insert(url.clone()) {
                   queue.push_back((url, 1));
               }
            }
            let mut fetched = 0usize;
            while let Some((repo_url, depth)) = queue.pop_front() {
               if fetched >= 12 { break; }
               fetched += 1;
                if let Ok(sub_text) = fetch_text_tvbox(client, &repo_url).await {
                    if let Ok(sub_bundle) = parse_subscription_bundle_with_base(&sub_text, Some(&repo_url)) {
                        if depth < 2 { for next_url in sub_bundle.sub_repo_urls { if visited.insert(next_url.clone()) { queue.push_back((next_url, depth + 1)); } } }
                        bundle.sources.extend(sub_bundle.sources); bundle.lives.extend(sub_bundle.lives); bundle.parses.extend(sub_bundle.parses); bundle.skipped_android_dex += sub_bundle.skipped_android_dex; bundle.spider_jar_count += sub_bundle.spider_jar_count; bundle.spider_js_count += sub_bundle.spider_js_count; bundle.spider_py_count += sub_bundle.spider_py_count; } } 
            }
        }
        if !bundle.sources.is_empty()
            || !bundle.lives.is_empty()
            || !bundle.parses.is_empty()
            || bundle.skipped_android_dex > 0
        {
            return Ok(bundle);
        }
    }
    // 2.5 若常规解析失败或站点为空，尝试 CatVod Open JS 包解析
    if !is_catvod_js_url && (text.contains("sites") || text.contains("export default") || text.contains("__jsEvalReturn") || text.contains("homeVod")) {
let catvod_bundle = parse_catvod_js_bundle(&text, &fetch_url);
        if !catvod_bundle.sources.is_empty() { return Ok(catvod_bundle); }
    }
    // 1. 如果是 M3U / TXT 直播文件，直接导入为直播源
    if trimmed_text.starts_with("#EXTM3U") || trimmed_text.contains(",#genre#") {
        let name = custom_name
            .map(|s| s.trim())
            .filter(|s| !s.is_empty())
            .unwrap_or("在线直播源")
            .to_string();
        return Ok(ParsedBundle {
            lives: vec![LiveSource {
                id: stable_id("live", trimmed),
                name,
                url: trimmed.to_string(),
                ua: Some(TVBOX_USER_AGENT.to_string()),
                enabled: true,
            }],
            ..Default::default()
        });
    }
    // 3. 判定单个 MacCMS XML / JSON 或 T4 HTTP 源
    let source_type = if trimmed_text.starts_with("<?xml") || trimmed_text.contains("<rss") {
        "maccms_xml".to_string()
    } else if let Ok(v) = serde_json::from_str::<Value>(trimmed_text) {
        if v.get("class").is_some() && v.get("list").is_some() && !trimmed.contains("provide/vod") {
            "tvbox_t4".to_string()
        } else {
            "maccms_v10".to_string()
        }
    } else {
        "maccms_v10".to_string()
    };

    let host_label = url::Url::parse(trimmed)
        .ok()
        .and_then(|u| u.host_str().map(|h| h.to_string()))
        .unwrap_or_else(|| "在线源".to_string());
    let name = custom_name
        .map(|s| s.trim())
        .filter(|s| !s.is_empty())
        .unwrap_or(&host_label)
        .to_string();

    Ok(ParsedBundle {
        sources: vec![SourceSite {
            id: stable_id("src", trimmed),
            name,
            api: trimmed.trim_end_matches('/').to_string(),
            enabled: true,
            avg_latency_ms: 800,
            failure_count: 0,
            last_ok_at: None,
            source_type,
            ext: None,
                jar_url: None,
                jar_md5: None,
                searchable: true,
                quick_search: true,
                base_url: None,
            group_name: None,
        }],
        ..Default::default()
    })
}

fn parse_extra_ecosystem_bundle(
    trimmed_text: &str,
    fetch_url: &str,
    custom_name: Option<&str>,
) -> Option<ParsedBundle> {
    let custom_label = custom_name.map(str::trim).filter(|s| !s.is_empty());
    // 1. uzVideo single JS extension
    if trimmed_text.contains("getClassList")
        && trimmed_text.contains("getVideoList")
        && (trimmed_text.contains("RepVideoClassList") || trimmed_text.contains("RepVideoList"))
    {
        let mut ext_name = custom_label.map(|s| s.to_string()).unwrap_or_default();
        let mut ext_site: Option<String> = None;
        for line in trimmed_text.lines().take(25) {
            let l = line.trim();
            if ext_name.is_empty() {
                if let Some(v) = l.strip_prefix("//@name:") {
                    ext_name = v.trim().to_string();
                }
            }
            if ext_site.is_none() {
                if let Some(v) = l.strip_prefix("//@webSite:") {
                    let s = v.trim();
                    if !s.is_empty() {
                        ext_site = Some(s.to_string());
                    }
                }
            }
        }
        if ext_name.is_empty() {
            ext_name = fetch_url
                .rsplit('/')
                .next()
                .unwrap_or("uzVideo")
                .trim_end_matches(".js")
                .to_string();
        }
        let api = format!("uzvideo://{}", fetch_url);
        return Some(ParsedBundle {
            sources: vec![SourceSite {
                id: stable_id("src", &api),
                name: ext_name,
                api,
                enabled: true,
                avg_latency_ms: 800,
                failure_count: 0,
                last_ok_at: None,
                source_type: "spider_js".to_string(),
                ext: ext_site,
                jar_url: None,
                jar_md5: None,
                searchable: true,
                quick_search: true,
                base_url: None,
                group_name: Some("uzVideo".to_string()),
            }],
            spider_js_count: 1,
            ..Default::default()
        });
    }

    let val: Value = serde_json::from_str(trimmed_text).ok()?;

    // 2. Stremio Addon manifest.json
    if let Some(obj) = val.as_object() {
        let is_stremio = obj.get("id").and_then(Value::as_str).is_some()
            && obj.get("version").and_then(Value::as_str).is_some()
            && (obj.get("catalogs").and_then(Value::as_array).is_some()
                || obj.get("resources").and_then(Value::as_array).is_some());
        if is_stremio {
            let name = custom_label
                .map(|s| s.to_string())
                .or_else(|| obj.get("name").and_then(Value::as_str).map(|s| s.trim().to_string()))
                .filter(|s| !s.is_empty())
                .unwrap_or_else(|| "Stremio Addon".to_string());
            let api = format!("stremio://{}", fetch_url);
            return Some(ParsedBundle {
                sources: vec![SourceSite {
                    id: stable_id("src", &api),
                    name,
                    api,
                    enabled: true,
                    avg_latency_ms: 800,
                    failure_count: 0,
                    last_ok_at: None,
                    source_type: "spider_js".to_string(),
                    ext: None,
                    jar_url: None,
                    jar_md5: None,
                    searchable: true,
                    quick_search: true,
                    base_url: None,
                    group_name: Some("Stremio".to_string()),
                }],
                spider_js_count: 1,
                ..Default::default()
            });
        }

        // 3. Kazumi single rule JSON
        if obj.get("baseURL").and_then(Value::as_str).is_some()
            && obj.get("searchURL").and_then(Value::as_str).is_some()
        {
            let name = custom_label
                .map(|s| s.to_string())
                .or_else(|| obj.get("name").and_then(Value::as_str).map(|s| s.trim().to_string()))
                .filter(|s| !s.is_empty())
                .unwrap_or_else(|| "Kazumi".to_string());
            let api = format!("kazumi://{}", fetch_url);
            return Some(ParsedBundle {
                sources: vec![SourceSite {
                    id: stable_id("src", &api),
                    name,
                    api,
                    enabled: true,
                    avg_latency_ms: 800,
                    failure_count: 0,
                    last_ok_at: None,
                    source_type: "spider_js".to_string(),
                    ext: None,
                    jar_url: None,
                    jar_md5: None,
                    searchable: true,
                    quick_search: true,
                    base_url: None,
                    group_name: Some("Kazumi".to_string()),
                }],
                spider_js_count: 1,
                ..Default::default()
            });
        }

        // 4. uzVideo uzAio.json bundle
        if let Some(vod_arr) = obj.get("vod").and_then(Value::as_array) {
            let mut sources = Vec::new();
            for item in vod_arr {
                let raw_api = item.get("api").and_then(Value::as_str).unwrap_or("").trim();
                if raw_api.is_empty() || !raw_api.to_ascii_lowercase().ends_with(".js") {
                    continue;
                }
                let name = item
                    .get("name")
                    .and_then(Value::as_str)
                    .map(|s| s.trim())
                    .filter(|s| !s.is_empty())
                    .unwrap_or("uzVideo")
                    .to_string();
                let ext = item
                    .get("webSite")
                    .and_then(Value::as_str)
                    .map(|s| s.trim().to_string())
                    .filter(|s| !s.is_empty());
                let api = format!("uzvideo://{}", raw_api);
                sources.push(SourceSite {
                    id: stable_id("src", &api),
                    name,
                    api,
                    enabled: true,
                    avg_latency_ms: 800,
                    failure_count: 0,
                    last_ok_at: None,
                    source_type: "spider_js".to_string(),
                    ext,
                    jar_url: None,
                    jar_md5: None,
                    searchable: true,
                    quick_search: true,
                    base_url: None,
                    group_name: Some(custom_label.unwrap_or("uzVideo").to_string()),
                });
            }
            let mut lives = Vec::new();
            if let Some(live_arr) = obj.get("live").and_then(Value::as_array) {
                for item in live_arr {
                    let raw_api = item.get("api").and_then(Value::as_str).unwrap_or("").trim();
                    if raw_api.starts_with("http://") || raw_api.starts_with("https://") {
                        let name = item
                            .get("name")
                            .and_then(Value::as_str)
                            .unwrap_or("uzLive")
                            .trim()
                            .to_string();
                        lives.push(LiveSource {
                            id: stable_id("live", raw_api),
                            name,
                            url: raw_api.to_string(),
                            ua: Some(TVBOX_USER_AGENT.to_string()),
                            enabled: true,
                        });
                    }
                }
            }
            if !sources.is_empty() || !lives.is_empty() {
                let spider_js_count = sources.len();
                return Some(ParsedBundle {
                    sources,
                    lives,
                    spider_js_count,
                    ..Default::default()
                });
            }
        }
    }

    // 5. Kazumi index.json repository array
    if let Some(arr) = val.as_array() {
        let looks_like_kazumi = arr.first().and_then(Value::as_object).is_some_and(|o| {
            o.get("name").and_then(Value::as_str).is_some()
                && (o.contains_key("useNativePlayer") || o.contains_key("antiCrawlerEnabled"))
        });
        if looks_like_kazumi {
            let base_dir = fetch_url
                .rfind('/')
                .map(|idx| &fetch_url[..=idx])
                .unwrap_or(fetch_url);
            let mut sources = Vec::new();
            for item in arr {
                let Some(name) = item
                    .get("name")
                    .and_then(Value::as_str)
                    .map(str::trim)
                    .filter(|s| !s.is_empty())
                else {
                    continue;
                };
                let api = format!("kazumi://{}{}.json", base_dir, name);
                sources.push(SourceSite {
                    id: stable_id("src", &api),
                    name: name.to_string(),
                    api,
                    enabled: true,
                    avg_latency_ms: 800,
                    failure_count: 0,
                    last_ok_at: None,
                    source_type: "spider_js".to_string(),
                    ext: None,
                    jar_url: None,
                    jar_md5: None,
                    searchable: true,
                    quick_search: true,
                    base_url: None,
                    group_name: Some(custom_label.unwrap_or("Kazumi").to_string()),
                });
            }
            if !sources.is_empty() {
                let spider_js_count = sources.len();
                return Some(ParsedBundle {
                    sources,
                    spider_js_count,
                    ..Default::default()
                });
            }
        }
    }

    None
}

pub async fn import_subscription(
    client: &Client,
    input: &str,
    custom_name: Option<&str>,
) -> Result<Vec<SourceSite>> {
    Ok(import_subscription_bundle(client, input, custom_name)
        .await?
        .sources)
}
fn strip_suffix_ignore_ascii_case<'a>(s: &'a str, suffix: &str) -> Option<&'a str> {
    let idx = s.len().checked_sub(suffix.len())?;
    let tail = s.get(idx..)?;
    if tail.eq_ignore_ascii_case(suffix) {
        s.get(..idx)
    } else {
        None
    }
}
fn js_array_literal_to_json(input: &str) -> String {
    let mut out = String::with_capacity(input.len() + 32);
    let bytes = input.as_bytes();
    let len = bytes.len();
    let mut i = 0usize;
    let mut expect_key = false;
    while i < len {
        let b = bytes[i];
        if b == b'/' && i + 1 < len && bytes[i + 1] == b'/' {
            i += 2;
            while i < len && bytes[i] != b'\n' { i += 1; }
            continue;
        }
        if b == b'/' && i + 1 < len && bytes[i + 1] == b'*' {
            i += 2;
            while i + 1 < len && !(bytes[i] == b'*' && bytes[i + 1] == b'/') { i += 1; }
            i = (i + 2).min(len);
            continue;
        }
        if b == b'"' {
            expect_key = false;
            out.push('"');
            i += 1;
            while i < len {
                let ch = input[i..].chars().next().unwrap();
                out.push(ch);
                i += ch.len_utf8();
                if ch == '\\' && i < len {
                    let next = input[i..].chars().next().unwrap();
                    out.push(next);
                    i += next.len_utf8();
                } else if ch == '"' { break; }
            }
            continue;
        }
        if b == b'\'' {
            expect_key = false;
            out.push('"');
            i += 1;
            while i < len {
                let ch = input[i..].chars().next().unwrap();
                i += ch.len_utf8();
                if ch == '\\' && i < len {
                    let next = input[i..].chars().next().unwrap();
                    i += next.len_utf8();
                    if next == '\'' {
                        out.push('\'');
                    } else {
                        out.push('\\');
                        out.push(next);
                    }
                } else if ch == '"' {
                    out.push_str("\\\"");
                } else if ch == '\'' {
                    out.push('"');
                    break;
                } else {
                    out.push(ch);
                }
            }
            continue;
        }
        if expect_key && (b.is_ascii_alphabetic() || b == b'_' || b == b'$') {
            let start = i;
            i += 1;
            while i < len && (bytes[i].is_ascii_alphanumeric() || bytes[i] == b'_' || bytes[i] == b'$') {
                i += 1;
            }
            let ident = &input[start..i];
            let mut lookahead = i;
            while lookahead < len && bytes[lookahead].is_ascii_whitespace() {
                lookahead += 1;
            }
            if lookahead < len && bytes[lookahead] == b':' {
                out.push('"');
                out.push_str(ident);
                out.push('"');
            } else {
                out.push_str(ident);
            }
            expect_key = false;
            continue;
        }
        let ch = input[i..].chars().next().unwrap();
        i += ch.len_utf8();
        if ch == '{' || ch == ',' {
            expect_key = true;
            out.push(ch);
        } else if ch == '}' || ch == ']' {
            expect_key = false;
            while out.ends_with(|c: char| c.is_ascii_whitespace()) { out.pop(); }
            if out.ends_with(',') { out.pop(); }
            out.push(ch);
        } else if ch.is_ascii_whitespace() {
            out.push(ch);
        } else {
            expect_key = false;
            out.push(ch);
        }
    }
    out
}

    

fn parse_catvod_js_bundle(js_text: &str, js_url: &str) -> ParsedBundle {
    let mut bundle = ParsedBundle::default();

    let sites_after_pos = js_text.find("\"sites\"").map(|p| p + "\"sites\"".len()).or_else(|| {
        let bytes = js_text.as_bytes();
        let mut from = 0;
        while let Some(rel) = js_text[from..].find("sites") {
            let idx = from + rel;
            let prev_ok = idx == 0 || (!bytes[idx - 1].is_ascii_alphanumeric() && bytes[idx - 1] != b'_');
            let after = idx + 5;
            if prev_ok && js_text.get(after..).unwrap_or("").trim_start().starts_with(':') {
                return Some(after);
            }
            from = after;
        }
        None
    });
    if let Some(sites_after_pos) = sites_after_pos {
        let after_key = js_text.get(sites_after_pos..).unwrap_or(""); 
        if let Some(arr_offset) = after_key.find('[') {
            if let Some(arr_slice_start) = after_key.get(arr_offset..) {
                let mut depth = 0usize;
            let mut string_quote: Option<char> = None;
            let mut escaped = false;
            let mut in_line_comment = false;
            let mut in_block_comment = false;
            let mut end_idx = None;
            let mut chars = arr_slice_start.char_indices().peekable();
            while let Some((i, ch)) = chars.next() {
                if in_line_comment {
                    if ch == '\n' { in_line_comment = false; }
                    continue;
                }
                if in_block_comment {
                    if ch == '*' && matches!(chars.peek(), Some(&(_, '/'))) {
                        chars.next();
                        in_block_comment = false;
                    }
                    continue;
                }
                if let Some(q) = string_quote {
                    if escaped { escaped = false; }
                    else if ch == '\\' { escaped = true; }
                    else if ch == q { string_quote = None; }
                    continue;
                }
                if ch == '/' {
                    if let Some(&(_, '/')) = chars.peek() { chars.next(); in_line_comment = true; continue; }
                    if let Some(&(_, '*')) = chars.peek() { chars.next(); in_block_comment = true; continue; }
                }
                match ch {
                    '"' | '\'' => string_quote = Some(ch),
                    '[' => depth += 1,
                    ']' => {
                        depth = depth.saturating_sub(1);
                        if depth == 0 { end_idx = Some(i + ch.len_utf8()); break; }
                    }
                    _ => {}
                }
            }
            if let Some(end) = end_idx {
                if let Some(raw_arr) = arr_slice_start.get(..end) {
                    let parsed_sites = serde_json::from_str::<serde_json::Value>(raw_arr)
                        .or_else(|_| serde_json::from_str::<serde_json::Value>(&js_array_literal_to_json(raw_arr)));
                    if let Ok(Value::Array(sites)) = parsed_sites { 
                            for site in sites {
                                let key = site.get("key").and_then(|v| v.as_str()).map(str::trim).unwrap_or("");
                                let name = site.get("name").and_then(|v| v.as_str()).map(str::trim).unwrap_or("");
                                let raw_api = site.get("api").and_then(|v| v.as_str()).map(str::trim).unwrap_or("");
                                if key.is_empty() || name.is_empty() || raw_api.is_empty() {
                                    continue;
                                }
                                let api = if raw_api.starts_with("./")
                                    || raw_api.starts_with("../")
                                    || raw_api.starts_with('/')
                                {
                                    resolve_relative_url(raw_api, Some(js_url))
                                } else {
                                    raw_api.to_string()
                                };
                                let ext = ext_to_option(site.get("ext")).map(|e| { if e.starts_with("./") || e.starts_with("../") { resolve_relative_url(&e, Some(js_url)) } else { e } });
                                let searchable = site
                                    .get("searchable")
                                    .and_then(|v| v.as_i64())
                                    .map(|v| v != 0)
                                    .unwrap_or(true);
                                let quick_search = site
                                    .get("quickSearch")
                                    .and_then(|v| v.as_i64())
                                    .map(|v| v != 0)
                                    .unwrap_or(true);
                                bundle.spider_js_count += 1;
                                bundle.sources.push(SourceSite {
                                    id: key.to_string(),
                                    name: name.to_string(),
                                    api,
                                    enabled: true,
                                    avg_latency_ms: 800,
                                    failure_count: 0,
                                    last_ok_at: None,
                                    source_type: "spider_js".to_string(),
                                    ext,
                                    jar_url: Some(js_url.to_string()),
                                    jar_md5: None,
                                    searchable,
                                    quick_search,
                                    base_url: None,
                                    group_name: None,
                                });
                            }
                        }
                    }
                }
            }
        }
    }

    if bundle.sources.is_empty()
        && (js_text.contains("__jsEvalReturn")
            || js_text.contains("homeVod")
            || js_text.contains("export default"))
    {
        let without_query = js_url.split(['?', '#']).next().unwrap_or(js_url);
        let file_stem = without_query
            .rsplit('/')
            .next()
            .and_then(|seg| {
                let s = seg.trim();
                if s.is_empty() {
                    None
                } else {
                    Some(
                        s.rsplit_once('.')
                            .map(|(stem, _)| stem)
                            .filter(|stem| !stem.is_empty())
                            .unwrap_or(s),
                    )
                }
            })
            .unwrap_or("catvod_js");
        let site_id = if file_stem.is_empty() {
            "catvod_js".to_string()
        } else {
            file_stem.to_string()
        };
        bundle.spider_js_count = 1;
        bundle.sources.push(SourceSite {
            id: site_id.clone(),
            name: site_id,
            api: js_url.to_string(),
            enabled: true,
            avg_latency_ms: 800,
            failure_count: 0,
            last_ok_at: None,
            source_type: "spider_js".to_string(),
            ext: None,
            jar_url: Some(js_url.to_string()),
            jar_md5: None,
            searchable: true,
            quick_search: true,
            base_url: None,
            group_name: None,
        });
    }

    bundle
}

fn value_to_string(v: Option<&Value>) -> String {
    match v {
        Some(Value::String(s)) => s.trim().to_string(),
        Some(Value::Number(n)) => n.to_string(),
        _ => String::new(),
    }
}

fn parse_xml_vod_categories(xml: &str) -> Vec<VodCategory> {
    let mut cats = Vec::new();
    let mut rest = xml;
    while let Some(pos) = rest.find("<ty ") {
        let after = &rest[pos..];
        let Some(gt) = after.find('>') else {
            break;
        };
        let head = &after[..gt];
        let id = head
            .split("id=\"")
            .nth(1)
            .and_then(|s| s.split('"').next())
            .or_else(|| head.split("id='").nth(1).and_then(|s| s.split('\'').next()))
            .unwrap_or("")
            .trim()
            .to_string();
        let body_start = &after[gt + 1..];
        let Some(end) = body_start.find("</ty>") else {
            break;
        };
        let name = strip_cdata(&body_start[..end]);
        if !id.is_empty() && !name.is_empty() {
            cats.push(VodCategory {
                type_id: id,
                type_name: name,
            });
        }
        rest = &body_start[end + 5..];
    }
    cats
}

fn parse_vod_list(val: &Value, source: &SourceSite, latency_ms: u64) -> Vec<VodItem> {
    let Some(list) = val.get("list").and_then(|v| v.as_array()) else {
        return Vec::new();
    };
    list.iter()
        .filter_map(|item| {
            let vod_id = value_to_string(item.get("vod_id"));
            let vod_name = value_to_string(item.get("vod_name"));
            if vod_id.is_empty() || vod_name.is_empty() {
                return None;
            }
            Some(VodItem {
                vod_id,
                vod_name,
                vod_pic: value_to_string(item.get("vod_pic")),
                vod_remarks: value_to_string(item.get("vod_remarks")),
                type_name: value_to_string(item.get("type_name")),
                vod_year: value_to_string(item.get("vod_year")),
                vod_area: value_to_string(item.get("vod_area")),
                source_id: source.id.clone(),
                source_name: source.name.clone(),
                action: value_to_string(item.get("action")),
                vod_tag: value_to_string(item.get("vod_tag")),
                latency_ms,
            })
        })
        .collect()
}

fn strip_cdata(s: &str) -> String {
    let t = s.trim();
    if let Some(inner) = t.strip_prefix("<![CDATA[").and_then(|x| x.strip_suffix("]]>")) {
        inner.trim().to_string()
    } else {
        t.to_string()
    }
}

fn extract_xml_tag(block: &str, tag: &str) -> String {
    let open = format!("<{}>", tag);
    let close = format!("</{}>", tag);
    if let Some(s) = block.find(&open) {
        let rest = &block[s + open.len()..];
        if let Some(e) = rest.find(&close) {
            return strip_cdata(&rest[..e]);
        }
    }
    String::new()
}

/// 轻量级 MacCMS XML (`type: 0`) 列表解析
pub fn parse_xml_vod_list(xml: &str, source: &SourceSite, latency_ms: u64) -> Vec<VodItem> {
    let mut items = Vec::new();
    let mut rest = xml;
    while let Some(start) = rest.find("<video>") {
        let after = &rest[start + 7..];
        let Some(end) = after.find("</video>") else {
            break;
        };
        let block = &after[..end];
        let vod_id = extract_xml_tag(block, "id");
        let vod_name = extract_xml_tag(block, "name");
        if !vod_id.is_empty() && !vod_name.is_empty() {
            items.push(VodItem {
                vod_id,
                vod_name,
                vod_pic: extract_xml_tag(block, "pic"),
                vod_remarks: extract_xml_tag(block, "note"),
                type_name: extract_xml_tag(block, "type"),
                vod_year: extract_xml_tag(block, "year"),
                vod_area: extract_xml_tag(block, "area"),
                source_id: source.id.clone(),
                source_name: source.name.clone(),
                action: String::new(),
                vod_tag: String::new(),
                latency_ms,
            });
        }
        rest = &after[end + 8..];
    }
    items
}

/// 轻量级 MacCMS XML (`type: 0`) 详情解析
pub fn parse_xml_vod_detail(xml: &str, source: &SourceSite) -> Result<VodDetail> {
    let start = xml
        .find("<video>")
        .ok_or_else(|| anyhow!("XML 详情未包含 <video> 节点"))?;
    let end = xml[start..]
        .find("</video>")
        .ok_or_else(|| anyhow!("XML 详情格式不完整"))?;
    let block = &xml[start + 7..start + end];

    let mut from_list = Vec::new();
    let mut url_list = Vec::new();
    let mut dl_rest = block;
    while let Some(dd_pos) = dl_rest.find("<dd ") {
        let after_dd = &dl_rest[dd_pos..];
        let Some(gt) = after_dd.find('>') else {
            break;
        };
        let tag_head = &after_dd[..gt];
        let flag = tag_head
            .split("flag=\"")
            .nth(1)
            .and_then(|s| s.split('"').next())
            .unwrap_or("线路")
            .to_string();
        let content_start = &after_dd[gt + 1..];
        let Some(close_dd) = content_start.find("</dd>") else {
            break;
        };
        from_list.push(flag);
        url_list.push(strip_cdata(&content_start[..close_dd]));
        dl_rest = &content_start[close_dd + 5..];
    }

    let routes = parse_play_routes(&from_list.join("$$$"), &url_list.join("$$$"));
    Ok(VodDetail {
        vod_id: extract_xml_tag(block, "id"),
        vod_name: extract_xml_tag(block, "name"),
        vod_pic: extract_xml_tag(block, "pic"),
        vod_remarks: extract_xml_tag(block, "note"),
        vod_year: extract_xml_tag(block, "year"),
        vod_area: extract_xml_tag(block, "area"),
        vod_actor: extract_xml_tag(block, "actor"),
        vod_director: extract_xml_tag(block, "director"),
        vod_content: extract_xml_tag(block, "des"),
        source_id: source.id.clone(),
        source_name: source.name.clone(),
        routes,
        dialog: None,
        toast: None,
    })
}

fn build_cms_url(source: &SourceSite, query: &[(&str, &str)]) -> Result<String> {
    let mut parsed =
        url::Url::parse(&source.api).map_err(|e| anyhow!("无效源 URL {}: {}", source.api, e))?;
    {
        let mut pairs = parsed.query_pairs_mut();
        for (k, v) in query {
            pairs.append_pair(k, v);
        }
        if source.source_type == "tvbox_t4" {
            if let Some(ext) = source.ext.as_deref().filter(|s| !s.is_empty()) {
                pairs.append_pair("ext", ext);
            }
        }
    }
    Ok(parsed.to_string())
}

/// 获取单个源首页推荐/最新列表及分类（支持 MacCMS JSON/XML 与 TVBox T4）
pub async fn fetch_home_feed(client: &Client, source: &SourceSite, page: u32) -> Result<HomeFeed> {
    let bundle = fetch_home_bundle(client, source, page).await?;
    Ok(HomeFeed {
        classes: bundle.classes,
        list: bundle.items,
        filters: bundle.filters,
    })
}

/// 获取单个源首页推荐/最新列表（支持 MacCMS JSON/XML 与 TVBox T4）
pub async fn fetch_home(client: &Client, source: &SourceSite, page: u32) -> Result<Vec<VodItem>> {
    Ok(fetch_home_feed(client, source, page).await?.list)
}

/// 从 MacCMS / TVBox T4 / Spider 首页 JSON 的 `class` 数组提取分类列表
pub fn parse_vod_categories(val: &Value) -> Vec<VodCategory> {
    let Some(arr) = val.get("class").and_then(|v| v.as_array()) else {
        return Vec::new();
    };
    let mut out = Vec::new();
    for item in arr {
        let type_id = match item.get("type_id") {
            Some(Value::String(s)) => s.trim().to_string(),
            Some(Value::Number(n)) => n.to_string(),
            _ => String::new(),
        };
        let type_name = item
            .get("type_name")
            .and_then(|v| v.as_str())
            .unwrap_or("")
            .trim()
            .to_string();
        if !type_id.is_empty() && !type_name.is_empty() {
            out.push(VodCategory { type_id, type_name });
        }
    }
    out
}

fn parse_cms_json_value(body: &str) -> Result<Value> {
    let cleaned = clean_json5(body);
    match serde_json::from_str(cleaned.trim()) {
        Ok(v) => Ok(v),
        Err(err) => {
            let trimmed_body = body.trim();
            if decode_cbc_payload(trimmed_body).is_some() {
                return Err(anyhow!(
                    "该线路实为 TVBox 订阅配置（非单站 MacCMS 接口），请先在「设置 -> 订阅与源」删除该旧条目，再通过右上角「+ 添加订阅」重新导入"
                ));
            }
            let tvbox_text = extract_tvbox_json_text(trimmed_body);
            if tvbox_text.contains("\"sites\"") || tvbox_text.contains("\"urls\"") {
                return Err(anyhow!(
                    "该线路实为 TVBox 订阅配置（非单站 MacCMS 接口），请先在「设置 -> 订阅与源」删除该旧条目，再通过右上角「+ 添加订阅」重新导入"
                ));
            }
            Err(err.into())
        }
    }
}

/// 获取单个源首页分类标签与推荐列表（支持 MacCMS JSON/XML 与 TVBox T4）
pub async fn fetch_home_bundle(client: &Client, source: &SourceSite, page: u32) -> Result<HomeBundle> {
    if source.is_spider() {
        return Err(anyhow!(
            "源「{}」为 {} 蜘蛛源，需接入对应本地运行组件后使用",
            source.name,
            source.source_type
        ));
    }
    let page_str = page.max(1).to_string();
    let req_url = if source.source_type == "tvbox_t4" {
        build_cms_url(source, &[("pg", &page_str)])?
    } else {
        build_cms_url(source, &[("ac", "videolist"), ("pg", &page_str)])?
    };
    let start = Instant::now();
    let body = client
        .get(&req_url)
        .header("User-Agent", TVBOX_USER_AGENT)
        .timeout(Duration::from_secs(8))
        .send()
        .await?
        .text()
        .await?;
    let latency = start.elapsed().as_millis() as u64;

    if source.source_type == "maccms_xml" || body.trim_start().starts_with('<') {
        return Ok(HomeBundle {
            classes: parse_xml_vod_categories(&body),
            items: parse_xml_vod_list(&body, source, latency),
            filters: Value::Null,
        });
    }

    let val: Value = parse_cms_json_value(&body)?;
    let mut classes = parse_vod_categories(&val);
    let items = parse_vod_list(&val, source, latency);

    if classes.is_empty() && source.source_type != "tvbox_t4" {
        if let Ok(list_url) = build_cms_url(source, &[("ac", "list"), ("pg", "1")]) {
            if let Ok(resp) = client
                .get(&list_url)
                .header("User-Agent", TVBOX_USER_AGENT)
                .timeout(Duration::from_secs(6))
                .send()
                .await
            {
                if let Ok(list_body) = resp.text().await {
                    if !list_body.trim_start().starts_with('<') {
                        if let Ok(list_val) =
                            serde_json::from_str::<Value>(clean_json5(&list_body).trim())
                        {
                            classes = parse_vod_categories(&list_val);
                        }
                    }
                }
            }
        }
    }

    let filters = val.get("filters").cloned().unwrap_or(Value::Null);
    Ok(HomeBundle { classes, items, filters })
}

/// 按分类拉取片单列表（支持 MacCMS JSON/XML 与 TVBox T4）
pub async fn fetch_category(
    client: &Client,
    source: &SourceSite,
    type_id: &str,
    page: u32,
) -> Result<Vec<VodItem>> {
    if source.is_spider() {
        return Err(anyhow!(
            "源「{}」为 {} 蜘蛛源，需接入对应本地运行组件后使用",
            source.name,
            source.source_type
        ));
    }
    let page_str = page.max(1).to_string();
    let req_url = if source.source_type == "tvbox_t4" {
        build_cms_url(source, &[("t", type_id), ("pg", &page_str)])?
    } else {
        build_cms_url(source, &[("ac", "videolist"), ("t", type_id), ("pg", &page_str)])?
    };
    let start = Instant::now();
    let body = client
        .get(&req_url)
        .header("User-Agent", TVBOX_USER_AGENT)
        .timeout(Duration::from_secs(8))
        .send()
        .await?
        .text()
        .await?;
    let latency = start.elapsed().as_millis() as u64;

    if source.source_type == "maccms_xml" || body.trim_start().starts_with('<') {
        return Ok(parse_xml_vod_list(&body, source, latency));
    }

    let val: Value = parse_cms_json_value(&body)?;
    Ok(parse_vod_list(&val, source, latency))
}
const DETAIL_CACHE_TTL: Duration = Duration::from_secs(300);
const DETAIL_CACHE_MAX_ENTRIES: usize = 128;
fn detail_cache() -> &'static Mutex<HashMap<String, (Instant, VodDetail)>> { static CACHE: OnceLock<Mutex<HashMap<String, (Instant, VodDetail)>>> = OnceLock::new(); CACHE.get_or_init(|| Mutex::new(HashMap::new())) }
fn detail_cache_get(key: &str) -> Option<VodDetail> { let mut cache = detail_cache().lock().ok()?; let now = Instant::now(); if let Some((inserted_at, detail)) = cache.get(key) { if now.duration_since(*inserted_at) < DETAIL_CACHE_TTL { return Some(detail.clone()); } } cache.remove(key); None }
fn detail_cache_put(key: String, detail: VodDetail) { if let Ok(mut cache) = detail_cache().lock() { let now = Instant::now(); cache.retain(|_, (inserted_at, _)| now.duration_since(*inserted_at) < DETAIL_CACHE_TTL); if cache.len() >= DETAIL_CACHE_MAX_ENTRIES { if let Some(oldest_key) = cache.iter().min_by_key(|(_, (inserted_at, _))| *inserted_at).map(|(k, _)| k.clone()) { cache.remove(&oldest_key); } } cache.insert(key, (now, detail)); } }

/// 获取单个影视详情及多线路选集（支持 MacCMS JSON/XML 与 TVBox T4）
pub async fn fetch_detail(client: &Client, source: &SourceSite, vod_id: &str) -> Result<VodDetail> {
    if source.is_spider() {
        return Err(anyhow!(
            "源「{}」为 {} 蜘蛛源，需接入对应本地运行组件后使用",
            source.name,
            source.source_type
        ));
    }
    let cache_key = format!("{}:{}", source.id, vod_id); if let Some(detail) = detail_cache_get(&cache_key) { return Ok(detail); }
let req_url = build_cms_url(source, &[("ac", "detail"), ("ids", vod_id)])?;
    let body = client
        .get(&req_url)
        .header("User-Agent", TVBOX_USER_AGENT)
        .timeout(Duration::from_secs(8))
        .send()
        .await?
        .text()
        .await?;

    if source.source_type == "maccms_xml" || body.trim_start().starts_with('<') {
        let detail = parse_xml_vod_detail(&body, source)?; if !detail.routes.is_empty() { detail_cache_put(cache_key, detail.clone()); } return Ok(detail);
    }

    let val: Value = parse_cms_json_value(&body)?;
    let item = val
        .get("list")
        .and_then(|v| v.as_array())
        .and_then(|arr| arr.first())
        .ok_or_else(|| anyhow!("源 {} 未返回影视 ID={} 的详情", source.name, vod_id))?;

    let play_from = value_to_string(item.get("vod_play_from"));
    let play_url = value_to_string(item.get("vod_play_url"));
    let routes = parse_play_routes(&play_from, &play_url);

    let raw_content = value_to_string(item.get("vod_content"))
        .replace("<p>", "")
        .replace("</p>", "\n")
        .replace("<br>", "\n")
        .replace("<br/>", "\n")
        .replace("<br />", "\n");

    let detail = VodDetail {
        vod_id: value_to_string(item.get("vod_id")),
        vod_name: value_to_string(item.get("vod_name")),
        vod_pic: value_to_string(item.get("vod_pic")),
        vod_remarks: value_to_string(item.get("vod_remarks")),
        vod_year: value_to_string(item.get("vod_year")),
        vod_area: value_to_string(item.get("vod_area")),
        vod_actor: value_to_string(item.get("vod_actor")),
        vod_director: value_to_string(item.get("vod_director")),
        vod_content: raw_content.trim().to_string(),
        source_id: source.id.clone(),
        source_name: source.name.clone(),
        routes,
        dialog: None,
        toast: None,
    }; if !detail.routes.is_empty() { detail_cache_put(cache_key, detail.clone()); } Ok(detail)
}

fn extract_headers_from_json(val: Option<&Value>) -> HashMap<String, String> {
    let mut map = HashMap::new();
    if let Some(obj) = val.and_then(|v| v.as_object()) {
        for (k, v) in obj {
            if let Some(s) = v.as_str() {
                map.insert(k.clone(), s.to_string());
            }
        }
    }
    map
}

/// TVBox T4 远程播放二次解析 (`{api}?play={id}&flag={route}`)
pub async fn resolve_t4_play(
    client: &Client,
    source: &SourceSite,
    route_name: &str,
    raw_url: &str,
) -> Result<ResolvedStream> {
    if source.source_type != "tvbox_t4" {
        return Ok(ResolvedStream {
            url: raw_url.to_string(),
            headers: HashMap::new(),
        });
    }

    let req_url = build_cms_url(source, &[("play", raw_url), ("flag", route_name)])?;
    let resp = client
        .get(&req_url)
        .header("User-Agent", TVBOX_USER_AGENT)
        .timeout(Duration::from_secs(10))
        .send()
        .await?;
    let text = resp.text().await?;
    let val: Value = serde_json::from_str(clean_json5(&text).trim())?;

    let resolved_url = val
        .get("url")
        .and_then(|v| v.as_str())
        .filter(|s| s.starts_with("http://") || s.starts_with("https://"))
        .unwrap_or(raw_url)
        .to_string();

    let mut headers = extract_headers_from_json(val.get("header"));
    if headers.is_empty() {
        headers = extract_headers_from_json(val.get("headers"));
    }

    Ok(ResolvedStream {
        url: resolved_url,
        headers,
    })
}

fn failed_parse_cache() -> &'static std::sync::Mutex<HashMap<String, std::time::Instant>> {
    static CACHE: std::sync::OnceLock<std::sync::Mutex<HashMap<String, std::time::Instant>>> =
        std::sync::OnceLock::new();
    CACHE.get_or_init(|| std::sync::Mutex::new(HashMap::new()))
}

fn is_parse_cooled_down(url: &str) -> bool {
    let Ok(mut map) = failed_parse_cache().lock() else {
        return false;
    };
    if let Some(ts) = map.get(url) {
        if ts.elapsed() < Duration::from_secs(600) {
            return true;
        }
        map.remove(url);
    }
    false
}

fn mark_parse_failed(url: &str) {
    if let Ok(mut map) = failed_parse_cache().lock() {
        map.insert(url.to_string(), std::time::Instant::now());
    }
}

fn mark_parse_ok(url: &str) {
    if let Ok(mut map) = failed_parse_cache().lock() {
        map.remove(url);
    }
}

pub fn is_web_vip_url(raw_url: &str) -> bool {
    let lower = raw_url.to_ascii_lowercase();
    [
        "v.qq.com",
        "iqiyi.com",
        "youku.com",
        "mgtv.com",
        "bilibili.com",
        "tv.sohu.com",
        "le.com",
        "1905.com",
        "pptv.com",
        "ixigua.com",
    ]
    .iter()
    .any(|d| lower.contains(d))
}

/// 官采网页地址尝试使用 `parses` (`type == 1`) JSON 接口解析直链
pub async fn resolve_via_parses(
    client: &Client,
    parses: &[ParseEndpoint],
    raw_url: &str,
) -> Option<ResolvedStream> {
    resolve_via_parses_ex(client, parses, raw_url, false).await
}

/// 增强版 JSON 解析：支持失败接口 10 分钟熔断、8 并发竞速、总超时 5 秒，避免 30+ 死接口拖垮起播
pub async fn resolve_via_parses_ex(
    client: &Client,
    parses: &[ParseEndpoint],
    raw_url: &str,
    force_parse: bool,
) -> Option<ResolvedStream> {
    if !force_parse && !is_web_vip_url(raw_url) {
        return None;
    }

    let encoded: String = url::form_urlencoded::byte_serialize(raw_url.as_bytes()).collect();
    let mut endpoints: Vec<String> = Vec::new();
    let mut seen = std::collections::HashSet::new();
    for p in parses.iter().filter(|x| x.parse_type == 1) {
        let u = p.url.trim();
        if !u.starts_with("http://") && !u.starts_with("https://") {
            continue;
        }
        // 跳过本地空占位解析（如 127.0.0.1:9978/proxy?do=jxp）
        if u.contains("127.0.0.1") || u.contains("localhost") {
            continue;
        }
        if is_parse_cooled_down(u) {
            continue;
        }
        if seen.insert(u.to_string()) {
            endpoints.push(u.to_string());
        }
    }
    if endpoints.is_empty() {
        return None;
    }

    let total_deadline = tokio::time::Instant::now() + Duration::from_secs(5);
    for chunk in endpoints.chunks(8) {
        if tokio::time::Instant::now() >= total_deadline {
            break;
        }
        let mut join_set: JoinSet<(String, Option<ResolvedStream>)> = JoinSet::new();
        for parse_url in chunk {
            let client = client.clone();
            let base = parse_url.clone();
            let req_url = format!("{}{}", parse_url, encoded);
            join_set.spawn(async move {
                let fut = async {
                    let resp = client
                        .get(&req_url)
                        .header("User-Agent", TVBOX_USER_AGENT)
                        .timeout(Duration::from_millis(3200))
                        .send()
                        .await
                        .ok()?;
                    if !resp.status().is_success() {
                        return None;
                    }
                    let val = resp.json::<Value>().await.ok()?;
                    let u = val
                        .get("url")
                        .and_then(|v| v.as_str())
                        .map(str::trim)
                        .filter(|s| s.starts_with("http://") || s.starts_with("https://"))?;
                    Some(ResolvedStream {
                        url: u.to_string(),
                        headers: extract_headers_from_json(val.get("header")),
                    })
                };
                let res = tokio::time::timeout(Duration::from_millis(3500), fut)
                    .await
                    .ok()
                    .flatten();
                (base, res)
            });
        }
        while let Ok(Some(joined)) =
            tokio::time::timeout_at(total_deadline, join_set.join_next()).await
        {
            if let Ok((base, Some(resolved))) = joined {
                mark_parse_ok(&base);
                join_set.abort_all();
                return Some(resolved);
            } else if let Ok((base, None)) = joined {
                mark_parse_failed(&base);
            }
        }
        join_set.abort_all();
    }
    None
}

/// 当 JSON 解析全部失效时，为官媒 VIP 链接生成最多 3 个 `parse_type == 0` 网页解析地址用于 WebView 嗅探兜底
pub fn build_web_parse_candidates(parses: &[ParseEndpoint], raw_url: &str) -> Vec<String> {
    if !is_web_vip_url(raw_url) {
        return Vec::new();
    }
    let encoded: String = url::form_urlencoded::byte_serialize(raw_url.as_bytes()).collect();
    let mut out = Vec::new();
    let mut seen = std::collections::HashSet::new();
    for p in parses.iter().filter(|x| x.parse_type == 0) {
        let u = p.url.trim();
        if (!u.starts_with("http://") && !u.starts_with("https://"))
            || u.contains("127.0.0.1")
            || u.contains("localhost")
        {
            continue;
        }
        if seen.insert(u.to_string()) {
            out.push(format!("{u}{encoded}"));
            if out.len() >= 3 {
                break;
            }
        }
    }
    out
}

/// 解析 IPTV 直播列表（兼容 M3U `#EXTM3U/#EXTINF` 与 TVBox `分组,#genre#` TXT）
pub fn parse_live_channels(raw: &str, default_ua: Option<&str>) -> Vec<LiveChannel> {
    let text = raw.trim_start_matches('\u{feff}');
    let mut channels = Vec::new();
    let mut current_group = "默认频道".to_string();
    let mut pending_name: Option<String> = None;
    let mut pending_logo = String::new();
    let mut pending_group: Option<String> = None;
    let mut pending_ua: Option<String> = None;
    let ua_opt = default_ua.map(|s| s.to_string());

    for line in text.lines() {
        let line = line.trim();
        if line.is_empty() || line.starts_with("#EXTM3U") {
            continue;
        }
        if line.starts_with("#EXTINF:") {
            pending_group = line
                .split("group-title=\"")
                .nth(1)
                .and_then(|s| s.split('"').next())
                .map(|s| s.trim().to_string())
                .filter(|s| !s.is_empty());
            pending_logo = line
                .split("tvg-logo=\"")
                .nth(1)
                .and_then(|s| s.split('"').next())
                .unwrap_or("")
                .trim()
                .to_string();
            pending_ua = line
                .split("http-user-agent=\"")
                .nth(1)
                .and_then(|s| s.split('"').next())
                .map(|s| s.trim().to_string())
                .filter(|s| !s.is_empty());
            let name = line
                .rsplit_once(',')
                .map(|(_, r)| r.trim().to_string())
                .unwrap_or_else(|| "未命名频道".to_string());
            pending_name = Some(name);
            continue;
        }
        if let Some(opt_ua) = line.strip_prefix("#EXTVLCOPT:http-user-agent=") {
            let trimmed_ua = opt_ua.trim();
            if !trimmed_ua.is_empty() {
                pending_ua = Some(trimmed_ua.to_string());
            }
            continue;
        }
        if line.starts_with('#') {
            continue;
        }

        if let Some(name) = pending_name.take() {
            let ch_ua = pending_ua.take().or_else(|| ua_opt.clone());
            if line.starts_with("http://") || line.starts_with("https://") {
                channels.push(LiveChannel {
                    name,
                    group: pending_group.take().unwrap_or_else(|| current_group.clone()),
                    url: line.to_string(),
                    logo: std::mem::take(&mut pending_logo),
                    ua: ch_ua,
                });
            }
            continue;
        }

        if let Some((left, right)) = line.split_once(',') {
            let l = left.trim();
            let r = right.trim();
            if r == "#genre#" {
                if !l.is_empty() {
                    current_group = l.to_string();
                }
            } else if r.starts_with("http://") || r.starts_with("https://") {
                channels.push(LiveChannel {
                    name: l.to_string(),
                    group: current_group.clone(),
                    url: r.to_string(),
                    logo: String::new(),
                    ua: ua_opt.clone(),
                });
            }
        }
    }

    channels
}

/// 拉取并解析指定 IPTV 直播源频道列表
pub async fn fetch_live_channels(client: &Client, live: &LiveSource) -> Result<Vec<LiveChannel>> {
if let Some(path) = try_resolve_local_path(&live.url) {
let text = tokio::fs::read_to_string(&path).await?;
return Ok(parse_live_channels(&text, live.ua.as_deref()));
}
    let ua = live.ua.as_deref().unwrap_or(TVBOX_USER_AGENT);
    let text = client
        .get(&live.url)
        .header("User-Agent", ua)
        .timeout(Duration::from_secs(12))
        .send()
        .await?
        .text()
        .await?;
    Ok(parse_live_channels(&text, live.ua.as_deref()))
}

/// 按健康度排序：失败次数少优先、平均延迟低优先（快源优先 + 失败源降权）
pub fn sort_sources_by_health(sources: &[SourceSite]) -> Vec<SourceSite> {
    let mut active: Vec<SourceSite> = sources.iter().filter(|s| s.enabled).cloned().collect();
    active.sort_by(|a, b| {
        a.failure_count
            .cmp(&b.failure_count)
            .then_with(|| a.avg_latency_ms.cmp(&b.avg_latency_ms))
    });
    active
}

/// 多源并发搜索（快源优先 + 单源超时 + 失败源降权，支持 MacCMS JSON/XML 与 TVBox T4）
pub async fn search_concurrent(
    client: &Client,
    sources: &[SourceSite],
    keyword: &str,
    timeout_secs: u64,
) -> SearchResponse {
   let single_mode = sources.len() == 1;
    let ordered = sort_sources_by_health(sources)
        .into_iter()
        .filter(|s| (single_mode || s.searchable) && s.is_direct_http())
        .collect::<Vec<_>>();
    let sem = Arc::new(Semaphore::new(6));
    let timeout_dur = Duration::from_secs(timeout_secs.clamp(2, 20));
    let kw = keyword.trim().to_string();

    let mut handles = Vec::with_capacity(ordered.len());
    for source in ordered {
        let client = client.clone();
        let sem = sem.clone();
        let kw = kw.clone();
        handles.push(tokio::spawn(async move {
            let _permit = sem.acquire_owned().await.ok();
            let started = Instant::now();
            let req_url = if source.source_type == "tvbox_t4" {
                build_cms_url(&source, &[("wd", &kw), ("pg", "1")])
            } else {
                build_cms_url(&source, &[("ac", "videolist"), ("wd", &kw)])
            };

            let url = match req_url {
                Ok(u) => u,
                Err(e) => {
                    return (
                        Vec::new(),
                        SourceHealth {
                            source_id: source.id,
                            source_name: source.name,
                            ok: false,
                            latency_ms: 0,
                            count: 0,
                            error: Some(e.to_string()),
                        },
                    );
                }
            };

            let fut = async {
                let text = client
                    .get(&url)
                    .header("User-Agent", TVBOX_USER_AGENT)
                    .send()
                    .await?
                    .text()
                    .await?;
                Ok::<String, anyhow::Error>(text)
            };

            match tokio::time::timeout(timeout_dur, fut).await {
                Ok(Ok(body)) => {
                    let ms = started.elapsed().as_millis() as u64;
                    let items = if source.source_type == "maccms_xml"
                        || body.trim_start().starts_with('<')
                    {
                        parse_xml_vod_list(&body, &source, ms)
                    } else if let Ok(val) = serde_json::from_str::<Value>(clean_json5(&body).trim()) {
                        parse_vod_list(&val, &source, ms)
                    } else {
                        Vec::new()
                    };
                    let count = items.len();
                    (
                        items,
                        SourceHealth {
                            source_id: source.id,
                            source_name: source.name,
                            ok: true,
                            latency_ms: ms,
                            count,
                            error: None,
                        },
                    )
                }
                Ok(Err(e)) => {
                    let ms = started.elapsed().as_millis() as u64;
                    (
                        Vec::new(),
                        SourceHealth {
                            source_id: source.id,
                            source_name: source.name,
                            ok: false,
                            latency_ms: ms,
                            count: 0,
                            error: Some(e.to_string()),
                        },
                    )
                }
                Err(_) => {
                    let ms = timeout_dur.as_millis() as u64;
                    (
                        Vec::new(),
                        SourceHealth {
                            source_id: source.id,
                            source_name: source.name,
                            ok: false,
                            latency_ms: ms,
                            count: 0,
                            error: Some("请求超时".to_string()),
                        },
                    )
                }
            }
        }));
    }

    let mut all_items = Vec::new();
    let mut healths = Vec::new();
    for handle in handles {
        if let Ok((items, health)) = handle.await {
            all_items.extend(items);
            healths.push(health);
        }
    }

    all_items.sort_by_key(|item| item.latency_ms);
    SearchResponse {
        items: all_items,
        sources: healths,
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn test_clean_json5_keeps_urls_and_strips_comments_trailing_commas() {
        let raw = r#"\ufeff{
            // 行注释
            "sites": [
                { "key": "k1", "api": "https://api.example.com/t4", /* 块注释 */ },
            ],
        }"#
        .replace("\\ufeff", "\u{feff}");
        let cleaned = clean_json5(&raw);
        let parsed: Value = serde_json::from_str(&cleaned).unwrap();
        assert_eq!(
            parsed["sites"][0]["api"].as_str(),
            Some("https://api.example.com/t4")
        );
    }

    #[test]
    fn test_parse_play_routes_multi_route_and_edge_cases() {
        let from = "蓝光线路$$$备用M3U8$$$空线路";
        let urls = "第1集$https://cdn.example.com/01.mp4#第2集$https://cdn.example.com/02.mp4#无效$\
            $$$https://cdn.example.com/alt1.m3u8#HD$https://cdn.example.com/alt2.m3u8$$$";
        let routes = parse_play_routes(from, urls);
        assert_eq!(routes.len(), 2);
        assert_eq!(routes[0].name, "蓝光线路");
        assert_eq!(routes[0].episodes.len(), 2);
        assert_eq!(routes[0].episodes[0].name, "第1集");
        assert_eq!(routes[0].episodes[1].url, "https://cdn.example.com/02.mp4");

        assert_eq!(routes[1].name, "备用M3U8");
        assert_eq!(routes[1].episodes.len(), 2);
        assert_eq!(routes[1].episodes[0].name, "第1集");
        assert_eq!(routes[1].episodes[1].name, "HD");
    }

    #[test]
    fn test_parse_subscription_bundle_with_t4_dex_lives_parses() {
       let json = r#"{
            "spider": "./jar/custom.jar;md5;abcd1234",
            "sites": [
                { "key": "fast_src", "name": "极速资源", "type": 1, "api": "https://api.fast.test/api.php/provide/vod/" },
                { "key": "t4_src", "name": "T4网盘", "type": 4, "api": "https://t4.test/vod", "ext": { "box": "ok" } },
                { "key": "jar_only", "name": "安卓DEX", "type": 3, "api": "csp_NewDouBanGuard" },
                { "key": "xml_src", "name": "XML源", "type": 0, "api": "http://api.bak.test/provide/vod" },
                { "key": "js_src", "name": "JS源", "type": 3, "api": "./js/drpy.js" },
                { "key": "py_src", "name": "PY源", "type": 3, "api": "./py/demo.py" }
            ],
            "lives": [
                { "name": "综合直播", "type": 0, "url": "http://193.123.86.190:14888/TV/iptv.php", "ua": "bingcha/1.1" }
            ],
            "parses": [
                { "name": "线路一", "type": 1, "url": "http://parse.test/?url=" }
            ]
        }"#;
        let bundle = parse_subscription_bundle_with_base(json, Some("https://demo.test/box/api.json")).unwrap();
        assert_eq!(bundle.sources.len(), 6);
        assert_eq!(bundle.sources[0].source_type, "maccms_v10");
        assert_eq!(bundle.sources[1].source_type, "tvbox_t4");
        assert!(bundle.sources[1].ext.as_deref().unwrap().contains("ok"));
        assert_eq!(bundle.sources[2].source_type, "spider_jar");
        assert_eq!(bundle.sources[2].jar_url.as_deref(), Some("https://demo.test/box/jar/custom.jar"));
        assert_eq!(bundle.sources[2].jar_md5.as_deref(), Some("abcd1234"));
        assert_eq!(bundle.sources[3].source_type, "maccms_xml");
        assert_eq!(bundle.sources[4].source_type, "spider_js");
        assert_eq!(bundle.sources[4].api, "https://demo.test/box/js/drpy.js");
        assert_eq!(bundle.sources[5].source_type, "spider_py");
        assert_eq!(bundle.sources[5].api, "https://demo.test/box/py/demo.py");
        assert_eq!(bundle.spider_jar_count, 1);
        assert_eq!(bundle.spider_js_count, 1);
        assert_eq!(bundle.spider_py_count, 1);
        assert_eq!(bundle.lives.len(), 1);
        assert_eq!(bundle.lives[0].ua.as_deref(), Some("bingcha/1.1"));
        assert_eq!(bundle.parses.len(), 1);
    }

    #[test]
    fn test_parse_subscription_bundle_tvbox_pngdata_payload() {
        let payload = "PNGDATA**eyJzaXRlcyI6W3sia2V5IjoiaDEiLCJuYW1lIjoi6ZqQ5YaZIiwidHlwZSI6MywiYXBpIjoiY3NwX0RlbW8ifV19";
        let bundle = parse_subscription_bundle(payload).unwrap();
        assert_eq!(bundle.sources.len(), 1);
        assert_eq!(bundle.sources[0].source_type, "spider_jar");
        assert_eq!(bundle.sources[0].id, "h1");
        assert_eq!(bundle.spider_jar_count, 1);
    }
    
    #[test]
    fn test_parse_xml_and_live_channels() {
        let xml = r#"<rss><list><video><id>42</id><name><![CDATA[测试剧]]></name><pic>https://p.test/a.jpg</pic><note>全集</note><dl><dd flag="直连"><![CDATA[HD$https://v.test/1.mp4]]></dd></dl></video></list></rss>"#;
        let src = SourceSite {
            id: "x1".into(),
            name: "XML".into(),
            api: "http://x.test".into(),
            enabled: true,
            avg_latency_ms: 100,
            failure_count: 0,
            last_ok_at: None,
            source_type: "maccms_xml".into(),
            ext: None,
            jar_url: None,
            jar_md5: None,
            searchable: true,
            quick_search: true,
            base_url: None,
            group_name: None,
        };
        let list = parse_xml_vod_list(xml, &src, 50);
        assert_eq!(list.len(), 1);
        assert_eq!(list[0].vod_name, "测试剧");
        let detail = parse_xml_vod_detail(xml, &src).unwrap();
        assert_eq!(detail.routes[0].episodes[0].url, "https://v.test/1.mp4");

        let m3u = "#EXTM3U\n#EXTINF:-1 http-user-agent=\"AptvPlayer-UA\" group-title=\"央视\" tvg-logo=\"https://a.png\",CCTV1\nhttps://live.test/cctv1.m3u8\n卫视,#genre#\n湖南卫视,http://live.test/hn.m3u8\n";
        let chans = parse_live_channels(m3u, Some("okhttp/3.15"));
        assert_eq!(chans.len(), 2);
        assert_eq!(chans[0].group, "央视");
        assert_eq!(chans[0].ua.as_deref(), Some("AptvPlayer-UA"));
        assert_eq!(chans[1].group, "卫视");
        assert_eq!(chans[1].name, "湖南卫视");
    }

    #[test]
    fn test_sort_sources_by_health_fast_first_failed_demoted() {
        let s_slow = SourceSite {
            id: "slow".into(),
            name: "慢源".into(),
            api: "https://a.test".into(),
            enabled: true,
            avg_latency_ms: 1400,
            failure_count: 0,
            last_ok_at: None,
            source_type: "maccms_v10".into(),
            ext: None,
            jar_url: None,
            jar_md5: None,
            searchable: true,
            quick_search: true,
            base_url: None,
            group_name: None,
        };
        let s_fast = SourceSite {
            id: "fast".into(),
            name: "快源".into(),
            api: "https://b.test".into(),
            enabled: true,
            avg_latency_ms: 180,
            failure_count: 0,
            last_ok_at: None,
            source_type: "maccms_v10".into(),
            ext: None,
            jar_url: None,
            jar_md5: None,
            searchable: true,
            quick_search: true,
            base_url: None,
            group_name: None,
        };
        let s_fail = SourceSite {
            id: "fail".into(),
            name: "失败源".into(),
            api: "https://c.test".into(),
            enabled: true,
            avg_latency_ms: 90,
            failure_count: 2,
            last_ok_at: None,
            source_type: "maccms_v10".into(),
            ext: None,
            jar_url: None,
            jar_md5: None,
            searchable: true,
            quick_search: true,
            base_url: None,
            group_name: None,
        };
        let ordered = sort_sources_by_health(&[s_fail, s_slow, s_fast]);
        assert_eq!(ordered[0].id, "fast");
        assert_eq!(ordered[1].id, "slow");
        assert_eq!(ordered[2].id, "fail");
    }

    #[test]
    fn test_parse_catpaw_config_json() {
        let cfg = serde_json::json!({
            "video": {
                "sites": [
                    {"key": "nodejs_baseset", "name": "「设」配置", "type": 3, "api": "/spider/baseset/3"},
                    {"key": "nodejs_push", "name": "推送", "type": 4, "api": "/spider/push/4"},
                    {"key": "nodejs_webpage", "name": "Apple Music", "type": 7, "api": "/spider/webpage/7/abc"},
                    {"key": "nodejs_notice", "name": "20261028", "type": 0, "api": "/spider/20261028/0"},
                    {"key": "nodejs_douban", "name": "「荐」豆瓣", "type": 3, "api": "/spider/douban/3"},
                    {"key": "nodejs_duoduo", "name": "「盘」多多", "type": 3, "api": "/spider/duoduo/3"}
                ]
            }
        });
        let bundle = parse_catpaw_config_json(
            &cfg,
            "https://user:pass@catpaw.douer.me/index.js.md5",
            Some("豆儿"),
        );
        assert_eq!(bundle.sources.len(), 2);
        assert_eq!(bundle.sources[0].source_type, "spider_catpaw");
        assert_eq!(bundle.sources[0].api, "/spider/douban/3");
        assert_eq!(bundle.sources[0].group_name.as_deref(), Some("猫爪·豆儿"));
        assert_eq!(
            bundle.sources[0].base_url.as_deref(),
            Some("https://user:pass@catpaw.douer.me/index.js.md5")
        );
    }
}
