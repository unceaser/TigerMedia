//! TPlayer Setup: a single-file, per-user installer (no administrator rights needed).
//! It unpacks the embedded portable build, creates shortcuts and registers TPlayer
//! with Windows so that it shows up in "Open with" and in Settings > Default apps.

#![cfg_attr(not(debug_assertions), windows_subsystem = "windows")]

#[path = "../../shared/filetypes.rs"]
mod filetypes;

use std::{
    fs,
    io::{Cursor, Read, Write},
    os::windows::process::CommandExt,
    path::{Path, PathBuf},
    process::Command,
};

use filetypes::*;
use tauri::{AppHandle, Emitter, WebviewWindow};
use tauri_plugin_dialog::DialogExt;
use windows_sys::Win32::UI::Shell::{SHChangeNotify, SHCNE_ASSOCCHANGED, SHCNF_IDLIST};
use winreg::{enums::HKEY_CURRENT_USER, RegKey};

/// The portable build produced by build.ps1 (top-level folder "TPlayer").
static PAYLOAD: &[u8] = include_bytes!("../../dist/TPlayer.zip");

const VERSION: &str = env!("CARGO_PKG_VERSION");
const CREATE_NO_WINDOW: u32 = 0x0800_0000;

#[derive(serde::Serialize)]
struct Defaults {
    dir: String,
    version: &'static str,
    upgrade: bool,
}

/// Suggested install folder: the previous install location, or %LOCALAPPDATA%\Programs\TPlayer.
#[tauri::command]
fn defaults() -> Defaults {
    let previous = RegKey::predef(HKEY_CURRENT_USER)
        .open_subkey(UNINSTALL_KEY)
        .and_then(|key| key.get_value::<String, _>("InstallLocation"))
        .ok()
        .filter(|dir| !dir.is_empty());
    let upgrade = previous.is_some();
    let dir = previous.unwrap_or_else(|| {
        let base = std::env::var_os("LOCALAPPDATA")
            .map(PathBuf::from)
            .unwrap_or_else(std::env::temp_dir);
        base.join("Programs")
            .join("TPlayer")
            .to_string_lossy()
            .into_owned()
    });
    Defaults {
        dir,
        version: VERSION,
        upgrade,
    }
}

/// Folder picker. TPlayer always gets its own "TPlayer" folder inside the chosen one.
#[tauri::command]
async fn pick_dir(app: AppHandle, window: WebviewWindow) -> Option<String> {
    let picked = app
        .dialog()
        .file()
        .set_parent(&window)
        .blocking_pick_folder()?;
    let mut dir = PathBuf::from(picked.to_string());
    let is_own_folder = dir
        .file_name()
        .map(|name| name.to_string_lossy().eq_ignore_ascii_case("TPlayer"))
        .unwrap_or(false);
    if !is_own_folder {
        dir.push("TPlayer");
    }
    Some(dir.to_string_lossy().into_owned())
}

#[tauri::command]
async fn install(app: AppHandle, dir: String, desktop: bool, associate: bool) -> Result<(), String> {
    tauri::async_runtime::spawn_blocking(move || run_install(&app, Path::new(&dir), desktop, associate))
        .await
        .map_err(|err| err.to_string())?
}

#[tauri::command]
fn launch(app: AppHandle, dir: String) {
    let dir = PathBuf::from(dir);
    let _ = Command::new(dir.join(APP_EXE)).current_dir(&dir).spawn();
    app.exit(0);
}

fn run_install(app: &AppHandle, dir: &Path, desktop: bool, associate: bool) -> Result<(), String> {
    if !dir.is_absolute() {
        return Err("The install location must be a full path.".into());
    }

    // An upgrade must be able to overwrite the running player.
    let _ = Command::new("taskkill")
        .args(["/F", "/T", "/IM", APP_EXE])
        .creation_flags(CREATE_NO_WINDOW)
        .status();
    std::thread::sleep(std::time::Duration::from_millis(400));

    extract(app, dir).map_err(|err| format!("{err}"))?;
    let exe = dir.join(APP_EXE);
    if !exe.is_file() {
        return Err("The installation package is damaged.".into());
    }

    register(dir, &exe, associate).map_err(|err| format!("{err}"))?;
    create_shortcuts(dir, &exe, desktop);
    Ok(())
}

