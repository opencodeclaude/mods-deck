"""MODS deck server: serves the clickable faceplate and drives the audio.

Endpoints
    GET  /                the page
    GET  /api/state       current deck state (track, mode, volume, binder)
    POST /api/action      {"action": "...", "value": ...}
    GET  /frames/<f>      decoded OEL animation frames

Audio: any Subsonic-compatible music server if credentials exist in deck.json, otherwise a silent
demo mode so the interface is still fully exploreable.
"""
import json
import os
import time
import urllib.parse
import urllib.request
from http.server import SimpleHTTPRequestHandler, ThreadingHTTPServer

ROOT = os.path.dirname(os.path.abspath(__file__))
CONF = os.path.join(ROOT, "deck.json")
STATE = {
    "power": True,
    "source": "Library",
    "mode": "readout",       # the panel shows its readout until an entertainment mode is picked
    "volume": 40,
    "muted": False,
    "playing": False,
    "track": {"title": "No disc", "artist": "", "album": "", "cover": ""},
    "queue": [],
    "index": 0,
    "disc": None,            # which binder slot is loaded
    "flap": "closed",        # closed | open
    "preset": None,
}
CONFIG = {}


def load_conf():
    global CONFIG
    try:
        with open(CONF) as f:
            CONFIG = json.load(f)
    except OSError:
        CONFIG = {"music_server": {"url": "", "user": "", "password": ""},
                  "presets": [{"name": "Preset %d" % i, "playlist": ""} for i in range(1, 7)]}


def subsonic(endpoint, **params):
    nd = CONFIG.get("music_server", {})
    if not nd.get("url") or not nd.get("user"):
        return None
    q = {"u": nd["user"], "p": nd.get("password", ""), "v": "1.16.1", "c": "pioneer-deck", "f": "json"}
    q.update({k: v for k, v in params.items() if v is not None})
    url = nd["url"].rstrip("/") + "/rest/" + endpoint + "?" + urllib.parse.urlencode(q)
    try:
        with urllib.request.urlopen(url, timeout=10) as r:
            return json.loads(r.read() or b"{}").get("subsonic-response", {})
    except Exception as e:
        print("subsonic error:", e)
        return None


def fetch_playlist(name):
    """Return a list of tracks for a playlist name (falls back to random songs)."""
    pls = subsonic("getPlaylists") or {}
    pid = None
    for p in pls.get("playlists", {}).get("playlist", []) or []:
        if p.get("name") == name:
            pid = p.get("id")
    tracks = []
    if pid:
        pl = subsonic("getPlaylist", id=pid) or {}
        for e in pl.get("playlist", {}).get("entry", []) or []:
            tracks.append({"id": e.get("id"), "title": e.get("title", ""),
                           "artist": e.get("artist", ""), "album": e.get("album", ""),
                           "cover": e.get("coverArt", "")})
    if not tracks:
        rs = subsonic("getRandomSongs", size=25) or {}
        for e in rs.get("randomSongs", {}).get("song", []) or []:
            tracks.append({"id": e.get("id"), "title": e.get("title", ""),
                           "artist": e.get("artist", ""), "album": e.get("album", ""),
                           "cover": e.get("coverArt", "")})
    return tracks


def stream_url(track_id):
    nd = CONFIG.get("music_server", {})
    if not track_id or not nd.get("url"):
        return ""
    q = urllib.parse.urlencode({"u": nd.get("user", ""), "p": nd.get("password", ""),
                                "v": "1.16.1", "c": "pioneer-deck", "id": track_id})
    return nd["url"].rstrip("/") + "/rest/stream?" + q


def binder():
    """The 25 sleeve slots: the current queue if we have one, else placeholders."""
    q = STATE["queue"]
    out = []
    for i in range(25):
        if i < len(q):
            t = q[i]
            out.append({"slot": i + 1, "title": t["title"], "artist": t["artist"],
                        "cover": t.get("cover", ""), "loaded": STATE["disc"] == i})
        else:
            out.append({"slot": i + 1, "title": "", "artist": "", "cover": "", "loaded": False})
    return out


def act(action, value):
    try:
        _act(action, value)
    except Exception as exc:
        print("action failed:", action, repr(value), exc)
    # pressing a tuning control implies you want the tuner, but never steal a spinning CD
    if action in ("preset", "band") and STATE.get("source") in ("Library", "AUX"):
        STATE["source"] = "Tuner"
    if action in ("next", "prev") and STATE.get("source") in ("Library", "AUX"):
        STATE["source"] = "Tuner"
    sync_stream()
    if STATE["source"] == "Tuner" and not STATE["stream"]:
        STATE["playing"] = False
    elif action in ("preset", "source", "band") and STATE["stream"]:
        STATE["playing"] = True


