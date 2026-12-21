package net.modsdeck.app;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URLDecoder;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * The whole deck: state machine + tiny HTTP server, no Android imports so it can be
 * exercised on a desktop JVM before it ever goes near a phone.
 */
public class DeckCore {

    // ---------------------------------------------------------------- model --
    public static class Track {
        public final String id, title;
        public final int seconds;
        public Track(String id, String title, int seconds) { this.id = id; this.title = title; this.seconds = seconds; }
    }

    public static class Album {
        public final String id, artist, name;
        public final List<Track> tracks;
        public Album(String id, String artist, String name, List<Track> tracks) {
            this.id = id; this.artist = artist; this.name = name; this.tracks = tracks;
        }
    }

    public interface Media {
        List<Album> albums();
        long length(String songId);
        void writeTo(String songId, long from, long to, OutputStream out) throws IOException;
        byte[] art(String albumId);
    }

    public interface Assets {
        byte[] get(String path);
        int count(String dir);
    }

    // ---------------------------------------------------------------- state --
    private final Media media;
    private final Assets assets;
    private final Object lock = new Object();

    private String source = "Tuner";
    private String band = "FM1";
    private final List<Stations.St> stations = new ArrayList<Stations.St>();
    private int index = 0;
    private int volume = 45;
    private boolean muted = false, power = true, playing = false;
    private String mode = "readout";
    private boolean uiOpen = false;
    private String uiMenu = "main";
    private int uiCursor = 0;
    private int eqIndex = 3;
    private boolean changerOpen = false;
    private String overlayKind = null, overlayText = "";
    private long overlayUntil = 0;
    private Album disc = null;
    private int discIndex = 0;
    private Track track = null;
    private long startedAt = 0;

    private static final String[] EQ = {"SUPER BASS", "POWERFUL", "NATURAL", "VOCAL", "FLAT", "CUSTOM 1", "CUSTOM 2"};

    private final Setup.Store store;

    public DeckCore(Media media, Assets assets, Setup.Store store) {
        this.media = media;
        this.assets = assets;
        this.store = store;
        tune("FM1");
        source = "Tuner";
        playing = !stations.isEmpty();
    }

    // ---------------------------------------------------------------- dial --
    private void tune(String b) {
        band = b;
        List<Stations.St> out = new ArrayList<Stations.St>();
        if ("FM1".equals(b)) out.addAll(storedPresets());
        else if ("FM2".equals(b)) out.addAll(Stations.FM2);
        else if ("FM3".equals(b)) out.addAll(Stations.FM3);
        else if ("AM".equals(b)) out.addAll(Stations.AM);
        else if ("GTA".equals(b)) out.addAll(Stations.GTA);
        stations.clear();
        stations.addAll(out);
        index = 0;
    }

    /** FM1: whatever the setup screen saved, else the compiled defaults. */
    private List<Stations.St> storedPresets() {
        List<Stations.St> out = new ArrayList<Stations.St>();
        if (store != null) {
            for (int i = 0; i < 6; i++) {
                String url = store.get("preset_list_" + i, "");
                if (url == null || url.length() == 0) continue;
                String name = store.get("preset_name_" + i, "");
                if (name == null || name.length() == 0) name = "Preset " + (i + 1);
                // the panel prints name / place / note: give it something true to print
                String host = url.replaceFirst("^[a-z]+://", "").split("/")[0];
                String[] hp = host.split("\\.");
                String place = hp.length >= 2 ? hp[hp.length - 2] + "." + hp[hp.length - 1] : host;
                String note = url.contains("radioparadise") ? "eclectic"
                            : url.contains("radiofrance") ? "france"
                            : url.contains("bbc") ? "news / talk"
                            : url.endsWith(".m3u8") ? "HLS" : "stream";
                out.add(new Stations.St(name, url, place, note));
            }
        }
        return out.isEmpty() ? Stations.PRESETS : out;
    }

    private Stations.St station() {
        if (stations.isEmpty()) return null;
        if (index < 0 || index >= stations.size()) index = 0;
        return stations.get(index);
    }

    private void overlay(String kind, String text) {
        overlayKind = kind;
        overlayText = text == null ? "" : text;
        overlayUntil = System.currentTimeMillis() + 2500;
    }

