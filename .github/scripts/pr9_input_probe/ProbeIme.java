package org.oblivion.testcontrols;

import android.inputmethodservice.InputMethodService;
import android.util.Log;
import android.view.KeyEvent;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;
import android.widget.Button;
import android.widget.LinearLayout;

/** Disposable, touch-driven IME: no background input and no access outside the focused editor. */
public class ProbeIme extends InputMethodService {
    private static final String TAG = "PR9ProbeIme";

    @Override public void onStartInputView(EditorInfo info, boolean restarting) {
        super.onStartInputView(info, restarting);
        Log.i(TAG, "start package=" + info.packageName + " inputType=" + info.inputType
                + " attached=" + (getCurrentInputConnection() != null));
    }

    @Override public boolean onEvaluateFullscreenMode() { return false; }
    @Override public boolean onEvaluateInputViewShown() { return true; }

    @Override public View onCreateInputView() {
        LinearLayout row = new LinearLayout(this);
        row.setPadding(8, 8, 8, 8);
        row.setBackgroundColor(0xffccd7eb);
        for (String label : new String[]{"Probe text", "Probe Enter"}) {
            Button button = new Button(this);
            button.setAllCaps(false);
            button.setText(label);
            row.addView(button, new LinearLayout.LayoutParams(0, 120, 1));
            button.setOnClickListener(view -> {
                InputConnection connection = getCurrentInputConnection();
                EditorInfo info = getCurrentInputEditorInfo();
                boolean sent = false;
                if (connection != null) {
                    if (label.equals("Probe text")) sent = connection.commitText("orbit42", 1);
                    else sent = connection.sendKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ENTER))
                            & connection.sendKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_ENTER));
                }
                Log.i(TAG, label + " target=" + (info == null ? "none" : info.packageName)
                        + " attached=" + (connection != null) + " returned=" + sent);
            });
        }
        return row;
    }
}
