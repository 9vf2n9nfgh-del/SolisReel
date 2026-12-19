use std::collections::HashMap;
use std::net::TcpListener;
use std::path::{Path, PathBuf};
use std::process::Stdio;
use std::sync::Arc;
use std::time::Duration;

use anyhow::{anyhow, Context, Result};
use reqwest::Client;
use solis_core::{AppLogBuffer, SpiderRuntimeManager};
use tokio::io::{AsyncBufReadExt, BufReader};
use tokio::process::{Child, Command};
use tokio::sync::Mutex;

const JS_BRIDGE_SCRIPT: &str = include_str!("../../../../runtimes/js/spider-js-bridge.mjs");
const MKZ_RUNTIME_SCRIPT: &str = include_str!("../../../../runtimes/js/mkz-runtime.cjs");
const PY_BRIDGE_SCRIPT: &str = include_str!("../../../../runtimes/python/spider_py_bridge.py");
#[cfg(windows)]
const CREATE_NO_WINDOW: u32 = 0x08000000;

pub struct RuntimeHost {
    children: Mutex<HashMap<String, Child>>,
    start_lock: Mutex<()>,
    logs: Arc<AppLogBuffer>,
}

impl RuntimeHost {
    pub fn new(logs: Arc<AppLogBuffer>) -> Self {
        Self {
            children: Mutex::new(HashMap::new()),
            start_lock: Mutex::new(()),
            logs,
        }
    }

    /// 若对应爬虫桥接尚未运行且本地组件已安装，则加锁后按需自动拉起。
    pub async fn ensure_runtime_running(
        &self,
        kind: &str,
        spider: &SpiderRuntimeManager,
        client: &Client,
    ) -> Result<String> {
        let effective_kind = if kind == "catpaw" { "js" } else { kind };
        if let Some(url) = spider.get_bridge(kind) {
            return Ok(url);
        }
        if effective_kind != kind {
            if let Some(url) = spider.get_bridge(effective_kind) {
                spider.register_bridge(kind, url.clone());
                return Ok(url);
            }
        }
        let _guard = self.start_lock.lock().await;
        if let Some(url) = spider.get_bridge(kind) {
            return Ok(url);
        }
        if effective_kind != kind {
            if let Some(url) = spider.get_bridge(effective_kind) {
                spider.register_bridge(kind, url.clone());
                return Ok(url);
            }
        }
        let _ = self.ensure_bridge_scripts(&spider.runtimes_dir());
        let installed = spider
            .inspect_components()
            .into_iter()
            .find(|c| c.kind == effective_kind)
            .is_some_and(|c| c.installed);
        if !installed {
            return Err(anyhow!(
                "未安装 {effective_kind} 运行组件，请前往「设置 -> 蜘蛛组件」一键安装"
            ));
        }
        self.start_runtime(effective_kind, spider, client).await
    }

    pub fn ensure_bridge_scripts(&self, runtimes_dir: &Path) -> Result<()> {
        let js_dir = runtimes_dir.join("js");
        std::fs::create_dir_all(&js_dir).context("create runtimes/js dir")?;
        std::fs::write(js_dir.join("spider-js-bridge.mjs"), JS_BRIDGE_SCRIPT)
            .context("write spider-js-bridge.mjs")?;
        std::fs::write(js_dir.join("mkz-runtime.cjs"), MKZ_RUNTIME_SCRIPT).context("write mkz-runtime.cjs")?;

        let py_dir = runtimes_dir.join("python");
        std::fs::create_dir_all(&py_dir).context("create runtimes/python dir")?;
        std::fs::write(py_dir.join("spider_py_bridge.py"), PY_BRIDGE_SCRIPT)
            .context("write spider_py_bridge.py")?;

        let jvm_dir = runtimes_dir.join("jvm");
        std::fs::create_dir_all(&jvm_dir).context("create runtimes/jvm dir")?;
        if let Some(src_jar) = find_bundled_jvm_bridge_jar() {
            let target_jar = jvm_dir.join("spider-jvm-bridge.jar");
            if should_sync_file(&src_jar, &target_jar) {
                if let Err(e) = std::fs::copy(&src_jar, &target_jar) {
                    self.logs.push(
                        "warn",
                        "runtime_host",
                        format!("copy {} failed: {e}", src_jar.display()),
                    );
                }
            }
            if let Some(src_jvm_dir) = src_jar.parent() {
                sync_file_if_changed(&src_jvm_dir.join("enjarify_cli.py"), &jvm_dir.join("enjarify_cli.py"));
                sync_dir_recursive(&src_jvm_dir.join("libs"), &jvm_dir.join("libs"));
                sync_dir_recursive(&src_jvm_dir.join("enjarify"), &jvm_dir.join("enjarify"));
                sync_dir_recursive(&src_jvm_dir.join("dex2jar"), &jvm_dir.join("dex2jar"));
                if let Some(bundled_runtimes) = src_jvm_dir.parent() {
                    for sub in ["unidbg", "java", "js", "python"] {
                        let src_sub = bundled_runtimes.join(sub);
                        if src_sub.is_dir() {
                            sync_dir_recursive(&src_sub, &runtimes_dir.join(sub));
                        }
                    }
                }
            }
        }

        Ok(())
    }

