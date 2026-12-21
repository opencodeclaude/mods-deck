# Privacy

What mods-deck sends over the network, and when. The app is a local deck; there is no
account, no telemetry, and no analytics.

## Outbound requests

| When | Host | What is sent |
|---|---|---|
| You open the radio dial | `de1.api.radio-browser.info` (or another mirror of radio-browser.info) | The station search term or country tag you typed. Your IP is visible to them as with any web request. |
| You pick a GTA band station | stream hosts listed at `GTARadio.net` | Nothing but the request for the stream itself. |
| You enable the weather readout | `api.open-meteo.com` | Your latitude and longitude, rounded, to fetch the current conditions shown on the panel. |
| You point it at your own music server | whatever URL you put in `deck.json` | Your own credentials for that server, sent only to that server. |

Nothing else leaves the device. Album art and stream metadata come from those same
requests; nothing is uploaded.

## Local data

- `deck.json` holds your music server URL, user and password in plain text on the device.
  It is excluded from this repository and must never be committed.
- The app stores its settings and cached library metadata in the app's own private
  storage directory. Uninstalling removes it.

## Location

The location permission is used only to pick weather for geo search and the speed readout
in the GTA band. If you deny it, the deck still works; the weather line and speed readout
stay blank.

## What we do not do

- No usage reporting, crash reporting, fingerprinting or advertising identifiers.
- No third-party SDKs.
- No account, no sign-in, no cloud sync.