    // ------------------------------------------------------------- actions --
    public void act(String action, String value) {
        synchronized (lock) {
            try {
                actInner(action, value);
            } catch (Exception e) {
                overlay("source", "ERR " + e.getClass().getSimpleName());
            }
        }
    }

    private void actInner(String action, String value) {
        if ("power".equals(action)) {
            power = !power;
            if (!power) playing = false;
            overlay("source", power ? "ON" : "OFF");
        } else if ("source".equals(action)) {
            String[] order = {"Tuner", "Library", "AUX"};
            int i = Arrays.asList(order).indexOf(source);
            source = order[(i + 1) % order.length];
            if (muted) muted = false;
            playing = stream() != null && !stream().isEmpty();
            overlay("source", source.toUpperCase(Locale.US));
        } else if ("band".equals(action)) {
            String[] order = {"FM1", "FM2", "FM3", "AM", "GTA"};
            String nxt = value != null && Arrays.asList(order).contains(value) ? value
                    : order[(Math.max(0, Arrays.asList(order).indexOf(band)) + 1) % order.length];
            tune(nxt);
            source = "Tuner";
            playing = !stations.isEmpty();
            overlay("station", nxt);
        } else if ("preset".equals(action)) {
            int key = parseInt(value, 1);
            if ("GTA".equals(band)) {
                if (key >= 1 && key <= stations.size()) index = key - 1;
            } else {
                tune("FM1");
                if (key >= 1 && key <= stations.size()) index = key - 1;
            }
            source = "Tuner";
            playing = station() != null;
            if (station() != null) overlay("station", station().name);
        } else if ("tune_up".equals(action) || "tune_down".equals(action)
                || "seek".equals(action) || "next".equals(action) || "prev".equals(action)
                || "mc_up".equals(action) || "mc_down".equals(action)
                || "mc_left".equals(action) || "mc_right".equals(action)) {
            boolean up = "tune_up".equals(action) || "mc_right".equals(action) || "next".equals(action)
                    || ("seek".equals(action) && parseInt(value, 1) > 0)
                    || "mc_up".equals(action) || (value == null && ("mc_up".equals(action)));
            if ("CD".equals(source) && disc != null && !disc.tracks.isEmpty()) {
                discIndex = (discIndex + (up ? 1 : -1) + disc.tracks.size()) % disc.tracks.size();
                track = disc.tracks.get(discIndex);
                startedAt = System.currentTimeMillis();
                playing = true;
                overlay("track", String.format(Locale.US, "TRACK %02d", discIndex + 1));
            } else if (!stations.isEmpty()) {
                if (!"Tuner".equals(source)) { source = "Tuner"; }
                index = (index + (up ? 1 : -1) + stations.size()) % stations.size();
                playing = true;
                if (station() != null) overlay("station", station().name);
            }
        } else if ("volume".equals(action)) {
            volume = Math.max(0, Math.min(62, parseInt(value, volume)));
            overlay("volume", String.valueOf(volume));
        } else if ("vol_up".equals(action) || "vol_down".equals(action)) {
            volume = Math.max(0, Math.min(62, volume + ("vol_up".equals(action) ? 2 : -2)));
            muted = false;                    // turning the knob cancels ATT
            overlay("volume", String.valueOf(volume));
        } else if ("att".equals(action)) {
            muted = !muted;
            overlay(muted ? "mute" : "volume", muted ? "ATT" : String.valueOf(volume));
        } else if ("playpause".equals(action)) {
            playing = !playing;
        } else if ("search".equals(action)) {
            if (disc != null && !disc.tracks.isEmpty()) {
                discIndex = (int) (Math.random() * disc.tracks.size());
                track = disc.tracks.get(discIndex);
                playing = true;
                overlay("track", String.format(Locale.US, "SCAN %02d", discIndex + 1));
            }
        } else if ("eject".equals(action)) {
            changerOpen = !changerOpen;      // the tray opens; the music keeps playing
        } else if ("load".equals(action)) {
            int slot = parseInt(value, 1);
            List<Album> al = media.albums();
            if (slot >= 1 && slot <= al.size()) {
                disc = al.get(slot - 1);
                discIndex = 0;
                track = disc.tracks.isEmpty() ? null : disc.tracks.get(0);
                source = "CD";
                startedAt = System.currentTimeMillis();
                playing = track != null;
                changerOpen = false;
            }
        } else if ("mode".equals(action)) {
            if (value != null) mode = value;
        } else if ("disp".equals(action) || "text".equals(action)) {
            overlay("source", "text".equals(action) ? "CLOCK" : "FULL");
        } else if ("eq".equals(action) || "sfeq".equals(action)) {
            eqIndex = (eqIndex + 1) % EQ.length;
            overlay("eq", EQ[eqIndex]);
        } else if ("clock".equals(action)) {
            mode = "eclk".equals(mode) ? "bgv1" : "eclk";
        } else if ("menu".equals(action)) {
            uiOpen = !uiOpen;
            if (uiOpen) { uiMenu = "main"; uiCursor = 0; }
        } else if ("function_menu".equals(action)) {
            uiOpen = true; uiMenu = "function"; uiCursor = 0;
        } else if ("audio_menu".equals(action)) {
            uiOpen = true; uiMenu = "audio"; uiCursor = 0;
        } else if ("ent".equals(action)) {
            uiOpen = true; uiMenu = "entertainment"; uiCursor = 0;
        } else if ("preset_list".equals(action)) {
            uiOpen = true; uiMenu = "preset_list"; uiCursor = 0;
        } else if ("menu_move".equals(action)) {
            List<String> items = menuItems();
            if (uiOpen && !items.isEmpty()) uiCursor = (uiCursor + parseInt(value, 1) + items.size()) % items.size();
        } else if ("menu_enter".equals(action)) {
            menuEnter();
        } else if ("esc".equals(action)) {
            if (uiOpen) {
                uiOpen = false;
            } else {
                overlay("source", "RADIO");
            }
        } else if ("reset".equals(action)) {
            tune("FM1"); source = "Tuner"; playing = true; volume = 45; muted = false;
        }
    }

