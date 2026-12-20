package org.oblivion.testcontrols;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.widget.Button;

/** Matches the real launcher: start the same singleTask activity with no flags or extras. */
public class ControlHome extends Activity {
    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        Button button = new Button(this);
        button.setAllCaps(false);
        button.setText("Control return to session");
        button.setOnClickListener(v -> startActivity(new Intent(this, Control.class)));
        setContentView(button);
    }
}
