package com.gathin.tvhome;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class YouTubeSignInTest {

    @Test
    public void parsesDeviceCode() throws Exception {
        YouTubeSignIn.DeviceCode code = YouTubeSignIn.parseDeviceCode("{\"device_code\":\"AH-1Ng\",\"user_code\":\"GQVQ-JKEC\","
                + "\"verification_url\":\"https://www.google.com/device\",\"expires_in\":1800,\"interval\":5}", 1_000L);
        assertEquals("AH-1Ng", code.deviceCode);
        assertEquals("GQVQ-JKEC", code.userCode);
        assertEquals("https://www.google.com/device", code.verificationUrl);
        assertEquals(5, code.intervalSec);
        assertEquals(1_000L + 1_800_000L, code.expiresAtMs);
    }

    @Test
    public void pollStates() {
        assertEquals(YouTubeSignIn.Poll.PENDING, YouTubeSignIn.parsePoll("{\"error\":\"authorization_pending\"}"));
        assertEquals(YouTubeSignIn.Poll.SLOW_DOWN, YouTubeSignIn.parsePoll("{\"error\":\"slow_down\"}"));
        assertEquals(YouTubeSignIn.Poll.DENIED, YouTubeSignIn.parsePoll("{\"error\":\"access_denied\"}"));
        assertEquals(YouTubeSignIn.Poll.EXPIRED, YouTubeSignIn.parsePoll("{\"error\":\"expired_token\"}"));
        assertEquals(YouTubeSignIn.Poll.SIGNED_IN, YouTubeSignIn.parsePoll(
                "{\"access_token\":\"ya29.a0\",\"expires_in\":3599,\"refresh_token\":\"1//0g\",\"scope\":\"x\",\"token_type\":\"Bearer\"}"));
        assertEquals(YouTubeSignIn.Poll.DENIED, YouTubeSignIn.parsePoll("{\"error\":\"invalid_client\"}"));
        assertEquals(YouTubeSignIn.Poll.DENIED, YouTubeSignIn.parsePoll("not json"));
    }

    @Test
    public void invalidGrantMeansSignedOut() {
        assertTrue(YouTubeSignIn.invalidGrant("{\"error\":\"invalid_grant\",\"error_description\":\"Token has been expired or revoked.\"}"));
        assertFalse(YouTubeSignIn.invalidGrant("{\"access_token\":\"ya29\",\"expires_in\":3599}"));
        assertFalse(YouTubeSignIn.invalidGrant("<html>502</html>"));
    }
}
