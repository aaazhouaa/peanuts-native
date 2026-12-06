package dev.nxnative.android;

import android.content.Context;

/** An EditText whose hint is the app's words, shown in the chosen language (Tr); the text typed into it is not touched */
public class TrEdit extends android.widget.EditText {
    public TrEdit(Context c) { super(c); }

    @Override public void setHint(CharSequence hint) { super.setHint(Tr.t(hint)); }
}