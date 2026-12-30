# Parsley

An independent Signal client for the [Sidephone SP-01](https://www.sidephone.com/), made for its 2.8 inch screen and its keypads. It works with the Classic T9 and the Compact QWERTY keypad, and by touch.

It is [Molly](https://github.com/mollyim/mollyim-android) 8.37.3 with new screens. Molly is a version of Signal's own Android app, so encryption, sending and storage are unchanged. This project is not made by or connected to Signal, Molly or Sidephone.

## What is where

| Folder | What it holds |
|---|---|
| `docs/design-rules.md` | The rules every screen follows. Read this before changing a screen. |
| `overlay/feature/sidephone` | The screens, colours and key handling. Knows nothing about Signal. |
| `overlay/app` | Connects the screens to Molly's messages, contacts and photos. |
| `overlay/feature/registration` | Setup and importing history. |
| `patches/` | Our changes to Molly's own files. |
| `upstream/` | Molly's source. Downloaded, never committed. |

## Build

You need JDK 21, the Android SDK (platform 37.0, build tools 36.0.0) and about 40 GB of free disk space. Put the JDK in `.toolchain/jdk21` or set `SIDEPHONE_JAVA_HOME`.

```sh
scripts/apply.sh                                   # get Molly, add our code
scripts/gradle.sh :feature:sidephone:testDebugUnitTest   # test the screens
scripts/gradle.sh :app:assembleProdWebsiteDebug    # build the app
```

The app is written to `upstream/app/build/outputs/apk/prodWebsite/debug/`. The tests save a picture of every screen in `overlay/feature/sidephone/build/screens/`.

The first app build is slow. If memory runs out, close other programs or set `SIDEPHONE_WORKERS=1`.

### The app to use for real

`scripts/release.sh` builds `dist/parsley.apk`, signed with a private key kept in `~/.config/parsley-signing`. **Copy that folder somewhere safe, and never commit it.** Android only updates an installed app from a file signed with the same key, so losing the key means reinstalling without the chats.

The debug build has a different signature. Uninstall it before installing the real one.

The app stops sending 180 days after the release of the Molly version it is based on: about 2 June 2027 for 8.37.3. Signal can also retire old versions sooner. Move to a newer Molly before then.

After changing a file in `upstream/`, run `scripts/save-patches.sh`.

## Before using it with your real number

1. **Do not uninstall Signal.** Installing this app does not affect it. Signal is only signed out when you register your number here.
2. Try the keys first. On the first screen, press **3** (Test keys) and try each keypad. This works before you register.
3. In Signal, make an on-device backup, copy the recovery key, and copy the whole backup folder to a computer.
4. A backup from a Signal version newer than 8.37 may not import. Compare versions before you start.

## Licence

Molly and Signal are licensed under the GNU AGPL v3, and so is everything here (see [LICENSE](LICENSE)). If you give the app to someone, you must also give them this source. The Inter font is under the SIL Open Font License (`overlay/feature/sidephone/INTER-LICENSE.txt`).
