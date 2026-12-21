package net.modsdeck.app;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** The dial, identical to the desktop deck's station tables. */
public final class Stations {
    public static final class St {
        public final String name, url, place, note;
        St(String n, String u, String p, String t) { name = n; url = u; place = p; note = t; }
    }

    private static St s(String n, String u, String p, String t) { return new St(n, u, p, t); }

    public static final List<St> PRESETS = new ArrayList<St>();
    public static final List<St> FM2 = new ArrayList<St>();
    public static final List<St> FM3 = new ArrayList<St>();
    public static final List<St> AM = new ArrayList<St>();
    public static final List<St> GTA = new ArrayList<St>();

    static {
        // Vanilla dial: public stations that stream worldwide, so a customer's
        // deck has live presets on first launch. Edit this file to ship your own.
        PRESETS.addAll(Arrays.asList(
            s("Radio Paradise", "https://stream.radioparadise.com/mp3-128", "eclectic rock", "Paradise, CA"),
            s("RP Mellow Mix", "https://stream.radioparadise.com/mellow-128", "mellow", "Paradise, CA"),
            s("RP Rock Mix", "https://stream.radioparadise.com/rock-128", "rock", "Paradise, CA"),
            s("FIP", "https://icecast.radiofrance.fr/fip-midfi.mp3", "eclectic", "Paris, FR"),
            s("FIP Jazz", "https://icecast.radiofrance.fr/fipjazz-midfi.mp3", "jazz", "Paris, FR"),
            s("FIP Groove", "https://icecast.radiofrance.fr/fipgroove-midfi.mp3", "groove", "Paris, FR")
        ));
        FM2.addAll(Arrays.asList(
            s("RP Rock Mix", "https://stream.radioparadise.com/rock-128", "Paradise, CA", "rock"),
            s("FIP Rock", "https://icecast.radiofrance.fr/fiprock-midfi.mp3", "Paris, FR", "rock"),
            s("Lynx Classic Rock", "https://rock-lynxradio.radioca.st/stream", "Net", "deep classic rock"),
            s("Choice Classic Rock", "https://streamer.radio.co/s66f2626b4/listen", "Net", "classic rock")
        ));
        FM3.addAll(Arrays.asList(
            s("BBC World Service", "https://stream.live.vc.bbcmedia.co.uk/bbc_world_service", "London, UK", "news / talk"),
            s("NPR News", "https://npr-ice.streamguys1.com/live.mp3", "Washington, DC", "news / talk"),
            s("France Info", "https://icecast.radiofrance.fr/franceinfo-midfi.mp3", "Paris, FR", "news"),
            s("France Inter", "https://icecast.radiofrance.fr/franceinter-midfi.mp3", "Paris, FR", "news / talk")
        ));
        AM.addAll(Arrays.asList(
            s("BBC World Service", "https://stream.live.vc.bbcmedia.co.uk/bbc_world_service", "London, UK", "news / talk"),
            s("NPR News", "https://npr-ice.streamguys1.com/live.mp3", "Washington, DC", "news / talk"),
            s("FIP Groove", "https://icecast.radiofrance.fr/fipgroove-midfi.mp3", "Paris, FR", "groove"),
            s("FIP Jazz", "https://icecast.radiofrance.fr/fipjazz-midfi.mp3", "Paris, FR", "jazz")
        ));
        GTA.addAll(Arrays.asList(
            s("Liberty Rock Radio 97.8", "https://audio.gtaradio.net/4/liberty_rock", "GTA IV", "GTA IV"),
            s("Vice City FM", "https://audio.gtaradio.net/4/vcfm", "GTA IV", "GTA IV"),
            s("The Journey", "https://audio.gtaradio.net/4/classical_ambient", "GTA IV", "GTA IV"),
            s("Liberty City Hardcore", "https://audio.gtaradio.net/4/hardcore", "GTA IV", "GTA IV"),
            s("Radio Broker", "https://audio.gtaradio.net/4/dance_rock", "GTA IV", "GTA IV"),
            s("Fusion FM", "https://audio.gtaradio.net/4/fusion_fm", "GTA IV", "GTA IV"),
            s("The Beat 102.7", "https://audio.gtaradio.net/4/beat_95", "GTA IV", "GTA IV"),
            s("The Classics 104.1", "https://audio.gtaradio.net/4/ny_classics", "GTA IV", "GTA IV"),
            s("K109 The Studio", "https://audio.gtaradio.net/4/k109_the_studio", "GTA IV", "GTA IV"),
            s("Jazz Nation Radio 108.5", "https://audio.gtaradio.net/4/jazz_nation", "GTA IV", "GTA IV"),
            s("The Vibe 98.8", "https://audio.gtaradio.net/4/the_vibe", "GTA IV", "GTA IV"),
            s("Electro Choc", "https://audio.gtaradio.net/4/dance_mix", "GTA IV", "GTA IV"),
            s("Ram Jam FM", "https://audio.gtaradio.net/4/ramjamfm", "GTA IV", "GTA IV"),
            s("Massive B Soundsystem 96.9", "https://audio.gtaradio.net/4/bobby_konders", "GTA IV", "GTA IV"),
            s("Tuff Gong Radio", "https://audio.gtaradio.net/4/babylon", "GTA IV", "GTA IV"),
            s("San Juan Sounds", "https://audio.gtaradio.net/4/san_juan_sounds", "GTA IV", "GTA IV"),
            s("International Funk 99", "https://audio.gtaradio.net/4/afro_beat", "GTA IV", "GTA IV"),
            s("Self Actualization FM", "https://audio.gtaradio.net/4/meditation", "GTA IV", "GTA IV"),
            s("Head Radio", "https://audio.gtaradio.net/3/head", "GTA III", "GTA III"),
            s("Rise FM", "https://audio.gtaradio.net/3/rise", "GTA III", "GTA III"),
            s("Lips 106", "https://audio.gtaradio.net/3/lips", "GTA III", "GTA III"),
            s("Game Radio", "https://audio.gtaradio.net/3/game", "GTA III", "GTA III"),
            s("MSX FM", "https://audio.gtaradio.net/3/msx", "GTA III", "GTA III"),
            s("K-JAH", "https://audio.gtaradio.net/3/kjah", "GTA III", "GTA III"),
            s("Flashback 95.6", "https://audio.gtaradio.net/3/flash", "GTA III", "GTA III"),
            s("Double Cleff FM", "https://audio.gtaradio.net/3/class", "GTA III", "GTA III"),
            s("Chatterbox FM", "https://audio.gtaradio.net/3/chat", "GTA III", "GTA III")
        ));
    }
}
