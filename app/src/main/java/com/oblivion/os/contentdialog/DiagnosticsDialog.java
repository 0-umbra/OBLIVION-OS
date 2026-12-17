package com.oblivion.os.contentdialog;

import android.content.ClipData;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.core.content.FileProvider;

import com.oblivion.os.R;
import com.oblivion.os.core.AppUtils;
import com.oblivion.os.core.diagnostics.DiagnosticLog;

import java.io.File;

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
        toolbar.findViewById(R.id.BTDiagnosticsClear).setOnClickListener((view) -> confirmClear());
        toolbar.findViewById(R.id.BTDiagnosticsExport).setOnClickListener((view) -> exportLog());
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

    private void confirmClear() {
        ContentDialog.confirm(getContext(), R.string.confirm_clear_diagnostic_logs, () -> {
            if (DiagnosticLog.clear(getContext())) {
                refresh();
                AppUtils.showToast(getContext(), R.string.diagnostic_logs_cleared);
            }
            else {
                AppUtils.showToast(getContext(), R.string.unable_to_clear_diagnostic_logs);
            }
        });
    }

    private void exportLog() {
        DiagnosticLog.event(getContext(), "DIAGNOSTICS", "Diagnostic log export requested");
        File export = DiagnosticLog.prepareExport(getContext());
        if (export == null) {
            AppUtils.showToast(getContext(), R.string.unable_to_export_diagnostic_logs);
            return;
        }

        try {
            Uri uri = FileProvider.getUriForFile(getContext(), "com.oblivion.os.FileProvider", export);
            Intent share = new Intent(Intent.ACTION_SEND);
            share.setType("text/plain");
            share.putExtra(Intent.EXTRA_STREAM, uri);
            share.setClipData(ClipData.newRawUri(getContext().getString(R.string.diagnostics), uri));
            share.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            getContext().startActivity(Intent.createChooser(share,
                    getContext().getString(R.string.share_diagnostic_logs)));
        }
        catch (Throwable failure) {
            AppUtils.showToast(getContext(), R.string.unable_to_export_diagnostic_logs);
        }
    }
}
