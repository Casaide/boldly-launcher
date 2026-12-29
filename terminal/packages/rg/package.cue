name:    "rg"
version: "16.0.0"
summary: "Search inside files, fast (ripgrep)"
source:  "crates.io ripgrep 16.0.0, Cargo.lock as published"
licence: "MIT or Unlicense"
commands: rg: "rg.wasm"
may: files: {".": "read", "~": "read"}
