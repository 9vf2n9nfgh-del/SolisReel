//! SolisReel iOS FFI bridge (UniFFI)
//!
//! Exposes `solis-core` to Swift via UniFFI.
//! Complex models are exchanged as JSON strings for simplicity and stability.
//!
//! ## Quick start (Swift)
//! ```swift
//! try initCore(storePath: documentsPath + "/solis_store.json")
//! let sourcesJson = try getSources()
//! ```

uniffi::include_scaffolding!("solis");

use once_cell::sync::OnceCell;
use solis_core::{
    models::{AppSettings, FavoriteRecord, HistoryRecord, SourceSite},
    SolisCore,
};
use std::sync::Arc;
use tokio::runtime::Runtime;

// ---------------------------------------------------------------------------
// Global state
// ---------------------------------------------------------------------------

static RUNTIME: OnceCell<Runtime> = OnceCell::new();
static CORE: OnceCell<Arc<SolisCore>> = OnceCell::new();

fn rt() -> &'static Runtime {
    RUNTIME.get_or_init(|| {
        tokio::runtime::Builder::new_multi_thread()
            .enable_all()
            .thread_name("solis-ios")
            .worker_threads(4)
            .build()
            .expect("failed to create tokio runtime")
    })
}

fn core() -> Result<&'static Arc<SolisCore>, SolisError> {
    CORE.get().ok_or(SolisError::NotInitialized)
}

// ---------------------------------------------------------------------------
// Error type (must match UDL)
// ---------------------------------------------------------------------------

#[derive(Debug, thiserror::Error)]
pub enum SolisError {
    #[error("Core not initialized. Call init_core first.")]
    NotInitialized,
    #[error("Invalid JSON: {0}")]
    InvalidJson(String),
    #[error("{0}")]
    Business(String),
}

impl From<anyhow::Error> for SolisError {
    fn from(e: anyhow::Error) -> Self {
        SolisError::Business(e.to_string())
    }
}

impl From<serde_json::Error> for SolisError {
    fn from(e: serde_json::Error) -> Self {
        SolisError::InvalidJson(e.to_string())
    }
}

// ---------------------------------------------------------------------------
// Helpers
// ---------------------------------------------------------------------------

fn to_json<T: serde::Serialize>(value: &T) -> Result<String, SolisError> {
    Ok(serde_json::to_string(value)?)
}

fn from_json<T: serde::de::DeserializeOwned>(s: &str) -> Result<T, SolisError> {
    Ok(serde_json::from_str(s)?)
}

// ---------------------------------------------------------------------------
// Lifecycle
// ---------------------------------------------------------------------------

pub fn init_core(store_path: String) -> Result<(), SolisError> {
    if CORE.get().is_some() {
        return Ok(()); // already initialized
    }

    let core = rt().block_on(async {
        SolisCore::init(&store_path).await.map_err(|e| SolisError::Business(e.to_string()))
    })?;

    CORE.set(Arc::new(core))
        .map_err(|_| SolisError::Business("CORE already set".into()))?;

    Ok(())
}

pub fn is_initialized() -> bool {
    CORE.get().is_some()
}

// ---------------------------------------------------------------------------
// Sources
// ---------------------------------------------------------------------------

pub fn get_sources() -> Result<String, SolisError> {
    let c = core()?;
    let list = rt().block_on(c.store.list_sources());
    to_json(&list)
}

pub fn add_or_update_sources(sources_json: String) -> Result<String, SolisError> {
    let c = core()?;
    let incoming: Vec<SourceSite> = from_json(&sources_json)?;
    let list = rt().block_on(c.store.upsert_sources(incoming))?;
    to_json(&list)
}

pub fn remove_source(source_id: String) -> Result<String, SolisError> {
    let c = core()?;
    let list = rt().block_on(c.store.remove_source(&source_id))?;
    to_json(&list)
}

pub fn toggle_source(source_id: String, enabled: bool) -> Result<String, SolisError> {
    let c = core()?;
    let list = rt().block_on(c.store.toggle_source(&source_id, enabled))?;
    to_json(&list)
}

