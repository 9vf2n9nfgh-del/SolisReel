use std::collections::HashMap;
use std::path::{Path, PathBuf};
use std::sync::RwLock;
use std::time::{Duration, Instant};

use anyhow::{anyhow, Context, Result};
use reqwest::Client;
use serde::{Deserialize, Serialize};
use serde_json::{json, Value};

use crate::cms::parse_play_routes;
use crate::models::{HomeBundle, HomeFeed, PlayRoute, SourceHealth, SourceSite, VodCategory, VodDetail, VodItem};

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct RuntimeComponentInfo {
    pub kind: String,
    pub name: String,
    pub installed: bool,
    pub running: bool,
    pub bridge_url: Option<String>,
    pub install_dir: PathBuf,
    pub executable_path: Option<PathBuf>,
    pub detail: Option<String>,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct SpiderPlayResult {
    pub url: String,
    pub headers: HashMap<String, String>,
    pub needs_sniff: bool,
    pub parse_flag: i64,
}

#[derive(Debug, Serialize)]
struct SpiderInvokePayload<'a> {
    action: &'a str,
    site_id: &'a str,
    site_name: &'a str,
    source_type: &'a str,
    api: &'a str,
    ext: Option<&'a str>,
    jar_url: Option<&'a str>,
    jar_md5: Option<&'a str>,
    jar_path: Option<String>,
    base_url: Option<&'a str>,
    params: Value,
    drive_cookies: HashMap<String, String>,
}

pub struct SpiderRuntimeManager {
    base_dir: PathBuf,
    client: Client,
    local_client: Client,
    endpoints: RwLock<HashMap<String, String>>,
    drive_cookies: RwLock<HashMap<String, String>>,
}

impl SpiderRuntimeManager {
    pub fn new(base_dir: PathBuf, client: Client) -> Self {
        let local_client = Client::builder()
            .no_proxy()
            .build()
            .unwrap_or_else(|_| client.clone());
        Self {
            base_dir,
            client,
            local_client,
            endpoints: RwLock::new(HashMap::new()),
            drive_cookies: RwLock::new(HashMap::new()),
        }
    }

    pub fn set_drive_cookies(&self, cookies: HashMap<String, String>) {
        if let Ok(mut map) = self.drive_cookies.write() {
            *map = cookies;
        }
    }

    pub fn get_drive_cookies(&self) -> HashMap<String, String> {
        self.drive_cookies
            .read()
            .map(|map| map.clone())
            .unwrap_or_default()
    }

    pub fn runtimes_dir(&self) -> PathBuf {
        self.base_dir.join("runtimes")
    }

    pub fn jar_cache_dir(&self) -> PathBuf {
        self.base_dir.join("jar_cache")
    }

