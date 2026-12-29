name:    "jq"
version: "3.2.0"
summary: "Pick and reshape JSON (jaq, a jq clone)"
source:  "crates.io jaq 3.2.0, Cargo.lock as published, default features off"
licence: "MIT"
commands: jq: "jaq.wasm"
may: files: {".": "read", "~": "read"}
