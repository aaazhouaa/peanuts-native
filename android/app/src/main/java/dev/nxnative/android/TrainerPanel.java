package dev.nxnative.android;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.res.ColorStateList;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.Editable;
import android.text.InputType;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.Menu;
import android.view.MenuItem;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.PopupMenu;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import dev.peanuts.ingame.Look;
import dev.peanuts.ui.Sheet;
import dev.peanuts.ui.Toasts;

/**
 * PEANUTS: the in-game Trainer's page (the game menu's Trainer row, under Quick menu), as wide as the game menu: the search page and, a left swipe or
 * its Address table chip away, the address table with the values changed and watched. The game keeps running and stays visible beside it. The type is a
 * chip beside the title that opens a dropdown. The first search is one exact value; after it the button reads Search again and searches the value after
 * the change, over the candidates found so far. Notes are kept for this run only.
 */
public final class TrainerPanel extends FrameLayout {
    private static final String[] TYPES = {"u32", "s32", "f32", "u64", "s64", "f64", "u16", "s16", "u8", "s8"};
    private static final int RESULT_ROWS = 50;
    private static final int PAGE_MS = 180;

    private final Activity a;
    private final View scrim;
    private final LinearLayout sheet;
    private final TrText title;
    private final TrText typeBtn;
    private final FrameLayout pagesHost;
    private final ScrollView searchScroll, addressScroll;
    private final LinearLayout content, addressContent;
    private final TextView status, frozenLabel;
    private final LinearLayout resultsBox, frozenBox;
    private final Button searchBtn, cancelBtn, clearBtn, addBtn, unfreezeBtn;
    private final TrText addressesBtn;
    private final Button[] refine = new Button[4];
    private int selectedType = 0;   // u32, the common one first
    private TrEdit value, value2;
    private String scanType = TYPES[selectedType];
    private boolean open, searched, scanning;
    private int widthPx, currentPage;   // 0 the search page, 1 the addresses page
    private int shownHits = -1, shownFrozen = -1;
    private final List<Row> rows = new ArrayList<>();
    private final List<Row> watched = new ArrayList<>();
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final Runnable poll = this::poll;
    private long lastStick;
    private float downX, downY;
    private boolean swiping;

    private static final class Row {
        String addr, type, note;
        TextView value, noteView;
        TrImage lock;
        View view;
    }

    /** The host has the trainer (this build's host always does; a launcher compiled against one without it hides the page's work) */
    public static boolean available() {
        try { return Native.trainerAvailable() == 1; } catch (Throwable e) { return false; }
    }

