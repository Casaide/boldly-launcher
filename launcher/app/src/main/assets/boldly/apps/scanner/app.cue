// The scanner: an example Boldly app made only of files. Copy this folder to make your own.
// app.cue      title, the first screen, and the starting state (switches the screens flip).
// live.cue     where live readings come from: capabilities Boldly watches or reads.
// values.cue   numbers and lists made from those readings, named for the screens to show.
// screens/     one file per screen: its parts, tabs, the sources it uses, buzz and click.
// GUIDE.md in the Boldly folder, "Apps", lists every part and value kind.
title: "Scanner"
glyph: "sensor"
start: "start"
state: {buzz: false, click: false, beep: false, target: ""}
