# Boldly launcher

**Boldly**, a home screen for Android, and **Boldly Terminal**, its mobile-first terminal: source and testing builds.

- [`launcher/`](launcher): the home screen (Kotlin, Android framework only). See its README to build.
- [`terminal/`](terminal): Boldly Terminal, a Kotlin app with its Go core in [`terminal/core/`](terminal/core).

The engine, file formats and shared tests live in [Casaide/boldly](https://github.com/Casaide/boldly).

## Get updates with Obtainium

Tap a link on your phone with [Obtainium](https://github.com/ImranR98/Obtainium) installed. The filters are already set, so each app only sees its own releases. The links also pin Boldly's signing certificate, and they turn off Obtainium's "hidden newer releases" warning. That warning would always show here, because each app's filter hides the other app's releases.

- [Add Boldly to Obtainium](https://apps.obtainium.imranr.dev/redirect?r=obtainium%3A%2F%2Fapp%2F%257B%2522id%2522%253A%2522casa.cassidy.boldly%2522%252C%2522url%2522%253A%2522https%253A%252F%252Fgithub.com%252FCasaide%252Fboldly-launcher%2522%252C%2522author%2522%253A%2522Casaide%2522%252C%2522name%2522%253A%2522Boldly%2522%252C%2522additionalSettings%2522%253A%2522%257B%255C%2522filterReleaseTitlesByRegEx%255C%2522%253A%255C%2522%255EBoldly%2520%255B0-9%255D%255C%2522%252C%255C%2522apkFilterRegEx%255C%2522%253A%255C%2522%255Eboldly-%255B0-9%255D%255C%2522%252C%255C%2522versionExtractionRegEx%255C%2522%253A%255C%2522%255Eboldly-(.%252B)%2524%255C%2522%252C%255C%2522matchGroupToUse%255C%2522%253A%255C%25221%255C%2522%252C%255C%2522versionDetection%255C%2522%253Atrue%252C%255C%2522includePrereleases%255C%2522%253Afalse%252C%255C%2522fallbackToOlderReleases%255C%2522%253Atrue%252C%255C%2522autoApkFilterByArch%255C%2522%253Atrue%252C%255C%2522updateHealthFilteredReleases%255C%2522%253A%255C%2522off%255C%2522%252C%255C%2522allowedSigningCertHashes%255C%2522%253A%255C%25228D%253AD1%253AC4%253A93%253A7A%253A14%253A5C%253A10%253A27%253A07%253AEC%253AED%253A36%253AA4%253ABA%253A9D%253ADB%253A44%253A1C%253AF8%253A22%253AF3%253AE3%253AA3%253A79%253A63%253AE8%253A71%253AC1%253A2C%253AAF%253A98%255C%2522%257D%2522%257D)%2524%255C%2522%252C%255C%2522matchGroupToUse%255C%2522%253A%255C%25221%255C%2522%252C%255C%2522versionDetection%255C%2522%253Atrue%252C%255C%2522includePrereleases%255C%2522%253Afalse%252C%255C%2522fallbackToOlderReleases%255C%2522%253Atrue%252C%255C%2522autoApkFilterByArch%255C%2522%253Atrue%257D%2522%257D)
- [Add Boldly Terminal to Obtainium](https://apps.obtainium.imranr.dev/redirect?r=obtainium%3A%2F%2Fapp%2F%257B%2522id%2522%253A%2522casa.cassidy.boldly.term%2522%252C%2522url%2522%253A%2522https%253A%252F%252Fgithub.com%252FCasaide%252Fboldly-launcher%2522%252C%2522author%2522%253A%2522Casaide%2522%252C%2522name%2522%253A%2522Boldly%2520Terminal%2522%252C%2522additionalSettings%2522%253A%2522%257B%255C%2522filterReleaseTitlesByRegEx%255C%2522%253A%255C%2522%255EBoldly%2520Terminal%2520%255B0-9%255D%255C%2522%252C%255C%2522apkFilterRegEx%255C%2522%253A%255C%2522%255Eboldly-terminal-%255B0-9%255D%255C%2522%252C%255C%2522versionExtractionRegEx%255C%2522%253A%255C%2522%255Eterminal-(.%252B)%2524%255C%2522%252C%255C%2522matchGroupToUse%255C%2522%253A%255C%25221%255C%2522%252C%255C%2522versionDetection%255C%2522%253Atrue%252C%255C%2522includePrereleases%255C%2522%253Afalse%252C%255C%2522fallbackToOlderReleases%255C%2522%253Atrue%252C%255C%2522autoApkFilterByArch%255C%2522%253Atrue%252C%255C%2522updateHealthFilteredReleases%255C%2522%253A%255C%2522off%255C%2522%252C%255C%2522allowedSigningCertHashes%255C%2522%253A%255C%25228D%253AD1%253AC4%253A93%253A7A%253A14%253A5C%253A10%253A27%253A07%253AEC%253AED%253A36%253AA4%253ABA%253A9D%253ADB%253A44%253A1C%253AF8%253A22%253AF3%253AE3%253AA3%253A79%253A63%253AE8%253A71%253AC1%253A2C%253AAF%253A98%255C%2522%257D%2522%257D)%2524%255C%2522%252C%255C%2522matchGroupToUse%255C%2522%253A%255C%25221%255C%2522%252C%255C%2522versionDetection%255C%2522%253Atrue%252C%255C%2522includePrereleases%255C%2522%253Afalse%252C%255C%2522fallbackToOlderReleases%255C%2522%253Atrue%252C%255C%2522autoApkFilterByArch%255C%2522%253Atrue%257D%2522%257D)

## How releases are named

| App | Release title | Tag | File |
| --- | --- | --- | --- |
| Boldly (`casa.cassidy.boldly`) | `Boldly <x.y.z>` | `boldly-<x.y.z>` | `boldly-<x.y.z>.apk` |
| Boldly Terminal (`casa.cassidy.boldly.term`) | `Boldly Terminal <x.y.z>` | `terminal-<x.y.z>` | `boldly-terminal-<x.y.z>-arm64.apk` |

The part after the app's tag prefix is the APK's version name, and every build has a higher version code. Builds are signed with Boldly's own key, so a new one installs over the last.

## How a release is made

Merged pull requests collect on `main`, and each app gets one release for the group, built and signed by GitHub Actions: at most once a day (05:00 UTC), and only when something changed under `launcher/` or `terminal/`. For a fix that can't wait, push a branch from `main` named `release-now/boldly` or `release-now/terminal` (the run deletes it), or run the app's workflow by hand from the Actions tab. The notes combine the "What's new" sections of every pull request in the group, so every pull request needs one (a check makes sure). Each app's version follows Conventional Commits: `feat:` or a breaking change bumps the minor version, anything else the patch.

Signing needs two repository secrets, set once by an owner:

- `BOLDLY_KEYSTORE`: the Boldly keystore (PKCS12), base64-encoded
- `BOLDLY_KEYSTORE_PASSWORD`: its password

Keep the keystore safe: Android only installs updates signed with the same key, so a new key means uninstalling once.

## Licences

The source is under the Apache License 2.0 (`LICENSE`); `NOTICE`, `launcher/NOTICE` and `terminal/NOTICE` list what each app includes.

Boldly Terminal ships git and vim (GPL v2) with ncurses, zlib, curl and Mbed TLS. Each Terminal release carries the exact source of those and the script that built them, beside the APK.
