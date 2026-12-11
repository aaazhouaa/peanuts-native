package dev.nxnative.android;

import android.content.Context;

/** A Button that shows the app's words in the chosen language (Tr) */
public class TrButton extends android.widget.Button {
    private CharSequence original;   // the text the app wrote, before the lookup: a button is still known by its English (GamePage)

    public TrButton(Context c) { super(c); }

    @Override public void setText(CharSequence text, BufferType type) {
        original = text;
        super.setText(Tr.t(text), type);
    }

    /** The text the app wrote on b before the lookup (a button that is not a TrButton: what it shows) */
    public static CharSequence original(android.widget.Button b) {
        CharSequence o = b instanceof TrButton ? ((TrButton) b).original : null;
        return o != null ? o : b.getText();
    }
}
