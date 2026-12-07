package dev.nxnative.android;

import android.content.Context;

/**
 * An EditText for the app's own fields. Its text is not translated (it is what the player typed), and TextView.setHint is final, so a hint goes through
 * {@link #hint}, which looks it up in the dictionary (Tr).
 */
public class TrEdit extends android.widget.EditText {
    public TrEdit(Context c) { super(c); }

    /** The hint as the app's words, in the chosen language */
    public void hint(CharSequence hint) { setHint(Tr.t(hint)); }
}