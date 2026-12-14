package dev.nxnative.android;

import android.app.Activity;
import android.app.AlertDialog;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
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
 * PEANUTS: the in-game Trainer's page (the game menu's Trainer row, under Quick menu): a full-height sheet that slides in from the left over the game,
 * which keeps running behind it. It searches the game's own data and heap for a value, narrows the candidates, writes one and keeps addresses frozen.
 * The host does the memory work (dm/peanuts/peanuts_trainer.c, Native.trainer*); this class builds the rows, steps the search on TrainerScan and polls the
 * host four times a second. Opened with the controller: D-pad or left stick moves the focus, A presses, B or Back closes it.
 */
public final class TrainerPanel extends FrameLayout {
    private static final String[] TYPES = {"u32", "s32", "f32", "u64", "s64", "f64", "u16", "s16", "u8", "s8"};
    private static final int PER_PAGE = 10;

    private final Activity a;
    private final View scrim;
    private final LinearLayout sheet, content;
    private final TextView status, hitsLabel, pageLabel, frozenLabel;
    private final LinearLayout resultsBox, frozenBox;
    private final Button searchBtn, cancelBtn, prevBtn, nextBtn, clearBtn, addBtn, unfreezeBtn;
    private final Button[] types = new Button[TYPES.length];
    private final Button[] refine = new Button[4];
    private int selectedType = 0;   // u32, the common one first
    private TrEdit value, value2;
    private String scanType = TYPES[selectedType];
    private int page;
    private boolean open;
    private int shownHits = -1, shownPage = -1, shownFrozen = -1;
    private final List<Row> rows = new ArrayList<>();
    private final List<Row> watched = new ArrayList<>();
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final Runnable poll = this::poll;
    private long lastStick;

    private static final class Row {
        String addr, type;
        TextView value;
        CheckBox check;
        View view;
        boolean busy;
    }

    /** The host has the trainer (this build's host always does; a launcher compiled against one without it hides the page's work) */
    public static boolean available() {
        try { return Native.trainerAvailable() == 1; } catch (Throwable e) { return false; }
    }

    public TrainerPanel(Activity activity) {
        super(activity);
        a = activity;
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
        addView(sheet, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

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
        back.setOnClickListener(v -> close());
        head.addView(back, new LinearLayout.LayoutParams(36 * dp, 32 * dp));
        TrText title = new TrText(a);
        title.setText("Trainer");
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        title.setTextColor(Look.TEXT);
        title.setTypeface(android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL));
        title.setPadding(12 * dp, 0, 0, 0);
        head.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        sheet.addView(head);

        ScrollView scroll = new ScrollView(a);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setVerticalFadingEdgeEnabled(true);
        scroll.setFadingEdgeLength(20 * dp);
        content = new LinearLayout(a);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(0, 10 * dp, 0, 10 * dp);
        scroll.addView(content);
        sheet.addView(scroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));