def _act(action, value):
    if action == "power":
        STATE["power"] = not STATE["power"]
    elif action == "source":
        sources = ["Tuner", "Library", "AUX"]
        if value in sources:
            STATE["source"] = value
        else:
            STATE["source"] = sources[(sources.index(STATE["source"]) + 1) % len(sources)]
        STATE["stream"] = tuner_stream() if STATE["source"] == "Tuner" else STATE["track"].get("stream", "")
        STATE["playing"] = bool(STATE["stream"])
        show_overlay("source", text=str(STATE["source"]).upper())
    elif action == "mode":
        modes = ENT_MODES
        if value in modes or value == "readout":     # "readout" is the panel's idle state
            STATE["mode"] = value
        else:
            i = modes.index(STATE["mode"]) if STATE["mode"] in modes else 0
            STATE["mode"] = modes[(i + 1) % len(modes)]
    elif action == "volume":
        STATE["volume"] = max(0, min(62, int(value)))
    elif action in ("vol_up", "vol_down"):
        STATE["muted"] = False          # turning the knob cancels ATT
        step = 2 if action == "vol_up" else -2
        STATE["volume"] = max(0, min(62, STATE.get("volume", 40) + step))
        show_overlay("volume", value=STATE["volume"])
    elif action == "power":
        STATE["power"] = not STATE.get("power", True)
        if not STATE["power"]:
            STATE["playing"] = False
        show_overlay("source", text="ON" if STATE["power"] else "OFF")
    elif action == "att":
        STATE["muted"] = not STATE["muted"]
        show_overlay("mute" if STATE["muted"] else "volume",
                     text="ATT" if STATE["muted"] else "", value=STATE["volume"])
    elif action == "playpause":
        STATE["playing"] = not STATE["playing"]
    elif action == "search":
        # SCAN/RANDOM/REPEAT behave the way the manual describes them for CD
        disc = STATE.get("disc") or {}
        tracks = disc.get("tracks") or []
        if STATE.get("source") == "CD" and tracks:
            import random as _r
            disc["index"] = STATE.get("scan_from") if False else _r.randrange(len(tracks))
            t = tracks[disc["index"]]
            STATE["track"] = {"title": t["title"], "artist": disc.get("artist", ""),
                              "album": disc.get("album", ""),
                              "cover": f"assets/discs/disc{disc['slot']}.jpg",
                              "stream": stream_url(t["id"]), "number": disc["index"] + 1,
                              "total": len(tracks), "duration": t.get("duration", 0)}
            STATE["playing"] = True
            show_overlay("track", text=f"SCAN {disc['index'] + 1:02d}")
    elif action == "seek":
        # tuner: MULTI-CONTROL up/down steps the station list
        step = int(value or 1)
        if TUNER["stations"]:
            TUNER["index"] = (current_dial_index() + (1 if step > 0 else -1)) % len(TUNER["stations"])
            TUNER["station"] = TUNER["stations"][TUNER["index"]]
            STATE["playing"] = True
    elif action == "eject":
        # OPEN/CLOSE only moves the face and the tray; whatever is playing keeps playing
        STATE["eject"] = not STATE.get("eject", False)
        STATE["flap"] = "open" if STATE["eject"] else "closed"
    elif action == "disc":
        # keys 1-6 and the API both land here. Hand off to the changer path: storing a
        # bare slot number in STATE["disc"] used to make cd_state() raise on the next
        # poll, which killed every screen until the server was restarted.
        _act("load", value)
    elif action == "preset":
        preset_tune(value)
    elif action in ("next", "prev"):
        disc = STATE.get("disc") or {}
        tracks = disc.get("tracks") or []
        if STATE.get("source") == "CD" and tracks:
            step = 1 if action == "next" else -1
            disc["index"] = (disc.get("index", 0) + step) % len(tracks)
            t = tracks[disc["index"]]
            STATE["track"] = {"title": t["title"], "artist": disc.get("artist", ""),
                              "album": disc.get("album", ""),
                              "cover": f"assets/discs/disc{disc['slot']}.jpg",
                              "stream": stream_url(t["id"]), "number": disc["index"] + 1,
                              "total": len(tracks), "duration": t.get("duration", 0)}
            STATE["playing"] = True
            show_overlay("track", text=f"TRACK {disc['index'] + 1:02d}")
        elif STATE["queue"]:
            STATE["index"] = (STATE["index"] + (1 if action == "next" else -1)) % len(STATE["queue"])
            load_track()

    elif action == "load":
        slot = int(value or 1)
        d = next((x for x in library_albums() if x["slot"] == slot), None)
        if d:
            STATE["disc"] = {"slot": slot, "artist": d["artist"], "album": d["album"],
                             "cover": f"assets/discs/disc{slot}.jpg", "tracks": disc_tracks(slot), "index": 0}
            STATE["source"] = "CD"
            if STATE["disc"]["tracks"]:
                t = STATE["disc"]["tracks"][0]
                STATE["stream"] = stream_url(t["id"])
                STATE["stream"] = STATE["stream"].replace("+", "%20")
                STATE["track"] = {"title": t["title"], "artist": d["artist"], "album": d["album"],
                                  "cover": f"assets/discs/disc{slot}.jpg", "stream": STATE["stream"],
                                  "number": 1, "total": len(STATE["disc"]["tracks"]),
                                  "duration": t.get("duration", 0)}
                STATE["disc"]["index"] = 0
                STATE["playing"] = True
        if d:
            return
        try:
            n = int(value)
        except (TypeError, ValueError):
            return
        presets = CONFIG.get("presets", [])
        name = presets[n - 1].get("playlist", "") if len(presets) >= n else ""
        STATE["preset"] = n
        STATE["queue"] = fetch_playlist(name)
        STATE["index"] = 0
        load_track()
    elif action == "function_menu":
        UI["open"] = True
        UI["menu"] = "function"
        UI["cursor"] = 0
    elif action == "audio_menu":
        UI["open"] = True
        UI["menu"] = "audio"
        UI["cursor"] = 0
    elif action in ("tune_up", "tune_down"):
        if not TUNER["stations"]:
            tune()
        if STATE["source"] != "Tuner":
            STATE["source"] = "Tuner"
        step = 1 if action == "tune_up" else -1
        TUNER["index"] = (current_dial_index() + step) % max(1, len(TUNER["stations"]))
        TUNER["station"] = TUNER["stations"][TUNER["index"]] if TUNER["stations"] else TUNER.get("station")
        show_overlay("station", text=(TUNER.get("station") or {}).get("name", "")[:20])
        STATE["playing"] = True
    elif action == "menu":
        UI["open"] = not UI["open"]
        if UI["open"]:
            UI["menu"] = "main"
            UI["cursor"] = 0
    elif action == "menu_move":
        if UI["open"]:
            menu_move(int(value or 1))
    elif action == "menu_enter":
        if UI["open"]:
            menu_enter()
    elif action == "esc":
        if UI["open"]:
            if UI["menu"] != "main":
                UI["menu"] = UI["stack"].pop() if UI["stack"] else "main"
                UI["cursor"] = 0
            else:
                UI["open"] = False
        else:
            show_overlay("source", text="RADIO")
    elif action == "ent":
        UI["open"] = True
        UI["menu"] = "entertainment"
        UI["cursor"] = 0
    elif action == "text":
        # TEXT on a CD shows the disc title / artist, on radio it shows the clock
        show_overlay("source", text=(STATE.get("disc") or {}).get("album", "CLOCK") if STATE["source"] == "CD" else "CLOCK")
    elif action == "disp":
        STATE["dim"] = (STATE.get("dim", 0) + 1) % 3            # FULL / PART / OFF like DISP/SCRL
        show_overlay("source", text=["FULL", "PART", "OFF"][STATE["dim"]])
    elif action == "sfeq":
        SFEQ_OPTS = ["SFEQ OFF", "CUSTOM1", "CUSTOM2", "FLAT", "SUPER BASS"]
        SETTINGS["sfeq"] = (SETTINGS.get("sfeq", 0) + 1) % len(SFEQ_OPTS)
        show_overlay("source", text=SFEQ_OPTS[SETTINGS["sfeq"]])
    elif action == "bsm":
        show_overlay("source", text="BSM MEMORY")
    elif action == "local_seek":
        show_overlay("source", text="LOCAL SEEK")
    elif action == "seek_mode":
        SETTINGS["seek_mode"] = (SETTINGS.get("seek_mode", 0) + 1) % 2
        show_overlay("source", text=["SEEK ALL", "SEEK LOCAL"][SETTINGS["seek_mode"]])
    elif action == "preset_list":
        UI["open"] = True
        UI["menu"] = "preset_list"
        UI["cursor"] = 0
    elif action == "eq":
        SETTINGS["eq"] = (SETTINGS["eq"] + 1) % len(EQ_CURVES)
        show_overlay("eq", name=EQ_CURVES[SETTINGS["eq"]])
    elif action == "clock":
        SETTINGS["clock_disp"] = not SETTINGS["clock_disp"]
        STATE["mode"] = "eclk" if SETTINGS["clock_disp"] else "bgv1"
    elif action == "band":
        # PRESET is a virtual band (the six stored stations); stepping from it
        # must land on a real band instead of raising and killing the action
        order = ["FM1", "FM2", "FM3", "AM", "GTA"]
        if value in order:
            nxt = value                      # direct band selection
        else:
            cur = TUNER["band"] if TUNER["band"] in order else "AM"
            nxt = order[(order.index(cur) + 1) % len(order)]
        tune(nxt)
        STATE["source"] = "Tuner"
    elif action == "tune_preset":
        try:
            n = int(value)
        except (TypeError, ValueError):
            return
        saved = CONFIG.get("tuner_presets", [])
        if len(saved) >= n and saved[n - 1]:
            st = saved[n - 1]
            if not TUNER["stations"]:
                tune()
            TUNER["stations"].insert(0, st)
            TUNER["index"] = 0
            STATE["source"] = "Tuner"
            STATE["playing"] = True
    elif action == "store_preset":
        try:
            n = int(value)
        except (TypeError, ValueError):
            return
        if TUNER["stations"]:
            tp = CONFIG.setdefault("tuner_presets", [None] * 6)
            while len(tp) < 6:
                tp.append(None)
            tp[n - 1] = TUNER["stations"][TUNER["index"]]
            with open(CONF, "w") as f:
                json.dump(CONFIG, f, indent=1)
    elif action == "location":
        try:
            lat, lon = value.split(",")
            set_location(lat, lon)
        except (AttributeError, ValueError):
            pass
    elif action == "reset":
        STATE.update({"mode": "bgv1", "volume": 40, "muted": False, "playing": False,
                      "disc": None, "flap": "closed", "preset": None})