    private List<String> menuItems() {
        if ("main".equals(uiMenu)) return Arrays.asList("FUNCTION", "AUDIO", "ENTERTAINMENT");
        if ("function".equals(uiMenu)) return Arrays.asList("BSM MEMORY", "LOCAL SEEK", "SEEK MODE", "PRESET LIST");
        if ("audio".equals(uiMenu)) return Arrays.asList("POSITION", "BALANCE", "TIME ALIGN", "SUBWOOFER",
                "LPF", "HPF", "AUTO EQ", "EQ CURVE", "13-BAND GEQ", "BBE", "LOUDNESS", "ASL", "SOURCE LEVEL");
        // the whole stock entertainment library, same order as the desktop build
        if ("entertainment".equals(uiMenu)) return Arrays.asList(
                "BGV1", "BGV2", "BGV3", "BGV4", "BGP1", "BGP2",
                "BGP3", "BGP4", "BGP5", "MOVIE1", "MOVIE2", "MOVIE3",
                "MOVIE4", "MOVIE5", "MOVIE6", "MOVIE7", "MOVIE8", "MOVIE9",
                "MOVIE10", "COLOUR1", "COLOUR2", "COLOUR3", "COLOUR4", "COLOUR5",
                "COLOUR6", "COLOUR7", "LEVEL1", "LEVEL2", "S/A1", "S/A2",
                "E.CLK", "OFF");
        if ("preset_list".equals(uiMenu)) {
            List<String> out = new ArrayList<String>();
            for (Stations.St s : stations) out.add(s.name);
            return out;
        }
        return Arrays.asList("FUNCTION", "AUDIO", "ENTERTAINMENT");
    }

