package com.gathin.tvhome;

import android.app.SearchManager;
import android.content.Intent;

import java.util.Arrays;
import java.util.List;

/** alchemist_header: the actions the header's search icon tries, in order (the voice assistant first). */
final class SearchIntents {
    private SearchIntents() {}

    static List<String> actions() {
        return Arrays.asList(Intent.ACTION_ASSIST, SearchManager.INTENT_ACTION_GLOBAL_SEARCH);
    }
}
