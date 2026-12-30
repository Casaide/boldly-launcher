# Boldly Terminal

A mobile-first terminal in Boldly's look, released as its own app beside the launcher. The UI is Kotlin with a hand-drawn grid; the core is Go ([`terminal/core`](../terminal/core)): a pseudo terminal and SSH sessions over one screen engine (Charm's cvt today, Ghostty's libghostty-vt next).

It ships git and vim, and installs more as WebAssembly packages, each with a pinned hash and a list of what it may touch:

```sh
pkg                 # what's here, what you can install, what each may touch
pkg install python  # RustPython, checked against its pinned hash
```

Packages so far: `jq` (jaq), `rg` (ripgrep) and `python` (RustPython). Each is a `.wasm` file and a small `package.cue`; see [`terminal/packages`](../terminal/packages).

## The `boldly` command

`boldly` runs the phone's [capabilities](capabilities.md) and your routines from the shell, through Boldly, so the same permission rules apply: reads ask once, acts ask each time unless you said Always.

```sh
boldly                        # everything this phone can do, grouped
boldly list torch             # find one
boldly battery.get            # run one
boldly torch.set on=true      # values are JSON, else text
boldly try torch.set on=true  # what it would do, without doing acts
boldly watch sensors          # live readings
boldly --json battery.get | jq .
```

It also works on the folder: `boldly files`, `boldly edit menu` (Boldly checks the change and asks), `boldly undo`, `boldly apps`, `boldly copy torch my-torch` to start your own app from an example, and `boldly save <name> <capability> a=b` to keep a capability with its values as one of yours.

In scripts, `--json` prints JSON, JSON on stdin adds values, and the exit code is 75 when Boldly is away and 77 when you said no.

## Plugins: capabilities from a script

A plugin is a script in `~/boldly/plugins`. Asked for its manifest it says what it offers; otherwise it answers one JSON call. Turned on, its verbs show in Capabilities and work in routines, widgets and apps like the phone's own.

```sh
boldly plugin new hello    # a small working one
boldly plugin try hello    # run it here
boldly plugin on hello     # Boldly shows it and asks
```

Changing a plugin turns it off until you've looked at it again. The plugin contract is the same one the [Boldly engine](https://github.com/Casaide/boldly#hello-lamp) uses on a computer.

## Your computers

Computers you add go by their names: `mac` opens a shell on it, `mac claude` opens Claude Code there, and `mac uptime` runs one thing.

Build instructions are in [`terminal/README.md`](../terminal/README.md).
