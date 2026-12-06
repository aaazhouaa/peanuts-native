package dev.nxnative.android;

import android.content.Context;

/** A Button that shows the app's words in the chosen language (Tr) */
public class TrButton extends android.widget.Button {
    public TrButton(Context c) { super(c); }

    @Override public void setText(CharSequence text, BufferType type) { super.setText(Tr.t(text), type); }
}
