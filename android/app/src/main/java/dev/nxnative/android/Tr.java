package dev.nxnative.android;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.Reader;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The app's words in another language. Every text in the launcher and the in-game panel is written in English in the code; a build whose language is Chinese shows
 * the Chinese of assets/i18n/zh.tsv instead, looked up by the English text itself (TrText, TrButton, ..., TrDialog ask before a view shows it). A text with no
 * line in that file stays English, so the dictionary can grow a screen at a time, and a text that is not the app's own words at all (a game's name, a cheat's
 * description, a path) is never in the file, so it passes through untouched.
 *
 * A line whose English holds a placeholder (%s, %d) stands for the text around it: "Imported %s." is also shown for "Imported cheats.zip.", the rest of the text
 * in the Chinese of the same line, its placeholders in the same order.
 */
public final class Tr {
    private Tr() {}

    /** Where the dictionary is read from: the APK's asset, a test's text */
    public interface Source { Reader open() throws IOException; }

    /** A dictionary line whose English holds a placeholder: the text around the placeholders, and the Chinese with the same number of them */
    private static final class Line {
        final String english;
        final Pattern around;
        final String chinese;
        Line(String english, Pattern around, String chinese) { this.english = english; this.around = around; this.chinese = chinese; }
    }

    private static final Pattern PLACEHOLDER = Pattern.compile("%(?:\\d+\\$)?[sd]");
    private static volatile String lang = "en";
    private static volatile Source source;
    private static volatile boolean read;
    private static volatile Map<String, String> exact = Collections.emptyMap();
    private static volatile List<Line> lines = Collections.emptyList();

    /** The dictionary is read from here the first time a text is looked up in Chinese */
    public static void source(Source s) {
        source = s;
        read = false;
    }

    /** "zh" shows Chinese, anything else English; the dictionary is read again at the next lookup */
    public static void language(String l) {
        lang = "zh".equals(l) ? "zh" : "en";
        read = false;
    }

    public static boolean chinese() { return lang.equals("zh"); }

    /** A dictionary file: a line per text, its English then a tab then its Chinese; blank lines and lines starting with # are skipped */
    public static synchronized void load(Reader r) throws IOException {
        Map<String, String> byText = new HashMap<>();
        List<Line> withPlaceholders = new ArrayList<>();
        try (BufferedReader b = new BufferedReader(r)) {
            String line;
            for (int n = 1; (line = b.readLine()) != null; n++) {
                if (line.trim().isEmpty() || line.startsWith("#")) continue;
                int tab = line.indexOf('\t');
                if (tab <= 0 || tab == line.length() - 1) throw new IOException("line " + n + ": not <English>\\t<Chinese>");
                String en = unescape(line.substring(0, tab)), zh = unescape(line.substring(tab + 1));
                Matcher m = PLACEHOLDER.matcher(en);
                if (!m.find()) {
                    if (byText.put(en, zh) != null) throw new IOException("line " + n + ": the second line for " + en);
                    continue;
                }
                StringBuilder around = new StringBuilder();
                int last = 0, slots = 0;
                do {
                    around.append(Pattern.quote(en.substring(last, m.start()))).append(m.group().endsWith("d") ? "(\\d+)" : "(.+?)");
                    last = m.end();
                    slots++;
                } while (m.find());
                around.append(Pattern.quote(en.substring(last)));
                if (count(zh) != slots) throw new IOException("line " + n + ": " + slots + " placeholder(s) in the English, " + count(zh) + " in the Chinese");
                withPlaceholders.add(new Line(en, Pattern.compile(around.toString()), zh));
            }
        }
        withPlaceholders.sort((a, b) -> b.english.length() - a.english.length());   // the longest text first: "Imported %s and %s." before "Imported %s."
        exact = byText;
        lines = withPlaceholders;
        read = true;
    }

    /** A line that needs a line break writes it as \\n: the dialog's message and its detail, a row's title and its line under it */
    private static String unescape(String s) { return s.replace("\\n", "\n"); }

    private static int count(String s) {
        Matcher m = PLACEHOLDER.matcher(s);
        int n = 0;
        while (m.find()) n++;
        return n;
    }

    /** The dictionary, once; a dictionary that cannot be read leaves every text English */
    private static void ensure() {
        if (read) return;
        Source s = source;
        if (s == null) return;
        synchronized (Tr.class) {
            if (read) return;
            try (Reader r = s.open()) {
                load(r);
            } catch (IOException e) {
                read = true;   // one failure is enough: the app stays English rather than retrying on every text
            }
        }
    }

    /** The Chinese for this text, or the text itself when the dictionary has no line for it */
    public static String t(String s) { return chinese() ? lookup(s, 3) : s; }

    private static String lookup(String s, int depth) {
        if (s == null || s.isEmpty()) return s;
        ensure();
        String v = exact.get(s);
        if (v != null) return v;
        if (depth <= 0) return s;
        for (Line l : lines) {
            Matcher m = l.around.matcher(s);
            if (m.matches()) return expand(l.chinese, m, depth - 1);   // a text the app joined from two texts: each of them has its own line too
        }
        return s;
    }

    /** As t(String); a CharSequence that is not a plain String (styled text, an editable) is left as it is */
    public static CharSequence t(CharSequence s) { return s instanceof String ? t((String) s) : s; }

    /** Each of these texts, as {@link #t(String)} */
    public static CharSequence[] ts(CharSequence[] a) {
        if (a == null || !chinese()) return a;
        CharSequence[] out = new CharSequence[a.length];
        for (int i = 0; i < a.length; i++) out[i] = t(a[i]);
        return out;
    }

    /** The Chinese template with the text each placeholder stood for */
    private static String expand(String zh, Matcher m, int depth) {
        Matcher z = PLACEHOLDER.matcher(zh);
        StringBuilder sb = new StringBuilder();
        int last = 0, slot = 1;
        while (z.find() && slot <= m.groupCount()) {
            sb.append(zh, last, z.start()).append(lookup(m.group(slot++), depth));
            last = z.end();
        }
        return sb.append(zh.substring(last)).toString();
    }
}