    pub fn kind_for_source_type(source_type: &str) -> Option<&'static str> {
        match source_type.trim() {
            "spider_jar" => Some("jvm"),
            "spider_js" | "spider_catvod" => Some("js"),
            "spider_catpaw" => Some("catpaw"),
            "spider_py" => Some("python"),
            _ => None,
        }
    }

    pub fn register_bridge(&self, kind: &str, bridge_url: String) {
        if let Ok(mut guard) = self.endpoints.write() {
            guard.insert(kind.to_string(), bridge_url.trim_end_matches('/').to_string());
        }
    }

    pub fn unregister_bridge(&self, kind: &str) {
        if let Ok(mut guard) = self.endpoints.write() {
            guard.remove(kind);
        }
    }

    pub fn get_bridge(&self, kind: &str) -> Option<String> {
        self.endpoints
            .read()
            .ok()
            .and_then(|guard| guard.get(kind).cloned())
    }

    pub fn inspect_components(&self) -> Vec<RuntimeComponentInfo> {
        let specs: [(&str, &str, &[&str], &[&str]); 3] = [
            (
                "jvm",
                "JVM Spider Runtime",
                &["bin/java", "bin/java.exe", "jre/bin/java", "jre/bin/java.exe", "java", "java.exe"],
                &["spider-jvm-bridge.jar", "bridge.jar", "spider-bridge.jar", "bridge/spider-bridge.jar"],
            ),
            (
                "js",
                "JS/CatVod Spider Runtime",
                &["node", "node.exe", "bin/node", "bin/node.exe", "bun", "bun.exe", "deno", "deno.exe"],
                &["spider-js-bridge.mjs", "bridge.js", "index.js", "server.js"],
            ),
            (
                "python",
                "Python Spider Runtime",
                &["python3", "python", "python.exe", "bin/python3", "bin/python", "Scripts/python.exe"],
                &["spider_py_bridge.py", "bridge.py", "main.py", "server.py"],
            ),
        ];

        let mut components: Vec<RuntimeComponentInfo> = specs
            .iter()
            .map(|(kind, name, exec_candidates, bridge_candidates)| {
                let install_dir = self.runtimes_dir().join(kind);
                let executable_path = find_first_existing(&install_dir, exec_candidates);
                let bridge_file = find_first_existing(&install_dir, bridge_candidates);
                let bridge_url = self.get_bridge(kind);
                let running = bridge_url.is_some();
                let installed = executable_path.is_some() && bridge_file.is_some();

                let detail = match (&executable_path, &bridge_file, &bridge_url) {
                    (Some(_), Some(bf), Some(url)) => {
                        Some(format!("ready (bridge: {}, endpoint: {})", bf.display(), url))
                    }
                    (Some(_), Some(bf), None) => {
                        Some(format!("installed (bridge: {}, not running)", bf.display()))
                    }
                    (Some(_), None, _) => Some("executable found, missing bridge entry file".to_string()),
                    (None, Some(_), _) => Some("bridge entry found, missing runtime executable".to_string()),
                    (None, None, Some(url)) => Some(format!("external bridge registered at {}", url)),
                    (None, None, None) => Some("not installed".to_string()),
                };

                RuntimeComponentInfo {
                    kind: (*kind).to_string(),
                    name: (*name).to_string(),
                    installed,
                    running,
                    bridge_url,
                    install_dir,
                    executable_path,
                    detail,
                }
            })
            .collect();

        let unidbg_dir = self.runtimes_dir().join("unidbg");
        let core_jar = unidbg_dir.join("unidbg-android-0.9.9.jar");
        let dynarmic_jar = unidbg_dir.join("unidbg-dynarmic-0.9.9.jar");
        let unidbg_installed = core_jar.is_file() && dynarmic_jar.is_file();
        let jvm_url = self.get_bridge("jvm");
        let unidbg_running = unidbg_installed && jvm_url.is_some();
        let unidbg_detail = if unidbg_installed {
            if jvm_url.is_some() {
                "ready (随 JVM 自动启用，支持 ARM 加固壳解包)".to_string()
            } else {
                "installed (随 JVM 自动启用)".to_string()
            }
        } else {
            "not installed (点击「一键安装」后可运行 Guard/SO 加固源)".to_string()
        };
        components.push(RuntimeComponentInfo {
            kind: "unidbg".to_string(),
            name: "加固壳支持 (Unidbg 0.9.9 · Dynarmic)".to_string(),
            installed: unidbg_installed,
            running: unidbg_running,
            bridge_url: if unidbg_running { jvm_url } else { None },
            install_dir: unidbg_dir,
            executable_path: unidbg_installed.then_some(core_jar),
            detail: Some(unidbg_detail),
        });

        components
    }

    pub async fn ensure_jar_cached(&self, jar_url: &str, jar_md5: Option<&str>) -> Result<PathBuf> {
        let trimmed_url = jar_url.trim();
        if trimmed_url.is_empty() {
            return Err(anyhow!("jar_url is empty"));
        }

        let cache_dir = self.jar_cache_dir();
        tokio::fs::create_dir_all(&cache_dir)
            .await
            .with_context(|| format!("failed to create jar cache dir: {}", cache_dir.display()))?;

        let key = jar_md5
            .map(str::trim)
            .filter(|s| !s.is_empty())
            .map(sanitize_cache_key)
            .filter(|s| !s.is_empty())
            .unwrap_or_else(|| format!("{:016x}", fnv1a_64(trimmed_url.as_bytes())));

        let target_path = cache_dir.join(format!("{key}.jar"));
        if let Ok(meta) = tokio::fs::metadata(&target_path).await {
            if meta.is_file() && meta.len() > 0 {
                return Ok(target_path);
            }
        }

        let resp = self
            .client
            .get(trimmed_url)
            .send()
            .await
            .with_context(|| format!("failed to download jar from {trimmed_url}"))?
            .error_for_status()
            .with_context(|| format!("jar download returned error status for {trimmed_url}"))?;

        let bytes = resp
            .bytes()
            .await
            .context("failed to read jar response bytes")?;

        if bytes.is_empty() {
            return Err(anyhow!("downloaded jar is empty: {trimmed_url}"));
        }

        let tmp_path = cache_dir.join(format!("{key}.jar.tmp"));
        tokio::fs::write(&tmp_path, &bytes)
            .await
            .with_context(|| format!("failed to write temp jar: {}", tmp_path.display()))?;
        tokio::fs::rename(&tmp_path, &target_path)
            .await
            .with_context(|| format!("failed to finalize jar cache: {}", target_path.display()))?;

        Ok(target_path)
    }

    async fn invoke(
        &self,
        source: &SourceSite,
        action: &str,
        params: Value,
        timeout: Option<Duration>,
    ) -> Result<(Value, u64)> {
        let kind = Self::kind_for_source_type(&source.source_type).ok_or_else(|| {
            anyhow!("unsupported spider source_type: {}", source.source_type)
        })?;

        let bridge_base = self
            .get_bridge(kind)
            .ok_or_else(|| anyhow!("no bridge registered for runtime kind '{kind}'"))?;

        let jar_path = match source.jar_url.as_deref().map(str::trim).filter(|s| !s.is_empty()) {
            Some(url) if is_http_url(url) => {
                let cached = self
                    .ensure_jar_cached(url, source.jar_md5.as_deref())
                    .await?;
                Some(cached.to_string_lossy().to_string())
            }
            Some(local) => {
                let cleaned = local.split(";md5;").next().unwrap_or(local);
                let normalized = if let Some(rest) = cleaned.strip_prefix("file://") {
                    let bytes = rest.as_bytes();
                    if bytes.len() >= 3 && bytes[0] == b'/' && bytes[1].is_ascii_alphabetic() && bytes[2] == b':' {
                        rest[1..].to_string()
                        } else {
                        rest.to_string()
                    }
                    } else if let Some(rest) = cleaned.strip_prefix("clan://localhost/") {
                    format!("/sdcard/{}", rest)
                        } else {
                    cleaned.to_string()
                    };
                Some(normalized.replace("%20", " "))
            }
            None => None,
        };

        let jar_path_str = jar_path.clone();
        let payload = SpiderInvokePayload {
            action,
            site_id: &source.id,
            site_name: &source.name,
            source_type: &source.source_type,
            api: &source.api,
            ext: source.ext.as_deref(),
            jar_url: source.jar_url.as_deref(),
            jar_md5: source.jar_md5.as_deref(),
            jar_path,
            base_url: source.base_url.as_deref(),
            params,
            drive_cookies: self.get_drive_cookies(),
        };

        let endpoint = format!("{}/spider/invoke", bridge_base.trim_end_matches('/'));
        let started = Instant::now();
        let http = if endpoint.contains("://127.0.0.1") || endpoint.contains("://localhost") {
            &self.local_client
        } else {
            &self.client
        };
        let mut req = http.post(&endpoint).json(&payload);
        if let Some(dur) = timeout {
            req = req.timeout(dur);
        }

        let resp = req
            .send()
            .await
            .with_context(|| format!("failed to invoke spider bridge at {endpoint}"))?;
        let status = resp.status();
        let raw_text = resp.text().await.unwrap_or_default();

        let unidbg_installed = self
            .runtimes_dir()
            .join("unidbg")
            .join("unidbg-android-0.9.9.jar")
            .is_file();

        if !status.is_success() {
            let server_err = extract_bridge_error_message(&raw_text)
                .unwrap_or_else(|| format!("HTTP {status}"));
            return Err(anyhow!(format_spider_failure(
                source,
                jar_path_str.as_deref(),
                &server_err,
                unidbg_installed,
            )));
        }

        let body: Value = serde_json::from_str(&raw_text)
            .context("failed to decode spider bridge JSON response")?;
        let latency_ms = started.elapsed().as_millis() as u64;

        if let Some(false) = body.get("ok").and_then(Value::as_bool) {
            let err_msg = body
                .get("error")
                .and_then(Value::as_str)
                .unwrap_or("spider bridge returned ok=false");
            return Err(anyhow!(format_spider_failure(
                source,
                jar_path_str.as_deref(),
                err_msg,
                unidbg_installed,
            )));
        }

        Ok((body, latency_ms))
    }

    pub async fn fetch_home_feed(&self, source: &SourceSite, page: u32) -> Result<HomeFeed> {
        let (body, latency_ms) = self
            .invoke(source, "home", json!({ "page": page }), None)
            .await?;

        Ok(HomeFeed {
            classes: extract_vod_categories(&body),
            list: extract_vod_items(&body, source, latency_ms),
            filters: body.get("filters").cloned().unwrap_or(Value::Null),
        })
    }

    pub async fn fetch_home(&self, source: &SourceSite, page: u32) -> Result<Vec<VodItem>> {
        Ok(self.fetch_home_feed(source, page).await?.list)
    }

    pub async fn run_action(&self, source: &SourceSite, action_payload: &str) -> Result<Value> {
        let (body, _) = self
            .invoke(
                source,
                "action",
                json!({ "action": action_payload }),
                Some(Duration::from_secs(12)),
            )
            .await?;
        Ok(body)
    }

    pub async fn reply_dialog(&self, source: &SourceSite, payload: Value) -> Result<Value> {
        let (body, _) = self
            .invoke(
                source,
                "dialog_reply",
                payload,
                Some(Duration::from_secs(15)),
            )
            .await?;
        Ok(body)
    }

    pub async fn fetch_category(&self, source: &SourceSite, type_id: &str, page: u32) -> Result<Vec<VodItem>> {
        self.fetch_category_with_filters(source, type_id, page, None).await
    }

    pub async fn fetch_category_with_filters(
        &self,
        source: &SourceSite,
        type_id: &str,
        page: u32,
        extend: Option<&HashMap<String, String>>,
    ) -> Result<Vec<VodItem>> {
        let pg = page.max(1).to_string();
        let mut payload = json!({ "tid": type_id, "pg": pg, "filter": true });
        if let Some(ext_map) = extend {
            if !ext_map.is_empty() {
                payload["extend"] = serde_json::to_value(ext_map).unwrap_or(Value::Null);
            }
        }
        let (body, latency_ms) = self
            .invoke(source, "category", payload, None)
            .await?;

        Ok(extract_vod_items(&body, source, latency_ms))
    }

    pub async fn fetch_home_bundle(&self, source: &SourceSite, page: u32) -> Result<HomeBundle> {
        let feed = self.fetch_home_feed(source, page).await?;
        Ok(HomeBundle {
            classes: feed.classes,
            items: feed.list,
            filters: feed.filters,
        })
    }

    pub async fn fetch_detail(&self, source: &SourceSite, vod_id: &str) -> Result<VodDetail> {
        static DETAIL_CACHE: std::sync::OnceLock<std::sync::Mutex<HashMap<String, (Instant, VodDetail)>>> =
            std::sync::OnceLock::new();
        const SPIDER_DETAIL_CACHE_TTL: Duration = Duration::from_secs(600);
        const SPIDER_DETAIL_CACHE_MAX: usize = 64;
        let cache_key = format!("{}:{}", source.id, vod_id);
        if let Ok(mut cache) = DETAIL_CACHE
            .get_or_init(|| std::sync::Mutex::new(HashMap::new()))
            .lock()
        {
            if let Some((ts, cached)) = cache.get(&cache_key) {
                if ts.elapsed() < SPIDER_DETAIL_CACHE_TTL && !cached.routes.is_empty() {
                    return Ok(cached.clone());
                }
            }
            cache.remove(&cache_key);
        }
        let (body, _) = self
            .invoke(
                source,
                "detail",
                json!({ "vod_id": vod_id, "id": vod_id, "ids": [vod_id] }),
                None,
            )
            .await?;

        let dialog = body.get("dialog").cloned().filter(|v| !v.is_null());
        let toast = body
            .get("toast")
            .and_then(Value::as_str)
            .map(|s| s.trim().to_string())
            .filter(|s| !s.is_empty());

        let obj = match extract_detail_object(&body) {
            Some(o) => o,
            None if dialog.is_some() || toast.is_some() => {
                return Ok(VodDetail {
                    vod_id: vod_id.to_string(),
                    vod_name: String::new(),
                    vod_pic: String::new(),
                    vod_remarks: String::new(),
                    vod_year: String::new(),
                    vod_area: String::new(),
                    vod_actor: String::new(),
                    vod_director: String::new(),
                    vod_content: String::new(),
                    source_id: source.id.clone(),
                    source_name: source.name.clone(),
                    routes: Vec::new(),
                    dialog,
                    toast,
                });
            }
            None => return Err(anyhow!("missing detail object in spider response")),
        };

       let play_from = get_str(obj, &["vod_play_from", "play_from", "playFrom"]).unwrap_or_default();
        let play_url = get_str(obj, &["vod_play_url", "play_url", "playUrl"]).unwrap_or_default();
        let mut routes = parse_play_routes(&play_from, &play_url);

        if routes.is_empty() && !play_url.trim().is_empty() {
            routes = parse_spider_fallback_routes(&play_from, &play_url);
        }

        if routes.is_empty() {
            if let Some(raw_routes) = obj.get("routes").and_then(Value::as_array) {
                routes = raw_routes
                    .iter()
                    .filter_map(|r| serde_json::from_value::<PlayRoute>(r.clone()).ok())
                    .collect();
            }
        }

     if routes.is_empty() && dialog.is_none() && toast.is_none() {
             let raw_body = body.to_string();
             let body_preview: String = raw_body.chars().take(300).collect();
             tracing::warn!(source = %source.name, vod_id = %vod_id, play_from = %play_from, play_url = %play_url, body_preview = %body_preview, "fetch_detail returned empty routes");
     }
let detail = VodDetail {
            vod_id: get_str(obj, &["vod_id", "id"]).unwrap_or_else(|| vod_id.to_string()),
            vod_name: get_str(obj, &["vod_name", "name", "title"]).unwrap_or_default(),
            vod_pic: get_str(obj, &["vod_pic", "pic", "poster"]).unwrap_or_default(),
            vod_remarks: get_str(obj, &["vod_remarks", "remarks"]).unwrap_or_default(),
            vod_year: get_str(obj, &["vod_year", "year"]).unwrap_or_default(),
            vod_area: get_str(obj, &["vod_area", "area"]).unwrap_or_default(),
            vod_actor: get_str(obj, &["vod_actor", "actor"]).unwrap_or_default(),
            vod_director: get_str(obj, &["vod_director", "director"]).unwrap_or_default(),
            vod_content: get_str(obj, &["vod_content", "content", "des"]).unwrap_or_default(),
            source_id: source.id.clone(),
            source_name: source.name.clone(),
            routes,
            dialog,
            toast,
        };
        if !detail.routes.is_empty() && detail.dialog.is_none() && detail.toast.is_none() {
            if let Ok(mut cache) = DETAIL_CACHE
                .get_or_init(|| std::sync::Mutex::new(HashMap::new()))
                .lock()
            {
                cache.retain(|_, (ts, _)| ts.elapsed() < SPIDER_DETAIL_CACHE_TTL);
                if cache.len() >= SPIDER_DETAIL_CACHE_MAX {
                    if let Some(oldest) = cache
                        .iter()
                        .min_by_key(|(_, (ts, _))| *ts)
                        .map(|(k, _)| k.clone())
                    {
                        cache.remove(&oldest);
                    }
                }
                cache.insert(cache_key, (Instant::now(), detail.clone()));
            }
        }
        Ok(detail)
    }

    pub async fn search_single(
        &self,
        source: &SourceSite,
        keyword: &str,
        timeout_secs: u64,
    ) -> (Vec<VodItem>, SourceHealth) {
        let started = Instant::now();
        let timeout = Duration::from_secs(timeout_secs.max(1));

        match self
            .invoke(
                source,
                "search",
                json!({ "keyword": keyword, "wd": keyword, "key": keyword }),
                Some(timeout),
            )
            .await
        {
            Ok((body, latency_ms)) => {
                let items = extract_vod_items(&body, source, latency_ms);
                let health = SourceHealth {
                    source_id: source.id.clone(),
                    source_name: source.name.clone(),
                    ok: true,
                    latency_ms,
                    count: items.len(),
                    error: None,
                };
                (items, health)
            }
            Err(err) => {
                let latency_ms = started.elapsed().as_millis() as u64;
                let health = SourceHealth {
                    source_id: source.id.clone(),
                    source_name: source.name.clone(),
                    ok: false,
                    latency_ms,
                    count: 0,
                    error: Some(err.to_string()),
                };
                (Vec::new(), health)
            }
        }
    }

    pub async fn resolve_play(
        &self,
        source: &SourceSite,
        route_name: &str,
        raw_url: &str,
    ) -> Result<SpiderPlayResult> {
        let mut last_body = Value::Null;
        let mut resolved_url_opt = None;
        for attempt in 0..2 {
            let (body, _) = self
                .invoke(
                    source,
                    "play",
                    json!({
                        "flag": route_name,
                        "route_name": route_name,
                        "id": raw_url,
                        "url": raw_url
                    }),
                    None,
                )
                .await?;
            let data_obj = body.get("data");
            if let Some(u) = extract_play_url(&body)
                .or_else(|| data_obj.and_then(extract_play_url))
                .filter(|s| !s.is_empty())
            {
                last_body = body;
                resolved_url_opt = Some(u);
                break;
            }
            let preview = serde_json::to_string(&body).unwrap_or_default();
            let lower = preview.to_ascii_lowercase();
            let has_dialog = body.get("dialog").is_some_and(|v| !v.is_null());
            let toast_str = body
                .get("toast")
                .and_then(Value::as_str)
                .map(str::trim)
                .unwrap_or("");
            let is_auth_toast = toast_str.contains("扫码")
                || toast_str.contains("登录")
                || toast_str.contains("授权")
                || toast_str.to_ascii_lowercase().contains("token")
                || toast_str.to_ascii_lowercase().contains("cookie");
            let is_transient = lower.contains("404")
                || lower.contains("429")
                || lower.contains("500")
                || lower.contains("502")
                || lower.contains("503")
                || lower.contains("504")
                || lower.contains("timeout")
                || lower.contains("eof")
                || preview.contains("接口异常");
            last_body = body;
            if attempt == 0 && is_transient && !has_dialog && !is_auth_toast {
                tokio::time::sleep(Duration::from_millis(600)).await;
                continue;
            }
            break;
        }

        let body = last_body;
        let data_obj = body.get("data");
        let url = match resolved_url_opt {
            Some(u) => u,
            None if raw_url.starts_with("http") => raw_url.to_string(),
            None => {
                let preview: String = serde_json::to_string(&body)
                    .unwrap_or_default()
                    .chars()
                    .take(360)
                    .collect();
                let toast_msg = body
                    .get("toast")
                    .and_then(Value::as_str)
                    .map(str::trim)
                    .filter(|s| !s.is_empty());
                let dlg_msg = body
                    .get("dialog")
                    .and_then(|d| {
                        d.get("title")
                            .and_then(Value::as_str)
                            .filter(|s| !s.trim().is_empty())
                            .or_else(|| {
                                d.get("message")
                                    .and_then(Value::as_str)
                                    .filter(|s| !s.trim().is_empty())
                            })
                    })
                    .map(str::trim);
                if let Some(msg) = toast_msg.or(dlg_msg) {
                    return Err(anyhow!("{msg} (raw={preview})"));
                }
                if body.get("dialog").is_some_and(|v| !v.is_null()) {
                    return Err(anyhow!("线路需要扫码或确认授权 (raw={preview})"));
                }
                return Err(anyhow!("spider returned empty play url; raw={preview}"));
            }
        };

        let parse_val = get_i64(&body, &["parse"])
            .or_else(|| data_obj.and_then(|d| get_i64(d, &["parse"])))
            .unwrap_or(0);
        let jx_val = get_i64(&body, &["jx"])
            .or_else(|| data_obj.and_then(|d| get_i64(d, &["jx"])))
            .unwrap_or(0);
        let needs_sniff = parse_val == 1 || jx_val == 1;
        let parse_flag = if parse_val != 0 { parse_val } else { jx_val };
        let mut headers = parse_headers_field(&body);
        if let Some(d) = data_obj {
            for (k, v) in parse_headers_field(d) {
                headers.entry(k).or_insert(v);
            }
        }

        Ok(SpiderPlayResult {
            url,
            headers,
            needs_sniff,
            parse_flag,
        })
    }
}

