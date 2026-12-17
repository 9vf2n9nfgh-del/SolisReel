#![cfg_attr(not(debug_assertions), windows_subsystem = "windows")]

#[cfg(windows)]
mod webview2_preflight {
    use std::ffi::OsStr;
    use std::os::windows::ffi::OsStrExt;
    use std::os::windows::process::CommandExt;
    use std::path::PathBuf;
    use std::process::Command;

    const CREATE_NO_WINDOW: u32 = 0x08000000;
    const WEBVIEW2_DOWNLOAD_URL: &str = "https://go.microsoft.com/fwlink/p/?LinkId=2124703";

    fn to_wide(s: &str) -> Vec<u16> {
        OsStr::new(s).encode_wide().chain(std::iter::once(0)).collect()
    }

    fn has_webview2_registry_version(key: &str) -> Option<bool> {
        let output = Command::new("reg")
            .args(["query", key, "/v", "pv"])
            .creation_flags(CREATE_NO_WINDOW)
            .output()
            .ok()?;
        if !output.status.success() {
            return Some(false);
        }
        let stdout = String::from_utf8_lossy(&output.stdout);
        for line in stdout.lines() {
            let trimmed = line.trim();
            if trimmed.starts_with("pv") {
                if let Some(ver) = trimmed.split_whitespace().last() {
                    if !ver.is_empty() && ver != "0.0.0.0" {
                        return Some(true);
                    }
                }
            }
        }
        Some(false)
    }

    fn is_webview2_available() -> bool {
        if let Ok(folder) = std::env::var("WEBVIEW2_BROWSER_EXECUTABLE_FOLDER") {
            let p = PathBuf::from(folder.trim());
            if p.join("msedgewebview2.exe").exists() {
                return true;
            }
        }
        if let Ok(exe) = std::env::current_exe() {
            if let Some(dir) = exe.parent() {
                let fixed_dir = dir.join("WebView2");
                if fixed_dir.join("msedgewebview2.exe").exists() {
                    std::env::set_var("WEBVIEW2_BROWSER_EXECUTABLE_FOLDER", &fixed_dir);
                    return true;
                }
            }
        }
        let keys = [
            r"HKLM\SOFTWARE\WOW6432Node\Microsoft\EdgeUpdate\Clients\{F3017226-FE2A-4295-8BDF-00C3A9A7E4C5}",
            r"HKLM\SOFTWARE\Microsoft\EdgeUpdate\Clients\{F3017226-FE2A-4295-8BDF-00C3A9A7E4C5}",
            r"HKCU\Software\Microsoft\EdgeUpdate\Clients\{F3017226-FE2A-4295-8BDF-00C3A9A7E4C5}",
        ];
        let mut reg_checked = false;
        for key in keys {
            if let Some(found) = has_webview2_registry_version(key) {
                reg_checked = true;
                if found {
                    return true;
                }
            }
        }
        // If reg.exe failed to run entirely, do not falsely block startup.
        !reg_checked
    }

    fn find_bundled_installer() -> Option<PathBuf> {
        let exe = std::env::current_exe().ok()?;
        let dir = exe.parent()?;
        let candidate = dir.join("MicrosoftEdgeWebview2Setup.exe");
        if candidate.exists() {
            Some(candidate)
        } else {
            None
        }
    }

    pub fn ensure_webview2_or_prompt() -> bool {
        if std::env::args().any(|a| a == "--verify") {
            return true;
        }
        if is_webview2_available() {
            return true;
        }

        let local_installer = find_bundled_installer();
        let title = to_wide("SolisReel 曜影 — 缺少 WebView2 运行库");
        let message = if local_installer.is_some() {
            to_wide(
                "检测到当前 Windows 系统缺少 Microsoft Edge WebView2 运行库（常见于老版本或精简版 Win10），界面暂时无法启动。\n\n点击「是」将立即启动内置的微软官方 WebView2 安装程序，安装完成后重新打开 SolisReel 即可正常使用。",
            )
        } else {
            to_wide(
                "检测到当前 Windows 系统缺少 Microsoft Edge WebView2 运行库（常见于老版本或精简版 Win10），界面暂时无法启动。\n\n点击「是」将打开浏览器下载微软官方 WebView2 安装程序（约 2 MB），安装完成后重新打开 SolisReel 即可正常使用。",
            )
        };

        let choice = unsafe {
            windows_sys::Win32::UI::WindowsAndMessaging::MessageBoxW(
                std::ptr::null_mut(),
                message.as_ptr(),
                title.as_ptr(),
                windows_sys::Win32::UI::WindowsAndMessaging::MB_YESNO
                    | windows_sys::Win32::UI::WindowsAndMessaging::MB_ICONWARNING,
            )
        };

        if choice == windows_sys::Win32::UI::WindowsAndMessaging::IDYES {
            if let Some(installer) = local_installer {
                let _ = Command::new(installer).spawn();
            } else {
                let _ = Command::new("explorer.exe").arg(WEBVIEW2_DOWNLOAD_URL).spawn();
            }
        }
        false
    }
}

fn main() {
    #[cfg(windows)]
    if !webview2_preflight::ensure_webview2_or_prompt() {
        return;
    }
    solis_reel::run();
}
