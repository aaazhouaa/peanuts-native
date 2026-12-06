package dev.nxnative.android;

import android.content.Context;
import android.widget.TextView;

/** A TextView that shows the app's words in the chosen language: every text set on it is looked up in the dictionary first (Tr) */
public class TrText extends TextView {
    public TrText(Context c) { super(c); }

    @Override public void setText(CharSequence text, BufferType type) { super.setText(Tr.t(text), type); }
}