def sync_stream():
    if STATE["source"] == "CD":
        STATE["stream"] = (STATE.get("track") or {}).get("stream", "")
    elif STATE["source"] == "Tuner":
        STATE["stream"] = tuner_stream()
    elif STATE["source"] == "CD":
        STATE["stream"] = (STATE.get("track") or {}).get("stream", "")
    else:
        STATE["stream"] = STATE["track"].get("stream", "")


def tuner_stream():
    if not TUNER["stations"]:
        return ""
    return TUNER["stations"][TUNER["index"]]["url"]


def load_track():
    if not STATE["queue"]:
        return
    t = STATE["queue"][STATE["index"] % len(STATE["queue"])]
    STATE["track"] = {"title": t["title"], "artist": t["artist"], "album": t["album"],
                      "cover": t.get("cover", ""), "stream": stream_url(t["id"])}


# ---------------------------------------------------------------- tuner ----
RB = "https://de1.api.radio-browser.info/json"
HOME = (0.0, 0.0)          # QC
TUNER = {
    "band": "FM1",
    "stations": [],
    "index": 0,
    "lat": HOME[0],
    "lon": HOME[1],
    "place": "QC",
}
BANDS = {
    "FM1": {"codec": "MP3", "tags": "", "label": "FM1 music"},
    "FM2": {"codec": "", "tags": "talk,news", "label": "FM2 talk"},
    "FM3": {"codec": "", "tags": "", "label": "FM3 local"},
    "AM": {"codec": "", "tags": "talk,oldies", "label": "AM"},
}


def haversine(a, b):
    import math
    lat1, lon1, lat2, lon2 = map(math.radians, [a[0], b[0], a[1], b[1]])
    dlat, dlon = lat2 - lat1, lon2 - lon1
    h = math.sin(dlat / 2) ** 2 + math.cos(lat1) * math.cos(lat2) * math.sin(dlon / 2) ** 2
    return 6371.0 * 2 * math.asin(math.sqrt(h))


def rb_json(path):
    req = urllib.request.Request(RB + path, headers={"User-Agent": "pioneer-deck/1.0"})
    try:
        with urllib.request.urlopen(req, timeout=15) as r:
            return json.loads(r.read() or b"[]")
    except Exception as e:
        print("radio-browser error:", e)
        return []






# ------------------------------------------------------------------ discs ----
# Six discs in the changer, read from the configured music library. Album names that the
# rips left as "[Unknown Album]" are identified from their track lists.
# The six-disc magazine holds six albums out of whatever library the user
# configured - never a fixed list, because those ids only exist on one machine.
DISC_CACHE = {"at": 0.0, "items": []}


