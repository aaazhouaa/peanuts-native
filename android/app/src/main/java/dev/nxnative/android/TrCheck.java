package dev.nxnative.android;

import android.content.Context;

/** A CheckBox that shows the app's words in the chosen language (Tr) */
public class TrCheck extends android.widget.CheckBox {
    public TrCheck(Context c) { super(c); }

    @Override public void setText(CharSequence text, BufferType type) { super.setText(Tr.t(text), type); }
}
