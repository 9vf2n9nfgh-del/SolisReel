use std::collections::HashMap;
use std::sync::atomic::{AtomicU64, Ordering};
use std::time::Duration;

use anyhow::{anyhow, Context, Result};
use serde::{Deserialize, Serialize};
use tauri::{AppHandle, WebviewUrl, WebviewWindowBuilder};
use tokio::sync::{oneshot, Mutex};

static NEXT_SESSION_ID: AtomicU64 = AtomicU64::new(1);

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct SniffResult {
    pub url: String,
    pub headers: HashMap<String, String>,
}

pub struct SnifferState {
    pending: Mutex<HashMap<String, oneshot::Sender<SniffResult>>>,
}

impl Default for SnifferState {
    fn default() -> Self {
        Self::new()
    }
}

impl SnifferState {
    pub fn new() -> Self {
        Self {
            pending: Mutex::new(HashMap::new()),
        }
    }

    pub async fn complete(
        &self,
        session_id: &str,
        url: String,
        referer: Option<String>,
        user_agent: Option<String>,
    ) {
        let tx = self.pending.lock().await.remove(session_id);
        if let Some(tx) = tx {
            let mut headers = HashMap::new();
            if let Some(referer) = referer.filter(|v| !v.trim().is_empty()) {
                headers.insert("Referer".to_string(), referer);
            }
            if let Some(user_agent) = user_agent.filter(|v| !v.trim().is_empty()) {
                headers.insert("User-Agent".to_string(), user_agent);
            }
            let _ = tx.send(SniffResult { url, headers });
        }
    }

    pub async fn sniff_media_url(
        &self,
        app: &AppHandle,
        logs: &solis_core::AppLogBuffer,
        relay: &solis_core::RelayServer,
        target_url: &str,
        timeout_secs: u64,
    ) -> Result<SniffResult> {
        let parsed = tauri::Url::parse(target_url)
            .with_context(|| format!("invalid target url for sniffer: {target_url}"))?;

        let seq = NEXT_SESSION_ID.fetch_add(1, Ordering::Relaxed);
        let session_id = format!("sniff-{}-{}", chrono::Utc::now().timestamp_millis(), seq);
        let label = format!("sniffer-{session_id}");

        let (tx, mut ipc_rx) = oneshot::channel::<SniffResult>();
        self.pending.lock().await.insert(session_id.clone(), tx);
        let mut http_rx = relay.register_sniff_session(session_id.clone()).await;

        let callback_base = format!("{}/__sniff_cb", relay.base_url());
        let script = match build_sniffer_script(&session_id, &callback_base) {
            Ok(script) => script,
            Err(err) => {
                self.pending.lock().await.remove(&session_id);
                relay.cancel_sniff_session(&session_id).await;
                return Err(err);
            }
        };

        logs.push(
            "info",
            "sniffer",
            format!("start hidden webview sniffer for {target_url} (session={session_id})"),
        );

        let win = match WebviewWindowBuilder::new(app, &label, WebviewUrl::External(parsed))
            .visible(false)
            .inner_size(1280.0, 720.0)
            .initialization_script_for_all_frames(&script)
            .build()
        {
            Ok(win) => win,
            Err(err) => {
                self.pending.lock().await.remove(&session_id);
                relay.cancel_sniff_session(&session_id).await;
                logs.push(
                    "error",
                    "sniffer",
                    format!("failed to build hidden sniffer webview: {err}"),
                );
                return Err(anyhow!("failed to build hidden sniffer webview: {err}"));
            }
        };

        let wait_result = tokio::time::timeout(
            Duration::from_secs(timeout_secs.clamp(4, 25)),
            async {
                tokio::select! {
                    res = &mut http_rx => {
                        res.map(|payload| {
                            let mut headers = HashMap::new();
                            if let Some(referer) = payload.referer {
                                headers.insert("Referer".to_string(), referer);
                            }
                            if let Some(ua) = payload.user_agent {
                                headers.insert("User-Agent".to_string(), ua);
                            }
                            SniffResult { url: payload.url, headers }
                        })
                    }
                    res = &mut ipc_rx => res,
                }
            },
        )
        .await;

        self.pending.lock().await.remove(&session_id);
        relay.cancel_sniff_session(&session_id).await;
        let _ = win.close();

        match wait_result {
            Ok(Ok(result)) => {
                logs.push(
                    "info",
                    "sniffer",
                    format!("sniffed media url (session={session_id}): {}", result.url),
                );
                Ok(result)
            }
            Ok(Err(_)) => {
                logs.push(
                    "warn",
                    "sniffer",
                    format!("sniffer channel closed before result (session={session_id})"),
                );
                Err(anyhow!("sniffer channel closed before receiving media url"))
            }
            Err(_) => {
                logs.push(
                    "warn",
                    "sniffer",
                    format!("sniffer timed out (session={session_id})"),
                );
                Err(anyhow!("webview sniffer timed out for {target_url}"))
            }
        }
    }
}

