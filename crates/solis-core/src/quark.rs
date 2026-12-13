use crate::models::{QuarkAccountInfo, QuarkDirectLink, QuarkDirResponse, QuarkFileItem};
use anyhow::{anyhow, Result};
use reqwest::Client;
use serde_json::{json, Value};
use std::collections::HashMap;
use std::time::Duration;

pub const QUARK_USER_AGENT: &str =
    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) quark-cloud-drive/2.5.20 Chrome/100.0.4896.160 Electron/18.3.5.4-b478491100 Safari/537.36 Channel/pckk_other_ch";
pub const QUARK_REFERER: &str = "https://pan.quark.cn/";

const VIDEO_EXTS: &[&str] = &[
    "mp4", "mkv", "mov", "avi", "flv", "ts", "m2ts", "webm", "wmv", "rmvb", "mpg", "mpeg", "m4v",
];

pub fn is_video_filename(name: &str) -> bool {
    let Some((_, ext)) = name.rsplit_once('.') else {
        return false;
    };
    let lower = ext.to_ascii_lowercase();
    VIDEO_EXTS.contains(&lower.as_str())
}

pub fn build_playback_headers(cookie: &str) -> HashMap<String, String> {
    let mut map = HashMap::new();
    map.insert("User-Agent".to_string(), QUARK_USER_AGENT.to_string());
    map.insert("Referer".to_string(), QUARK_REFERER.to_string());
    if !cookie.trim().is_empty() {
        map.insert("Cookie".to_string(), cookie.trim().to_string());
    }
    map
}

fn validate_cookie(cookie: &str) -> Result<&str> {
    let trimmed = cookie.trim();
    if trimmed.is_empty() {
        return Err(anyhow!("请先在「夸克网盘」或「设置」中配置夸克 Cookie"));
    }
    Ok(trimmed)
}

/// 校验夸克 Cookie 会话状态
pub async fn check_account(client: &Client, cookie: &str) -> Result<QuarkAccountInfo> {
    let cookie = cookie.trim();
    if cookie.is_empty() {
        return Ok(QuarkAccountInfo {
            logged_in: false,
            nickname: String::new(),
            avatar: String::new(),
            message: "未配置夸克 Cookie".to_string(),
        });
    }

    let val: Value = client
        .get("https://pan.quark.cn/account/info?fr=pc&platform=pc")
        .header("User-Agent", QUARK_USER_AGENT)
        .header("Referer", QUARK_REFERER)
        .header("Cookie", cookie)
        .timeout(Duration::from_secs(8))
        .send()
        .await?
        .json()
        .await?;

    let success = val.get("success").and_then(|v| v.as_bool()).unwrap_or(false)
        || val.get("code").and_then(|v| v.as_str()) == Some("OK");
    let data = val.get("data");
    let nickname = data
        .and_then(|d| d.get("nickname"))
        .and_then(|v| v.as_str())
        .unwrap_or("")
        .to_string();
    let avatar = data
        .and_then(|d| d.get("avatarUri"))
        .and_then(|v| v.as_str())
        .unwrap_or("")
        .to_string();

    if success && !nickname.is_empty() {
        Ok(QuarkAccountInfo {
            logged_in: true,
            nickname,
            avatar,
            message: "会话有效".to_string(),
        })
    } else {
        Ok(QuarkAccountInfo {
            logged_in: false,
            nickname: String::new(),
            avatar: String::new(),
            message: val
                .get("message")
                .and_then(|v| v.as_str())
                .unwrap_or("Cookie 已失效或未登录")
                .to_string(),
        })
    }
}

