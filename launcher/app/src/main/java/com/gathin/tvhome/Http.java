package com.gathin.tvhome;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Map;

/** Blocking HTTP for the wallpaper sync, the weather line and Spotlight's sign-in. Call it off the main thread. */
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

    /**
     * A blocking form POST (Spotlight's YouTube sign-in). Returns the body whatever the status, since OAuth answers
     * its expected states ("authorization_pending") as 4xx JSON; throws only on a network error, a timeout or past
     * {@code maxBytes}.
     */
    static String postForm(String url, Map<String, String> form, int timeoutMs, int maxBytes) throws IOException {
        StringBuilder body = new StringBuilder();
        for (Map.Entry<String, String> f : form.entrySet()) {
            if (body.length() > 0) body.append('&');
            body.append(URLEncoder.encode(f.getKey(), "UTF-8")).append('=').append(URLEncoder.encode(f.getValue(), "UTF-8"));
        }
        byte[] bytes = body.toString().getBytes(StandardCharsets.UTF_8);
        HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
        try {
            conn.setConnectTimeout(timeoutMs);
            conn.setReadTimeout(timeoutMs);
            conn.setDoOutput(true);
            conn.setRequestMethod("POST");
            conn.setRequestProperty("Content-Type", "application/x-www-form-urlencoded");
            conn.setFixedLengthStreamingMode(bytes.length);
            try (OutputStream out = conn.getOutputStream()) {
                out.write(bytes);
            }
            int code = conn.getResponseCode();
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            InputStream stream = code >= 400 ? conn.getErrorStream() : conn.getInputStream();
            if (stream != null) {
                try (InputStream in = stream) {
                    int n;
                    while ((n = in.read(buf, 0, Math.min(buf.length, maxBytes + 1 - out.size()))) > 0) {
                        out.write(buf, 0, n);
                        if (out.size() > maxBytes) throw new IOException("Body over " + maxBytes + " bytes for " + url);
                    }
                }
            }
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        } finally {
            conn.disconnect();
        }
    }
}
