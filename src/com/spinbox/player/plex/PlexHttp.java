package com.spinbox.player.plex;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.SocketTimeoutException;
import java.net.URL;
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;
import java.util.Map;

/** Minimal HTTP for Plex. Tokens travel only in headers, never in URLs, and are never logged. */
public final class PlexHttp {
    private PlexHttp() {}

    public static final class HttpError extends IOException {
        public final int code;
        HttpError(int code) { super("HTTP " + code); this.code = code; }
    }

    public static String get(String url, Map<String, String> headers, int timeoutMs) throws IOException {
        return new String(request("GET", url, headers, timeoutMs), StandardCharsets.UTF_8);
    }

    public static byte[] getBytes(String url, Map<String, String> headers, int timeoutMs) throws IOException {
        return request("GET", url, headers, timeoutMs);
    }

    public static String post(String url, Map<String, String> headers, int timeoutMs) throws IOException {
        return new String(request("POST", url, headers, timeoutMs), StandardCharsets.UTF_8);
    }

    public static String put(String url, Map<String, String> headers, int timeoutMs) throws IOException {
        return new String(request("PUT", url, headers, timeoutMs), StandardCharsets.UTF_8);
    }

    public static String send(String method, String url, Map<String, String> headers, int timeoutMs) throws IOException {
        return new String(request(method, url, headers, timeoutMs), StandardCharsets.UTF_8);
    }

    private static byte[] request(String method, String url, Map<String, String> headers, int timeoutMs) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        try {
            c.setRequestMethod(method);
            c.setConnectTimeout(timeoutMs);
            c.setReadTimeout(timeoutMs);
            c.setUseCaches(false);
            c.setInstanceFollowRedirects(true);
            for (Map.Entry<String, String> e : headers.entrySet()) c.setRequestProperty(e.getKey(), e.getValue());
            if ("POST".equals(method) || "PUT".equals(method)) {
                c.setDoOutput(true);
                c.setFixedLengthStreamingMode(0);
                c.getOutputStream().close();
            }
            int code = c.getResponseCode();
            if (code >= 400) throw new HttpError(code);
            try (InputStream in = c.getInputStream()) {
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                byte[] b = new byte[8192];
                int n;
                while ((n = in.read(b)) > 0) out.write(b, 0, n);
                return out.toByteArray();
            }
        } finally {
            c.disconnect();
        }
    }

    /** A short, LCD-friendly reason for a failure. */
    public static String describe(Throwable e) {
        if (e instanceof HttpError) {
            int code = ((HttpError) e).code;
            if (code == 401 || code == 403) return "NOT AUTHORIZED";
            if (code == 404) return "NOT FOUND";
            return "PLEX ERROR " + code;
        }
        if (e instanceof UnknownHostException) return "NO INTERNET";
        if (e instanceof SocketTimeoutException) return "TIMED OUT";
        if (e instanceof IOException && e.getMessage() != null && e.getMessage().startsWith("SPINBOX:"))
            return e.getMessage().substring(8);
        return "NETWORK ERROR";
    }

    /** An IOException whose message is meant for the LCD. */
    public static IOException fail(String lcdMessage) {
        return new IOException("SPINBOX:" + lcdMessage);
    }
}
