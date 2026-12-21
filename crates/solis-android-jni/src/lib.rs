use std::collections::HashMap;
use std::panic::{catch_unwind, AssertUnwindSafe};
use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::{Arc, OnceLock};

use anyhow::{anyhow, Result};
use jni::objects::{JClass, JString};
use jni::sys::{jboolean, jint, jstring, JNI_FALSE, JNI_TRUE};
use jni::JNIEnv;
use serde_json::{json, Value};
use solis_core::models::{
    AppSettings, FavoriteRecord, HistoryRecord,
};
use solis_core::{cms, SolisCore, SpiderRuntimeManager};
use tokio::runtime::Runtime;

static RUNTIME: OnceLock<Runtime> = OnceLock::new();
static CORE: OnceLock<Arc<SolisCore>> = OnceLock::new();
static NODE_BRIDGE_STARTED: AtomicBool = AtomicBool::new(false);
static STORE_PARENT: OnceLock<std::path::PathBuf> = OnceLock::new();

fn persist_local_source_file(
    store_parent: &std::path::Path,
    raw_path: &str,
    base_dir: Option<&std::path::Path>,
) -> Option<String> {
    use std::collections::hash_map::DefaultHasher;
    use std::hash::{Hash, Hasher};

    let trimmed = raw_path.trim();
    if trimmed.is_empty()
        || trimmed.contains('\n')
        || trimmed.contains('\r')
        || trimmed.starts_with('{')
        || trimmed.starts_with('[')
    {
        return None;
    }
    let lower = trimmed.to_ascii_lowercase();
    if lower.starts_with("http://") || lower.starts_with("https://") {
        return None;
    }
    let without_scheme = if lower.starts_with("file://") {
        trimmed.get(7..).unwrap_or(trimmed)
    } else {
        trimmed
    };
    let clean = without_scheme
        .split(['?', '#'])
        .next()
        .unwrap_or(without_scheme)
        .trim();
    if clean.is_empty() {
        return None;
    }
    let raw = std::path::Path::new(clean);
    let candidate = if raw.is_relative() {
        base_dir?.join(raw)
    } else {
        raw.to_path_buf()
    };
    if !candidate.exists() || !candidate.is_file() {
        return None;
    }
    let ext = candidate
        .extension()
        .and_then(|e| e.to_str())
        .map(|e| e.to_ascii_lowercase())?;
    if !matches!(
        ext.as_str(),
        "py" | "js" | "cjs" | "mjs" | "jar" | "m3u" | "m3u8" | "txt" | "json" | "hiker"
    ) {
        return None;
    }
    let canon = std::fs::canonicalize(&candidate).unwrap_or_else(|_| candidate.clone());
    let local_dir = store_parent.join("local_sources");
    let local_dir_canon = std::fs::canonicalize(&local_dir).unwrap_or_else(|_| local_dir.clone());
    if canon.starts_with(&local_dir_canon) {
        return None;
    }
    std::fs::create_dir_all(&local_dir).ok()?;
    let stem = candidate
        .file_stem()
        .and_then(|s| s.to_str())
        .filter(|s| !s.is_empty())
        .unwrap_or("source");
    let mut hasher = DefaultHasher::new();
    canon.to_string_lossy().hash(&mut hasher);
    let hash8 = format!("{:08x}", (hasher.finish() & 0xffff_ffff) as u32);
    let dest = local_dir.join(format!("{stem}_{hash8}.{ext}"));
    std::fs::copy(&canon, &dest).ok()?;
    Some(dest.to_string_lossy().to_string())
}

fn persist_bundle_sources(
    store_parent: &std::path::Path,
    sources: &mut [solis_core::models::SourceSite],
) -> bool {
    let mut changed = false;
    for src in sources.iter_mut() {
        let base_dir = src.base_url.as_deref().and_then(|b| {
            let bt = b.trim();
            let bl = bt.to_ascii_lowercase();
            if bt.is_empty() || bl.starts_with("http://") || bl.starts_with("https://") {
                return None;
            }
            let stripped = if bl.starts_with("file://") {
                bt.get(7..).unwrap_or(bt)
            } else {
                bt
            };
            let p = std::path::Path::new(stripped);
            if p.is_dir() {
                Some(p.to_path_buf())
            } else {
                p.parent().map(std::path::Path::to_path_buf)
            }
        });
        if let Some(new_api) = persist_local_source_file(store_parent, &src.api, base_dir.as_deref()) {
            src.api = new_api;
            changed = true;
        }
        if let Some(jar) = src.jar_url.as_deref() {
            if let Some(new_jar) = persist_local_source_file(store_parent, jar, base_dir.as_deref()) {
                src.jar_url = Some(new_jar);
                changed = true;
            }
        }
        if let Some(ext) = src.ext.as_deref() {
            if let Some(new_ext) = persist_local_source_file(store_parent, ext, base_dir.as_deref()) {
                src.ext = Some(new_ext);
                changed = true;
            }
        }
    }
    changed
}