    pub async fn start_runtime(
        &self,
        kind: &str,
        spider: &SpiderRuntimeManager,
        client: &Client,
    ) -> Result<String> {
        let kind = if kind == "catpaw" { "js" } else { kind };
        let runtimes_dir = spider.runtimes_dir();
        self.ensure_bridge_scripts(&runtimes_dir)?;

        {
            let mut guard = self.children.lock().await;
            if let Some(mut existing) = guard.remove(kind) {
                let _ = existing.kill().await;
                let _ = existing.wait().await;
            }
        }

        let port = allocate_local_port()?;
        let base_url = format!("{}://{}:{}", "http", "127.0.0.1", port);
        let executable = find_runtime_executable(kind, &runtimes_dir)?;

        let mut cmd = Command::new(&executable);
        match kind {
            "jvm" | "java" => {
                let jar_path = resolve_jvm_bridge_jar(&runtimes_dir).ok_or_else(|| {
                    anyhow!("未找到 spider-jvm-bridge.jar，请确保便携版 runtimes/jvm/spider-jvm-bridge.jar 存在")
                })?;
                let mut cp_entries = vec![jar_path.to_string_lossy().to_string()];
                if let Some(jar_parent) = jar_path.parent() {
                    let libs_dir = jar_parent.join("libs");
                    if libs_dir.is_dir() {
                        cp_entries.push(libs_dir.join("*").to_string_lossy().to_string());
                    }
                }
                let runtime_libs = runtimes_dir.join("jvm").join("libs");
                if runtime_libs.is_dir() {
                    let entry = runtime_libs.join("*").to_string_lossy().to_string();
                    if !cp_entries.contains(&entry) {
                        cp_entries.push(entry);
                    }
                }
                let unidbg_dir = runtimes_dir.join("unidbg");
                if unidbg_dir.is_dir() {
                    cp_entries.push(unidbg_dir.join("*").to_string_lossy().to_string());
                }
                if cp_entries.len() > 1 {
                    let cp_sep = if cfg!(windows) { ";" } else { ":" };
                    let classpath = cp_entries.join(cp_sep);
                    cmd.arg("-Dfile.encoding=UTF-8")
                        .arg("-Dsun.jnu.encoding=UTF-8")
                        .arg("-Xverify:none")
                        .arg("-cp")
                        .arg(classpath)
                        .arg("com.solisreel.bridge.BridgeServer");
                } else {
                    cmd.arg("-Dfile.encoding=UTF-8")
                        .arg("-Dsun.jnu.encoding=UTF-8")
                        .arg("-Xverify:none")
                        .arg("-jar")
                        .arg(&jar_path);
                }
                cmd.arg("--port")
                    .arg(port.to_string());

                let py_portable = runtimes_dir.join("python").join("python.exe");
                if py_portable.is_file() {
                    cmd.env("SOLISREEL_PYTHON", py_portable);
                }

                let mut extra_paths: Vec<PathBuf> = Vec::new();
                if let Some(jre_bin) = executable.parent() {
                    extra_paths.push(jre_bin.to_path_buf());
                    if let Some(jre_home) = jre_bin.parent() {
                        cmd.env("JAVA_HOME", jre_home);
                    }
                }
                let dex2jar_root = runtimes_dir.join("jvm").join("dex2jar");
                if dex2jar_root.exists() {
                    if let Some(d2j_bat) = find_file_recursive(&dex2jar_root, "d2j-dex2jar.bat") {
                        if let Some(d2j_dir) = d2j_bat.parent() {
                            extra_paths.push(d2j_dir.to_path_buf());
                        }
                    }
                }
                if !extra_paths.is_empty() {
                    let current_path = std::env::var_os("PATH").unwrap_or_default();
                    extra_paths.extend(std::env::split_paths(&current_path));
                    if let Ok(joined) = std::env::join_paths(extra_paths) {
                        cmd.env("PATH", joined);
                    }
                }
            }
            "js" => {
                let script_path = runtimes_dir.join("js").join("spider-js-bridge.mjs");
                cmd.arg(script_path)
                    .arg("--port")
                    .arg(port.to_string());
            }
            "python" => {
                let script_path = runtimes_dir.join("python").join("spider_py_bridge.py");
                cmd.env("PYTHONDONTWRITEBYTECODE", "1")
                    .arg("-B")
                    .arg(script_path)
                    .arg("--port")
                    .arg(port.to_string());
                if let Some(data_dir) = runtimes_dir.parent() {
                    cmd.env("SOLISREEL_DATA_DIR", data_dir);
                }
            }
            other => return Err(anyhow!("unsupported bridge runtime kind: {other}")),
        }

        cmd.stdin(Stdio::null())
            .stdout(Stdio::piped())
            .stderr(Stdio::piped())
            .kill_on_drop(true);
        #[cfg(windows)]
        cmd.creation_flags(CREATE_NO_WINDOW);

        let mut child = cmd
            .spawn()
            .with_context(|| format!("spawn {kind} bridge using {}", executable.display()))?;

        if let Some(stdout) = child.stdout.take() {
            let logs = Arc::clone(&self.logs);
            let scope = format!("bridge:{kind}");
            tokio::spawn(async move {
                let mut lines = BufReader::new(stdout).lines();
                while let Ok(Some(line)) = lines.next_line().await {
                    logs.push("info", &scope, line);
                }
            });
        }

        if let Some(stderr) = child.stderr.take() {
            let logs = Arc::clone(&self.logs);
            let scope = format!("bridge:{kind}");
            tokio::spawn(async move {
                let mut lines = BufReader::new(stderr).lines();
                while let Ok(Some(line)) = lines.next_line().await {
                    if line.contains("Failed to connect to /127.0.0.1:")
                        || line.contains("Cannot run program \"chmod\"")
                    {
                        continue;
                    }
                    logs.push("warn", &scope, line);
                }
            });
        }

        let health_url = format!("{base_url}/health");
        let health_client = Client::builder()
            .no_proxy()
            .timeout(Duration::from_secs(2))
            .build()
            .unwrap_or_else(|_| client.clone());
        let mut ready = false;
        for _ in 0..50 {
            if let Ok(resp) = health_client.get(&health_url).send().await {
                if resp.status().is_success() {
                    ready = true;
                    break;
                }
            }
            tokio::time::sleep(Duration::from_millis(100)).await;
        }

        if !ready {
            let _ = child.kill().await;
            let _ = child.wait().await;
            return Err(anyhow!("{kind} bridge failed health check at {health_url}"));
        }

        spider.register_bridge(kind, base_url.clone());
        if kind == "js" {
            spider.register_bridge("catpaw", base_url.clone());
        }
        self.children.lock().await.insert(kind.to_string(), child);
        self.logs
            .push("info", "runtime_host", format!("started {kind} bridge at {base_url}"));

        Ok(base_url)
    }

