use anyhow::{anyhow, Context, Result};
use reqwest::Client;
use serde::{Deserialize, Serialize};
use std::collections::HashSet;
use std::net::{IpAddr, Ipv4Addr, SocketAddr};
use std::path::PathBuf;
use std::time::Duration;
use tokio::net::UdpSocket;

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct DanmakuComment {
    pub time_secs: f64,
    pub mode: u8,
    pub color: u32,
    pub text: String,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct DanmakuResult {
    pub source: String,
    pub count: usize,
    pub ass_path: Option<String>,
    pub comments: Vec<DanmakuComment>,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct OnlineSubtitleItem {
    pub title: String,
    pub lang: String,
    pub format: String,
    pub source: String,
    pub download_url: String,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct DlnaDevice {
    pub id: String,
    pub name: String,
    pub host: String,
    pub location: String,
    pub control_url: String,
}

fn xml_unescape(s: &str) -> String {
    s.replace("&amp;", "&")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&quot;", "\"")
        .replace("&apos;", "'")
        .replace("&#39;", "'")
}

fn xml_escape(s: &str) -> String {
    s.replace('&', "&amp;")
        .replace('<', "&lt;")
        .replace('>', "&gt;")
        .replace('"', "&quot;")
        .replace('\'', "&apos;")
}

fn extract_tag_text(xml: &str, tag: &str) -> Option<String> {
    let open = format!("<{tag}>");
    let close = format!("</{tag}>");
    if let Some(start) = xml.find(&open) {
        let rest = &xml[start + open.len()..];
        if let Some(end) = rest.find(&close) {
            return Some(xml_unescape(rest[..end].trim()));
        }
    }
    // 兼容带命名空间或属性的标签 <ns:tag ...>
    let lower = xml.to_ascii_lowercase();
    let tag_l = tag.to_ascii_lowercase();
    let needle = format!(":{tag_l}>");
    if let Some(pos) = lower.find(&needle) {
        let after = &xml[pos + needle.len()..];
        let close_needle = format!(":{tag_l}>");
        if let Some(end_rel) = after.to_ascii_lowercase().find(&close_needle) {
            if let Some(lt) = after[..end_rel].rfind("</") {
                return Some(xml_unescape(after[..lt].trim()));
            }
        }
    }
    None
}

// ============================================================
// 1. 弹幕拉取（爬虫自带 XML / 弹弹play 公开 API）+ ASS 转换
// ============================================================

pub fn parse_danmaku_xml(xml: &str) -> Vec<DanmakuComment> {
    let mut out = Vec::new();
    let mut rest = xml;
    while let Some(d_start) = rest.find("<d ") {
        rest = &rest[d_start + 3..];
        let Some(gt) = rest.find('>') else { break };
        let attrs = &rest[..gt];
        rest = &rest[gt + 1..];
        let Some(end) = rest.find("</d>") else { break };
        let text = xml_unescape(rest[..end].trim());
        rest = &rest[end + 4..];
        if text.is_empty() {
            continue;
        }
        let p_val = if let Some(p_idx) = attrs.find("p=\"") {
            let sub = &attrs[p_idx + 3..];
            sub.find('"').map(|q| &sub[..q]).unwrap_or("")
        } else if let Some(p_idx) = attrs.find("p='") {
            let sub = &attrs[p_idx + 3..];
            sub.find('\'').map(|q| &sub[..q]).unwrap_or("")
        } else {
            ""
        };
        let parts: Vec<&str> = p_val.split(',').collect();
        let time_secs = parts.first().and_then(|v| v.parse::<f64>().ok()).unwrap_or(0.0);
        let mode = parts.get(1).and_then(|v| v.parse::<u8>().ok()).unwrap_or(1);
        let color = parts.get(3).and_then(|v| v.parse::<u32>().ok()).unwrap_or(0xFFFFFF);
        out.push(DanmakuComment {
            time_secs,
            mode,
            color,
            text,
        });
    }
    out.sort_by(|a, b| a.time_secs.partial_cmp(&b.time_secs).unwrap_or(std::cmp::Ordering::Equal));
    out
}

pub fn parse_dandan_json(body: &str) -> Vec<DanmakuComment> {
    let Ok(val) = serde_json::from_str::<serde_json::Value>(body) else {
        return Vec::new();
    };
    let mut out = Vec::new();
    if let Some(arr) = val.get("comments").and_then(|v| v.as_array()) {
        for item in arr {
            let text = item.get("m").and_then(|v| v.as_str()).unwrap_or("").trim();
            if text.is_empty() {
                continue;
            }
            let p = item.get("p").and_then(|v| v.as_str()).unwrap_or("");
            let parts: Vec<&str> = p.split(',').collect();
            let time_secs = parts.first().and_then(|v| v.parse::<f64>().ok()).unwrap_or(0.0);
            let mode = parts.get(1).and_then(|v| v.parse::<u8>().ok()).unwrap_or(1);
            let color = parts.get(2).and_then(|v| v.parse::<u32>().ok()).unwrap_or(0xFFFFFF);
            out.push(DanmakuComment {
                time_secs,
                mode,
                color,
                text: text.to_string(),
            });
        }
    }
    out.sort_by(|a, b| a.time_secs.partial_cmp(&b.time_secs).unwrap_or(std::cmp::Ordering::Equal));
    out
}

fn format_ass_time(secs: f64) -> String {
    let total_cs = (secs.max(0.0) * 100.0).round() as u64;
    let cs = total_cs % 100;
    let s = (total_cs / 100) % 60;
    let m = (total_cs / 6000) % 60;
    let h = total_cs / 360000;
    format!("{h}:{m:02}:{s:02}.{cs:02}")
}

/// 将弹幕列表转换为 1920x1080 滚动 ASS 字幕（供 libmpv 原生 240Hz 硬件叠加渲染）
pub fn danmaku_to_ass(comments: &[DanmakuComment]) -> String {
    let mut ass = String::with_capacity(comments.len() * 120 + 1024);
    ass.push_str(
        "[Script Info]\n\
         ScriptType: v4.00+\n\
         PlayResX: 1920\n\
         PlayResY: 1080\n\
         WrapStyle: 2\n\
         ScaledBorderAndShadow: yes\n\n\
         [V4+ Styles]\n\
         Format: Name, Fontname, Fontsize, PrimaryColour, SecondaryColour, OutlineColour, BackColour, Bold, Italic, Underline, StrikeOut, ScaleX, ScaleY, Spacing, Angle, BorderStyle, Outline, Shadow, Alignment, MarginL, MarginR, MarginV, Encoding\n\
         Style: R2L,Microsoft YaHei,42,&H28FFFFFF,&H28FFFFFF,&H40000000,&H60000000,1,0,0,0,100,100,0,0,1,2,1,2,0,0,0,1\n\
         Style: TOP,Microsoft YaHei,42,&H28FFFFFF,&H28FFFFFF,&H40000000,&H60000000,1,0,0,0,100,100,0,0,1,2,1,8,0,0,0,1\n\n\
         [Events]\n\
         Format: Layer, Start, End, Style, Name, MarginL, MarginR, MarginV, Effect, Text\n",
    );

    const TRACKS: usize = 12;
    let mut track_free_at = [0.0f64; TRACKS];
    let duration = 10.5f64;

    for c in comments.iter().take(4000) {
        let clean = c.text.replace('\n', " ").replace('\r', "").replace('{', "(").replace('}', ")");
        if clean.is_empty() {
            continue;
        }
        let r = (c.color >> 16) & 0xFF;
        let g = (c.color >> 8) & 0xFF;
        let b = c.color & 0xFF;
        let color_tag = if c.color != 0xFFFFFF && c.color != 0 {
            format!("\\c&H{b:02X}{g:02X}{r:02X}&")
        } else {
            String::new()
        };

        let start = c.time_secs.max(0.0);
        if c.mode == 5 {
            // 顶部居中弹幕
            let end = start + 4.5;
            ass.push_str(&format!(
                "Dialogue: 1,{},{},TOP,,0,0,0,,{{{color_tag}}}{clean}\n",
                format_ass_time(start),
                format_ass_time(end)
            ));
        } else {
            // 滚动弹幕：挑一条最空闲的弹道
            let mut chosen = 0usize;
            for i in 0..TRACKS {
                if track_free_at[i] <= start {
                    chosen = i;
                    break;
                }
                if track_free_at[i] < track_free_at[chosen] {
                    chosen = i;
                }
            }
            let est_width = (clean.chars().count() as i32 * 40).clamp(160, 1200);
            let y = 58 + (chosen as i32) * 52;
            track_free_at[chosen] = start + 2.4;
            let end = start + duration;
            ass.push_str(&format!(
                "Dialogue: 0,{},{},R2L,,0,0,0,,{{\\move({},{},{},{}){color_tag}}}{clean}\n",
                format_ass_time(start),
                format_ass_time(end),
                1920 + est_width / 2,
                y,
                -est_width / 2,
                y
            ));
        }
    }
    ass
}

fn extract_episode_number(episode_name: &str) -> Option<usize> {
    let mut digits = String::new();
    for ch in episode_name.chars() {
        if ch.is_ascii_digit() {
            digits.push(ch);
        } else if !digits.is_empty() {
            if let Ok(n) = digits.parse::<usize>() {
                if (1..=2000).contains(&n) {
                    return Some(n);
                }
            }
            digits.clear();
        }
    }
    if !digits.is_empty() {
        if let Ok(n) = digits.parse::<usize>() {
            if (1..=2000).contains(&n) {
                return Some(n);
            }
        }
    }
    None
}

pub async fn fetch_danmaku(
    client: &Client,
    danmaku_url: Option<&str>,
    title: &str,
    episode_name: &str,
    output_dir: Option<PathBuf>,
) -> Result<DanmakuResult> {
    let mut comments = Vec::new();
    let mut source_name = String::new();

    // 1. 优先拉取爬虫自带 danmaku URL
    if let Some(u) = danmaku_url.map(str::trim).filter(|s| s.starts_with("http")) {
        if let Ok(resp) = client.get(u).timeout(Duration::from_secs(8)).send().await {
            if let Ok(body) = resp.text().await {
                let parsed = if body.trim_start().starts_with('{') {
                    parse_dandan_json(&body)
                } else {
                    parse_danmaku_xml(&body)
                };
                if !parsed.is_empty() {
                    comments = parsed;
                    source_name = "线路自带弹幕".to_string();
                }
            }
        }
    }

    // 2. 自动通过弹弹play公开 API 匹配片名 + 集数弹幕
    if comments.is_empty() && !title.trim().is_empty() {
        let clean_title = title
            .split(&[' ', '·', '-', '（', '(', '【', '['][..])
            .next()
            .unwrap_or(title)
            .trim();
        if !clean_title.is_empty() {
            let encoded = url::form_urlencoded::byte_serialize(clean_title.as_bytes()).collect::<String>();
            let search_url = format!("https://api.dandanplay.net/api/v2/search/episodes?anime={encoded}");
            if let Ok(resp) = client
                .get(&search_url)
                .header("Accept", "application/json")
                .timeout(Duration::from_secs(8))
                .send()
                .await
            {
                if let Ok(val) = resp.json::<serde_json::Value>().await {
                    let ep_num = extract_episode_number(episode_name).unwrap_or(1);
                    let mut chosen_ep_id: Option<i64> = None;
                    if let Some(animes) = val.get("animes").and_then(|v| v.as_array()) {
                        'outer: for anime in animes {
                            if let Some(eps) = anime.get("episodes").and_then(|v| v.as_array()) {
                                // 先按集数精准匹配，否则取第 ep_num-1 个或第一个
                                for ep in eps {
                                    let ep_title = ep.get("episodeTitle").and_then(|v| v.as_str()).unwrap_or("");
                                    if extract_episode_number(ep_title) == Some(ep_num) {
                                        chosen_ep_id = ep.get("episodeId").and_then(|v| v.as_i64());
                                        break 'outer;
                                    }
                                }
                                if let Some(ep) = eps.get(ep_num.saturating_sub(1)).or_else(|| eps.first()) {
                                    chosen_ep_id = ep.get("episodeId").and_then(|v| v.as_i64());
                                    break 'outer;
                                }
                            }
                        }
                    }
                    if let Some(ep_id) = chosen_ep_id {
                        let c_url = format!("https://api.dandanplay.net/api/v2/comment/{ep_id}?withRelated=true");
                        if let Ok(c_resp) = client
                            .get(&c_url)
                            .header("Accept", "application/json")
                            .timeout(Duration::from_secs(10))
                            .send()
                            .await
                        {
                            if let Ok(body) = c_resp.text().await {
                                let parsed = parse_dandan_json(&body);
                                if !parsed.is_empty() {
                                    comments = parsed;
                                    source_name = format!("弹弹play (ID:{ep_id})");
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    let ass_path = if !comments.is_empty() {
        let dir = output_dir.unwrap_or_else(|| std::env::temp_dir().join("solisreel-danmaku"));
        let _ = std::fs::create_dir_all(&dir);
        let file = dir.join(format!("danmaku_{}.ass", uuid::Uuid::new_v4().simple()));
        let ass_content = danmaku_to_ass(&comments);
        std::fs::write(&file, ass_content).ok().map(|_| file.to_string_lossy().to_string())
    } else {
        None
    };

    Ok(DanmakuResult {
        source: if source_name.is_empty() { "未匹配到弹幕".into() } else { source_name },
        count: comments.len(),
        ass_path,
        comments,
    })
}

// ============================================================
// 2. 在线网络字幕搜索与下载
// ============================================================

pub async fn search_online_subtitles(client: &Client, keyword: &str) -> Result<Vec<OnlineSubtitleItem>> {
    let q = keyword.trim();
    if q.is_empty() {
        return Ok(Vec::new());
    }
    let encoded = url::form_urlencoded::byte_serialize(q.as_bytes()).collect::<String>();
    let mut results = Vec::new();

    let assrt_url = format!("https://assrt.net/sub/?searchword={encoded}");
    if let Ok(resp) = client.get(&assrt_url).header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 Chrome/126.0 Safari/537.36").header("Referer", "https://assrt.net/").timeout(Duration::from_secs(10)).send().await {
        if let Ok(html) = resp.text().await { results = parse_assrt_search_html(&html); } }



    Ok(results)
}

pub async fn download_online_subtitle(
    client: &Client,
    url: &str,
    output_dir: Option<PathBuf>,
) -> Result<String> {
    let dir = output_dir.unwrap_or_else(|| std::env::temp_dir().join("solisreel-subs"));
    std::fs::create_dir_all(&dir)?;

    let mut target_url = url.trim().to_string();
    if target_url.contains("assrt.net") && target_url.contains("/xml/sub/") {
        if let Ok(resp) = client.get(&target_url).header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 Chrome/126.0 Safari/537.36").header("Referer", "https://assrt.net/").timeout(Duration::from_secs(10)).send().await { if let Ok(html) = resp.text().await { if let Some(dl) = extract_assrt_download_url(&html) { target_url = dl; } } } }
    let referer = if target_url.contains("assrt.net") { "https://assrt.net/" } else { "" };
    let mut req = client.get(&target_url).header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 Chrome/126.0 Safari/537.36").timeout(Duration::from_secs(15));
    if !referer.is_empty() { req = req.header("Referer", referer); }
    let resp = req.send().await.context("下载在线字幕失败")?; let bytes = resp.bytes().await?; if bytes.is_empty() { return Err(anyhow!("下载到的字幕文件为空")); }
    let (data, ext) = if bytes.starts_with(b"PK\x03\x04") { extract_best_subtitle_from_zip(&bytes)? } else if bytes.starts_with(&[0x1f, 0x8b]) { let mut decoder = flate2::read::GzDecoder::new(std::io::Cursor::new(&bytes)); let mut out = Vec::new(); std::io::Read::read_to_end(&mut decoder, &mut out).context("解压 GZIP 字幕失败")?; if out.is_empty() { return Err(anyhow!("解压后的字幕文件为空")); } (out, subtitle_ext_from_url(&target_url)) } else { (bytes.to_vec(), subtitle_ext_from_url(&target_url)) };
    let path = dir.join(format!("online_{}.{ext}", uuid::Uuid::new_v4().simple())); std::fs::write(&path, &data)?; Ok(path.to_string_lossy().to_string())


}
fn subtitle_ext_from_url(url: &str) -> &'static str { let lower = url.to_ascii_lowercase(); if lower.contains(".ass") { "ass" } else if lower.contains(".ssa") { "ssa" } else if lower.contains(".vtt") { "vtt" } else { "srt" } }
fn extract_html_attr(tag: &str, attr: &str) -> Option<String> { let lower = tag.to_ascii_lowercase(); let needle = format!("{attr}="); let mut pos = 0usize; while let Some(rel) = lower[pos..].find(&needle) { let idx = pos + rel; let prev = if idx > 0 { lower.as_bytes()[idx - 1] } else { b' ' }; if !matches!(prev, b' ' | b'\t' | b'\n' | b'\r') { pos = idx + needle.len(); continue; } let rest = tag[idx + needle.len()..].trim_start(); if let Some(after) = rest.strip_prefix('"') { return after.find('"').map(|e| after[..e].to_string()); } if let Some(after) = rest.strip_prefix('\'') { return after.find('\'').map(|e| after[..e].to_string()); } let end = rest.find(|c: char| c.is_whitespace() || c == '>' || c == '/').unwrap_or(rest.len()); return Some(rest[..end].to_string()); } None }
fn is_assrt_detail_href(href: &str) -> bool { let path = href.strip_prefix("https://assrt.net").or_else(|| href.strip_prefix("http://assrt.net")).unwrap_or(href); let Some(rest) = path.strip_prefix("/xml/sub/") else { return false; }; let Some(rest) = rest.strip_suffix(".xml") else { return false; }; let mut parts = rest.split('/'); let (Some(a), Some(b), None) = (parts.next(), parts.next(), parts.next()) else { return false; }; !a.is_empty() && !b.is_empty() && a.bytes().all(|c| c.is_ascii_digit()) && b.bytes().all(|c| c.is_ascii_digit()) }
fn parse_assrt_search_html(html: &str) -> Vec<OnlineSubtitleItem> { let mut results = Vec::new(); let mut seen = HashSet::new(); let lower = html.to_ascii_lowercase(); let mut pos = 0usize; while results.len() < 20 { let Some(rel) = lower[pos..].find("<a") else { break; }; let start = pos + rel; let after = lower.as_bytes().get(start + 2).copied(); if !matches!(after, Some(b' ' | b'\t' | b'\n' | b'\r')) { pos = start + 2; continue; } let Some(end_rel) = html[start..].find('>') else { break; }; let tag = &html[start..start + end_rel + 1]; pos = start + end_rel + 1; let Some(href_raw) = extract_html_attr(tag, "href") else { continue; }; let href = xml_unescape(href_raw.trim()); if !is_assrt_detail_href(&href) { continue; } let title = extract_html_attr(tag, "title").map(|t| xml_unescape(t.trim())).unwrap_or_default(); if title.is_empty() { continue; } let download_url = if href.starts_with("http://") || href.starts_with("https://") { href } else { format!("https://assrt.net{href}") }; if !seen.insert(download_url.clone()) { continue; } results.push(OnlineSubtitleItem { title, lang: "中文字幕".into(), format: "srt/ass".into(), source: "伪射手".into(), download_url }); } results }
fn extract_assrt_download_url(html: &str) -> Option<String> { let lower = html.to_ascii_lowercase(); let mut pos = 0usize; while let Some(rel) = lower[pos..].find("<a") { let start = pos + rel; let after = lower.as_bytes().get(start + 2).copied(); if !matches!(after, Some(b' ' | b'\t' | b'\n' | b'\r')) { pos = start + 2; continue; } let end_rel = html[start..].find('>')?; let tag = &html[start..start + end_rel + 1]; pos = start + end_rel + 1; if let Some(href_raw) = extract_html_attr(tag, "href") { let href = xml_unescape(href_raw.trim()); if href.contains("/download/") { if href.starts_with("http://") || href.starts_with("https://") { return Some(href); } if href.starts_with('/') { return Some(format!("https://assrt.net{href}")); } return Some(format!("https://assrt.net/{href}")); } } } None }
fn extract_best_subtitle_from_zip(bytes: &[u8]) -> Result<(Vec<u8>, &'static str)> { let mut archive = zip::ZipArchive::new(std::io::Cursor::new(bytes)).context("解析 ZIP 字幕包失败")?; let mut best: Option<(usize, i32, u64, &'static str)> = None; for i in 0..archive.len() { let Ok(file) = archive.by_index(i) else { continue; }; if file.is_dir() { continue; } let name = file.name().to_string(); let lower = name.to_lowercase(); let (ext, fmt_score) = if lower.ends_with(".ass") { ("ass", 20) } else if lower.ends_with(".ssa") { ("ssa", 15) } else if lower.ends_with(".srt") { ("srt", 10) } else if lower.ends_with(".vtt") { ("vtt", 5) } else { continue; }; let mut score = fmt_score; if lower.contains("chs") { score += 40; } if lower.contains("zh") { score += 25; } if name.contains("简") { score += 40; } if name.contains("双语") { score += 30; } if name.contains("中") { score += 20; } let size = file.size(); let is_better = match best { None => true, Some((_, bs, bsz, _)) => score > bs || (score == bs && size > bsz) }; if is_better { best = Some((i, score, size, ext)); } } let Some((idx, _, _, ext)) = best else { return Err(anyhow!("ZIP 压缩包内未找到可用的字幕文件")); }; let mut file = archive.by_index(idx).context("读取 ZIP 字幕条目失败")?; let mut out = Vec::new(); std::io::Read::read_to_end(&mut file, &mut out).context("解压 ZIP 字幕条目失败")?; if out.is_empty() { return Err(anyhow!("解压后的字幕文件为空")); } Ok((out, ext)) }

// ============================================================
// 3. 局域网 DLNA / UPnP 自动发现电视设备 + 一键投屏
// ============================================================

pub fn detect_local_lan_ip(target_host: Option<&str>) -> Option<String> {
    let probe_addr = match target_host {
        Some(h) if !h.is_empty() => format!("{h}:80"),
        _ => "223.5.5.5:80".to_string(),
    };
    let sock = std::net::UdpSocket::bind("0.0.0.0:0").ok()?;
    sock.connect(&probe_addr).or_else(|_| sock.connect("8.8.8.8:80")).ok()?;
    match sock.local_addr().ok()?.ip() {
        IpAddr::V4(v4) if !v4.is_loopback() => Some(v4.to_string()),
        _ => None,
    }
}

pub async fn dlna_discover(client: &Client, timeout_ms: u64) -> Result<Vec<DlnaDevice>> {
    let socket = UdpSocket::bind(SocketAddr::from((Ipv4Addr::UNSPECIFIED, 0)))
        .await
        .context("绑定 UDP 端口失败")?;
    let _ = socket.set_broadcast(true);
    let mcast = SocketAddr::from((Ipv4Addr::new(239, 255, 255, 250), 1900));

    let targets = [
        "urn:schemas-upnp-org:service:AVTransport:1",
        "urn:schemas-upnp-org:device:MediaRenderer:1",
    ];
    for st in targets {
        let msg = format!(
            "M-SEARCH * HTTP/1.1\r\n\
             HOST: 239.255.255.250:1900\r\n\
             MAN: \"ssdp:discover\"\r\n\
             MX: 2\r\n\
             ST: {st}\r\n\r\n"
        );
        let _ = socket.send_to(msg.as_bytes(), mcast).await;
    }

    let mut locations: HashSet<String> = HashSet::new();
    let deadline = tokio::time::Instant::now() + Duration::from_millis(timeout_ms.clamp(800, 4000));
    let mut buf = [0u8; 4096];

    loop {
        let now = tokio::time::Instant::now();
        if now >= deadline {
            break;
        }
        match tokio::time::timeout(deadline - now, socket.recv_from(&mut buf)).await {
            Ok(Ok((n, _peer))) => {
                let text = String::from_utf8_lossy(&buf[..n]);
                for line in text.lines() {
                    if let Some((k, v)) = line.split_once(':') {
                        if k.trim().eq_ignore_ascii_case("LOCATION") {
                            let loc = v.trim();
                            if loc.starts_with("http://") || loc.starts_with("https://") {
                                locations.insert(loc.to_string());
                            }
                        }
                    }
                }
            }
            _ => break,
        }
    }

    let mut devices = Vec::new();
    let mut seen_controls: HashSet<String> = HashSet::new();
    for loc in locations {
        if let Ok(resp) = client.get(&loc).timeout(Duration::from_secs(3)).send().await {
            if let Ok(xml) = resp.text().await {
                if let Some(dev) = parse_dlna_device_xml(&loc, &xml) {
                    if seen_controls.insert(dev.control_url.clone()) {
                        devices.push(dev);
                    }
                }
            }
        }
    }
    devices.sort_by(|a, b| a.name.cmp(&b.name));
    Ok(devices)
}

fn parse_dlna_device_xml(location: &str, xml: &str) -> Option<DlnaDevice> {
    let base = url::Url::parse(location).ok()?;
    let host = base.host_str().unwrap_or("").to_string();
    let name = extract_tag_text(xml, "friendlyName")
        .filter(|s| !s.is_empty())
        .unwrap_or_else(|| format!("DLNA 设备 ({host})"));

    // 查找 AVTransport:1 服务对应的 controlURL
    let mut control_url = None;
    let mut rest = xml;
    while let Some(s_start) = rest.find("<service>") {
        rest = &rest[s_start + 9..];
        let Some(s_end) = rest.find("</service>") else { break };
        let block = &rest[..s_end];
        rest = &rest[s_end + 10..];
        if block.contains("AVTransport") {
            if let Some(ctrl) = extract_tag_text(block, "controlURL") {
                if let Ok(joined) = base.join(&ctrl) {
                    control_url = Some(joined.to_string());
                    break;
                }
            }
        }
    }
    let control_url = control_url?;
    Some(DlnaDevice {
        id: format!("{host}:{}", base.port_or_known_default().unwrap_or(80)),
        name,
        host,
        location: location.to_string(),
        control_url,
    })
}

pub async fn dlna_cast(
    client: &Client,
    control_url: &str,
    media_url: &str,
    title: &str,
) -> Result<()> {
    let ctrl = url::Url::parse(control_url).context("无效的 DLNA control_url")?;
    let mut cast_url = media_url.trim().to_string();
    // 若当前播放地址是 127.0.0.1 本地 Relay，自动替换为与电视同网段的本机局域网 IP
    if cast_url.contains("://127.0.0.1:") || cast_url.contains("://localhost:") {
        if let Some(lan_ip) = detect_local_lan_ip(ctrl.host_str()) {
            cast_url = cast_url
                .replace("://127.0.0.1:", &format!("://{lan_ip}:"))
                .replace("://localhost:", &format!("://{lan_ip}:"));
        }
    }

    let safe_url = xml_escape(&cast_url);
    let safe_title = xml_escape(if title.trim().is_empty() { "SolisReel 视频" } else { title.trim() });
    let didl = format!(
        "&lt;DIDL-Lite xmlns=&quot;urn:schemas-upnp-org:metadata-1-0/DIDL-Lite/&quot; \
         xmlns:dc=&quot;http://purl.org/dc/elements/1.1/&quot; \
         xmlns:upnp=&quot;urn:schemas-upnp-org:metadata-1-0/upnp/&quot;&gt;\
         &lt;item id=&quot;0&quot; parentID=&quot;-1&quot; restricted=&quot;1&quot;&gt;\
         &lt;dc:title&gt;{safe_title}&lt;/dc:title&gt;\
         &lt;upnp:class&gt;object.item.videoItem&lt;/upnp:class&gt;\
         &lt;res protocolInfo=&quot;http-get:*:video/mp4:*&quot;&gt;{safe_url}&lt;/res&gt;\
         &lt;/item&gt;&lt;/DIDL-Lite&gt;"
    );

    let set_uri_body = format!(
        "<?xml version=\"1.0\" encoding=\"utf-8\"?>\
         <s:Envelope xmlns:s=\"http://schemas.xmlsoap.org/soap/envelope/\" s:encodingStyle=\"http://schemas.xmlsoap.org/soap/encoding/\">\
         <s:Body>\
         <u:SetAVTransportURI xmlns:u=\"urn:schemas-upnp-org:service:AVTransport:1\">\
         <InstanceID>0</InstanceID>\
         <CurrentURI>{safe_url}</CurrentURI>\
         <CurrentURIMetaData>{didl}</CurrentURIMetaData>\
         </u:SetAVTransportURI>\
         </s:Body></s:Envelope>"
    );

    let r1 = client
        .post(control_url)
        .header("Content-Type", "text/xml; charset=\"utf-8\"")
        .header("SOAPACTION", "\"urn:schemas-upnp-org:service:AVTransport:1#SetAVTransportURI\"")
        .body(set_uri_body)
        .timeout(Duration::from_secs(8))
        .send()
        .await
        .context("发送 SetAVTransportURI 失败")?;
    if !r1.status().is_success() {
        return Err(anyhow!("电视拒绝投屏地址 (HTTP {})", r1.status()));
    }

    let play_body = "<?xml version=\"1.0\" encoding=\"utf-8\"?>\
        <s:Envelope xmlns:s=\"http://schemas.xmlsoap.org/soap/envelope/\" s:encodingStyle=\"http://schemas.xmlsoap.org/soap/encoding/\">\
        <s:Body>\
        <u:Play xmlns:u=\"urn:schemas-upnp-org:service:AVTransport:1\">\
        <InstanceID>0</InstanceID>\
        <Speed>1</Speed>\
        </u:Play>\
        </s:Body></s:Envelope>";

    let r2 = client
        .post(control_url)
        .header("Content-Type", "text/xml; charset=\"utf-8\"")
        .header("SOAPACTION", "\"urn:schemas-upnp-org:service:AVTransport:1#Play\"")
        .body(play_body)
        .timeout(Duration::from_secs(8))
        .send()
        .await
        .context("发送 Play 指令失败")?;
    if !r2.status().is_success() {
        return Err(anyhow!("电视起播指令失败 (HTTP {})", r2.status()));
    }
    Ok(())
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct LyricLine {
    pub time_secs: f64,
    pub text: String,
    pub translation: Option<String>,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct MusicVisualResult {
    pub song_name: String,
    pub artist: String,
    pub album: String,
    pub poster_url: String,
    pub source: String,
    pub lyrics: Vec<LyricLine>,
}

fn clean_music_token(raw: &str) -> String {
    let mut s = raw.trim().to_string();
    // 去掉常见音频文件后缀
    for ext in [".flac", ".mp3", ".m4a", ".wav", ".aac", ".ogg", ".ape", ".wma"] {
        if s.to_ascii_lowercase().ends_with(ext) {
            let keep = s.len().saturating_sub(ext.len());
            s.truncate(keep);
        }
    }
    // 去掉 [无损] / 【FLAC】 / [SQ] 等中括号音质标签
    let mut out = String::with_capacity(s.len());
    let mut depth_sq = 0usize;
    let mut depth_cn = 0usize;
    for ch in s.chars() {
        match ch {
            '[' => depth_sq += 1,
            ']' => depth_sq = depth_sq.saturating_sub(1),
            '【' => depth_cn += 1,
            '】' => depth_cn = depth_cn.saturating_sub(1),
            _ if depth_sq == 0 && depth_cn == 0 => out.push(ch),
            _ => {}
        }
    }
    let mut cleaned = out.trim().to_string();
    // 去掉开头序号，如 "01." / "1、" / "02 "
    if let Some(idx) = cleaned.find(|c: char| !c.is_ascii_digit()) {
        if idx > 0 && idx <= 3 {
            let rest = &cleaned[idx..];
            if let Some(stripped) = rest
                .strip_prefix('.')
                .or_else(|| rest.strip_prefix('、'))
                .or_else(|| rest.strip_prefix(' '))
            {
                let t = stripped.trim();
                if !t.is_empty() {
                    cleaned = t.to_string();
                }
            }
        }
    }
    cleaned
}

fn clean_artist_from_vod(vod_name: &str) -> String {
    let mut s = clean_music_token(vod_name);
    for suffix in [
        "热门歌曲",
        "精选歌曲",
        "经典歌曲",
        "代表作",
        "歌单",
        "专辑",
        "音乐",
        "合集",
        "全集",
        "金曲",
        "单曲",
    ] {
        if let Some(head) = s.strip_suffix(suffix) {
            let t = head.trim();
            if !t.is_empty() {
                s = t.to_string();
            }
        }
    }
    s
}

/// 从剧名（歌手/歌单）与集名（单曲名）中智能提取 (歌名, 歌手)
pub fn extract_song_and_artist(vod_name: &str, episode_name: &str) -> (String, String) {
    let ep = clean_music_token(episode_name);
    let vod_artist = clean_artist_from_vod(vod_name);
    let source = if !ep.is_empty() { ep } else { clean_music_token(vod_name) };
    // 优先按 " - " / "－" / "—" 拆分
    for sep in [" - ", " － ", " — ", "-", "－", "—"] {
        if let Some((left, right)) = source.split_once(sep) {
            let l = left.trim();
            let r = right.trim();
            if !l.is_empty() && !r.is_empty() {
                // 如果左侧和 vod_artist 一致或包含，说明格式是 "歌手 - 歌名"
                if !vod_artist.is_empty()
                    && (l.eq_ignore_ascii_case(&vod_artist)
                        || vod_artist.contains(l)
                        || l.contains(&vod_artist))
                {
                    return (r.to_string(), l.to_string());
                }
                // 如果右侧和 vod_artist 一致，说明格式是 "歌名 - 歌手"
                if !vod_artist.is_empty()
                    && (r.eq_ignore_ascii_case(&vod_artist)
                        || vod_artist.contains(r)
                        || r.contains(&vod_artist))
                {
                    return (l.to_string(), r.to_string());
                }
                // 常见中文音乐源默认 "歌手 - 歌名"（如 "徐佳莹 - 一样的月光"）
                return (r.to_string(), l.to_string());
            }
        }
    }
    (source, vod_artist)
}

fn parse_lrc_timestamp(tag: &str) -> Option<f64> {
    let (min_s, sec_s) = tag.split_once(':')?;
    let mins: f64 = min_s.trim().parse().ok()?;
    let secs: f64 = sec_s.trim().parse().ok()?;
    if mins < 0.0 || secs < 0.0 || secs >= 60.0 {
        return None;
    }
    Some(mins * 60.0 + secs)
}

fn parse_single_lrc(raw: &str) -> Vec<(f64, String)> {
    let mut rows = Vec::new();
    for line in raw.lines() {
        let mut rest = line.trim();
        let mut times = Vec::new();
        while rest.starts_with('[') {
            let Some(end) = rest.find(']') else { break };
            let tag = &rest[1..end];
            if let Some(t) = parse_lrc_timestamp(tag) {
                times.push(t);
            }
            rest = rest[end + 1..].trim_start();
        }
        let text = rest.trim();
        if times.is_empty() || text.is_empty() {
            continue;
        }
        for t in times {
            rows.push((t, text.to_string()));
        }
    }
    rows.sort_by(|a, b| a.0.total_cmp(&b.0));
    rows
}

/// 解析标准 LRC 歌词（可选合并中文翻译歌词）
pub fn parse_lrc_lines(lrc_raw: &str, tlyric_raw: Option<&str>) -> Vec<LyricLine> {
    let main_rows = parse_single_lrc(lrc_raw);
    if main_rows.is_empty() {
        return Vec::new();
    }
    let trans_rows = tlyric_raw.map(parse_single_lrc).unwrap_or_default();
    main_rows
        .into_iter()
        .map(|(t, text)| {
            let translation = trans_rows
                .iter()
                .find(|(tt, _)| (tt - t).abs() <= 0.35)
                .map(|(_, s)| s.clone())
                .filter(|s| s != &text);
            LyricLine {
                time_secs: t,
                text,
                translation,
            }
        })
        .collect()
}

/// 自动匹配音频曲目的高清专辑封面与逐句 LRC 歌词（网易云公开 API 优先，LrcLib 兜底）
pub async fn fetch_music_visuals(
    client: &Client,
    vod_name: &str,
    episode_name: &str,
    fallback_poster: &str,
) -> MusicVisualResult {
    let (song_name, artist) = extract_song_and_artist(vod_name, episode_name);
    let mut result = MusicVisualResult {
        song_name: song_name.clone(),
        artist: artist.clone(),
        album: String::new(),
        poster_url: fallback_poster.trim().to_string(),
        source: "fallback".to_string(),
        lyrics: Vec::new(),
    };

    let query = if !artist.is_empty() && !song_name.is_empty() && artist != song_name {
        format!("{artist} {song_name}")
    } else if !song_name.is_empty() {
        song_name.clone()
    } else {
        artist.clone()
    };
    if query.trim().is_empty() {
        return result;
    }

    let encoded_q: String = url::form_urlencoded::byte_serialize(query.as_bytes()).collect();
    let ne_search_url =
        format!("https://music.163.com/api/search/get?s={encoded_q}&type=1&limit=5");

    // 1. 网易云音乐公开接口（国内直连秒回）
    if let Ok(resp) = client
        .get(&ne_search_url)
        .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36")
        .header("Referer", "https://music.163.com/")
        .timeout(Duration::from_secs(6))
        .send()
        .await
    {
        if let Ok(json) = resp.json::<serde_json::Value>().await {
            if let Some(songs) = json
                .get("result")
                .and_then(|r| r.get("songs"))
                .and_then(|s| s.as_array())
            {
                let chosen = songs
                    .iter()
                    .find(|s| {
                        let s_name = s.get("name").and_then(|v| v.as_str()).unwrap_or("");
                        let s_artists: String = s
                            .get("artists")
                            .and_then(|a| a.as_array())
                            .map(|arr| {
                                arr.iter()
                                    .filter_map(|x| x.get("name").and_then(|v| v.as_str()))
                                    .collect::<Vec<_>>()
                                    .join(" ")
                            })
                            .unwrap_or_default();
                        !song_name.is_empty()
                            && s_name.to_ascii_lowercase().contains(&song_name.to_ascii_lowercase())
                            && (artist.is_empty()
                                || s_artists.to_ascii_lowercase().contains(&artist.to_ascii_lowercase()))
                    })
                    .or_else(|| songs.first());

                if let Some(song) = chosen {
                    if let Some(sid) = song.get("id").and_then(|v| v.as_i64()) {
                        if let Some(n) = song.get("name").and_then(|v| v.as_str()) {
                            if !n.trim().is_empty() {
                                result.song_name = n.trim().to_string();
                            }
                        }
                        let art_joined = song
                            .get("artists")
                            .and_then(|a| a.as_array())
                            .map(|arr| {
                                arr.iter()
                                    .filter_map(|x| x.get("name").and_then(|v| v.as_str()))
                                    .collect::<Vec<_>>()
                                    .join(" / ")
                            })
                            .unwrap_or_default();
                        if !art_joined.is_empty() {
                            result.artist = art_joined;
                        }
                        if let Some(alb) = song
                            .get("album")
                            .and_then(|a| a.get("name"))
                            .and_then(|v| v.as_str())
                        {
                            result.album = alb.trim().to_string();
                        }

                        // 并发拉取单曲高清封面与 LRC 歌词
                        let detail_url =
                            format!("https://music.163.com/api/song/detail/?ids=[{sid}]");
                        let lyric_url = format!(
                            "https://music.163.com/api/song/lyric?id={sid}&lv=1&tv=1"
                        );
                        let (detail_res, lyric_res) = tokio::join!(
                            client
                                .get(&detail_url)
                                .header("User-Agent", "Mozilla/5.0")
                                .header("Referer", "https://music.163.com/")
                                .timeout(Duration::from_secs(5))
                                .send(),
                            client
                                .get(&lyric_url)
                                .header("User-Agent", "Mozilla/5.0")
                                .header("Referer", "https://music.163.com/")
                                .timeout(Duration::from_secs(5))
                                .send()
                        );

                        if let Ok(dr) = detail_res {
                            if let Ok(dj) = dr.json::<serde_json::Value>().await {
                                if let Some(pic) = dj
                                    .get("songs")
                                    .and_then(|s| s.as_array())
                                    .and_then(|arr| arr.first())
                                    .and_then(|s| s.get("album"))
                                    .and_then(|a| a.get("picUrl"))
                                    .and_then(|v| v.as_str())
                                {
                                    let p = pic.trim().replace("http://", "https://");
                                    if !p.is_empty() {
                                        result.poster_url = p;
                                    }
                                }
                            }
                        }

                        if let Ok(lr) = lyric_res {
                            if let Ok(lj) = lr.json::<serde_json::Value>().await {
                                let lrc = lj
                                    .get("lrc")
                                    .and_then(|v| v.get("lyric"))
                                    .and_then(|v| v.as_str())
                                    .unwrap_or("");
                                let tlyric = lj
                                    .get("tlyric")
                                    .and_then(|v| v.get("lyric"))
                                    .and_then(|v| v.as_str());
                                let parsed = parse_lrc_lines(lrc, tlyric);
                                if !parsed.is_empty() {
                                    result.lyrics = parsed;
                                    result.source = "netease".to_string();
                                    return result;
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // 2. LrcLib 公开歌词兜底
    let lrclib_url = format!("https://lrclib.net/api/search?q={encoded_q}");
    if let Ok(resp) = client
        .get(&lrclib_url)
        .header("User-Agent", "SolisReel/0.1 (https://github.com/zxb691222238/SolisReel)")
        .timeout(Duration::from_secs(5))
        .send()
        .await
    {
        if let Ok(arr) = resp.json::<Vec<serde_json::Value>>().await {
            if let Some(best) = arr.iter().find(|item| {
                item.get("syncedLyrics")
                    .and_then(|v| v.as_str())
                    .is_some_and(|s| !s.trim().is_empty())
            }) {
                if let Some(synced) = best.get("syncedLyrics").and_then(|v| v.as_str()) {
                    let parsed = parse_lrc_lines(synced, None);
                    if !parsed.is_empty() {
                        result.lyrics = parsed;
                        result.source = "lrclib".to_string();
                    }
                }
            }
        }
    }

    result
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn test_parse_danmaku_xml_and_ass_generation() {
        let xml = r#"<i><d p="12.5,1,25,16711680,1700000,0,abc,1">前方高能！</d><d p="5.0,5,25,16777215,1700001,0,def,2">顶部测试</d></i>"#;
        let list = parse_danmaku_xml(xml);
        assert_eq!(list.len(), 2);
        assert_eq!(list[0].text, "顶部测试");
        assert_eq!(list[1].text, "前方高能！");
        let ass = danmaku_to_ass(&list);
        assert!(ass.contains("[Events]"));
        assert!(ass.contains("前方高能！"));
        assert!(ass.contains("\\c&H0000FF&")); // RGB FF0000 -> ASS BGR 0000FF
    }

    #[test]
    fn test_parse_dlna_device_xml() {
        let xml = r#"<root><device><friendlyName>客厅小米电视</friendlyName><serviceList><service><serviceType>urn:schemas-upnp-org:service:AVTransport:1</serviceType><controlURL>/upnp/control/AVTransport1</controlURL></service></serviceList></device></root>"#;
        let dev = parse_dlna_device_xml("http://192.168.1.88:49152/description.xml", xml).unwrap();
        assert_eq!(dev.name, "客厅小米电视");
        assert_eq!(dev.control_url, "http://192.168.1.88:49152/upnp/control/AVTransport1");
    }
}
