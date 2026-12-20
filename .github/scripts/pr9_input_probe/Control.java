package org.oblivion.testcontrols;

import android.app.Activity;
import android.app.PictureInPictureParams;
import android.os.Bundle;
import android.content.res.Configuration;
import android.content.Intent;
import android.util.Log;
import android.util.Rational;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.text.InputType;

public class Control extends Activity {
    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setPadding(20, 12, 20, 12);
        layout.setFocusableInTouchMode(true);
        TextView title = new TextView(this);
        title.setText("Android control, not OBLIVION OS");
        layout.addView(title);
        EditText edit = new EditText(this);
        edit.setHint("Android control editor");
        edit.setInputType(InputType.TYPE_CLASS_TEXT);
        layout.addView(edit);
        Button pip = new Button(this);
        pip.setAllCaps(false);
        pip.setText("Control PiP");
        pip.setOnClickListener(view -> enterPictureInPictureMode(new PictureInPictureParams.Builder()
                .setAspectRatio(new Rational(16, 9)).build()));
        layout.addView(pip);
        setContentView(layout);
        layout.requestFocus();
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        Log.i("PR9Control", "onNewIntent task=" + getTaskId() + " pinned=" + isInPictureInPictureMode());
    }

    @Override protected void onResume() {
        super.onResume();
        Log.i("PR9Control", "onResume task=" + getTaskId() + " pinned=" + isInPictureInPictureMode());
    }

    @Override protected void onPause() {
        super.onPause();
        Log.i("PR9Control", "onPause task=" + getTaskId() + " pinned=" + isInPictureInPictureMode());
    }

    @Override public void onPictureInPictureModeChanged(boolean pinned, Configuration config) {
        super.onPictureInPictureModeChanged(pinned, config);
        Log.i("PR9Control", "pinned=" + pinned + " task=" + getTaskId());
    }
}
