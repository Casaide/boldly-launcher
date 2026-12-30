# For agents

This page is for whoever (or whatever) writes files for Boldly: Claude, ChatGPT, QVAC, a script, or you.

## What to read

Boldly hands your agent app a short guide when you ask for something, so most of the time there's nothing to set up. If you're working from a computer or a checkout, read these in order:

1. [`CORE.md`](../launcher/app/src/main/assets/boldly/CORE.md): the short guide, what an agent app gets. Subroutine in one page, and how to answer.
2. `capabilities.json` in the folder on the phone: exactly what this phone can do, with every param and what each answer field means. Use only those verbs.
3. [`GUIDE.md`](../launcher/app/src/main/assets/boldly/GUIDE.md): every field of every file, when you need it.
4. `status.json` after a change: whether each file was used, and why not.

`GUIDE.md` and `CORE.md` are in the folder on the phone too, so they always match the installed version.

## How to answer

Whole files, each in a fenced block with its path on the line just above. Words around them are fine.

````markdown
<!-- boldly:file widgets/glance.cue -->
```cue
title: "Glance"
size: [4, 1]
live: ["time", "battery"]
view: {
	root: "r"
	components: [
		{id: "r", component: "Row", align: "between", children: ["t", "b"]},
		{id: "t", component: "Text", style: "big", text: "{/time/hm}"},
		{id: "b", component: "Text", style: "big", text: "{/battery/percent}%"},
	]
}
```
````

- Send whole files, never fragments. For a new app, send every file of it.
- Read a file before changing it: the person also arranges home by hand, and Boldly writes that into the same files.
- Anything that acts is a routine in Subroutine; screens and settings are plain CUE.
- Keep it calm: a few words, one number, one or two buttons. An empty state offers the next thing to do instead of saying there's nothing.
- Don't hard-code an agent. Use the `@agent` role, which is whichever agent the person picked.

Nothing you send runs by itself. The person sees what would change, taps **Try it**, and can **Undo**. Acts ask before they run.
