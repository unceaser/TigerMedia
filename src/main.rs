#![cfg_attr(not(debug_assertions), windows_subsystem = "windows")]

#[path = "../shared/filetypes.rs"]
mod filetypes;
mod player;
mod uninstall;

use filetypes::{AUDIO_EXT, PLAYLIST_EXT, VIDEO_EXT};

use std::{
    cmp::Ordering,
    path::{Path, PathBuf},
};

use player::Player;
use serde_json::Value;
use tauri::{AppHandle, Emitter, Manager, RunEvent, State, WebviewWindow, WindowEvent};
use tauri_plugin_dialog::DialogExt;

const SUBTITLE_EXT: &[&str] = &["srt", "ass", "ssa", "vtt", "sub", "idx", "sup", "smi"];

/// Forwards a raw mpv command (e.g. `["loadfile", "<path or url>"]`).
#[tauri::command]
fn mpv(player: State<'_, Player>, args: Vec<Value>) {
    player.command(args);
}

#[tauri::command]
fn player_status(player: State<'_, Player>) -> &'static str {
    player.status()
}

/// Resizes the window to the shape of the video (given in pixels), so the picture fills it
/// without black bars. The window keeps its centre and always stays inside the screen.
#[tauri::command]
fn fit_window(window: WebviewWindow, width: f64, height: f64, cover: Option<bool>) {
    let cover = cover.unwrap_or(false);
    if width < 16.0 || height < 16.0 {
        return;
    }
    if window.is_fullscreen().unwrap_or(false) || window.is_maximized().unwrap_or(false) {
        return;
    }
    let Ok(Some(monitor)) = window.current_monitor() else {
        return;
    };
    let scale = monitor.scale_factor();
    let (screen_w, screen_h) = (monitor.size().width as f64, monitor.size().height as f64);
    let (origin_x, origin_y) = (monitor.position().x as f64, monitor.position().y as f64);
    let (min_w, min_h) = (480.0 * scale, 320.0 * scale);

    // Native size when it fits; shrunk to the limit when larger; enlarged when tiny.
    // A cover is kept smaller than a film: between 40% and 60% of the screen height.
    let (max_w, max_h, wanted_w, wanted_h) = if cover {
        (screen_w * 0.9, screen_h * 0.6, 0.0, screen_h * 0.4)
    } else {
        (screen_w * 0.9, screen_h * 0.86, screen_w * 0.45, 0.0)
    };
    let mut factor = (max_w / width).min(max_h / height).min(1.0);
    if width * factor < wanted_w || height * factor < wanted_h {
        let grow = (wanted_w / width).max(wanted_h / height);
        factor = grow.min(max_w / width).min(max_h / height);
    }
    let w = (width * factor).max(min_w).round();
    let h = (height * factor).max(min_h).round();

    let (center_x, center_y) = match (window.outer_position(), window.outer_size()) {
        (Ok(pos), Ok(size)) => (
            pos.x as f64 + size.width as f64 / 2.0,
            pos.y as f64 + size.height as f64 / 2.0,
        ),
        _ => (origin_x + screen_w / 2.0, origin_y + screen_h / 2.0),
    };
    let taskbar = 48.0 * scale;
    let x = (center_x - w / 2.0).clamp(origin_x, (origin_x + screen_w - w).max(origin_x));
    let y = (center_y - h / 2.0).clamp(origin_y, (origin_y + screen_h - taskbar - h).max(origin_y));

    let _ = window.set_size(tauri::PhysicalSize::new(w as u32, h as u32));
    let _ = window.set_position(tauri::PhysicalPosition::new(x as i32, y as i32));
}

/// Files passed on the command line ("Open with…").
#[tauri::command]
fn startup_files() -> Vec<String> {
    std::env::args()
        .skip(1)
        .filter(|arg| !arg.starts_with("--"))
        .collect()
}

#[derive(serde::Serialize)]
struct FolderMedia {
    files: Vec<String>,
    index: usize,
}

/// Lists every audio/video file that lives in the same folder as `path`
/// (naturally sorted), together with the position of `path` in that list.
#[tauri::command]
async fn folder_media(path: String) -> Option<FolderMedia> {
    let picked = PathBuf::from(&path);
    if !picked.is_file() {
        return None;
    }
    let dir = picked.parent()?;

    let mut files: Vec<PathBuf> = std::fs::read_dir(dir)
        .ok()?
        .flatten()
        .map(|entry| entry.path())
        .filter(|p| p.is_file() && (is_media(p) || *p == picked))
        .collect();
    // Videos first, then audio, each naturally sorted: the same order the playlist shows.
    files.sort_by(|a, b| {
        is_audio(a)
            .cmp(&is_audio(b))
            .then_with(|| natural_cmp(&file_name_lower(a), &file_name_lower(b)))
    });

    let index = files.iter().position(|p| *p == picked)?;
    Some(FolderMedia {
        files: files
            .into_iter()
            .map(|p| p.to_string_lossy().into_owned())
            .collect(),
        index,
    })
}

fn is_audio(path: &Path) -> bool {
    path.extension()
        .and_then(|e| e.to_str())
        .map(|e| AUDIO_EXT.contains(&e.to_ascii_lowercase().as_str()))
        .unwrap_or(false)
}

/// Audio file extensions, so the playlist can show "Video" and "Audio" sections.
#[tauri::command]
fn audio_extensions() -> Vec<&'static str> {
    AUDIO_EXT.to_vec()
}

