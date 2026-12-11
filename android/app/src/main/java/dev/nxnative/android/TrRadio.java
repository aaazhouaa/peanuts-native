package dev.nxnative.android;

import android.content.Context;

/** A RadioButton that shows the app's words in the chosen language (Tr) */
public class TrRadio extends android.widget.RadioButton {
    public TrRadio(Context c) { super(c); }

    @Override public void setText(CharSequence text, BufferType type) { super.setText(Tr.t(text), type); }
}