    private void menuEnter() {
        List<String> items = menuItems();
        if (!uiOpen || items.isEmpty()) return;
        String sel = items.get(Math.min(uiCursor, items.size() - 1));
        if ("main".equals(uiMenu)) {
            uiMenu = "FUNCTION".equals(sel) ? "function" : sel.toLowerCase(Locale.US);
            uiCursor = 0;
        } else if ("entertainment".equals(uiMenu)) {
            mode = sel.toLowerCase(Locale.US).replace("/", "").replace(".", "");
            uiOpen = false;
        } else if ("preset_list".equals(uiMenu)) {
            index = uiCursor;
            source = "Tuner";
            playing = true;
            uiOpen = false;
        } else if ("function".equals(uiMenu)) {
            if ("BSM MEMORY".equals(sel)) overlay("source", "BSM MEMORY");
            else if ("LOCAL SEEK".equals(sel)) overlay("source", "LOCAL SEEK");
            else if ("SEEK MODE".equals(sel)) overlay("source", "SEEK ALL");
            else if ("PRESET LIST".equals(sel)) { uiMenu = "preset_list"; uiCursor = 0; }
        } else if ("audio".equals(uiMenu)) {
            if ("EQ CURVE".equals(sel) || "AUTO EQ".equals(sel)) eqIndex = (eqIndex + 1) % EQ.length;
            overlay("eq", EQ[eqIndex]);
        }
    }

    private static int parseInt(String v, int dflt) {
        try { return Integer.parseInt(v.trim()); } catch (Exception e) { return dflt; }
    }

    // ----------------------------------------------------------------- json --
    public String stream() {
        if ("Tuner".equals(source)) {
            Stations.St s = station();
            return s == null ? "" : s.url;
        }
        if ("CD".equals(source) && track != null) return "/media/" + enc(track.id);
        return "";
    }

    private static String enc(String s) {
        try {
            return java.net.URLEncoder.encode(s, "UTF-8").replace("+", "%20");
        } catch (Exception e) {
            return s;
        }
    }

    private static String esc(String s) {
        if (s == null) return "";
        StringBuilder b = new StringBuilder();
        for (char c : s.toCharArray()) {
            switch (c) {
                case '"': b.append("\\\""); break;
                case '\\': b.append("\\\\"); break;
                case '\n': b.append("\\n"); break;
                case '\r': b.append("\\r"); break;
                case '\t': b.append("\\t"); break;
                default:
                    if (c < 0x20) b.append(String.format(Locale.US, "\\u%04x", (int) c));
                    else b.append(c);
            }
        }
        return b.toString();
    }

