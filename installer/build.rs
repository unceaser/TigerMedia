fn main() {
    // The payload (dist/TPlayer.zip) is embedded into the installer; rebuild when it changes.
    println!("cargo:rerun-if-changed=../dist/TPlayer.zip");
    tauri_build::build();
}
