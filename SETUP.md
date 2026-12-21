# Setting up mods-deck

Two builds, one behaviour. Neither one needs to know where you live, and neither one ships
with anybody's music.

---

## Android

Nothing to configure. Install the APK, open it.

- The **tuner** is live on first launch: FM1/FM2/FM3/AM carry public stations that stream
  worldwide (Radio Paradise, FIP, BBC World Service, NPR, France Inter).
- The **changer** lists the albums already on the phone. No account, no server, no sync.
- **GPS speed and temperature** need location permission; deny it and the strip just shows
  `--`.

To change the dial, edit `android/src/net/modsdeck/app/Stations.java` and rebuild. Presets
are compiled in for now — see [Roadmap](#roadmap).

---

## Desktop (Python)

```bash
cd deck
cp deck.json.example deck.json
python3 server.py            # http://127.0.0.1:8790
```

With an empty `deck.json` the deck runs: the tuner plays, the panel works, the changer shows
empty bays. Nothing else is required.

### Pointing it at a music server

Any Subsonic-compatible server works — Navidrome, Airsonic, Gonic, Ampache.

```json
{
  "music_server": {
    "url": "http://your-server:4533",
    "user": "your-username",
    "password": "your-password"
  }
}
```

The six-disc magazine fills itself with six albums drawn at random from that library, and
refreshes once a minute, so `OPEN` always has something in it.

If you would rather keep credentials out of the source tree, put them in
`~/.config/mods-deck/music.env` instead:

```
MODSDECK_USER=your-username
MODSDECK_PASS=your-password
```

`NAVIDROME_USER` / `NAVIDROME_PASS` are accepted as aliases. The file is read at start-up;
`deck.json` wins if both are present.

### Presets

`presets` in `deck.json` maps the six numbered keys on the deck to playlists or servers:

```json
{ "presets": [
  { "name": "SomaFM",   "playlist": "https://ice1.somafm.com/groovesalad-128-mp3" },
  { "name": "My server", "playlist": "subsonic:playlist-id" }
] }
```

Anything the deck cannot reach shows up as a dead station on the dial — that is what a real
station going off-air looks like too.

---

## What it deliberately does not do

- **No accounts, no telemetry, no analytics.** The only outbound requests are the radio
  streams, your own music server, and the weather API for the temperature strip.
- **No bundled music.** The Android build reads the device's own library; the desktop build
  reads your server. There is no sample album anywhere in the repo.
- **No location baked in.** Presets ship as public stations; nothing in the source names a
  region, a town, or a network.

---

## Troubleshooting

| Symptom | Cause |
|---|---|
| Changer shows empty bays (desktop) | No `music_server` in `deck.json`, or the server rejected the credentials. The log line says which. |
| A preset is silent | The public stream moved. Replace the URL in `presets` or `Stations.java`. |
| `.m3u8` (HLS) station will not play | Not supported — Android's WebView media stack returns `MEDIA_ERR_SRC_NOT_SUPPORTED`. Use an MP3/AAC stream. |
| Entertainment modes look blank | The frame set for that mode is missing from `assets/`. Only the dolphin clip ships. |
| Speed reads `--` | No GPS fix, or location permission denied. |

---

## Roadmap

- **In-app setup screen** — enter server URL, user and password on the device, store them in
  app preferences, and stop requiring a rebuild to change presets. This is the one thing
  standing between "runs anywhere" and "a stranger can configure it".
- Ship the remaining decoded clips (28 of the archive's 83 are wired to the list).
- Editable presets on Android without a rebuild.
