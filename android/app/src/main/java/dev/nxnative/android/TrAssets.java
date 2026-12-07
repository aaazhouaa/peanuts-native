package dev.nxnative.android;

import android.content.Context;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

/** Gives Tr the app's language, and where its dictionary is: assets/i18n/zh.tsv, read the first time a text is looked up in Chinese */
final class TrAssets {
    private TrAssets() {}

    static final String ASSET = "i18n/zh.tsv";

    /** NxApp.onCreate, so every process has it: the launcher, and a game's own process for its in-game panel */
    static void install(Context c) {
        Context app = c.getApplicationContext();
        String pref = Prefs.language(app);
        Tr.source(() -> new InputStreamReader(app.getAssets().open(ASSET), StandardCharsets.UTF_8));
        Tr.language("auto".equals(pref) ? (Locale.getDefault().getLanguage().startsWith("zh") ? "zh" : "en") : pref);
    }
}