// Command pkg runs Boldly Terminal's WebAssembly packages, and is each of
// their commands: Terminal links rg, jq and python in ~/.bin to this one
// program, which looks at the name it was started as.
//
//	pkg               what's installed and what each may touch
//	pkg bench         time them on this phone; prints a short result to paste back
//	rg, jq, python    the packages' own commands
//
// BOLDLY_PACKAGES is the folder of packages, BOLDLY_WASM_CACHE where compiled
// code is kept, BOLDLY_PHONE the phone's shared storage (when Terminal may read it).
package main

import (
	"context"
	"errors"
	"fmt"
	"net"
	"os"
	"os/signal"
	"path/filepath"
	"sort"
	"strings"
	"syscall"

	"github.com/casaide/boldly-launcher/terminal/core/wasm"
)

const reset, dim, bold, green = "\033[0m", "\033[2m", "\033[1m", "\033[32m"

func main() {
	name := filepath.Base(os.Args[0])
	name = strings.TrimSuffix(strings.TrimPrefix(name, "lib"), ".so")
	if name == "boldlypkg" {
		name = "pkg"
	}
	args := os.Args[1:]
	if name != "pkg" {
		os.Exit(command(name, args))
	}
	switch first(args) {
	case "", "list":
		os.Exit(list())
	case "bench":
		os.Exit(bench())
	case "prepare":
		os.Exit(prepare())
	case "install", "add":
		os.Exit(add(args[1:]))
	case "uninstall", "remove":
		os.Exit(remove(args[1:]))
	case "_step": // one timed step of the bench, in its own process
		os.Exit(step(args[1:]))
	case "help", "-h", "--help":
		usage(os.Stdout)
		return
	}
	warn("pkg: there's no pkg %s. These are:", args[0])
	usage(os.Stderr)
	os.Exit(2)
}

// What pkg does: each command on its own line, what it does indented under
// it, so it reads on a phone's narrow screen.
var help = [][2]string{
	{"pkg", "what's here, what you can install, and what each may touch"},
	{"pkg install <name>", "download one that doesn't come with Terminal, checked against its pinned hash"},
	{"pkg uninstall <name>", "delete a downloaded one to free space"},
	{"pkg prepare", "get them all ready to start quickly (Terminal does this after an update)"},
	{"pkg bench", "time them on this phone, then paste the result back"},
}

func usage(f *os.File) {
	for _, h := range help {
		fmt.Fprintf(f, "%s%s%s\n", green, h[0], reset)
		for _, l := range wrap("  "+dim+h[1]+reset, columns(int(f.Fd()))) {
			fmt.Fprintln(f, l)
		}
	}
}

// warn prints a line to stderr, wrapped at words to the terminal's width.
func warn(format string, a ...any) {
	for _, l := range wrap(fmt.Sprintf(format, a...), columns(2)) {
		fmt.Fprintln(os.Stderr, l)
	}
}

// offline says what to do when the phone or Terminal can't reach the internet.
func offline(err error) bool {
	var dns *net.DNSError
	var op *net.OpError
	return errors.As(err, &dns) || errors.As(err, &op) || errors.Is(err, context.DeadlineExceeded)
}

func first(a []string) string {
	if len(a) == 0 {
		return ""
	}
	return a[0]
}

func root() string  { return os.Getenv("BOLDLY_PACKAGES") }
func cache() string { return os.Getenv("BOLDLY_WASM_CACHE") }

// run builds one command's run with this shell's folders and streams.
func run(name string, args []string) (wasm.Run, error) {
	p, err := wasm.Find(root(), name)
	if err != nil {
		return wasm.Run{}, err
	}
	cwd, _ := os.Getwd()
	var env []string
	for _, k := range []string{"HOME", "TERM", "LANG", "COLORTERM", "NO_COLOR", "COLUMNS", "LINES"} {
		if v, ok := os.LookupEnv(k); ok {
			env = append(env, k+"="+v)
		}
	}
	return wasm.Run{
		Package: p, Command: name, Args: args, Env: env,
		Places: wasm.Places{Cwd: cwd, Home: os.Getenv("HOME"), Phone: os.Getenv("BOLDLY_PHONE")},
		Cache:  cache(), Stdin: os.Stdin, Stdout: os.Stdout, Stderr: os.Stderr,
	}, nil
}

func command(name string, args []string) int {
	r, err := run(name, args)
	if err != nil {
		fmt.Fprintf(os.Stderr, "%s: %v\n", name, err)
		return 127
	}
	if !r.Prepared() && tty(os.Stderr) {
		fmt.Fprintf(os.Stderr, "%sGetting %s ready, once after each update…%s\n", dim, name, reset)
	}
	// Ctrl-C ends this process, as it would a native program.
	sig := make(chan os.Signal, 1)
	signal.Notify(sig, os.Interrupt, syscall.SIGTERM)
	go func() { <-sig; os.Exit(130) }()
	code, err := r.Start(context.Background())
	if errors.Is(err, wasm.ErrNotHere) {
		warn("%s isn't on this phone yet. Get it (%s) with: pkg install %s", name, size(r.Package.Missing()), r.Package.Name)
		return 127
	}
	if err != nil {
		fmt.Fprintf(os.Stderr, "%s: %v\n", name, err)
	}
	return code
}

