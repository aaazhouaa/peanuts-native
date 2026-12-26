package dev.peanuts.ui;

import android.util.DisplayMetrics;
import android.view.Display;
import android.view.View;
import android.view.animation.AnimationUtils;

/**
 * One background across both screens while a Peanuts page is on the second one (BottomScreen, GameScreen):
 * both displays sit in one field, the second centred right below the first, and each view of a theme's background
 * finds its part of it (Backdrop).
 */
public final class BackgroundFlow {
    private static final float GAP_DP = 0;   // none: a peanut leaving the top screen comes in below where it left

    private static Display top, bottom;
    private static final int[] AT = new int[2];
    private static int topId = -1, bottomId = -1;
    private static float topW, topH, bottomW, bottomH;  // dp

    private BackgroundFlow() {}

    /** A Peanuts page on bottom, under top's */
    static void field(Display t, Display b) { top = t; bottom = b; stale(); }
    static void clear() { top = null; bottom = null; }

    /**
     * A page of its own with a half on the second screen (users/Bottom: Who's playing?, the Miis, the pictures): one field while it shows, and the field from
     * before back when it goes (the launcher's bottom screen may still show beneath it). Returns what was there, for {@link #pop}
     */
    public static Display[] push(Display t, Display b) { Display[] was = {top, bottom}; field(t, b); return was; }
    public static void pop(Display[] was) { if (was != null && was[0] != null && was[1] != null) field(was[0], was[1]); else clear(); }
    static void stale() { topId = -1; bottomId = -1; }

    /**
     * The themes' backgrounds (Backdrop): this view's top-left corner in the field and the field's size, all in dp ({x, y, width, height}), or null
     * while there is no field for it (one screen: the view is the field). The fifth value is the first screen's height, topH (Horizon puts its horizon a little above that edge, Backdrop).
     */
    static float[] place(View v) {
        Display t = top, b = bottom, d = v.getDisplay();
        if (t == null || b == null || d == null || !t.isValid() || !b.isValid()) return null;
        boolean onTop = d.getDisplayId() == t.getDisplayId();
        if (!onTop && d.getDisplayId() != b.getDisplayId()) return null;
        if (t.getDisplayId() != topId || b.getDisplayId() != bottomId) measure(t, b);
        float density = v.getResources().getDisplayMetrics().density;
        v.getLocationOnScreen(AT);
        return new float[] {AT[0] / density + (onTop ? 0 : (topW - bottomW) / 2f), AT[1] / density + (onTop ? 0 : topH + GAP_DP), topW, topH + GAP_DP + bottomH, topH};
    }

    /**
     * The time a background view draws at (ms): the animation clock, or for Home's backgrounds (Ambient) that clock less the time they stood still while
     * nobody used the app, so they go on where they stopped. The clock views ({@link #clock}) and the game's screens keep the plain clock
     */
    static long ms(View v) {
        long now = AnimationUtils.currentAnimationTimeMillis();
        return Ambient.gated(v) ? Ambient.clock(now) : now;
    }

    @SuppressWarnings("deprecation")   // getRealMetrics
    private static void measure(Display t, Display b) {
        DisplayMetrics m = new DisplayMetrics();
        t.getRealMetrics(m);
        topW = m.widthPixels / m.density; topH = m.heightPixels / m.density;
        b.getRealMetrics(m);
        bottomW = m.widthPixels / m.density; bottomH = m.heightPixels / m.density;
        topId = t.getDisplayId(); bottomId = b.getDisplayId();
    }
}
