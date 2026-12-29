#!/bin/sh
# (On the phone our vim reads it as $VIM/vimrc; here the system's vim is told with -u.)
# Checks the signal Terminal's keys follow: with our vimrc, vim's title says
# its mode ("vim n", "vim i", "vim v"), however vim was started. Uses tmux to
# read the title. Run: pkgs/test-vim.sh
set -e
cd "$(dirname "$0")"
T=$(mktemp -d); trap 'tmux -L bt kill-server 2>/dev/null; rm -rf "$T"' EXIT
cp vimrc "$T/vimrc"
export HOME=$T EDITOR="vim -u $T/vimrc" GIT_CONFIG_NOSYSTEM=1 GIT_AUTHOR_NAME=t GIT_AUTHOR_EMAIL=t@t GIT_COMMITTER_NAME=t GIT_COMMITTER_EMAIL=t@t
git -C "$T" init -q r && printf 'x\n' > "$T/r/f" && git -C "$T/r" add f
fail=0
title() { tmux -L bt display -p -t t '#{pane_title}'; }
expect() { # what, wanted
  i=0; while [ $i -lt 30 ]; do [ "$(title)" = "$2" ] && { echo "ok   $1: $2"; return; }; sleep .1; i=$((i+1)); done
  echo "FAIL $1: title is '$(title)', wanted '$2'"; fail=1
}
way() { # name, command
  # Terminal says xterm-256color, as on the phone.
  tmux -L bt new-session -d -s t -x 41 -y 30 "cd $T/r && TERM=xterm-256color $2"
  tmux -L bt set -g set-titles off >/dev/null
  expect "$1, start" "vim n"
  tmux -L bt send-keys -t t i; expect "$1, typing" "vim i"
  tmux -L bt send-keys -t t Escape v; expect "$1, selecting" "vim v"
  tmux -L bt send-keys -t t Escape; expect "$1, back" "vim n"
  tmux -L bt kill-session -t t
}
way "vim file" "vim -u $T/vimrc f"
way "exec from a program (boldly plugin edit)" "sh -c 'exec \$EDITOR f'"
way "git commit" "env -u GIT_EDITOR /usr/bin/git commit -q"
# Inside tmux or over SSH someone else's terminal settings decide the title,
# so Terminal reads vim's screen instead (its mode line and ruler).
exit $fail
