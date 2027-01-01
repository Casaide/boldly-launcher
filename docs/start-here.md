# Start here

## Install

Boldly runs on Android 11 or newer (the moving lines need Android 13). Get it on [Google Play](https://play.google.com/store/apps/details?id=casa.cassidy.boldly). New versions come out on GitHub first and reach Play a little later: for those, install it with [Obtainium](https://github.com/ImranR98/Obtainium) using the link in the [README](../README.md#get-it), which also keeps it updated, or take the APK from the [releases page](https://github.com/Casaide/boldly-launcher/releases). No account, no sign-in.

When it opens, Android asks whether Boldly should be your home app. Say yes; you can switch back in Settings › Apps › Default apps whenever you like.

## Pick your agent

On first start Boldly asks which agent app you use: Claude, ChatGPT, QVAC or another one installed on the phone. That's the app Boldly hands things to when you ask for help, and you can change it later (it's `agents.cue` in the folder). Boldly doesn't talk to any AI service itself; it passes text to the app you picked and reads back what you share.

## Your first change, by asking

1. Hold an empty spot on home, open **Add** and tap **Make something with** your agent (the button names it).
2. Say what you want, for example "a card on home that says the gym door code is 4821#".
3. Your agent app opens with Boldly's short guide attached. When it answers, share the answer back to Boldly (or copy it and tap **Use what you copied**).
4. Boldly lists what would change. Tap **Try it**, and home changes. Don't like it? Tap **Undo** on the notice, or hold home and tap **Undo last change**.

## Your first change, by hand

The folder is `Android/data/casa.cassidy.boldly/files/boldly/`. It also shows in Android's Files app under Boldly, and in Boldly itself under hold menu › **Your files**. Open `home.cue` and add a card:

```cue
cards: [{title: "Gym door", text: "4821#"}]
```

Save, and the card is on home about a second later. If you make a typo, Boldly keeps the last copy that worked and says what's wrong in `status.json`.

## From your computer

Two ways, both optional:

- **Share my setup** (in the hold menu) puts the whole folder in one Markdown file. Send it to yourself, edit it or hand it to any chat, and open the edited file with Boldly to see what would change.
- **Link a computer** over end-to-end encrypted Nostr messages, so an agent on your laptop can send files straight to the phone. They still show on home with Undo. See [Try and Undo](changes.md#from-a-computer).

Next: [The folder](folder.md).
