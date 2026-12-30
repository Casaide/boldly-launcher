name:    "python"
version: "0.6.0"
summary: "Python 3.14 language, as RustPython 0.6.0 (standard library built in)"
source:  "crates.io rustpython 0.6.0, Cargo.lock as published, features stdlib stdio freeze-stdlib importlib host_env encodings, built small (opt-level s, LTO)"
licence: "MIT"
commands: {python: "rustpython.wasm", python3: "rustpython.wasm"}
// Not in the APK: `pkg install python` fetches it from the public Casaide/boldly-launcher (branch files) and checks
// it against the hash the build records. Neither RustPython nor CPython publishes a
// WASI build to point at, and ours is built smaller.
download: "rustpython.wasm": "https://raw.githubusercontent.com/Casaide/boldly-launcher/files/python/0.6.0/rustpython.wasm"
// The plain prompt: the fancier one needs termios, which WebAssembly doesn't have.
env: PYTHON_BASIC_REPL: "1"
cant: [
	"install pip packages with native parts (numpy, pandas, cryptography)",
	"reach the network (no sockets in packages yet)",
	"run threads or start other programs",
]
may: files: {".": "write", "~": "write"}
