# Python 0.6.0 (RustPython) for Boldly Terminal

A WebAssembly package. On the phone: `pkg add python`. Terminal fetches
rustpython.wasm from here and refuses it unless it matches:

    sha256 8a86229cc5e4caf1418e03969aed238e88c1c2957beec7583186d8602151b426
    22461955 bytes

Built from crates.io rustpython 0.6.0 with its published Cargo.lock
(`--locked`), Rust 1.100.1, target wasm32-wasip1, features stdlib stdio
freeze-stdlib importlib host_env encodings, opt-level s with LTO. The build
script is boldly-term/packages/build.sh in Casaide/home.

Licence: MIT (LICENSE, from the RustPython crate).
It can't: install pip packages with native parts, use the network, run threads.