/// Unpacks the embedded archive into `dir`, reporting progress in bytes.
fn extract(app: &AppHandle, dir: &Path) -> std::io::Result<()> {
    let mut archive = zip::ZipArchive::new(Cursor::new(PAYLOAD))?;
    let total: u64 = (0..archive.len())
        .filter_map(|i| archive.by_index(i).ok().map(|entry| entry.size()))
        .sum();
    let mut done: u64 = 0;
    let mut last_percent = u64::MAX;
    let mut buffer = vec![0u8; 1 << 20];

    fs::create_dir_all(dir)?;
    for i in 0..archive.len() {
        let mut entry = archive.by_index(i)?;

        // Entry names look like "TPlayer\mpv\mpv.exe"; drop the top folder and
        // refuse anything that could escape the install folder.
        let name = entry.name().replace('\\', "/");
        let relative: PathBuf = name.split('/').skip(1).filter(|part| !part.is_empty()).collect();
        if relative.as_os_str().is_empty() {
            continue;
        }
        if relative
            .components()
            .any(|part| !matches!(part, std::path::Component::Normal(_)))
        {
            continue;
        }

        let target = dir.join(&relative);
        if name.ends_with('/') {
            fs::create_dir_all(&target)?;
            continue;
        }
        if let Some(parent) = target.parent() {
            fs::create_dir_all(parent)?;
        }

        let mut file = fs::File::create(&target)?;
        loop {
            let read = entry.read(&mut buffer)?;
            if read == 0 {
                break;
            }
            file.write_all(&buffer[..read])?;
            done += read as u64;
            let percent = if total > 0 { done * 100 / total } else { 100 };
            if percent != last_percent {
                last_percent = percent;
                let _ = app.emit("progress", percent);
            }
        }
    }
    Ok(())
}

fn folder_size_kb(dir: &Path) -> u32 {
    fn walk(dir: &Path) -> u64 {
        fs::read_dir(dir)
            .map(|entries| {
                entries
                    .flatten()
                    .map(|entry| {
                        let path = entry.path();
                        if path.is_dir() {
                            walk(&path)
                        } else {
                            entry.metadata().map(|m| m.len()).unwrap_or(0)
                        }
                    })
                    .sum()
            })
            .unwrap_or(0)
    }
    (walk(dir) / 1024) as u32
}

