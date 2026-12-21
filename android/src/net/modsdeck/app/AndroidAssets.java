package net.modsdeck.app;

import android.content.res.AssetManager;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;

/** The web deck, served straight out of the APK. */
public class AndroidAssets implements DeckCore.Assets {

    private final AssetManager am;

    public AndroidAssets(AssetManager am) { this.am = am; }

    public byte[] get(String path) {
        try {
            InputStream in = am.open(path);
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[32 * 1024];
            int n;
            while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
            in.close();
            return bos.toByteArray();
        } catch (IOException e) {
            return null;
        }
    }

    public int count(String dir) {
        try {
            String[] l = am.list(dir);
            return l == null ? 0 : l.length;
        } catch (IOException e) {
            return 0;
        }
    }
}