    pub async fn stop_runtime(&self, kind: &str, spider: &SpiderRuntimeManager) -> Result<()> {
        let kind = if kind == "catpaw" { "js" } else { kind };
        if let Some(mut child) = self.children.lock().await.remove(kind) {
            let _ = child.kill().await;
            let _ = child.wait().await;
        }
        spider.unregister_bridge(kind);
        if kind == "js" {
            spider.unregister_bridge("catpaw");
        }
        self.logs
            .push("info", "runtime_host", format!("stopped {kind} bridge"));
        Ok(())
    }
}

fn allocate_local_port() -> Result<u16> {
    let listener = TcpListener::bind("127.0.0.1:0").context("bind ephemeral local port")?;
    let port = listener.local_addr()?.port();
    drop(listener);
    Ok(port)
}

fn find_runtime_executable(kind: &str, runtimes_dir: &Path) -> Result<PathBuf> {
    let (portable_candidates, system_candidates): (Vec<PathBuf>, &[&str]) = match kind {
        "jvm" | "java" => (
            vec![
                runtimes_dir.join("jvm").join("jre").join("bin").join("java.exe"),
                runtimes_dir.join("jvm").join("jre").join("bin").join("java"),
                runtimes_dir.join("jvm").join("bin").join("java.exe"),
                runtimes_dir.join("jvm").join("bin").join("java"),
                runtimes_dir.join("java").join("jre").join("bin").join("java.exe"),
                runtimes_dir.join("java").join("jre").join("bin").join("java"),
                runtimes_dir.join("java").join("bin").join("java.exe"),
                runtimes_dir.join("java").join("bin").join("java"),
            ],
            &["java"],
        ),
        "js" => (
            vec![
                runtimes_dir.join("js").join("node.exe"),
                runtimes_dir.join("js").join("bin").join("node"),
                runtimes_dir.join("node").join("node.exe"),
                runtimes_dir.join("node").join("bin").join("node"),
            ],
            &["node"],
        ),
        "python" => (
            vec![
                runtimes_dir.join("python").join("python.exe"),
                runtimes_dir.join("python").join("bin").join("python3"),
                runtimes_dir.join("python").join("bin").join("python"),
            ],
            &["python", "python3"],
        ),
        other => return Err(anyhow!("unsupported bridge runtime kind: {other}")),
    };

    for candidate in portable_candidates {
        if candidate.is_file() {
            return Ok(candidate);
        }
    }

    for name in system_candidates {
        if let Some(found) = find_in_path(name) {
            return Ok(found);
        }
    }

    Err(anyhow!("could not locate executable for {kind} bridge"))
}

fn find_in_path(bin_name: &str) -> Option<PathBuf> {
    let path_var = std::env::var_os("PATH")?;
    for dir in std::env::split_paths(&path_var) {
        let candidate = dir.join(bin_name);
        if candidate.is_file() {
            return Some(candidate);
        }
        #[cfg(windows)]
        {
            let exe_candidate = dir.join(format!("{bin_name}.exe"));
            if exe_candidate.is_file() {
                return Some(exe_candidate);
            }
        }
    }
    None
}
impl RuntimeHost {
    pub async fn install_runtime(
        &self,
        kind: &str,
        runtimes_dir: &Path,
        client: &reqwest::Client,
    ) -> Result<String> {
        self.install_runtime_with_progress(kind, runtimes_dir, client, |_, _| {}).await
    }

