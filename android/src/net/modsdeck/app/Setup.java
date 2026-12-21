package net.modsdeck.app;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;

/**
 * Setup screen backing: read and write the music-server settings and the six presets.
 *
 * Deliberately tiny - no JSON library, no dependencies - because this build has no Gradle
 * and nothing but the platform to lean on. The web page speaks JSON; this only needs to
 * pull a handful of strings out of it and to write one small object back.
 */
public final class Setup {

    /** Where the settings live: SharedPreferences on Android, a map in tests. */
    public interface Store {
        String get(String key, String fallback);
        void put(String key, String value);
    }

    public static final String K_URL = "music_url";
    public static final String K_USER = "music_user";
    public static final String K_PASS = "music_pass";

    private Setup() { }

    // ------------------------------------------------------------------ json in

    /** Value of a top-level string field, unescaped, or null when absent. */
    static String str(String json, String key) {
        if (json == null) return null;
        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("\"" + java.util.regex.Pattern.quote(key) + "\"\\s*:\\s*\"((?:[^\"\\\\]|\\\\.)*)\"")
                .matcher(json);
        if (!m.find()) return null;
        return unescape(m.group(1));
    }

    /** The six presets, as "name||playlist" pairs, in order. Missing rows are skipped. */
    static java.util.List<String[]> presets(String json) {
        java.util.List<String[]> out = new java.util.ArrayList<String[]>();
        if (json == null) return out;
        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("\\{[^{}]*\"playlist\"[^{}]*\\}").matcher(json);
        while (m.find()) {
            String row = m.group();
            String name = str(row, "name");
            String list = str(row, "playlist");
            out.add(new String[]{ name == null ? "" : name, list == null ? "" : list });
        }
        return out;
    }

    // ----------------------------------------------------------------- json out

    static String esc(String s) {
        if (s == null) return "";
        StringBuilder b = new StringBuilder(s.length() + 8);
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '"':  b.append("\\\""); break;
                case '\\': b.append("\\\\"); break;
                case '\n': b.append("\\n");  break;
                case '\r': b.append("\\r");  break;
                case '\t': b.append("\\t");  break;
                default:
                    if (c < 0x20) b.append(String.format("\\u%04x", (int) c));
                    else b.append(c);
            }
        }
        return b.toString();
    }

    static String unescape(String s) {
        StringBuilder b = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c != '\\' || i + 1 >= s.length()) { b.append(c); continue; }
            char n = s.charAt(++i);
            switch (n) {
                case 'n': b.append('\n'); break;
                case 'r': b.append('\r'); break;
                case 't': b.append('\t'); break;
                case 'b': b.append('\b'); break;
                case 'f': b.append('\f'); break;
                case 'u':
                    if (i + 4 < s.length()) {
                        try {
                            b.append((char) Integer.parseInt(s.substring(i + 1, i + 5), 16));
                            i += 4;
                        } catch (NumberFormatException e) { b.append('u'); }
                    }
                    break;
                default: b.append(n);
            }
        }
        return b.toString();
    }

    // -------------------------------------------------------------------- state

    /** What GET /api/setup returns. Never includes the password itself. */
    public static String current(Store store) {
        String url = store.get(K_URL, "");
        String user = store.get(K_USER, "");
        boolean has = store.get(K_PASS, "").length() > 0;
        StringBuilder b = new StringBuilder(256);
        b.append("{\"platform\":\"android\",\"music_server\":{")
         .append("\"url\":\"").append(esc(url)).append("\",")
         .append("\"user\":\"").append(esc(user)).append("\",")
         .append("\"has_password\":").append(has).append("},\"presets\":[");
        for (int i = 0; i < 6; i++) {
            if (i > 0) b.append(',');
            String n = store.get("preset_name_" + i, "");
            String p = store.get("preset_list_" + i, "");
            b.append("{\"name\":\"").append(esc(n)).append("\",\"playlist\":\"").append(esc(p)).append("\"}");
        }
        return b.append("]}").toString();
    }

    /** POST /api/setup. Blank password keeps the stored one. */
    public static String save(Store store, String body) {
        String url = str(body, "url");
        String user = str(body, "user");
        String pass = str(body, "password");
        if (url != null) store.put(K_URL, url.trim());
        if (user != null) store.put(K_USER, user.trim());
        if (pass != null && pass.length() > 0) store.put(K_PASS, pass);

        java.util.List<String[]> rows = presets(body);
        for (int i = 0; i < rows.size() && i < 6; i++) {
            store.put("preset_name_" + i, rows.get(i)[0]);
            store.put("preset_list_" + i, rows.get(i)[1]);
        }

        String effectiveUrl = store.get(K_URL, "");
        if (effectiveUrl.length() == 0) {
            return "{\"ok\":true,\"test\":\"no server configured\",\"test_ok\":true}";
        }
        boolean ok = ping(effectiveUrl, store.get(K_USER, ""), store.get(K_PASS, ""));
        return "{\"ok\":true,\"test\":\"" + (ok ? "connected" : "server did not answer") + "\","
             + "\"test_ok\":" + ok + "}";
    }

    /** POST /api/setup/test: check the typed values without saving them. */
    public static String test(Store store, String body) {
        String url = str(body, "url");
        String user = str(body, "user");
        String pass = str(body, "password");
        if (url == null) url = store.get(K_URL, "");
        if (user == null) user = store.get(K_USER, "");
        if (pass == null || pass.length() == 0) pass = store.get(K_PASS, "");
        if (url.length() == 0) return "{\"ok\":false,\"message\":\"no server URL\"}";
        boolean ok = ping(url, user, pass);
        return "{\"ok\":" + ok + ",\"message\":\"" + (ok ? "connected" : "cannot reach that server") + "\"}";
    }

    // --------------------------------------------------------------------- ping

    /** Ask a Subsonic-compatible server whether these credentials work. */
    static boolean ping(String base, String user, String pass) {
        HttpURLConnection c = null;
        try {
            String q = "u=" + URLEncoder.encode(user, "UTF-8")
                     + "&p=" + URLEncoder.encode(pass, "UTF-8")
                     + "&v=1.16.1&c=mods-deck&f=json";
            URL u = new URL(base.replaceAll("/+$", "") + "/rest/ping.view?" + q);
            c = (HttpURLConnection) u.openConnection();
            c.setConnectTimeout(6000);
            c.setReadTimeout(6000);
            c.setRequestMethod("GET");
            int code = c.getResponseCode();
            if (code != 200) return false;
            InputStream in = c.getInputStream();
            ByteArrayOutputStream buf = new ByteArrayOutputStream();
            byte[] chunk = new byte[2048];
            int n;
            while ((n = in.read(chunk)) > 0) buf.write(chunk, 0, n);
            in.close();
            return buf.toString("UTF-8").contains("\"status\":\"ok\"");
        } catch (Exception e) {
            return false;
        } finally {
            if (c != null) c.disconnect();
        }
    }
}
