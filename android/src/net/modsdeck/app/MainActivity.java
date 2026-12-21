package net.modsdeck.app;

import android.Manifest;
import android.app.Activity;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.view.WindowManager;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.webkit.JavascriptInterface;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.os.Looper;
import android.media.AudioManager;

/** Full-screen deck: a local server plus a WebView pointed at it. */
public class MainActivity extends Activity {

    private static final int PORT = 8795;
    private WebView web;

    /** "lat,lon,mph" — what the page reads for speed and for the weather lookup. */
    static volatile String TEL = "";

    private void startLocation() {
        try {
            LocationManager lm = (LocationManager) getSystemService(LOCATION_SERVICE);
            LocationListener lis = new LocationListener() {
                public void onLocationChanged(Location l) { push(l); }
                public void onStatusChanged(String p, int s, android.os.Bundle b) {}
                public void onProviderEnabled(String p) {}
                public void onProviderDisabled(String p) {}
            };
            for (String prov : new String[]{LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER}) {
                try { lm.requestLocationUpdates(prov, 1000L, 0f, lis, Looper.getMainLooper()); } catch (Exception ignored) {}
            }
            Location last = lm.getLastKnownLocation(LocationManager.GPS_PROVIDER);
            if (last != null) push(last);
        } catch (Exception e) { android.util.Log.e("deck", "location", e); }
    }

    private static void push(Location l) {
        double mph = l.hasSpeed() ? l.getSpeed() * 2.2369363 : 0.0;
        TEL = l.getLatitude() + "," + l.getLongitude() + "," + Math.round(mph);
    }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        hideBars();

        // devtools only ship in debug builds, never in a release
        WebView.setWebContentsDebuggingEnabled(
                (getApplicationInfo().flags & android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0);
        web = new WebView(this);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setDomStorageEnabled(true);
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(false);
        s.setAllowFileAccessFromFileURLs(false);      // not loadable anyway, belt and braces
        s.setAllowUniversalAccessFromFileURLs(false);
        s.setCacheMode(WebSettings.LOAD_NO_CACHE);
        web.setWebViewClient(new WebViewClient() {
            private int tries = 0;
            @Override
            public boolean shouldOverrideUrlLoading(WebView v, android.webkit.WebResourceRequest req) {
                // the deck is a local app: only its own loopback page may load in here
                String h = req.getUrl() == null ? "" : req.getUrl().getHost();
                return !(("127.0.0.1".equals(h) || "localhost".equals(h)));
            }
            @Override
            public void onReceivedError(WebView v, android.webkit.WebResourceRequest req,
                                        android.webkit.WebResourceError err) {
                // only the page itself: a missing icon or image must not bounce us back
                if (req == null || !req.isForMainFrame()) return;
                // the loopback server may still be binding on a cold start: retry briefly
                if (tries++ < 6) {
                    v.postDelayed(new Runnable() {
                        public void run() { v.loadUrl("http://127.0.0.1:" + PORT + "/"); }
                    }, 400);
                }
            }
        });
        web.setBackgroundColor(0xFF05070A);
        web.addJavascriptInterface(new Object() {
            @JavascriptInterface public String tel() { return TEL; }
        }, "AndroidTel");

        final AudioManager am = (AudioManager) getSystemService(AUDIO_SERVICE);
        web.addJavascriptInterface(new Object() {
            /** the deck's 0..62 scale drives the phone's media stream directly */
            @JavascriptInterface public void setLevel(int level, int max) {
                try {
                    int smax = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC);
                    int v = Math.round((float) Math.max(0, Math.min(max, level)) / max * smax);
                    am.setStreamVolume(AudioManager.STREAM_MUSIC, v, 0);
                } catch (Exception ignored) {}
            }
            @JavascriptInterface public int getLevel(int max) {
                try {
                    int smax = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC);
                    return Math.round(am.getStreamVolume(AudioManager.STREAM_MUSIC) * (float) max / smax);
                } catch (Exception e) { return 0; }
            }
        }, "AndroidAudio");
        setContentView(web);

        askPermission();
        startLocation();

        // settings live in SharedPreferences: the setup page reads and writes them here
        final Setup.Store store = new Setup.Store() {
            private final android.content.SharedPreferences sp =
                    getSharedPreferences("modsdeck", MODE_PRIVATE);
            @Override public String get(String k, String fallback) { return sp.getString(k, fallback); }
            @Override public void put(String k, String v) { sp.edit().putString(k, v).apply(); }
        };
        final DeckCore core = new DeckCore(new AndroidMedia(this), new AndroidAssets(getAssets()), store);
        Thread t = new Thread(new Runnable() {
            public void run() {
                try {
                    core.serve(PORT);
                } catch (Exception e) {
                    android.util.Log.e("deck", "server died", e);
                }
            }
        });
        t.setDaemon(true);
        t.start();

        new android.os.Handler().postDelayed(new Runnable() {
            public void run() { web.loadUrl("http://127.0.0.1:" + PORT + "/"); }
        }, 700);
    }

    private void askPermission() {
        String perm = Build.VERSION.SDK_INT >= 33
                ? "android.permission.READ_MEDIA_AUDIO"     // literal: platform 30 SDK jar
                : Manifest.permission.READ_EXTERNAL_STORAGE;
        if (checkSelfPermission(perm) != PackageManager.PERMISSION_GRANTED
                || checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{perm, Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION}, 7);
        }
    }

    private void hideBars() {
        getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                        | View.SYSTEM_UI_FLAG_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_LAYOUT_STABLE);
    }

    @Override
    public void onWindowFocusChanged(boolean has) {
        super.onWindowFocusChanged(has);
        if (has) hideBars();
    }

    @Override
    public void onBackPressed() {
        if (web != null && web.canGoBack()) web.goBack();
        else super.onBackPressed();
    }
}