def test_music(url, user, password):
    """Ping a Subsonic server with the credentials the user just typed."""
    if not url:
        return True, "no server configured"
    q = {"u": user or "", "p": password or "", "v": "1.16.1", "c": "mods-deck", "f": "json"}
    try:
        full = url.rstrip("/") + "/rest/ping.view?" + urllib.parse.urlencode(q)
        with urllib.request.urlopen(full, timeout=8) as r:
            d = json.loads(r.read() or b"{}").get("subsonic-response", {})
    except Exception as exc:
        return False, "cannot reach %s (%s)" % (url, str(exc)[:60])
    if d.get("status") == "ok":
        return True, "connected"
    err = (d.get("error") or {}).get("message", "server refused the credentials")
    return False, err


def library_albums(size=6):
    """Six albums from the configured music server, or [] when there isn't one."""
    now = time.time()
    if DISC_CACHE["items"] and now - DISC_CACHE["at"] < 60:
        return DISC_CACHE["items"]
    if not MUSIC["user"] or not MUSIC["base"]:
        return []
    q = {"u": MUSIC["user"], "p": MUSIC["pass"], "v": "1.16.1", "c": "deck", "f": "json",
         "type": "random", "size": str(size)}
    try:
        url = MUSIC["base"] + "/getAlbumList2.view?" + urllib.parse.urlencode(q)
        resp = json.loads(urllib.request.urlopen(url, timeout=15).read()).get("subsonic-response", {})
        albums = (resp.get("albumList2") or {}).get("album") or []
        if isinstance(albums, dict):
            albums = [albums]
        items = [{"slot": i + 1, "id": a.get("id", ""), "artist": a.get("artist", ""),
                  "album": a.get("name", "")} for i, a in enumerate(albums[:size])]
    except Exception as exc:
        print("library_albums error:", exc)
        return []
    DISC_CACHE.update(at=now, items=items)
    return items
MUSIC = {"user": "", "pass": "", "base": "/rest"}


def load_music_conf():
    path = os.path.expanduser("~/.config/mods-deck/music.env")
    try:
        for line in open(path):
            if "=" in line:
                k, v = line.strip().split("=", 1)
                if k in ("MODSDECK_USER", "NAVIDROME_USER"):
                    MUSIC["user"] = v
                elif k in ("MODSDECK_PASS", "NAVIDROME_PASS"):
                    MUSIC["pass"] = v
    except FileNotFoundError:
        pass
    try:
        nd = json.load(open(os.path.join(ROOT, "deck.json"))).get("music_server", {})
        if nd.get("url"):
            MUSIC["base"] = nd["url"].rstrip("/") + "/rest"
    except Exception as exc:
        print("music base error:", exc)


def sub(params):
    q = dict(params)
    q.update({"u": MUSIC["user"], "p": MUSIC["pass"], "v": "1.16.1", "c": "deck", "f": "json"})
    url = MUSIC["base"] + "/getAlbum.view?" + urllib.parse.urlencode(q)
    resp = json.loads(urllib.request.urlopen(url, timeout=20).read()).get("subsonic-response", {})
    if resp.get("status") != "ok" or "album" not in resp:
        err = (resp.get("error") or {}).get("message", "no album in response")
        raise RuntimeError(f"music server refused the album request: {err}")
    return resp["album"]


def disc_tracks(slot):
    d = next((x for x in library_albums() if x["slot"] == int(slot)), None)
    if not d:
        return []
    try:
        songs = sub({"id": d["id"]}).get("song", [])
    except Exception as exc:
        print("disc_tracks error:", exc)
        return []
    if isinstance(songs, dict):          # single-song albums come back as an object
        songs = [songs]
    # the library holds duplicate rips of the same file: one entry per disc/track
    seen, out = set(), []
    for s in songs:
        key = (s.get("discNumber", 1), s.get("track", 0), s.get("size"), s["title"])
        if key in seen:
            continue
        seen.add(key)
        out.append({"id": s["id"], "title": s["title"], "duration": s.get("duration", 0),
                    "track": s.get("track", 0), "disc": s.get("discNumber", 1)})
    out.sort(key=lambda x: (x.get("disc", 1), x.get("track", 0)))
    return out


def stream_url(song_id):
    q = {"u": MUSIC["user"], "p": MUSIC["pass"], "v": "1.16.1", "c": "deck", "id": song_id}
    return MUSIC["base"] + "/stream.view?" + urllib.parse.urlencode(q)


# ------------------------------------------------------- other bands ----
FM2_ROCK = [
    ("RP Rock Mix", "https://stream.radioparadise.com/rock-128", "Paradise, CA", "rock"),
    ("FIP Rock", "https://icecast.radiofrance.fr/fiprock-midfi.mp3", "Paris, FR", "rock"),
    ("Lynx Classic Rock", "https://rock-lynxradio.radioca.st/stream", "Net", "deep classic rock"),
    ("Choice Classic Rock", "https://streamer.radio.co/s66f2626b4/listen", "Net", "classic rock"),
]
FM3_NEWS = [
    # news / talk that streams worldwide, so the band is alive anywhere
    ("BBC World Service", "https://stream.live.vc.bbcmedia.co.uk/bbc_world_service", "London, UK", "news / talk"),
    ("NPR News", "https://npr-ice.streamguys1.com/live.mp3", "Washington, DC", "news / talk"),
    ("France Info", "https://icecast.radiofrance.fr/franceinfo-midfi.mp3", "Paris, FR", "news"),
    ("France Inter", "https://icecast.radiofrance.fr/franceinter-midfi.mp3", "Paris, FR", "news / talk"),
]
AM_LOCAL = [
    ("BBC World Service", "https://stream.live.vc.bbcmedia.co.uk/bbc_world_service", "London, UK", "news / talk"),
    ("NPR News", "https://npr-ice.streamguys1.com/live.mp3", "Washington, DC", "news / talk"),
    ("France Info", "https://icecast.radiofrance.fr/franceinfo-midfi.mp3", "Paris, FR", "news"),
    ("France Inter", "https://icecast.radiofrance.fr/franceinter-midfi.mp3", "Paris, FR", "news / talk"),
]


def band_list(band):
    table = {"FM2": FM2_ROCK, "FM3": FM3_NEWS, "AM": AM_LOCAL}
    rows = table.get(band) or []
    return [{"name": n, "url": u, "codec": "AAC/MP3", "bitrate": 0,
             "state": note, "place": city, "km": None, "uuid": ""}
            for n, u, city, note in rows]


