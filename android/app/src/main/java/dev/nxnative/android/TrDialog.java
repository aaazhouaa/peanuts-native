package dev.nxnative.android;

import android.app.AlertDialog;
import android.content.Context;
import android.content.DialogInterface;

/** An AlertDialog builder whose title, message, buttons and list show the app's words in the chosen language (Tr) */
public class TrDialog extends AlertDialog.Builder {
    public TrDialog(Context c) { super(c); }
    public TrDialog(Context c, int theme) { super(c, theme); }

    @Override public AlertDialog.Builder setTitle(CharSequence title) { return super.setTitle(Tr.t(title)); }
    @Override public AlertDialog.Builder setMessage(CharSequence message) { return super.setMessage(Tr.t(message)); }
    @Override public AlertDialog.Builder setPositiveButton(CharSequence text, DialogInterface.OnClickListener l) { return super.setPositiveButton(Tr.t(text), l); }
    @Override public AlertDialog.Builder setNegativeButton(CharSequence text, DialogInterface.OnClickListener l) { return super.setNegativeButton(Tr.t(text), l); }
    @Override public AlertDialog.Builder setNeutralButton(CharSequence text, DialogInterface.OnClickListener l) { return super.setNeutralButton(Tr.t(text), l); }
    @Override public AlertDialog.Builder setItems(CharSequence[] items, DialogInterface.OnClickListener l) { return super.setItems(Tr.ts(items), l); }
    @Override public AlertDialog.Builder setSingleChoiceItems(CharSequence[] items, int checked, DialogInterface.OnClickListener l) {
        return super.setSingleChoiceItems(Tr.ts(items), checked, l);
    }
    @Override public AlertDialog.Builder setMultiChoiceItems(CharSequence[] items, boolean[] checked, DialogInterface.OnMultiChoiceClickListener l) {
        return super.setMultiChoiceItems(Tr.ts(items), checked, l);
    }
}