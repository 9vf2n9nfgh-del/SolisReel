use std::collections::HashMap;
use std::ffi::{CStr, CString};
use std::os::raw::c_char;
use std::panic::{catch_unwind, AssertUnwindSafe};
use std::sync::{Arc, OnceLock};

use anyhow::{anyhow, Result};
use serde_json::{json, Value};
use solis_core::models::{AppSettings, FavoriteRecord, HistoryRecord};
use solis_core::{cms, SolisCore, SpiderRuntimeManager};
use tokio::runtime::Runtime;

static RUNTIME: OnceLock<Runtime> = OnceLock::new();
static CORE: OnceLock<Arc<SolisCore>> = OnceLock::new();

fn runtime() -> Result<&'static Runtime> {
    if let Some(rt) = RUNTIME.get() {
        return Ok(rt);
    }
    let rt = tokio::runtime::Builder::new_multi_thread()
        .enable_all()
        .worker_threads(4)
        .thread_name("solis-ios-rt")
        .build()?;
    let _ = RUNTIME.set(rt);
    RUNTIME
        .get()
        .ok_or_else(|| anyhow!("failed to initialize tokio runtime"))
}

fn ok_json(data: Value) -> String {
    json!({
        "ok": true,
        "data": data,
    })
    .to_string()
}

fn err_json(msg: impl ToString) -> String {
    json!({
        "ok": false,
        "error": msg.to_string(),
    })
    .to_string()
}

fn panic_message(payload: Box<dyn std::any::Any + Send>) -> String {
    if let Some(s) = payload.downcast_ref::<&str>() {
        format!("rust panic: {s}")
    } else if let Some(s) = payload.downcast_ref::<String>() {
        format!("rust panic: {s}")
    } else {
        "rust panic: unknown payload".to_string()
    }
}

fn to_c_string(s: String) -> *mut c_char {
    let sanitized = s.replace('\0', " ");
    match CString::new(sanitized) {
        Ok(cs) => cs.into_raw(),
        Err(_) => CString::new("{\"ok\":false,\"error\":\"cstring error\"}")
            .unwrap()
            .into_raw(),
    }
}

unsafe fn from_c_str(ptr: *const c_char) -> Result<String> {
    if ptr.is_null() {
        return Ok(String::new());
    }
    Ok(CStr::from_ptr(ptr).to_string_lossy().into_owned())
}

fn req_str<'a>(payload: &'a Value, key: &str) -> Result<&'a str> {
    payload
        .get(key)
        .and_then(Value::as_str)
        .ok_or_else(|| anyhow!("missing string field '{key}'"))
}

fn opt_str<'a>(payload: &'a Value, key: &str) -> Option<&'a str> {
    payload.get(key).and_then(Value::as_str)
}

#[no_mangle]
pub unsafe extern "C" fn solis_ios_free_string(ptr: *mut c_char) {
    if !ptr.is_null() {
        let _ = CString::from_raw(ptr);
    }
}

#[no_mangle]
pub unsafe extern "C" fn solis_ios_init(store_path: *const c_char) -> *mut c_char {
    let out = catch_unwind(AssertUnwindSafe(|| {
        let path_str = match from_c_str(store_path) {
            Ok(p) => p,
            Err(e) => return err_json(e),
        };
        let rt = match runtime() {
            Ok(rt) => rt,
            Err(e) => return err_json(e),
        };
        if let Some(existing) = CORE.get() {
            return ok_json(json!({
                "initialized": true,
                "relay_port": existing.relay.port(),
            }));
        }
        match rt.block_on(SolisCore::init(std::path::PathBuf::from(path_str))) {
            Ok(instance) => {
                let port = instance.relay.port();
                let arc = Arc::new(instance);
                let _ = CORE.set(arc.clone());
                let saved = rt.block_on(arc.store.get_settings());
                let mut cookies = saved.drive_cookies.clone();
                if !saved.quark_cookie.trim().is_empty()
                    && cookies
                        .get("quark")
                        .map(|v| v.trim().is_empty())
                        .unwrap_or(true)
                {
                    cookies.insert("quark".to_string(), saved.quark_cookie.clone());
                }
                arc.spider.set_drive_cookies(cookies);
                ok_json(json!({
                    "initialized": true,
                    "relay_port": port,
                }))
            }
            Err(e) => err_json(e),
        }
    }));

    match out {
        Ok(s) => to_c_string(s),
        Err(payload) => to_c_string(err_json(panic_message(payload))),
    }
}

