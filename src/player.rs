//! mpv backend: spawns the mpv process embedded into a native child window
//! and talks to it over its JSON IPC named pipe.

use std::{
    ffi::c_void,
    os::windows::{io::AsRawHandle, process::CommandExt},
    path::PathBuf,
    process::{Child, Command},
    sync::{Arc, Mutex},
    time::Duration,
};

use serde_json::{json, Value};
use tauri::{AppHandle, Emitter};
use tokio::{
    io::{AsyncBufReadExt, AsyncWriteExt, BufReader},
    net::windows::named_pipe::{ClientOptions, NamedPipeClient},
    sync::mpsc,
};
use windows_sys::Win32::{
    Foundation::HWND,
    System::JobObjects::{
        AssignProcessToJobObject, CreateJobObjectW, JobObjectExtendedLimitInformation,
        SetInformationJobObject, JOBOBJECT_EXTENDED_LIMIT_INFORMATION,
        JOB_OBJECT_LIMIT_KILL_ON_JOB_CLOSE,
    },
    UI::WindowsAndMessaging::{
        CreateWindowExW, SetWindowPos, HWND_BOTTOM, SWP_NOACTIVATE, WS_CHILD, WS_CLIPCHILDREN,
        WS_VISIBLE,
    },
};

const CREATE_NO_WINDOW: u32 = 0x0800_0000;
const SS_BLACKRECT: u32 = 0x0004;

pub struct Player {
    tx: mpsc::UnboundedSender<String>,
    status: Arc<Mutex<&'static str>>,
    child: Mutex<Option<Child>>,
    /// Native child window that hosts mpv's video output (stored as isize to be Send + Sync).
    host: isize,
}

impl Player {
    /// Current backend state: "starting" | "ready" | "missing" | "exited".
    pub fn status(&self) -> &'static str {
        *self.status.lock().unwrap()
    }

    /// Sends an mpv command, e.g. `["loadfile", "C:/video.mkv"]`.
    pub fn command(&self, args: Vec<Value>) {
        let _ = self.tx.send(json!({ "command": args }).to_string());
    }

    /// Keeps the video surface the same size as the window's client area.
    pub fn resize(&self, width: u32, height: u32) {
        if self.host == 0 {
            return;
        }
        unsafe {
            SetWindowPos(
                self.host as HWND,
                HWND_BOTTOM,
                0,
                0,
                width as i32,
                height as i32,
                SWP_NOACTIVATE,
            );
        }
    }

    pub fn shutdown(&self) {
        let _ = self.tx.send(json!({ "command": ["quit"] }).to_string());
        if let Some(mut child) = self.child.lock().unwrap().take() {
            let _ = child.kill();
        }
    }
}

/// Creates the video host window inside `parent` and launches mpv into it.
pub fn start(app: &AppHandle, parent: isize, width: u32, height: u32) -> Player {
    let (tx, rx) = mpsc::unbounded_channel::<String>();
    let status = Arc::new(Mutex::new("starting"));

    let host = create_host_window(parent, width, height);
    let pipe = format!(r"\\.\pipe\tplayer-mpv-{}", std::process::id());

    let child = match find_mpv() {
        Some(mpv) if host != 0 => spawn_mpv(&mpv, host, &pipe),
        _ => None,
    };

    match &child {
        Some(child) => {
            kill_with_parent(child);
            tauri::async_runtime::spawn(run_ipc(app.clone(), pipe, rx, status.clone()));
        }
        None => *status.lock().unwrap() = "missing",
    }

    Player {
        tx,
        status,
        child: Mutex::new(child),
        host,
    }
}

fn create_host_window(parent: isize, width: u32, height: u32) -> isize {
    let class: Vec<u16> = "STATIC\0".encode_utf16().collect();
    unsafe {
        let hwnd = CreateWindowExW(
            0,
            class.as_ptr(),
            std::ptr::null(),
            // No WS_CLIPSIBLINGS: the webview sits above this window and must not clip it away.
            WS_CHILD | WS_VISIBLE | WS_CLIPCHILDREN | SS_BLACKRECT,
            0,
            0,
            width as i32,
            height as i32,
            parent as HWND,
            std::ptr::null_mut(),
            std::ptr::null_mut(),
            std::ptr::null(),
        );
        if !hwnd.is_null() {
            // Keep the video below the (transparent) webview that draws the UI.
            SetWindowPos(
                hwnd,
                HWND_BOTTOM,
                0,
                0,
                width as i32,
                height as i32,
                SWP_NOACTIVATE,
            );
        }
        hwnd as isize
    }
}

/// Looks for mpv next to the executable first, then on PATH.
fn find_mpv() -> Option<PathBuf> {
    let mut candidates = Vec::new();
    if let Some(dir) = exe_dir() {
        candidates.push(dir.join("mpv").join("mpv.exe"));
        candidates.push(dir.join("mpv.exe"));
    }
    if let Some(paths) = std::env::var_os("PATH") {
        candidates.extend(std::env::split_paths(&paths).map(|p| p.join("mpv.exe")));
    }
    candidates.into_iter().find(|p| p.is_file())
}

fn exe_dir() -> Option<PathBuf> {
    std::env::current_exe().ok()?.parent().map(PathBuf::from)
}

