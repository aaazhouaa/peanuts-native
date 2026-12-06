package dev.nxnative.android;

import android.content.Context;
import android.widget.Toast;

/** Toasts whose text is the app's words in the chosen language: a Toast's text is not a view of ours, so the lookup happens here (Tr) */
public final class TrToast {
    private TrToast() {}

    public static Toast makeText(Context c, CharSequence text, int length) { return Toast.makeText(c, Tr.t(text), length); }

    public static Toast makeText(Context c, int text, int length) { return Toast.makeText(c, Tr.t(c.getString(text)), length); }
}