fn parse_spider_fallback_routes(vod_play_from: &str, vod_play_url: &str) -> Vec<PlayRoute> {
    let from_parts: Vec<&str> = vod_play_from.split("$$$").collect();
    vod_play_url
        .split("$$$")
        .enumerate()
        .filter_map(|(idx, raw_route_urls)| {
            let route_name = from_parts
                .get(idx)
                .map(|s| s.trim())
                .filter(|s| !s.is_empty())
                .map(|s| s.to_string())
                .unwrap_or_else(|| format!("线路{}", idx + 1));
            let episodes: Vec<crate::models::Episode> = raw_route_urls
                .split('#')
                .enumerate()
                .filter_map(|(ep_idx, raw_ep)| {
                    let trimmed = raw_ep.trim();
                    if trimmed.is_empty() {
                        return None;
                    }
                    let (name, url) = if let Some((l, r)) = trimmed.split_once('$') {
                        let u = r.trim();
                        if u.is_empty() {
                            return None;
                        }
                        let n = l.trim();
                        (
                            if n.is_empty() { format!("第{}集", ep_idx + 1) } else { n.to_string() },
                            u.to_string(),
                        )
                    } else {
                        (format!("第{}集", ep_idx + 1), trimmed.to_string())
                    };
                    Some(crate::models::Episode { name, url })
                })
                .collect();
            (!episodes.is_empty()).then_some(PlayRoute {
                name: route_name,
                episodes,
            })
        })
        .collect()
}

