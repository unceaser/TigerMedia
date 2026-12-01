use std::{
    env, fs,
    path::{Path, PathBuf},
};

fn main() {
    copy_runtime("mpv", &["exe", "dll", "conf"]);
    copy_runtime("fonts", &["ttf", "otf", "txt"]);
    tauri_build::build();
}

/// Copies a runtime folder (vendor/<name>) next to the built executable, so that
/// `cargo run` and the release build find it at `<exe dir>/<name>`.
fn copy_runtime(name: &str, extensions: &[&str]) {
    println!("cargo:rerun-if-changed=vendor/{name}");

    let manifest_dir = PathBuf::from(env::var("CARGO_MANIFEST_DIR").unwrap());
    let src = manifest_dir.join("vendor").join(name);
    if !src.is_dir() {
        println!("cargo:warning=vendor/{name} not found - run scripts/fetch-deps.ps1");
        return;
    }

    // OUT_DIR = target/<profile>/build/<pkg>-<hash>/out
    let out_dir = PathBuf::from(env::var("OUT_DIR").unwrap());
    let Some(profile_dir) = out_dir.ancestors().nth(3) else {
        return;
    };
    let dst = profile_dir.join(name);
    let _ = fs::create_dir_all(&dst);

    let Ok(entries) = fs::read_dir(&src) else {
        return;
    };
    for entry in entries.flatten() {
        let path = entry.path();
        if path.is_file() && has_extension(&path, extensions) {
            copy_if_changed(&path, &dst.join(entry.file_name()));
        }
    }
}

fn has_extension(path: &Path, extensions: &[&str]) -> bool {
    path.extension()
        .and_then(|e| e.to_str())
        .map(|e| extensions.contains(&e.to_ascii_lowercase().as_str()))
        .unwrap_or(false)
}

fn copy_if_changed(src: &Path, dst: &Path) {
    let up_to_date = match (fs::metadata(src), fs::metadata(dst)) {
        (Ok(a), Ok(b)) => a.len() == b.len(),
        _ => false,
    };
    if !up_to_date {
        if let Err(err) = fs::copy(src, dst) {
            println!("cargo:warning=failed to copy {}: {err}", src.display());
        }
    }
}