fn is_media(path: &Path) -> bool {
    path.extension()
        .and_then(|e| e.to_str())
        .map(|e| {
            let e = e.to_ascii_lowercase();
            VIDEO_EXT.contains(&e.as_str()) || AUDIO_EXT.contains(&e.as_str())
        })
        .unwrap_or(false)
}

fn file_name_lower(path: &Path) -> String {
    path.file_name()
        .map(|n| n.to_string_lossy().to_lowercase())
        .unwrap_or_default()
}

/// Compares strings so that "track 2" sorts before "track 10".
fn natural_cmp(a: &str, b: &str) -> Ordering {
    let (mut a, mut b) = (a.chars().peekable(), b.chars().peekable());
    loop {
        match (a.peek().copied(), b.peek().copied()) {
            (None, None) => return Ordering::Equal,
            (None, _) => return Ordering::Less,
            (_, None) => return Ordering::Greater,
            (Some(x), Some(y)) if x.is_ascii_digit() && y.is_ascii_digit() => {
                let take_number =|it: &mut std::iter::Peekable<std::str::Chars>| {
                    let mut digits = String::new();
                    while let Some(c) = it.peek().copied().filter(char::is_ascii_digit) {
                        digits.push(c);
                        it.next();
                    }
                    digits.trim_start_matches('0').to_string()
                };
                let (na, nb) = (take_number(&mut a), take_number(&mut b));
                let ord = na.len().cmp(&nb.len()).then_with(|| na.cmp(&nb));
                if ord != Ordering::Equal {
                    return ord;
                }
            }
            (Some(x), Some(y)) => {
                if x != y {
                    return x.cmp(&y);
                }
                a.next();
                b.next();
            }
        }
    }
}

#[tauri::command]
async fn pick_media(
    app: AppHandle,
    window: WebviewWindow,
    labels: Vec<String>,
) -> Vec<String> {
    let label = |i: usize, fallback: &str| {
        labels
            .get(i)
            .cloned()
            .unwrap_or_else(|| fallback.to_string())
    };
    let all: Vec<&str> = VIDEO_EXT
        .iter()
        .chain(AUDIO_EXT)
        .chain(PLAYLIST_EXT)
        .copied()
        .collect();

    app.dialog()
        .file()
        .set_parent(&window)
        .add_filter(label(0, "Media files"), &all)
        .add_filter(label(1, "Video"), VIDEO_EXT)
        .add_filter(label(2, "Audio"), AUDIO_EXT)
        .add_filter(label(3, "All files"), &["*"])
        .blocking_pick_files()
        .unwrap_or_default()
        .into_iter()
        .map(|path| path.to_string())
        .collect()
}

#[tauri::command]
async fn pick_subtitle(app: AppHandle, window: WebviewWindow, label: String) -> Option<String> {
    app.dialog()
        .file()
        .set_parent(&window)
        .add_filter(label, SUBTITLE_EXT)
        .blocking_pick_file()
        .map(|path| path.to_string())
}

fn main() {
    if std::env::args().any(|arg| arg == "--uninstall") {
        uninstall::run();
        return;
    }

    tauri::Builder::default()
        // Opening another file while TPlayer is running hands the file to the running
        // window instead of starting a second player on top of the first one.
        .plugin(tauri_plugin_single_instance::init(|app, argv, _cwd| {
            let files: Vec<String> = argv
                .into_iter()
                .skip(1)
                .filter(|arg| !arg.starts_with("--"))
                .collect();
            if let Some(window) = app.get_webview_window("main") {
                let _ = window.unminimize();
                let _ = window.set_focus();
            }
            let _ = app.emit("open-files", files);
        }))
        .plugin(tauri_plugin_dialog::init())
        .setup(|app| {
            let window = app
                .get_webview_window("main")
                .expect("main window is defined in tauri.conf.json");
            let size = window.inner_size()?;
            let hwnd = window.hwnd()?.0 as isize;
            let player = player::start(app.handle(), hwnd, size.width, size.height);
            app.manage(player);
            Ok(())
        })
        .on_window_event(|window, event| {
            if let WindowEvent::Resized(size) = event {
                if let Some(player) = window.try_state::<Player>() {
                    player.resize(size.width, size.height);
                }
            }
        })
        .invoke_handler(tauri::generate_handler![
            mpv,
            player_status,
            startup_files,
            folder_media,
            fit_window,
            audio_extensions,
            pick_media,
            pick_subtitle
        ])
        .build(tauri::generate_context!())
        .expect("failed to start TPlayer")
        .run(|app, event| {
            if let RunEvent::Exit = event {
                if let Some(player) = app.try_state::<Player>() {
                    player.shutdown();
                }
            }
        });
}