fn is_http_url(url: &str) -> bool {
    url.split_once("://")
        .is_some_and(|(scheme, _)| scheme.eq_ignore_ascii_case("http") || scheme.eq_ignore_ascii_case("https"))
}

fn extract_bridge_error_message(raw_text: &str) -> Option<String> {
    let trimmed = raw_text.trim();
    if trimmed.is_empty() {
        return None;
    }
    if let Ok(val) = serde_json::from_str::<Value>(trimmed) {
        if let Some(msg) = val.get("error").and_then(Value::as_str) {
            let clean = msg.trim();
            if !clean.is_empty() {
                return Some(clean.to_string());
            }
        }
    }
    let preview: String = trimmed.chars().take(300).collect();
    Some(preview)
}

fn format_spider_failure(
    source: &SourceSite,
    jar_path: Option<&str>,
    raw_error: &str,
    unidbg_installed: bool,
) -> String {
    if source.source_type.trim() == "spider_jar" {
        if let Some(path) = jar_path {
            if let Some(guards) = detect_android_native_guard_jar(Path::new(path)) {
                if raw_error.contains("加固壳支持") {
                    return raw_error.to_string();
                }
                if unidbg_installed {
                    return format!("加固源已解包但爬虫运行异常: {raw_error}");
                }
                let joined = guards.join(", ");
                return format!(
                    "该爬虫源使用 Android 原生 ARM 加密壳（含 {joined}），请前往「设置 -> 蜘蛛组件」一键安装「加固壳支持 (Unidbg 0.9.9 · Dynarmic)」后重试。（底层错误: {raw_error}）"
                );
            }
        }
    }
    raw_error.to_string()
}

