// PEANUTS: a row is known by the title the app wrote, not the one the chosen language shows (peanuts/tests/test_settings_sections.py); prints "ok <n>" or
// throws. Tr.java and SettingsSections.java are plain Java; the dictionary is the app's assets/i18n/zh.tsv, given as the first argument
package dev.peanuts.ui;

import dev.nxnative.android.Tr;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;

public final class SettingsSectionsChineseJvmTest {
    private static int n;

    private static void eq(Object want, Object got) {
        n++;
        if (!String.valueOf(want).equals(String.valueOf(got))) throw new AssertionError("\nwant: " + want + "\n got: " + got);
    }

    private static void yes(boolean b, String what) { n++; if (!b) throw new AssertionError(what); }

    public static void main(String[] a) throws Exception {
        Tr.load(new java.io.InputStreamReader(Files.newInputStream(Paths.get(a[0])), StandardCharsets.UTF_8));
        Tr.language("zh");

        // the table's names are the app's English, and the dictionary shows another text for them: a row read off its view is no longer its name
        eq("library/Folders", SettingsSections.place("Game folder", "Library"));
        eq("graphics/Driver", SettingsSections.place("GPU driver", "Performance and picture"));
        eq("screens/Second screen", SettingsSections.place("Bottom screen", "Display"));
        eq("developer/Testing", SettingsSections.place("Advanced", "System"));
        int translated = 0, rows = 0;
        for (SettingsSections.Section s : SettingsSections.ALL)
            for (SettingsSections.Group g : s.groups)
                for (SettingsSections.Row r : g.rows) { rows++; if (!Tr.t(r.title).equals(r.title)) translated++; }
        yes(translated > rows / 2, "most rows have a Chinese line (" + translated + " of " + rows + ")");
        for (String[] x : new String[][] {{"Game folder", "Library"}, {"GPU driver", "Performance and picture"}, {"Bottom screen", "Display"}, {"Advanced", "System"}})
            yes(!Tr.t(x[0]).equals(x[0]) && !Tr.t(x[1]).equals(x[1]), x[0] + " and " + x[1] + " are shown in Chinese");

        // SettingsPage must look at the English the row was built with (TrText.original), never at the translated text: the source check is in the Python
        // test that runs this one

        // in Chinese the translated title would go where the table does not know it: App's More
        eq("app/More", SettingsSections.place(Tr.t("Game folder"), Tr.t("Library")));
        System.out.println("ok " + n);
    }
}