# ------------------------------------------------------------- GTA band ----
# The in-game dials, verified playing (GTARadio.net streams, MP3).
GTA_STATIONS = [
    # GTA IV
    ("Liberty Rock Radio 97.8", "IV", "liberty_rock"),
    ("Vice City FM", "IV", "vcfm"),
    ("The Journey", "IV", "classical_ambient"),
    ("Liberty City Hardcore", "IV", "hardcore"),
    ("Radio Broker", "IV", "dance_rock"),
    ("Fusion FM", "IV", "fusion_fm"),
    ("The Beat 102.7", "IV", "beat_95"),
    ("The Classics 104.1", "IV", "ny_classics"),
    ("K109 The Studio", "IV", "k109_the_studio"),
    ("Jazz Nation Radio 108.5", "IV", "jazz_nation"),
    ("The Vibe 98.8", "IV", "the_vibe"),
    ("Electro Choc", "IV", "dance_mix"),
    ("Ram Jam FM", "IV", "ramjamfm"),
    ("Massive B Soundsystem 96.9", "IV", "bobby_konders"),
    ("Tuff Gong Radio", "IV", "babylon"),
    ("San Juan Sounds", "IV", "san_juan_sounds"),
    ("International Funk 99", "IV", "afro_beat"),
    ("Self Actualization FM", "IV", "meditation"),
    # GTA III
    ("Head Radio", "III", "head"),
    ("Rise FM", "III", "rise"),
    ("Lips 106", "III", "lips"),
    ("Game Radio", "III", "game"),
    ("MSX FM", "III", "msx"),
    ("K-JAH", "III", "kjah"),
    ("Flashback 95.6", "III", "flash"),
    ("Double Cleff FM", "III", "class"),
    ("Chatterbox FM", "III", "chat"),
]


def gta_dial():
    return [{"name": n, "url": f"https://audio.gtaradio.net/{'3' if g == 'III' else '4'}/{slug}",
             "codec": "MP3", "bitrate": 128, "state": f"GTA {g}", "place": f"GTA {g}",
             "km": None, "uuid": ""} for n, g, slug in GTA_STATIONS]


# ------------------------------------------------------------- presets ----
# The six keys are hard-tuned by ear, the way you'd store them in the car:
# local Canadian rock on 1-3, news/talk on 4-6. No metal, no French talk.
PRESETS = [
    # Six public stations that work anywhere, so a fresh install has a live dial.
    # Point deck.json at your own list to change them.
    {"key": 1, "name": "Radio Paradise", "url": "https://stream.radioparadise.com/mp3-128",
     "note": "eclectic rock", "city": "Paradise, CA", "codec": "MP3"},
    {"key": 2, "name": "RP Mellow Mix", "url": "https://stream.radioparadise.com/mellow-128",
     "note": "mellow", "city": "Paradise, CA", "codec": "AAC"},
    {"key": 3, "name": "RP Rock Mix", "url": "https://stream.radioparadise.com/rock-128",
     "note": "rock", "city": "Paradise, CA", "codec": "AAC"},
    {"key": 4, "name": "FIP", "url": "https://icecast.radiofrance.fr/fip-midfi.mp3",
     "note": "eclectic", "city": "Paris, FR", "codec": "MP3"},
    {"key": 5, "name": "FIP Jazz", "url": "https://icecast.radiofrance.fr/fipjazz-midfi.mp3",
     "note": "jazz", "city": "Paris, FR", "codec": "MP3"},
    {"key": 6, "name": "FIP Groove", "url": "https://icecast.radiofrance.fr/fipgroove-midfi.mp3",
     "note": "groove", "city": "Paris, FR", "codec": "MP3"},
]

# bands that must never reach the dial: the death-metal station that came up first
BLOCK = ("metal", "metalcore", "death", "grindcore", "screamo", "hardcore", "thrash", "black metal")


def blocked(st):
    t = ((st.get("name") or "") + " " + (st.get("tags") or "")).lower()
    if any(b in t for b in BLOCK):
        return True
    # HLS playlists are not playable here (Chrome without MSE/HLS support):
    # every .m3u8 station ends as MEDIA_ERR_SRC_NOT_SUPPORTED on the wall.
    url = (st.get("url_resolved") or st.get("url") or "").lower()
    return ".m3u8" in url


def preset_tune(key):
    if TUNER.get("band") == "GTA":
        dial = gta_dial()
        try:
            key = int(key)
        except (TypeError, ValueError):
            return TUNER
        if 1 <= key <= len(dial):
            st = dial[key - 1]
            TUNER["stations"], TUNER["index"] = dial, key - 1
            TUNER["station"] = st
            STATE["playing"] = True
            show_overlay("station", text=st["name"][:22])
        return TUNER
    for p in PRESETS:
        if p["key"] == int(key):
            TUNER["band"] = "FM1"       # recalling a preset leaves you on the FM dial
            TUNER["index"] = p["key"] - 1
            TUNER["stations"] = [{"name": q["name"], "url": q["url"], "codec": q["codec"],
                                  "bitrate": 0, "state": q["note"], "place": q.get("city", q["note"]),
                                  "km": None, "uuid": ""}
                                 for q in PRESETS]
            return TUNER
    return TUNER


