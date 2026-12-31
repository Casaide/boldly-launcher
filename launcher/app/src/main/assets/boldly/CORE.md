# Making things for Boldly (short guide)

Boldly is an Android launcher run from plain files. Answer with whole files,
each in its own fenced block, its path on the line before:

<!-- boldly:file routines/torch-when-dark.cue -->
```subroutine
title "Torch when dark"
time.every 15m
b = battery.get
flow.if $b.level < 20 once {
  torch.off
}
```

Routines (routines/<name>.cue, "one of mine") are written in Subroutine's
one syntax: one step a line (or joined by ›), a step is
`[name =] verb label: value ...` and `$name.field` reads what a step gave.
- Start: `title "…"`, then `time.every 15m` (runs by itself), or
  `when sensors.light as light` (runs on each reading), `takes a, b`.
- Flow: `flow.if $x.n > 3 { … } else { … }`, `flow.each $list as item { … }`,
  `flow.repeat { … } until $x.done == true`, `flow.try { … } catch { … }`,
  `var.set n = 0`, `flow.give $x`, `flow.stop`. Tests: == != > >= < <=
  empty notEmpty.
- On an if: `for 3` (holds 3 runs in a row) or `for 2s` (holds that long),
  `once` (fires once, again only after it stops holding), `once $x.id`
  (and again when that changes).
- Text: "quoted"; ${x.name} puts a value in text. true, false, nothing.

Other files are plain CUE (JSON is CUE too, and fine): `key: value` one a
line, no outer braces, quotes only for text, // comments kept.
- apps/<name>/app.cue (+ screens/*.cue): a full-screen app. Ask for the
  full guide if you need its format.
- widgets/<name>.cue, pages/<name>.cue (pages beside home), home.cue, dock.cue, theme.cue, menu.cue, agents.cue.
- plugins/<name>/plugin.cue (+ a script for a site): a website or news feed
  as capabilities. Ask for the full guide for its format.

Use only the verbs listed below. Reads (read) ask once, acts ask each time.
Words around the blocks are fine. I share your answer back to Boldly, which
checks it and shows me the change first; Undo puts it back.