    pub async fn install_runtime_with_progress<F>(
        &self,
        kind: &str,
        runtimes_dir: &Path,
        client: &reqwest::Client,
        mut on_progress: F,
    ) -> Result<String>
    where
        F: FnMut(u8, &str),
    {
        self.ensure_bridge_scripts(runtimes_dir)?;

        match kind {
            "jvm" => {
                let jvm_dir = runtimes_dir.join("jvm");
                tokio::fs::create_dir_all(&jvm_dir).await?;
                let jre_zip = jvm_dir.join("_jre.zip");
                let jre_tmp = jvm_dir.join("_jre_tmp");
                let jre_dest = jvm_dir.join("jre");

                if jre_tmp.exists() {
                    let _ = tokio::fs::remove_dir_all(&jre_tmp).await;
                }

                on_progress(5, "准备下载 JRE 17（优先国内镜像）...");
                let mut jre_urls: Vec<String> = Vec::new();
                if let Some(tuna_zip) = resolve_tuna_jre17_url(client).await {
                    jre_urls.push(tuna_zip);
                }
                jre_urls.push("https://api.adoptium.net/v3/binary/latest/17/ga/windows/x64/jre/hotspot/normal/eclipse".to_string());
                download_with_mirrors_progress(client, &jre_urls, &jre_zip, |dl, total| {
                    let dl_mb = dl as f64 / (1024.0 * 1024.0);
                    if total > 0 {
                        let ratio = (dl as f64 / total as f64).min(1.0);
                        let pct = (ratio * 100.0).round() as u8;
                        let overall = 5 + (ratio * 60.0).round() as u8;
                        let total_mb = total as f64 / (1024.0 * 1024.0);
                        on_progress(overall.min(65), &format!("下载 JRE {pct}% ({dl_mb:.1}/{total_mb:.1} MB)"));
                    } else {
                        on_progress(30, &format!("下载 JRE ({dl_mb:.1} MB)"));
                    }
                }).await?;
                on_progress(66, "正在解压 JRE...");
                extract_zip(&jre_zip, &jre_tmp).await?;
                let _ = tokio::fs::remove_file(&jre_zip).await;

                let java_exe = find_file_recursive(&jre_tmp, "java.exe")
                    .ok_or_else(|| anyhow!("java.exe not found in extracted Temurin JRE archive"))?;
                let jre_root = java_exe
                    .parent()
                    .and_then(|bin| bin.parent())
                    .ok_or_else(|| anyhow!("unexpected JRE layout for {}", java_exe.display()))?;

                if jre_dest.exists() {
                    let _ = tokio::fs::remove_dir_all(&jre_dest).await;
                }
                tokio::fs::rename(jre_root, &jre_dest).await.with_context(|| {
                    format!("move {} to {}", jre_root.display(), jre_dest.display())
                })?;
                let _ = tokio::fs::remove_dir_all(&jre_tmp).await;

                on_progress(70, "正在安装 dex2jar...");
                let dex2jar_dir = jvm_dir.join("dex2jar");
                let dex2jar_zip = jvm_dir.join("_dex2jar.zip");
                let dex2jar_res = match tokio::time::timeout(
                    Duration::from_secs(45),
                    install_dex2jar(client, &dex2jar_zip, &dex2jar_dir, &mut on_progress),
                )
                .await
                {
                    Ok(res) => res,
                    Err(_) => Err(anyhow!("dex2jar 下载/解压超过 45 秒已自动跳过")),
                };
                match dex2jar_res {
                    Ok(()) => {
                        self.logs.push(
                            "info",
                            "runtime_installer",
                            format!("installed dex2jar into {}", dex2jar_dir.display()),
                        );
                    }
                    Err(err) => {
                        let _ = tokio::fs::remove_file(&dex2jar_zip).await;
                        on_progress(84, "dex2jar 网络较慢已跳过，继续安装加固壳支持...");
                        self.logs.push(
                            "warn",
                            "runtime_installer",
                            format!("dex2jar install skipped (JRE 17 installed): {err}"),
                        );
                    }
                }

                let _ = self.ensure_bridge_scripts(runtimes_dir);
                let unidbg_dir = runtimes_dir.join("unidbg");
                tokio::fs::create_dir_all(&unidbg_dir).await?;
                const UNIDBG_ARTIFACTS: &[&str] = &[
                    "net/dongliu/apk-parser/2.6.10/apk-parser-2.6.10.jar",
                    "com/github/zhkl0228/capstone/3.1.8/capstone-3.1.8.jar",
                    "org/apache/commons/commons-collections4/4.5.0/commons-collections4-4.5.0.jar",
                    "commons-io/commons-io/2.21.0/commons-io-2.21.0.jar",
                    "com/github/zhkl0228/demumble/1.0.4/demumble-1.0.4.jar",
                    "com/alibaba/fastjson/1.2.83/fastjson-1.2.83.jar",
                    "net/java/dev/jna/jna/5.10.0/jna-5.10.0.jar",
                    "com/github/zhkl0228/keystone/0.9.7/keystone-0.9.7.jar",
                    "org/scijava/native-lib-loader/2.3.5/native-lib-loader-2.3.5.jar",
                    "org/slf4j/slf4j-api/2.0.16/slf4j-api-2.0.16.jar",
                    "com/github/zhkl0228/unidbg-android/0.9.9/unidbg-android-0.9.9.jar",
                    "com/github/zhkl0228/unidbg-api/0.9.9/unidbg-api-0.9.9.jar",
                    "com/github/zhkl0228/unidbg-dynarmic/0.9.9/unidbg-dynarmic-0.9.9.jar",
                    "com/github/zhkl0228/unicorn/1.0.15/unicorn-1.0.15.jar",
                ];
                let total_artifacts = UNIDBG_ARTIFACTS.len();
                for (idx, rel) in UNIDBG_ARTIFACTS.iter().enumerate() {
                    let filename = rel.rsplit('/').next().unwrap_or("dep.jar");
                    let dest = unidbg_dir.join(filename);
                    let pct = 85 + ((idx * 13) / total_artifacts.max(1)) as u8;
                    on_progress(pct.min(98), &format!("安装加固壳支持 ({}/{})...", idx + 1, total_artifacts));
                    if dest.exists() {
                        continue;
                    }
                    let tmp = unidbg_dir.join(format!("{filename}.part"));
                    let maven_urls = vec![
                        format!("https://maven.aliyun.com/repository/public/{rel}"),
                        format!("https://mirrors.huaweicloud.com/repository/maven/{rel}"),
                        format!("https://repo1.maven.org/maven2/{rel}"),
                    ];
                    download_with_mirrors_progress(client, &maven_urls, &tmp, |_, _| {})
                        .await
                        .with_context(|| format!("下载 {filename} 失败（阿里云/华为云/Maven Central 均不可达）"))?;
                    if dest.exists() {
                        let _ = tokio::fs::remove_file(&dest).await;
                    }
                    tokio::fs::rename(&tmp, &dest).await?;
                }
                on_progress(100, "JVM 环境安装完成");
                Ok(format!("installed JVM runtime (JRE 17) at {}", jre_dest.display()))
            }
            "js" => {
                let js_dir = runtimes_dir.join("js");
                let node_zip = js_dir.join("_node.zip");
                let node_tmp = js_dir.join("_node_tmp");
                let node_dest = js_dir.join("node.exe");

                if node_tmp.exists() {
                    let _ = tokio::fs::remove_dir_all(&node_tmp).await;
                }
                on_progress(5, "准备下载 Node.js（优先国内镜像）...");
                let node_urls = vec![
                    "https://mirrors.tuna.tsinghua.edu.cn/nodejs-release/v20.18.1/node-v20.18.1-win-x64.zip".to_string(),
                    "https://npmmirror.com/mirrors/node/v20.18.1/node-v20.18.1-win-x64.zip".to_string(),
                    "https://nodejs.org/dist/v20.18.1/node-v20.18.1-win-x64.zip".to_string(),
                ];
                download_with_mirrors_progress(client, &node_urls, &node_zip, |dl, total| {
                    let dl_mb = dl as f64 / (1024.0 * 1024.0);
                    if total > 0 {
                        let ratio = (dl as f64 / total as f64).min(1.0);
                        let pct = (ratio * 100.0).round() as u8;
                        let overall = 10 + (ratio * 58.0).round() as u8;
                        let total_mb = total as f64 / (1024.0 * 1024.0);
                        on_progress(overall.min(68), &format!("下载 Node.js {pct}% ({dl_mb:.1}/{total_mb:.1} MB)"));
                    } else {
                        on_progress(35, &format!("下载 Node.js ({dl_mb:.1} MB)"));
                    }
                }).await?;
                on_progress(70, "正在解压 Node.js...");
                extract_zip(&node_zip, &node_tmp).await?;
                let _ = tokio::fs::remove_file(&node_zip).await;

                let node_exe = find_file_recursive(&node_tmp, "node.exe")
                    .ok_or_else(|| anyhow!("node.exe not found in extracted Node.js archive"))?;
                tokio::fs::create_dir_all(&js_dir).await?;
                tokio::fs::copy(&node_exe, &node_dest).await.with_context(|| {
                    format!("copy {} to {}", node_exe.display(), node_dest.display())
                })?;
                let _ = tokio::fs::remove_dir_all(&node_tmp).await;
                on_progress(100, "Node.js 安装完成");
                Ok(format!("installed Node.js runtime at {}", node_dest.display()))
            }
            "python" => {
                let py_dir = runtimes_dir.join("python");
                let py_zip = py_dir.join("_python.zip");
                on_progress(5, "准备下载 Python（优先国内镜像）...");
                let py_urls = vec![
                    "https://mirrors.huaweicloud.com/python/3.12.8/python-3.12.8-embed-amd64.zip".to_string(),
                    "https://npmmirror.com/mirrors/python/3.12.8/python-3.12.8-embed-amd64.zip".to_string(),
                    "https://www.python.org/ftp/python/3.12.8/python-3.12.8-embed-amd64.zip".to_string(),
                ];
                download_with_mirrors_progress(client, &py_urls, &py_zip, |dl, total| {
                    let dl_mb = dl as f64 / (1024.0 * 1024.0);
                    if total > 0 {
                        let ratio = (dl as f64 / total as f64).min(1.0);
                        let pct = (ratio * 100.0).round() as u8;
                        let overall = 10 + (ratio * 52.0).round() as u8;
                        let total_mb = total as f64 / (1024.0 * 1024.0);
                        on_progress(overall.min(62), &format!("下载 Python {pct}% ({dl_mb:.1}/{total_mb:.1} MB)"));
                    } else {
                        on_progress(35, &format!("下载 Python ({dl_mb:.1} MB)"));
                    }
                }).await?;
                on_progress(65, "正在解压 Python...");
                extract_zip(&py_zip, &py_dir).await?;
                let _ = tokio::fs::remove_file(&py_zip).await;
                on_progress(85, "正在配置 Python 依赖...");
                if let Err(err) = enable_python_embed_site_packages(&py_dir).await {
                    self.logs.push(
                        "warn",
                        "runtime_installer",
                        format!("enable site-packages skipped: {err}"),
                    );
                }

                let py_exe = py_dir.join("python.exe");
                if py_exe.is_file() {
                    if let Err(err) = install_python_spider_deps(client, &py_dir, &py_exe).await {
                        self.logs.push(
                            "warn",
                            "runtime_installer",
                            format!("python spider deps install skipped: {err}"),
                        );
                    }
                }
                on_progress(100, "Python 安装完成");
                Ok(format!("installed Python runtime at {}", py_dir.display()))
            }
            "unidbg" => {
                let unidbg_dir = runtimes_dir.join("unidbg");
                tokio::fs::create_dir_all(&unidbg_dir).await?;
                const UNIDBG_ARTIFACTS: &[&str] = &[
                    "net/dongliu/apk-parser/2.6.10/apk-parser-2.6.10.jar",
                    "com/github/zhkl0228/capstone/3.1.8/capstone-3.1.8.jar",
                    "org/apache/commons/commons-collections4/4.5.0/commons-collections4-4.5.0.jar",
                    "commons-io/commons-io/2.21.0/commons-io-2.21.0.jar",
                    "com/github/zhkl0228/demumble/1.0.4/demumble-1.0.4.jar",
                    "com/alibaba/fastjson/1.2.83/fastjson-1.2.83.jar",
                    "net/java/dev/jna/jna/5.10.0/jna-5.10.0.jar",
                    "com/github/zhkl0228/keystone/0.9.7/keystone-0.9.7.jar",
                    "org/scijava/native-lib-loader/2.3.5/native-lib-loader-2.3.5.jar",
                    "org/slf4j/slf4j-api/2.0.16/slf4j-api-2.0.16.jar",
                    "com/github/zhkl0228/unidbg-android/0.9.9/unidbg-android-0.9.9.jar",
                    "com/github/zhkl0228/unidbg-api/0.9.9/unidbg-api-0.9.9.jar",
                    "com/github/zhkl0228/unidbg-dynarmic/0.9.9/unidbg-dynarmic-0.9.9.jar",
                    "com/github/zhkl0228/unicorn/1.0.15/unicorn-1.0.15.jar",
                ];
                let mut downloaded = 0usize;
                on_progress(5, "准备安装加固壳支持 (Unidbg)...");
                for (idx, rel) in UNIDBG_ARTIFACTS.iter().enumerate() {
                    let pct = 10 + ((idx * 85) / UNIDBG_ARTIFACTS.len().max(1)) as u8;
                    on_progress(pct.min(95), &format!("安装加固壳支持 ({}/{})...", idx + 1, UNIDBG_ARTIFACTS.len()));
                    let filename = rel.rsplit('/').next().unwrap_or("dep.jar");
                    let dest = unidbg_dir.join(filename);
                    let tmp = unidbg_dir.join(format!("{filename}.part"));
                    let maven_urls = vec![
                        format!("https://maven.aliyun.com/repository/public/{rel}"),
                        format!("https://mirrors.huaweicloud.com/repository/maven/{rel}"),
                        format!("https://repo1.maven.org/maven2/{rel}"),
                    ];
                    download_with_mirrors_progress(client, &maven_urls, &tmp, |_, _| {})
                        .await
                        .with_context(|| format!("下载 {filename} 失败（阿里云/华为云/Maven Central 均不可达）"))?;
                    if dest.exists() {
                        let _ = tokio::fs::remove_file(&dest).await;
                    }
                    tokio::fs::rename(&tmp, &dest).await?;
                    downloaded += 1;
                }
               
                on_progress(100, "Unidbg 安装完成");
                Ok(format!(
                    "已安装 {downloaded} 个 Unidbg 0.9.9 · Dynarmic 核心依赖到 {}",
                    unidbg_dir.display()
                ))
            }
            other => Err(anyhow!("unsupported bridge runtime kind: {other}")),
        }
    }
}