/// Import a subscription URL or raw content (TVBox / MacCMS JSON).
/// Returns ImportSummary as JSON.
///
/// NOTE: Full spider (JAR/JS/Python) support is limited on iOS in the first phase.
/// Pure HTTP sources (maccms_v10 / maccms_xml / tvbox_t4) work best.
pub fn import_subscription(url_or_content: String) -> Result<String, SolisError> {
    let c = core()?;
    let result = rt().block_on(async {
        // Re-use the same parsing path as desktop/Android.
        // For remote URL we fetch first; for raw JSON we parse directly.
        let raw = if url_or_content.trim().starts_with("http://")
            || url_or_content.trim().starts_with("https://")
        {
            c.client
                .get(url_or_content.trim())
                .header("User-Agent", solis_core::cms::TVBOX_USER_AGENT)
                .send()
                .await?
                .error_for_status()?
                .text()
                .await?
        } else {
            url_or_content
        };

        let bundle = solis_core::cms::parse_subscription_bundle(&raw)?;
        let sources = c.store.upsert_sources(bundle.sources).await?;
        let lives = c.store.upsert_lives(bundle.lives).await?;
        let parses = c.store.upsert_parses(bundle.parses).await?;

        let summary = solis_core::models::ImportSummary {
            sources_added: sources.len(),
            lives_added: lives.len(),
            parses_added: parses.len(),
            skipped_android_dex: bundle.skipped_android_dex,
            spider_jar_count: bundle.spider_jar_count,
            spider_js_count: bundle.spider_js_count,
            spider_py_count: bundle.spider_py_count,
            sources,
            lives,
            message: "Import finished".into(),
        };
        Ok::<_, anyhow::Error>(summary)
    })?;

    to_json(&result)
}

// ---------------------------------------------------------------------------
// Home & Search
// ---------------------------------------------------------------------------

/// Fetch home feed for a single source.
/// Currently returns a structured stub for spider sources;
/// pure HTTP MacCMS sources will be wired next.
pub fn get_home_feed(source_id: String, page: u32) -> Result<String, SolisError> {
    let c = core()?;
    let result = rt().block_on(async {
        let sources = c.store.list_sources().await;
        let src = sources
            .into_iter()
            .find(|s| s.id == source_id)
            .ok_or_else(|| anyhow::anyhow!("Source not found: {}", source_id))?;

        if src.is_direct_http() {
            // TODO: call cms home/list helpers once public API is stabilized.
            // For now return empty but valid structure so Swift side can develop UI.
            let feed = solis_core::models::HomeFeed {
                classes: vec![],
                list: vec![],
                filters: serde_json::Value::Null,
            };
            Ok::<_, anyhow::Error>(feed)
        } else {
            // Spider sources need runtime (JAR/JS). Not fully available on iOS yet.
            Err(anyhow::anyhow!(
                "Spider source ({}) is not fully supported on iOS yet. Prefer MacCMS / T4 HTTP sources.",
                src.source_type
            ))
        }
    })?;

    // silence unused warning while we iterate
    let _ = page;
    to_json(&result)
}

/// Multi-source concurrent search.
/// First version focuses on direct HTTP sources.
pub fn search(keyword: String, timeout_secs: u64) -> Result<String, SolisError> {
    let c = core()?;
    let result = rt().block_on(async {
        let sources = c.store.list_sources().await;
        let enabled: Vec<_> = sources.into_iter().filter(|s| s.enabled && s.searchable).collect();

        if enabled.is_empty() {
            return Ok(solis_core::models::SearchResponse {
                items: vec![],
                sources: vec![],
            });
        }

        // Placeholder: full concurrent search lives in cms / spider modules.
        // Returning empty result with health info so the Swift layer can be developed.
        let health: Vec<_> = enabled
            .iter()
            .map(|s| solis_core::models::SourceHealth {
                source_id: s.id.clone(),
                source_name: s.name.clone(),
                ok: s.is_direct_http(),
                latency_ms: 0,
                count: 0,
                error: if s.is_direct_http() {
                    None
                } else {
                    Some("Spider runtime not yet available on iOS".into())
                },
            })
            .collect();

        let _ = (keyword, timeout_secs); // will be used when wiring real search

        Ok::<_, anyhow::Error>(solis_core::models::SearchResponse {
            items: vec![],
            sources: health,
        })
    })?;

    to_json(&result)
}

// ---------------------------------------------------------------------------
// Detail & Play
// ---------------------------------------------------------------------------

pub fn get_detail(source_id: String, vod_id: String) -> Result<String, SolisError> {
    let c = core()?;
    let result = rt().block_on(async {
        let sources = c.store.list_sources().await;
        let src = sources
            .into_iter()
            .find(|s| s.id == source_id)
            .ok_or_else(|| anyhow::anyhow!("Source not found: {}", source_id))?;

        if !src.is_direct_http() {
            return Err(anyhow::anyhow!(
                "Spider source detail is not fully supported on iOS yet"
            ));
        }

        // TODO: call real cms detail parser.
        // Return a minimal valid structure so UI can be built.
        let detail = solis_core::models::VodDetail {
            vod_id: vod_id.clone(),
            vod_name: format!("(placeholder) {}", vod_id),
            vod_pic: String::new(),
            vod_remarks: String::new(),
            vod_year: String::new(),
            vod_area: String::new(),
            vod_actor: String::new(),
            vod_director: String::new(),
            vod_content: String::new(),
            source_id: src.id,
            source_name: src.name,
            routes: vec![],
            dialog: None,
            toast: Some("Detail parser wiring in progress".into()),
        };
        Ok::<_, anyhow::Error>(detail)
    })?;

    to_json(&result)
}

