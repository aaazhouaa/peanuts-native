package dev.nxnative.android;

import android.content.Context;

/** An ImageView whose content description (what a screen reader says, what a test finds it by) is the app's words in the chosen language (Tr) */
public class TrImage extends android.widget.ImageView {
    public TrImage(Context c) { super(c); }

    @Override public void setContentDescription(CharSequence description) { super.setContentDescription(Tr.t(description)); }
}