/// 扫描 ZIP Central Directory 条目名，识别 Android 原生 `.so` / `.guard` 加密壳。
pub fn detect_android_native_guard_jar(path: &Path) -> Option<Vec<String>> {
    let bytes = std::fs::read(path).ok()?;
    let entries = parse_zip_entry_names(&bytes);
    let mut guards = Vec::new();
    for name in entries {
        let lower = name.to_ascii_lowercase();
        let is_so = lower.ends_with(".so")
            && (lower.starts_with("assets/")
                || lower.starts_with("lib/")
                || lower.contains("guard")
                || lower.contains("dex"));
        let is_guard = lower.ends_with(".guard");
        if (is_so || is_guard) && !guards.contains(&name) {
            guards.push(name);
            if guards.len() >= 4 {
                break;
            }
        }
    }
    (!guards.is_empty()).then_some(guards)
}

fn parse_zip_entry_names(bytes: &[u8]) -> Vec<String> {
    if bytes.len() < 22 {
        return Vec::new();
    }
    let min_eocd = bytes.len().saturating_sub(65_557);
    let mut eocd_pos = None;
    let mut i = bytes.len() - 22;
    loop {
        if bytes[i..].starts_with(b"PK\x05\x06") {
            eocd_pos = Some(i);
            break;
        }
        if i <= min_eocd {
            break;
        }
        i -= 1;
    }

    let mut names = Vec::new();
    if let Some(pos) = eocd_pos {
        let cd_size = u32::from_le_bytes(bytes[pos + 12..pos + 16].try_into().unwrap_or([0; 4])) as usize;
        let cd_offset = u32::from_le_bytes(bytes[pos + 16..pos + 20].try_into().unwrap_or([0; 4])) as usize;
        if cd_offset < pos && cd_offset.saturating_add(cd_size) <= pos {
            let mut cur = cd_offset;
            let end = cd_offset + cd_size;
            while cur + 46 <= end {
                if !bytes[cur..].starts_with(b"PK\x01\x02") {
                    break;
                }
                let name_len = u16::from_le_bytes([bytes[cur + 28], bytes[cur + 29]]) as usize;
                let extra_len = u16::from_le_bytes([bytes[cur + 30], bytes[cur + 31]]) as usize;
                let comment_len = u16::from_le_bytes([bytes[cur + 32], bytes[cur + 33]]) as usize;
                let header_end = cur + 46 + name_len;
                if header_end > end {
                    break;
                }
                if let Ok(name) = std::str::from_utf8(&bytes[cur + 46..header_end]) {
                    names.push(name.to_string());
                }
                cur = header_end + extra_len + comment_len;
            }
            return names;
        }
    }
    names
}

fn find_first_existing(dir: &Path, candidates: &[&str]) -> Option<PathBuf> {
    for rel in candidates {
        let candidate = dir.join(rel);
        if candidate.is_file() {
            return Some(candidate);
        }
    }
    None
}

fn sanitize_cache_key(raw: &str) -> String {
    raw.chars()
        .filter(|c| c.is_ascii_alphanumeric() || *c == '_' || *c == '-')
        .collect()
}

fn fnv1a_64(bytes: &[u8]) -> u64 {
    let mut hash: u64 = 0xcbf29ce484222325;
    for b in bytes {
        hash ^= *b as u64;
        hash = hash.wrapping_mul(0x100000001b3);
    }
    hash
}

fn get_str(val: &Value, keys: &[&str]) -> Option<String> {
    for key in keys {
        if let Some(v) = val.get(*key) {
            if let Some(s) = v.as_str() {
                return Some(s.to_string());
            }
            if v.is_number() {
                return Some(v.to_string());
            }
        }
    }
    None
}

fn get_i64(val: &Value, keys: &[&str]) -> Option<i64> {
    for key in keys {
        if let Some(v) = val.get(*key) {
            if let Some(n) = v.as_i64() {
                return Some(n);
            }
            if let Some(s) = v.as_str() {
                if let Ok(n) = s.trim().parse::<i64>() {
                    return Some(n);
                }
            }
        }
    }
    None
}

fn extract_vod_categories(body: &Value) -> Vec<VodCategory> {
    let top_cls = body.get("class").and_then(Value::as_array);
    let data_cls = body
        .get("data")
        .and_then(|d| d.get("class"))
        .and_then(Value::as_array);
    let cls_arr = match (top_cls, data_cls) {
        (Some(t), _) if !t.is_empty() => Some(t),
        (_, Some(d)) if !d.is_empty() => Some(d),
        (Some(t), _) => Some(t),
        (_, d) => d,
    };
    let Some(arr) = cls_arr else {
        return Vec::new();
    };
    arr.iter()
        .filter_map(|item| {
            let type_id = get_str(item, &["type_id", "id", "tid"])?;
            let type_name = get_str(item, &["type_name", "name", "title"])?;
            Some(VodCategory { type_id, type_name })
        })
        .collect()
}