/// 解析夸克目录响应 JSON
pub fn parse_dir_response(pdir_fid: &str, val: &Value) -> Result<QuarkDirResponse> {
    let status = val.get("status").and_then(|v| v.as_i64()).unwrap_or(200);
    let code = val.get("code").and_then(|v| v.as_i64()).unwrap_or(0);
    if status >= 400 || (code != 0 && code != 200) {
        let msg = val
            .get("message")
            .and_then(|v| v.as_str())
            .unwrap_or("夸克接口返回错误");
        return Err(anyhow!("夸克目录读取失败 ({}): {}", code, msg));
    }

    let list = val
        .get("data")
        .and_then(|d| d.get("list"))
        .and_then(|v| v.as_array())
        .cloned()
        .unwrap_or_default();

    let mut items: Vec<QuarkFileItem> = list
        .iter()
        .filter_map(|item| {
            let fid = item.get("fid").and_then(|v| v.as_str())?.to_string();
            let file_name = item
                .get("file_name")
                .and_then(|v| v.as_str())
                .unwrap_or("未命名")
                .to_string();
            let is_dir = item.get("dir").and_then(|v| v.as_bool()).unwrap_or(false)
                || item.get("file_type").and_then(|v| v.as_i64()) == Some(0);
            let size = item.get("size").and_then(|v| v.as_u64()).unwrap_or(0);
            let updated_at = item
                .get("updated_at")
                .and_then(|v| v.as_i64())
                .unwrap_or(0);
            let format_type = item
                .get("format_type")
                .and_then(|v| v.as_str())
                .unwrap_or("")
                .to_string();
            let is_video = !is_dir && is_video_filename(&file_name);

            Some(QuarkFileItem {
                fid,
                file_name,
                pdir_fid: pdir_fid.to_string(),
                size,
                is_dir,
                is_video,
                updated_at,
                format_type,
            })
        })
        .collect();

    // 文件夹排前，视频紧随其后，按文件名排序
    items.sort_by(|a, b| {
        b.is_dir
            .cmp(&a.is_dir)
            .then_with(|| b.is_video.cmp(&a.is_video))
            .then_with(|| a.file_name.cmp(&b.file_name))
    });

    let total = val
        .get("metadata")
        .and_then(|m| m.get("_total"))
        .and_then(|v| v.as_u64())
        .map(|n| n as usize)
        .unwrap_or(items.len());

    Ok(QuarkDirResponse {
        pdir_fid: pdir_fid.to_string(),
        items,
        total,
    })
}

/// 浏览夸克网盘目录（根目录 pdir_fid = "0"）
pub async fn list_dir(
    client: &Client,
    cookie: &str,
    pdir_fid: &str,
    page: u32,
    size: u32,
) -> Result<QuarkDirResponse> {
    let cookie = validate_cookie(cookie)?;
    let pdir = if pdir_fid.trim().is_empty() {
        "0"
    } else {
        pdir_fid.trim()
    };

    let url = format!(
        "https://drive-pc.quark.cn/1/clouddrive/file/sort?pr=ucpro&fr=pc&uc_param_str=&pdir_fid={}&_page={}&_size={}&_fetch_total=1&_fetch_sub_dirs=0&_sort=file_type:asc,file_name:asc",
        url::form_urlencoded::byte_serialize(pdir.as_bytes()).collect::<String>(),
        page.max(1),
        size.clamp(10, 200)
    );

    let val: Value = client
        .get(&url)
        .header("User-Agent", QUARK_USER_AGENT)
        .header("Referer", QUARK_REFERER)
        .header("Cookie", cookie)
        .timeout(Duration::from_secs(10))
        .send()
        .await?
        .json()
        .await?;

    parse_dir_response(pdir, &val)
}

fn merge_set_cookies(base_cookie: &str, headers: &reqwest::header::HeaderMap) -> String {
    let mut jar: Vec<(String, String)> = Vec::new();
    for part in base_cookie.split(';') {
        if let Some((k, v)) = part.split_once('=') {
            let key = k.trim();
            let val = v.trim();
            if !key.is_empty() {
                if let Some(existing) = jar.iter_mut().find(|(ek, _)| ek == key) {
                    existing.1 = val.to_string();
                } else {
                    jar.push((key.to_string(), val.to_string()));
                }
            }
        }
    }
    for val in headers.get_all(reqwest::header::SET_COOKIE).iter() {
        if let Ok(raw) = val.to_str() {
            let pair = raw.split(';').next().unwrap_or("");
            if let Some((k, v)) = pair.split_once('=') {
                let key = k.trim();
                let val_str = v.trim();
                if !key.is_empty() {
                    if let Some(existing) = jar.iter_mut().find(|(ek, _)| ek == key) {
                        existing.1 = val_str.to_string();
                    } else {
                        jar.push((key.to_string(), val_str.to_string()));
                    }
                }
            }
        }
    }
    jar.into_iter()
        .map(|(k, v)| format!("{k}={v}"))
        .collect::<Vec<_>>()
        .join("; ")
}

