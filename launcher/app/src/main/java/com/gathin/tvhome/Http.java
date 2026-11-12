package com.gathin.tvhome;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Map;

/** Blocking HTTP calls for the wallpaper sync, the weather line and the news. Call them off the main thread. */
final class Http {
    private Http() {}

    /** Body of a 2xx answer; throws IOException on any other status, on a timeout, or past {@code maxBytes}. */
    static byte[] get(String url, Map<String, String> headers, int timeoutMs, int maxBytes) throws IOException {
        HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
        try {
            conn.setConnectTimeout(timeoutMs);
            conn.setReadTimeout(timeoutMs);
            for (Map.Entry<String, String> h : headers.entrySet()) conn.setRequestProperty(h.getKey(), h.getValue());
            return read(conn, url, maxBytes);
        } finally {
            conn.disconnect();
        }
    }

    /** POSTs {@code body} as {@code type}; the answer as {@link #get}. */
    static byte[] post(String url, Map<String, String> headers, byte[] body, String type, int timeoutMs, int maxBytes)
            throws IOException {
        HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
        try {
            conn.setConnectTimeout(timeoutMs);
            conn.setReadTimeout(timeoutMs);
            conn.setRequestMethod("POST");
            conn.setDoOutput(true);
            conn.setFixedLengthStreamingMode(body.length);
            conn.setRequestProperty("Content-Type", type);
            for (Map.Entry<String, String> h : headers.entrySet()) conn.setRequestProperty(h.getKey(), h.getValue());
            try (java.io.OutputStream out = conn.getOutputStream()) {
                out.write(body);
            }
            return read(conn, url, maxBytes);
        } finally {
            conn.disconnect();
        }
    }

    private static byte[] read(HttpURLConnection conn, String url, int maxBytes) throws IOException {
        int code = conn.getResponseCode();
        if (code < 200 || code > 299) throw new IOException("HTTP " + code + " for " + url);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        try (InputStream in = conn.getInputStream()) {
            int n;
            while ((n = in.read(buf, 0, Math.min(buf.length, maxBytes + 1 - out.size()))) > 0) {
                out.write(buf, 0, n);
                if (out.size() > maxBytes) throw new IOException("Body over " + maxBytes + " bytes for " + url);
            }
        }
        return out.toByteArray();
    }
}