    public String stateJson() {
        synchronized (lock) {
            StringBuilder j = new StringBuilder();
            j.append("{");
            j.append("\"power\":").append(power).append(",");
            j.append("\"source\":\"").append(esc(source)).append("\",");
            j.append("\"mode\":\"").append(esc(mode)).append("\",");
            j.append("\"volume\":").append(volume).append(",");
            j.append("\"muted\":").append(muted).append(",");
            j.append("\"playing\":").append(playing).append(",");
            j.append("\"stream\":\"").append(esc(stream())).append("\",");
            j.append("\"flap\":\"").append(changerOpen ? "open" : "closed").append("\",");

            Stations.St st = station();
            j.append("\"tuner\":{\"band\":\"").append(esc(band)).append("\",\"index\":").append(index)
             .append(",\"place\":\"").append(esc(st == null ? "" : st.place)).append("\",\"stations\":[");
            for (int i = 0; i < stations.size(); i++) {
                Stations.St s = stations.get(i);
                if (i > 0) j.append(",");
                j.append("{\"name\":\"").append(esc(s.name)).append("\",\"url\":\"").append(esc(s.url))
                 .append("\",\"codec\":\"STREAM\",\"bitrate\":0,\"state\":\"").append(esc(s.note))
                 .append("\",\"place\":\"").append(esc(s.place)).append("\",\"km\":null,\"uuid\":\"\"}");
            }
            j.append("],\"station\":");
            if (st == null) j.append("null");
            else j.append("{\"name\":\"").append(esc(st.name)).append("\",\"url\":\"").append(esc(st.url))
                    .append("\",\"codec\":\"STREAM\",\"bitrate\":0,\"state\":\"").append(esc(st.note))
                    .append("\",\"place\":\"").append(esc(st.place)).append("\",\"km\":null,\"uuid\":\"\"}");
            j.append("},");

            j.append("\"gps\":{\"fix\":false,\"sats\":0,\"lat\":null,\"lon\":null},");

            j.append("\"ui\":{\"open\":").append(uiOpen).append(",\"menu\":\"").append(esc(uiMenu))
             .append("\",\"cursor\":").append(uiCursor).append(",\"eq\":\"").append(esc(EQ[eqIndex]))
             .append("\",\"items\":[");
            List<String> items = menuItems();
            for (int i = 0; i < items.size(); i++) {
                if (i > 0) j.append(",");
                j.append("\"").append(esc(items.get(i))).append("\"");
            }
            j.append("],\"settings\":{\"balance\":0,\"fader\":0,\"loudness\":false,\"bbe\":0,\"asl\":false}},");

            if (overlayKind != null && overlayUntil > System.currentTimeMillis()) {
                j.append("\"overlay\":{\"kind\":\"").append(esc(overlayKind))
                 .append("\",\"until\":").append(overlayUntil)
                 .append(",\"text\":\"").append(esc(overlayText))
                 .append("\",\"value\":").append(volume).append(",\"name\":\"").append(esc(overlayText)).append("\"},");
            }

            j.append("\"cd\":{\"loaded\":").append(disc != null)
             .append(",\"slot\":").append(disc == null ? 0 : changerSlot())
             .append(",\"album\":\"").append(esc(disc == null ? "" : disc.name))
             .append("\",\"artist\":\"").append(esc(disc == null ? "" : disc.artist))
             .append("\",\"track\":").append(disc == null ? 0 : discIndex + 1)
             .append(",\"total\":").append(disc == null ? 0 : disc.tracks.size())
             .append(",\"title\":\"").append(esc(track == null ? "" : track.title))
             .append("\",\"duration\":").append(track == null ? 0 : track.seconds)
             .append(",\"tracks\":[");
            if (disc != null) {
                for (int i = 0; i < disc.tracks.size() && i < 200; i++) {
                    Track t = disc.tracks.get(i);
                    if (i > 0) j.append(",");
                    j.append("{\"n\":").append(i + 1).append(",\"title\":\"").append(esc(t.title))
                     .append("\",\"duration\":").append(t.seconds).append("}");
                }
            }
            j.append("]},");

            j.append("\"changer\":{\"open\":").append(changerOpen).append(",\"loaded\":")
             .append(disc == null ? 0 : changerSlot()).append(",\"discs\":[");
            List<Album> al = media.albums();
            for (int i = 0; i < al.size() && i < 12; i++) {
                Album a = al.get(i);
                if (i > 0) j.append(",");
                j.append("{\"slot\":").append(i + 1).append(",\"artist\":\"").append(esc(a.artist))
                 .append("\",\"album\":\"").append(esc(a.name))
                 .append("\",\"cover\":\"/art/").append(esc(enc(a.id))).append("\"}");
            }
            j.append("]},");

            if (track != null) {
                j.append("\"track\":{\"title\":\"").append(esc(track.title))
                 .append("\",\"artist\":\"").append(esc(disc == null ? "" : disc.artist))
                 .append("\",\"album\":\"").append(esc(disc == null ? "" : disc.name))
                 .append("\",\"cover\":\"/art/").append(esc(disc == null ? "" : enc(disc.id)))
                 .append("\",\"stream\":\"").append(esc(stream()))
                 .append("\",\"number\":").append(discIndex + 1)
                 .append(",\"total\":").append(disc == null ? 0 : disc.tracks.size())
                 .append(",\"duration\":").append(track.seconds).append("},");
            } else {
                j.append("\"track\":{},");
            }
            j.append("\"presets\":[],\"binder\":[]}");
            return j.toString();
        }
    }

    private int changerSlot() {
        if (disc == null) return 0;
        List<Album> al = media.albums();
        for (int i = 0; i < al.size(); i++) if (al.get(i).id.equals(disc.id)) return i + 1;
        return 1;
    }

    // ----------------------------------------------------------- http glue --
    public void serve(int port) throws IOException {
        // a previous instance can hold the loopback port for a moment after a restart
        ServerSocket bound = null;
        for (int Attempt = 0; Attempt < 20 && bound == null; Attempt++) {
            try {
                bound = new ServerSocket(port, 50, java.net.InetAddress.getByName("127.0.0.1"));
            } catch (IOException e) {
                try { Thread.sleep(150); } catch (InterruptedException ignored) { }
                if (Attempt == 19) throw e;
            }
        }
        final ServerSocket ss = bound;
        while (true) {
            final Socket s = ss.accept();
            Thread t = new Thread(new Runnable() {
                public void run() { handle(s); }
            });
            t.setDaemon(true);
            t.start();
        }
    }

