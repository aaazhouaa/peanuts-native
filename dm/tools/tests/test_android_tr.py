"""The app's words in Chinese: android/app/src/main Tr.java with android/app/src/jvmtest's TrJvmTest, and assets/i18n/zh.tsv.

Checks: the lookup itself on the JVM (an exact line, a line with a placeholder, the longer line first, a text with no line left alone, a broken file refused),
that the app's own dictionary parses and is not the English again, that every English it holds is still a text of the sources (a renamed label cannot leave
a dead line behind), and that the screens go through it: no view or dialog is built with a plain TextView/Button/... that would skip the dictionary.
"""
import re
import shutil
import subprocess
import tempfile
import unittest
from pathlib import Path

REPO = Path(__file__).resolve().parents[3]
MAIN = REPO / 'android/app/src/main/java'
JAVA = MAIN / 'dev/nxnative/android'
TEST = REPO / 'android/app/src/jvmtest/java/dev/nxnative/android/TrJvmTest.java'
TSV = REPO / 'android/app/src/main/assets/i18n/zh.tsv'
WIDGETS = ('TextView', 'Button', 'RadioButton', 'Switch', 'CheckBox', 'EditText', 'ImageView')


def sources():
    for p in MAIN.rglob('*.java'):
        yield p, p.read_text(encoding='utf-8')


def unescape(s):
    """A Java literal as the runtime sees it: \\n, a quote, and \\uXXXX (a stat's ▲, a degree's °)"""
    s = s.replace('\\n', '\n').replace("\\'", "'").replace('\\"', '"').replace('\\\\', '\\')
    return re.sub(r'\\u([0-9A-Fa-f]{4})', lambda m: chr(int(m.group(1), 16)), s)


def literals():
    """Every string literal the app's Java holds, unescaped as the runtime sees it, and the strings of res/values"""
    out = set()
    for _, s in sources():
        for m in re.finditer(r'"((?:[^"\\]|\\.)*)"', s):
            out.add(unescape(m.group(1)))
    for p in (REPO / 'android/app/src/main/res/values').glob('*.xml'):
        for m in re.finditer(r'>([^<>]+)<', p.read_text(encoding='utf-8')):
            out.add(m.group(1).replace("\\'", "'").replace('&amp;', '&').strip())
    # The Advanced pages read their labels and descriptions from the APK's assets/advanced/: the same files, copied at build
    for name in ('advanced_settings.tsv', 'env_switches.tsv'):
        for line in (REPO / 'peanuts-docs/reference' / name).read_text(encoding='utf-8').splitlines():
            if not line or line.startswith('#'):
                continue
            for cell in line.split('\t'):
                cell = cell.strip()
                if cell:
                    out.add(cell)
    return out


def lines():
    return [l for l in TSV.read_text(encoding='utf-8').splitlines() if l and not l.startswith('#')]


@unittest.skipUnless(shutil.which('javac') and shutil.which('java'), 'no JDK')
class Lookup(unittest.TestCase):
    def test_on_the_jvm(self):
        with tempfile.TemporaryDirectory(prefix='tr_') as t:
            subprocess.run(['javac', '-Xlint:all', '-Werror', '-encoding', 'UTF-8', '-d', t, str(JAVA / 'Tr.java'), str(TEST)],
                           check=True, capture_output=True, text=True)
            r = subprocess.run(['java', '-cp', t, 'dev.nxnative.android.TrJvmTest', str(TSV)], capture_output=True, text=True)
            self.assertEqual(r.stdout.strip(), 'ok', r.stdout + r.stderr)


class Dictionary(unittest.TestCase):
    def test_parse(self):
        seen = set()
        for line in lines():
            self.assertIn('\t', line, f'{line!r}: not <English>\\t<Chinese>')
            en, zh = (x.replace('\\n', '\n') for x in line.split('\t', 1))
            self.assertTrue(en and zh, f'{line!r}: an empty side')
            self.assertEqual(en, en.strip(), f'{en!r}: space at an end')
            self.assertEqual(zh, zh.strip(), f'{zh!r}: space at an end')
            self.assertNotIn(en, seen, f'{en!r}: a second line')
            seen.add(en)
        self.assertGreater(len(seen), 500, 'the dictionary shrank')

    def test_every_english_is_still_a_text_of_the_app(self):
        known = literals()
        # a text the app builds by joining two literals (\\"Nothing matches\\" + \\". Turn on…\\"): it shares a ten-character piece with one of them
        grams = {lit[i:i + 10] for lit in known for i in range(len(lit) - 9)}
        missing = []
        for line in lines():
            en = line.split('\t', 1)[0].replace('\\n', '\n')
            if en in known:
                continue
            # a line for a text the app builds by joining: its longest part between placeholders must still be there
            parts = [p for p in re.split(r'%(?:\d+\$)?[sd]', en) if len(p) >= 3]
            if parts and any(max(parts, key=len) in lit for lit in known):
                continue
            if any(en[i:i + 10] in grams for i in range(len(en) - 9)):
                continue
            if parts and all(any(p.strip() in lit for lit in known) for p in parts):
                continue
            missing.append(en)
        self.assertEqual(missing, [], 'dictionary lines for texts the app no longer has (rename it, or drop the line)')

    def test_the_screens_go_through_it(self):
        bypass = []
        for p, s in sources():
            if p.name.startswith('Tr'): continue   # the translation layer itself builds the real TextView, dialog and toast
            for w in WIDGETS:
                for m in re.finditer(r'\bnew (?:android\.widget\.)?%s\(' % w, s):
                    bypass.append(f'{p.relative_to(REPO)}: new {w}(')
            for m in re.finditer(r'\bnew AlertDialog\.Builder\(|\bToast\.makeText\(', s):
                bypass.append(f'{p.relative_to(REPO)}: {m.group(0)}')
        self.assertEqual(bypass, [], 'a view, dialog or toast built without the dictionary (TrText, TrButton, …, TrDialog, TrToast): '
                         + '; '.join(bypass[:10]))

    def test_the_pop_ups_are_looked_up(self):
        """Peanuts' own pop-up cards lay out their text on a canvas (dev.peanuts.ui.Popups): the lookup happens where the text enters the queue"""
        popups = (MAIN / 'dev/peanuts/ui/Popups.java').read_text(encoding='utf-8')
        self.assertIn('Tr.t(text)', popups, "the pop-up card's own text is not looked up")

    def test_it_is_installed_in_every_process(self):
        app = (JAVA / 'NxApp.java').read_text(encoding='utf-8')
        self.assertIn('TrAssets.install(this)', app)
        assets = (JAVA / 'TrAssets.java').read_text(encoding='utf-8')
        self.assertIn('"i18n/zh.tsv"', assets)
        self.assertTrue(TSV.is_file(), 'assets/i18n/zh.tsv')
        main = (JAVA / 'MainActivity.java').read_text(encoding='utf-8')
        self.assertIn('Prefs.language(this, Prefs.LANGUAGE_VALUES[w])', main)
        self.assertIn('TrAssets.install(this)', main)


if __name__ == '__main__':
    unittest.main()