def tune(band=None):
    """Fill the tuner with stations for the current band, nearest first."""
    if band:
        TUNER["band"] = band
    if TUNER["band"] in ("FM2", "FM3", "AM"):
        TUNER["stations"] = band_list(TUNER["band"])
        TUNER["index"] = 0
        if TUNER["stations"]:
            TUNER["station"] = TUNER["stations"][0]
        return TUNER
    if TUNER["band"] == "GTA":
        TUNER["stations"] = gta_dial()
        TUNER["index"] = 0
        return TUNER
    cfg = BANDS.get(TUNER["band"], BANDS["FM1"])
    lat, lon = TUNER["lat"], TUNER["lon"]

    # 1) true geo search (dense areas only)
    geo = rb_json(f"/stations/search?geo_lat={lat}&geo_long={lon}&geo_distance=250"
                  f"&limit=60&hidebroken=true&order=votes&reverse=true")
    stations = geo

    # 2) rural fallback: whole country of stations that carry coordinates, then sort by distance
    if len(stations) < 6:
        wide = rb_json("/stations/search?countrycode=CA&limit=400&hidebroken=true&order=votes&reverse=true")
        stations = wide or stations

    if cfg["tags"]:
        tagged = [s for s in stations
                  if any(t in (s.get("tags") or "").lower() for t in cfg["tags"].split(","))]
        if tagged:
            stations = tagged
    if cfg["codec"]:
        stations = [s for s in stations if cfg["codec"].lower() in (s.get("codec") or "").lower()] or stations

    def dist(s):
        try:
            return haversine((lat, lon), (float(s["geo_lat"]), float(s["geo_long"])))
        except (KeyError, TypeError, ValueError):
            return None

    # stations without coordinates still matter on a rural dial: rank by region
    # first (our own province/state), then by real distance, then by nothing.
    home_region = ("Ontario", "Quebec", "ON", "QC")
    def rank(s):
        d = dist(s)
        st = (s.get("state") or "")
        local = 0 if any(r.lower() in st.lower() for r in home_region) else 1
        return (local, d if d is not None else 5000)
    stations = [x for x in stations if not blocked(x)]
    stations.sort(key=rank)
    stations = [s for s in stations if (s.get("codec") or "").lower() in ("mp3", "aac", "aac+", "")] or stations
    # the dial itself is the six presets plus close-in Canadian signals; the
    # alphabetical junk (Calm Radio, Nature Radio...) is not what this tuner is for
    stations = [x for x in stations
                if any(k in ((x.get("tags") or "") + (x.get("name") or "")).lower()
                       for k in ("rock", "news", "talk", "classic hits", "oldies", "70s", "80s"))]
    TUNER["stations"] = [{"name": s.get("name", "").strip("# "),
                          "url": s.get("url_resolved") or s.get("url", ""),
                          "codec": s.get("codec", ""), "bitrate": s.get("bitrate", 0),
                          "state": s.get("state") or s.get("country") or "",
                          "place": s.get("state") or s.get("country") or "",
                          "km": (round(dist(s), 1) if dist(s) is not None else None),
                          "uuid": s.get("stationuuid", "")} for s in stations[:40] if s.get("url_resolved") or s.get("url")]
    dial = [{"name": q["name"], "url": q["url"], "codec": q["codec"], "bitrate": 0,
             "state": q["note"], "place": q.get("city", q["note"]), "km": None, "uuid": "",
             "preset": q["key"]} for q in PRESETS]
    seen = {d["url"] for d in dial}
    dial += [x for x in TUNER["stations"] if x["url"] not in seen]
    TUNER["stations"] = dial[:40]
    TUNER["index"] = 0
    return TUNER


def cd_state():
    disc = STATE.get("disc")
    if not isinstance(disc, dict):
        disc = {}
    tracks = disc.get("tracks") or []
    t = STATE.get("track") or {}
    return {"loaded": bool(tracks), "slot": disc.get("slot"), "album": disc.get("album"),
            "artist": disc.get("artist"),
            "track": disc.get("index", 0) + 1 if tracks else 0,
            "total": len(tracks),
            "title": t.get("title", ""), "duration": t.get("duration", 0),
            "tracks": [{"n": i + 1, "title": x["title"], "duration": x.get("duration", 0)}
                       for i, x in enumerate(tracks)]}


def current_dial_index():
    """Index of the station actually playing, so tuning steps from there."""
    cur = (TUNER.get("station") or {}).get("url")
    if cur:
        for i, x in enumerate(TUNER["stations"]):
            if x.get("url") == cur:
                return i
    return TUNER.get("index", 0)


def tuner_state():
    st = TUNER["stations"][TUNER["index"]] if TUNER["stations"] else None
    out = dict(TUNER)
    out["station"] = st
    return out


def set_location(lat, lon, place=""):
    TUNER["lat"], TUNER["lon"] = float(lat), float(lon)
    if place:
        TUNER["place"] = place
    tune()


# ------------------------------------------------------------------ gps ----
GPS = {"device": os.environ.get("MODSDECK_GPS", "/dev/ttyACM0"), "fix": False, "lat": None, "lon": None,
       "sats": 0, "last": 0, "raw": ""}   # raw NMEA and lat/lon stay server-side; the page only gets fix + sats