async fn enable_python_embed_site_packages(py_dir: &Path) -> Result<()> {
    let mut entries = tokio::fs::read_dir(py_dir).await?;
    while let Some(entry) = entries.next_entry().await? {
        let path = entry.path();
        let is_pth = path
            .file_name()
            .and_then(|n| n.to_str())
            .is_some_and(|n| n.ends_with("._pth"));
        if !is_pth {
            continue;
        }
        let raw = tokio::fs::read_to_string(&path).await?;
        let mut lines: Vec<String> = raw
            .lines()
            .map(|l| {
                if l.trim() == "#import site" {
                    "import site".to_string()
                } else {
                    l.to_string()
                }
            })
            .collect();
        if !lines.iter().any(|l| l.trim().eq_ignore_ascii_case("Lib\\site-packages")) {
            lines.push("Lib\\site-packages".to_string());
        }
        if !lines.iter().any(|l| l.trim() == "import site") {
            lines.push("import site".to_string());
        }
        tokio::fs::write(&path, format!("{}\r\n", lines.join("\r\n"))).await?;
    }
    Ok(())
}

async fn install_python_spider_deps(
    client: &reqwest::Client,
    py_dir: &Path,
    py_exe: &Path,
) -> Result<()> {
    let get_pip = py_dir.join("_get-pip.py");
    let get_pip_urls = vec![
        "https://gh-proxy.com/https://raw.githubusercontent.com/pypa/get-pip/main/public/get-pip.py".to_string(),
        "https://ghfast.top/https://raw.githubusercontent.com/pypa/get-pip/main/public/get-pip.py".to_string(),
        "https://bootstrap.pypa.io/get-pip.py".to_string(),
    ];
    download_with_mirrors_progress(client, &get_pip_urls, &get_pip, |_, _| {}).await?;

    let mut pip_cmd = Command::new(py_exe);
    pip_cmd
        .arg(&get_pip)
        .args([
            "--no-warn-script-location",
            "-i",
            "https://mirrors.aliyun.com/pypi/simple/",
            "--trusted-host",
            "mirrors.aliyun.com",
            "--extra-index-url",
            "https://pypi.tuna.tsinghua.edu.cn/simple",
            "--trusted-host",
            "pypi.tuna.tsinghua.edu.cn",
            "--timeout",
            "20",
            "--retries",
            "2",
        ])
        .kill_on_drop(true)
        .current_dir(py_dir);
    #[cfg(windows)]
    pip_cmd.creation_flags(CREATE_NO_WINDOW);
    let pip_out = tokio::time::timeout(Duration::from_secs(90), pip_cmd.output())
        .await
        .map_err(|_| anyhow!("get-pip.py timed out after 90s"))?
        .context("run get-pip.py")?;
    let _ = tokio::fs::remove_file(&get_pip).await;
    if !pip_out.status.success() {
        return Err(anyhow!(
            "get-pip failed ({}): {}",
            pip_out.status,
            String::from_utf8_lossy(&pip_out.stderr).trim()
        ));
    }

    let mut pkg_cmd = Command::new(py_exe);
    pkg_cmd
        .args([
            "-m",
            "pip",
            "install",
            "--no-warn-script-location",
            "-i",
            "https://mirrors.aliyun.com/pypi/simple/",
            "--trusted-host",
            "mirrors.aliyun.com",
            "--extra-index-url",
            "https://pypi.tuna.tsinghua.edu.cn/simple",
            "--trusted-host",
            "pypi.tuna.tsinghua.edu.cn",
            "--timeout",
            "20",
            "--retries",
            "2",
            "requests",
            "pycryptodome",
            "beautifulsoup4",
        ])
        .kill_on_drop(true)
        .current_dir(py_dir);
    #[cfg(windows)]
    pkg_cmd.creation_flags(CREATE_NO_WINDOW);
    let pkg_out = tokio::time::timeout(Duration::from_secs(90), pkg_cmd.output())
        .await
        .map_err(|_| anyhow!("pip install spider deps timed out after 90s"))?
        .context("pip install spider deps")?;
    if !pkg_out.status.success() {
        return Err(anyhow!(
            "pip install failed ({}): {}",
            pkg_out.status,
            String::from_utf8_lossy(&pkg_out.stderr).trim()
        ));
    }
    Ok(())
}