fn extract_vod_items(body: &Value, source: &SourceSite, latency_ms: u64) -> Vec<VodItem> {
let parsed_body: Option<Value> = body.as_str().and_then(|s| serde_json::from_str::<Value>(s).ok());
    let body: &Value = parsed_body.as_ref().unwrap_or(body);
    let top_list = body.get("list").and_then(Value::as_array).or_else(|| body.get("items").and_then(Value::as_array));
    let parsed_data: Option<Value> = body.get("data").and_then(Value::as_str).and_then(|s| serde_json::from_str::<Value>(s).ok());
    let data_val: Option<&Value> = parsed_data.as_ref().or_else(|| body.get("data"));
    let data_list = data_val.and_then(|d| d.get("list").and_then(Value::as_array).or_else(|| d.get("items").and_then(Value::as_array)).or_else(|| d.as_array()));
    let body_arr = body.as_array();
    let list = match (top_list, data_list, body_arr) {
        (Some(t), _, _) if !t.is_empty() => Some(t),
        (_, Some(d), _) if !d.is_empty() => Some(d),
        (_, _, Some(b)) => Some(b),
        (Some(t), _, _) => Some(t),
        (_, d, _) => d,
    };

    let Some(arr) = list else {
        return Vec::new();
    };

    arr.iter()
        .filter_map(|item| {
            let mut vod_tag = get_str(item, &["vod_tag"]).unwrap_or_default();
            if vod_tag.is_empty()
                && item
                    .get("cate")
                    .and_then(|c| c.get("id"))
                    .is_some_and(|v| !v.is_null() && v.as_str().map(|s| !s.is_empty()).unwrap_or(true))
            {
                vod_tag = "folder".to_string();
            }
            let vod_id = get_str(item, &["vod_id", "id"]).or_else(|| {
                if vod_tag == "folder" {
                    item.get("cate")
                        .and_then(|c| get_str(c, &["id"]))
                        .or_else(|| get_str(item, &["type_id"]))
                } else {
                    None
                }
            })?;
            let vod_name = get_str(item, &["vod_name", "name", "title"]).unwrap_or_default();
            Some(VodItem {
                vod_id,
                vod_name,
                vod_pic: get_str(item, &["vod_pic", "pic", "poster"]).unwrap_or_default(),
                vod_remarks: get_str(item, &["vod_remarks", "remarks"]).unwrap_or_default(),
                type_name: get_str(item, &["type_name", "type"]).unwrap_or_default(),
                vod_year: get_str(item, &["vod_year", "year"]).unwrap_or_default(),
                vod_area: get_str(item, &["vod_area", "area"]).unwrap_or_default(),
                source_id: source.id.clone(),
                source_name: source.name.clone(),
                action: get_str(item, &["action"]).unwrap_or_default(),
                vod_tag,
                latency_ms,
            })
        })
        .collect()
}

fn extract_detail_object(body: &Value) -> Option<&Value> {
    if let Some(first) = body.get("list").and_then(Value::as_array).and_then(|a| a.first()) {
        return Some(first);
    }
    if let Some(data) = body.get("data") {
        if let Some(first) = data.get("list").and_then(Value::as_array).and_then(|a| a.first()) {
            return Some(first);
        }
        if let Some(first) = data.as_array().and_then(|a| a.first()) {
            return Some(first);
        }
        if data.is_object()
            && (data.get("vod_play_url").is_some()
                || data.get("play_url").is_some()
                || data.get("vod_id").is_some()
                || data.get("vod_name").is_some())
        {
            return Some(data);
        }
    }
    body.is_object().then_some(body)
}

fn parse_headers_field(val: &Value) -> HashMap<String, String> {
    let raw = val.get("headers").or_else(|| val.get("header"));
    match raw {
        Some(Value::Object(map)) => json_map_to_headers(map),
        Some(Value::String(s)) => match serde_json::from_str::<Value>(s) {
            Ok(Value::Object(map)) => json_map_to_headers(&map),
            _ => HashMap::new(),
        },
        _ => HashMap::new(),
    }
}

fn json_map_to_headers(map: &serde_json::Map<String, Value>) -> HashMap<String, String> {
    map.iter()
        .filter_map(|(k, v)| match v {
            Value::String(s) => Some((k.clone(), s.clone())),
            Value::Number(_) | Value::Bool(_) => Some((k.clone(), v.to_string())),
            _ => None,
        })
        .collect()
}

fn extract_play_url(data: &Value) -> Option<String> {
    ["url", "play_url", "urls"].iter().find_map(|k| match data.get(*k) {
        Some(Value::String(s)) if !s.is_empty() => Some(s.clone()),
        Some(v) if v.is_number() => Some(v.to_string()),
        Some(Value::Array(arr)) => extract_array_play_url(arr),
        _ => None,
    })
}

fn extract_array_play_url(arr: &[Value]) -> Option<String> {
    arr.iter()
        .find_map(|item| match item {
            Value::String(s) if s.contains("://") => Some(s.clone()),
            Value::Object(_) => get_str(item, &["url", "play_url", "src"]).filter(|s| s.contains("://")),
            _ => None,
        })
        .or_else(|| {
            arr.get(1)
                .and_then(Value::as_str)
                .filter(|s| !s.is_empty())
                .map(str::to_string)
        })
        .or_else(|| {
            arr.iter().find_map(|item| match item {
                Value::String(s) if !s.is_empty() => Some(s.clone()),
                Value::Object(_) => get_str(item, &["url", "play_url", "src"]).filter(|s| !s.is_empty()),
                _ => None,
            })
        })
}

#[cfg(test)]
mod tests {
    use super::*;
    use axum::{routing::post, Json, Router};
    use tokio::net::TcpListener;

    fn sample_source() -> SourceSite {
        SourceSite {
            id: "test-jar".to_string(),
            name: "Test Jar Spider".to_string(),
            api: "csp_Test".to_string(),
            enabled: true,
            avg_latency_ms: 300,
            failure_count: 0,
            last_ok_at: None,
            source_type: "spider_jar".to_string(),
            ext: Some("ext-config".to_string()),
            jar_url: None,
            jar_md5: None,
            searchable: true,
            quick_search: true,
            base_url: Some(format!("{}://127.0.0.1", "http")),
            group_name: None,
        }
    }

    async fn mock_invoke(Json(payload): Json<Value>) -> Json<Value> {
        let action = payload.get("action").and_then(Value::as_str).unwrap_or("");
        match action {
            "home" => Json(json!({
                "ok": true,
                "list": [{
                    "vod_id": "101",
                    "vod_name": "Home Movie",
                    "vod_pic": "/101.jpg",
                    "vod_remarks": "HD",
                    "type_name": "Action"
                }]
            })),
            "detail" => Json(json!({
                "ok": true,
                "list": [{
                    "vod_id": "101",
                    "vod_name": "Home Movie",
                    "vod_play_from": "LineA",
                    "vod_play_url": format!("EP1${}://127.0.0.1/1.m3u8", "http")
                }]
            })),
            "search" => Json(json!({
                "ok": true,
                "list": [{
                    "vod_id": "202",
                    "vod_name": "Search Hit"
                }]
            })),
            "play" => Json(json!({
                "ok": true,
                "url": format!("{}://127.0.0.1/stream.m3u8", "http"),
                "parse": 1,
                "header": { "Referer": format!("{}://127.0.0.1/", "http") }
            })),
            _ => Json(json!({ "ok": false, "error": "unknown action" })),
        }
    }

