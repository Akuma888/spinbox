package com.spinbox.player.play;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.ParcelFileDescriptor;

import com.spinbox.player.plex.PlexLibrary;
import com.spinbox.player.plex.PlexLink;

import java.io.File;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.util.regex.Pattern;

/**
 * Album covers for the car's menus, as content:// links. The car never sees the server's address or
 * the Plex token. Not exported: only apps CarService lets in are granted access. Only cover images
 * can be asked for, nothing else on the server.
 */
public final class ArtProvider extends ContentProvider {
    private static final String AUTHORITY = "com.spinbox.player.art", PREFIX = "/t";
    private static final Pattern COVER = Pattern.compile("/(library/metadata|playlists)/\\d+/(thumb|composite|art)/\\d+");
    private static final int PX = 320, MAX_FILES = 600;

    /** A link the car can load, or null if there's no usable cover. */
    static Uri uri(String thumb) {
        if (thumb == null || !COVER.matcher(thumb).matches()) return null;
        return new Uri.Builder().scheme("content").authority(AUTHORITY).path(PREFIX + thumb).build();
    }

    static void allow(Context c, String pkg) {
        c.grantUriPermission(pkg, new Uri.Builder().scheme("content").authority(AUTHORITY).path(PREFIX).build(),
                Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_PREFIX_URI_PERMISSION);
    }

    @Override
    public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        String path = uri.getPath();
        String thumb = path != null && path.startsWith(PREFIX + "/") ? path.substring(PREFIX.length()) : "";
        if (!"r".equals(mode) || !COVER.matcher(thumb).matches()) throw new FileNotFoundException();
        File dir = new File(getContext().getCacheDir(), "carart"), f = new File(dir, thumb.replace('/', '_') + ".jpg");
        if (!f.exists()) {
            PlexLibrary lib = PlexLink.get(getContext()).library();
            if (lib == null) throw new FileNotFoundException();
            try {
                dir.mkdirs();
                File[] old = dir.listFiles();
                if (old != null && old.length > MAX_FILES) for (File o : old) o.delete();
                Bitmap b = lib.art(thumb, PX);
                if (b == null) throw new FileNotFoundException();
                File tmp = File.createTempFile("art", ".tmp", dir);
                try (FileOutputStream out = new FileOutputStream(tmp)) { b.compress(Bitmap.CompressFormat.JPEG, 88, out); }
                if (!tmp.renameTo(f)) tmp.delete();
            } catch (FileNotFoundException e) {
                throw e;
            } catch (Exception e) {
                throw new FileNotFoundException("cover not available");
            }
        }
        return ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY);
    }

    @Override public boolean onCreate() { return true; }
    @Override public String getType(Uri uri) { return "image/jpeg"; }
    @Override public Cursor query(Uri u, String[] p, String s, String[] a, String o) { return null; }
    @Override public Uri insert(Uri u, ContentValues v) { return null; }
    @Override public int delete(Uri u, String s, String[] a) { return 0; }
    @Override public int update(Uri u, ContentValues v, String s, String[] a) { return 0; }
}