async fn resolve_tuna_jre17_url(client: &reqwest::Client) -> Option<String> {
    let dir_url = "https://mirrors.tuna.tsinghua.edu.cn/Adoptium/17/jre/x64/windows/";
    let resp = tokio::time::timeout(
        Duration::from_secs(8),
        client
            .get(dir_url)
            .header(reqwest::header::USER_AGENT, "SolisReel")
            .send(),
    )
    .await
    .ok()?
    .ok()?;
    if !resp.status().is_success() {
        return None;
    }
    let body = tokio::time::timeout(Duration::from_secs(8), resp.text())
        .await
        .ok()?
        .ok()?;
    let mut best: Option<String> = None;
    let marker = "href=\"OpenJDK17U-jre_x64_windows_hotspot_";
    let mut rest = body.as_str();
    while let Some(pos) = rest.find(marker) {
        let after = &rest[pos + 6..]; // starts with OpenJDK17U-...
        if let Some(end) = after.find('"') {
            let name = &after[..end];
            if name.ends_with(".zip") {
                best = Some(format!("{dir_url}{name}"));
            }
            rest = &after[end + 1..];
        } else {
            break;
        }
    }
    best
}

async fn install_dex2jar<F>(
    client: &reqwest::Client,
    zip_path: &Path,
    dest_dir: &Path,
    on_progress: &mut F,
) -> Result<()>
where
    F: FnMut(u8, &str),
{
    if find_file_recursive(dest_dir, "d2j-dex2jar.bat").is_some() {
        on_progress(83, "dex2jar 已就绪，继续安装...");
        return Ok(());
    }
    let dex2jar_urls = vec![
        "https://gh-proxy.com/https://github.com/pxb1988/dex2jar/releases/download/v2.4/dex-tools-v2.4.zip".to_string(),
        "https://gh-proxy.org/https://github.com/pxb1988/dex2jar/releases/download/v2.4/dex-tools-v2.4.zip".to_string(),
        "https://github.com/pxb1988/dex2jar/releases/download/v2.4/dex-tools-v2.4.zip".to_string(),
    ];
    download_with_mirrors_progress(client, &dex2jar_urls, zip_path, |dl, total| {
        let dl_mb = dl as f64 / (1024.0 * 1024.0);
        if total > 0 {
            let ratio = (dl as f64 / total as f64).min(1.0);
            let pct = (ratio * 100.0).round() as u8;
            let overall = 70 + (ratio * 12.0).round() as u8;
            let total_mb = total as f64 / (1024.0 * 1024.0);
            on_progress(
                overall.min(82),
                &format!("下载 dex2jar {pct}% ({dl_mb:.1}/{total_mb:.1} MB)"),
            );
        } else {
            on_progress(75, &format!("下载 dex2jar ({dl_mb:.1} MB)"));
        }
    })
    .await?;
    let mut magic = [0u8; 4];
    let valid_zip = std::fs::File::open(zip_path)
        .and_then(|mut f| std::io::Read::read(&mut f, &mut magic))
        .map(|n| n >= 2 && &magic[..2] == b"PK")
        .unwrap_or(false);
    if !valid_zip {
        let _ = tokio::fs::remove_file(zip_path).await;
        return Err(anyhow!("dex2jar 下载文件无效（非 ZIP 压缩包）"));
    }
    on_progress(83, "正在解压 dex2jar...");
    if dest_dir.exists() {
        let _ = tokio::fs::remove_dir_all(dest_dir).await;
    }
    extract_zip(zip_path, dest_dir).await?;
    let _ = tokio::fs::remove_file(zip_path).await;
    Ok(())
}