    #[test]
    fn test_kind_for_source_type() {
        assert_eq!(SpiderRuntimeManager::kind_for_source_type("spider_jar"), Some("jvm"));
        assert_eq!(SpiderRuntimeManager::kind_for_source_type("spider_js"), Some("js"));
        assert_eq!(SpiderRuntimeManager::kind_for_source_type("spider_catvod"), Some("js"));
        assert_eq!(SpiderRuntimeManager::kind_for_source_type("spider_catpaw"), Some("catpaw"));
        assert_eq!(SpiderRuntimeManager::kind_for_source_type("spider_py"), Some("python"));
        assert_eq!(SpiderRuntimeManager::kind_for_source_type("cms_json"), None);
    }

    #[tokio::test]
    async fn test_spider_invoke_roundtrip() {
        let app = Router::new().route("/spider/invoke", post(mock_invoke));
        let listener = TcpListener::bind("127.0.0.1:0").await.unwrap();
        let addr = listener.local_addr().unwrap();
        tokio::spawn(async move {
            axum::serve(listener, app).await.unwrap();
        });

        let temp_dir = std::env::temp_dir().join(format!("solis_spider_test_{}", std::process::id()));
        let manager = SpiderRuntimeManager::new(temp_dir, Client::new());
        manager.register_bridge("jvm", format!("{}://{addr}", "http"));

        let source = sample_source();

        let home = manager.fetch_home(&source, 1).await.unwrap();
        assert_eq!(home.len(), 1);
        assert_eq!(home[0].vod_id, "101");

        let detail = manager.fetch_detail(&source, "101").await.unwrap();
        assert_eq!(detail.vod_name, "Home Movie");
        assert_eq!(detail.routes.len(), 1);
        assert_eq!(detail.routes[0].episodes[0].url, format!("{}://127.0.0.1/1.m3u8", "http"));

        let (search_items, health) = manager.search_single(&source, "Hit", 5).await;
        assert!(health.ok);
        assert_eq!(search_items.len(), 1);
        assert_eq!(search_items[0].vod_id, "202");

        let play = manager.resolve_play(&source, "LineA", "raw").await.unwrap();
        assert_eq!(play.url, format!("{}://127.0.0.1/stream.m3u8", "http"));
        assert!(play.needs_sniff);
        assert_eq!(play.parse_flag, 1);
        assert_eq!(
            play.headers.get("Referer").map(String::as_str),
            Some(format!("{}://127.0.0.1/", "http").as_str())
        );
    }

    #[test]
    fn test_inspect_components_detects_installed_runtimes() {
        let base_dir = std::env::temp_dir().join(format!(
            "solis_inspect_rt_{}_{}",
            std::process::id(),
            crate::cms::TVBOX_USER_AGENT.len()
        ));
        let _ = std::fs::remove_dir_all(&base_dir);
        let rt_dir = base_dir.join("runtimes");

        std::fs::create_dir_all(rt_dir.join("jvm/jre/bin")).unwrap();
        std::fs::write(rt_dir.join("jvm/jre/bin/java.exe"), b"stub").unwrap();
        std::fs::write(rt_dir.join("jvm/spider-jvm-bridge.jar"), b"stub").unwrap();

        std::fs::create_dir_all(rt_dir.join("js")).unwrap();
        std::fs::write(rt_dir.join("js/node.exe"), b"stub").unwrap();
        std::fs::write(rt_dir.join("js/spider-js-bridge.mjs"), b"stub").unwrap();

        std::fs::create_dir_all(rt_dir.join("python")).unwrap();
        std::fs::write(rt_dir.join("python/python.exe"), b"stub").unwrap();
        std::fs::write(rt_dir.join("python/spider_py_bridge.py"), b"stub").unwrap();

        std::fs::create_dir_all(rt_dir.join("unidbg")).unwrap();
        std::fs::write(rt_dir.join("unidbg/unidbg-android-0.9.9.jar"), b"stub").unwrap();
        std::fs::write(rt_dir.join("unidbg/unidbg-dynarmic-0.9.9.jar"), b"stub").unwrap();

        let manager = SpiderRuntimeManager::new(base_dir.clone(), Client::new());
        let list = manager.inspect_components();
        assert_eq!(list.len(), 4);
        for item in &list {
            assert!(
                item.installed,
                "component {} should be installed, detail={:?}",
                item.kind, item.detail
            );
        }

        let _ = std::fs::remove_dir_all(&base_dir);
    }

    fn build_test_zip(entry_names: &[&str]) -> Vec<u8> {
        let mut out = Vec::new();
        let mut cd = Vec::new();
        for name in entry_names {
            let local_offset = out.len() as u32;
            let name_bytes = name.as_bytes();
            let name_len = name_bytes.len() as u16;
            // Local file header (empty stored file)
            out.extend_from_slice(b"PK\x03\x04");
            out.extend_from_slice(&20u16.to_le_bytes());
            out.extend_from_slice(&0u16.to_le_bytes());
            out.extend_from_slice(&0u16.to_le_bytes());
            out.extend_from_slice(&0u16.to_le_bytes());
            out.extend_from_slice(&0u16.to_le_bytes());
            out.extend_from_slice(&0u32.to_le_bytes());
            out.extend_from_slice(&0u32.to_le_bytes());
            out.extend_from_slice(&0u32.to_le_bytes());
            out.extend_from_slice(&name_len.to_le_bytes());
            out.extend_from_slice(&0u16.to_le_bytes());
            out.extend_from_slice(name_bytes);

            // Central directory header
            cd.extend_from_slice(b"PK\x01\x02");
            cd.extend_from_slice(&20u16.to_le_bytes());
            cd.extend_from_slice(&20u16.to_le_bytes());
            cd.extend_from_slice(&0u16.to_le_bytes());
            cd.extend_from_slice(&0u16.to_le_bytes());
            cd.extend_from_slice(&0u16.to_le_bytes());
            cd.extend_from_slice(&0u16.to_le_bytes());
            cd.extend_from_slice(&0u32.to_le_bytes());
            cd.extend_from_slice(&0u32.to_le_bytes());
            cd.extend_from_slice(&0u32.to_le_bytes());
            cd.extend_from_slice(&name_len.to_le_bytes());
            cd.extend_from_slice(&0u16.to_le_bytes());
            cd.extend_from_slice(&0u16.to_le_bytes());
            cd.extend_from_slice(&0u16.to_le_bytes());
            cd.extend_from_slice(&0u16.to_le_bytes());
            cd.extend_from_slice(&0u32.to_le_bytes());
            cd.extend_from_slice(&local_offset.to_le_bytes());
            cd.extend_from_slice(name_bytes);
        }
        let cd_offset = out.len() as u32;
        let cd_size = cd.len() as u32;
        let count = entry_names.len() as u16;
        out.extend_from_slice(&cd);
        // End of central directory record
        out.extend_from_slice(b"PK\x05\x06");
        out.extend_from_slice(&0u16.to_le_bytes());
        out.extend_from_slice(&0u16.to_le_bytes());
        out.extend_from_slice(&count.to_le_bytes());
        out.extend_from_slice(&count.to_le_bytes());
        out.extend_from_slice(&cd_size.to_le_bytes());
        out.extend_from_slice(&cd_offset.to_le_bytes());
        out.extend_from_slice(&0u16.to_le_bytes());
        out
    }

