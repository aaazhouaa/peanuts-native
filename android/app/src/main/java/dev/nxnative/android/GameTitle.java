package dev.nxnative.android;

import java.io.File;
import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * A game's name in the phone's language: the title its NACP holds for the system language (else the first one it holds), from a dump folder's control data or a
 * .nup/.nsp's meta block. A game with no control data (or a name in no such language) keeps the name the library found another way.
 */
public final class GameTitle {
    private GameTitle() {}

    /** The title a file gave in a language: a scan reads a card's file again and again (least recently used first) */
    private static final Map<String, String> cache = new LinkedHashMap<String, String>(16, 0.75f, true) {
        @Override protected boolean removeEldestEntry(Map.Entry<String, String> e) { return size() > 128; }
    };

    /** The NACP language index of the phone's language (Nacp.language: zh-Hans for zh-CN, en-US when none matches) */
    public static int languageIndex() { return Nacp.language(languageTag()); }

    /** The phone's language as a tag (Locale.toLanguageTag: en-US, zh-Hant-TW) */
    public static String languageTag() { return Locale.getDefault().toLanguageTag(); }

    /** A dump folder's title in the phone's language; null when it has no control.nacp */
    public static String dump(File dump) {
        File control = DumpLayout.controlDir(dump);
        if (control == null) return null;
        Nacp.Control c = Nacp.read(control, languageTag());
        return c == null ? null : c.title;
    }

    /** A .nup's or .nsp's title in the phone's language; null when the file cannot be read or has no control data */
    public static String nup(File file) {
        String key = file.getAbsolutePath() + "|" + file.length() + "|" + file.lastModified() + "|" + languageTag();
        synchronized (cache) { if (cache.containsKey(key)) return cache.get(key); }
        String title = null;
        try {
            Nup.Meta m = Nup.peek(file).gameMeta();
            title = m == null ? null : m.title(languageTag());
        } catch (IOException | RuntimeException e) {
            // a file that cannot be read keeps the name the library found another way
        }
        synchronized (cache) { cache.put(key, title); }
        return title;
    }
}
