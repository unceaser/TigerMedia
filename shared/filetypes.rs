//! Media file types, shared by the player (dialogs, folder playlists, uninstall)
//! and the installer (file associations).
#![allow(dead_code)]

pub const VIDEO_EXT: &[&str] = &[
    "mp4", "mkv", "avi", "mov", "wmv", "flv", "webm", "m4v", "mpg", "mpeg", "ts", "m2ts", "mts",
    "3gp", "ogv", "vob", "divx", "asf", "rmvb", "f4v",
];

pub const AUDIO_EXT: &[&str] = &[
    "mp3", "flac", "wav", "aac", "m4a", "ogg", "oga", "opus", "wma", "aiff", "aif", "ape", "alac",
    "mka", "wv", "ac3", "dts", "amr", "mid", "m4b",
];

pub const PLAYLIST_EXT: &[&str] = &["m3u", "m3u8", "pls", "cue"];

/// Registry names used for the "Open with" integration.
pub const PROG_ID: &str = "TPlayer.Media";
pub const APP_EXE: &str = "TPlayer.exe";
pub const UNINSTALL_KEY: &str = r"Software\Microsoft\Windows\CurrentVersion\Uninstall\TPlayer";
pub const APP_PATHS_KEY: &str = r"Software\Microsoft\Windows\CurrentVersion\App Paths\TPlayer.exe";
pub const CAPABILITIES_KEY: &str = r"Software\TPlayer\Capabilities";
pub const APP_KEY: &str = r"Software\TPlayer";
pub const REGISTERED_APPS_KEY: &str = r"Software\RegisteredApplications";
pub const CLASSES_KEY: &str = r"Software\Classes";

/// Every extension TPlayer offers itself for.
pub fn associated_extensions() -> impl Iterator<Item = &'static str> {
    VIDEO_EXT.iter().chain(AUDIO_EXT).chain(PLAYLIST_EXT).copied()
}
