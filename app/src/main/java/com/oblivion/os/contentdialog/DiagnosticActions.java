package com.oblivion.os.contentdialog;

import android.content.ClipData;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;

import androidx.core.content.FileProvider;

import com.oblivion.os.R;
import com.oblivion.os.core.AppUtils;
import com.oblivion.os.core.diagnostics.DiagnosticLog;

import java.io.File;

/** Shared actions for the desktop diagnostics panel and the in-session dialog. */
public final class DiagnosticActions {
    private DiagnosticActions() {}
    public static void confirmClear(Context context, Runnable refresh) {
        ContentDialog.confirm(context, R.string.confirm_clear_diagnostic_logs, () -> {
            if (DiagnosticLog.clear(context)) {
                refresh.run();
                AppUtils.showToast(context, R.string.diagnostic_logs_cleared);
            }
            else {
                AppUtils.showToast(context, R.string.unable_to_clear_diagnostic_logs);
            }
        });
    }

    public static void exportLog(Context context) {
        DiagnosticLog.event(context, "DIAGNOSTICS", "Diagnostic log export requested");
        File export = DiagnosticLog.prepareExport(context);
        if (export == null) {
            AppUtils.showToast(context, R.string.unable_to_export_diagnostic_logs);
            return;
        }

        try {
            Uri uri = FileProvider.getUriForFile(context, "com.oblivion.os.FileProvider", export);
            Intent share = new Intent(Intent.ACTION_SEND);
            share.setType("text/plain");
            share.putExtra(Intent.EXTRA_STREAM, uri);
            share.setClipData(ClipData.newRawUri(context.getString(R.string.diagnostics), uri));
            share.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            context.startActivity(Intent.createChooser(share,
                    context.getString(R.string.share_diagnostic_logs)));
        }
        catch (Throwable failure) {
            AppUtils.showToast(context, R.string.unable_to_export_diagnostic_logs);
        }
    }
}
