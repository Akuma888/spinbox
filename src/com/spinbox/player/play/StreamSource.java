package com.spinbox.player.play;

import android.media.MediaDataSource;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.RandomAccessFile;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Map;

/**
 * Feeds MediaPlayer from our own HTTP download instead of its built-in streaming, which copes badly
 * with Plex over remote connections (it reconnects a lot, and a range request answered with the whole
 * file stops playback at the same spot every time). Here one background download writes the file to a
 * temp file and reconnects with Range on drops (handling servers that ignore Range); the player reads
 * from what's arrived, waiting when it's ahead. Reads far beyond the download (an MP3's tag at the end,
 * a seek) are fetched directly with a small ranged request.
 */
public final class StreamSource extends MediaDataSource {
    static final long FAR = 512 * 1024;
    /** Songs being streamed right now; background downloads wait for them. */
    static final java.util.concurrent.atomic.AtomicInteger ACTIVE = new java.util.concurrent.atomic.AtomicInteger();

    private final String url;
    private final Map<String, String> headers;
    private final File file;
    private final RandomAccessFile reader;
    private final Thread thread;
    private volatile long length = -1, have;
    private volatile boolean done, failed, closed, responded;
    private long tailPos = -1;
    private byte[] tail;

    public StreamSource(String url, Map<String, String> headers, File file) throws IOException {
        this.url = url;
        this.headers = headers;
        this.file = file;
        file.getParentFile().mkdirs();
        new RandomAccessFile(file, "rw").close();
        reader = new RandomAccessFile(file, "r");
        thread = new Thread(this::download, "spinbox-stream");
        thread.start();
    }

    private HttpURLConnection open(long from, long to) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(15000);
        c.setReadTimeout(20000);
        for (Map.Entry<String, String> h : headers.entrySet()) c.setRequestProperty(h.getKey(), h.getValue());
        if (from > 0 || to >= 0) c.setRequestProperty("Range", "bytes=" + from + "-" + (to >= 0 ? to : ""));
        return c;
    }

    /** Bytes downloaded so far, from the start. */
    long have() { return have; }
    /** Total bytes, or -1 while unknown (server conversions until they finish). */
    long length() { return length; }
    /** Nothing more is coming: all here, or given up. */
    boolean finished() { return done || failed || closed; }

    private void download() {
        long pos = 0, t0 = android.os.SystemClock.elapsedRealtime();
        ACTIVE.incrementAndGet();
        int failures = 0;
        try (RandomAccessFile out = new RandomAccessFile(file, "rw")) {
            while (!closed && !done) {
                HttpURLConnection c = null;
                try {
                    c = open(pos, -1);
                    int code = c.getResponseCode();
                    if (code >= 400) throw new IOException("HTTP " + code);
                    responded = true;
                    if (length < 0) {
                        if (code == 206) {
                            String cr = c.getHeaderField("Content-Range"); // bytes a-b/total
                            if (cr != null && cr.contains("/") && !cr.endsWith("*"))
                                length = Long.parseLong(cr.substring(cr.lastIndexOf('/') + 1).trim());
                        } else {
                            long cl = c.getContentLengthLong();
                            if (cl > 0) length = cl;
                        }
                    }
                    try (InputStream in = c.getInputStream()) {
                        if (code == 200 && pos > 0) { // server ignored Range: skip what we already have
                            long skip = pos;
                            byte[] junk = new byte[64 * 1024];
                            while (skip > 0) {
                                int n = in.read(junk, 0, (int) Math.min(junk.length, skip));
                                if (n < 0) throw new IOException("short");
                                skip -= n;
                            }
                        }
                        byte[] b = new byte[64 * 1024];
                        int n;
                        while (!closed && (n = in.read(b)) > 0) {
                            out.seek(pos);
                            out.write(b, 0, n);
                            pos += n;
                            synchronized (this) { have = pos; notifyAll(); }
                            failures = 0;
                        }
                    }
                    if (length < 0 || pos >= length) { // finished (unknown-length streams end when the server stops)
                        if (length < 0) length = pos;
                        done = true;
                    }
                } catch (IOException e) {
                    if (closed) break;
                    if (++failures > 8) { failed = true; break; }
                    try { Thread.sleep(400L * failures); } catch (InterruptedException ie) { break; }
                } finally {
                    if (c != null) c.disconnect();
                }
            }
        } catch (IOException e) {
            failed = true;
        }
        ACTIVE.decrementAndGet();
        synchronized (this) { notifyAll(); }
        long ms = Math.max(1, android.os.SystemClock.elapsedRealtime() - t0);
        android.util.Log.i("Spinbox", "stream " + (done ? "done" : closed ? "dropped" : "failed") + ": " + (pos >> 10) + " KB in " + ms / 1000 + " s, " + pos * 8 / ms + " kbps");
    }

    @Override
    public synchronized long getSize() {
        long until = System.currentTimeMillis() + 15000;
        while (!responded && !done && !failed && !closed && System.currentTimeMillis() < until) {
            try { wait(250); } catch (InterruptedException e) { break; }
        }
        return length;
    }

    @Override
    public int readAt(long position, byte[] buffer, int offset, int size) throws IOException {
        if (size == 0) return 0;
        long len = length;
        if (len >= 0 && position >= len) return -1;
        if (len >= 0 && position > have + FAR) return readFar(position, buffer, offset, size);
        synchronized (this) {
            long until = System.currentTimeMillis() + 30000;
            while (!closed && !failed && !done && have < position + Math.min(size, 16 * 1024)) {
                if (System.currentTimeMillis() > until) throw new IOException("stalled");
                try { wait(250); } catch (InterruptedException e) { throw new IOException("interrupted"); }
            }
            if (closed) return -1;
            if (have <= position) return done ? -1 : -1;
            int n = (int) Math.min(size, have - position);
            reader.seek(position);
            return reader.read(buffer, offset, n);
        }
    }

    /** A block far ahead of the download (e.g. tags at the end of the file): fetch just that range. */
    private int readFar(long position, byte[] buffer, int offset, int size) throws IOException {
        synchronized (this) {
            if (tail != null && position >= tailPos && position < tailPos + tail.length) {
                int n = (int) Math.min(size, tailPos + tail.length - position);
                System.arraycopy(tail, (int) (position - tailPos), buffer, offset, n);
                return n;
            }
        }
        long end = Math.min(length - 1, position + Math.max(size, 64 * 1024) - 1);
        HttpURLConnection c = open(position, end);
        try {
            int code = c.getResponseCode();
            if (code != 206) throw new IOException("no range support (" + code + ")");
            byte[] blk = new byte[(int) (end - position + 1)];
            int got = 0;
            try (InputStream in = c.getInputStream()) {
                int n;
                while (got < blk.length && (n = in.read(blk, got, blk.length - got)) > 0) got += n;
            }
            synchronized (this) {
                tailPos = position;
                tail = got == blk.length ? blk : java.util.Arrays.copyOf(blk, got);
            }
            int n = Math.min(size, got);
            System.arraycopy(blk, 0, buffer, offset, n);
            return n;
        } finally {
            c.disconnect();
        }
    }

    @Override
    public void close() {
        if (closed) return;
        closed = true;
        thread.interrupt();
        synchronized (this) { notifyAll(); }
        try { reader.close(); } catch (IOException ignored) {}
        file.delete();
    }
}
