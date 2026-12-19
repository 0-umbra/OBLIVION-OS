package com.oblivion.os.contentdialog;

import android.content.Context;
import android.content.pm.PackageInfo;
import android.view.View;
import android.view.ViewGroup;
import android.view.LayoutInflater;
import android.widget.TextView;

import com.oblivion.os.R;
import com.oblivion.os.core.UnitUtils;

/**
 * About OBLIVION OS: product identity (emblem, name, container platform
 * version, description, repository) plus a single entry point into the
 * legal notices. All upstream attribution moved to
 * {@link LegalNoticesDialog} so this screen reads as OBLIVION OS's own
 * product page while every LGPL obligation stays one tap away.
 */
public class AboutDialog extends ContentDialog {
    private LegalNoticesDialog legalNotices;
    public AboutDialog(Context context) {
        super(context, R.layout.about_dialog);
        setTitle(R.string.about_product_title);
        enableBackButton();
        // Recover 20dp of vertical space for the second footer line without
        // shrinking the link, license target, header controls, or safe insets.
        View panel = getContentView();
        int vertical = Math.round(UnitUtils.dpToPx(10));
        panel.setPadding(panel.getPaddingLeft(), vertical, panel.getPaddingRight(), vertical);
        // The shared shell reserves the footer before measuring the scroll body.
        findViewById(R.id.BTCancel).setVisibility(View.GONE);
        findViewById(R.id.BTConfirm).setVisibility(View.GONE);
        ViewGroup actions = findViewById(R.id.LLBottomBarPanel);
        actions.setVisibility(View.VISIBLE);
        LayoutInflater.from(context).inflate(R.layout.about_licenses_action, actions, true);

        try {
            final PackageInfo pInfo = context.getPackageManager().getPackageInfo(context.getPackageName(), 0);
            ((TextView)findViewById(R.id.TVAppVersion)).setText(
                context.getString(R.string.container_platform_version, pInfo.versionName));
        }
        catch (Exception e) {}

        findViewById(R.id.BTOpenLicenses).setOnClickListener(v -> {
            if (legalNotices != null) return;
            legalNotices = new LegalNoticesDialog(context);
            getContentView().setVisibility(View.INVISIBLE);
            legalNotices.setOnDismissListener(d -> {
                legalNotices = null;
                getContentView().setVisibility(View.VISIBLE);
            });
            legalNotices.show();
        });
    }

    @Override public void dismiss() {
        if (legalNotices != null) {
            legalNotices.setOnDismissListener(null);
            legalNotices.dismiss();
            legalNotices = null;
            getContentView().setVisibility(View.VISIBLE);
        }
        super.dismiss();
    }
}