/// Per-user registry entries: uninstall information, "Open with" and Default apps.
fn register(dir: &Path, exe: &Path, associate: bool) -> std::io::Result<()> {
    let hkcu = RegKey::predef(HKEY_CURRENT_USER);
    let exe_str = exe.to_string_lossy().into_owned();
    let open_command = format!("\"{exe_str}\" \"%1\"");
    let icon = format!("\"{exe_str}\",0");

    // Installed apps (Settings > Apps) entry.
    let (key, _) = hkcu.create_subkey(UNINSTALL_KEY)?;
    key.set_value("DisplayName", &"TPlayer")?;
    key.set_value("DisplayVersion", &VERSION)?;
    key.set_value("Publisher", &"Y. Pylypchuk")?;
    key.set_value("DisplayIcon", &exe_str)?;
    key.set_value("InstallLocation", &dir.to_string_lossy().into_owned())?;
    key.set_value("UninstallString", &format!("\"{exe_str}\" --uninstall"))?;
    key.set_value("NoModify", &1u32)?;
    key.set_value("NoRepair", &1u32)?;
    key.set_value("EstimatedSize", &folder_size_kb(dir))?;

    // Lets "TPlayer" be started from Win+R and found by the shell.
    let (key, _) = hkcu.create_subkey(APP_PATHS_KEY)?;
    key.set_value("", &exe_str)?;
    key.set_value("Path", &dir.to_string_lossy().into_owned())?;

    // File type handler.
    let (key, _) = hkcu.create_subkey(format!(r"{CLASSES_KEY}\{PROG_ID}"))?;
    key.set_value("", &"TPlayer media file")?;
    key.set_value("FriendlyTypeName", &"TPlayer media file")?;
    let (sub, _) = key.create_subkey("DefaultIcon")?;
    sub.set_value("", &icon)?;
    let (sub, _) = key.create_subkey(r"shell\open")?;
    sub.set_value("FriendlyAppName", &"TPlayer")?;
    let (sub, _) = key.create_subkey(r"shell\open\command")?;
    sub.set_value("", &open_command)?;

    // Application registration ("Open with" > Choose another app).
    let (key, _) = hkcu.create_subkey(format!(r"{CLASSES_KEY}\Applications\{APP_EXE}"))?;
    key.set_value("FriendlyAppName", &"TPlayer")?;
    let (sub, _) = key.create_subkey("DefaultIcon")?;
    sub.set_value("", &icon)?;
    let (sub, _) = key.create_subkey(r"shell\open\command")?;
    sub.set_value("", &open_command)?;
    let (types, _) = key.create_subkey("SupportedTypes")?;
    for ext in associated_extensions() {
        types.set_value(format!(".{ext}"), &"")?;
    }

    if associate {
        // Suggested apps in "Open with" for every supported extension.
        for ext in associated_extensions() {
            let (key, _) = hkcu.create_subkey(format!(r"{CLASSES_KEY}\.{ext}\OpenWithProgids"))?;
            key.set_value(PROG_ID, &"")?;
        }

        // Settings > Apps > Default apps.
        let (key, _) = hkcu.create_subkey(CAPABILITIES_KEY)?;
        key.set_value("ApplicationName", &"TPlayer")?;
        key.set_value(
            "ApplicationDescription",
            &"Audio and video player. Developed by Y. Pylypchuk",
        )?;
        let (assoc, _) = key.create_subkey("FileAssociations")?;
        for ext in associated_extensions() {
            assoc.set_value(format!(".{ext}"), &PROG_ID)?;
        }
        let (key, _) = hkcu.create_subkey(REGISTERED_APPS_KEY)?;
        key.set_value("TPlayer", &CAPABILITIES_KEY)?;
    }

    unsafe {
        SHChangeNotify(
            SHCNE_ASSOCCHANGED as i32,
            SHCNF_IDLIST,
            std::ptr::null(),
            std::ptr::null(),
        )
    };
    Ok(())
}

/// Start menu shortcut (always) and desktop shortcut (optional).
fn create_shortcuts(dir: &Path, exe: &Path, desktop: bool) {
    let script = r#"
$shell = New-Object -ComObject WScript.Shell
$folders = @('Programs')
if ($env:TPLAYER_DESKTOP -eq '1') { $folders += 'Desktop' }
foreach ($folder in $folders) {
    $link = $shell.CreateShortcut((Join-Path ([Environment]::GetFolderPath($folder)) 'TPlayer.lnk'))
    $link.TargetPath = $env:TPLAYER_EXE
    $link.WorkingDirectory = $env:TPLAYER_DIR
    $link.Description = 'TPlayer - audio and video player'
    $link.Save()
}
"#;
    let _ = Command::new("powershell")
        .args(["-NoProfile", "-NonInteractive", "-ExecutionPolicy", "Bypass", "-Command", script])
        .env("TPLAYER_EXE", exe)
        .env("TPLAYER_DIR", dir)
        .env("TPLAYER_DESKTOP", if desktop { "1" } else { "0" })
        .creation_flags(CREATE_NO_WINDOW)
        .status();
}

fn main() {
    tauri::Builder::default()
        .plugin(tauri_plugin_dialog::init())
        .invoke_handler(tauri::generate_handler![defaults, pick_dir, install, launch])
        .run(tauri::generate_context!())
        .expect("failed to start TPlayer Setup");
}
