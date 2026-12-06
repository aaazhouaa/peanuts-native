package dev.nxnative.android;

import java.io.IOException;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;

/** Tr on the JVM, driven by dm/tools/tests/test_android_tr.py: args are the app's assets/i18n/zh.tsv and then the English literals the sources hold; prints "ok" or the failures, one a line */
public final class TrJvmTest {
    static int bad;
    static void check(boolean c, String what) { if (!c) { bad++; System.out.println("FAIL " + what); } }

    static void load(String text) throws IOException { Tr.load(new StringReader(text)); }

    public static void main(String[] a) throws IOException {
        // ---- the lookup ----
        load("Cancel\t取消\nImported %s.\t已导入 %s。\n%1$d of %2$d\t%1$d / %2$d\nImported %s and %s.\t已导入 %s 和 %s。\nA\\nB\t甲\\n乙\nFile: %s\t文件：%s\nSave\t保存\n");
        Tr.language("en");
        check(Tr.t("Cancel").equals("Cancel"), "English leaves the text alone");
        Tr.language("zh");
        check(Tr.t("Cancel").equals("取消"), "a line of the dictionary is used");
        check(Tr.t("Nothing here").equals("Nothing here"), "a text with no line stays as it is");
        check(Tr.t("Imported cheats.zip.").equals("已导入 cheats.zip。"), "a placeholder takes the text around it");
        check(Tr.t("Imported a and b.").equals("已导入 a 和 b。"), "the longer line wins");
        check(Tr.t("3 of 5").equals("3 / 5"), "a numbered placeholder (%1$d) is a placeholder too");
        check(Tr.t((CharSequence) "Cancel").equals("取消"), "a CharSequence goes through the same lookup");
        check(Tr.t("A\nB").equals("甲\n乙"), "a line break written as \\n in the file");
        check(Tr.t("File: Save").equals("文件：保存"), "a text the app joined: its parts are looked up too");
        check(Tr.t("").equals("") && Tr.t((String) null) == null, "an empty text and a null one");
        String[] items = {"Cancel", "Save"};
        CharSequence[] zh = Tr.ts(items);
        check(zh[0].equals("取消") && zh[1].equals("保存") && items[0].equals("Cancel") && items[1].equals("Save"), "an array of texts, the array itself untouched");

        // ---- a dictionary that is wrong says so, once ----
        for (String[] line : new String[][] {{"no tab here"}, {"\tonly the Chinese"}, {"English only\t"}, {"Cancel\t取消\nCancel\t取消"}}) {
            boolean threw = false;
            try { load(line[0]); } catch (IOException e) { threw = true; }
            check(threw, "a broken dictionary is refused: " + line[0].replace('\n', '/'));
        }
        boolean threw = false;
        try { load("One %s here\t两个 %s %s\n"); } catch (IOException e) { threw = true; }
        check(threw, "a line whose Chinese has another number of placeholders is refused");

        // ---- the app's own dictionary ----
        String text = new String(Files.readAllBytes(Paths.get(a[0])), StandardCharsets.UTF_8);
        Tr.language("zh");
        load(text);
        int n = 0;
        for (String line : text.split("\n")) {
            if (line.isEmpty() || line.startsWith("#")) continue;
            n++;
            String en = line.substring(0, line.indexOf('\t')), cn = line.substring(line.indexOf('\t') + 1);
            check(!en.equals(cn), "the Chinese is not the English: " + en);
            check(en.equals(en.strip()) && cn.equals(cn.strip()), "no space at either end: " + en);
        }
        check(n > 500, "the dictionary has its lines: " + n);
        check(Tr.t("Cancel").equals("取消") && Tr.t("Settings").equals("设置"), "the app's own lines are read");
        long t0 = System.nanoTime();
        for (int i = 0; i < 10000; i++) Tr.t("Build the game first. Its companion is installed next to the build.");
        check((System.nanoTime() - t0) / 1_000_000 < 2000, "a lookup is a hash lookup, not a scan of the file");

        // The dictionary's English is checked against the sources themselves by dm/tools/tests/test_android_tr.py

        System.out.println(bad == 0 ? "ok" : bad + " failures");
    }
}