def _nmea_deg(val, hemi):
    if not val or not hemi:
        return None
    try:
        f = float(val)
    except ValueError:
        return None
    deg = int(f // 100)
    minutes = f - deg * 100
    out = deg + minutes / 60.0
    if hemi in ("S", "W"):
        out = -out
    return out


def gps_reader():
    """Read NMEA straight off the CDC device. No pyserial, no packages."""
    import termios, threading
    import tty
    dev = GPS["device"]

    def run():
        while True:
            try:
                fd = os.open(dev, os.O_RDONLY | os.O_NOCTTY)
            except OSError:
                time.sleep(5)
                continue
            try:
                tty.setraw(fd)
                buf = b""
                while True:
                    chunk = os.read(fd, 512)
                    if not chunk:
                        break
                    buf += chunk
                    while b"\n" in buf:
                        line, buf = buf.split(b"\n", 1)
                        line = line.decode("ascii", "replace").strip()
                        GPS["raw"] = line
                        if line.startswith(("$GPGGA", "$GNGGA")):
                            f = line.split(",")
                            if len(f) > 9 and f[6] not in ("0", ""):
                                lat = _nmea_deg(f[2], f[3])
                                lon = _nmea_deg(f[4], f[5])
                                if lat is not None and lon is not None:
                                    GPS.update(fix=True, lat=lat, lon=lon,
                                               sats=int(f[7] or 0), last=time.time())
                                    moved = haversine((TUNER["lat"], TUNER["lon"]), (lat, lon))
                                    if moved > 25:      # new town: retune
                                        TUNER["lat"], TUNER["lon"] = lat, lon
                                        TUNER["place"] = f"GPS {lat:.2f},{lon:.2f}"
                                        try:
                                            tune()
                                        except Exception as e:
                                            print("retune failed", e)
                            else:
                                GPS["fix"] = False
            except OSError:
                pass
            finally:
                try:
                    os.close(fd)
                except OSError:
                    pass
            time.sleep(3)

    threading.Thread(target=run, daemon=True).start()


# ----------------------------------------------------------------- menu ----
MENUS = {
    "main": ["FUNCTION", "AUDIO", "ENTERTAINMENT"],
    "function_cd": ["REPEAT", "RANDOM", "SCAN", "PAUSE", "COMP/BMX", "TITLE IN", "FOLDER"],
    "function_tuner": ["BSM MEMORY", "LOCAL SEEK", "SEEK MODE", "PRESET LIST"],
    "audio": ["POSITION", "BALANCE", "TIME ALIGN", "SUBWOOFER", "LPF", "HPF",
              "AUTO EQ", "EQ CURVE", "13-BAND GEQ", "BBE", "LOUDNESS", "ASL", "SOURCE LEVEL"],
    "entertainment": ["BGV1",
                      "BGV2",
                      "BGV3",
                      "BGV4",
                      "BGP1",
                      "BGP2",
                      "BGP3",
                      "BGP4",
                      "BGP5",
                      "MOVIE1",
                      "MOVIE2",
                      "MOVIE3",
                      "MOVIE4",
                      "MOVIE5",
                      "MOVIE6",
                      "MOVIE7",
                      "MOVIE8",
                      "MOVIE9",
                      "MOVIE10",
                      "COLOUR1",
                      "COLOUR2",
                      "COLOUR3",
                      "COLOUR4",
                      "COLOUR5",
                      "COLOUR6",
                      "COLOUR7",
                      "LEVEL1",
                      "LEVEL2",
                      "S/A1",
                      "S/A2",
                      "E.CLK",
                      "OFF"],
    "preset_list": [p["name"] for p in PRESETS],
    "initial": ["CLOCK SET", "AUX", "DIMMER", "BRIGHTNESS", "SND CORRECT", "MUTE/ATT",
                "WARN TONE", "DEMO", "REVERSE", "FONT", "EVER SCROLL", "AUTO OPEN"],
}
UI = {"open": False, "menu": "main", "cursor": 0, "stack": []}
EQ_CURVES = ["SUPER BASS", "POWERFUL", "NATURAL", "VOCAL", "FLAT", "CUSTOM 1", "CUSTOM 2"]
SETTINGS = {"eq": 3, "balance": 0, "fader": 0, "att": False, "demo": False, "reverse": False, "font": 1,
            "ever_scroll": True, "auto_open": True, "dimmer": False, "brightness": 3,
            "aux": True, "clock_disp": False, "loudness": False, "bbe": 0, "asl": False,
            "repeat": False, "random": False}


ENT_MODES = ['bgv1', 'bgv2', 'bgv3', 'bgv4', 'bgp1', 'bgp2', 'bgp3', 'bgp4', 'bgp5', 'movie1', 'movie2', 'movie3', 'movie4', 'movie5', 'movie6', 'movie7', 'movie8', 'movie9', 'movie10', 'colour1', 'colour2', 'colour3', 'colour4', 'colour5', 'colour6', 'colour7', 'level1', 'level2', 'sa1', 'sa2', 'eclk', 'off']


def menu_items():
    m = UI["menu"]
    if m == "function":
        return MENUS["function_tuner"] if STATE["source"] == "Tuner" else MENUS["function_cd"]
    return MENUS.get(m, MENUS["main"])


def show_overlay(kind, **kw):
    ov = {"kind": kind, "until": int(time.time() * 1000) + 2500}
    ov.update(kw)
    STATE["overlay"] = ov


def menu_move(step):
    items = menu_items()
    UI["cursor"] = (UI["cursor"] + step) % len(items)


def menu_enter():
    items = menu_items()
    if not items:
        return
    sel = items[UI["cursor"]]
    key = sel.lower().replace(" ", "_").replace("/", "_").replace(".", "_")

    if UI["menu"] == "main":
        UI["stack"].append("main")
        UI["menu"] = "function" if sel == "FUNCTION" else sel.lower()
        UI["cursor"] = 0
    elif sel in ("POSITION", "BALANCE", "FADER"):
        show_overlay("fader", axis=sel, balance=SETTINGS.get("balance", 0),
                     fader=SETTINGS.get("fader", 0))
    elif UI["menu"] == "entertainment":
        labels = MENUS["entertainment"]
        STATE["mode"] = ENT_MODES[labels.index(sel)] if sel in labels else "bgv1"
    elif UI["menu"] == "preset_list":
        preset_tune(UI["cursor"] + 1)
        STATE["source"] = "Tuner"
        STATE["playing"] = True
        UI["open"] = False
    elif sel in ("BSM MEMORY", "LOCAL SEEK", "SEEK MODE", "PRESET LIST"):
        _act({"BSM MEMORY": "bsm", "LOCAL SEEK": "local_seek",
              "SEEK MODE": "seek_mode", "PRESET LIST": "preset_list"}[sel], None)
    else:
        # toggles that the manual documents
        toggles = {"repeat": "repeat", "random": "random", "pause": None,
                   "demo": "demo", "reverse": "reverse", "ever_scroll": "ever_scroll",
                   "auto_open": "auto_open", "dimmer": "dimmer", "aux": "aux",
                   "loudness": "loudness", "asl": "asl", "bbe": "bbe"}
        if key == "eq_curve" or key == "auto_eq":
            SETTINGS["eq"] = (SETTINGS["eq"] + 1) % len(EQ_CURVES)
        elif key in toggles and toggles[key]:
            SETTINGS[toggles[key]] = not SETTINGS[toggles[key]]
        elif key in ("brightness", "clock_set", "font", "13_band_geq", "balance", "time_align",
                     "position", "subwoofer", "lpf", "hpf", "source_level", "snd_correct",
                     "mute_att", "warn_tone"):
            SETTINGS["brightness"] = (SETTINGS.get("brightness", 3) + 1) % 6
        else:
            pass


def menu_state():
    items = menu_items()
    return {"open": UI["open"], "menu": UI["menu"], "cursor": UI["cursor"],
            "items": items, "eq": EQ_CURVES[SETTINGS["eq"]], "settings": SETTINGS}


class H(SimpleHTTPRequestHandler):
    def __init__(self, *a, **kw):
        super().__init__(*a, directory=ROOT, **kw)

    def log_message(self, fmt, *args):
        pass

    def _json(self, obj, code=200):
        body = json.dumps(obj).encode()
        self.send_response(code)
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)

    def do_GET(self):
        if self.path.startswith("/api/frames"):
            q = urllib.parse.parse_qs(urllib.parse.urlsplit(self.path).query)
            mode = (q.get("mode") or ["movie1"])[0]
            sets = {"movie1": "frames", "movie2": "frames_movie3", "movie3": "frames_movie3",
                    "bgv1": "frames_dolphins", "bgv2": "frames_dolphins",
                    "bgv3": "frames_movie3", "bgv4": "frames", "bgp1": "frames_dolphins"}
            d = ("frames_" + mode) if os.path.isdir(os.path.join(ROOT, "assets", "frames_" + mode)) else sets.get(mode)
            if d is None:            # a readout mode: no clip to load
                self._json({"set": "", "count": 0})
                return
            path = os.path.join(ROOT, "assets", d)
            n = len([f for f in os.listdir(path)]) if os.path.isdir(path) else 0
            self._json({"set": d, "count": n})
            return
        if self.path.startswith("/api/setup"):
            nd = CONFIG.get("music_server", {}) or {}
            presets = CONFIG.get("presets", []) or []
            self._json({"platform": "desktop",
                        "music_server": {"url": nd.get("url", ""), "user": nd.get("user", ""),
                                         "has_password": bool(MUSIC.get("pass") or nd.get("password"))},
                        "presets": [{"name": p.get("name", ""), "playlist": p.get("playlist", "")}
                                    for p in presets[:6]]})
            return
        if self.path.startswith("/api/state"):
            st = dict(STATE)
            st["binder"] = binder()
            st["presets"] = CONFIG.get("presets", [])
            st["tuner"] = tuner_state()
            st["gps"] = dict(GPS)
            st["ui"] = menu_state()
            st["cd"] = cd_state()
            st["changer"] = {"open": STATE.get("eject", False),
                             "discs": [{"slot": d["slot"], "artist": d["artist"], "album": d["album"]} for d in library_albums()],
                             "loaded": (STATE.get("disc") or {}).get("slot")}
            st["stream"] = tuner_stream() if STATE.get("source") == "Tuner" else STATE["track"].get("stream", "")
            self._json(st)
            return
        super().do_GET()

    def do_POST(self):
        n = int(self.headers.get("Content-Length") or 0)
        if self.path.startswith("/api/setup"):
            try:
                req = json.loads(self.rfile.read(n) or b"{}")
            except Exception:
                self._json({"ok": False, "error": "bad json"}, 400)
                return
            ms = req.get("music_server") or {}
            url = (ms.get("url") or "").strip().rstrip("/")
            user = (ms.get("user") or "").strip()
            pw = ms.get("password")
            if self.path.startswith("/api/setup/test"):
                ok, msg = test_music(url, user, pw if pw is not None else (MUSIC.get("pass") or ""))
                self._json({"ok": ok, "message": msg})
                return
            ms_out = {"url": url, "user": user}
            ms_out["password"] = pw if pw is not None else (CONFIG.get("music_server", {}).get("password", "") or "")
            CONFIG["music_server"] = ms_out
            presets = req.get("presets")
            if isinstance(presets, list):
                CONFIG["presets"] = [{"name": (p.get("name") or "Preset %d" % (i + 1))[:40],
                                      "playlist": (p.get("playlist") or "").strip()}
                                     for i, p in enumerate(presets[:6])]
            try:
                with open(CONF, "w") as f:
                    json.dump(CONFIG, f, indent=1)
            except OSError as exc:
                self._json({"ok": False, "error": "could not write deck.json: %s" % exc}, 500)
                return
            # pick the new credentials up without a restart
            MUSIC["user"] = user
            MUSIC["pass"] = ms_out["password"]
            if url:
                MUSIC["base"] = url.rstrip("/") + "/rest"
            DISC_CACHE["at"] = 0.0
            DISC_CACHE["items"] = []
            ok, msg = test_music(url, user, MUSIC["pass"]) if url else (True, "no server configured")
            self._json({"ok": True, "test": msg, "test_ok": ok})
            return
        if not self.path.startswith("/api/action"):
            self.send_error(404)
            return
        try:
            req = json.loads(self.rfile.read(n) or b"{}")
        except Exception:
            self._json({"ok": False, "error": "bad json"}, 400)
            return
        act(req.get("action", ""), req.get("value"))
        st = dict(STATE)
        st["binder"] = binder()
        st["presets"] = CONFIG.get("presets", [])
        st["tuner"] = tuner_state()
        st["gps"] = dict(GPS)
        st["ui"] = menu_state()
        st["cd"] = cd_state()
        st["changer"] = {"open": STATE.get("eject", False),
                         "discs": [{"slot": d["slot"], "artist": d["artist"], "album": d["album"]} for d in library_albums()],
                         "loaded": (STATE.get("disc") or {}).get("slot")}
        st["stream"] = tuner_stream() if STATE.get("source") == "Tuner" else STATE["track"].get("stream", "")
        self._json({"ok": True, "state": st})


if __name__ == "__main__":
    load_music_conf()
    STATE["source"] = "Tuner"
    try:
        tune()
    except Exception as exc:
        print("initial tune failed:", exc)
    STATE["playing"] = bool(tuner_stream())
    load_conf()
    port = int(CONFIG.get("port", 8790))
    try:
        if os.path.exists(GPS["device"]):
            gps_reader()
            print("gps reader started on", GPS["device"], flush=True)
    except Exception as e:
        print("gps reader not started:", e, flush=True)
    print(f"deck on http://127.0.0.1:{port}", flush=True)
    ThreadingHTTPServer((os.environ.get("MODSDECK_BIND","127.0.0.1"), port), H).serve_forever()