pub fn resolve_play_url(
    source_id: String,
    vod_id: String,
    route_name: String,
    episode_url: String,
) -> Result<String, SolisError> {
    let _c = core()?;
    // For direct http links we can often return the url as-is.
    // Real resolve (parse endpoints, quark, etc.) will be added later.
    let resolved = solis_core::models::ResolvedStream {
        url: episode_url,
        headers: Default::default(),
    };
    let _ = (source_id, vod_id, route_name);
    to_json(&resolved)
}

// ---------------------------------------------------------------------------
// History
// ---------------------------------------------------------------------------

pub fn get_history() -> Result<String, SolisError> {
    let c = core()?;
    let list = rt().block_on(c.store.list_history());
    to_json(&list)
}

pub fn save_history(record_json: String) -> Result<String, SolisError> {
    let c = core()?;
    let record: HistoryRecord = from_json(&record_json)?;
    let saved = rt().block_on(c.store.upsert_history(record))?;
    to_json(&saved)
}

pub fn remove_history(key: String) -> Result<String, SolisError> {
    let c = core()?;
    let list = rt().block_on(c.store.remove_history(&key))?;
    to_json(&list)
}

pub fn clear_history() -> Result<(), SolisError> {
    let c = core()?;
    rt().block_on(c.store.clear_history())?;
    Ok(())
}

// ---------------------------------------------------------------------------
// Favorites
// ---------------------------------------------------------------------------

pub fn get_favorites() -> Result<String, SolisError> {
    let c = core()?;
    let list = rt().block_on(c.store.list_favorites());
    to_json(&list)
}

pub fn toggle_favorite(record_json: String) -> Result<String, SolisError> {
    let c = core()?;
    let fav: FavoriteRecord = from_json(&record_json)?;
    let (added, list) = rt().block_on(c.store.toggle_favorite(fav))?;
    // Return both flag and list for convenience
    let payload = serde_json::json!({
        "added": added,
        "list": list,
    });
    Ok(payload.to_string())
}

// ---------------------------------------------------------------------------
// Settings
// ---------------------------------------------------------------------------

pub fn get_settings() -> Result<String, SolisError> {
    let c = core()?;
    let settings = rt().block_on(c.store.get_settings());
    to_json(&settings)
}

pub fn update_settings(settings_json: String) -> Result<String, SolisError> {
    let c = core()?;
    let settings: AppSettings = from_json(&settings_json)?;
    let saved = rt().block_on(c.store.save_settings(settings))?;
    to_json(&saved)
}

// ---------------------------------------------------------------------------
// Backup
// ---------------------------------------------------------------------------

pub fn export_backup() -> Result<String, SolisError> {
    let c = core()?;
    let json = rt().block_on(c.store.export_backup_json())?;
    Ok(json)
}

pub fn import_backup(backup_json: String) -> Result<(), SolisError> {
    let c = core()?;
    // LocalStore currently exposes export; import path may need a dedicated method.
    // For now we attempt a pragmatic restore of the main collections.
    rt().block_on(async {
        #[derive(serde::Deserialize)]
        struct BackupShape {
            #[serde(default)]
            settings: Option<AppSettings>,
            #[serde(default)]
            sources: Vec<SourceSite>,
            #[serde(default)]
            history: Vec<HistoryRecord>,
            #[serde(default)]
            favorites: Vec<FavoriteRecord>,
        }

        let backup: BackupShape = serde_json::from_str(&backup_json)?;

        if let Some(settings) = backup.settings {
            c.store.save_settings(settings).await?;
        }
        if !backup.sources.is_empty() {
            c.store.upsert_sources(backup.sources).await?;
        }
        for h in backup.history {
            let _ = c.store.upsert_history(h).await;
        }
        for f in backup.favorites {
            let _ = c.store.toggle_favorite(f).await;
        }
        Ok::<_, anyhow::Error>(())
    })?;
    Ok(())
}

// ---------------------------------------------------------------------------
// Drive cookies
// ---------------------------------------------------------------------------

pub fn set_drive_cookie(drive: String, cookie: String) -> Result<(), SolisError> {
    let c = core()?;
    rt().block_on(async {
        let mut settings = c.store.get_settings().await;
        settings.drive_cookies.insert(drive.clone(), cookie.clone());
        if drive == "quark" {
            settings.quark_cookie = cookie.clone();
        }
        c.store.save_settings(settings).await?;
        c.spider.set_drive_cookies(
            c.store
                .get_settings()
                .await
                .drive_cookies
                .clone(),
        );
        Ok::<_, anyhow::Error>(())
    })?;
    Ok(())
}

// ---------------------------------------------------------------------------
// Logs
// ---------------------------------------------------------------------------

pub fn get_recent_logs(limit: u32) -> String {
    match CORE.get() {
        Some(c) => {
            // AppLogBuffer API may vary; return a simple JSON array placeholder.
            // Real implementation should call c.logs methods once confirmed.
            let _ = (c, limit);
            "[]".to_string()
        }
        None => "[]".to_string(),
    }
}
