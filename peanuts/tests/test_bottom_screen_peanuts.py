"""The bottom screen's background takes taps as the top screen's does.

The launcher's page on the second display (dev.peanuts.ui.BottomPanel) draws the background under its pages and hands a tap on it to the view
(BananaBackgroundView.tapAt: what the chosen theme makes of it, Winter's puff of snow). The tap test (dev.peanuts.ui.BackgroundTap: a press on the
background that moves no more than the slop and lifts before a long press, as MainActivity.backgroundTaps) runs on the JVM; javac compiles it with
android/app/src/jvmtest's BackgroundTapJvmTest. Skipped without a JDK. The rest reads the sources: the panel feeds every touch to it without taking
any, and the background keeps no popped bananas of its own."""
import re
import shutil
import subprocess
import tempfile
import unittest
from pathlib import Path

REPO = Path(__file__).resolve().parents[2]
UI = REPO / 'android/app/src/main/java/dev/peanuts/ui'
MAIN = REPO / 'android/app/src/main/java/dev/nxnative/android'
TEST = REPO / 'android/app/src/jvmtest/java/dev/peanuts/ui/BackgroundTapJvmTest.java'


def read(p):
    return p.read_text(encoding='utf-8')


@unittest.skipUnless(shutil.which('javac') and shutil.which('java'), 'no JDK')
class Tap(unittest.TestCase):
    def test_jvm(self):
        with tempfile.TemporaryDirectory(prefix='bgtap_') as t:
            subprocess.run(['javac', '-encoding', 'UTF-8', '-Xlint:all', '-Werror', '-d', t, str(UI / 'BackgroundTap.java'), str(TEST)], check=True)
            r = subprocess.run(['java', '-cp', t, 'dev.peanuts.ui.BackgroundTapJvmTest'], capture_output=True, text=True)
            self.assertEqual(r.returncode, 0, r.stdout + r.stderr)
            self.assertRegex(r.stdout, r'^ok \d+')


class Panel(unittest.TestCase):
    def setUp(self):
        self.src = read(UI / 'BottomPanel.java')

    def test_touches_reach_the_background(self):
        m = re.search(r'public boolean dispatchTouchEvent\(MotionEvent e\) \{(.*?)\n    \}\n', self.src, re.S)
        self.assertIsNotNone(m, 'BottomPanel does not look at its touches')
        body = m.group(1)
        self.assertIn('bg.tapAt(', body)
        self.assertIn('tap.down(', body)
        self.assertIn('emptyAt(root', body)
        self.assertIn('return super.dispatchTouchEvent(e);', body, 'the panel must never take a touch from its buttons')
        self.assertIn('page != LAUNCH', body, 'the start page is not a background')

    def test_the_background_is_flat(self):
        view = read(MAIN / 'BananaBackgroundView.java')
        self.assertIn('setBackgroundColor(c.getColor(R.color.bn_bg));', view)
        for gone in ('setOnPop', 'popAt', 'drawBanana', 'BananaGrid'):
            self.assertNotIn(gone, view, 'the background draws no bananas any more')
        self.assertNotIn('setOnPop', self.src)
        self.assertNotIn('addBananaPopped', read(MAIN / 'Prefs.java'), 'nothing pops, so nothing is counted')


if __name__ == '__main__':
    unittest.main()