async fn download_with_mirrors_progress<F>(
    client: &reqwest::Client,
    urls: &[String],
    dest: &Path,
    mut on_progress: F,
) -> Result<()>
where
    F: FnMut(u64, u64),
{
    let mut last_err: Option<anyhow::Error> = None;
    for url in urls {
        match download_to_file_with_progress(client, url, dest, &mut on_progress).await {
            Ok(()) => return Ok(()),
            Err(err) => {
                last_err = Some(err);
            }
        }
    }
    Err(last_err.unwrap_or_else(|| anyhow!("no download mirror URLs provided")))
}

async fn download_to_file_with_progress<F>(
    client: &reqwest::Client,
    url: &str,
    dest: &Path,
    mut on_progress: F,
) -> Result<()>
where
    F: FnMut(u64, u64),
{
    use futures_util::StreamExt;
    use tokio::io::AsyncWriteExt;

    if let Some(parent) = dest.parent() {
        tokio::fs::create_dir_all(parent)
            .await
            .with_context(|| format!("create parent dir {}", parent.display()))?;
    }

    let response = tokio::time::timeout(
        Duration::from_secs(15),
        client
            .get(url)
            .header(reqwest::header::USER_AGENT, "SolisReel")
            .send(),
    )
    .await
    .map_err(|_| anyhow!("connect/header timeout (15s) for {url}"))?
    .with_context(|| format!("request {url}"))?;

    let status = response.status();
    if !status.is_success() {
        return Err(anyhow!("download {url} failed with HTTP {status}"));
    }

    let total_bytes = response.content_length().unwrap_or(0);
    let part_name = format!(
        "{}.part",
        dest.file_name()
            .and_then(|n| n.to_str())
            .unwrap_or("download")
    );
    let part_path = dest.with_file_name(part_name);
    if part_path.exists() {
        let _ = tokio::fs::remove_file(&part_path).await;
    }

    let mut file = tokio::fs::File::create(&part_path)
        .await
        .with_context(|| format!("create temp file {}", part_path.display()))?;
    let mut stream = response.bytes_stream();
    let mut downloaded_bytes: u64 = 0;
    let mut last_reported: u64 = 0;
    const REPORT_INTERVAL: u64 = 256 * 1024;

    loop {
        let next = tokio::time::timeout(Duration::from_secs(15), stream.next())
            .await
            .map_err(|_| anyhow!("download stalled (15s no data) from {url}"))?;
        let Some(chunk) = next else {
            break;
        };
        let bytes = chunk.with_context(|| format!("read response chunk from {url}"))?;
        file.write_all(&bytes)
            .await
            .with_context(|| format!("write chunk to {}", part_path.display()))?;
        downloaded_bytes += bytes.len() as u64;
        if downloaded_bytes.saturating_sub(last_reported) >= REPORT_INTERVAL {
            last_reported = downloaded_bytes;
            on_progress(downloaded_bytes, total_bytes);
        }
    }
    on_progress(downloaded_bytes, total_bytes);

    file.flush().await?;
    file.sync_all().await?;
    drop(file);

    if dest.exists() {
        let _ = tokio::fs::remove_file(dest).await;
    }
    tokio::fs::rename(&part_path, dest)
        .await
        .with_context(|| format!("rename {} to {}", part_path.display(), dest.display()))?;
    Ok(())
}

