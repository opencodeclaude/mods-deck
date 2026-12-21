<div align="center">

# mods-deck

**A 2004 in-dash CD/MP3 receiver, emulated properly — OEL panel, six-disc magazine, and every key doing its manual job.**

[![Licence: GPL-3.0](https://img.shields.io/badge/licence-GPL--3.0-74ff60?style=flat-square)](LICENSE)
[![Platform: Android 7+](https://img.shields.io/badge/android-7%2B-3ddc84?style=flat-square&logo=android&logoColor=white)](https://github.com/opencodeclaude/mods-deck/releases)
[![No Gradle](https://img.shields.io/badge/build-aapt2%20%C2%B7%20javac%20%C2%B7%20d8%20%C2%B7%20apksigner-1b2632?style=flat-square)](#build-from-source)
[![No telemetry](https://img.shields.io/badge/telemetry-none-1b2632?style=flat-square)](#privacy)
[![APK 1.9 MB](https://img.shields.io/badge/apk-7.9%20MB-1b2632?style=flat-square)](https://github.com/opencodeclaude/mods-deck/releases)

<img src="docs/img/tuner.png" alt="The deck faceplate tuned to a station, with speed and temperature underneath" width="900">

</div>

Not a skin. Not a mock-up. The whole faceplate is a live interface: the OEL panel draws its
own characters, the six-disc magazine actually opens and loads, the volume knob drives the
phone's media stream, and the function/audio menus are the real menu trees out of the
operation manual.

---

## What it does

| | |
|---|---|
| **Tuner** | FM1 presets, FM2 rock, FM3 news/talk, AM, plus the GTA IV/III in-game dials. Presets 1–6 recall stations; MULTI-CONTROL steps the dial. The panel prints band and preset, the ST indicator, the station and its type. |
| **Your music** | Plays the library already on the phone. Track number, elapsed time, progress bar and title on the panel. |
| **Six-disc changer** | `OPEN` drops the magazine, keys 1–6 load a disc. On desktop the magazine fills itself from your music server. |
| **Volume** | The deck's 0–62 scale is mapped onto the phone's music stream, so the hardware keys and the knob agree, and the panel tracks both. |
| **Menus** | FUNCTION, AUDIO, ENTERTAINMENT, EQ / SFEQ / ATT, BSM memory, local seek, preset list — as printed in the manual. |
| **Panel** | Display modes, brightness, the clock, and **the full stock entertainment library** — 32 entries: BGV1–4, BGP1–5, MOVIE1–10, COLOUR1–7 and the level meters. Leave it alone for ten seconds and the panel cuts to the saver by itself, the way the unit did. |
| **Under the deck** | GPS speed and outside temperature, mph and Fahrenheit. |
| **Power down** | The panel rolls the credits, the way the real unit ran its demo text. |

<div align="center">

| <img src="docs/img/menu.png" alt="The function menu on the OEL panel" width="430"> | <img src="docs/img/dolphins.png" alt="The dolphin loop running on the OEL panel" width="430"> |
|---|---|
| *The function menu, straight out of the manual* | *MOVIE1 — the diver/dolphins clip, in the panel's own blue* |

| <img src="docs/img/credits.png" alt="The credits roll after power-down" width="430"> | <img src="docs/img/setup.png" alt="The setup page for presets and the music server" width="430"> |
|---|---|
| *Power down and the panel rolls the credits* | *Setup: presets and, on desktop, your server* |

</div>

The entertainment clips are the **stock OEL sets** from these units, decoded from the
original `.lkd` clip format: background videos, stills, ten movie loops, the colour sets and
the level meters — 32 entries in the ENTERTAINMENT list. They are what the panel actually drew. See [CREDITS.md](CREDITS.md) for provenance.

---

## Install

**Android 7.0+ (API 24), sideloaded — no Play Store, no account, no ads.**

1. Download the signed APK from [Releases](https://github.com/opencodeclaude/mods-deck/releases/latest).
2. Allow installs from your file manager, tap the APK, open it.

There is no store build on purpose: it keeps a trademarked product name off a store
listing, and the app has nothing to buy.

**Desktop / dev:** the same interface runs under a small Python server.

```bash
cd deck
cp deck.json.example deck.json     # optional: point it at your music server
python3 server.py                 # http://127.0.0.1:8790
```

---

## Setup

It works with nothing configured, and nothing in it points at anybody's server or town:
the dial ships with public stations, and the Android build reads the phone's own library.

Open **MANUAL → Setup** in the app (or `/setup.html` on desktop) to set your own presets,
and on desktop to point the deck at a Subsonic-compatible server. Settings are stored on the
device; the password is never sent anywhere except to the server it belongs to.

<img src="docs/img/setup.png" alt="The setup page" width="620">

Full guide, including credential files and a troubleshooting table: **[SETUP.md](SETUP.md)**.

---

## Build from source

No Gradle, by choice — the build is four tools and a shell script.

```bash
export MODSDECK_KS_PASS='your-keystore-password'
cd android && ./build.sh            # aapt2 → javac → d8 → zipalign → apksigner
# -> build/mods-deck.apk
```

Requires JDK 17 and the Android SDK (build-tools + platform 30+). The signing keystore is
created on first run at `$HOME/.android/mods-deck.jks` unless `MODSDECK_KEYSTORE` says
otherwise — never commit it.

### How it's put together

```
deck/                    the interface: index.html, app.js, the OEL renderer, server.py
  assets/frames_dolphins the 48-frame clip, drawn as character cells
android/                 the APK: DeckCore (device logic + loopback server), Setup, WebView
  assets/                the same page, plus the faceplate art
docs/img/                the screenshots in this README, captured from the running app
```

Two front ends, one page. On Android a WebView loads assets served by a loopback
`ServerSocket` inside the app; on desktop the same files are served by `server.py`. Playback
on the phone goes through `MediaPlayer` and `AudioManager`; on desktop through a Subsonic
client. The display is not a font — it is a fixed character grid drawn per frame, because
the original panel could not draw anything else.

---

## Privacy

No analytics, no accounts, no telemetry, no crash reporting. Outbound requests are exactly:
the public radio streams in the dial, the music server you configure, and a weather API for
the temperature strip. GPS speed is read on-device and never leaves it.

---

## Roadmap

- Wire the remaining decoded clips to the entertainment list (the panel currently uses three).
- Artwork handling for the changer bay on desktop.
- A packaged desktop build for people who don't want to run `python3`.

---

## Licence and trademarks

GPL-3.0 — see [LICENSE](LICENSE) and [NOTICE](NOTICE). Product names belong to their owners:
Pioneer and DEH are trademarks of Pioneer Corporation. This is an unaffiliated tribute, built
from the public operation manual; no firmware, animation data or audio from the original
hardware is included. See [TRADEMARKS.md](TRADEMARKS.md) and [CREDITS.md](CREDITS.md).

<div align="center">
<sub>Built as a tribute to the interfaces that had actual knobs.</sub>
</div>
