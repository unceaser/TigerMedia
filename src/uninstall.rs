//! `TPlayer.exe --uninstall`: removes everything the installer created.
//! Registered as the UninstallString, so it runs from Windows "Installed apps".

use std::{
    os::windows::process::CommandExt,
    path::PathBuf,
    process::Command,
};

use windows_sys::Win32::UI::{
    Shell::{SHChangeNotify, SHCNE_ASSOCCHANGED, SHCNF_IDLIST},
    WindowsAndMessaging::{MessageBoxW, IDYES, MB_ICONINFORMATION, MB_ICONQUESTION, MB_YESNO},
};
use winreg::{enums::HKEY_CURRENT_USER, RegKey};

use crate::filetypes::*;

const CREATE_NO_WINDOW: u32 = 0x0800_0000;

fn wide(text: &str) -> Vec<u16> {
    text.encode_utf16().chain(std::iter::once(0)).collect()
}

fn message(text: &str, flags: u32) -> i32 {
    unsafe {
        MessageBoxW(
            std::ptr::null_mut(),
            wide(text).as_ptr(),
            wide("TPlayer").as_ptr(),
            flags,
        )
    }
}

pub fn run() {
    if message(
        "Remove TPlayer and its settings from this computer?",
        MB_YESNO | MB_ICONQUESTION,
    ) != IDYES
    {
        return;
    }

    remove_registry();
    remove_shortcuts();

    // Settings, WebView data and the shader cache.
    if let Some(local) = std::env::var_os("LOCALAPPDATA") {
        let _ = std::fs::remove_dir_all(PathBuf::from(local).join("com.tplayer.app"));
    }

    // Shown before the file cleanup starts: while this message is open the executable is still locked.
    message("TPlayer has been removed.", MB_ICONINFORMATION);

    // The running executable cannot delete itself: a detached command removes the
    // installed files a moment after this process exits. Only TPlayer's own files and
    // folders are deleted; the install folder itself goes only if it ends up empty.
    if let Some(dir) = std::env::current_exe()
        .ok()
        .and_then(|exe| exe.parent().map(PathBuf::from))
    {
        let d = dir.display();
        let _ = Command::new("cmd")
            .raw_arg(format!(
                r#"/s /c "ping -n 3 127.0.0.1 >nul & del /q "{d}\{APP_EXE}" & rmdir /s /q "{d}\mpv" & rmdir /s /q "{d}\fonts" & rmdir "{d}"""#
            ))
            .current_dir(std::env::temp_dir())
            .creation_flags(CREATE_NO_WINDOW)
            .spawn();
    }
}

fn remove_registry() {
    let hkcu = RegKey::predef(HKEY_CURRENT_USER);

    if let Ok(classes) = hkcu.open_subkey(CLASSES_KEY) {
        let _ = classes.delete_subkey_all(PROG_ID);
        let _ = classes.delete_subkey_all(format!(r"Applications\{APP_EXE}"));
    }
    for ext in associated_extensions() {
        let path = format!(r"{CLASSES_KEY}\.{ext}\OpenWithProgids");
        if let Ok(key) = hkcu.open_subkey_with_flags(&path, winreg::enums::KEY_SET_VALUE) {
            let _ = key.delete_value(PROG_ID);
        }
    }
    if let Ok(key) = hkcu.open_subkey_with_flags(REGISTERED_APPS_KEY, winreg::enums::KEY_SET_VALUE)
    {
        let _ = key.delete_value("TPlayer");
    }
    let _ = hkcu.delete_subkey_all(APP_KEY);
    let _ = hkcu.delete_subkey_all(APP_PATHS_KEY);
    let _ = hkcu.delete_subkey_all(UNINSTALL_KEY);

    unsafe { SHChangeNotify(SHCNE_ASSOCCHANGED as i32, SHCNF_IDLIST, std::ptr::null(), std::ptr::null()) };
}

fn remove_shortcuts() {
    let script = "foreach ($f in 'Programs','Desktop') { \
                  Remove-Item (Join-Path ([Environment]::GetFolderPath($f)) 'TPlayer.lnk') -ErrorAction SilentlyContinue }";
    let _ = Command::new("powershell")
        .args(["-NoProfile", "-NonInteractive", "-Command", script])
        .creation_flags(CREATE_NO_WINDOW)
        .status();
}