func list() int {
	ps, err := wasm.All(root())
	if err != nil || len(ps) == 0 {
		fmt.Println("No packages yet.")
		return 0
	}
	// What's ready first, then what can be installed, so "what else is there" has an answer.
	var here, more []*wasm.Package
	for _, p := range ps {
		if p.Here() {
			here = append(here, p)
		} else {
			more = append(more, p)
		}
	}
	show := func(p *wasm.Package) {
		var cmds []string
		for c := range p.Commands {
			cmds = append(cmds, c)
		}
		sort.Strings(cmds)
		say("%s%s%s %s%s%s  %s", bold, strings.Join(cmds, ", "), reset, dim, p.Version, reset, p.Summary)
		if !p.Here() {
			say("  %spkg install %s%s %s(%s)%s", green, p.Name, reset, dim, size(p.Missing()), reset)
		}
		say("  %s%s%s", dim, may(p), reset)
		for _, c := range p.Cant {
			say("  %scan't: %s%s", dim, c, reset)
		}
	}
	if len(here) > 0 {
		say("%sREADY%s", dim, reset)
		for _, p := range here {
			show(p)
		}
	}
	if len(more) > 0 {
		if len(here) > 0 {
			say("")
		}
		say("%sYOU CAN INSTALL%s", dim, reset)
		for _, p := range more {
			show(p)
		}
	}
	say("")
	say("%sWebAssembly: each sees only what's listed, and none has the network.%s", dim, reset)
	return 0
}

// may says in words what a package may touch.
func may(p *wasm.Package) string {
	words := map[string]string{".": "the folder you're in", "~": "your home", "phone": "your phone's files"}
	var read, write []string
	for _, place := range []string{".", "~", "phone"} {
		switch p.May.Files[place] {
		case "read":
			read = append(read, words[place])
		case "write":
			write = append(write, words[place])
		}
	}
	var s []string
	if len(read) > 0 {
		s = append(s, "can read "+strings.Join(read, " and "))
	}
	if len(write) > 0 {
		s = append(s, "can change "+strings.Join(write, " and "))
	}
	if len(s) == 0 {
		return "touches no files"
	}
	return strings.Join(s, ", ") + ". Nothing else."
}

// prepare compiles every package command into the cache, gently, so the first
// start after an update is quick. Terminal runs it in the background.
func prepare() int {
	syscall.Setpriority(syscall.PRIO_PROCESS, 0, 10)
	ps, err := wasm.All(root())
	if err != nil {
		fmt.Fprintln(os.Stderr, "pkg prepare:", err)
		return 1
	}
	code := 0
	for _, p := range ps {
		done := map[string]bool{}
		for c, f := range p.Commands {
			if done[f] {
				continue
			}
			done[f] = true
			r, _ := run(c, nil)
			if !p.Here() || r.Prepared() {
				continue
			}
			if tty(os.Stdout) {
				say("%sGetting %s ready…%s", dim, c, reset)
			}
			if err := r.Prepare(context.Background()); err != nil {
				fmt.Fprintf(os.Stderr, "%s: %v\n", c, err)
				code = 1
			}
		}
	}
	return code
}

func tty(f *os.File) bool {
	st, err := f.Stat()
	return err == nil && st.Mode()&os.ModeCharDevice != 0
}

// say prints a line wrapped at words to the terminal's width.
func say(format string, a ...any) {
	for _, l := range wrap(fmt.Sprintf(format, a...), columns(1)) {
		fmt.Println(l)
	}
}

func size(n int64) string {
	if n < 1<<20 {
		return fmt.Sprintf("%d KB", n>>10)
	}
	return fmt.Sprintf("%d MB", (n+1<<19)>>20)
}

func find(args []string) (*wasm.Package, bool) {
	if len(args) != 1 {
		usage(os.Stderr)
		return nil, false
	}
	ps, _ := wasm.All(root())
	for _, p := range ps {
		if p.Name == args[0] {
			return p, true
		}
		if _, ok := p.Commands[args[0]]; ok {
			return p, true
		}
	}
	warn("pkg: there's no package called %s. Run pkg to see them.", args[0])
	return nil, false
}

// add downloads a package's files, checks them, and gets it ready.
func add(args []string) int {
	p, ok := find(args)
	if !ok {
		return 2
	}
	if p.Here() {
		say("%s is already here.", p.Name)
		return 0
	}
	// Go looks for certificates where older Android kept them; point it at today's.
	if os.Getenv("SSL_CERT_DIR") == "" && os.Getenv("GIT_SSL_CAPATH") != "" {
		os.Setenv("SSL_CERT_DIR", os.Getenv("GIT_SSL_CAPATH"))
	}
	show := tty(os.Stdout)
	last := int64(-1)
	err := p.Fetch(context.Background(), func(done, total int64) {
		if pc := done * 100 / max(total, 1); show && pc != last {
			last = pc
			fmt.Printf("\r%sDownloading %s: %d%% of %s%s", dim, p.Name, pc, size(total), reset)
		}
	})
	if show {
		fmt.Println()
	}
	if err != nil && offline(err) {
		warn("pkg install: Terminal can't reach the internet. Turn on Wi-Fi or mobile data, and check that Terminal may use the network (Settings, Apps, Boldly Terminal). Then run pkg install %s again.", p.Name)
		return 1
	}
	if err != nil {
		warn("pkg install: %v", err)
		return 1
	}
	say("%sChecked against its pinned hash.%s", dim, reset)
	if prepare() != 0 {
		return 1
	}
	say("%s$%s %s is ready.", green, reset, p.Name)
	return 0
}

func remove(args []string) int {
	p, ok := find(args)
	if !ok {
		return 2
	}
	if err := p.Remove(); err != nil {
		warn("pkg uninstall: %v", err)
		return 1
	}
	say("Removed %s. pkg install %s gets it back.", p.Name, p.Name)
	return 0
}
