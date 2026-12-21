# Contributing

Bug reports and pull requests are welcome. This is a small project with one rule that
matters: **the deck has to behave like the manual says it does.**

## Before you open a PR

- Check it against the operation manual behaviour. If the real unit did something different,
  the real unit wins.
- No assets from the original hardware. No firmware, no `.lkd` animation data, no ripped
  artwork or audio. Anything visual must be drawn for this project and licensed with it.
- No personal data. The build ships with public radio streams only; keep your own server
  details, credentials, hosts and bookmarks out of the tree.
- Keep it dependency-free where you can. The Android build has no Gradle on purpose.

## Building

```bash
cd android && MODSDECK_KS_PASS='...' ./build.sh     # APK
cd deck && python3 server.py                         # desktop, http://127.0.0.1:8790
```

## Style

- Android: plain Java, no libraries, no lambdas needed, keep it readable on a small screen.
- Desktop: stdlib Python only.
- Interface: the panel is a fixed character grid; if a new readout cannot be drawn from
  that grid, it does not belong on the panel.

## Reporting a bug

Use the issue template. Include: platform and version, what you pressed, what the panel
showed, and what you expected. A photo of the screen beats a description.
