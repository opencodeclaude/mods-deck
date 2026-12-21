package net.modsdeck.app;

import android.content.ContentResolver;
import android.content.ContentUris;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.provider.MediaStore;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** The phone's own music: albums from MediaStore, streamed with byte ranges. */
public class AndroidMedia implements DeckCore.Media {

    private final Context ctx;
    private Map<Long, List<DeckCore.Track>> byAlbum = null;
    private Map<Long, String> albumArtist = null;
    private Map<Long, String> albumName = null;
    private long cachedAt = 0;

    public AndroidMedia(Context c) { this.ctx = c; }

    private synchronized void load() {
        long now = System.currentTimeMillis();
        if (byAlbum != null && now - cachedAt < 60000) return;
        byAlbum = new LinkedHashMap<Long, List<DeckCore.Track>>();
        albumArtist = new LinkedHashMap<Long, String>();
        albumName = new LinkedHashMap<Long, String>();
        ContentResolver cr = ctx.getContentResolver();
        String[] cols = {
                MediaStore.Audio.Media._ID, MediaStore.Audio.Media.TITLE,
                MediaStore.Audio.Media.ALBUM, MediaStore.Audio.Media.ARTIST,
                MediaStore.Audio.Media.ALBUM_ID, MediaStore.Audio.Media.DURATION };
        Cursor c = cr.query(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, cols,
                MediaStore.Audio.Media.IS_MUSIC + "!=0", null,
                MediaStore.Audio.Media.ALBUM + " ASC, " + MediaStore.Audio.Media.TRACK + " ASC");
        if (c == null) return;
        try {
            while (c.moveToNext()) {
                long id = c.getLong(0);
                String title = c.getString(1);
                String album = c.getString(2) == null ? "Unknown Album" : c.getString(2);
                String artist = c.getString(3) == null ? "Unknown Artist" : c.getString(3);
                long albumId = c.getLong(4);
                int secs = (int) (c.getLong(5) / 1000);
                List<DeckCore.Track> list = byAlbum.get(albumId);
                if (list == null) {
                    list = new ArrayList<DeckCore.Track>();
                    byAlbum.put(albumId, list);
                    albumArtist.put(albumId, artist);
                    albumName.put(albumId, album);
                }
                list.add(new DeckCore.Track(String.valueOf(id), title, secs));
            }
        } finally { c.close(); }
        cachedAt = now;
    }

    public List<DeckCore.Album> albums() {
        load();
        List<DeckCore.Album> out = new ArrayList<DeckCore.Album>();
        for (Map.Entry<Long, List<DeckCore.Track>> e : byAlbum.entrySet()) {
            out.add(new DeckCore.Album(String.valueOf(e.getKey()),
                    albumArtist.get(e.getKey()), albumName.get(e.getKey()), e.getValue()));
        }
        return out;
    }

    private Uri songUri(String id) {
        return ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, Long.parseLong(id));
    }

    public long length(String songId) {
        try {
            android.content.res.AssetFileDescriptor fd = ctx.getContentResolver().openAssetFileDescriptor(songUri(songId), "r");
            if (fd == null) return 0;
            long n = fd.getLength();
            fd.close();
            return n;
        } catch (Exception e) {
            return 0;
        }
    }

    public void writeTo(String songId, long from, long to, OutputStream out) throws IOException {
        InputStream in = ctx.getContentResolver().openInputStream(songUri(songId));
        if (in == null) throw new IOException("no stream");
        try {
            long skipped = 0;
            while (skipped < from) {
                long s = in.skip(from - skipped);
                if (s <= 0) break;
                skipped += s;
            }
            byte[] buf = new byte[64 * 1024];
            long left = to - from + 1;
            while (left > 0) {
                int n = in.read(buf, 0, (int) Math.min(buf.length, left));
                if (n < 0) break;
                out.write(buf, 0, n);
                left -= n;
            }
        } finally { in.close(); }
    }

    public byte[] art(String albumId) {
        try {
            Uri art = ContentUris.withAppendedId(Uri.parse("content://media/external/audio/albumart"),
                    Long.parseLong(albumId));
            InputStream in = ctx.getContentResolver().openInputStream(art);
            if (in == null) return null;
            java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[16 * 1024];
            int n;
            while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
            in.close();
            return bos.toByteArray();
        } catch (Exception e) {
            return null;
        }
    }
}