    private void handle(Socket s) {
        try {
            InputStream in = s.getInputStream();
            OutputStream out = s.getOutputStream();
            StringBuilder head = new StringBuilder();
            int c;
            long last4 = 0;
            while ((c = in.read()) != -1) {
                head.append((char) c);
                last4 = ((last4 << 8) | (c & 0xFF)) & 0xFFFFFFFFL;
                if (last4 == 0x0D0A0D0AL) break;      // CRLFCRLF ends the request head
                if (head.length() > 8192) break;
            }
            String[] lines = head.toString().split("\r\n");
            if (lines.length == 0) { s.close(); return; }
            String[] req = lines[0].split(" ");
            String method = req[0], path = req.length > 1 ? req[1] : "/";
            int q = path.indexOf('?');
            String query = q >= 0 ? path.substring(q + 1) : "";
            String route = q >= 0 ? path.substring(0, q) : path;

            if ("POST".equals(method) && "/api/action".equals(route)) {
                String body = readBody(in, lines);
                String action = "", value = null;
                if (body.trim().startsWith("{")) {
                    // the page posts JSON: {"action":"...","value":...}
                    java.util.regex.Matcher am = java.util.regex.Pattern
                            .compile("\"action\"\\s*:\\s*\"([^\"]*)\"").matcher(body);
                    if (am.find()) action = am.group(1);
                    java.util.regex.Matcher vm = java.util.regex.Pattern
                            .compile("\"value\"\\s*:\\s*(\"([^\"]*)\"|([-0-9.]+)|null)").matcher(body);
                    if (vm.find()) {
                        value = vm.group(2) != null ? vm.group(2) : vm.group(3);
                    }
                } else {
                    for (String kv : body.split("&")) {
                        String[] p = kv.split("=", 2);
                        if (p.length < 2) continue;
                        String k = URLDecoder.decode(p[0], "UTF-8");
                        String v = URLDecoder.decode(p[1], "UTF-8");
                        if ("action".equals(k)) action = v;
                        if ("value".equals(k)) value = v;
                    }
                }
                act(action, value);
                sendJson(out, "{\"ok\":true,\"state\":" + stateJson() + "}");
                return;
            }
            if ("/api/state".equals(route)) { sendJson(out, stateJson()); return; }
            if (route.startsWith("/api/setup")) {
                if ("POST".equals(method)) {
                    String body = readBody(in, lines);
                    String reply = route.equals("/api/setup/test")
                            ? Setup.test(store, body)
                            : Setup.save(store, body);
                    if (route.equals("/api/setup")) tune(band);   // pick new presets up at once
                    sendJson(out, reply);
                } else {
                    sendJson(out, Setup.current(store));
                }
                return;
            }
            if ("/api/frames".equals(route)) {
                // the page names the folder it fetches from, so reply with the set that
                // actually exists rather than a fixed "frames"
                String wanted = null;
                for (String kv : query.split("&")) {
                    String[] p = kv.split("=", 2);
                    if (p.length == 2 && "mode".equals(p[0])) {
                        String m = URLDecoder.decode(p[1], "UTF-8");
                        if (assets.count("frames_" + m) > 0) wanted = "frames_" + m;
                    }
                }
                // a readout mode has no clip: do not fall back to somebody else's set
                if (wanted == null) { sendJson(out, "{\"set\":\"\",\"count\":0}"); return; }
                String setName = wanted;
                for (String kv : query.split("&")) {
                    String[] p = kv.split("=", 2);
                    if (p.length == 2 && "mode".equals(p[0])) {
                        String m = URLDecoder.decode(p[1], "UTF-8");
                        if ("movie2".equals(m) || "bgv3".equals(m)) setName = "frames_movie3";
                    }
                }
                int n = assets.count(setName);
                if (n == 0) {                          // readout modes carry no clip
                    sendJson(out, "{\"set\":\"\",\"count\":0}");
                    return;
                }
                sendJson(out, "{\"set\":\"" + setName + "\",\"count\":" + n + "}");
                return;
            }
            if (route.startsWith("/media/")) {
                String id = URLDecoder.decode(route.substring(7), "UTF-8");
                sendMedia(in, out, id, lines);
                return;
            }
            if (route.startsWith("/art/")) {
                String id = URLDecoder.decode(route.substring(5), "UTF-8");
                byte[] b = media.art(id);
                if (b == null) { sendText(out, 404, "no art"); return; }
                sendBytes(out, 200, "image/jpeg", b);
                return;
            }
            // the page asks for /assets/x; the asset root already IS assets/
            String asset = "/".equals(route) ? "index.html"
                    : (route.startsWith("/assets/") ? route.substring(8) : route.substring(1));
            byte[] b = assets.get(asset);
            if (b == null) { sendText(out, 404, "not found"); return; }
            sendBytes(out, 200, mime(asset), b);
        } catch (Exception e) {
            try { s.close(); } catch (IOException ignored) { }
        }
    }

