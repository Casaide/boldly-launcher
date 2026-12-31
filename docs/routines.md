# Routines

A routine is a row of [capabilities](capabilities.md) that you keep and run as one. It's written in [Subroutine](https://github.com/Casaide/subroutine)'s syntax, one step a line, the same language the [Boldly engine](https://github.com/Casaide/boldly) uses on a computer, so a routine moves between them unchanged. Routines live in `routines/<name>.cue`.

```subroutine
title "Torch off when it's on"
t = torch.get
flow.if $t.on == true {
  torch.off
} else {
  notice.tell title: "It was off"
}
```

## The syntax

- A step is `[name =] verb label: value ...`. `$t.on` reads what an earlier step gave back, and `"${t.on}"` puts it into text.
- Values: `"text"`, numbers, `true`, `false`, `nothing`, lists like `[heads, tails]`.
- Flow: `flow.if … { } else { }`, `flow.each $list as x { }`, `flow.repeat { } until …`, `flow.try { } catch { }`, `var.set n = 0`, `flow.give $x` (the routine's answer), `flow.stop`.
- Tests: `==`, `!=`, `>`, `>=`, `<`, `<=`, `empty`, `notEmpty`.
- `my.<routine>` runs another of yours.
- `takes a, b` names what the routine is given.

Boldly stores routines in a CUE form (`steps: [{call: "torch.get", as: "t"}, …]`) and reads that and JSON too, so either works in a file. **See the code** on any routine shows it as text, and you can edit it there.

## When it runs

- **When you tap it.** Put it on home as `{routine: "<name>"}` in `home.cue`, list it in All apps with `allApps: ["<name>"]`, or add it to the hold menu.
- **On a timer.** `time.every 15m` as the second line.
- **When something happens.** `when sensors.light as light` runs it on each new reading.

On an `if`, `for 3` waits until it has held three runs in a row and `for 2s` until it has held two seconds; `once` fires when it turns true and not again until it has stopped holding (`once $x.id` also fires again when that value changes).

```subroutine
title "Battery low"
time.every 15m
b = battery.get
flow.if $b.level < 20 once {
  phone.notify title: "Battery low" text: "${b.level}% left"
}
```

## Put together

You don't have to type them. **Put together** builds a routine step by step from the capabilities list, shows what each step gives the next, and offers **Try it** (reads run for real, acts are held back and listed) before **Keep it**.

<p align="center"><img src="media/put-together.png" width="250" alt="Put together: Turn the torch on, then What's playing, with Add a step, Try it and Keep it"></p>

## Playground

The **Playground** puts routines together from live blocks joined by moving strands. Open it from the hold menu (right under What Boldly can do), from All apps, or from the card at the top of What Boldly can do. An empty Playground offers examples to start from and your own routines to change.

- Pick a question such as **Is the torch on?** and it comes with its If: one block, with Then and Otherwise ready to fill. The keys underneath offer what fits there first (Torch off under "the torch is on").
- Checks (eye) show their answer as you build; things it does (bolt) only say what they would do. Nothing asks for permission until you tap **Try it**.
- Tap a block to change it, add the next one after it, or take it away. **Undo** takes back the last change, and the block you just added has a ×.
- **What if…** under a reading's number shows what the rest would do at another value.
- **Tell me** can say what an earlier step found, in words.
- **Code** shows the routine as text, and **Keep it** saves it to `routines/<name>.cue`. What it may do without asking is settled there, where it's listed.

## Recipes

Copy any of these into `routines/<name>.cue`. More ready-made ones are in [`examples/`](../launcher/app/src/main/assets/boldly/examples), and Put together lists every one this phone can run.

**Bedtime**

```subroutine
title "Bedtime"
volume.set level: 15
torch.off
alarm.set hour: 7 minute: 0 label: "Morning"
```

**Pause the music, if it's playing**

```subroutine
title "Pause if playing"
music = media.now
flow.if $music.playing == true {
  media.toggle
}
```

**Tell me when the car is near** (by its Bluetooth name)

```subroutine
title "Car is near"
time.every 5m
around = bluetooth.scan
car = list.where in: $around.devices field: "name" op: "=" value: "Car"
flow.if $car.items notEmpty once {
  notice.tell title: "The car is near"
}
```

**Torch by light** (runs while its app is open; see [Apps made of files](apps.md))

```subroutine
title "Torch by light"
takes dark, bright
when sensors.light as light
flow.if $light.lux < $dark for 2s once { torch.on }
flow.if $light.lux > $bright for 2s once { torch.off }
```

**Roll a die**

```subroutine
title "Roll a die"
roll = rand.int from: 1 to: 6
flow.give $roll.value
```
