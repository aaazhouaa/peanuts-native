"""The in-game Trainer's wiring: the host engine (dm/peanuts/peanuts_trainer.c) and its exports, the launcher's JNI (Native.trainer* through
nxlaunch.c), the page (dev.nxnative.android.TrainerPanel / TrainerScan), and the game menu's row under Quick menu. The engine's behaviour is
checked by dm/host/tests/t_trainer.c; this file checks the pieces reach each other and the docs exist."""
import unittest
from pathlib import Path

REPO = Path(__file__).resolve().parents[3]
SRC = REPO / 'android/app/src/main/java/dev/nxnative/android'
HOST = REPO / 'dm/peanuts'


class Wiring(unittest.TestCase):
    def test_host_engine(self):
        h = (HOST / 'peanuts_trainer.h').read_text(encoding='utf-8')
        c = (HOST / 'peanuts_trainer.c').read_text(encoding='utf-8')
        for fn in ('nxhost_trainer_available', 'nxhost_trainer_status', 'nxhost_trainer_start', 'nxhost_trainer_step', 'nxhost_trainer_cancel',
                   'nxhost_trainer_refine', 'nxhost_trainer_rows', 'nxhost_trainer_frozen', 'nxhost_trainer_write', 'nxhost_trainer_freeze',
                   'nxhost_trainer_add', 'nxhost_trainer_note', 'nxhost_trainer_clear_results', 'nxhost_trainer_unfreeze_all'):
            self.assertIn(fn, h, f'{fn} is declared')
            self.assertIn(fn, c, f'{fn} is implemented')
        self.assertIn('pn_trainer_tick', h)
        self.assertIn('void pn_trainer_tick(void)', c)
        self.assertIn('visibility("default")', h, 'the launcher reaches the engine through libnxhost.map nxhost_*')

    def test_build_and_frame_hook(self):
        cmake = (REPO / 'android/host/CMakeLists.txt').read_text(encoding='utf-8')
        self.assertIn('dm/peanuts/peanuts_trainer.c', cmake)
        self.assertIn('peanuts_trainer.c', cmake, 'the host builds it')
        p = (HOST / 'peanuts.c').read_text(encoding='utf-8')
        self.assertIn('__attribute__((weak)) void pn_trainer_tick(void);', p)
        self.assertIn('if (pn_trainer_tick) pn_trainer_tick();', p, 'the frozen values are written once a shown frame')

    def test_jni(self):
        native = (SRC / 'Native.java').read_text(encoding='utf-8')
        launch = (REPO / 'android/app/src/main/cpp/nxlaunch.c').read_text(encoding='utf-8')
        for m in ('trainerAvailable', 'trainerStatus', 'trainerStart', 'trainerStep', 'trainerCancel', 'trainerRefine', 'trainerRows',
                  'trainerFrozen', 'trainerWrite', 'trainerFreeze', 'trainerAdd', 'trainerNote', 'trainerClearResults', 'trainerUnfreezeAll'):
            self.assertIn(m, native, f'Native.{m}')
        for method, call in (('Available', 'available'), ('Status', 'status'), ('Start', 'start'), ('Step', 'step'), ('Cancel', 'cancel'),
                             ('Refine', 'refine'), ('Rows', 'rows'), ('Frozen', 'frozen'), ('Write', 'write'), ('Freeze', 'freeze'),
                             ('Add', 'add'), ('Note', 'note'), ('ClearResults', 'clear_results'), ('UnfreezeAll', 'unfreeze_all')):
            self.assertIn(f'Java_dev_nxnative_android_Native_trainer{method}', launch, f'the JNI entry trainer{method}')
            self.assertIn(f'nxhost_trainer_{call}', launch, f'the host call nxhost_trainer_{call}')

    def test_page(self):
        page = (SRC / 'TrainerPanel.java').read_text(encoding='utf-8')
        self.assertIn('package dev.nxnative.android;', page, 'the launcher package, where Native is visible')
        self.assertIn('{"u32", "s32", "f32", "u64", "s64", "f64", "u16", "s16", "u8", "s8"}', page,
                      'the common types are first in the type list, u32 the default')
        for call in ('Native.trainerAvailable', 'Native.trainerStart', 'Native.trainerStatus', 'Native.trainerRows', 'Native.trainerFrozen',
                     'Native.trainerWrite', 'Native.trainerFreeze', 'Native.trainerAdd', 'Native.trainerNote', 'Native.trainerRefine', 'Native.trainerCancel'):
            self.assertIn(call, page)
        self.assertIn('class TrainerPanel extends FrameLayout', page)
        self.assertIn('public void open(boolean pad)', page)
        self.assertIn('public void close()', page)
        self.assertIn('public void back()', page, 'the addresses page goes back to the search page first')
        self.assertIn('new TrButton(', page, 'the buttons go through the dictionary')
        self.assertIn('new TrCheck(', page, 'the freeze switch goes through the dictionary')
        self.assertIn('typeMenu()', page, 'the type chip opens a dropdown')
        self.assertIn('showPage(1, true)', page, 'the Address table chip and a left swipe open the addresses page')
        self.assertIn('addressesBtn = new TrText(a);', page, 'the Address table chip is in the header')
        self.assertIn('head.addView(addressesBtn, al);', page)
        self.assertIn('addressesBtn.setText("Address table");', page)
        self.assertIn('numberInput(value);', page, 'the value field opens a numeric keyboard')
        self.assertIn('numberInput(value2);', page, 'the changed value field opens a numeric keyboard')
        self.assertIn('numberInput(e);', page, 'the row dialog value field opens a numeric keyboard')
        self.assertNotIn('hitsLabel', page, 'the results count is gone')
        self.assertLess(page.index('head.addView(title'), page.index('head.addView(typeBtn, tl);'), 'the type chip is next to the title')
        self.assertLess(page.index('head.addView(typeBtn, tl);'), page.index('head.addView(spacer'), 'the spacer follows the type')
        self.assertLess(page.index('head.addView(spacer'), page.index('head.addView(addressesBtn, al);'), 'the Address table chip sits at the right')
        for gone in ('prevBtn', 'nextBtn', 'pageLabel'):
            self.assertNotIn(gone, page, f'the result pagination ({gone}) is gone')
        self.assertIn('modifyDialog(', page, 'a row opens the modification dialog')
        self.assertIn('setOnClickListener(v -> modifyDialog(', page)
        self.assertIn('R.drawable.ic_lock', page, 'a frozen address carries a lock')
        self.assertIn('typeBtn.setTextColor(Look.TEXT)', page, 'the type chip is white')
        self.assertNotIn('smallButton("Note")', page, 'the row buttons moved into the dialog')
        self.assertNotIn('smallButton("Write")', page, 'the row buttons moved into the dialog')
        self.assertIn('edit("Value after the change")', page)
        self.assertIn('searchBtn.setText(searched ? "Search again" : "Search")', page)
        self.assertIn('clearAll()', page, 'Clear empties the search and both fields')
        self.assertIn('public void width(int px)', page, "the page is as wide as the game menu")
        scan = (SRC / 'TrainerScan.java').read_text(encoding='utf-8')
        self.assertIn('Native.trainerStep(id)', scan, 'the search is stepped off the UI thread')

    def test_chinese(self):
        tsv = (REPO / 'android/app/src/main/assets/i18n/zh.tsv').read_text(encoding='utf-8')
        for en, zh in (('Trainer', '修改器'), ('Search', '搜索'), ('Freeze', '冻结'), ('Write', '写入'),
                       ('Watched addresses', '监视地址'), ('Add address', '添加地址'),
                       ('Search again', '再次搜索'), ('Value after the change', '改变后的数值'), ('Type', '类型'),
                       ('Address table', '地址表')):
            self.assertIn(f'{en}\t{zh}', tsv, f'the Chinese for {en}')

    def test_game_menu_row(self):
        i = (SRC / 'InGamePanel.java').read_text(encoding='utf-8')
        quick = i.index('rows.add(quickRow);')
        trainer = i.index('new GameMenu.Item("cheats", "Trainer"')
        backup = i.index('backupRow = new GameMenu.Item')
        self.assertLess(quick, trainer, 'Trainer comes after Quick menu')
        self.assertLess(trainer, backup, 'and before Back up the save')
        self.assertIn('trainer.open(padOpened)', i, "the row opens the page")
        self.assertIn('trainer = new TrainerPanel(a, w);', i)
        self.assertIn('if (trainerOpen())', i)
        self.assertIn('trainer.padKey(e, cb[0], cb[1])', i, 'the controller drives the page while it is up')
        self.assertIn('trainer.padMotion(e)', i)

    def test_docs(self):
        ref = REPO / 'peanuts-docs/reference/trainer.md'
        self.assertTrue(ref.is_file())
        self.assertIn('trainer.md', (REPO / 'peanuts-docs/reference/README.md').read_text(encoding='utf-8'))
        side = (REPO / 'peanuts-docs/players/Side-Panel-In-Game.md').read_text(encoding='utf-8')
        self.assertIn('### Trainer', side)
        self.assertIn('(../reference/trainer.md)', side)
        faq = (REPO / 'peanuts-docs/players/faq/mods-and-cheats.md').read_text(encoding='utf-8')
        self.assertIn('### How do I change a value no cheat file covers?', faq)
        self.assertIn('(../../reference/trainer.md)', faq)

    def test_unit_test_target(self):
        mk = (REPO / 'dm/host/tests/Makefile').read_text(encoding='utf-8')
        self.assertIn('peanuts-trainer:', mk)
        self.assertIn('t_trainer.c', mk)
        self.assertTrue((REPO / 'dm/host/tests/t_trainer.c').is_file())


if __name__ == '__main__':
    unittest.main()