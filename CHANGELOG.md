# Changelog

All notable changes to this project. Versions are tagged in git and mirrored as releases.

## v1.7.4

- Switching back to the readout clears the last clip; it used to keep painting the animation.
- `readout` is accepted as a mode value instead of silently cycling to the next one.
- Docs brought current: README panel row and tuner row, the operation manual, SETUP roadmap,
  and this changelog; screenshots re-captured from this build.

## v1.7.3

- Saver starts after **10 seconds** untouched instead of a minute.

## v1.7.2

- Clips rebuilt on V1's four-step grey ramp with the panel's glow, after an earlier pass
  had thresholded them to one bit and crushed the shading.
- MOVIE1 is the original V1 dolphin set, taken from the old build.

## v1.7.1

- Boots to the readout instead of an animation; entertainment clips are opt-in, saver aside.
- A readout mode no longer borrows another mode's clip.
- Tuner prints the unit's fields: band + preset, ST, station, type, signal bars.
- Restored manual passages an earlier rewrite had emptied.

## v1.7.0

- The whole stock entertainment library: 28 clips across 32 ENTERTAINMENT entries, switchable
  from the list on both builds.
- Fixed clips 404ing on Android (the frame route answered with a fixed folder name).
- Fixed animations drawing underneath the tuner readout instead of owning the panel.

## v1.6.0

- Stock OEL clips restored (the rewrite had replaced them with hand-drawn frames).
- Idle screensaver; the volume overlay no longer sticks and hides every readout.
- Saved presets read properly on the panel.

## v1.5.1

Fixes found by installing on a real device (Pixel 10 Pro XL, Android 17):

- **The app showed "connection refused" on first run.** The loopback server bound to the
  IPv6 loopback while the WebView asked `127.0.0.1`. It now binds IPv4 explicitly, with a
  short retry if a previous instance still holds the port.
- **Opening Setup bounced straight back to the deck.** The error-retry handler fired on
  subresources, so a missing icon re-navigated the page. It only reacts to main-frame errors
  now, and gives the server up to six tries on a cold start.
- The manual reported version 1.1; it reports the real version again.

## v1.5.0

- **Setup screen.** Open MANUAL → Setup to set the six presets without a rebuild, and on
  desktop to point the deck at a music server. Settings are stored on the device; the
  password is only ever sent to the server it belongs to.
- Android presets come from the setup screen when you save any, and fall back to the
  compiled defaults when you have not.
- Desktop gains `/api/setup` and `/api/setup/test`, so the deck can be configured from the
  browser instead of by editing `deck.json`.
- README rebuilt: hero capture, feature table, architecture notes, badges, and a
  troubleshooting link.

## v1.4.0

- **Vanilla build.** The six-disc magazine is filled from the configured music server
  instead of six hardcoded album ids, and the dial ships public stations that stream
  worldwide instead of the maintainer's regional ones.
- With no server configured the deck still runs: tuner plays, changer shows empty bays.

## v1.3.1

- Fixed the display modes drawing nothing: the app asked for its frame set before the deck
  state had loaded, so every mode fell back to the default set and painted a blank panel.
- Added an original 48-frame dolphin clip for BGV1/BGV2/BGP1, GPL with the rest of the source.

## v1.3.0

- First public release: faceplate, tuner, changer, menus, GPS speed and temperature,
  in-app manual, credits roll.

## Earlier

- Pre-release work: the OEL renderer, the six-disc changer, the manual-derived menu trees,
  and the no-Gradle Android build.
