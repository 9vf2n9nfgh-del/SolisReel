use anyhow::{anyhow, Context, Result};
use futures_util::StreamExt;
use libloading::{Library, Symbol};
use serde::{Deserialize, Serialize};
use solis_core::{AppSettings, MediaTrack, PlayerTelemetry};
use std::collections::HashMap;
use std::ffi::{CStr, CString};
use std::os::raw::{c_char, c_double, c_int, c_void};
use std::path::{Path, PathBuf};
use std::process::Command;
use std::sync::atomic::{AtomicBool, AtomicI32, AtomicIsize, AtomicU64, Ordering};
use std::sync::{Arc, Mutex, OnceLock};
use tauri::Emitter;

#[cfg(windows)]
use windows_sys::Win32::Foundation::{HWND, LPARAM, LRESULT, POINT, RECT, WPARAM};
#[cfg(windows)]
use windows_sys::Win32::Graphics::Gdi::{
    BeginPaint, ClientToScreen, CreateFontW, CreateSolidBrush, DeleteObject, DrawTextW,
    Ellipse, EndPaint, FillRect, GetStockObject, InvalidateRect, Polygon, RoundRect,
    ScreenToClient, SelectObject, SetBkMode, SetTextColor, BLACK_BRUSH, DT_CENTER,
    DT_SINGLELINE, DT_VCENTER, NULL_PEN, PAINTSTRUCT, TRANSPARENT,
};
#[cfg(windows)]
use windows_sys::Win32::System::LibraryLoader::GetModuleHandleW;
#[cfg(windows)]
use windows_sys::Win32::UI::WindowsAndMessaging::{
    CreateWindowExW, DefWindowProcW, DestroyWindow, GetCursorPos, GetWindow, IsIconic, LoadCursorW,
    RegisterClassW, SendMessageTimeoutW, SetCursor, SetLayeredWindowAttributes, SetWindowPos,
    ShowWindow, ShowWindowAsync, CS_DBLCLKS, GW_CHILD, HWND_TOP, IDC_ARROW, IDC_HAND, LWA_ALPHA, LWA_COLORKEY,
    SMTO_ABORTIFHUNG, SWP_ASYNCWINDOWPOS, SWP_NOACTIVATE, SWP_NOCOPYBITS, SWP_SHOWWINDOW, SW_HIDE, SW_SHOWNA,
    WM_LBUTTONDBLCLK, WM_LBUTTONDOWN, WM_MOUSEMOVE, WM_PAINT, WM_PARENTNOTIFY, WM_SETCURSOR,
    WNDCLASSW, WS_CLIPCHILDREN, WS_CLIPSIBLINGS, WS_EX_LAYERED, WS_EX_NOACTIVATE,
    WS_EX_TOOLWINDOW, WS_POPUP,
};

#[cfg(windows)]
static EMBEDDED_OWNER_HWND: AtomicIsize = AtomicIsize::new(0);
#[cfg(windows)]
static TRANSPORT_OVERLAY_HWND: AtomicIsize = AtomicIsize::new(0);
#[cfg(windows)]
static TRANSPORT_PAUSED: AtomicBool = AtomicBool::new(false);
#[cfg(windows)]
static TRANSPORT_HOVER_IDX: AtomicI32 = AtomicI32::new(-1);
#[cfg(windows)]
static CANVAS_CURSOR_HIDDEN: AtomicBool = AtomicBool::new(false);
#[cfg(windows)]
static LAST_MOUSEMOVE_XY: AtomicI32 = AtomicI32::new(-1);
#[cfg(windows)]
static LAST_MOUSEMOVE_MS: AtomicU64 = AtomicU64::new(0);
#[cfg(windows)]
static LAST_VIEWPORT_RECT: OnceLock<Mutex<(i32, i32, i32, i32, bool, bool)>> = OnceLock::new();

static MPV_EVENT_APP: OnceLock<tauri::AppHandle> = OnceLock::new();

pub fn register_event_app_handle(app: tauri::AppHandle) {
    let _ = MPV_EVENT_APP.set(app);
}

#[repr(C)]
struct MpvHandle {
    _unused: [u8; 0],
}

#[repr(C)]
struct MpvEvent {
    event_id: c_int,
    error: c_int,
    reply_userdata: u64,
    data: *mut c_void,
}

#[repr(C)]
struct MpvEventEndFile {
    reason: c_int,
    error: c_int,
}

const MPV_FORMAT_FLAG: c_int = 3;
const MPV_FORMAT_INT64: c_int = 4;
const MPV_FORMAT_DOUBLE: c_int = 5;

const MPV_EVENT_NONE: c_int = 0;
const MPV_EVENT_SHUTDOWN: c_int = 1;
const MPV_EVENT_END_FILE: c_int = 7;
const MPV_EVENT_FILE_LOADED: c_int = 8;

type FnMpvCreate = unsafe extern "C" fn() -> *mut MpvHandle;
type FnMpvInitialize = unsafe extern "C" fn(*mut MpvHandle) -> c_int;
type FnMpvTerminateDestroy = unsafe extern "C" fn(*mut MpvHandle);
type FnMpvSetOptionString =
    unsafe extern "C" fn(*mut MpvHandle, *const c_char, *const c_char) -> c_int;
type FnMpvSetPropertyString =
    unsafe extern "C" fn(*mut MpvHandle, *const c_char, *const c_char) -> c_int;
type FnMpvSetProperty =
    unsafe extern "C" fn(*mut MpvHandle, *const c_char, c_int, *mut c_void) -> c_int;
type FnMpvGetProperty =
    unsafe extern "C" fn(*mut MpvHandle, *const c_char, c_int, *mut c_void) -> c_int;