    private static String readBody(InputStream in, String[] headers) throws IOException {
        int len = 0;
        for (String h : headers) {
            if (h.toLowerCase(Locale.US).startsWith("content-length:")) {
                len = Integer.parseInt(h.substring(15).trim());
            }
        }
        byte[] buf = new byte[Math.max(0, len)];
        int off = 0;
        while (off < len) {
            int n = in.read(buf, off, len - off);
            if (n < 0) break;
            off += n;
        }
        return new String(buf, 0, off, "UTF-8");
    }

    private void sendMedia(InputStream in, OutputStream out, String id, String[] headers) throws IOException {
        long total = media.length(id);
        if (total <= 0) { sendText(out, 404, "no media"); return; }
        long from = 0, to = total - 1;
        boolean ranged = false;
        for (String h : headers) {
            if (h.toLowerCase(Locale.US).startsWith("range:")) {
                String r = h.substring(6).trim();
                int dash = r.indexOf('-');
                if (r.startsWith("bytes=") && dash > 0) {
                    try {
                        from = Long.parseLong(r.substring(6, dash).trim());
                        String e = r.substring(dash + 1).trim();
                        if (!e.isEmpty()) to = Math.min(total - 1, Long.parseLong(e));
                        ranged = true;
                    } catch (NumberFormatException ignored) { }
                }
            }
        }
        long len = to - from + 1;
        StringBuilder h = new StringBuilder();
        h.append("HTTP/1.1 ").append(ranged ? "206 Partial Content" : "200 OK").append("\r\n");
        h.append("Content-Type: audio/mpeg\r\n");
        h.append("Accept-Ranges: bytes\r\n");
        h.append("Content-Length: ").append(len).append("\r\n");
        if (ranged) h.append("Content-Range: bytes ").append(from).append("-").append(to).append("/").append(total).append("\r\n");
        h.append("Connection: close\r\n\r\n");
        out.write(h.toString().getBytes("UTF-8"));
        media.writeTo(id, from, to, out);
        out.flush();
    }

    private static String mime(String p) {
        String l = p.toLowerCase(Locale.US);
        if (l.endsWith(".html")) return "text/html; charset=utf-8";
        if (l.endsWith(".js")) return "application/javascript; charset=utf-8";
        if (l.endsWith(".css")) return "text/css; charset=utf-8";
        if (l.endsWith(".png")) return "image/png";
        if (l.endsWith(".jpg") || l.endsWith(".jpeg")) return "image/jpeg";
        if (l.endsWith(".json")) return "application/json";
        return "application/octet-stream";
    }

    private static void sendJson(OutputStream out, String body) throws IOException {
        sendBytes(out, 200, "application/json; charset=utf-8", body.getBytes("UTF-8"));
    }

    private static void sendText(OutputStream out, int code, String body) throws IOException {
        byte[] b = body.getBytes("UTF-8");
        String h = "HTTP/1.1 " + code + " X\r\nContent-Type: text/plain\r\nContent-Length: " + b.length
                + "\r\nConnection: close\r\n\r\n";
        out.write(h.getBytes("UTF-8"));
        out.write(b);
        out.flush();
    }

    private static void sendBytes(OutputStream out, int code, String type, byte[] body) throws IOException {
        String h = "HTTP/1.1 " + code + " OK\r\nContent-Type: " + type + "\r\nContent-Length: " + body.length
                + "\r\nCache-Control: no-store\r\nConnection: close\r\n\r\n";
        out.write(h.getBytes("UTF-8"));
        out.write(body);
        out.flush();
    }
}
