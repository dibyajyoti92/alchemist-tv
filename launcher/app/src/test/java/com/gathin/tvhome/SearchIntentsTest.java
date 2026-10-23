package com.gathin.tvhome;

import org.junit.Test;

import java.util.Arrays;

import static org.junit.Assert.assertEquals;

public class SearchIntentsTest {
    @Test public void searchTriesAssistantFirst() {
        assertEquals(Arrays.asList("android.intent.action.ASSIST", "android.search.action.GLOBAL_SEARCH"),
                SearchIntents.actions());
    }
}
