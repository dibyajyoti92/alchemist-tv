package com.gathin.tvhome;

import org.junit.Test;

import java.util.Arrays;

import static org.junit.Assert.assertEquals;

public class SwitchRowTest {
    @Test public void controllerForConsoles() {
        assertEquals(SwitchRow.Icon.CONTROLLER, SwitchRow.iconFor("PlayStation 5"));
        assertEquals(SwitchRow.Icon.CONTROLLER, SwitchRow.iconFor("XBOX Series X"));
        assertEquals(SwitchRow.Icon.CONTROLLER, SwitchRow.iconFor("Nintendo Switch"));
        assertEquals(SwitchRow.Icon.CONTROLLER, SwitchRow.iconFor("my ps4"));
    }

    @Test public void stickForStreamers() {
        assertEquals(SwitchRow.Icon.STICK, SwitchRow.iconFor("Fire TV Stick"));
        assertEquals(SwitchRow.Icon.STICK, SwitchRow.iconFor("Chromecast"));
        assertEquals(SwitchRow.Icon.STICK, SwitchRow.iconFor("ROKU Express"));
    }

    @Test public void hdmiOtherwise() {
        assertEquals(SwitchRow.Icon.HDMI, SwitchRow.iconFor("Soundbar"));
        assertEquals(SwitchRow.Icon.HDMI, SwitchRow.iconFor(""));
    }

    @Test public void longLabelsAreCut() {
        String cut = SwitchRow.pillText("Living room PlayStation 5 Pro");
        assertEquals(22, cut.length());
        assertEquals("Living room PlayStati…", cut);
        assertEquals("Fire TV Stick", SwitchRow.pillText("  Fire TV Stick "));
        assertEquals("1234567890123456789012", SwitchRow.pillText("1234567890123456789012"));
    }

    @Test public void atMostThreeInputs() {
        assertEquals(Arrays.asList("a", "b", "c"), SwitchRow.firstNamed(Arrays.asList("a", "b", "c", "d", "e"), 3));
        assertEquals(Arrays.asList("a", "b"), SwitchRow.firstNamed(Arrays.asList("a", "b"), 3));
    }

    @Test
    public void connectedHasDot() {
        org.junit.Assert.assertTrue(SwitchRow.live(android.media.tv.TvInputManager.INPUT_STATE_CONNECTED));
    }

    @Test
    public void standbyAndUnpluggedHaveNone() {
        org.junit.Assert.assertFalse(SwitchRow.live(android.media.tv.TvInputManager.INPUT_STATE_CONNECTED_STANDBY));
        org.junit.Assert.assertFalse(SwitchRow.live(android.media.tv.TvInputManager.INPUT_STATE_DISCONNECTED));
    }

    @Test
    public void unknownStateHasNoDot() {
        // -1: the TV reports every HDMI port connected (the Sony case), so the state means nothing.
        org.junit.Assert.assertFalse(SwitchRow.live(-1));
    }
}