#[no_mangle]
pub unsafe extern "C" fn solis_ios_call(
    method: *const c_char,
    payload_json: *const c_char,
) -> *mut c_char {
    let out = catch_unwind(AssertUnwindSafe(|| {
        let method_str = match from_c_str(method) {
            Ok(m) => m,
            Err(e) => return err_json(e),
        };
        let payload_str = match from_c_str(payload_json) {
            Ok(p) => p,
            Err(e) => return err_json(e),
        };
        let payload: Value = if payload_str.trim().is_empty() {
            json!({})
        } else {
            match serde_json::from_str(&payload_str) {
                Ok(v) => v,
                Err(e) => return err_json(format!("invalid payload_json: {e}")),
            }
        };
        let rt = match runtime() {
            Ok(rt) => rt,
            Err(e) => return err_json(e),
        };
        let core = match CORE.get() {
            Some(c) => c.clone(),
            None => return err_json("SolisCore not initialized; call solis_ios_init first"),
        };
        match rt.block_on(dispatch(&core, &method_str, payload)) {
            Ok(data) => ok_json(data),
            Err(e) => err_json(e),
        }
    }));

    match out {
        Ok(s) => to_c_string(s),
        Err(payload) => to_c_string(err_json(panic_message(payload))),
    }
}

async fn dispatch(core: &Arc<SolisCore>, method: &str, payload: Value) -> Result<Value> {
    match method {
        "import_subscription" => {
            let input = opt_str(&payload, "input")
                .or_else(|| opt_str(&payload, "url"))
                .ok_or_else(|| anyhow!("missing string field 'input'/'url'"))?
                .trim()
                .to_string();
            let custom_name = opt_str(&payload, "custom_name")
                .or_else(|| opt_str(&payload, "name"))
                .map(str::to_string);
            let normalized_input = if let Some(rest) = input
                .get(..8)
                .filter(|p| p.eq_ignore_ascii_case("https://"))
                .and_then(|_| input.get(8..))
            {
                format!("https://{rest}")
            } else if let Some(rest) = input
                .get(..7)
                .filter(|p| p.eq_ignore_ascii_case("http://"))
                .and_then(|_| input.get(7..))
            {
                format!("http://{rest}")
            } else {
                input
            };

            let bundle = cms::import_subscription_bundle(
                &core.client,
                &normalized_input,
                custom_name.as_deref(),
            )
            .await
            .map_err(|e| {
                core.logs.push(
                    "error",
                    "ios.ffi",
                    format!("import_subscription failed: input={normalized_input} err={e:#}"),
                );
                e
            })?;

            let source_count = bundle.sources.len();
            let live_count = bundle.lives.len();
            let parse_count = bundle.parses.len();
            let spider_jar_count = bundle.spider_jar_count;
            let spider_js_count = bundle.spider_js_count;
            let spider_py_count = bundle.spider_py_count;
            let skipped_android_dex = bundle.skipped_android_dex;

            let sources = core.store.upsert_sources(bundle.sources).await?;
            let lives = core.store.upsert_lives(bundle.lives).await?;
            let parses = core.store.upsert_parses(bundle.parses).await?;
            core.logs.push(
                "info",
                "ios.ffi",
                format!(
                    "import_subscription ok: sources={} lives={} parses={} jar={} js={} py={}",
                    source_count,
                    live_count,
                    parse_count,
                    spider_jar_count,
                    spider_js_count,
                    spider_py_count
                ),
            );
            Ok(json!({
                "source_count": source_count,
                "live_count": live_count,
                "parse_count": parse_count,
                "spider_jar_count": spider_jar_count,
                "spider_js_count": spider_js_count,
                "spider_py_count": spider_py_count,
                "skipped_android_dex": skipped_android_dex,
                "sources": sources,
                "lives": lives,
                "parses": parses,
            }))
        }

        "list_sources" => {
            let sources = core.store.list_sources().await;
            Ok(serde_json::to_value(sources)?)
        }

        "reorder_source_groups" => {
            let groups: Vec<String> = payload
                .get("groups")
                .and_then(Value::as_array)
                .map(|items| {
                    items
                        .iter()
                        .filter_map(Value::as_str)
                        .map(ToString::to_string)
                        .collect()
                })
                .unwrap_or_default();
            let sources = core.store.reorder_source_groups(groups).await?;
            Ok(serde_json::to_value(sources)?)
        }

        "toggle_source" => {
            let id = req_str(&payload, "id")?;
            let enabled = payload
                .get("enabled")
                .and_then(Value::as_bool)
                .ok_or_else(|| anyhow!("missing bool field 'enabled'"))?;
            let sources = core.store.toggle_source(id, enabled).await?;
            Ok(serde_json::to_value(sources)?)
        }

        "set_source_enabled" => {
            let id = opt_str(&payload, "id")
                .or_else(|| opt_str(&payload, "source_id"))
                .or_else(|| opt_str(&payload, "key"))
                .ok_or_else(|| anyhow!("missing string field 'id'"))?;
            let enabled = payload
                .get("enabled")
                .and_then(Value::as_bool)
                .ok_or_else(|| anyhow!("missing bool field 'enabled'"))?;
            let sources = core.store.set_source_enabled(id, enabled).await?;
            Ok(serde_json::to_value(sources)?)
        }

        "remove_source" => {
            let id = opt_str(&payload, "id")
                .or_else(|| opt_str(&payload, "source_id"))
                .or_else(|| opt_str(&payload, "key"))
                .ok_or_else(|| anyhow!("missing string field 'id'"))?;
            let sources = core.store.remove_source(id).await?;
            Ok(serde_json::to_value(sources)?)
        }

        "rename_source_group" => {
            let old_group = opt_str(&payload, "old_group")
                .or_else(|| opt_str(&payload, "old_name"))
                .ok_or_else(|| anyhow!("missing string field 'old_group'"))?;
            let new_group = opt_str(&payload, "new_group")
                .or_else(|| opt_str(&payload, "new_name"))
                .ok_or_else(|| anyhow!("missing string field 'new_group'"))?;
            let res = core.store.rename_source_group(old_group, new_group).await?;
            Ok(serde_json::to_value(res)?)
        }

        "remove_source_group" => {
            let group_name = opt_str(&payload, "group_name")
                .or_else(|| opt_str(&payload, "group"))
                .or_else(|| opt_str(&payload, "name"))
                .ok_or_else(|| anyhow!("missing string field 'group_name'"))?;
            let res = core.store.remove_source_group(group_name).await?;
            Ok(serde_json::to_value(res)?)
        }

        "cms_home" => {
            let source_id = opt_str(&payload, "source_id")
                .or_else(|| opt_str(&payload, "sourceKey"))
                .or_else(|| opt_str(&payload, "source_key"));
            let page = payload
                .get("page")
                .and_then(Value::as_u64)
                .map(|p| p as u32)
                .unwrap_or(1);
            let sources = cms::sort_sources_by_health(&core.store.list_sources().await);
            let src = if let Some(sid) = source_id {
                sources
                    .into_iter()
                    .find(|s| s.id == sid)
                    .ok_or_else(|| anyhow!("source not found: {sid}"))?
            } else {
                sources
                    .into_iter()
                    .find(|s| s.enabled && s.is_direct_http())
                    .ok_or_else(|| anyhow!("no enabled direct HTTP/CMS source available"))?
            };
            let home = if src.is_spider() {
                core.spider.fetch_home(&src, page).await?
            } else {
                cms::fetch_home(&core.client, &src, page).await?
            };
            Ok(serde_json::to_value(home)?)
        }

        "cms_home_bundle" => {
            let source_id = opt_str(&payload, "source_id")
                .or_else(|| opt_str(&payload, "sourceKey"))
                .or_else(|| opt_str(&payload, "source_key"));
            let page = payload
                .get("page")
                .and_then(Value::as_u64)
                .map(|p| p as u32)
                .unwrap_or(1);
            let sources = cms::sort_sources_by_health(&core.store.list_sources().await);
            let src = if let Some(sid) = source_id {
                sources
                    .into_iter()
                    .find(|s| s.id == sid)
                    .ok_or_else(|| anyhow!("source not found: {sid}"))?
            } else {
                match sources
                    .into_iter()
                    .find(|s| s.enabled && (s.is_direct_http() || s.is_spider()))
                {
                    Some(s) => s,
                    None => return Ok(serde_json::to_value(solis_core::HomeBundle::default())?),
                }
            };
            let bundle = if src.is_spider() {
                core.spider.fetch_home_bundle(&src, page).await?
            } else {
                cms::fetch_home_bundle(&core.client, &src, page).await?
            };
            Ok(serde_json::to_value(bundle)?)
        }

        "cms_category" => {
            let source_id = opt_str(&payload, "source_id")
                .or_else(|| opt_str(&payload, "sourceKey"))
                .or_else(|| opt_str(&payload, "source_key"))
                .ok_or_else(|| anyhow!("missing string field 'source_id'"))?;
            let type_id = opt_str(&payload, "type_id")
                .or_else(|| opt_str(&payload, "tid"))
                .ok_or_else(|| anyhow!("missing string field 'type_id'"))?
                .to_string();
            let page = payload
                .get("page")
                .and_then(Value::as_u64)
                .map(|p| p as u32)
                .unwrap_or(1);
            let sources = core.store.list_sources().await;
            let src = sources
                .into_iter()
                .find(|s| s.id == source_id)
                .ok_or_else(|| anyhow!("source not found: {source_id}"))?;
            let cat = if src.is_spider() {
                core.spider.fetch_category(&src, &type_id, page).await?
            } else {
                cms::fetch_category(&core.client, &src, &type_id, page).await?
            };
            Ok(serde_json::to_value(cat)?)
        }

        "cms_detail" => {
            let source_id = opt_str(&payload, "source_id")
                .or_else(|| opt_str(&payload, "sourceKey"))
                .or_else(|| opt_str(&payload, "source_key"))
                .ok_or_else(|| anyhow!("missing string field 'source_id'"))?;
            let vod_id = opt_str(&payload, "vod_id")
                .or_else(|| opt_str(&payload, "vodId"))
                .or_else(|| opt_str(&payload, "id"))
                .ok_or_else(|| anyhow!("missing string field 'vod_id'"))?;
            let sources = core.store.list_sources().await;
            let src = sources
                .into_iter()
                .find(|s| s.id == source_id)
                .ok_or_else(|| anyhow!("source not found: {source_id}"))?;
            let detail = if src.is_spider() {
                core.spider.fetch_detail(&src, vod_id).await?
            } else {
                cms::fetch_detail(&core.client, &src, vod_id).await?
            };
            Ok(serde_json::to_value(detail)?)
        }

        "cms_search" => {
            let keyword = req_str(&payload, "keyword")?;
            let group_name = opt_str(&payload, "group_name")
                .or_else(|| opt_str(&payload, "groupName"))
                .map(str::trim)
                .filter(|g| !g.is_empty());
            let timeout_secs = payload
                .get("timeout_secs")
                .and_then(Value::as_u64)
                .unwrap_or(8)
                .clamp(2, 15);
            let all_sources = core.store.list_sources().await;
            let sources: Vec<_> = match group_name {
                Some(grp) => all_sources
                    .into_iter()
                    .filter(|s| s.group_name.as_deref() == Some(grp))
                    .collect(),
                None => all_sources,
            };

            let mut res = cms::search_concurrent(&core.client, &sources, keyword, timeout_secs).await;

            // Relevance filter & sort
            fn normalize_text(s: &str) -> String {
                s.chars()
                    .filter(|c| c.is_alphanumeric())
                    .flat_map(|c| c.to_lowercase())
                    .collect()
            }
            fn relevance(vod_name: &str, kw_raw: &str) -> u32 {
                let kw = normalize_text(kw_raw);
                if kw.is_empty() {
                    return 100;
                }
                let name = normalize_text(vod_name);
                if name.is_empty() {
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
            let mut scored: Vec<(u32, _)> = res
                .items
                .into_iter()
                .map(|it| (relevance(&it.vod_name, keyword), it))
                .filter(|(s, _)| *s > 0)
                .collect();
            scored.sort_by(|a, b| b.0.cmp(&a.0).then_with(|| a.1.latency_ms.cmp(&b.1.latency_ms)));
            res.items = scored.into_iter().map(|(_, it)| it).collect();

            let metrics: Vec<(String, u64, bool)> = res
                .sources
                .iter()
                .map(|s| (s.source_id.clone(), s.latency_ms, s.ok))
                .collect();
            let _ = core.store.record_source_results(&metrics).await;
            Ok(serde_json::to_value(res)?)
        }

        "resolve_play" => {
            let source_id = opt_str(&payload, "source_id")
                .or_else(|| opt_str(&payload, "sourceKey"))
                .or_else(|| opt_str(&payload, "source_key"));
            let route_name = opt_str(&payload, "route_name")
                .or_else(|| opt_str(&payload, "flag"))
                .unwrap_or("");
            let url = req_str(&payload, "url")?;
            let sources = core.store.list_sources().await;
            let src = source_id.and_then(|sid| sources.iter().find(|s| s.id == sid));

            let mut resolved_url = url.to_string();
            let mut headers: HashMap<String, String> = HashMap::new();
            let mut needs_sniff = false;
            let mut err_msg: Option<String> = None;

            if let Some(src) = src {
                if src.source_type == "tvbox_t4" {
                    match cms::resolve_t4_play(&core.client, src, route_name, url).await {
                        Ok(resolved) => {
                            resolved_url = resolved.url;
                            headers = resolved.headers;
                        }
                        Err(e) => err_msg = Some(e.to_string()),
                    }
                } else if src.is_spider() {
                    match core.spider.resolve_play(src, route_name, url).await {
                        Ok(resolved) => {
                            resolved_url = resolved.url;
                            headers = resolved.headers;
                            needs_sniff = resolved.needs_sniff;
                        }
                        Err(e) => err_msg = Some(e.to_string()),
                    }
                }
            }

            if needs_sniff
                || resolved_url.contains("v.qq.com")
                || resolved_url.contains("iqiyi.com")
                || resolved_url.contains("youku.com")
                || resolved_url.contains("mgtv.com")
                || resolved_url.contains("bilibili.com")
            {
                let parses = core.store.list_parses().await;
                if !parses.is_empty() {
                    if let Some(resolved) =
                        cms::resolve_via_parses(&core.client, &parses, &resolved_url).await
                    {
                        resolved_url = resolved.url;
                        headers.extend(resolved.headers);
                        needs_sniff = false;
                    }
                }
            }

            Ok(json!({
                "url": resolved_url,
                "headers": headers,
                "needs_sniff": needs_sniff,
                "errMsg": err_msg.unwrap_or_default(),
            }))
        }

        "register_relay" => {
            let url = req_str(&payload, "url")?.to_string();
            let headers: HashMap<String, String> = payload
                .get("headers")
                .cloned()
                .map(serde_json::from_value)
                .transpose()?
                .unwrap_or_default();
            let relay_url = core.relay.register_stream(url, headers).await;
            Ok(json!({ "relay_url": relay_url }))
        }

        "list_lives" => {
            let lives = core.store.list_lives().await;
            Ok(serde_json::to_value(lives)?)
        }

        "live_fetch_channels" => {
            let live_id = opt_str(&payload, "live_id")
                .or_else(|| opt_str(&payload, "id"))
                .or_else(|| opt_str(&payload, "key"));
            let url = opt_str(&payload, "url");
            let lives = core.store.list_lives().await;
            let live = live_id
                .and_then(|id| lives.iter().find(|l| l.id == id).cloned())
                .or_else(|| url.and_then(|u| lives.iter().find(|l| l.url == u).cloned()))
                .or_else(|| {
                    url.map(|u| solis_core::models::LiveSource {
                        id: live_id.unwrap_or_default().to_string(),
                        name: opt_str(&payload, "name").unwrap_or("临时直播源").to_string(),
                        url: u.to_string(),
                        ua: opt_str(&payload, "ua").map(str::to_string),
                        enabled: true,
                    })
                })
                .ok_or_else(|| anyhow!("live source not found"))?;
            let channels = cms::fetch_live_channels(&core.client, &live).await?;
            Ok(serde_json::to_value(channels)?)
        }

        "remove_live" => {
            let id = opt_str(&payload, "id")
                .or_else(|| opt_str(&payload, "live_id"))
                .ok_or_else(|| anyhow!("missing string field 'id'"))?;
            let lives = core.store.remove_live(id).await?;
            Ok(serde_json::to_value(lives)?)
        }

        "list_history" => {
            let history = core.store.list_history().await;
            Ok(serde_json::to_value(history)?)
        }

        "upsert_history" => {
            let record: HistoryRecord = serde_json::from_value(
                payload
                    .get("record")
                    .cloned()
                    .unwrap_or_else(|| payload.clone()),
            )?;
            let history = core.store.upsert_history(record).await?;
            Ok(serde_json::to_value(history)?)
        }

        "clear_history" => {
            core.store.clear_history().await?;
            Ok(json!({ "cleared": true }))
        }

        "list_favorites" => {
            let favorites = core.store.list_favorites().await;
            Ok(serde_json::to_value(favorites)?)
        }

        "toggle_favorite" => {
            let favorite: FavoriteRecord = serde_json::from_value(
                payload
                    .get("favorite")
                    .cloned()
                    .unwrap_or_else(|| payload.clone()),
            )?;
            let (favorited, favorites) = core.store.toggle_favorite(favorite).await?;
            Ok(json!({
                "favorited": favorited,
                "favorites": favorites,
            }))
        }

        "get_settings" => {
            let settings = core.store.get_settings().await;
            Ok(serde_json::to_value(settings)?)
        }

        "save_settings" => {
            let settings: AppSettings = serde_json::from_value(
                payload
                    .get("settings")
                    .cloned()
                    .unwrap_or_else(|| payload.clone()),
            )?;
            let saved = core.store.save_settings(settings).await?;
            let mut cookies = saved.drive_cookies.clone();
            if !saved.quark_cookie.trim().is_empty()
                && cookies
                    .get("quark")
                    .map(|v| v.trim().is_empty())
                    .unwrap_or(true)
            {
                cookies.insert("quark".to_string(), saved.quark_cookie.clone());
            }
            core.spider.set_drive_cookies(cookies);
            Ok(serde_json::to_value(saved)?)
        }

        "get_drive_cookies" => {
            let mut settings = core.store.get_settings().await;
            if settings
                .drive_cookies
                .get("quark")
                .map(|v| v.trim().is_empty())
                .unwrap_or(true)
                && !settings.quark_cookie.trim().is_empty()
            {
                settings
                    .drive_cookies
                    .insert("quark".to_string(), settings.quark_cookie.clone());
            }
            Ok(serde_json::to_value(settings.drive_cookies)?)
        }

        "save_drive_cookie" => {
            let provider = opt_str(&payload, "provider")
                .or_else(|| opt_str(&payload, "drive"))
                .ok_or_else(|| anyhow!("missing string field 'provider'"))?;
            let cookie = opt_str(&payload, "cookie")
                .or_else(|| opt_str(&payload, "token"))
                .ok_or_else(|| anyhow!("missing string field 'cookie'"))?;
            let mut settings = core.store.get_settings().await;
            settings
                .drive_cookies
                .insert(provider.to_string(), cookie.to_string());
            if provider == "quark" {
                settings.quark_cookie = cookie.to_string();
            }
            let updated = core.store.save_settings(settings).await?;
            core.spider.set_drive_cookies(updated.drive_cookies.clone());
            Ok(serde_json::to_value(updated.drive_cookies)?)
        }

        "export_backup" => {
            let json_str = core.store.export_backup_json().await?;
            Ok(json!({
                "filename": format!(
                    "solisreel-backup-{}.json",
                    chrono::Local::now().format("%Y%m%d-%H%M%S")
                ),
                "content": json_str,
            }))
        }

        "import_backup" => {
            let raw_input = opt_str(&payload, "raw_json")
                .or_else(|| opt_str(&payload, "data"))
                .or_else(|| opt_str(&payload, "content"))
                .or_else(|| opt_str(&payload, "json"))
                .ok_or_else(|| anyhow!("missing string field 'raw_json'"))?;
            let unwrapped = serde_json::from_str::<Value>(raw_input).ok().and_then(|v| {
                v.as_object()
                    .and_then(|obj| obj.get("content"))
                    .and_then(|c| c.as_str())
                    .map(|s| s.to_string())
            });
            let raw_json = unwrapped.as_deref().unwrap_or(raw_input);
            core.store.import_backup_json(raw_json).await?;
            Ok(json!({ "imported": true }))
        }

        "export_logs" => {
            let text = core.logs.dump_text();
            Ok(json!({ "content": text }))
        }

        "push_log" => {
            let level = opt_str(&payload, "level").unwrap_or("info");
            let scope = opt_str(&payload, "scope").unwrap_or("ios");
            let message = req_str(&payload, "message")?;
            core.logs.push(level, scope, message);
            Ok(json!({ "logged": true }))
        }

        "register_bridge" => {
            let kind = opt_str(&payload, "kind")
                .or_else(|| opt_str(&payload, "type"))
                .ok_or_else(|| anyhow!("missing string field 'kind'"))?
                .to_ascii_lowercase();
            let endpoint = opt_str(&payload, "bridge_url")
                .or_else(|| opt_str(&payload, "url"))
                .ok_or_else(|| anyhow!("missing string field 'bridge_url'"))?
                .to_string();
            core.spider.register_bridge(&kind, endpoint);
            Ok(serde_json::to_value(core.spider.inspect_components())?)
        }

        other => Err(anyhow!("unknown solis_ios method: {other}")),
    }
}