    public TrainerPanel(Activity activity, int widthPx) {
        super(activity);
        a = activity;
        this.widthPx = widthPx > 0 ? widthPx : a.getResources().getDisplayMetrics().widthPixels;
        int dp = Look.dp(a, 1);
        scrim = new View(a);
        scrim.setBackgroundColor(Look.SCRIM);
        scrim.setOnClickListener(v -> close());
        scrim.setContentDescription(Tr.t("Back to the game"));
        addView(scrim, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        sheet = new LinearLayout(a);
        sheet.setOrientation(LinearLayout.VERTICAL);
        sheet.setBackgroundColor(Look.SHEET);
        sheet.setElevation(16 * dp);
        sheet.setPadding(14 * dp, 12 * dp, 14 * dp, 10 * dp);
        sheet.setClickable(true);
        LayoutParams sl = new LayoutParams(this.widthPx, ViewGroup.LayoutParams.MATCH_PARENT);
        sl.gravity = Gravity.START;
        addView(sheet, sl);

        // The header: back, the title, the type chip next to it, and the Address table chip at the right
        LinearLayout head = new LinearLayout(a);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        TrImage back = new TrImage(a);
        back.setImageDrawable(Look.icon(a, "back", Look.Ink.MENU));
        back.setScaleType(android.widget.ImageView.ScaleType.FIT_CENTER);
        back.setPadding(7 * dp, 7 * dp, 7 * dp, 7 * dp);
        back.setBackground(Look.round(Look.ROW, 8 * dp));
        back.setFocusable(true);
        back.setClickable(true);
        back.setContentDescription(Tr.t("Back"));
        back.setOnClickListener(v -> back());
        head.addView(back, new LinearLayout.LayoutParams(36 * dp, 32 * dp));
        title = new TrText(a);
        title.setText("Trainer");
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        title.setTextColor(Look.TEXT);
        title.setIncludeFontPadding(false);
        title.setTypeface(android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL));
        title.setPadding(12 * dp, 0, 0, 0);
        head.addView(title, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        typeBtn = new TrText(a);
        typeBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        typeBtn.setIncludeFontPadding(false);
        typeBtn.setSingleLine(true);
        typeBtn.setGravity(Gravity.CENTER);
        typeBtn.setTextColor(Look.TEXT);
        typeBtn.setBackground(Look.round(Look.ROW, 6 * dp));
        typeBtn.setPadding(8 * dp, 0, 8 * dp, 0);
        typeBtn.setMinHeight(0);
        typeBtn.setFocusable(true);
        typeBtn.setClickable(true);
        typeBtn.setOnClickListener(v -> typeMenu());
        LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tl.leftMargin = 6 * dp;
        head.addView(typeBtn, tl);
        View spacer = new View(a);
        head.addView(spacer, new LinearLayout.LayoutParams(0, 1, 1));
        addressesBtn = new TrText(a);
        addressesBtn.setText("Address table");
        addressesBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        addressesBtn.setIncludeFontPadding(false);
        addressesBtn.setSingleLine(true);
        addressesBtn.setGravity(Gravity.CENTER);
        addressesBtn.setTextColor(Look.TEXT);
        addressesBtn.setBackground(Look.round(Look.ROW, 6 * dp));
        addressesBtn.setPadding(8 * dp, 0, 8 * dp, 0);
        addressesBtn.setMinHeight(0);
        addressesBtn.setFocusable(true);
        addressesBtn.setClickable(true);
        addressesBtn.setContentDescription(Tr.t("Address table"));
        addressesBtn.setOnClickListener(v -> showPage(1, true));
        LinearLayout.LayoutParams al = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        al.leftMargin = 6 * dp;
        head.addView(addressesBtn, al);
        sheet.addView(head);

        pagesHost = new FrameLayout(a);
        sheet.addView(pagesHost, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));

        // ---- The search page ----
        searchScroll = new ScrollView(a);
        searchScroll.setVerticalScrollBarEnabled(false);
        searchScroll.setVerticalFadingEdgeEnabled(true);
        searchScroll.setFadingEdgeLength(20 * dp);
        content = new LinearLayout(a);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(0, 10 * dp, 0, 10 * dp);
        searchScroll.addView(content);

        value = edit("Value");
        numberInput(value);
        value2 = edit("Value after the change");
        numberInput(value2);
        content.addView(value, space(6 * dp));
        content.addView(value2, space(6 * dp));

        // Search and Clear in one row, 3 : 2
        searchBtn = button("Search", 15);
        searchBtn.setOnClickListener(v -> search());
        clearBtn = button("Clear", 15);
        clearBtn.setTextColor(Look.TEXT);
        clearBtn.setBackground(Look.round(Look.ROW, 10 * dp));
        clearBtn.setOnClickListener(v -> clearAll());
        LinearLayout searchRow = new LinearLayout(a);
        searchRow.setOrientation(LinearLayout.HORIZONTAL);
        searchRow.addView(searchBtn, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 3));
        LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 2);
        cl.leftMargin = 6 * dp;
        searchRow.addView(clearBtn, cl);
        content.addView(searchRow, space(8 * dp));

        TrText refineNote = new TrText(a);
        refineNote.setText("After a search, keep only the values that changed, stayed, rose or fell.");
        refineNote.setTextColor(Look.QUIET);
        refineNote.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        content.addView(refineNote, space(8 * dp));
        LinearLayout refines1 = new LinearLayout(a), refines2 = new LinearLayout(a);
        refines1.setOrientation(LinearLayout.HORIZONTAL); refines2.setOrientation(LinearLayout.HORIZONTAL);
        String[] names = {"Changed", "Unchanged", "Increased", "Decreased"};
        for (int i = 0; i < refine.length; i++) {
            final int mode = i + 2;   // Changed..Decreased
            Button b = smallButton(names[i]);
            b.setOnClickListener(v -> refine(mode));
            refine[i] = b;
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
            if (i % 2 == 0) lp.rightMargin = 4 * dp;
            (i < 2 ? refines1 : refines2).addView(b, lp);
        }
        content.addView(refines1);
        content.addView(refines2, space(4 * dp));

        LinearLayout state = new LinearLayout(a);
        state.setOrientation(LinearLayout.HORIZONTAL);
        state.setGravity(Gravity.CENTER_VERTICAL);
        status = new TrText(a);
        status.setTextColor(Look.QUIET);
        status.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        status.setText("Type a value the game shows, then Search.");
        state.addView(status, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        cancelBtn = smallButton("Stop");
        cancelBtn.setVisibility(GONE);
        cancelBtn.setOnClickListener(v -> {
            try { Native.trainerCancel(TrainerScan.run()); } catch (Throwable ignored) {}
            refreshNow();
        });
        state.addView(cancelBtn);
        content.addView(state, space(8 * dp));

        resultsBox = new LinearLayout(a);
        resultsBox.setOrientation(LinearLayout.VERTICAL);
        content.addView(resultsBox, space(12 * dp));

        TrText note = new TrText(a);
        note.setText("Only the game's data and heap are searched or written: its code and the app's own memory are never touched. A frozen value is written after each shown frame.");
        note.setTextColor(Look.QUIET);
        note.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        content.addView(note, space(14 * dp));
        pagesHost.addView(searchScroll, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // ---- The addresses page ----
        addressScroll = new ScrollView(a);
        addressScroll.setVerticalScrollBarEnabled(false);
        addressScroll.setVerticalFadingEdgeEnabled(true);
        addressScroll.setFadingEdgeLength(20 * dp);
        addressContent = new LinearLayout(a);
        addressContent.setOrientation(LinearLayout.VERTICAL);
        addressContent.setPadding(0, 10 * dp, 0, 10 * dp);
        addressScroll.addView(addressContent);
        frozenLabel = label("Watched addresses", 15, Look.TAN);
        frozenLabel.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        addressContent.addView(frozenLabel);
        LinearLayout watchBtns = new LinearLayout(a);
        watchBtns.setOrientation(LinearLayout.HORIZONTAL);
        addBtn = smallButton("Add address");
        addBtn.setOnClickListener(v -> addDialog());
        watchBtns.addView(addBtn, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        unfreezeBtn = smallButton("Unfreeze all");
        unfreezeBtn.setOnClickListener(v -> {
            try { Native.trainerUnfreezeAll(); } catch (Throwable ignored) {}
            forceWatched(); refreshNow();
        });
        LinearLayout.LayoutParams ul = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
        ul.leftMargin = 4 * dp;
        watchBtns.addView(unfreezeBtn, ul);
        addressContent.addView(watchBtns, space(6 * dp));
        frozenBox = new LinearLayout(a);
        frozenBox.setOrientation(LinearLayout.VERTICAL);
        addressContent.addView(frozenBox, space(10 * dp));
        TrText noteRun = new TrText(a);
        noteRun.setText("Notes stay for this run only.");
        noteRun.setTextColor(Look.QUIET);
        noteRun.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        addressContent.addView(noteRun, space(14 * dp));
        addressScroll.setVisibility(GONE);
        pagesHost.addView(addressScroll, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        TextWatcher tw = new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override public void afterTextChanged(Editable s) { updateSearchEnabled(); }
        };
        value.addTextChangedListener(tw);
        value2.addTextChangedListener(tw);

        paintType();
        paintSearch();
        paintPage();
        setVisibility(GONE);
    }

    /** The row a game menu opens: the game menu closes first, then this page slides in from the left, the game menu's width */
    public void open(boolean pad) {
        if (open) return;
        if (!available()) {
            say("The trainer is not in this build.");
            return;
        }
        open = true;
        showPage(0, false);
        setVisibility(VISIBLE);
        bringToFront();
        int w = width();
        sheet.setTranslationX(-w);
        scrim.setAlpha(0f);
        sheet.animate().translationX(0).setDuration(Look.OPEN_MS).setInterpolator(Look.OUT).withLayer().start();
        scrim.animate().alpha(1f).setDuration(Look.OPEN_MS).setInterpolator(Look.OUT).start();
        refreshNow();
        if (pad) post(() -> { if (open) searchBtn.requestFocus(); });
    }

    public void close() {
        if (!open) return;
        open = false;
        try { Native.trainerCancel(TrainerScan.run()); } catch (Throwable ignored) {}
        ui.removeCallbacks(poll);
        clearFocus();
        int w = width();
        sheet.animate().translationX(-w).setDuration(Look.CLOSE_MS).setInterpolator(Look.IN).withLayer()
                .withEndAction(() -> { if (!open) setVisibility(GONE); }).start();
        scrim.animate().alpha(0f).setDuration(Look.CLOSE_MS).setInterpolator(Look.IN).start();
    }

    /** B, Back or the header's arrow: the addresses page goes back to the search page, the search page closes the Trainer */
    public void back() {
        if (currentPage == 1) showPage(0, true);
        else close();
    }

    public boolean isOpen() { return open; }

    private int width() { return widthPx; }

    /** A new width (the screen's size changed: InGamePanel.menuWidth), as the game menu's */
    public void width(int px) {
        if (px <= 0 || px == widthPx) return;
        widthPx = px;
        ViewGroup.LayoutParams lp = sheet.getLayoutParams();
        lp.width = px;
        sheet.setLayoutParams(lp);
        if (!open) sheet.setTranslationX(-px);
    }

    // ---- The two pages: the search and the addresses, a left or right swipe or the Address table chip ----

    private void showPage(int to, boolean animate) {
        if (to != 0 && to != 1) return;
        View from = currentPage == 0 ? searchScroll : addressScroll;
        View toView = to == 0 ? searchScroll : addressScroll;
        if (to == currentPage) {
            from.setVisibility(View.VISIBLE);
            from.setTranslationX(0f);
            paintPage();
            return;
        }
        searchScroll.animate().cancel();
        addressScroll.animate().cancel();
        toView.setVisibility(View.VISIBLE);
        int w = pagesHost.getWidth();
        if (w <= 0) w = widthPx;
        if (!animate) {
            from.setVisibility(View.GONE);
            from.setTranslationX(0f);
            toView.setTranslationX(0f);
            currentPage = to;
            paintPage();
            return;
        }
        float dir = to > currentPage ? 1f : -1f;
        toView.setTranslationX(dir * w);
        from.animate().translationX(-dir * w).setDuration(PAGE_MS).setInterpolator(Look.OUT)
                .withEndAction(() -> { if (currentPage == to) { from.setVisibility(View.GONE); from.setTranslationX(0f); } }).start();
        toView.animate().translationX(0f).setDuration(PAGE_MS).setInterpolator(Look.OUT).start();
        currentPage = to;
        paintPage();
    }

    private void paintPage() {
        boolean addresses = currentPage == 1;
        title.setText(addresses ? "Address table" : "Trainer");
        typeBtn.setVisibility(addresses ? GONE : VISIBLE);
        addressesBtn.setVisibility(addresses ? GONE : VISIBLE);
        paintSearch();
    }

    @Override public boolean onInterceptTouchEvent(MotionEvent ev) {
        if (!open) return false;
        switch (ev.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downX = ev.getRawX(); downY = ev.getRawY(); swiping = false;
                break;
            case MotionEvent.ACTION_MOVE: {
                float dx = ev.getRawX() - downX, dy = ev.getRawY() - downY;
                if (!swiping && Math.abs(dx) > Look.dp(a, 24) && Math.abs(dx) > Math.abs(dy) * 1.5f) { swiping = true; return true; }
                break;
            }
            default:
                swiping = false;
                break;
        }
        return false;
    }

    @Override public boolean onTouchEvent(MotionEvent ev) {
        if (!open || !swiping) return super.onTouchEvent(ev);
        switch (ev.getActionMasked()) {
            case MotionEvent.ACTION_UP: {
                float dx = ev.getRawX() - downX;
                int threshold = Look.dp(a, 56);
                if (dx < -threshold && currentPage == 0) showPage(1, true);
                else if (dx > threshold && currentPage == 1) showPage(0, true);
                swiping = false;
                return true;
            }
            case MotionEvent.ACTION_CANCEL:
                swiping = false;
                return true;
            default:
                return true;
        }
    }

    // ---- The controller: D-pad or stick moves the focus, A presses, B or Back goes back ----

    /** InGamePanel.menuKey while this page is open: true when taken (every gamepad key is: the game gets none) */
    public boolean padKey(KeyEvent e, int confirm, int back) {
        int k = e.getKeyCode();
        boolean down = e.getAction() == KeyEvent.ACTION_DOWN;
        if (k == back || k == KeyEvent.KEYCODE_BACK) { if (down && e.getRepeatCount() == 0) back(); return true; }
        if (k == confirm) { if (down && e.getRepeatCount() == 0) tapFocused(); return true; }
        int code = dpad(k);
        if (code != 0) { if (down) sendKey(code); return true; }
        return true;
    }

    /** InGamePanel.menuMotion while this page is open: the left stick moves the focus a step at a time; true (the game gets none) */
    public boolean padMotion(MotionEvent e) {
        if (e.getAction() != MotionEvent.ACTION_MOVE) return true;
        float x = e.getAxisValue(MotionEvent.AXIS_X), y = e.getAxisValue(MotionEvent.AXIS_Y);
        if (Math.abs(x) < 0.6f && Math.abs(y) < 0.6f) return true;
        long now = SystemClock.uptimeMillis();
        if (now - lastStick < 220) return true;
        lastStick = now;
        sendKey(Math.abs(x) > Math.abs(y) ? (x > 0 ? KeyEvent.KEYCODE_DPAD_RIGHT : KeyEvent.KEYCODE_DPAD_LEFT)
                                          : (y > 0 ? KeyEvent.KEYCODE_DPAD_DOWN : KeyEvent.KEYCODE_DPAD_UP));
        return true;
    }

    private static int dpad(int k) {
        switch (k) {
            case KeyEvent.KEYCODE_DPAD_UP: return KeyEvent.KEYCODE_DPAD_UP;
            case KeyEvent.KEYCODE_DPAD_DOWN: return KeyEvent.KEYCODE_DPAD_DOWN;
            case KeyEvent.KEYCODE_DPAD_LEFT: return KeyEvent.KEYCODE_DPAD_LEFT;
            case KeyEvent.KEYCODE_DPAD_RIGHT: return KeyEvent.KEYCODE_DPAD_RIGHT;
            default: return 0;
        }
    }

    private void sendKey(int code) {
        long now = SystemClock.uptimeMillis();
        dispatchKeyEvent(new KeyEvent(now, now, KeyEvent.ACTION_DOWN, code, 0));
        dispatchKeyEvent(new KeyEvent(now, now, KeyEvent.ACTION_UP, code, 0));
    }

    private void tapFocused() {
        View f = findFocus();
        if (f == null) { searchBtn.requestFocus(); return; }
        if (f instanceof CheckBox) ((CheckBox) f).toggle();
        else if (f.isClickable()) f.performClick();
    }

    // ---- The search ----

    private void search() {
        if (TrainerScan.busy()) { say("A search is still running."); return; }
        if (searched) {
            String v2 = value2.getText().toString().trim();
            if (v2.isEmpty()) { say("Enter the value after the change."); return; }
            int r;
            try { r = Native.trainerRefine(0, v2, ""); }
            catch (Throwable e) { say("The trainer is not in this build."); return; }
            if (r < 0) { say(String.format(Tr.t("Check the value for %s."), scanType)); return; }
            forceRows();
            refreshNow();
            return;
        }
        String t = TYPES[selectedType];
        String v1 = value.getText().toString().trim();
        if (v1.isEmpty()) return;
        int run;
        try { run = Native.trainerStart(t, 0, v1, ""); }
        catch (Throwable e) { say("The trainer is not in this build."); return; }
        if (run <= 0) { say(String.format(Tr.t("Check the value for %s."), t)); return; }
        scanType = t;
        forceRows();
        searched = true;
        scanning = true;
        paintSearch();
        TrainerScan.start(run);
        refreshNow();
    }

    private void refine(int mode) {
        try {
            if (Native.trainerRefine(mode, "", "") >= 0) forceRows();
        } catch (Throwable ignored) {}
        refreshNow();
    }

    /** Clear: forget the candidates and both fields, and start over from the first value */
    private void clearAll() {
        try { Native.trainerClearResults(); } catch (Throwable ignored) {}
        searched = false;
        scanning = false;
        value.setText("");
        value2.setText("");
        forceRows();
        paintSearch();
        refreshNow();
    }

    private void updateSearchEnabled() {
        boolean text = searched ? !value2.getText().toString().trim().isEmpty() : !value.getText().toString().trim().isEmpty();
        boolean ok = !scanning && text;
        searchBtn.setEnabled(ok);
        searchBtn.setTextColor(ok ? Look.YELLOW : Look.QUIET);
        searchBtn.setBackground(Look.round(ok ? Look.PEANUT : Look.ROW, 10 * Look.dp(a, 1)));
        boolean canClear = searched || !value.getText().toString().trim().isEmpty() || !value2.getText().toString().trim().isEmpty();
        clearBtn.setEnabled(canClear);
        clearBtn.setTextColor(canClear ? Look.TEXT : Look.QUIET);
    }

    /** The search button and the fields' roles: before the first search the value, after it the value after the change */
    private void paintSearch() {
        searchBtn.setText(searched ? "Search again" : "Search");
        value.setEnabled(!searched);
        value2.setEnabled(searched);
        typeBtn.setEnabled(!searched);
        typeBtn.setAlpha(searched ? 0.5f : 1f);
        updateSearchEnabled();
    }

    private void forceRows() { shownHits = -1; }
    private void forceWatched() { shownFrozen = -1; }

    // ---- The type: a chip beside the title that opens a dropdown ----

    private void typeMenu() {
        if (searched) return;
        PopupMenu pm = new PopupMenu(a, typeBtn);
        Menu menu = pm.getMenu();
        for (int i = 0; i < TYPES.length; i++) {
            MenuItem it = menu.add(Menu.NONE, i, i, TYPES[i]);
            it.setCheckable(true);
            it.setChecked(i == selectedType);
        }
        pm.setOnMenuItemClickListener(it -> { selectedType = it.getItemId(); paintType(); return true; });
        pm.show();
    }

    private void paintType() {
        typeBtn.setText(TYPES[selectedType] + "  ▾");
        typeBtn.setContentDescription(Tr.t("Type") + " " + TYPES[selectedType]);
    }

    // ---- Polling the host ----

    private void refreshNow() {
        ui.removeCallbacks(poll);
        if (open) ui.post(poll);
    }

    private void poll() {
        if (!open) return;
        String state = "idle";
        long scanned = 0, total = 0;
        int hits = 0;
        try {
            String line = text(Native.trainerStatus());
            String[] f = line.trim().split("\t", -1);
            if (f.length >= 6) { state = f[0]; scanned = num(f[1]); total = num(f[2]); hits = (int) num(f[3]); }
        } catch (Throwable e) {
            state = "error";
        }
        scanning = "scanning".equals(state);
        paintSearch();
        cancelBtn.setVisibility(scanning ? VISIBLE : GONE);
        for (Button b : refine) b.setEnabled(!scanning && hits > 0);
        if (scanning) {
            int pct = total > 0 ? (int) Math.min(100, scanned * 100 / total) : 0;
            status.setText(String.format(Locale.US, Tr.t("Searching: %s of %s - %s found"), pct + "%", mb(total),
                                         String.format(Locale.US, "%,d", hits)));
        } else if ("cancelled".equals(state)) {
            status.setText(String.format(Locale.US, Tr.t("Stopped: %s found"), String.format(Locale.US, "%,d", hits)));
        } else if ("error".equals(state)) {
            status.setText(Tr.t("The trainer could not search."));
        } else if ("done".equals(state)) {
            if (total == 0) status.setText(Tr.t("No game memory to search yet."));
            else if (hits >= 200000) status.setText(Tr.t("Too many results: narrow the value."));
            else if (hits == 0) status.setText(Tr.t("Nothing found."));
            else status.setText(String.format(Locale.US, Tr.t("%s found"), String.format(Locale.US, "%,d", hits)));
        } else {
            status.setText(Tr.t("Type a value the game shows, then Search."));
        }
        status.setTextColor("error".equals(state) ? Look.BAD : Look.QUIET);

        // The candidates: rebuild the list only when its count changed, else update the values in place
        List<String[]> lines = rows(hits > 0);
        if (hits == 0) {
            if (!rows.isEmpty() || resultsBox.getChildCount() > 0) { rows.clear(); resultsBox.removeAllViews(); }
            shownHits = 0;
        } else if (shownHits != hits || rows.size() != lines.size()) {
            buildResults(lines);
            shownHits = hits;
        } else {
            updateResults(lines);
        }

        // The addresses
        List<String[]> w = watched();
        if (shownFrozen != w.size() || watched.size() != w.size()) {
            buildWatched(w);
            shownFrozen = w.size();
        } else {
            updateWatched(w);
        }
        frozenLabel.setText(w.isEmpty() ? Tr.t("Watched addresses") : String.format(Locale.US, Tr.t("Watched addresses: %s"), w.size()));

        ui.removeCallbacks(poll);
        if (open) ui.postDelayed(poll, scanning ? 250 : 500);
    }

    private List<String[]> rows(boolean any) {
        List<String[]> out = new ArrayList<>();
        if (!any) return out;
        String t;
        try { t = text(Native.trainerRows(0, RESULT_ROWS)); } catch (Throwable e) { return out; }
        for (String line : t.split("\n")) {
            if (line.isEmpty()) continue;
            String[] f = line.split("\t", -1);
            if (f.length >= 5) out.add(f);
        }
        return out;
    }

    private List<String[]> watched() {
        List<String[]> out = new ArrayList<>();
        String t;
        try { t = text(Native.trainerFrozen()); } catch (Throwable e) { return out; }
        for (String line : t.split("\n")) {
            if (line.isEmpty()) continue;
            String[] f = line.split("\t", -1);
            if (f.length >= 6) out.add(f);
        }
        return out;
    }

    private void buildResults(List<String[]> lines) {
        rows.clear();
        resultsBox.removeAllViews();
        for (String[] f : lines) {
            Row r = row(f[0], f[1], f[2], "1".equals(f[3]), f.length >= 6 ? f[5] : "", false);
            r.type = scanType;
            resultsBox.addView(r.view);
            rows.add(r);
        }
    }

    private void updateResults(List<String[]> lines) {
        for (int i = 0; i < rows.size() && i < lines.size(); i++) {
            Row r = rows.get(i);
            String[] f = lines.get(i);
            r.value.setText(f[2]);
            boolean fz = "1".equals(f[3]);
            r.value.setTextColor(fz ? Look.YELLOW : Look.QUIET);
            r.lock.setVisibility(fz ? VISIBLE : GONE);
            if (f.length >= 6) r.note = f[5];
        }
    }

    private void buildWatched(List<String[]> lines) {
        watched.clear();
        frozenBox.removeAllViews();
        for (String[] f : lines) {
            Row r = row(f[0], f[1], f[3], "1".equals(f[4]), f[5], true);
            r.type = f[2];
            frozenBox.addView(r.view);
            watched.add(r);
        }
    }

    private void updateWatched(List<String[]> lines) {
        for (int i = 0; i < watched.size() && i < lines.size(); i++) {
            Row r = watched.get(i);
            String[] f = lines.get(i);
            r.value.setText(f[3]);
            boolean fz = "1".equals(f[4]);
            r.value.setTextColor(fz ? Look.YELLOW : Look.QUIET);
            r.lock.setVisibility(fz ? VISIBLE : GONE);
            r.note = f[5];
            if (r.noteView != null) {
                r.noteView.setText(r.note);
                r.noteView.setVisibility(r.note.isEmpty() ? GONE : VISIBLE);
            }
        }
    }

    // ---- One row of a result or a watched address ----

    private Row row(String addr, String name, String valueText, boolean frozen, String note, boolean watchedRow) {
        int dp = Look.dp(a, 1);
        Row r = new Row();
        r.addr = addr;
        r.note = note == null ? "" : note;
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER_VERTICAL);
        box.setPadding(8 * dp, 7 * dp, 6 * dp, 7 * dp);
        box.setMinimumHeight(Look.dp(a, 42));
        box.setBackground(Look.round(Look.ROW, 6 * dp));
        LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        bl.bottomMargin = 3 * dp;
        box.setLayoutParams(bl);
        box.setFocusable(true);
        box.setClickable(true);
        box.setContentDescription(name + " " + valueText);
        box.setOnClickListener(v -> modifyDialog(r.addr, name, r.type, r.value.getText().toString(), r.note, frozen));
        LinearLayout top = new LinearLayout(a);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        r.lock = new TrImage(a);
        r.lock.setImageResource(R.drawable.ic_lock);
        r.lock.setImageTintList(ColorStateList.valueOf(Look.YELLOW));
        r.lock.setContentDescription(Tr.t("Freeze"));
        r.lock.setVisibility(frozen ? VISIBLE : GONE);
        int ls = Look.dp(a, 16);
        LinearLayout.LayoutParams ll = new LinearLayout.LayoutParams(ls, ls);
        ll.rightMargin = 4 * dp;
        top.addView(r.lock, ll);
        TrText n = new TrText(a);
        n.setText(name);
        n.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        n.setTextColor(Look.TEXT);
        n.setSingleLine(true);
        top.addView(n, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 3));
        r.value = new TrText(a);
        r.value.setText(valueText);
        r.value.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        r.value.setTextColor(frozen ? Look.YELLOW : Look.QUIET);
        r.value.setGravity(Gravity.END);
        r.value.setSingleLine(true);
        top.addView(r.value, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 2));
        box.addView(top);
        if (watchedRow) {
            r.noteView = new TrText(a);
            r.noteView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
            r.noteView.setTextColor(Look.QUIET);
            r.noteView.setMaxLines(2);
            r.noteView.setEllipsize(TextUtils.TruncateAt.END);
            r.noteView.setText(r.note);
            r.noteView.setVisibility(r.note.isEmpty() ? GONE : VISIBLE);
            box.addView(r.noteView);
        }
        r.view = box;
        return r;
    }

    // ---- Writing, watching and notes ----

    /** A row's dialog: its value, its address, its note and its freeze, in one place */
    private void modifyDialog(String addr, String name, String type, String now, String note, boolean frozen) {
        int dp = Look.dp(a, 1);
        Sheet db = new Sheet(a);
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        TrEdit e = edit("Value");
        numberInput(e);
        e.setText(now);
        e.setSelection(0, e.getText().length());
        box.addView(e);
        TrText label = new TrText(a);
        label.setText(name + " (" + type + ")");
        label.setTextColor(Look.QUIET);
        LinearLayout.LayoutParams ll = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ll.topMargin = 6 * dp;
        box.addView(label, ll);
        TrEdit nt = edit("Note (optional)");
        nt.setText(note == null ? "" : note);
        LinearLayout.LayoutParams nl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        nl.topMargin = 12 * dp;
        box.addView(nt, nl);
        TrCheck freeze = new TrCheck(a);
        freeze.setText("Freeze");
        freeze.setTextColor(Look.TEXT);
        freeze.setChecked(frozen);
        LinearLayout.LayoutParams fl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        fl.topMargin = 8 * dp;
        fl.gravity = Gravity.START;
        box.addView(freeze, fl);
        AlertDialog d = db.setTitle("Write a value").setView(box)
                .setPositiveButton("Write", (x, which) -> {
                    int rc = -1;
                    try { rc = Native.trainerWrite(addr, type, e.getText().toString()); } catch (Throwable ignored) {}
                    if (rc != 0) say("Could not write that value.");
                    else {
                        int nr = -1;
                        try { nr = Native.trainerNote(addr, type, nt.getText().toString().trim()); } catch (Throwable ignored) {}
                        if (nr != 0) say("Could not save that note.");
                        int fr = -1;
                        try { fr = Native.trainerFreeze(addr, type, freeze.isChecked()); } catch (Throwable ignored) {}
                        if (fr != 0) say("Could not change the freeze.");
                    }
                    forceWatched();
                    forceRows();
                    refreshNow();
                }).setNegativeButton("Cancel", null).show();
        Window w = d.getWindow();
        if (w != null) {   // at the screen's left edge, the side menu's width
            WindowManager.LayoutParams lp = w.getAttributes();
            lp.width = widthPx;
            lp.height = WindowManager.LayoutParams.WRAP_CONTENT;
            lp.gravity = Gravity.START | Gravity.CENTER_VERTICAL;
            lp.x = 0;
            lp.horizontalMargin = 0;
            w.setAttributes(lp);
        }
        e.requestFocus();
    }

    private void addDialog() {
        Sheet db = new Sheet(a);
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        TrText label = new TrText(a);
        label.setText(String.format(Tr.t("Type: %s. Address: 0x<hex>, main+<offset> or heap+<offset>"), TYPES[selectedType]));
        label.setTextColor(Look.QUIET);
        box.addView(label);
        TrEdit addr = edit("0x<hex> / main+<offset> / heap+<offset>");
        box.addView(addr);
        TrEdit val = edit("Value (empty: the value now)");
        box.addView(val);
        TrEdit nt = edit("Note (optional)");
        box.addView(nt);
        AlertDialog d = db.setTitle("Watch an address").setView(box)
                .setPositiveButton("Add", (x, w) -> {
                    int rc = -1;
                    try { rc = Native.trainerAdd(addr.getText().toString(), TYPES[selectedType], val.getText().toString()); } catch (Throwable ignored) {}
                    if (rc != 0) say("That address is not in the game's data or heap.");
                    else {
                        String text = nt.getText().toString().trim();
                        if (!text.isEmpty()) {
                            int nr = -1;
                            try { nr = Native.trainerNote(addr.getText().toString(), TYPES[selectedType], text); } catch (Throwable ignored) {}
                            if (nr != 0) say("Could not save that note.");
                        }
                    }
                    forceWatched();
                    refreshNow();
                }).setNegativeButton("Cancel", null).create();
        d.show();
        addr.requestFocus();
    }

    // ---- Small builders ----

    private TrEdit edit(String hint) {
        int dp = Look.dp(a, 1);
        TrEdit e = new TrEdit(a);
        e.hint(hint);
        e.setSingleLine(true);
        e.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        e.setTextColor(Look.TEXT);
        e.setHintTextColor(Look.QUIET);
        e.setBackground(Look.round(Look.ROW, 6 * dp));
        e.setPadding(8 * dp, 6 * dp, 8 * dp, 6 * dp);
        return e;
    }

    /** Digits, a minus sign and a decimal point, so the keyboard opens numeric */
    private static void numberInput(TrEdit e) {
        e.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL | InputType.TYPE_NUMBER_FLAG_SIGNED);
    }

    private Button button(String text, int size) {
        int dp = Look.dp(a, 1);
        Button b = new TrButton(a);
        b.setText(text);
        b.setAllCaps(false);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, size);
        b.setTextColor(Look.YELLOW);
        b.setBackground(Look.round(Look.PEANUT, 10 * dp));
        b.setMinHeight(0);
        b.setPadding(10 * dp, 8 * dp, 10 * dp, 8 * dp);
        return b;
    }

    private Button smallButton(String text) {
        int dp = Look.dp(a, 1);
        Button b = new TrButton(a);
        b.setText(text);
        b.setAllCaps(false);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        b.setTextColor(Look.TEXT);
        b.setBackground(Look.round(Look.ROW, 6 * dp));
        b.setMinWidth(0);
        b.setMinHeight(0);
        b.setPadding(7 * dp, 3 * dp, 7 * dp, 3 * dp);
        return b;
    }

    private TextView label(String text, int size, int color) {
        TrText t = new TrText(a);
        t.setText(text);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, size);
        t.setTextColor(color);
        return t;
    }

    private static LinearLayout.LayoutParams space(int dp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp;
        return lp;
    }

    private void say(String text) {
        Toasts.makeText(a, Tr.t(text), Toast.LENGTH_SHORT).show();
    }

    private static String text(byte[] b) { return b == null ? "" : new String(b, StandardCharsets.UTF_8); }
    private static long num(String s) { try { return Long.parseLong(s.trim()); } catch (RuntimeException e) { return 0; } }
    private static String mb(long bytes) { return String.format(Locale.US, "%.0f MB", bytes / 1048576.0); }
}