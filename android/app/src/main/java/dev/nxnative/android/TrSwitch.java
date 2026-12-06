package dev.nxnative.android;

import android.content.Context;

/** A Switch that shows the app's words in the chosen language (Tr) */
public class TrSwitch extends android.widget.Switch {
    public TrSwitch(Context c) { super(c); }

    @Override public void setText(CharSequence text, BufferType type) { super.setText(Tr.t(text), type); }
}
