package com.oblivion.os.contentdialog;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.annotation.NonNull;

import com.oblivion.os.R;
import com.oblivion.os.core.diagnostics.DiagnosticLog;


/** Read, export and explicitly clear the persistent startup diagnostic log. */
public class DiagnosticsDialog extends ContentDialog {
    private final TextView logTextView;
    private final ScrollView scrollView;

    public DiagnosticsDialog(@NonNull Context context) {
        super(context, R.layout.diagnostics_dialog);
        enableBackButton();
        setTitle(R.string.diagnostics);

        logTextView = findViewById(R.id.TVDiagnosticLog);
        scrollView = findViewById(R.id.DiagnosticLogScrollView);
        findViewById(R.id.BTCancel).setVisibility(View.GONE);
        findViewById(R.id.BTConfirm).setVisibility(View.GONE);

        LinearLayout bottomBarPanel = findViewById(R.id.LLBottomBarPanel);
        bottomBarPanel.setVisibility(View.VISIBLE);
        View toolbar = LayoutInflater.from(context).inflate(R.layout.diagnostics_toolbar, bottomBarPanel, false);
        toolbar.findViewById(R.id.BTDiagnosticsClear).setOnClickListener((view) -> DiagnosticActions.confirmClear(context, this::refresh));
        toolbar.findViewById(R.id.BTDiagnosticsExport).setOnClickListener((view) -> DiagnosticActions.exportLog(context));
        bottomBarPanel.addView(toolbar);

    }

    @Override protected void onStart() {
        super.onStart();
        refresh();
    }

    private void refresh() {
        logTextView.setText(DiagnosticLog.read(getContext()));
        scrollView.post(() -> scrollView.fullScroll(View.FOCUS_DOWN));
    }

}