    #[tokio::test]
    async fn test_spider_invoke_surfaces_http_500_error_body() {
        let app = Router::new().route(
            "/spider/invoke",
            post(|| async {
                (
                    axum::http::StatusCode::INTERNAL_SERVER_ERROR,
                    Json(json!({ "error": "boom detail" })),
                )
            }),
        );
        let listener = TcpListener::bind("127.0.0.1:0").await.unwrap();
        let addr = listener.local_addr().unwrap();
        tokio::spawn(async move {
            axum::serve(listener, app).await.unwrap();
        });

        let temp_dir = std::env::temp_dir().join(format!("solis_spider_err500_{}", std::process::id()));
        let manager = SpiderRuntimeManager::new(temp_dir, Client::new());
        manager.register_bridge("jvm", format!("{}://{addr}", "http"));

        let err = manager
            .fetch_home(&sample_source(), 1)
            .await
            .unwrap_err()
            .to_string();
        assert!(err.contains("boom detail"), "unexpected err: {err}");
    }

    #[tokio::test]
    async fn test_detect_android_native_guard_jar() {
        let base_dir = std::env::temp_dir().join(format!("solis_spider_guard_{}", std::process::id()));
        let _ = std::fs::remove_dir_all(&base_dir);
        std::fs::create_dir_all(&base_dir).unwrap();
        let zip_path = base_dir.join("guarded.jar");
        let zip_bytes = build_test_zip(&["classes.dex", "assets/wexguard_v8.so", "assets/wex.guard"]);
        std::fs::write(&zip_path, zip_bytes).unwrap();

        let detected = detect_android_native_guard_jar(&zip_path).expect("should detect .so guard");
        assert!(detected.iter().any(|n| n == "assets/wexguard_v8.so"));

        let app = Router::new().route(
            "/spider/invoke",
            post(|| async {
                (
                    axum::http::StatusCode::INTERNAL_SERVER_ERROR,
                    Json(json!({ "error": "InvocationTargetException" })),
                )
            }),
        );
        let listener = TcpListener::bind("127.0.0.1:0").await.unwrap();
        let addr = listener.local_addr().unwrap();
        tokio::spawn(async move {
            axum::serve(listener, app).await.unwrap();
        });

        let manager = SpiderRuntimeManager::new(base_dir.clone(), Client::new());
        manager.register_bridge("jvm", format!("{}://{addr}", "http"));
        let mut src = sample_source();
        src.jar_url = Some(zip_path.to_string_lossy().to_string());

        let err = manager.fetch_home(&src, 1).await.unwrap_err().to_string();
        assert!(err.contains("Android 原生 ARM 加密壳"), "unexpected err: {err}");
        assert!(err.contains("assets/wexguard_v8.so"), "unexpected err: {err}");
        assert!(err.contains("加固壳支持"), "unexpected err: {err}");
        assert!(err.contains("InvocationTargetException"), "unexpected err: {err}");

        let _ = std::fs::remove_dir_all(&base_dir);
    }

    #[test]
    fn test_inspect_components_includes_unidbg() {
        let base_dir = std::env::temp_dir().join(format!("solis_spider_unidbg_comp_{}", std::process::id()));
        let _ = std::fs::remove_dir_all(&base_dir);
        let unidbg_dir = base_dir.join("runtimes").join("unidbg");
        std::fs::create_dir_all(&unidbg_dir).unwrap();

        let manager = SpiderRuntimeManager::new(base_dir.clone(), Client::new());
        let comps1 = manager.inspect_components();
        assert_eq!(comps1.len(), 4);
        let u1 = comps1.iter().find(|c| c.kind == "unidbg").expect("missing unidbg component");
        assert!(!u1.installed);

        std::fs::write(unidbg_dir.join("unidbg-android-0.9.9.jar"), b"jar1").unwrap();
        std::fs::write(unidbg_dir.join("unidbg-dynarmic-0.9.9.jar"), b"jar2").unwrap();
        manager.register_bridge("jvm", "http://127.0.0.1:12345".to_string());

        let comps2 = manager.inspect_components();
        let u2 = comps2.iter().find(|c| c.kind == "unidbg").expect("missing unidbg component");
        assert!(u2.installed);
        assert!(u2.running);

        let _ = std::fs::remove_dir_all(&base_dir);
    }

    #[test]
    fn test_parse_spider_fallback_routes() {
        let routes = parse_spider_fallback_routes("网盘$$$直连", "quark://abc#uc://def$$$raw_token_1");
        assert_eq!(routes.len(), 2);
        assert_eq!(routes[0].name, "网盘");
        assert_eq!(routes[0].episodes[0].url, "quark://abc");
        assert_eq!(routes[0].episodes[1].url, "uc://def");
        assert_eq!(routes[1].name, "直连");
        assert_eq!(routes[1].episodes[0].url, "raw_token_1");
    }

    #[test]
    fn test_catpaw_top_level_list_and_play_url_with_sibling_data() {
        let detail_body = json!({
            "list": [{
                "vod_id": "v1",
                "vod_name": "Sample",
                "vod_play_from": "Line1",
                "vod_play_url": "EP1$https://example.com/1.m3u8"
            }],
            "data": { "extra_meta": true }
        });
        let obj = extract_detail_object(&detail_body).expect("should extract list[0]");
        assert_eq!(obj.get("vod_id").and_then(Value::as_str), Some("v1"));

        let play_body = json!({
            "parse": 0,
            "url": ["1080P", "https://example.com/video.m4s"],
            "data": { "dash": {} },
            "header": { "Referer": "https://www.bilibili.com" }
        });
        let u = extract_play_url(&play_body).expect("should extract top-level array url");
        assert_eq!(u, "https://example.com/video.m4s");

        let home_body = json!({
            "class": [{ "type_id": "1", "type_name": "电影" }],
            "list": [
                { "vod_id": "folder_1", "vod_name": "合集目录", "vod_tag": "folder" },
                { "vod_name": "子目录", "cate": { "id": "sub_2" } }
            ],
            "data": { "list": [], "class": [] }
        });
        let src = sample_source();
        assert_eq!(extract_vod_categories(&home_body).len(), 1);
        let items = extract_vod_items(&home_body, &src, 50);
        assert_eq!(items.len(), 2);
        assert_eq!(items[0].vod_tag, "folder");
        assert_eq!(items[1].vod_id, "sub_2");
        assert_eq!(items[1].vod_tag, "folder");
    }
}