        // The type: five a row, the chosen one in the peanut brown
        content.addView(heading("Find a value"));
        LinearLayout row1 = new LinearLayout(a), row2 = new LinearLayout(a);
        row1.setOrientation(LinearLayout.HORIZONTAL); row2.setOrientation(LinearLayout.HORIZONTAL);
        for (int i = 0; i < TYPES.length; i++) {
            final int at = i;
            Button b = new TrButton(a);
            b.setText(TYPES[i]);
            b.setAllCaps(false);
            b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
            b.setMinHeight(0); b.setMinWidth(0);
            b.setPadding(2 * dp, 6 * dp, 2 * dp, 6 * dp);
            b.setOnClickListener(v -> selectType(at));
            types[i] = b;
            (i < 5 ? row1 : row2).addView(b, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        }
        content.addView(row1);
        content.addView(row2);
        paintTypes();

        LinearLayout values = new LinearLayout(a);
        values.setOrientation(LinearLayout.HORIZONTAL);
        value = edit("Value");
        value2 = edit("To (range, optional)");
        LinearLayout.LayoutParams vl = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
        vl.rightMargin = 6 * dp;
        values.addView(value, vl);
        values.addView(value2, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        content.addView(values, space(6 * dp));

        searchBtn = button("Search", 15);
        searchBtn.setOnClickListener(v -> search());
        content.addView(searchBtn, space(8 * dp));

        TrText refineNote = new TrText(a);
        refineNote.setText("After a search, keep only the values that changed, stayed, rose or fell.");
        refineNote.setTextColor(Look.QUIET);
        refineNote.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        content.addView(refineNote, space(8 * dp));
        LinearLayout refines = new LinearLayout(a);
        refines.setOrientation(LinearLayout.HORIZONTAL);
        String[] names = {"Changed", "Unchanged", "Increased", "Decreased"};
        for (int i = 0; i < refine.length; i++) {
            final int mode = i + 2;   // Changed..Decreased
            Button b = smallButton(names[i]);
            b.setOnClickListener(v -> refine(mode));
            refine[i] = b;
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
            if (i < refine.length - 1) lp.rightMargin = 4 * dp;
            refines.addView(b, lp);
        }
        content.addView(refines);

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

        LinearLayout resultsHead = new LinearLayout(a);
        resultsHead.setOrientation(LinearLayout.HORIZONTAL);
        resultsHead.setGravity(Gravity.CENTER_VERTICAL);
        hitsLabel = label("Results", 15, Look.TAN);
        hitsLabel.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        resultsHead.addView(hitsLabel, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        clearBtn = smallButton("Clear");
        clearBtn.setOnClickListener(v -> {
            try { Native.trainerClearResults(); } catch (Throwable ignored) {}
            page = 0; forceRows(); refreshNow();
        });
        resultsHead.addView(clearBtn);
        prevBtn = smallButton("‹");
        prevBtn.setOnClickListener(v -> { if (page > 0) { page--; forceRows(); refreshNow(); } });
        resultsHead.addView(prevBtn);
        pageLabel = label("", 12, Look.QUIET);
        pageLabel.setMinWidth(48 * dp);
        resultsHead.addView(pageLabel);
        nextBtn = smallButton("›");
        nextBtn.setOnClickListener(v -> { page++; forceRows(); refreshNow(); });
        resultsHead.addView(nextBtn);
        content.addView(resultsHead, space(12 * dp));
        resultsBox = new LinearLayout(a);
        resultsBox.setOrientation(LinearLayout.VERTICAL);
        content.addView(resultsBox);

        LinearLayout watchedHead = new LinearLayout(a);
        watchedHead.setOrientation(LinearLayout.HORIZONTAL);
        watchedHead.setGravity(Gravity.CENTER_VERTICAL);
        frozenLabel = label("Watched addresses", 15, Look.TAN);
        frozenLabel.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        watchedHead.addView(frozenLabel, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        addBtn = smallButton("Add address");
        addBtn.setOnClickListener(v -> addDialog());
        watchedHead.addView(addBtn);
        unfreezeBtn = smallButton("Unfreeze all");
        unfreezeBtn.setOnClickListener(v -> {
            try { Native.trainerUnfreezeAll(); } catch (Throwable ignored) {}
            forceWatched(); refreshNow();
        });
        watchedHead.addView(unfreezeBtn);
        content.addView(watchedHead, space(14 * dp));
        frozenBox = new LinearLayout(a);
        frozenBox.setOrientation(LinearLayout.VERTICAL);
        content.addView(frozenBox);

        TrText note = new TrText(a);
        note.setText("Only the game's data and heap are searched or written: its code and the app's own memory are never touched. A frozen value is written after each shown frame.");
        note.setTextColor(Look.QUIET);
        note.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        content.addView(note, space(14 * dp));

        setVisibility(GONE);
    }

    /** The row a game menu opens: the game menu closes first, then this page slides in from the left */
    public void open(boolean pad) {
        if (open) return;
        if (!available()) {
            say("The trainer is not in this build.");
            return;
        }
        open = true;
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

    public boolean isOpen() { return open; }

    private int width() {
        int w = sheet.getWidth();
        return w > 0 ? w : a.getResources().getDisplayMetrics().widthPixels;
    }

    // ---- The controller: D-pad or stick moves the focus, A presses, B or Back closes ----

    /** InGamePanel.menuKey while this page is open: true when taken (every gamepad key is: the game gets none) */
    public boolean padKey(KeyEvent e, int confirm, int back) {
        int k = e.getKeyCode();
        boolean down = e.getAction() == KeyEvent.ACTION_DOWN;
        if (k == back || k == KeyEvent.KEYCODE_BACK) { if (down && e.getRepeatCount() == 0) close(); return true; }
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
        String t = TYPES[selectedType];
        String v1 = value.getText().toString().trim(), v2 = value2.getText().toString().trim();
        int mode = v2.isEmpty() ? 0 : 1;
        int run;
        try { run = Native.trainerStart(t, mode, v1, v2); }
        catch (Throwable e) { say("The trainer is not in this build."); return; }
        if (run <= 0) { say(String.format(Tr.t("Check the value for %s."), t)); return; }
        scanType = t;
        page = 0;
        forceRows();
        TrainerScan.start(run);
        refreshNow();
    }

    private void refine(int mode) {
        try {
            if (Native.trainerRefine(mode, "", "") >= 0) { page = 0; forceRows(); }
        } catch (Throwable ignored) {}
        refreshNow();
    }

    private void forceRows() { shownHits = -1; shownPage = -1; }
    private void forceWatched() { shownFrozen = -1; }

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
        boolean scanning = "scanning".equals(state);
        searchBtn.setEnabled(!scanning);
        cancelBtn.setVisibility(scanning ? VISIBLE : GONE);
        for (Button b : refine) b.setEnabled(!scanning && hits > 0);
        clearBtn.setEnabled(hits > 0);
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

        int pages = Math.max(1, (hits + PER_PAGE - 1) / PER_PAGE);
        if (page >= pages) page = pages - 1;
        if (page < 0) page = 0;
        pageLabel.setText(String.format(Locale.US, "%d / %d", page + 1, pages));
        prevBtn.setEnabled(page > 0);
        nextBtn.setEnabled(page + 1 < pages);

        // The candidates: rebuild the page only when its count or number changed, else update the values in place
        List<String[]> lines = rows(hits > 0);
        if (hits == 0) {
            if (!rows.isEmpty() || resultsBox.getChildCount() > 0) { rows.clear(); resultsBox.removeAllViews(); }
            shownHits = 0; shownPage = page;
        } else if (shownHits != hits || shownPage != page || rows.size() != lines.size()) {
            buildResults(lines);
            shownHits = hits; shownPage = page;
        } else {
            updateResults(lines);
        }
        hitsLabel.setText(hits == 0 ? Tr.t("Results: none yet") : String.format(Locale.US, Tr.t("Results: %s"), String.format(Locale.US, "%,d", hits)));

        // The watched addresses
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
        try { t = text(Native.trainerRows(page, PER_PAGE)); } catch (Throwable e) { return out; }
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
            if (f.length >= 5) out.add(f);
        }
        return out;
    }

    private void buildResults(List<String[]> lines) {
        rows.clear();
        resultsBox.removeAllViews();
        for (String[] f : lines) {
            Row r = row(f[0], f[1], f[2], "1".equals(f[3]));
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
            if (r.check.isChecked() != fz) { r.busy = true; r.check.setChecked(fz); r.busy = false; }
            r.check.setTextColor(fz ? Look.YELLOW : Look.QUIET);
        }
    }

    private void buildWatched(List<String[]> lines) {
        watched.clear();
        frozenBox.removeAllViews();
        for (String[] f : lines) {
            Row r = row(f[0], f[1], f[3], "1".equals(f[4]));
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
            if (r.check.isChecked() != fz) { r.busy = true; r.check.setChecked(fz); r.busy = false; }
            r.check.setTextColor(fz ? Look.YELLOW : Look.QUIET);
        }
    }

    // ---- One row of results or watched addresses ----

    private Row row(String addr, String name, String valueText, boolean frozen) {
        int dp = Look.dp(a, 1);
        Row r = new Row();
        r.addr = addr;
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.HORIZONTAL);
        box.setGravity(Gravity.CENTER_VERTICAL);
        box.setPadding(8 * dp, 2 * dp, 4 * dp, 2 * dp);
        box.setBackground(Look.round(Look.ROW, 6 * dp));
        LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        bl.bottomMargin = 3 * dp;
        box.setLayoutParams(bl);
        TrText n = new TrText(a);
        n.setText(name);
        n.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        n.setTextColor(Look.TEXT);
        n.setSingleLine(true);
        box.addView(n, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 3));
        r.value = new TrText(a);
        r.value.setText(valueText);
        r.value.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        r.value.setTextColor(frozen ? Look.YELLOW : Look.QUIET);
        r.value.setGravity(Gravity.END);
        r.value.setSingleLine(true);
        box.addView(r.value, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 2));
        r.check = new TrCheck(a);
        r.check.setText("Freeze");
        r.check.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        r.check.setTextColor(frozen ? Look.YELLOW : Look.QUIET);
        r.check.setPadding(4 * dp, 0, 2 * dp, 0);
        r.busy = true;
        r.check.setChecked(frozen);
        r.busy = false;
        r.check.setOnCheckedChangeListener((v, has) -> {
            if (r.busy) return;
            int rc = -1;
            try { rc = Native.trainerFreeze(r.addr, r.type, has); } catch (Throwable ignored) {}
            if (rc != 0) {
                r.busy = true; r.check.setChecked(!has); r.busy = false;
                say("Could not change that address.");
            }
            forceWatched();
            refreshNow();
        });
        box.addView(r.check);
        Button write = smallButton("Write");
        write.setOnClickListener(v -> writeDialog(r.addr, name, r.type, r.value.getText().toString()));
        box.addView(write);
        r.view = box;
        return r;
    }

    // ---- Writing and watching an address ----

    private void writeDialog(String addr, String name, String type, String now) {
        Sheet db = new Sheet(a);
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        TrText label = new TrText(a);
        label.setText(name + " (" + type + ")");
        label.setTextColor(Look.QUIET);
        box.addView(label);
        TrEdit e = edit("Value");
        e.setText(now);
        e.setSelection(0, e.getText().length());
        box.addView(e);
        AlertDialog d = db.setTitle("Write a value").setView(box)
                .setPositiveButton("Write", (x, w) -> {
                    int rc = -1;
                    try { rc = Native.trainerWrite(addr, type, e.getText().toString()); } catch (Throwable ignored) {}
                    if (rc != 0) say("Could not write that value.");
                    refreshNow();
                }).setNegativeButton("Cancel", null).create();
        d.show();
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
        AlertDialog d = db.setTitle("Watch an address").setView(box)
                .setPositiveButton("Add", (x, w) -> {
                    int rc = -1;
                    try { rc = Native.trainerAdd(addr.getText().toString(), TYPES[selectedType], val.getText().toString()); } catch (Throwable ignored) {}
                    if (rc != 0) say("That address is not in the game's data or heap.");
                    forceWatched(); refreshNow();
                }).setNegativeButton("Cancel", null).create();
        d.show();
        addr.requestFocus();
    }

    // ---- Small builders ----

    private void selectType(int i) {
        if (i < 0 || i >= TYPES.length) return;
        selectedType = i;
        paintTypes();
    }

    private void paintTypes() {
        int dp = Look.dp(a, 1);
        for (int i = 0; i < types.length; i++) {
            Button b = types[i];
            if (b == null) continue;
            boolean on = i == selectedType;
            b.setBackground(Look.round(on ? Look.PEANUT : Look.ROW, 6 * dp));
            b.setTextColor(on ? Look.YELLOW : Look.TEXT);
            b.setContentDescription("Type " + TYPES[i]);
        }
    }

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

    private TextView heading(String text) {
        TextView t = label(text, 15, Look.TAN);
        t.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        t.setPadding(0, 8 * Look.dp(a, 1), 0, 5 * Look.dp(a, 1));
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