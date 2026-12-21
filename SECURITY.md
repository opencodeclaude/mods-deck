# Security

## Supported versions

The latest release is the supported version. Older tags are kept for history.

## Hardening in the build

- **Cleartext HTTP is off** except for `127.0.0.1` / `localhost` (`network_security_config`).
  Every station in the shipped dial is HTTPS, so nothing else needs plain HTTP.
- **The WebView only loads the loopback page.** File access, content access and file-URL
  access are disabled, and navigation to any host other than `127.0.0.1` / `localhost` is
  blocked.
- **The loopback server binds `127.0.0.1`**, so it is not reachable from the network.
- **No third-party SDKs.** No analytics, crash reporting, ads or attribution libraries; the
  only permissions are internet, location (for the speed strip) and audio-library read.

## What this app touches

- **No accounts, no telemetry, no analytics.** No third-party SDKs are linked in.
- The Android build serves its own assets over a loopback socket bound to `127.0.0.1`;
  nothing is exposed to the network.
- The only outbound requests are the radio streams in the dial, an optional music server,
  and a weather API for the temperature strip.

## Credentials

A music-server password saved through the setup screen is stored in the app's private
preferences (`SharedPreferences` on Android, `deck.json` or `music.env` on desktop). It is
sent only to the server URL you configured, using the server's own HTTP API.

If that is not the trade-off you want, point the deck at a read-only or unauthenticated
library account - the app only needs to browse albums and stream.

## Reporting

Open a private security advisory on this repository, or email the address in the git log.
Please do not open a public issue for a credential or privilege problem.
