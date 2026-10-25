package com.gathin.tvhome;

import android.content.Context;
import android.content.SharedPreferences;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;

import org.json.JSONException;
import org.json.JSONObject;

/**
 * Signs the TV in to YouTube for Spotlight's subscription cards, with Google's OAuth device flow ("TVs and limited
 * input devices"): the TV shows a code, the owner enters it at google.com/device. Only the refresh token is kept, in
 * the app's private preferences; it is never logged or written to the theme folder.
 */
final class YouTubeSignIn {
    private static final String DEVICE_URL = "https://oauth2.googleapis.com/device/code";
    private static final String TOKEN_URL = "https://oauth2.googleapis.com/token";
    private static final String SCOPE = "https://www.googleapis.com/auth/youtube.readonly";
    private static final String PREFS = "youtube_auth", REFRESH = "refresh_token";

    private YouTubeSignIn() { }

    static final class DeviceCode {
        final String deviceCode, userCode, verificationUrl;
        final int intervalSec;
        final long expiresAtMs;

        DeviceCode(String deviceCode, String userCode, String verificationUrl, int intervalSec, long expiresAtMs) {
            this.deviceCode = deviceCode;
            this.userCode = userCode;
            this.verificationUrl = verificationUrl;
            this.intervalSec = intervalSec;
            this.expiresAtMs = expiresAtMs;
        }
    }

    enum Poll { PENDING, SLOW_DOWN, DENIED, EXPIRED, SIGNED_IN }

    static DeviceCode parseDeviceCode(String json, long nowMs) throws JSONException {
        JSONObject o = new JSONObject(json);
        return new DeviceCode(o.getString("device_code"), o.getString("user_code"),
                o.optString("verification_url", "https://www.google.com/device"), Math.max(1, o.optInt("interval", 5)),
                nowMs + o.optLong("expires_in", 1800) * 1000);
    }

    /** One poll's answer; anything unexpected (a bad client, a broken body) ends the sign-in as denied. */
    static Poll parsePoll(String json) {
        try {
            JSONObject o = new JSONObject(json);
            if (!o.optString("refresh_token").isEmpty()) return Poll.SIGNED_IN;
            switch (o.optString("error")) {
                case "authorization_pending": return Poll.PENDING;
                case "slow_down": return Poll.SLOW_DOWN;
                case "expired_token": return Poll.EXPIRED;
                default: return Poll.DENIED;
            }
        } catch (JSONException e) {
            return Poll.DENIED;
        }
    }

    /** True when Google says the refresh token is revoked or expired: the TV is signed out. */
    static boolean invalidGrant(String json) {
        try {
            return "invalid_grant".equals(new JSONObject(json).optString("error"));
        } catch (JSONException e) {
            return false;
        }
    }

    /** True when this build has an OAuth client (launcher/local.properties youtube.client_id and client_secret). */
    static boolean available(Context ctx) {
        return !ctx.getString(R.string.youtube_client_id).isEmpty() && !ctx.getString(R.string.youtube_client_secret).isEmpty();
    }

    static boolean signedIn(Context ctx) {
        return available(ctx) && !prefs(ctx).getString(REFRESH, "").isEmpty();
    }

    static void signOut(Context ctx) {
        prefs(ctx).edit().remove(REFRESH).apply();
        SpotlightYouTube.forget(ctx);
    }

    /** Asks Google for a code to show on the TV. */
    static DeviceCode start(Context ctx) throws IOException {
        Map<String, String> form = new LinkedHashMap<>();
        form.put("client_id", ctx.getString(R.string.youtube_client_id));
        form.put("scope", SCOPE);
        String body = Http.postForm(DEVICE_URL, form, 20_000, 64 * 1024);
        try {
            return parseDeviceCode(body, System.currentTimeMillis());
        } catch (JSONException e) {
            throw new IOException("no device code", e);
        }
    }

    /** One poll; on success the refresh token is stored and the TV is signed in. */
    static Poll poll(Context ctx, DeviceCode code) throws IOException {
        Map<String, String> form = new LinkedHashMap<>();
        form.put("client_id", ctx.getString(R.string.youtube_client_id));
        form.put("client_secret", ctx.getString(R.string.youtube_client_secret));
        form.put("device_code", code.deviceCode);
        form.put("grant_type", "urn:ietf:params:oauth:grant-type:device_code");
        String body = Http.postForm(TOKEN_URL, form, 20_000, 64 * 1024);
        Poll poll = parsePoll(body);
        if (poll == Poll.SIGNED_IN) {
            try {
                prefs(ctx).edit().putString(REFRESH, new JSONObject(body).getString("refresh_token")).apply();
            } catch (JSONException e) {
                return Poll.DENIED;
            }
        }
        return poll;
    }

    /**
     * A fresh access token for the Data API, or null when signed out. A revoked or expired grant signs the TV out,
     * so the next sync drops the YouTube cards and the menu offers "Sign in to YouTube" again.
     */
    static String accessToken(Context ctx) throws IOException {
        String refresh = prefs(ctx).getString(REFRESH, "");
        if (refresh.isEmpty() || !available(ctx)) return null;
        Map<String, String> form = new LinkedHashMap<>();
        form.put("client_id", ctx.getString(R.string.youtube_client_id));
        form.put("client_secret", ctx.getString(R.string.youtube_client_secret));
        form.put("refresh_token", refresh);
        form.put("grant_type", "refresh_token");
        String body = Http.postForm(TOKEN_URL, form, 20_000, 64 * 1024);
        if (invalidGrant(body)) {
            signOut(ctx);
            return null;
        }
        try {
            return new JSONObject(body).getString("access_token");
        } catch (JSONException e) {
            throw new IOException("no access token");   // a transient failure: keep the sign-in, retry next sync
        }
    }

    private static SharedPreferences prefs(Context ctx) {
        return ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }
}