/// 获取夸克文件免转存直链及播放请求头（UA / Referer / Cookie）
pub async fn get_direct_link(
    client: &Client,
    cookie: &str,
    fid: &str,
    file_name: Option<&str>,
) -> Result<QuarkDirectLink> {
    let cookie = validate_cookie(cookie)?;
    if fid.trim().is_empty() {
        return Err(anyhow!("缺少夸克文件 fid"));
    }

    let resp = client
        .post("https://drive-pc.quark.cn/1/clouddrive/file/download?pr=ucpro&fr=pc&uc_param_str=")
        .header("User-Agent", QUARK_USER_AGENT)
        .header("Referer", QUARK_REFERER)
        .header("Cookie", cookie)
        .header("Content-Type", "application/json")
        .json(&json!({ "fids": [fid] }))
        .timeout(Duration::from_secs(10))
        .send()
        .await?;
    let merged_cookie = merge_set_cookies(cookie, resp.headers());
    let val: Value = resp.json().await?;

    let entry = val
        .get("data")
        .and_then(|v| v.as_array())
        .and_then(|arr| arr.first())
        .ok_or_else(|| {
            let msg = val
                .get("message")
                .and_then(|v| v.as_str())
                .unwrap_or("未获取到直链，请检查 Cookie 是否有效");
            anyhow!("夸克直链获取失败: {}", msg)
        })?;

    let download_url = entry
        .get("download_url")
        .and_then(|v| v.as_str())
        .filter(|s| !s.is_empty())
        .ok_or_else(|| anyhow!("夸克返回空 download_url"))?
        .to_string();

    let resolved_name = entry
        .get("file_name")
        .and_then(|v| v.as_str())
        .filter(|s| !s.is_empty())
        .map(|s| s.to_string())
        .or_else(|| file_name.map(|s| s.to_string()))
        .unwrap_or_else(|| format!("{}.mp4", fid));

    let size = entry.get("size").and_then(|v| v.as_u64()).unwrap_or(0);

    Ok(QuarkDirectLink {
        fid: fid.to_string(),
        file_name: resolved_name,
        url: download_url,
        size,
        headers: build_playback_headers(&merged_cookie),
    })
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn test_video_detection_and_headers() {
        assert!(is_video_filename("庆余年.S02E01.2160p.HEVC.mkv"));
        assert!(is_video_filename("Movie.MP4"));
        assert!(!is_video_filename("字幕.srt"));

        let headers = build_playback_headers("b-user-id=test; _puus=abc");
        assert_eq!(headers.get("Referer").map(String::as_str), Some(QUARK_REFERER));
        assert!(headers.get("User-Agent").unwrap().contains("quark-cloud-drive"));
        assert!(headers.get("Cookie").unwrap().contains("_puus=abc"));
    }

    #[test]
    fn test_parse_dir_response_sorting() {
        let sample = json!({
            "code": 0,
            "data": {
                "list": [
                    { "fid": "f2", "file_name": "readme.txt", "dir": false, "size": 128 },
                    { "fid": "f3", "file_name": "E01.4K.mp4", "dir": false, "size": 4294967296u64 },
                    { "fid": "d1", "file_name": "剧集合集", "dir": true, "size": 0 }
                ]
            },
            "metadata": { "_total": 3 }
        });
        let res = parse_dir_response("0", &sample).unwrap();
        assert_eq!(res.total, 3);
        assert!(res.items[0].is_dir);
        assert!(res.items[1].is_video);
        assert_eq!(res.items[2].file_name, "readme.txt");
    }
}