#[allow(dead_code)]
async fn download_to_file(client: &reqwest::Client, url: &str, dest: &Path) -> Result<()> {
    download_to_file_with_progress(client, url, dest, |_, _| {}).await
}

pub(crate) async fn extract_zip(zip_path: &Path, dest_dir: &Path) -> Result<()> {
    tokio::fs::create_dir_all(dest_dir)
        .await
        .with_context(|| format!("create extract dir {}", dest_dir.display()))?;

    let output = if cfg!(target_os = "windows") {
        let mut tar = Command::new("tar.exe");
        tar.arg("-xf").arg(zip_path).arg("-C").arg(dest_dir);
        #[cfg(windows)]
        tar.creation_flags(CREATE_NO_WINDOW);
        if let Ok(status) = tar.status().await {
            if status.success() {
                return Ok(());
            }
        }
        let zip_str = zip_path.to_string_lossy().replace('\'', "''");
        let dest_str = dest_dir.to_string_lossy().replace('\'', "''");
        let ps_cmd = format!(
            "Expand-Archive -LiteralPath '{}' -DestinationPath '{}' -Force",
            zip_str, dest_str
        );
        let mut ps = Command::new("powershell");
        ps.args(["-NoProfile", "-Command", &ps_cmd]);
        #[cfg(windows)]
        ps.creation_flags(CREATE_NO_WINDOW);
        ps.output()
            .await
            .context("run powershell Expand-Archive")?
    } else {
        Command::new("unzip")
            .arg("-oq")
            .arg(zip_path)
            .arg("-d")
            .arg(dest_dir)
            .output()
            .await
            .context("run unzip -oq")?
    };

    if !output.status.success() {
        let stderr = String::from_utf8_lossy(&output.stderr);
        return Err(anyhow!(
            "extract {} failed ({}): {}",
            zip_path.display(),
            output.status,
            stderr.trim()
        ));
    }
    Ok(())
}

fn find_bundled_jvm_bridge_jar() -> Option<PathBuf> {
    let mut candidates = Vec::new();
    if let Ok(exe) = std::env::current_exe() {
        if let Some(dir) = exe.parent() {
            candidates.push(dir.join("runtimes").join("jvm").join("spider-jvm-bridge.jar"));
            candidates.push(dir.join("spider-jvm-bridge.jar"));
        }
    }
    if let Ok(cwd) = std::env::current_dir() {
        candidates.push(cwd.join("runtimes").join("jvm").join("spider-jvm-bridge.jar"));
        candidates.push(cwd.join("spider-jvm-bridge.jar"));
    }
    candidates.into_iter().find(|p| p.is_file())
}

fn resolve_jvm_bridge_jar(runtimes_dir: &Path) -> Option<PathBuf> {
    let primary = runtimes_dir.join("jvm").join("spider-jvm-bridge.jar");
    if let Some(bundled) = find_bundled_jvm_bridge_jar() {
        if !primary.is_file() || should_sync_file(&bundled, &primary) {
            return Some(bundled);
        }
        return Some(primary);
    }
    if primary.is_file() {
        return Some(primary);
    }
    let fallback = runtimes_dir.join("java").join("spider-jvm-bridge.jar");
    if fallback.is_file() {
        return Some(fallback);
    }
    None
}

fn should_sync_file(src: &Path, dst: &Path) -> bool {
    if !src.is_file() {
        return false;
    }
    let Ok(src_meta) = std::fs::metadata(src) else {
        return false;
    };
    match std::fs::metadata(dst) {
        Ok(dst_meta) => src_meta.len() != dst_meta.len(),
        Err(_) => true,
    }
}

fn sync_file_if_changed(src: &Path, dst: &Path) {
    if should_sync_file(src, dst) {
        if let Some(parent) = dst.parent() {
            let _ = std::fs::create_dir_all(parent);
        }
        let _ = std::fs::copy(src, dst);
    }
}

fn sync_dir_recursive(src: &Path, dst: &Path) {
    let Ok(entries) = std::fs::read_dir(src) else {
        return;
    };
    let _ = std::fs::create_dir_all(dst);
    for entry in entries.flatten() {
        let s_path = entry.path();
        let d_path = dst.join(entry.file_name());
        if s_path.is_dir() {
            let name = entry.file_name();
            if name == "__pycache__" {
                continue;
            }
            sync_dir_recursive(&s_path, &d_path);
        } else {
            sync_file_if_changed(&s_path, &d_path);
        }
    }
}

fn find_file_recursive(root: &Path, filename: &str) -> Option<PathBuf> {
    let entries = std::fs::read_dir(root).ok()?;
    for entry in entries.flatten() {
        let path = entry.path();
        if path.is_dir() {
            if let Some(found) = find_file_recursive(&path, filename) {
                return Some(found);
            }
        } else if path
            .file_name()
            .and_then(|n| n.to_str())
            .map(|n| n.eq_ignore_ascii_case(filename))
            .unwrap_or(false)
        {
            return Some(path);
        }
    }
    None
}
