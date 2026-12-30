# Try and Undo

Every change to your home goes through the same rule: you see it before it counts, and one tap puts it back. Nothing an agent sends runs by itself.

## From your agent app

Your agent answers with whole files, each in a fenced block with its path on a marker line just above it. Words around the blocks are fine.

````markdown
Here's a coin to toss.

<!-- boldly:file routines/coin.cue -->
```subroutine
title "Toss a coin"
side = rand.pick in: [heads, tails]
flow.give $side.value
```
````

Share the answer to Boldly (or copy it, come back to Boldly and tap **Use what you copied** on its notice). Boldly checks each file and shows **Try this?** with a line for every change, such as "Adds one of yours, Toss a coin". **Try it** saves the files, takes you home and shows a notice with **Undo**. **Not now** changes nothing.

If something can't be used (a typo, a verb the phone doesn't have), Boldly says what and offers **Ask your agent to fix it**, which sends the problem back to the same app.

Paths an answer can use: `home.cue`, `dock.cue`, `theme.cue`, `menu.cue`, `agents.cue`, `maps.cue`, `widgets/<name>.cue`, `routines/<name>.cue` and `apps/<name>/<file>.cue` (send every file of a new app).

## Undo

Every change, however it arrived, is kept as one step: a share with five files undoes as one. Undo is on the notice after a change, and in the hold menu as **Undo last change** whenever there's something to undo. `boldly undo` in Boldly Terminal does the same.

## Share my setup

**Share my setup** in the hold menu puts the whole folder in one Markdown file, `boldly-setup.md`, each file under a `<!-- boldly:file NAME -->` line. Hand it to any chat, or to a friend. Opening a setup file with Boldly (or **Apply a setup file** in the hold menu) shows what would change, and nothing changes until you tap **Try it**.

## From a computer

An agent on your computer can change the phone directly over end-to-end encrypted [Nostr](https://nostr.com) messages, with no server of ours in between.

- On the computer, `anypath link` (or `launcher/tools/claude-link.mjs invite` from this repo) shows a link. Open it on the phone; Boldly shows both keys, and you compare them before you link.
- From then on the computer sends files the same way an agent app does, and they show on home with Undo.
- Boldly only takes messages from keys you linked, each one once, nothing older than three days. Its own key is made on the phone, sealed by the Android Keystore and never sent.
- Boldly only listens while it's on screen: no background service, no open socket while you're in other apps.
- Up to three computers. **Stop** in the hold menu unlinks one; stopping the last deletes Boldly's key.

The details are in [`launcher/README.md`](../launcher/README.md#linked-with-a-computer-nostr).

## By hand

Editing a file in the folder directly (in an editor, from Terminal, or synced from a computer) changes home straight away. Boldly still checks it, keeps the last copy that worked if it can't be read, and offers Undo with the name of whatever changed it.
