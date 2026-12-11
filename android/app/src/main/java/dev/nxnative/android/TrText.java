package dev.nxnative.android;

import android.content.Context;
import android.widget.TextView;

/** A TextView that shows the app's words in the chosen language: every text set on it is looked up in the dictionary first (Tr) */
public class TrText extends TextView {
    private CharSequence original;   // the text the app wrote, before the lookup: a row is still known by its English (SettingsPage)

    public TrText(Context c) { super(c); }

    @Override public void setText(CharSequence text, BufferType type) {
        original = text;
        super.setText(Tr.t(text), type);
    }

    /** The text the app wrote on t before the lookup, for what names a row or a group (a TextView that is not a TrText: what it shows) */
    public static CharSequence original(TextView t) {
        CharSequence o = t instanceof TrText ? ((TrText) t).original : null;
        return o != null ? o : t.getText();
    }
}
