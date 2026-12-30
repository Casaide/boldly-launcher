# Contributing to Boldly

Thanks for looking. Bugs, ideas, homes, routines and small apps are all welcome.

## Issues

Open work lives in [issues](https://github.com/Casaide/boldly-launcher/issues), grouped by [milestone](https://github.com/Casaide/boldly-launcher/milestones): one per release of each app (Boldly 1, Boldly 2, Terminal 1…), plus Later. Labels say which app (`launcher`, `terminal`) and what part (`capabilities`, `catch-up`, `packages`, `computers`). `good first issue` marks small ones.

Made something you like? [Share it](https://github.com/Casaide/boldly-launcher/issues/new?template=share.yml) with its files (or the `boldly-setup.md` from **Share my setup**) and a screenshot, or open a pull request adding it to the examples.

## Building

- **Launcher:** Android SDK and a JDK. `cd launcher && ./build.sh` writes an APK to `./out`. It's unsigned unless `BOLDLY_KEYS` points at a properties file with your own keystore (`boldly.store`, `boldly.storePassword`, `boldly.alias`, `boldly.keyPassword`). Tests run on a desktop JVM: `sh test/<name>/check.sh` (needs `kotlinc`). See [`launcher/README.md`](launcher/README.md).
- **Terminal:** Android SDK and NDK, and Go. `cd terminal && ./build.sh`. See [`terminal/README.md`](terminal/README.md).

Your build has the same package name as the released app, and one signed with your own key can't update the released app (Android only updates with the same key), so uninstall the release first to try yours.

## Pull requests

- One change per pull request, with a [Conventional Commits](https://www.conventionalcommits.org) title: `feat(widgets): …`, `fix(menu): …`. `feat:` (or a breaking change) bumps the app's minor version when it's released, anything else the patch.
- Fill in the template. Its **What's new** section becomes the release notes, in plain words for people who aren't technical, so a check fails without it. Write "Nothing you'll notice." if that's true.
- Write `Closes #N` for the issue it finishes.
- Keep to the house rules: the Android framework only, no new libraries without asking first in an issue (every dependency is a supply-chain risk, and both apps have none today), and nothing personal in code, comments or commit messages (names, private paths, links to private chats).
- Docs change in the same pull request as the code. `GUIDE.md` is what agents read, so a new field isn't finished until it's there.

Pull requests are squash-merged into `main`.

## Releases

### How releases are named

| App | Release title | Tag | File |
| --- | --- | --- | --- |
| Boldly (`casa.cassidy.boldly`) | `Boldly <x.y.z>` | `boldly-<x.y.z>` | `boldly-<x.y.z>.apk` |
| Boldly Terminal (`casa.cassidy.boldly.term`) | `Boldly Terminal <x.y.z>` | `terminal-<x.y.z>` | `boldly-terminal-<x.y.z>-arm64.apk` |

The part after the app's tag prefix is the APK's version name, and every build has a higher version code. Builds are signed with Boldly's own key, so a new one installs over the last.

### How a release is made

Merged pull requests collect on `main`, and each app gets one release for the group, built and signed by GitHub Actions: at most once a day (05:00 UTC), and only when something changed under `launcher/` or `terminal/`. For a fix that can't wait, push a branch from `main` named `release-now/boldly` or `release-now/terminal` (the run deletes it), or run the app's workflow by hand from the Actions tab. The notes combine the "What's new" sections of every pull request in the group, so every pull request needs one (a check makes sure). Each app's version follows Conventional Commits: `feat:` or a breaking change bumps the minor version, anything else the patch.

Signing needs two repository secrets, set once by an owner:

- `BOLDLY_KEYSTORE`: the Boldly keystore (PKCS12), base64-encoded
- `BOLDLY_KEYSTORE_PASSWORD`: its password

Keep the keystore safe: Android only installs updates signed with the same key, so a new key means uninstalling once.