fn spawn_mpv(mpv: &PathBuf, host: isize, pipe: &str) -> Option<Child> {
    let mut cmd = Command::new(mpv);
    cmd.arg(format!("--wid={host}"))
        .arg(format!("--input-ipc-server={pipe}"))
        .args([
            "--no-config",
            "--idle=yes",
            "--force-window=yes",
            "--keep-open=yes",
            "--no-terminal",
            "--no-osc",
            "--no-osd-bar",
            "--osd-level=0",
            "--no-input-default-bindings",
            "--input-vo-keyboard=no",
            "--input-cursor=no",
            "--cursor-autohide=no",
            "--hwdec=auto-safe",
            "--volume-max=100",
            "--background-color=#000000",
            "--sub-auto=fuzzy",
            "--ytdl=yes",
            // Faster start: Direct3D 11 only (no Vulkan probing) and none of the
            // built-in scripts that this UI replaces.
            "--gpu-api=d3d11",
            "--load-stats-overlay=no",
            "--load-console=no",
            "--load-auto-profiles=no",
            "--load-select=no",
            "--load-positioning=no",
            "--load-commands=no",
        ]);

    // Compiled video shaders are cached between runs, which shortens the time to the first frame.
    if let Some(cache) = std::env::var_os("LOCALAPPDATA")
        .map(|dir| PathBuf::from(dir).join("com.tplayer.app").join("shader-cache"))
    {
        if std::fs::create_dir_all(&cache).is_ok() {
            cmd.arg("--gpu-shader-cache=yes");
            cmd.arg(format!("--gpu-shader-cache-dir={}", cache.display()));
        }
    }

    // Prefer a yt-dlp shipped with the app; otherwise mpv finds the one on PATH.
    if let Some(dir) = exe_dir() {
        for candidate in [dir.join("yt-dlp.exe"), dir.join("mpv").join("yt-dlp.exe")] {
            if candidate.is_file() {
                cmd.arg(format!(
                    "--script-opts=ytdl_hook-ytdl_path={}",
                    candidate.display()
                ));
                break;
            }
        }
    }

    // Subtitles use the bundled Montserrat font (plain-text subtitles; styled ASS keeps its own fonts).
    cmd.arg("--sub-font=Montserrat");
    if let Some(fonts) = exe_dir().map(|dir| dir.join("fonts")).filter(|p| p.is_dir()) {
        cmd.arg(format!("--sub-fonts-dir={}", fonts.display()));
    }

    // Diagnostics: set TPLAYER_MPV_LOG=<file> to get a verbose mpv log.
    if let Some(log) = std::env::var_os("TPLAYER_MPV_LOG") {
        cmd.arg(format!("--log-file={}", PathBuf::from(log).display()));
    }

    cmd.creation_flags(CREATE_NO_WINDOW).spawn().ok()
}

/// Puts mpv into a job object so it can never outlive the player, even after a crash.
fn kill_with_parent(child: &Child) {
    unsafe {
        let job = CreateJobObjectW(std::ptr::null(), std::ptr::null());
        if job.is_null() {
            return;
        }
        let mut info: JOBOBJECT_EXTENDED_LIMIT_INFORMATION = std::mem::zeroed();
        info.BasicLimitInformation.LimitFlags = JOB_OBJECT_LIMIT_KILL_ON_JOB_CLOSE;
        SetInformationJobObject(
            job,
            JobObjectExtendedLimitInformation,
            &info as *const _ as *const c_void,
            std::mem::size_of::<JOBOBJECT_EXTENDED_LIMIT_INFORMATION>() as u32,
        );
        AssignProcessToJobObject(job, child.as_raw_handle() as _);
        // The job handle is intentionally leaked: it closes when this process exits.
    }
}

async fn connect(pipe: &str) -> Option<NamedPipeClient> {
    // mpv opens its pipe a few milliseconds after it starts, so poll quickly (up to ~10 s).
    for _ in 0..2000 {
        if let Ok(client) = ClientOptions::new().open(pipe) {
            return Some(client);
        }
        tokio::time::sleep(Duration::from_millis(5)).await;
    }
    None
}

async fn run_ipc(
    app: AppHandle,
    pipe: String,
    mut rx: mpsc::UnboundedReceiver<String>,
    status: Arc<Mutex<&'static str>>,
) {
    let Some(client) = connect(&pipe).await else {
        *status.lock().unwrap() = "exited";
        let _ = app.emit("player-status", "exited");
        return;
    };

    let (reader, mut writer) = tokio::io::split(client);
    *status.lock().unwrap() = "ready";
    let _ = app.emit("player-status", "ready");

    let write_task = tauri::async_runtime::spawn(async move {
        while let Some(mut line) = rx.recv().await {
            line.push('\n');
            if writer.write_all(line.as_bytes()).await.is_err() {
                break;
            }
        }
    });

    let mut lines = BufReader::new(reader).lines();
    while let Ok(Some(line)) = lines.next_line().await {
        let Ok(message) = serde_json::from_str::<Value>(&line) else {
            continue;
        };
        if message.get("event").is_some() {
            let _ = app.emit("mpv-event", message);
        }
    }

    write_task.abort();
    *status.lock().unwrap() = "exited";
    let _ = app.emit("player-status", "exited");
}
