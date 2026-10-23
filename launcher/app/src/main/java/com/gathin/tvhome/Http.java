package com.gathin.tvhome;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Map;

/** A blocking HTTP GET for the wallpaper sync and the weather line. Call it off the main thread. */
final class Http {
    private Http() {}

    /** Body of a 2xx answer; throws IOException on any other status, on a timeout, or past {@code maxBytes}. */
    static byte[] get(String url, Map<String, String> headers, int timeoutMs, int maxBytes) throws IOException {
        HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
        try {
            conn.setConnectTimeout(timeoutMs);
            conn.setReadTimeout(timeoutMs);
            for (Map.Entry<String, String> h : headers.entrySet()) conn.setRequestProperty(h.getKey(), h.getValue());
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
        } finally {
            conn.disconnect();
        }
    }
}
