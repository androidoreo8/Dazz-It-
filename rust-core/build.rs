fn main() {
    if std::env::var("CARGO_CFG_TARGET_OS").as_deref() == Ok("android") {
        // oboe-sys links libc++_static. Its ABI support lives in a separate
        // NDK archive. Catch missing symbols here instead of at System.load.
        for flag in ["-lc++_static", "-lc++abi", "-lunwind", "-Wl,-z,defs"] {
            println!("cargo:rustc-link-arg-cdylib={flag}");
        }
    }
}
