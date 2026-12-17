package com.oblivion.os.contentdialog;

import android.content.Context;
import android.content.pm.PackageInfo;
import android.view.View;
import android.widget.TextView;

import com.oblivion.os.R;

/**
 * About OBLIVION OS: product identity (emblem, name, container platform
 * version, description, repository) plus a single entry point into the
 * legal notices. All upstream attribution moved to
 * {@link LegalNoticesDialog} so this screen reads as OBLIVION OS's own
 * product page while every LGPL obligation stays one tap away.
 */
public class AboutDialog extends ContentDialog {
    public AboutDialog(Context context) {
        super(context, R.layout.about_dialog);
        setTitle(R.string.about);
        enableBackButton();
        findViewById(R.id.LLBottomBar).setVisibility(View.GONE);

        try {
            final PackageInfo pInfo = context.getPackageManager().getPackageInfo(context.getPackageName(), 0);
            ((TextView)findViewById(R.id.TVAppVersion)).setText(
                context.getString(R.string.container_platform_version, pInfo.versionName));
        }
        catch (Exception e) {}

        findViewById(R.id.BTOpenLicenses).setOnClickListener((v) ->
            new LegalNoticesDialog(context).show());
    }
}
