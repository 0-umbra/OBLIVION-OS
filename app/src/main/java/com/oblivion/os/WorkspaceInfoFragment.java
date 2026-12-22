package com.oblivion.os;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import com.oblivion.os.contentdialog.DiagnosticActions;
import com.oblivion.os.contentdialog.LegalNoticesDialog;
import com.oblivion.os.core.WorkspaceMotion;
import com.oblivion.os.core.diagnostics.DiagnosticLog;

/** Launcher pages for product information, legal notices, and the real startup log. */
public class WorkspaceInfoFragment extends Fragment {
    public static final int ABOUT = 0, DIAGNOSTICS = 1, LEGAL = 2;

    public WorkspaceInfoFragment withPage(int page) {
        Bundle args = new Bundle();
        args.putInt("page", page);
        setArguments(args);
        return this;
    }

    @Override public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup parent, @Nullable Bundle state) {
        int page = requireArguments().getInt("page");
        if (page == LEGAL) {
            View notices = inflater.inflate(R.layout.legal_notices_dialog, parent, false);
            LegalNoticesDialog.bindNotices(requireContext(), notices);
            int inset = Math.round(16 * getResources().getDisplayMetrics().density);
            notices.setPadding(inset, inset, inset, inset);
            fillPane(notices);
            return notices;
        }
        if (page == DIAGNOSTICS) {
            View screen = inflater.inflate(R.layout.workspace_diagnostics, parent, false);
            TextView device = screen.findViewById(R.id.TVDiagnosticDevice);
            device.setText(getString(R.string.premium_diagnostics_device, android.os.Build.VERSION.RELEASE,
                    android.os.Build.SUPPORTED_ABIS[0]));
            View clear = screen.findViewById(R.id.BTDiagnosticsClear);
            View export = screen.findViewById(R.id.BTDiagnosticsExport);
            clear.setOnClickListener(v -> DiagnosticActions.confirmClear(v.getContext(), () -> readLog(screen)));
            export.setOnClickListener(v -> DiagnosticActions.exportLog(v.getContext()));
            if (getResources().getConfiguration().screenWidthDp < 400) {
                ViewGroup actions = (ViewGroup) clear.getParent();
                ((LinearLayout) actions).setOrientation(LinearLayout.VERTICAL);
                clear.getLayoutParams().width = ViewGroup.LayoutParams.MATCH_PARENT;
                export.getLayoutParams().width = ViewGroup.LayoutParams.MATCH_PARENT;
            }
            WorkspaceMotion.press(clear);
            WorkspaceMotion.press(export);
            readLog(screen);
            return screen;
        }
        View screen = inflater.inflate(R.layout.about_dialog, parent, false);
        fillPane(screen);
        LinearLayout body = (LinearLayout) ((ViewGroup) screen).getChildAt(0);
        int inset = Math.round(16 * getResources().getDisplayMetrics().density);
        body.setPadding(inset, inset, inset, inset);
        inflater.inflate(R.layout.about_licenses_action, body, true);
        try {
            String version = requireContext().getPackageManager().getPackageInfo(requireContext().getPackageName(), 0).versionName;
            ((TextView) screen.findViewById(R.id.TVAppVersion)).setText(getString(R.string.container_platform_version, version));
        } catch (android.content.pm.PackageManager.NameNotFoundException ignored) { }
        View licenses = screen.findViewById(R.id.BTOpenLicenses);
        licenses.setOnClickListener(v -> ((MainActivity) requireActivity()).showFragment(new WorkspaceInfoFragment().withPage(LEGAL)));
        WorkspaceMotion.press(licenses);
        return screen;
    }

    private static void fillPane(View page) {
        // The same body is also used in a width-constrained session dialog.
        // The launcher page must instead fill its measured content column.
        ViewGroup.LayoutParams layout = page.getLayoutParams();
        if (layout != null) {
            layout.width = ViewGroup.LayoutParams.MATCH_PARENT;
            layout.height = ViewGroup.LayoutParams.MATCH_PARENT;
            page.setLayoutParams(layout);
        }
    }

    private void readLog(View screen) {
        TextView output = screen.findViewById(R.id.TVDiagnosticLog);
        android.content.Context app = screen.getContext().getApplicationContext();
        com.oblivion.os.widget.WorkspaceLoadingView loading = screen.findViewById(R.id.WorkspaceLogLoading);
        loading.setVisibility(View.VISIBLE);
        new Thread(() -> {
            String log = DiagnosticLog.read(app);
            android.os.Handler handler = new android.os.Handler(android.os.Looper.getMainLooper());
            handler.post(() -> {
                if (getView() != screen) return;
                loading.finish();
                TextView count = screen.findViewById(R.id.TVDiagnosticCount);
                count.setText(getString(R.string.premium_diagnostics_entries,
                        log.trim().isEmpty() ? 0 : log.trim().split("\n").length));
                output.setText(log.trim().isEmpty() ? getString(R.string.workspace_no_diagnostics) : log);
            });
        }, "workspace-diagnostics").start();
    }
}