fn runtime() -> Result<&'static Runtime> {
    if let Some(rt) = RUNTIME.get() {
        return Ok(rt);
    }
    let rt = tokio::runtime::Builder::new_multi_thread()
        .enable_all()
        .build()
        .map_err(|e| anyhow!("failed to build tokio runtime: {e}"))?;
    let _ = RUNTIME.set(rt);
    RUNTIME
        .get()
        .ok_or_else(|| anyhow!("failed to initialize tokio runtime"))
}

fn core() -> Result<Arc<SolisCore>> {
    CORE.get()
        .cloned()
        .ok_or_else(|| anyhow!("SolisCore is not initialized; call nativeInit first"))
}

fn ok_json(data: Value) -> String {
    json!({ "ok": true, "data": data }).to_string()
}

fn err_json(msg: impl ToString) -> String {
    json!({ "ok": false, "error": msg.to_string() }).to_string()
}

fn panic_message(payload: Box<dyn std::any::Any + Send>) -> String {
    if let Some(msg) = payload.downcast_ref::<&str>() {
        format!("native panic: {msg}")
        } else if let Some(msg) = payload.downcast_ref::<String>() {
        format!("native panic: {msg}")
        } else {
        "native panic: unknown panic".to_string()
    }
}

fn to_jstring(env: &mut JNIEnv, text: String) -> jstring {
    match env.new_string(&text) {
        Ok(s) => s.into_raw(),
        Err(_) => env
            .new_string(r#"{"ok":false,"error":"failed to allocate JNI string"}"#)
            .map(|s| s.into_raw())
            .unwrap_or(std::ptr::null_mut()),
    }
}

fn read_jstring(env: &mut JNIEnv, input: &JString) -> Result<String> {
    let s = env
        .get_string(input)
        .map_err(|e| anyhow!("failed to read JNI string: {e}"))?;
    Ok(s.into())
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
pub extern "system" fn Java_com_solisreel_android_core_SolisNative_nativeInit(
    mut env: JNIEnv,
    _class: JClass,
    store_path: JString,
) -> jstring {
    let result = catch_unwind(AssertUnwindSafe(|| -> String {
        let path = match read_jstring(&mut env, &store_path) {
            Ok(p) => p,
            Err(e) => return err_json(e),
        };
        if CORE.get().is_some() {
            return json!({ "ok": true }).to_string();
        }
        let rt = match runtime() {
            Ok(rt) => rt,
            Err(e) => return err_json(e),
        };
        match rt.block_on(SolisCore::init(&path)) {
            Ok(instance) => {
                let mut cookies = rt.block_on(instance.store.get_settings()).drive_cookies;
                let quark_legacy = rt.block_on(instance.store.get_settings()).quark_cookie;
                if !quark_legacy.trim().is_empty() && cookies.get("quark").map(|v| v.trim().is_empty()).unwrap_or(true) {
                    cookies.insert("quark".to_string(), quark_legacy);
                }
                instance.spider.set_drive_cookies(cookies);
                let _ = CORE.set(Arc::new(instance));
                if let Some(parent) = std::path::Path::new(&path)
                    .parent()
                    .filter(|d| !d.as_os_str().is_empty())
                {
                    let _ = STORE_PARENT.set(parent.to_path_buf());
                    let tmp_dir = parent.join("tmp");
                    if std::fs::create_dir_all(&tmp_dir).is_ok() {
                        std::env::set_var("TMPDIR", &tmp_dir);
                    }
                }
                json!({ "ok": true }).to_string()
            }
            Err(e) => err_json(e),
        }
    }));

    let json_out = match result {
        Ok(s) => s,
        Err(payload) => err_json(panic_message(payload)),
    };
    to_jstring(&mut env, json_out)
}

#[no_mangle]
pub extern "system" fn Java_com_solisreel_android_core_SolisNative_nativeCall(
    mut env: JNIEnv,
    _class: JClass,
    method: JString,
    payload_json: JString,
) -> jstring {
    let result = catch_unwind(AssertUnwindSafe(|| -> String {
        let method_name = match read_jstring(&mut env, &method) {
            Ok(m) => m,
            Err(e) => return err_json(e),
        };
        let raw_payload = match read_jstring(&mut env, &payload_json) {
            Ok(p) => p,
            Err(e) => return err_json(e),
        };
        let payload: Value = if raw_payload.trim().is_empty() {
            json!({})
        } else {
            match serde_json::from_str(&raw_payload) {
                Ok(v) => v,
                Err(e) => return err_json(format!("invalid payload_json: {e}")),
            }
        };

        let rt = match runtime() {
            Ok(rt) => rt,
            Err(e) => return err_json(e),
        };
        let core_ref = match core() {
            Ok(c) => c,
            Err(e) => return err_json(e),
        };

        match rt.block_on(dispatch(&core_ref, &method_name, payload)) {
            Ok(data) => ok_json(data),
            Err(e) => err_json(e),
        }
    }));

    let json_out = match result {
        Ok(s) => s,
        Err(payload) => err_json(panic_message(payload)),
    };
    to_jstring(&mut env, json_out)
}

#[no_mangle]
pub extern "system" fn Java_com_solisreel_android_core_SolisNative_nativeStartNodeBridge(
    mut env: JNIEnv,
    _class: JClass,
    script_path: JString,
    port: jint,
    data_dir: JString,
) -> jboolean {
    let script = match read_jstring(&mut env, &script_path) {
        Ok(s) => s,
        Err(_) => return JNI_FALSE,
    };
    let dir = match read_jstring(&mut env, &data_dir) {
        Ok(s) => s,
        Err(_) => return JNI_FALSE,
    };
    start_node_bridge_impl(script, port, dir)
}

#[cfg(target_os = "android")]
fn start_node_bridge_impl(script_path: String, port: jint, data_dir: String) -> jboolean {
    use std::ffi::CString;
    if NODE_BRIDGE_STARTED.swap(true, Ordering::SeqCst) {
        return JNI_TRUE;
    }

    let lib_name = CString::new("libnode.so").unwrap();
    let sym_name = CString::new("_ZN4node5StartEiPPc").unwrap();
    let start_fn_addr = unsafe {
        let handle = libc::dlopen(lib_name.as_ptr(), libc::RTLD_NOW | libc::RTLD_GLOBAL);
        if handle.is_null() {
            NODE_BRIDGE_STARTED.store(false, Ordering::SeqCst);
            return JNI_FALSE;
        }
        let sym = libc::dlsym(handle, sym_name.as_ptr());
        if sym.is_null() {
            NODE_BRIDGE_STARTED.store(false, Ordering::SeqCst);
            return JNI_FALSE;
        }
        sym as usize
    };

    let args = vec![
        "node".to_string(),
        script_path,
        "--port".to_string(),
        port.to_string(),
        "--data-dir".to_string(),
        data_dir,
    ];

    let spawn_res = std::thread::Builder::new()
        .name("solis-node-catpaw".to_string())
        .stack_size(8 * 1024 * 1024)
        .spawn(move || {
            type NodeStartFn = unsafe extern "C" fn(libc::c_int, *mut *mut libc::c_char) -> libc::c_int;
            // libuv's uv_setup_args requires argv strings to live in a single contiguous buffer
            let mut contiguous: Vec<u8> = Vec::new();
            let mut offsets: Vec<usize> = Vec::with_capacity(args.len());
            for arg in &args {
                offsets.push(contiguous.len());
                contiguous.extend_from_slice(arg.as_bytes());
                contiguous.push(0);
            }
            let base_ptr = contiguous.as_mut_ptr() as *mut libc::c_char;
            let mut argv: Vec<*mut libc::c_char> = offsets
                .into_iter()
                .map(|off| unsafe { base_ptr.add(off) })
                .collect();
            argv.push(std::ptr::null_mut());
            let argc = (argv.len() - 1) as libc::c_int;
            unsafe {
                let func: NodeStartFn = std::mem::transmute(start_fn_addr);
                let _ = func(argc, argv.as_mut_ptr());
            }
            NODE_BRIDGE_STARTED.store(false, Ordering::SeqCst);
        });

    match spawn_res {
        Ok(_) => JNI_TRUE,
        Err(_) => {
            NODE_BRIDGE_STARTED.store(false, Ordering::SeqCst);
            JNI_FALSE
        }
    }
}

#[cfg(not(target_os = "android"))]
fn start_node_bridge_impl(_script_path: String, _port: jint, _data_dir: String) -> jboolean {
    JNI_FALSE
}

async fn dispatch(core: &Arc<SolisCore>, method: &str, payload: Value) -> Result<Value> {
    match method {
        "import_subscription" => {
            let input = opt_str(&payload, "input").or_else(|| opt_str(&payload, "url")).ok_or_else(|| anyhow!("missing string field 'input'/'url'"))?.to_string();
            let custom_name = opt_str(&payload, "custom_name").or_else(|| opt_str(&payload, "name")).map(str::to_string);
            let trimmed = input.trim();
            let normalized_input = if let Some(rest) = trimmed.get(..8).filter(|p| p.eq_ignore_ascii_case("https://")).and_then(|_| trimmed.get(8..)) { format!("https://{rest}") } else if let Some(rest) = trimmed.get(..7).filter(|p| p.eq_ignore_ascii_case("http://")).and_then(|_| trimmed.get(7..)) { format!("http://{rest}") } else { trimmed.to_string() };
            let clean_path = normalized_input
                .split(['?', '#'])
                .next()
                .unwrap_or(&normalized_input)
                .to_ascii_lowercase();
            let is_catpaw_md5 = clean_path.ends_with(".js.md5");
            let is_js_url = clean_path.ends_with(".js");
            let is_standalone_local = !clean_path.starts_with("http://")
                && !clean_path.starts_with("https://")
                && matches!(
                    clean_path.rsplit('.').next(),
                    Some("py" | "js" | "cjs" | "mjs" | "jar" | "m3u" | "m3u8" | "txt" | "hiker")
                );
            let normalized_input = if is_standalone_local {
                if let Some(store_parent) = STORE_PARENT.get() {
                    persist_local_source_file(store_parent, &normalized_input, None)
                        .unwrap_or(normalized_input)
                } else {
                    normalized_input
                }
            } else {
                normalized_input
            };

            let bundle = if is_catpaw_md5 {
                if let Some(catpaw_url) = core.spider.get_bridge("catpaw") {
                    match cms::import_catpaw_subscription(&catpaw_url, &normalized_input, custom_name.as_deref()).await {
                        Ok(b) => b,
                        Err(catpaw_err) => {
                            match cms::import_subscription_bundle(&core.client, &normalized_input, custom_name.as_deref()).await {
                                Ok(b) => b,
                                Err(_) => {
                                    core.logs.push("error", "android.jni", format!("import_catpaw_subscription failed: input={} err={:#}", normalized_input, catpaw_err));
                                    return Err(catpaw_err);
                                }
                            }
                        }
                    }
                } else {
                    return Err(anyhow!("猫爪源运行环境（Node.js）尚未就绪，请稍候 3 秒后重试"));
                }
            } else {
                match cms::import_subscription_bundle(&core.client, &normalized_input, custom_name.as_deref()).await {
                    Ok(b) => b,
                    Err(e) if is_js_url => {
                        if let Some(catpaw_url) = core.spider.get_bridge("catpaw") {
                            match cms::import_catpaw_subscription(&catpaw_url, &normalized_input, custom_name.as_deref()).await {
                                Ok(b) => b,
                                Err(_) => {
                                    core.logs.push("error", "android.jni", format!("import_subscription failed: input={} err={:#}", normalized_input, e));
                                    return Err(e);
                                }
                            }
                        } else {
                            core.logs.push("error", "android.jni", format!("import_subscription failed: input={} err={:#}", normalized_input, e));
                            return Err(e);
                        }
                    }
                    Err(e) => {
                        core.logs.push("error", "android.jni", format!("import_subscription failed: input={} err={:#}", normalized_input, e));
                        return Err(e);
                    }
                }
            };
            let spider_jar_count = bundle.spider_jar_count;
            let spider_js_count = bundle.spider_js_count;
            let spider_py_count = bundle.spider_py_count;
            let skipped_android_dex = bundle.skipped_android_dex;
            let source_count = bundle.sources.len();
            let live_count = bundle.lives.len();
            let parse_count = bundle.parses.len();
            let mut bundle = bundle;
            if let Some(store_parent) = STORE_PARENT.get() {
                persist_bundle_sources(store_parent, &mut bundle.sources);
            }
            let sources = core.store.upsert_sources(bundle.sources).await?;
            let lives = core.store.upsert_lives(bundle.lives).await?;
            let parses = core.store.upsert_parses(bundle.parses).await?;
            core.logs.push("info", "android.jni", format!("import_subscription ok: sources={} lives={} parses={} jar={} js={} py={}", source_count, live_count, parse_count, spider_jar_count, spider_js_count, spider_py_count));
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
            let mut sources = sources;
            if let Some(store_parent) = STORE_PARENT.get() {
                if persist_bundle_sources(store_parent, &mut sources) {
                    sources = core.store.upsert_sources(sources).await?;
                }
            }
            Ok(serde_json::to_value(sources)?)
        }
        "reorder_source_groups" => {
            let groups: Vec<String> = payload
                .get("groups")
                .and_then(Value::as_array)
                .map(|items| items.iter().filter_map(Value::as_str).map(ToString::to_string).collect())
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

        "remove_source" => {
            let id = opt_str(&payload, "id").or_else(|| opt_str(&payload, "source_id")).or_else(|| opt_str(&payload, "key")).ok_or_else(|| anyhow!("missing string field 'id'"))?;
            let sources = core.store.remove_source(id).await?;
            Ok(serde_json::to_value(sources)?)
        }

"rename_source_group" => {
let old_group = opt_str(&payload, "old_group").or_else(|| opt_str(&payload, "old_name")).ok_or_else(|| anyhow!("missing string field 'old_group'"))?;
let new_group = opt_str(&payload, "new_group").or_else(|| opt_str(&payload, "new_name")).ok_or_else(|| anyhow!("missing string field 'new_group'"))?;
let res = core.store.rename_source_group(old_group, new_group).await?;
Ok(serde_json::to_value(res)?)
}

"remove_source_group" => {
let group_name = opt_str(&payload, "group_name").or_else(|| opt_str(&payload, "group")).or_else(|| opt_str(&payload, "name")).ok_or_else(|| anyhow!("missing string field 'group_name'"))?;
let res = core.store.remove_source_group(group_name).await?;
Ok(serde_json::to_value(res)?)
}

"set_source_enabled" => {
let id = opt_str(&payload, "id").or_else(|| opt_str(&payload, "source_id")).or_else(|| opt_str(&payload, "key")).ok_or_else(|| anyhow!("missing string field 'id'"))?;
let enabled = payload.get("enabled").and_then(Value::as_bool).ok_or_else(|| anyhow!("missing bool field 'enabled'"))?;
let sources = core.store.set_source_enabled(id, enabled).await?;
Ok(serde_json::to_value(sources)?)
}

        "cms_home" => {
            let source_id = opt_str(&payload, "source_id").or_else(|| opt_str(&payload, "sourceKey")).or_else(|| opt_str(&payload, "source_key"));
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
                    .find(|s| s.enabled && (s.is_direct_http() || s.is_spider()))
                    .ok_or_else(|| anyhow!("no enabled source available"))?
            };
            let home = if src.is_spider() {
                core.spider.fetch_home(&src, page).await?
            } else {
                cms::fetch_home(&core.client, &src, page).await?
            };
            Ok(serde_json::to_value(home)?)
        }
        "cms_home_bundle" => {
            let source_id = opt_str(&payload, "source_id").or_else(|| opt_str(&payload, "sourceKey")).or_else(|| opt_str(&payload, "source_key"));
let page = payload.get("page").and_then(Value::as_u64).map(|p| p as u32).unwrap_or(1);
let sources = cms::sort_sources_by_health(&core.store.list_sources().await);
let src = if let Some(sid) = source_id {
sources.into_iter().find(|s| s.id == sid).ok_or_else(|| anyhow!("source not found: {sid}"))?
} else {
match sources.into_iter().find(|s| s.enabled && (s.is_direct_http() || s.is_spider())) {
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
    let source_id = opt_str(&payload, "source_id").or_else(|| opt_str(&payload, "sourceKey")).or_else(|| opt_str(&payload, "source_key")).ok_or_else(|| anyhow!("missing string field 'source_id'"))?;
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
            let source_id = opt_str(&payload, "source_id").or_else(|| opt_str(&payload, "sourceKey")).or_else(|| opt_str(&payload, "source_key")).ok_or_else(|| anyhow!("missing string field 'source_id'"))?;
            let vod_id = opt_str(&payload, "vod_id").or_else(|| opt_str(&payload, "vodId")).or_else(|| opt_str(&payload, "id")).ok_or_else(|| anyhow!("missing string field 'vod_id'"))?;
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
          core.logs.push("info", "android.jni", format!("cms_detail ok: source={} vod_id={} spider={}", src.id, vod_id, src.is_spider()));   Ok(serde_json::to_value(detail)?)
        }

        "cms_search" => {
            let keyword = req_str(&payload, "keyword")?;
            let group_name = opt_str(&payload, "group_name").or_else(|| opt_str(&payload, "groupName"));
            let source_id = opt_str(&payload, "source_id").or_else(|| opt_str(&payload, "sourceId")).map(str::trim).filter(|s| !s.is_empty());
            let timeout_secs = payload.get("timeout_secs").or_else(|| payload.get("timeoutSecs")).and_then(Value::as_u64).unwrap_or(8).clamp(2, 15);
            let settings = core.store.get_settings().await;
            let active_source_id = opt_str(&payload, "active_source_id").map(str::trim).filter(|s| !s.is_empty()); let all_sources = core.store.list_sources().await; let active_group: Option<String> = active_source_id.and_then(|aid| all_sources.iter().find(|s| s.id == aid)).and_then(|s| s.group_name.as_deref()).map(str::trim).filter(|g| !g.is_empty()).map(str::to_string);
            let sources: Vec<_> = match group_name.map(str::trim).filter(|g| !g.is_empty()) {
                Some(grp) => all_sources.into_iter().filter(|s| s.group_name.as_deref() == Some(grp)).collect(),
                None => all_sources,
            };let mut res = if let Some(sid) = source_id {
                let single_sources: Vec<_> = sources.into_iter().filter(|s| s.id == sid).collect();
                if let Some(src) = single_sources.first().filter(|s| s.is_spider()) {
                    let mut r = cms::search_concurrent(&core.client, &[], keyword, timeout_secs).await;
                    let (s_items, s_health) = core.spider.search_single(src, keyword, timeout_secs).await;
                    r.items.extend(s_items);
                    r.sources.push(s_health);
                    r
                    } else {
                    cms::search_concurrent(&core.client, &single_sources, keyword, timeout_secs).await
                }
                } else {
            
            let mut spider_sources: Vec<_> = sources
                .iter()
                .filter(|s| {
                    if !s.enabled || !s.searchable || !s.is_spider() {
                        return false;
                    }
                    let api_l = s.api.to_lowercase();
                    let name = s.name.as_str();
                    if api_l.contains("douban")
                        || api_l.contains("mydrive")
                        || api_l.contains("panconfig")
                        || api_l.contains("fishconfig")
                        || api_l == "csp_config"
                        || api_l.contains("push")
                        || name.contains("配置")
                        || name.contains("设置")
                        || name.contains("听书")
                        || name.contains("直播")
                    {
                        return false;
                    }
                    SpiderRuntimeManager::kind_for_source_type(&s.source_type)
                        .map(|kind| core.spider.get_bridge(kind).is_some())
                        .unwrap_or(false)
                })
                .cloned()
                .collect();
            spider_sources.sort_by_key(|s| { let prio = if active_source_id == Some(s.id.as_str()) { 0u8 } else if active_group.is_some() && s.group_name.as_deref().map(str::trim) == active_group.as_deref() { 1u8 } else { 2u8 }; (prio, s.avg_latency_ms) });
            spider_sources.truncate(90);
let cms_fut = cms::search_concurrent(&core.client, &sources, keyword, settings.search_timeout_secs);
                let spider_fut = async {
                    let mut spider_items = Vec::new();
                    let mut spider_healths = Vec::new();
            let sem = std::sync::Arc::new(tokio::sync::Semaphore::new(24));
            let mut join_set = tokio::task::JoinSet::new();
            let kw = keyword.to_string();
            for src in spider_sources {
                let sem = sem.clone();
                let core = core.clone();
                let kw = kw.clone();
                join_set.spawn(async move {
                    let _permit = sem.acquire_owned().await;
                    core.spider.search_single(&src, &kw, 7).await
                });
            }
            let _ = tokio::time::timeout(std::time::Duration::from_secs(12), async {
                while let Some(joined) = join_set.join_next().await {
                    if let Ok((s_items, s_health)) = joined {
                       spider_items.extend(s_items);
                        spider_healths.push(s_health);
                    }
                }
            })
            .await;
            join_set.abort_all();
(spider_items, spider_healths)
                    };
                let (mut r, (spider_items, spider_healths)) = tokio::join!(cms_fut, spider_fut);
                r.items.extend(spider_items); r.sources.extend(spider_healths); r };
            // 关键词精准相关性过滤与排序，剔除爬虫搜索失效时误吐出的无关首页推荐
            fn normalize_search_text(s: &str) -> String { s.chars().filter(|c| c.is_alphanumeric()).flat_map(|c| c.to_lowercase()).collect() }
            fn relevance_score(vod_name: &str, keyword: &str) -> u32 { let kw = normalize_search_text(keyword); if kw.is_empty() { return 100; } let name = normalize_search_text(vod_name); if name.is_empty() { return 0; } if name == kw { return 100; } if name.contains(&kw) { return 70; } let kw_chars: Vec<char> = kw.chars().collect(); if kw_chars.len() >= 2 { let matched = kw_chars.iter().filter(|c| name.contains(**c)).count(); if matched * 10 >= kw_chars.len() * 6 { return 35; } } 0 }
            // MisaTV-style relevance filtering
            let raw_count = res.items.len();
            let mut scored: Vec<(u32, _)> = res
                .items
                .into_iter()
                .map(|item| {
                    let score = relevance_score(&item.vod_name, keyword);
                    (score, item)
                })
        
                .collect();
            let has_positive = scored.iter().any(|(s, _)| *s > 0);
            if source_id.is_none() || has_positive { scored.retain(|(s, _)| *s > 0); }
            scored.sort_by(|a, b| b.0.cmp(&a.0).then_with(|| a.1.latency_ms.cmp(&b.1.latency_ms)));
            res.items = scored.into_iter().map(|(_, it)| it).collect();
            if let Some(sid) = source_id { let first_src = res.sources.first(); let first_ok = first_src.map(|s| s.ok); let first_err = first_src.map(|s| &s.error); core.logs.push("info", "android.search", format!("cms_search single_source: source={} keyword={} raw_count={} final_count={} ok={:?} error={:?}", sid, keyword, raw_count, res.items.len(), first_ok, first_err)); }
            for sh in &mut res.sources {
                if sh.ok {
                    sh.count = res.items.iter().filter(|it| it.source_id == sh.source_id).count();
                }
            }

            let metrics: Vec<(String, u64, bool)> = res
                .sources
                .iter()
                .map(|s| (s.source_id.clone(), s.latency_ms, s.ok))
                .collect();
            let _ = core.store.record_source_results(&metrics).await;
            Ok(serde_json::to_value(res)?)
        }

        "resolve_play" => {
            let source_id = opt_str(&payload, "source_id").or_else(|| opt_str(&payload, "sourceKey")).or_else(|| opt_str(&payload, "source_key"));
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
                    match
                        cms::resolve_t4_play(&core.client, src, route_name, url).await
                    {
                        Ok(resolved) => {
                        resolved_url = resolved.url;
                        headers = resolved.headers;
                         } Err(e) => { core.logs.push("error", "android.jni", format!("resolve_play error: source={} flag={route_name} err={e}", source_id.unwrap_or(""))); err_msg = Some(e.to_string()); }   
                    }
                } else if src.is_spider() {
                    match core.spider.resolve_play(src, route_name, url).await {
                        Ok(resolved) => {
                        resolved_url = resolved.url;
                        headers = resolved.headers;
                        needs_sniff = resolved.needs_sniff;
                         } Err(e) => { core.logs.push("error", "android.jni", format!("resolve_play error: source={} flag={route_name} err={e}", source_id.unwrap_or(""))); err_msg = Some(e.to_string()); }   
                    }
                }
            }

            if needs_sniff || resolved_url.contains("v.qq.com") || resolved_url.contains("iqiyi.com") || resolved_url.contains("youku.com") || resolved_url.contains("mgtv.com") || resolved_url.contains("bilibili.com") {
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
            }            core.logs.push("info", "android.jni", format!("resolve_play: source={} flag={} needs_sniff={} url={}", source_id.unwrap_or(""), route_name, needs_sniff, resolved_url));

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
            let live_id = opt_str(&payload, "live_id").or_else(|| opt_str(&payload, "id")).or_else(|| opt_str(&payload, "key")).or_else(|| opt_str(&payload, "liveId")); let url = opt_str(&payload, "url"); let lives = core.store.list_lives().await; let live = if let Some(ref id) = live_id { lives.iter().find(|l| l.id == *id).cloned() } else { None }.or_else(|| url.as_ref().and_then(|u| lives.iter().find(|l| l.url == *u).cloned())).or_else(|| url.as_ref().map(|u| solis_core::models::LiveSource { id: live_id.unwrap_or_default().to_string(), name: opt_str(&payload, "name").unwrap_or("临时直播源").to_string(), url: u.to_string(), ua: opt_str(&payload, "ua").map(str::to_string), enabled: true })).ok_or_else(|| anyhow!("live source not found: {}", live_id.as_deref().unwrap_or("")))?;
            let channels = cms::fetch_live_channels(&core.client, &live).await?;
            Ok(serde_json::to_value(channels)?)
        }

        "remove_live" => {
            let id = opt_str(&payload, "id").or_else(|| opt_str(&payload, "live_id")).or_else(|| opt_str(&payload, "key")).ok_or_else(|| anyhow!("missing string field 'id'"))?;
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
            if !saved.quark_cookie.trim().is_empty() && cookies.get("quark").map(|v| v.trim().is_empty()).unwrap_or(true) {
                cookies.insert("quark".to_string(), saved.quark_cookie.clone());
            }
            core.spider.set_drive_cookies(cookies);
            Ok(serde_json::to_value(saved)?)
        }

        "get_drive_cookies" => {
            let mut settings = core.store.get_settings().await;
            if settings.drive_cookies.get("quark").map(|v| v.trim().is_empty()).unwrap_or(true) && !settings.quark_cookie.trim().is_empty() {
                settings.drive_cookies.insert("quark".to_string(), settings.quark_cookie.clone());
            }
            Ok(serde_json::to_value(settings.drive_cookies)?)
        }

        "save_drive_cookie" => {
            let provider = opt_str(&payload, "provider").or_else(|| opt_str(&payload, "drive")).ok_or_else(|| anyhow!("missing string field 'provider'/'drive'"))?;
            let cookie = opt_str(&payload, "cookie").or_else(|| opt_str(&payload, "token")).ok_or_else(|| anyhow!("missing string field 'cookie'/'token'"))?;
            let mut settings = core.store.get_settings().await;
            settings.drive_cookies.insert(provider.to_string(), cookie.to_string());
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
            let raw_input = opt_str(&payload, "raw_json").or_else(|| opt_str(&payload, "data")).or_else(|| opt_str(&payload, "content")).or_else(|| opt_str(&payload, "json")).ok_or_else(|| anyhow!("missing string field 'raw_json'/'data'/'content'/'json'"))?;
            let unwrapped = serde_json::from_str::<Value>(raw_input).ok().and_then(|v| v.as_object().and_then(|obj| obj.get("content")).and_then(|c| c.as_str()).map(|s| s.to_string()));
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
            let scope = opt_str(&payload, "scope").unwrap_or("android");
            let message = req_str(&payload, "message")?;
            core.logs.push(level, scope, message);
            Ok(json!({ "logged": true }))
        }

        "register_bridge" => {
            let kind = opt_str(&payload, "kind").or_else(|| opt_str(&payload, "runtime")).or_else(|| opt_str(&payload, "type")).map(str::trim).filter(|v| !v.is_empty()).ok_or_else(|| anyhow!("missing string field 'kind'/'runtime'/'type'"))?.to_ascii_lowercase();
            let endpoint = opt_str(&payload, "bridge_url").or_else(|| opt_str(&payload, "endpoint")).or_else(|| opt_str(&payload, "url")).map(str::trim).filter(|v| !v.is_empty()).ok_or_else(|| anyhow!("missing string field 'bridge_url'/'endpoint'/'url'"))?.to_string();
            core.spider.register_bridge(&kind, endpoint.clone()); core.logs.push("info", "android.jni", format!("register_bridge: kind={} endpoint={:?}", kind, endpoint));
            Ok(serde_json::to_value(core.spider.inspect_components())?)
        }

        "fetch_danmaku" => {
            let title = opt_str(&payload, "title").unwrap_or("");
            let ep = opt_str(&payload, "episode_name").or_else(|| opt_str(&payload, "episodeName")).unwrap_or("");
            let d_url = opt_str(&payload, "danmaku_url").or_else(|| opt_str(&payload, "danmakuUrl"));
            let res = solis_core::media_extras::fetch_danmaku(&core.client, d_url, title, ep, None).await?;
            Ok(serde_json::to_value(res)?)
        }

        "subtitle_search_online" => {
            let keyword = req_str(&payload, "keyword")?;
            let list = solis_core::media_extras::search_online_subtitles(&core.client, keyword).await?;
            Ok(serde_json::to_value(list)?)
        }

        "subtitle_download_online" => {
            let url = req_str(&payload, "url")?;
            let path = solis_core::media_extras::download_online_subtitle(&core.client, url, None).await?;
            Ok(json!({ "path": path }))
        }

        "dlna_discover" => {
            let list = solis_core::media_extras::dlna_discover(&core.client, 2200).await?;
            Ok(serde_json::to_value(list)?)
        }

        "dlna_cast" => {
            let control_url = req_str(&payload, "control_url")?;
            let media_url = req_str(&payload, "media_url")?;
            let title = opt_str(&payload, "title").unwrap_or("SolisReel 视频");
            solis_core::media_extras::dlna_cast(&core.client, control_url, media_url, title).await?;
            Ok(json!({ "ok": true }))
        }

        "list_runtime_components" => {
            let sources = core.store.list_sources().await;
            let bridges = core.spider.inspect_components();
            Ok(json!({
                "bridges": bridges,
                "spider_sources": sources.iter().filter(|s| s.is_spider()).count(),
            }))
        }

        other => Err(anyhow!("unknown RPC method: {other}")),
    }
}