fn build_sniffer_script(session_id: &str, callback_base: &str) -> Result<String> {
    let session_json = serde_json::to_string(session_id)?;
    let cb_json = serde_json::to_string(callback_base)?;
    Ok(format!(
        r#"(function() {{
  if (window.__solisSnifferInstalled) return;
  window.__solisSnifferInstalled = true;

  const SESSION_ID = {session_json};
  const CALLBACK_BASE = {cb_json};
  const MEDIA_RE = /\.(m3u8|mp4|flv|mpd|mkv)(?:$|[?#&])|\/(hls|m3u8)\b|[?&](type=m3u8|mime=video)/i;
  const IGNORE_RE = /\.(js|css|png|jpg|jpeg|gif|webp|svg|ico|woff2?|ttf|json)(?:$|[?#])|doubleclick|googlesyndication|cnzz|hm\.baidu/i;
  let reported = false;

  function normalizeMediaUrl(raw) {{
    if (typeof raw !== 'string') return null;
    const trimmed = raw.trim();
    if (!trimmed || trimmed.startsWith('blob:') || trimmed.startsWith('data:')) {{
      return null;
    }}
    try {{
      const resolved = new URL(trimmed, location.href).href;
      if (IGNORE_RE.test(resolved)) return null;
      if (MEDIA_RE.test(resolved)) {{
        return resolved;
      }}
    }} catch (_) {{}}
    return null;
  }}

  function report(raw) {{
    if (reported) return;
    const mediaUrl = normalizeMediaUrl(raw);
    if (!mediaUrl) return;
    reported = true;
    const ref = document.referrer || location.href;
    const ua = navigator.userAgent;
    try {{
      const qs = '?sid=' + encodeURIComponent(SESSION_ID)
        + '&url=' + encodeURIComponent(mediaUrl)
        + '&ref=' + encodeURIComponent(ref)
        + '&ua=' + encodeURIComponent(ua);
      const img = new Image();
      img.src = CALLBACK_BASE + qs;
    }} catch (_) {{}}
    try {{
      const internals = window.__TAURI_INTERNALS__;
      if (internals && typeof internals.invoke === 'function') {{
        const res = internals.invoke('report_sniffed_url', {{
          sessionId: SESSION_ID,
          mediaUrl: mediaUrl,
          referer: ref,
          userAgent: ua
        }});
        if (res && typeof res.catch === 'function') {{
          res.catch(function() {{}});
        }}
      }}
    }} catch (_) {{}}
  }}

  if (typeof window.fetch === 'function') {{
    const origFetch = window.fetch;
    window.fetch = function(input, init) {{
      try {{
        const url = typeof input === 'string' ? input : (input && input.url);
        if (url) report(url);
      }} catch (_) {{}}
      return origFetch.apply(this, arguments);
    }};
  }}

  if (window.XMLHttpRequest && window.XMLHttpRequest.prototype) {{
    const origOpen = window.XMLHttpRequest.prototype.open;
    window.XMLHttpRequest.prototype.open = function(method, url) {{
      try {{
        if (url) report(String(url));
      }} catch (_) {{}}
      return origOpen.apply(this, arguments);
    }};
  }}

  if (window.HTMLMediaElement && window.HTMLMediaElement.prototype) {{
    const srcDesc = Object.getOwnPropertyDescriptor(HTMLMediaElement.prototype, 'src');
    if (srcDesc && srcDesc.set) {{
      Object.defineProperty(HTMLMediaElement.prototype, 'src', {{
        configurable: true,
        enumerable: srcDesc.enumerable,
        get: srcDesc.get,
        set: function(val) {{
          try {{ report(String(val)); }} catch (_) {{}}
          return srcDesc.set.call(this, val);
        }}
      }});
    }}
    const origSetAttr = HTMLMediaElement.prototype.setAttribute;
    HTMLMediaElement.prototype.setAttribute = function(name, value) {{
      try {{
        if (String(name).toLowerCase() === 'src') {{
          report(String(value));
        }}
      }} catch (_) {{}}
      return origSetAttr.apply(this, arguments);
    }};
  }}

  function scanDom() {{
    if (reported) return;
    try {{
      const nodes = document.querySelectorAll('video, source');
      for (let i = 0; i < nodes.length; i++) {{
        const el = nodes[i];
        report(el.currentSrc || el.src || el.getAttribute('src'));
        if (reported) break;
      }}
    }} catch (_) {{}}
  }}

  if (document.readyState === 'loading') {{
    document.addEventListener('DOMContentLoaded', scanDom, {{ once: true }});
  }} else {{
    scanDom();
  }}
  setInterval(scanDom, 500);
}})();"#
    ))
}