type FnMpvGetPropertyString = unsafe extern "C" fn(*mut MpvHandle, *const c_char) -> *mut c_char;
type FnMpvCommand = unsafe extern "C" fn(*mut MpvHandle, *mut *const c_char) -> c_int;
type FnMpvWaitEvent = unsafe extern "C" fn(*mut MpvHandle, c_double) -> *mut MpvEvent;
type FnMpvFree = unsafe extern "C" fn(*mut c_void);

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct EngineStatus {
    pub loaded: bool,
    pub dll_path: Option<String>,
    pub expected_dir: String,
    pub window_mode: String,
    pub hwdec: String,
    pub interpolation_240hz: bool,
    pub message: String,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct DownloadProgress {
    pub stage: String,
    pub percent: f64,
    pub message: String,
}

struct MpvApi {
    _lib: Library,
    create: FnMpvCreate,
    initialize: FnMpvInitialize,
    terminate_destroy: FnMpvTerminateDestroy,
    set_option_string: FnMpvSetOptionString,
    set_property_string: FnMpvSetPropertyString,
    set_property: FnMpvSetProperty,
    get_property: FnMpvGetProperty,
    get_property_string: FnMpvGetPropertyString,
    command: FnMpvCommand,
    wait_event: FnMpvWaitEvent,
    free: FnMpvFree,
}

impl MpvApi {
    unsafe fn load_from(path: &Path) -> Result<Self> {
        let lib = Library::new(path)
            .with_context(|| format!("无法加载 libmpv 动态库: {}", path.display()))?;

        let create: Symbol<FnMpvCreate> = lib.get(b"mpv_create\0")?;
        let initialize: Symbol<FnMpvInitialize> = lib.get(b"mpv_initialize\0")?;
        let terminate_destroy: Symbol<FnMpvTerminateDestroy> = lib.get(b"mpv_terminate_destroy\0")?;
        let set_option_string: Symbol<FnMpvSetOptionString> = lib.get(b"mpv_set_option_string\0")?;
        let set_property_string: Symbol<FnMpvSetPropertyString> =
            lib.get(b"mpv_set_property_string\0")?;
        let set_property: Symbol<FnMpvSetProperty> = lib.get(b"mpv_set_property\0")?;
        let get_property: Symbol<FnMpvGetProperty> = lib.get(b"mpv_get_property\0")?;
        let get_property_string: Symbol<FnMpvGetPropertyString> =
            lib.get(b"mpv_get_property_string\0")?;
        let command: Symbol<FnMpvCommand> = lib.get(b"mpv_command\0")?;
        let wait_event: Symbol<FnMpvWaitEvent> = lib.get(b"mpv_wait_event\0")?;
        let free: Symbol<FnMpvFree> = lib.get(b"mpv_free\0")?;

        let api = Self {
            create: *create,
            initialize: *initialize,
            terminate_destroy: *terminate_destroy,
            set_option_string: *set_option_string,
            set_property_string: *set_property_string,
            set_property: *set_property,
            get_property: *get_property,
            get_property_string: *get_property_string,
            command: *command,
            wait_event: *wait_event,
            free: *free,
            _lib: lib,
        };
        Ok(api)
    }
}

struct RawMpvInstance {
    api: Arc<MpvApi>,
    handle: *mut MpvHandle,
    event_stop: Arc<AtomicBool>,
    eof_flag: Arc<AtomicBool>,
    playing_flag: Arc<AtomicBool>,
    autoplay_pending: Arc<AtomicBool>,
}

unsafe impl Send for RawMpvInstance {}
unsafe impl Sync for RawMpvInstance {}

impl RawMpvInstance {
    fn create_and_init(
        api: Arc<MpvApi>,
        settings: &AppSettings,
        embedded_hwnd: Option<isize>,
    ) -> Result<Self> {
        unsafe {
            let handle = (api.create)();
            if handle.is_null() {
                return Err(anyhow!("mpv_create 返回空指针"));
            }

            let set_opt = |k: &str, v: &str| {
                if let (Ok(ck), Ok(cv)) = (CString::new(k), CString::new(v)) {
                    (api.set_option_string)(handle, ck.as_ptr(), cv.as_ptr());
                }
            };

            // 核心 4K 240Hz OLED 参数（优先 gpu-next + DXGI Flip SwapChain 以兼容 10-bit/HDR/杜比视界与 --wid 嵌入式渲染）
            set_opt("vo", "gpu-next,gpu,direct3d");
            set_opt("gpu-api", "d3d11");
            set_opt("vid", "auto");
            set_opt("hwdec", "auto-copy");
            set_opt("force-window", "no");
            set_opt("volume-max", "200");
            set_opt("volume", &format!("{:.0}", settings.default_volume.clamp(0.0, 200.0)));
            set_opt("speed", &format!("{:.2}", settings.default_speed.clamp(0.25, 4.0)));
            set_opt("cache", "yes");
            set_opt("force-seekable", "yes");
            set_opt("demuxer-lavf-probesize", "2097152");
            set_opt("demuxer-lavf-analyzeduration", "1.5");
            set_opt("demuxer-lavf-o", "extension_picky=0");
            set_opt(
                "demuxer-max-bytes",
                &format!("{}MiB", settings.cache_max_mb.clamp(64, 1024)),
            );
            set_opt(
                "demuxer-readahead-secs",
                &format!("{}", settings.readahead_secs.clamp(10, 300)),
            );
            set_opt("keep-open", "yes");
            set_opt("idle", "yes");
            set_opt("input-default-bindings", "no");
            set_opt("input-vo-keyboard", "no");
            set_opt("input-cursor", "no");
            set_opt("cursor-autohide", "no");
            set_opt("osc", "no");
            set_opt("osd-level", "0");
            set_opt("stream-lavf-o", "reconnect=1,reconnect_streamed=1,reconnect_on_network_error=1,reconnect_delay_max=5");
            set_opt("network-timeout", "30");
            set_opt("tls-verify", "no");
            set_opt("cache-pause-initial", "no");
            set_opt("cache-pause-wait", "2.0");

            if settings.interpolation_240hz {
                set_opt("video-sync", "display-resample");
                set_opt("interpolation", "yes");
                set_opt("tscale", "oversample");
            } else {
                set_opt("video-sync", "audio");
                set_opt("interpolation", "no");
            }

            // 主窗口原生子窗口嵌入（--wid），已绑定隐藏的 WS_POPUP 宿主故允许保持 VO 就绪；否则保持 force-window=no 直到真实起播再开窗
            if settings.player_window_mode != "standalone" {
                if let Some(hwnd) = embedded_hwnd {
                    set_opt("wid", &hwnd.to_string());
                    set_opt("force-window", "yes");
                }
            } else {
                set_opt("osc", "yes");
                set_opt("input-default-bindings", "yes");
                set_opt("input-vo-keyboard", "yes");
                set_opt("title", "SolisReel 曜影 - 独立播放窗口");
            }

            let rc = (api.initialize)(handle);
            if rc < 0 {
                (api.terminate_destroy)(handle);
                return Err(anyhow!("mpv_initialize 失败，错误码: {}", rc));
            }

            let event_stop = Arc::new(AtomicBool::new(false));
            let eof_flag = Arc::new(AtomicBool::new(false));
        let autoplay_pending = Arc::new(AtomicBool::new(false));
            let playing_flag = Arc::new(AtomicBool::new(false));

            // 后台事件线程持续消费 mpv 事件队列并检测片尾结束
            let api_ev = api.clone();
            let h_val = handle as usize;
            let stop_ev = event_stop.clone();
            let eof_ev = eof_flag.clone();
            let play_ev = playing_flag.clone();
        let autoplay_ev = autoplay_pending.clone();
            std::thread::Builder::new()
                .name("mpv-events".into())
                .spawn(move || {
                    let h = h_val as *mut MpvHandle;
                    while !stop_ev.load(Ordering::Relaxed) {
                        let ev = (api_ev.wait_event)(h, 0.25);
                        if ev.is_null() {
                            continue;
                        }
                        let eid = (*ev).event_id;
                        if eid == MPV_EVENT_NONE {
                            continue;
                        }
                        if eid == MPV_EVENT_SHUTDOWN {
                            break;
                        }
                if eid == MPV_EVENT_FILE_LOADED {
                    if autoplay_ev.swap(false, Ordering::Relaxed) {
                        eof_ev.store(false, Ordering::Relaxed);
                        play_ev.store(true, Ordering::Relaxed);
                        if let (Ok(ck), Ok(cv)) = (CString::new("pause"), CString::new("no")) {
                            unsafe {
                                (api_ev.set_property_string)(h, ck.as_ptr(), cv.as_ptr());
                            }
                        }
                    }
                }
                if eid == MPV_EVENT_END_FILE {
                    let data = (*ev).data;
                        if !data.is_null() {
                            let reason = (*(data as *const MpvEventEndFile)).reason;
                            match reason {
                                0 => {
                                    eof_ev.store(true, Ordering::Relaxed);
                                    play_ev.store(false, Ordering::Relaxed);
                                }
                                4 => {
                                    play_ev.store(false, Ordering::Relaxed);
                                }
                                2 | 5 => {}
                                _ => {}
                            }
                        }
                        }
                    }
                })
                .ok();

            Ok(Self {
                api,
                handle,
                event_stop,
                eof_flag,
                playing_flag,
            autoplay_pending,
            })
        }
    }

    fn set_prop_str(&self, key: &str, val: &str) {
        if let (Ok(ck), Ok(cv)) = (CString::new(key), CString::new(val)) {
            unsafe {
                (self.api.set_property_string)(self.handle, ck.as_ptr(), cv.as_ptr());
            }
        }
    }

    fn set_prop_double(&self, key: &str, mut val: f64) {
        if let Ok(ck) = CString::new(key) {
            unsafe {
                (self.api.set_property)(
                    self.handle,
                    ck.as_ptr(),
                    MPV_FORMAT_DOUBLE,
                    (&mut val as *mut f64).cast::<c_void>(),
                );
            }
        }
    }

    fn set_prop_flag(&self, key: &str, val: bool) {
        if let Ok(ck) = CString::new(key) {
            let mut flag: c_int = if val { 1 } else { 0 };
            unsafe {
                (self.api.set_property)(
                    self.handle,
                    ck.as_ptr(),
                    MPV_FORMAT_FLAG,
                    (&mut flag as *mut c_int).cast::<c_void>(),
                );
            }
        }
    }

    fn set_prop_i64(&self, key: &str, mut val: i64) {
        if let Ok(ck) = CString::new(key) {
            unsafe {
                (self.api.set_property)(
                    self.handle,
                    ck.as_ptr(),
                    MPV_FORMAT_INT64,
                    (&mut val as *mut i64).cast::<c_void>(),
                );
            }
        }
    }

    fn get_prop_double(&self, key: &str) -> Option<f64> {
        let ck = CString::new(key).ok()?;
        let mut out: c_double = 0.0;
        let rc = unsafe {
            (self.api.get_property)(
                self.handle,
                ck.as_ptr(),
                MPV_FORMAT_DOUBLE,
                (&mut out as *mut c_double).cast::<c_void>(),
            )
        };
        if rc >= 0 {
            Some(out)
        } else {
            None
        }
    }

    fn get_prop_i64(&self, key: &str) -> Option<i64> {
        let ck = CString::new(key).ok()?;
        let mut out: i64 = 0;
        let rc = unsafe {
            (self.api.get_property)(
                self.handle,
                ck.as_ptr(),
                MPV_FORMAT_INT64,
                (&mut out as *mut i64).cast::<c_void>(),
            )
        };
        if rc >= 0 {
            Some(out)
        } else {
            None
        }
    }

    fn get_prop_flag(&self, key: &str) -> Option<bool> {
        let ck = CString::new(key).ok()?;
        let mut out: c_int = 0;
        let rc = unsafe {
            (self.api.get_property)(
                self.handle,
                ck.as_ptr(),
                MPV_FORMAT_FLAG,
                (&mut out as *mut c_int).cast::<c_void>(),
            )
        };
        if rc >= 0 {
            Some(out != 0)
        } else {
            None
        }
    }

    fn get_prop_string(&self, key: &str) -> Option<String> {
        let ck = CString::new(key).ok()?;
        unsafe {
            let ptr = (self.api.get_property_string)(self.handle, ck.as_ptr());
            if ptr.is_null() {
                return None;
            }
            let s = CStr::from_ptr(ptr).to_string_lossy().into_owned();
            (self.api.free)(ptr.cast::<c_void>());
            Some(s)
        }
    }

    fn run_command(&self, args: &[&str]) -> Result<()> {
        let cstrings: Vec<CString> = args
            .iter()
            .map(|a| CString::new(*a).unwrap_or_else(|_| CString::new("").unwrap()))
            .collect();
        let mut ptrs: Vec<*const c_char> = cstrings.iter().map(|c| c.as_ptr()).collect();
        ptrs.push(std::ptr::null());
        let rc = unsafe { (self.api.command)(self.handle, ptrs.as_mut_ptr()) };
        if rc < 0 {
            Err(anyhow!("mpv_command {:?} 失败，错误码: {}", args.first(), rc))
        } else {
            Ok(())
        }
    }
}

impl Drop for RawMpvInstance {
    fn drop(&mut self) {
        self.event_stop.store(true, Ordering::Relaxed);
        unsafe {
            (self.api.terminate_destroy)(self.handle);
        }
    }
}

#[cfg(windows)]
fn emit_throttled_mousemove(_lparam: LPARAM) {
  let mut pt = POINT { x: 0, y: 0 };
    if unsafe { GetCursorPos(&mut pt) } == 0 { return; }
    let packed = (pt.x & 0xFFFF) | ((pt.y & 0xFFFF) << 16);
    let prev_xy = LAST_MOUSEMOVE_XY.load(Ordering::Relaxed);
    if prev_xy == 0 { LAST_MOUSEMOVE_XY.store(packed, Ordering::Relaxed); return; }
    let prev_x = (prev_xy & 0xFFFF) as i16 as i32;
    let prev_y = ((prev_xy >> 16) & 0xFFFF) as i16 as i32;
    if (pt.x - prev_x).abs() < 4 && (pt.y - prev_y).abs() < 4 { return; }
    LAST_MOUSEMOVE_XY.store(packed, Ordering::Relaxed);

    let now_ms = std::time::SystemTime::now()
        .duration_since(std::time::UNIX_EPOCH)
        .map(|d| d.as_millis() as u64)
        .unwrap_or(0);
    let prev = LAST_MOUSEMOVE_MS.load(Ordering::Relaxed);
    if now_ms.saturating_sub(prev) < 150 {
        return;
    }
    LAST_MOUSEMOVE_MS.store(now_ms, Ordering::Relaxed);
    if let Some(app) = MPV_EVENT_APP.get() {
        let _ = app.emit("mpv-canvas-mousemove", ());
    }
}

#[cfg(windows)]
const TRANSPORT_W: i32 = 260;
#[cfg(windows)]
const TRANSPORT_H: i32 = 88;
#[cfg(windows)]
const TRANSPORT_KEY_COLOR: u32 = 0x00030201; // RGB(1, 2, 3)

#[cfg(windows)]
const TRANSPORT_CIRCLES: [(i32, i32, i32); 3] = [
    (38, 44, 28),  // 上一集
    (130, 44, 38), // 暂停 / 播放
    (222, 44, 28), // 下一集
];

#[cfg(windows)]
fn hit_test_transport(x: i32, y: i32) -> i32 {
    for (idx, &(cx, cy, r)) in TRANSPORT_CIRCLES.iter().enumerate() {
        let dx = x - cx;
        let dy = y - cy;
        if dx * dx + dy * dy <= r * r {
            return idx as i32;
        }
    }
    -1
}

#[cfg(windows)]
pub fn set_transport_paused_state(paused: bool) {
    let prev = TRANSPORT_PAUSED.swap(paused, Ordering::Relaxed);
    if prev != paused {
        let overlay = TRANSPORT_OVERLAY_HWND.load(Ordering::Relaxed);
        if overlay != 0 {
            unsafe {
                InvalidateRect(overlay as HWND, std::ptr::null(), 0);
            }
        }
    }
}

#[cfg(windows)]
unsafe extern "system" fn mpv_transport_wnd_proc(
    hwnd: HWND,
    msg: u32,
    wparam: WPARAM,
    lparam: LPARAM,
) -> LRESULT {
    match msg {
        0x0021 => return 3, // WM_MOUSEACTIVATE -> MA_NOACTIVATE
        WM_SETCURSOR => {
            let hover = TRANSPORT_HOVER_IDX.load(Ordering::Relaxed);
            let cur = LoadCursorW(std::ptr::null_mut(), if hover >= 0 { IDC_HAND } else { IDC_ARROW });
            if !cur.is_null() {
                SetCursor(cur);
            }
            return 1;
        }
        0x0084 => {
            let mut pt = POINT { x: (lparam & 0xFFFF) as i16 as i32, y: ((lparam >> 16) & 0xFFFF) as i16 as i32 };
            ScreenToClient(hwnd, &mut pt);
            return if hit_test_transport(pt.x, pt.y) < 0 { -1 } else { 1 };
        }
        WM_MOUSEMOVE => {
            let x = (lparam & 0xFFFF) as i16 as i32;
            let y = ((lparam >> 16) & 0xFFFF) as i16 as i32;
            let idx = hit_test_transport(x, y);
            if TRANSPORT_HOVER_IDX.swap(idx, Ordering::Relaxed) != idx {
                InvalidateRect(hwnd, std::ptr::null(), 0);
            }
            emit_throttled_mousemove(lparam);
            return 0;
        }
        0x02A3 => {
            // WM_MOUSELEAVE
            if TRANSPORT_HOVER_IDX.swap(-1, Ordering::Relaxed) != -1 {
                InvalidateRect(hwnd, std::ptr::null(), 0);
            }
            return 0;
        }
        WM_LBUTTONDOWN => {
            let x = (lparam & 0xFFFF) as i16 as i32;
            let y = ((lparam >> 16) & 0xFFFF) as i16 as i32;
            let idx = hit_test_transport(x, y);
            if let Some(app) = MPV_EVENT_APP.get() {
                match idx {
                    0 => { let _ = app.emit("mpv-transport-click", "prev"); }
                    1 => { let _ = app.emit("mpv-transport-click", "toggle"); }
                    2 => { let _ = app.emit("mpv-transport-click", "next"); }
                    _ => { let _ = app.emit("mpv-canvas-click", ()); }
                }
            }
            return 0;
        }
        0x020A => {
            let delta = ((wparam >> 16) & 0xFFFF) as i16;
            if delta != 0 {
                if let Some(app) = MPV_EVENT_APP.get() {
                    let _ = app.emit("mpv-canvas-wheel", if delta > 0 { 1i32 } else { -1i32 });
                }
            }
            return 0;
        }
        0x0100 => {
            if let Some(app) = MPV_EVENT_APP.get() {
                let _ = app.emit("mpv-canvas-keydown", wparam as u32);
            }
            return 0;
        }
        0x0101 => {
            if let Some(app) = MPV_EVENT_APP.get() {
                let _ = app.emit("mpv-canvas-keyup", wparam as u32);
            }
            return 0;
        }
        WM_PAINT => {
            let mut ps: PAINTSTRUCT = std::mem::zeroed();
            let hdc = BeginPaint(hwnd, &mut ps);
            if !hdc.is_null() {
                let full_rect = RECT {
                    left: 0,
                    top: 0,
                    right: TRANSPORT_W,
                    bottom: TRANSPORT_H,
                };
                let key_brush = CreateSolidBrush(TRANSPORT_KEY_COLOR);
                FillRect(hdc, &full_rect, key_brush);
                DeleteObject(key_brush as _);

                let null_pen = GetStockObject(NULL_PEN as i32);
                let old_pen = SelectObject(hdc, null_pen);
                let white_brush = CreateSolidBrush(0x00FFFFFF);
                let hover = TRANSPORT_HOVER_IDX.load(Ordering::Relaxed);
                let paused = TRANSPORT_PAUSED.load(Ordering::Relaxed);

                for (i, &(cx, cy, r)) in TRANSPORT_CIRCLES.iter().enumerate() {
                    let is_hover = hover == i as i32;
                    let circle_color = match (i, is_hover) {
                        (1, true) => 0x0042342C,
                        (1, false) => 0x00201814,
                        (_, true) => 0x00463830,
                        (_, false) => 0x00241C18,
                    };
                    let circle_brush = CreateSolidBrush(circle_color);
                    let old_brush = SelectObject(hdc, circle_brush as _);
                    Ellipse(hdc, cx - r, cy - r, cx + r, cy + r);

                    SelectObject(hdc, white_brush as _);
                    match i {
                        0 => {
                            RoundRect(hdc, cx - 10, cy - 9, cx - 6, cy + 9, 2, 2);
                            let pts = [
                                POINT { x: cx - 5, y: cy },
                                POINT { x: cx + 9, y: cy - 9 },
                                POINT { x: cx + 9, y: cy + 9 },
                            ];
                            Polygon(hdc, pts.as_ptr(), pts.len() as i32);
                        }
                        1 => {
                            if paused {
                                let pts = [
                                    POINT { x: cx - 8, y: cy - 13 },
                                    POINT { x: cx - 8, y: cy + 13 },
                                    POINT { x: cx + 14, y: cy },
                                ];
                                Polygon(hdc, pts.as_ptr(), pts.len() as i32);
                            } else {
                                RoundRect(hdc, cx - 11, cy - 13, cx - 4, cy + 13, 4, 4);
                                RoundRect(hdc, cx + 4, cy - 13, cx + 11, cy + 13, 4, 4);
                            }
                        }
                        _ => {
                            let pts = [
                                POINT { x: cx - 9, y: cy - 9 },
                                POINT { x: cx - 9, y: cy + 9 },
                                POINT { x: cx + 5, y: cy },
                            ];
                            Polygon(hdc, pts.as_ptr(), pts.len() as i32);
                            RoundRect(hdc, cx + 6, cy - 9, cx + 10, cy + 9, 2, 2);
                        }
                    }

                    SelectObject(hdc, old_brush);
                    DeleteObject(circle_brush as _);
                }

                SelectObject(hdc, old_pen);
                DeleteObject(white_brush as _);
                EndPaint(hwnd, &ps);
            }
            return 0;
        }
        _ => {}
    }
    DefWindowProcW(hwnd, msg, wparam, lparam)
}

#[cfg(windows)]
unsafe fn ensure_transport_overlay_hwnd(owner: HWND) -> HWND {
    let existing = TRANSPORT_OVERLAY_HWND.load(Ordering::Relaxed);
    if existing != 0 {
        return existing as HWND;
    }
    let hinstance = GetModuleHandleW(std::ptr::null());
    let class_name: Vec<u16> = "SolisReelMpvTransportClass\0".encode_utf16().collect();
    let wc = WNDCLASSW {
        style: CS_DBLCLKS,
        lpfnWndProc: Some(mpv_transport_wnd_proc),
        cbClsExtra: 0,
        cbWndExtra: 0,
        hInstance: hinstance,
        hIcon: std::ptr::null_mut(),
        hCursor: LoadCursorW(std::ptr::null_mut(), IDC_ARROW),
        hbrBackground: std::ptr::null_mut(),
        lpszMenuName: std::ptr::null(),
        lpszClassName: class_name.as_ptr(),
    };
    RegisterClassW(&wc);
    let hwnd = CreateWindowExW(
        WS_EX_LAYERED | WS_EX_TOOLWINDOW | WS_EX_NOACTIVATE,
        class_name.as_ptr(),
        std::ptr::null(),
        WS_POPUP | WS_CLIPSIBLINGS,
        0,
        0,
        TRANSPORT_W,
        TRANSPORT_H,
        owner,
        std::ptr::null_mut(),
        hinstance,
        std::ptr::null(),
    );
    if !hwnd.is_null() {
        SetLayeredWindowAttributes(hwnd, TRANSPORT_KEY_COLOR, 190, LWA_COLORKEY | LWA_ALPHA);
        ShowWindow(hwnd, SW_HIDE);
        TRANSPORT_OVERLAY_HWND.store(hwnd as isize, Ordering::Relaxed);
    }
    hwnd
}

#[cfg(windows)]
unsafe fn apply_canvas_cursor_state(
    target: HWND,
    screen_x: i32,
    screen_y: i32,
    w: i32,
    h: i32,
    visible: bool,
    hide_cursor: bool,
    prev_hidden: bool,
) {
    let mut pt = POINT { x: 0, y: 0 };
    let has_pt = GetCursorPos(&mut pt) != 0;
    if hide_cursor && !prev_hidden && has_pt {
        let packed = (pt.x & 0xFFFF) | ((pt.y & 0xFFFF) << 16);
        LAST_MOUSEMOVE_XY.store(packed, Ordering::Relaxed);
    }
    let in_canvas = has_pt
        && visible
        && w > 0
        && h > 0
        && pt.x >= screen_x
        && pt.x < screen_x + w
        && pt.y >= screen_y
        && pt.y < screen_y + h;

    if hide_cursor && in_canvas {
        SetCursor(std::ptr::null_mut());
        let child = GetWindow(target, GW_CHILD);
        if !child.is_null() {
            let lparam = (1 | ((WM_MOUSEMOVE as isize) << 16)) as LPARAM;
            SendMessageTimeoutW(
                child,
                WM_SETCURSOR,
                child as WPARAM,
                lparam,
                SMTO_ABORTIFHUNG,
                50,
                std::ptr::null_mut(),
            );
        }
    } else if !hide_cursor && prev_hidden && (in_canvas || visible) {
        let cur = LoadCursorW(std::ptr::null_mut(), IDC_ARROW);
        if !cur.is_null() {
            SetCursor(cur);
        }
        let child = GetWindow(target, GW_CHILD);
        if !child.is_null() {
            let lparam = (1 | ((WM_MOUSEMOVE as isize) << 16)) as LPARAM;
            SendMessageTimeoutW(
                child,
                WM_SETCURSOR,
                child as WPARAM,
                lparam,
                SMTO_ABORTIFHUNG,
                50,
                std::ptr::null_mut(),
            );
        }
    }
}

/// Win32 原生嵌入式子窗口（捕获单击唤醒/隐藏播控栏及双击全屏）
#[cfg(windows)]
unsafe extern "system" fn mpv_child_wnd_proc(
    hwnd: HWND,
    msg: u32,
    wparam: WPARAM,
    lparam: LPARAM,
) -> LRESULT {
    match msg {
        WM_SETCURSOR => {
            if (lparam & 0xFFFF) == 1 {
                if CANVAS_CURSOR_HIDDEN.load(Ordering::Relaxed) {
                    SetCursor(std::ptr::null_mut());
                } else {
                    let cur = LoadCursorW(std::ptr::null_mut(), IDC_ARROW);
                    if !cur.is_null() {
                        SetCursor(cur);
                    }
                }
                return 1;
            }
        }
        WM_MOUSEMOVE => {
            emit_throttled_mousemove(lparam);
        }
        WM_LBUTTONDOWN => {
            if let Some(app) = MPV_EVENT_APP.get() {
                let _ = app.emit("mpv-canvas-click", ());
            }
            return 0;
        }
        WM_PARENTNOTIFY => {
            if (wparam & 0xFFFF) as u32 == WM_LBUTTONDOWN {
                if let Some(app) = MPV_EVENT_APP.get() {
                    let _ = app.emit("mpv-canvas-click", ());
                }
            }
        }
        WM_LBUTTONDBLCLK => {
            if let Some(app) = MPV_EVENT_APP.get() {
                let _ = app.emit("mpv-canvas-dblclick", ());
            }
            return 0;
        }
        0x0021 => {
            // WM_MOUSEACTIVATE: 返回 MA_NOACTIVATE，避免点击视频区抢走 WebView2 键盘焦点
            return 3;
        }
        0x0100 => {
            // WM_KEYDOWN: 若原生视频子窗口意外持有焦点，透传按键虚拟码给前端快捷键
            if let Some(app) = MPV_EVENT_APP.get() {
                let _ = app.emit("mpv-canvas-keydown", wparam as u32);
            }
            return 0;
        }
        0x0101 => {
            // WM_KEYUP: 透传松开虚拟码（如右方向键长按 2.0x 倍速释放）
            if let Some(app) = MPV_EVENT_APP.get() {
                let _ = app.emit("mpv-canvas-keyup", wparam as u32);
            }
            return 0;
        }
        0x020A => {
            // WM_MOUSEWHEEL: 高 16 位为滚轮增量（正值向上加音量，负值向下减音量）
            let delta = ((wparam >> 16) & 0xFFFF) as i16;
            if delta != 0 {
                if let Some(app) = MPV_EVENT_APP.get() {
                    let _ = app.emit("mpv-canvas-wheel", if delta > 0 { 1i32 } else { -1i32 });
                }
            }
            return 0;
        }
        _ => {}
    }
    DefWindowProcW(hwnd, msg, wparam, lparam)
}

#[cfg(windows)]
pub fn create_embedded_child_hwnd(parent_hwnd: isize) -> Result<isize> {
    unsafe {
        EMBEDDED_OWNER_HWND.store(parent_hwnd, Ordering::Relaxed);
        let hinstance = GetModuleHandleW(std::ptr::null());
        let class_name: Vec<u16> = "SolisReelMpvHostClass\0".encode_utf16().collect();
        let wc = WNDCLASSW {
            style: CS_DBLCLKS,
            lpfnWndProc: Some(mpv_child_wnd_proc),
            cbClsExtra: 0,
            cbWndExtra: 0,
            hInstance: hinstance,
            hIcon: std::ptr::null_mut(),
            hCursor: LoadCursorW(std::ptr::null_mut(), IDC_ARROW),
            hbrBackground: GetStockObject(BLACK_BRUSH as i32),
            lpszMenuName: std::ptr::null(),
            lpszClassName: class_name.as_ptr(),
        };
        RegisterClassW(&wc);

        // 使用归属于主窗口的 WS_POPUP 无边框顶层窗口（而非 WS_CHILD），
        // 彻底避免被 Windows 11 WebView2 DirectComposition 视觉树遮挡导致“有声音无画面”，
        // 同时完整保留 vo=gpu-next + d3d11 DXGI Flip-Model 10-bit HDR 240Hz 硬件渲染。
        let hwnd = CreateWindowExW(
            WS_EX_NOACTIVATE | WS_EX_TOOLWINDOW,
            class_name.as_ptr(),
            std::ptr::null(),
            WS_POPUP | WS_CLIPSIBLINGS | WS_CLIPCHILDREN,
            0,
            0,
            1,
            1,
            parent_hwnd as HWND,
            std::ptr::null_mut(),
            hinstance,
            std::ptr::null(),
        );
        if hwnd.is_null() {
            return Err(anyhow!("创建嵌入式 mpv 归属窗口失败"));
        }
        ShowWindow(hwnd, SW_HIDE);
        Ok(hwnd as isize)
    }
}

#[cfg(windows)]
pub fn update_child_hwnd_rect(
    hwnd: isize,
    x: i32,
    y: i32,
    w: i32,
    h: i32,
    visible: bool,
    hud_visible: bool,
) {
    if hwnd == 0 {
        return;
    }
    let rect_lock = LAST_VIEWPORT_RECT.get_or_init(|| Mutex::new((0, 0, 0, 0, false, false)));
    if let Ok(mut guard) = rect_lock.lock() {
        *guard = (x, y, w, h, visible, hud_visible);
    }
    unsafe {
        let target = hwnd as HWND;
        let owner = EMBEDDED_OWNER_HWND.load(Ordering::Relaxed) as HWND;
        let showing_canvas = visible && w > 0 && h > 0 && !owner.is_null() && IsIconic(owner) == 0;
        let hide_cursor = showing_canvas && !hud_visible;
        let prev_hidden = CANVAS_CURSOR_HIDDEN.swap(hide_cursor, Ordering::Relaxed);
        if showing_canvas {
            let mut pt = POINT { x, y };
            ClientToScreen(owner, &mut pt);
            ShowWindowAsync(target, SW_SHOWNA);
            SetWindowPos(
                target,
                HWND_TOP,
                pt.x,
                pt.y,
                w,
                h,
                SWP_NOACTIVATE | SWP_SHOWWINDOW | SWP_NOCOPYBITS | SWP_ASYNCWINDOWPOS,
            );
            let overlay = ensure_transport_overlay_hwnd(owner);
            if !overlay.is_null() {
                if hud_visible && w >= TRANSPORT_W + 24 && h >= TRANSPORT_H + 40 {
                    let cx = pt.x + (w - TRANSPORT_W) / 2;
                    let cy = pt.y + (h - TRANSPORT_H) / 2;
                    ShowWindowAsync(overlay, SW_SHOWNA);
                    SetWindowPos(
                        overlay,
                        HWND_TOP,
                        cx,
                        cy,
                        TRANSPORT_W,
                        TRANSPORT_H,
                        SWP_NOACTIVATE | SWP_SHOWWINDOW | SWP_ASYNCWINDOWPOS,
                    );
                    InvalidateRect(overlay, std::ptr::null(), 0);
                } else {
                    ShowWindowAsync(overlay, SW_HIDE);
                }
            }
            apply_canvas_cursor_state(target, pt.x, pt.y, w, h, true, hide_cursor, prev_hidden);
        } else {
            ShowWindowAsync(target, SW_HIDE);
            let overlay = TRANSPORT_OVERLAY_HWND.load(Ordering::Relaxed);
            if overlay != 0 {
                ShowWindowAsync(overlay as HWND, SW_HIDE);
            }
            apply_canvas_cursor_state(target, 0, 0, 0, 0, false, false, prev_hidden);
        }
    }
}

#[cfg(windows)]
pub fn sync_embedded_position(hwnd: isize) {
    if hwnd == 0 {
        return;
    }
    let rect = LAST_VIEWPORT_RECT
        .get()
        .and_then(|m| m.lock().ok().map(|g| *g));
    if let Some((x, y, w, h, visible, hud_visible)) = rect {
        update_child_hwnd_rect(hwnd, x, y, w, h, visible, hud_visible);
    }
}

#[cfg(windows)]
pub fn destroy_child_hwnd(hwnd: isize) {
    CANVAS_CURSOR_HIDDEN.store(false, Ordering::Relaxed);
    if hwnd != 0 {
        unsafe {
            DestroyWindow(hwnd as HWND);
        }
    }
}

/// 播放器宿主管家（支持热加载 libmpv-2.dll、嵌入式 HWND / 独立窗口切换、实时画质调优）
pub struct MpvHost {
    inner: Mutex<MpvHostInner>,
}

struct MpvHostInner {
    api: Option<Arc<MpvApi>>,
    dll_path: Option<PathBuf>,
    instance: Option<RawMpvInstance>,
    embedded_hwnd: Option<isize>,
    settings: AppSettings,
    last_error: Option<String>,
}

impl MpvHost {
    pub fn new(settings: AppSettings, embedded_hwnd: Option<isize>) -> Self {
        let mut inner = MpvHostInner {
            api: None,
            dll_path: None,
            instance: None,
            embedded_hwnd,
            settings,
            last_error: None,
        };
        let _ = inner.try_load_and_init();
        Self {
            inner: Mutex::new(inner),
        }
    }

    pub fn expected_dll_dir() -> PathBuf {
        std::env::current_exe()
            .ok()
            .and_then(|p| p.parent().map(|d| d.to_path_buf()))
            .unwrap_or_else(|| std::env::current_dir().unwrap_or_else(|_| PathBuf::from(".")))
    }

    pub fn find_dll_candidates() -> Vec<PathBuf> {
        let mut out = Vec::new();
        if let Ok(exe) = std::env::current_exe() {
            if let Some(dir) = exe.parent() {
                out.push(dir.join("libmpv-2.dll"));
                out.push(dir.join("mpv-2.dll"));
            }
        }
        if let Ok(cwd) = std::env::current_dir() {
            out.push(cwd.join("libmpv-2.dll"));
        }
        if let Some(cfg) = dirs::config_dir() {
            out.push(cfg.join("SolisReel").join("libmpv-2.dll"));
        }
        out
    }

    pub fn status(&self) -> EngineStatus {
        let guard = self.inner.lock().unwrap();
        let loaded = guard.instance.is_some();
        let expected_dir = Self::expected_dll_dir().display().to_string();
        let message = if loaded {
            format!(
                "libmpv 已就绪 ({})",
                if guard.settings.player_window_mode == "standalone" {
                    "独立原生窗口"
                } else {
                    "主窗口原生内嵌"
                }
            )
        } else if let Some(err) = &guard.last_error {
            err.clone()
        } else {
            format!(
                "未检测到 libmpv-2.dll，请将它放置在 {} 或点击「一键下载引擎」自动安装",
                expected_dir
            )
        };

        EngineStatus {
            loaded,
            dll_path: guard.dll_path.as_ref().map(|p| p.display().to_string()),
            expected_dir,
            window_mode: guard.settings.player_window_mode.clone(),
            hwdec: guard.settings.hwdec.clone(),
            interpolation_240hz: guard.settings.interpolation_240hz,
            message,
        }
    }

    pub fn reload(&self, new_settings: Option<AppSettings>) -> Result<EngineStatus> {
        {
            let mut guard = self.inner.lock().unwrap();
            if let Some(s) = new_settings {
                guard.settings = s;
            }
            guard.instance = None;
            guard.try_load_and_init()?;
        }
        Ok(self.status())
    }

    pub fn set_embedded_hwnd(&self, hwnd: isize) {
        let mut guard = self.inner.lock().unwrap();
        guard.embedded_hwnd = Some(hwnd);
        if guard.settings.player_window_mode != "standalone" {
            guard.instance = None;
            let _ = guard.try_load_and_init();
        } else if guard.instance.is_none() {
            let _ = guard.try_load_and_init();
        }
    }

    pub fn set_viewport(&self, x: i32, y: i32, w: i32, h: i32, visible: bool, hud_visible: bool) {
        let guard = self.inner.lock().unwrap();
        if guard.settings.player_window_mode == "standalone" {
            #[cfg(windows)]
            if let Some(hwnd) = guard.embedded_hwnd {
                update_child_hwnd_rect(hwnd, 0, 0, 1, 1, false, false);
            }
            return;
        }
        #[cfg(windows)]
        {
            let hide_cursor = visible && w > 0 && h > 0 && !hud_visible;
            if hide_cursor != CANVAS_CURSOR_HIDDEN.load(Ordering::Relaxed) {
                if let Some(inst) = guard.instance.as_ref() {
                    inst.set_prop_str("cursor-autohide", if hide_cursor { "always" } else { "no" });
                }
            }
            if let Some(hwnd) = guard.embedded_hwnd {
                update_child_hwnd_rect(hwnd, x, y, w, h, visible, hud_visible);
            }
        }
    }

    pub fn load_media(
        &self,
        url: &str,
        start_pos_secs: f64,
        headers: &HashMap<String, String>,
    ) -> Result<()> {
        self.load_media_with_options(url, None, None, start_pos_secs, headers)
    }

    pub fn load_media_with_audio(
        &self,
        url: &str,
        audio_url: Option<&str>,
        start_pos_secs: f64,
        headers: &HashMap<String, String>,
    ) -> Result<()> {
        self.load_media_with_options(url, audio_url, None, start_pos_secs, headers)
    }

    pub fn load_media_with_options(
        &self,
        url: &str,
        audio_url: Option<&str>,
        decryption_key: Option<&str>,
        start_pos_secs: f64,
        headers: &HashMap<String, String>,
    ) -> Result<()> {
        let mut guard = self.inner.lock().unwrap();
        if guard.instance.is_none() {
            guard.try_load_and_init()?;
        }
        let settings = guard.settings.clone();
        let inst = guard
            .instance
            .as_ref()
            .ok_or_else(|| anyhow!("libmpv 引擎尚未初始化"))?;

        let _ = inst.run_command(&["stop"]);
        inst.autoplay_pending.store(true, Ordering::Relaxed);
        inst.eof_flag.store(false, Ordering::Relaxed);
        inst.playing_flag.store(true, Ordering::Relaxed);

        // 自定义请求头（非中继直连时也支持透传 UA/Referer/Cookie，无指定时重置避免残留）
        let ua_val = headers
            .iter()
            .find(|(k, _)| k.eq_ignore_ascii_case("User-Agent"))
            .map(|(_, v)| v.trim())
            .filter(|v| !v.is_empty());
        if let Some(ua) = ua_val {
            inst.set_prop_str("user-agent", ua);
        } else {
            inst.set_prop_str("user-agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36");
        }
        let ref_val_opt = headers
            .iter()
            .find(|(k, _)| k.eq_ignore_ascii_case("Referer"))
            .map(|(_, v)| v.trim())
            .filter(|v| !v.is_empty());
        if let Some(ref_val) = ref_val_opt {
            inst.set_prop_str("referrer", ref_val);
        } else {
            inst.set_prop_str("referrer", "");
        }
        let extra_headers: Vec<String> = headers
            .iter()
            .filter(|(k, v)| {
                !k.eq_ignore_ascii_case("User-Agent")
                    && !k.eq_ignore_ascii_case("Referer")
                    && !v.trim().is_empty()
            })
            .map(|(k, v)| format!("{}: {}", k.trim(), v.trim()))
            .collect();
        let _ = inst.run_command(&["change-list", "http-header-fields", "clr", ""]);
        for hdr in &extra_headers {
            let _ = inst.run_command(&["change-list", "http-header-fields", "append", hdr]);
        }

        if start_pos_secs > 1.0 {
            inst.set_prop_str("start", &format!("{:.1}", start_pos_secs));
        } else {
            inst.set_prop_str("start", "none");
        }

        let url_lower = url.to_ascii_lowercase();
        let is_live_like = !url_lower.starts_with("http://127.0.0.1:")
            && (url_lower.contains(".m3u8")
                || url_lower.contains(".ts")
                || url_lower.contains(".flv")
                || url_lower.starts_with("rtmp://")
                || url_lower.starts_with("rtsp://")
                || url_lower.starts_with("rtp://")
                || url_lower.contains("/live/")
                || url_lower.contains("pltv"));
        if is_live_like {
            inst.set_prop_str("interpolation", "no");
            inst.set_prop_str("video-sync", "audio");
            inst.set_prop_str("deinterlace", "auto");
            inst.set_prop_str("hwdec", "auto-copy");
        } else {
            // 嵌入式 --wid 渲染下将 auto-safe 自动升级为 auto-copy，避免 D3D11VA 零拷贝导致 4K/10-bit 有声音无画面
            let effective_hwdec = match settings.hwdec.as_str() {
                "no" => "no",
                "d3d11va" if guard.embedded_hwnd.is_none() => "d3d11va",
                "d3d11va" | "auto-safe" | "auto-copy" => "auto-copy",
                _ => "auto-copy",
            };
            inst.set_prop_str("hwdec", effective_hwdec);
            if settings.interpolation_240hz {
                inst.set_prop_str("video-sync", "display-resample");
                inst.set_prop_str("interpolation", "yes");
            } else {
                inst.set_prop_str("interpolation", "no");
                inst.set_prop_str("video-sync", "audio");
            }
        }

        inst.set_prop_flag("pause", false);
        inst.set_prop_double("volume", settings.default_volume.clamp(0.0, 200.0));
        inst.set_prop_double("speed", settings.default_speed.clamp(0.25, 4.0));
        Self::apply_aspect_to_inst(inst, &settings.default_aspect_mode);
        if let Some(key) = decryption_key.map(str::trim).filter(|s| !s.is_empty()) {
            inst.set_prop_str("demuxer-lavf-o", &format!("extension_picky=0,decryption_key={key}"));
        } else {
            inst.set_prop_str("demuxer-lavf-o", "extension_picky=0");
        }
        let _ = inst.run_command(&["change-list", "audio-files", "clr", ""]);
        if let Some(audio) = audio_url.map(str::trim).filter(|s| !s.is_empty()) {
            let _ = inst.run_command(&["change-list", "audio-files", "append", audio]);
        }
        inst.run_command(&["loadfile", url, "replace"])?;
        inst.set_prop_flag("pause", false);
        if settings.prevent_sleep {
            set_windows_prevent_sleep(true);
        }
        Ok(())
    }

    pub fn stop(&self) {
        let guard = self.inner.lock().unwrap();
        if let Some(inst) = guard.instance.as_ref() {
            inst.playing_flag.store(false, Ordering::Relaxed);
            inst.eof_flag.store(false, Ordering::Relaxed);
            let _ = inst.run_command(&["stop"]);
        }
        set_windows_prevent_sleep(false);
    }

    pub fn toggle_pause(&self) -> Result<bool> {
        let guard = self.inner.lock().unwrap();
        let inst = guard
            .instance
            .as_ref()
            .ok_or_else(|| anyhow!("libmpv 未加载"))?;
        let paused = inst.get_prop_flag("pause").unwrap_or(false);
        let next = !paused;
        if next { inst.autoplay_pending.store(false, Ordering::Relaxed); }
        inst.set_prop_flag("pause", next);
        #[cfg(windows)]
        set_transport_paused_state(next);
        if guard.settings.prevent_sleep {
            set_windows_prevent_sleep(!next);
        }
        Ok(next)
    }

    pub fn set_pause(&self, paused: bool) -> Result<()> {
        let guard = self.inner.lock().unwrap();
        let inst = guard
            .instance
            .as_ref()
            .ok_or_else(|| anyhow!("libmpv 未加载"))?;
        if paused { inst.autoplay_pending.store(false, Ordering::Relaxed); }
        inst.set_prop_flag("pause", paused);
        #[cfg(windows)]
        set_transport_paused_state(paused);
        if guard.settings.prevent_sleep {
            set_windows_prevent_sleep(!paused);
        }
        Ok(())
    }

    pub fn seek_absolute(&self, secs: f64) -> Result<()> {
        let guard = self.inner.lock().unwrap();
        let inst = guard
            .instance
            .as_ref()
            .ok_or_else(|| anyhow!("libmpv 未加载"))?;
        inst.run_command(&["seek", &format!("{:.2}", secs.max(0.0)), "absolute"])
    }

    pub fn seek_relative(&self, delta_secs: f64) -> Result<()> {
        let guard = self.inner.lock().unwrap();
        let inst = guard
            .instance
            .as_ref()
            .ok_or_else(|| anyhow!("libmpv 未加载"))?;
        inst.run_command(&["seek", &format!("{:.2}", delta_secs), "relative"])
    }

    pub fn set_volume(&self, vol: f64) -> Result<f64> {
        let clamped = vol.clamp(0.0, 200.0);
        let mut guard = self.inner.lock().unwrap();
        guard.settings.default_volume = clamped;
        if let Some(inst) = guard.instance.as_ref() {
            inst.set_prop_double("volume", clamped);
        }
        Ok(clamped)
    }

    pub fn set_speed(&self, speed: f64) -> Result<f64> {
        let clamped = speed.clamp(0.25, 4.0);
        let mut guard = self.inner.lock().unwrap();
        guard.settings.default_speed = clamped;
        if let Some(inst) = guard.instance.as_ref() {
            inst.set_prop_double("speed", clamped);
        }
        Ok(clamped)
    }

    pub fn set_interpolation(&self, enabled: bool) -> Result<bool> {
        let mut guard = self.inner.lock().unwrap();
        guard.settings.interpolation_240hz = enabled;
        if let Some(inst) = guard.instance.as_ref() {
            if enabled {
                inst.set_prop_str("video-sync", "display-resample");
                inst.set_prop_str("interpolation", "yes");
                inst.set_prop_str("tscale", "oversample");
            } else {
                inst.set_prop_str("interpolation", "no");
                inst.set_prop_str("video-sync", "audio");
            }
        }
        Ok(enabled)
    }

    pub fn set_hwdec(&self, hwdec: &str) -> Result<String> {
        let mode = match hwdec {
            "auto-copy" | "d3d11va" | "no" | "auto-safe" => hwdec.to_string(),
            _ => "auto-copy".to_string(),
        };
        let mut guard = self.inner.lock().unwrap();
        guard.settings.hwdec = mode.clone();
        let applied = if mode == "auto-safe" { "auto-copy" } else { mode.as_str() };
        if let Some(inst) = guard.instance.as_ref() {
            inst.set_prop_str("hwdec", applied);
        }
        Ok(mode)
    }

    pub fn set_audio_track(&self, aid: i64) -> Result<()> {
        let guard = self.inner.lock().unwrap();
        let inst = guard
            .instance
            .as_ref()
            .ok_or_else(|| anyhow!("libmpv 未加载"))?;
        inst.set_prop_i64("aid", aid);
        Ok(())
    }

    pub fn set_subtitle_track(&self, sid: i64) -> Result<()> {
        let guard = self.inner.lock().unwrap();
        let inst = guard
            .instance
            .as_ref()
            .ok_or_else(|| anyhow!("libmpv 未加载"))?;
        if sid <= 0 {
            inst.set_prop_str("sid", "no");
        } else {
            inst.set_prop_i64("sid", sid);
        }
        Ok(())
    }

    fn apply_aspect_to_inst(inst: &RawMpvInstance, mode: &str) {
        match mode {
            "fill" => {
                inst.set_prop_str("keepaspect", "yes");
                inst.set_prop_str("video-aspect-override", "-1");
                inst.set_prop_double("panscan", 1.0);
            }
            "stretch" => {
                inst.set_prop_str("keepaspect", "no");
                inst.set_prop_str("video-aspect-override", "-1");
                inst.set_prop_double("panscan", 0.0);
            }
            "16:9" | "4:3" | "2.35:1" => {
                inst.set_prop_str("keepaspect", "yes");
                inst.set_prop_double("panscan", 0.0);
                inst.set_prop_str("video-aspect-override", mode);
            }
            _ => {
                inst.set_prop_str("keepaspect", "yes");
                inst.set_prop_double("panscan", 0.0);
                inst.set_prop_str("video-aspect-override", "-1");
            }
        }
    }

    pub fn set_aspect_mode(&self, mode: &str) -> Result<String> {
        let normalized = match mode {
            "fill" | "stretch" | "16:9" | "4:3" | "2.35:1" => mode.to_string(),
            _ => "auto".to_string(),
        };
        let mut guard = self.inner.lock().unwrap();
        guard.settings.default_aspect_mode = normalized.clone();
        if let Some(inst) = guard.instance.as_ref() {
            Self::apply_aspect_to_inst(inst, &normalized);
        }
        Ok(normalized)
    }

    pub fn add_external_subtitle(&self, path: &str) -> Result<()> {
        let trimmed = path.trim();
        if trimmed.is_empty() {
            return Err(anyhow!("字幕文件路径为空"));
        }
        let guard = self.inner.lock().unwrap();
        let inst = guard
            .instance
            .as_ref()
            .ok_or_else(|| anyhow!("libmpv 未加载"))?;
        inst.run_command(&["sub-add", trimmed, "select"])?;
        Ok(())
    }

    pub fn set_window_mode(&self, mode: &str) -> Result<EngineStatus> {
        let normalized = if mode == "standalone" {
            "standalone".to_string()
        } else {
            "embedded".to_string()
        };
        {
            let mut guard = self.inner.lock().unwrap();
            if guard.settings.player_window_mode != normalized {
                guard.settings.player_window_mode = normalized;
                guard.instance = None;
                let _ = guard.try_load_and_init();
            }
        }
        Ok(self.status())
    }

    pub fn apply_settings(&self, settings: &AppSettings) {
        let mut guard = self.inner.lock().unwrap();
        let mode_changed = guard.settings.player_window_mode != settings.player_window_mode;
        guard.settings = settings.clone();

        if mode_changed {
            guard.instance = None;
            let _ = guard.try_load_and_init();
            return;
        }

        if let Some(inst) = guard.instance.as_ref() {
            let effective_hwdec = match settings.hwdec.as_str() {
                "no" => "no",
                "d3d11va" if guard.embedded_hwnd.is_none() => "d3d11va",
                _ => "auto-copy",
            };
            inst.set_prop_str("hwdec", effective_hwdec);
            if settings.interpolation_240hz {
                inst.set_prop_str("video-sync", "display-resample");
                inst.set_prop_str("interpolation", "yes");
                inst.set_prop_str("tscale", "oversample");
            } else {
                inst.set_prop_str("interpolation", "no");
                inst.set_prop_str("video-sync", "audio");
            }
            inst.set_prop_str(
                "demuxer-max-bytes",
                &format!("{}MiB", settings.cache_max_mb.clamp(64, 1024)),
            );
            inst.set_prop_str(
                "demuxer-readahead-secs",
                &format!("{}", settings.readahead_secs.clamp(10, 300)),
            );
        }
    }

    pub fn read_telemetry(&self, speed_mbps: f64, prefetch_hits: u64, relay_active: bool) -> PlayerTelemetry {
        let guard = self.inner.lock().unwrap();
        let mut t = PlayerTelemetry {
            interpolation_240hz: guard.settings.interpolation_240hz,
            hwdec: guard.settings.hwdec.clone(),
            volume: guard.settings.default_volume,
            speed: guard.settings.default_speed,
            speed_mbps,
            prefetch_hits,
            relay_active,
            ..Default::default()
        };

        let Some(inst) = guard.instance.as_ref() else {
            return t;
        };

        let idle_active = inst.get_prop_flag("idle-active").unwrap_or(true);
        t.playing = !idle_active || inst.playing_flag.load(Ordering::Relaxed);
        t.paused = inst.get_prop_flag("pause").unwrap_or(false);
        t.eof = inst.eof_flag.load(Ordering::Relaxed)
            || inst.get_prop_flag("eof-reached").unwrap_or(false);
        t.time_pos = inst.get_prop_double("time-pos").unwrap_or(0.0).max(0.0);
        t.duration = inst.get_prop_double("duration").unwrap_or(0.0).max(0.0);
        t.video_width = inst.get_prop_i64("video-params/w").unwrap_or(0);
        t.video_height = inst.get_prop_i64("video-params/h").unwrap_or(0);
        t.video_codec = inst
            .get_prop_string("video-codec")
            .unwrap_or_default()
            .to_uppercase();
        t.estimated_vf_fps = inst
            .get_prop_double("estimated-vf-fps")
            .or_else(|| inst.get_prop_double("container-fps"))
            .unwrap_or(0.0);
        t.demuxer_cache_duration = inst
            .get_prop_double("demuxer-cache-duration")
            .unwrap_or(0.0);
        t.volume = inst.get_prop_double("volume").unwrap_or(t.volume);
        t.speed = inst.get_prop_double("speed").unwrap_or(t.speed);
        t.current_aid = inst.get_prop_i64("aid");
        t.current_sid = inst.get_prop_i64("sid");

        if let Some(track_json) = inst.get_prop_string("track-list") {
            if let Ok(arr) = serde_json::from_str::<Vec<serde_json::Value>>(&track_json) {
                for item in arr {
                    let kind = item
                        .get("type")
                        .and_then(|v| v.as_str())
                        .unwrap_or("")
                        .to_string();
                    let id = item.get("id").and_then(|v| v.as_i64()).unwrap_or(0);
                    let track = MediaTrack {
                        id,
                        track_type: kind.clone(),
                        title: item
                            .get("title")
                            .and_then(|v| v.as_str())
                            .unwrap_or("")
                            .to_string(),
                        lang: item
                            .get("lang")
                            .and_then(|v| v.as_str())
                            .unwrap_or("")
                            .to_string(),
                        codec: item
                            .get("codec")
                            .and_then(|v| v.as_str())
                            .unwrap_or("")
                            .to_string(),
                        selected: item
                            .get("selected")
                            .and_then(|v| v.as_bool())
                            .unwrap_or(false),
                    };
                    if kind == "audio" {
                        t.audio_tracks.push(track);
                    } else if kind == "sub" {
                        t.subtitle_tracks.push(track);
                    }
                }
            }
        }

        t
    }
}

impl MpvHostInner {
    fn try_load_and_init(&mut self) -> Result<()> {
        if self.api.is_none() {
            let mut found = None;
            for cand in MpvHost::find_dll_candidates() {
                if cand.exists() {
                    found = Some(cand);
                    break;
                }
            }
            let dll_path = match found {
                Some(p) => p,
                None => {
                    let msg = format!(
                        "未找到 libmpv-2.dll（请放入 {} 或点击一键自动下载）",
                        MpvHost::expected_dll_dir().display()
                    );
                    self.last_error = Some(msg.clone());
                    return Err(anyhow!(msg));
                }
            };

            let api = unsafe { MpvApi::load_from(&dll_path) }.map_err(|e| {
                let raw = e.to_string();
                let hint = if raw.contains("126") || raw.contains("找不到指定的模块") {
                    "（可能缺少 vulkan-1.dll 或 VC++ 运行库，请确认程序目录完整解压）"
                       } else {
                    ""
                   };
                let msg = format!("加载 {} 失败: {}{}", dll_path.display(), raw, hint);
                self.last_error = Some(msg.clone());
                anyhow!(msg)
            })?;
            self.api = Some(Arc::new(api));
            self.dll_path = Some(dll_path);
        }

        let api = self.api.as_ref().unwrap().clone();
        let inst = RawMpvInstance::create_and_init(api, &self.settings, self.embedded_hwnd)
            .map_err(|e| {
                self.last_error = Some(e.to_string());
                e
            })?;
        self.instance = Some(inst);
        self.last_error = None;
        Ok(())
    }
}

/// 从 shinchiro/mpv-winbuild-cmake 最新 Release 自动下载并解压 libmpv-2.dll 到运行目录
pub async fn download_latest_libmpv<F>(target_dir: &Path, mut on_progress: F) -> Result<PathBuf>
where
    F: FnMut(DownloadProgress),
{
    tokio::fs::create_dir_all(target_dir).await?;
    on_progress(DownloadProgress {
        stage: "query".into(),
        percent: 5.0,
        message: "正在查询 shinchiro/mpv-winbuild-cmake 最新版本...".into(),
    });

    let client = reqwest::Client::builder()
        .user_agent("SolisReel/0.1")
        .connect_timeout(std::time::Duration::from_secs(12))
        .build()?;

    let release: serde_json::Value = tokio::time::timeout(
        std::time::Duration::from_secs(15),
        async {
            client
                .get("https://api.github.com/repos/shinchiro/mpv-winbuild-cmake/releases/latest")
                .send()
                .await?
                .json::<serde_json::Value>()
                .await
        },
    )
    .await
    .map_err(|_| anyhow!("查询 GitHub Release 超时，请检查网络或手动放入 libmpv-2.dll"))??;

    let assets = release
        .get("assets")
        .and_then(|v| v.as_array())
        .ok_or_else(|| anyhow!("GitHub Release 未包含 assets 列表"))?;

    let asset = assets
        .iter()
        .find(|a| {
            let name = a.get("name").and_then(|v| v.as_str()).unwrap_or("");
            name.starts_with("mpv-dev-x86_64-")
                && !name.contains("-v3-")
                && name.ends_with(".7z")
        })
        .ok_or_else(|| anyhow!("未找到 mpv-dev-x86_64-*.7z 安装包"))?;

    let asset_name = asset
        .get("name")
        .and_then(|v| v.as_str())
        .unwrap_or("mpv-dev-x86_64.7z");
    let raw_download_url = asset
        .get("browser_download_url")
        .and_then(|v| v.as_str())
        .ok_or_else(|| anyhow!("缺少下载地址"))?;

    on_progress(DownloadProgress {
        stage: "download".into(),
        percent: 10.0,
        message: format!("正在连接镜像下载 {} ...", asset_name),
    });

    let sep: String = [':', '/', '/'].into_iter().collect();
    let mirror_prefixes = vec![
        format!("https{sep}{}/", ["ghfast", "top"].join(".")),
        format!("https{sep}{}/", ["gh-proxy", "com"].join(".")),
        format!("https{sep}{}/", ["hk", "gh-proxy", "com"].join(".")),
        format!("https{sep}{}/", ["ghproxy", "net"].join(".")),
        String::new(),
    ];

    let mut chosen_resp = None;
    let mut last_err = String::from("连接超时");
    for prefix in mirror_prefixes {
        let try_url = format!("{prefix}{raw_download_url}");
        match tokio::time::timeout(std::time::Duration::from_secs(15), client.get(&try_url).send()).await {
            Ok(Ok(r)) if r.status().is_success() => {
                chosen_resp = Some(r);
                break;
            }
            Ok(Ok(r)) => last_err = format!("HTTP {}", r.status()),
            Ok(Err(e)) => last_err = e.to_string(),
            Err(_) => last_err = "连接超时".to_string(),
        }
    }
    let resp = chosen_resp.ok_or_else(|| anyhow!("下载 {} 失败：{}", asset_name, last_err))?;

    let total = resp.content_length().unwrap_or(32 * 1024 * 1024);
    let tmp_dir = std::env::temp_dir().join(format!("solis_mpv_{}", std::process::id()));
    tokio::fs::create_dir_all(&tmp_dir).await?;
    let archive_path = tmp_dir.join(asset_name);

    {
        let mut file = tokio::fs::File::create(&archive_path).await?;
        let mut downloaded: u64 = 0;
        let mut stream = resp.bytes_stream();
        use tokio::io::AsyncWriteExt;
        while let Some(chunk_res) = tokio::time::timeout(std::time::Duration::from_secs(20), stream.next())
            .await
            .map_err(|_| anyhow!("下载 {} 数据流超时，请重试", asset_name))?
        {
            let bytes = chunk_res?;
            file.write_all(&bytes).await?;
            downloaded += bytes.len() as u64;
            let pct = 10.0 + ((downloaded as f64 / total as f64) * 70.0).min(70.0);
            on_progress(DownloadProgress {
                stage: "download".into(),
                percent: pct,
                message: format!(
                    "已下载 {:.1} / {:.1} MB",
                    downloaded as f64 / 1048576.0,
                    total as f64 / 1048576.0
                ),
            });
        }
        file.flush().await?;
    }

    on_progress(DownloadProgress {
        stage: "extract".into(),
        percent: 85.0,
        message: "正在解压 libmpv-2.dll ...".into(),
    });

    let extract_dir = tmp_dir.join("extracted");
    tokio::fs::create_dir_all(&extract_dir).await?;

    let mut tar_cmd = tokio::process::Command::new("tar.exe");
    tar_cmd.arg("-xf").arg(&archive_path).arg("-C").arg(&extract_dir);
    #[cfg(windows)]
    {
        tar_cmd.creation_flags(0x0800_0000);
    }
    let tar_ok = matches!(
        tokio::time::timeout(std::time::Duration::from_secs(60), tar_cmd.status()).await,
        Ok(Ok(s)) if s.success()
    );
    if !tar_ok {
        let mut seven_ok = false;
        for bin in ["7z", r"C:\Program Files\7-Zip\7z.exe", r"C:\Program Files (x86)\7-Zip\7z.exe"] {
            let mut seven_cmd = tokio::process::Command::new(bin);
        seven_cmd
            .arg("x")
            .arg("-y")
            .arg(format!("-o{}", extract_dir.display()))
            .arg(&archive_path);
        #[cfg(windows)]
        {
            seven_cmd.creation_flags(0x0800_0000);
        }
        if matches!(
            tokio::time::timeout(std::time::Duration::from_secs(60), seven_cmd.status()).await,
            Ok(Ok(s)) if s.success()
        ) {
                seven_ok = true;
            break;
        }
        }
        if !seven_ok {
            let err_msg = format!(
                "解压 {} 失败或超时（Win10 自带 tar 不支持 .7z）：请直接下载最新完整包或手动解压 libmpv-2.dll 到 {}",
                asset_name,
                target_dir.display()
            );
            on_progress(DownloadProgress {
                stage: "error".into(),
                percent: 0.0,
                message: err_msg.clone(),
                });
            return Err(anyhow!(err_msg));
        }
    }

    let found_dll = find_file_recursive(&extract_dir, "libmpv-2.dll")
        .ok_or_else(|| anyhow!("压缩包中未找到 libmpv-2.dll"))?;

    let dest_dll = target_dir.join("libmpv-2.dll");
    tokio::fs::copy(&found_dll, &dest_dll).await?;
    let _ = tokio::fs::remove_dir_all(&tmp_dir).await;

    on_progress(DownloadProgress {
        stage: "done".into(),
        percent: 100.0,
        message: format!("已安装到 {}", dest_dll.display()),
    });

    Ok(dest_dll)
}

fn find_file_recursive(dir: &Path, filename: &str) -> Option<PathBuf> {
    let entries = std::fs::read_dir(dir).ok()?;
    for entry in entries.flatten() {
        let p = entry.path();
        if p.is_dir() {
            if let Some(hit) = find_file_recursive(&p, filename) {
                return Some(hit);
            }
        } else if p
            .file_name()
            .and_then(|n| n.to_str())
            .map(|n| n.eq_ignore_ascii_case(filename))
            .unwrap_or(false)
        {
            return Some(p);
        }
    }
    None
}

#[cfg(windows)]
fn set_windows_prevent_sleep(prevent: bool) {
    const ES_CONTINUOUS: u32 = 0x80000000;
    const ES_SYSTEM_REQUIRED: u32 = 0x00000001;
    const ES_DISPLAY_REQUIRED: u32 = 0x00000002;
    extern "system" {
        fn SetThreadExecutionState(es_flags: u32) -> u32;
    }
    let flags = if prevent {
        ES_CONTINUOUS | ES_SYSTEM_REQUIRED | ES_DISPLAY_REQUIRED
    } else {
        ES_CONTINUOUS
    };
    unsafe {
        let _ = SetThreadExecutionState(flags);
    }
}

#[cfg(not(windows))]
fn set_windows_prevent_sleep(_prevent: bool) {}
