package com.oblivion.os.contentdialog;

import android.content.Context;
import android.text.Html;
import android.text.method.LinkMovementMethod;
import android.view.View;
import android.widget.TextView;

import com.oblivion.os.R;
import com.oblivion.os.core.FileUtils;

/**
 * Open-source licenses / legal notices screen.
 *
 * Keeps every legally required attribution intact — the upstream Winlator
 * copyright and LGPL-2.1-or-later notice, the OBLIVION OS source-code
 * obligation, and the third-party component credits — while the main About
 * dialog stays a clean product page. Removing or paraphrasing the upstream
 * attribution here would be a licensing violation; this screen is the
 * canonical place for it.
 */
public class LegalNoticesDialog extends ContentDialog {
    public LegalNoticesDialog(Context context) {
        super(context, R.layout.legal_notices_dialog);
        setTitle(R.string.legal_notices);
        enableBackButton();
        findViewById(R.id.LLBottomBar).setVisibility(View.GONE);

        bindNotices(context, getContentView());
    }

    public static void bindNotices(Context context, View panel) {
        // Upstream copyright + license, then OBLIVION OS's own obligation.
        String legalHTML = String.join("<br /><br />",
            "<b>OBLIVION OS</b> is licensed under the GNU Lesser General Public "
                + "License, version 2.1 (LGPL-2.1-or-later). Source code: "
                + "<a href=\"https://github.com/0-umbra/OBLIVION-OS\">github.com/0-umbra/OBLIVION-OS</a>.",
            "This product is based on <a href=\"https://github.com/brunodev85/winlator\">Winlator</a> "
                + "© its authors, licensed under LGPL-2.1-or-later. Winlator and its "
                + "original authors are credited here; OBLIVION OS is an independent "
                + "distribution of that work.",
            "Wine is licensed under the LGPL; Box86/Box64, Mesa, DXVK, VKD3D and the "
                + "other components below are licensed by their respective authors."
        );

        TextView tvLegalBody = panel.findViewById(R.id.TVLegalBody);
        tvLegalBody.setText(Html.fromHtml(legalHTML, Html.FROM_HTML_MODE_LEGACY));
        tvLegalBody.setMovementMethod(LinkMovementMethod.getInstance());

        String creditsAndThirdPartyAppsHTML = String.join("<br />",
            "GLIBC Patches by (<a href=\"https://github.com/termux-pacman/glibc-packages\">Termux Pacman</a>)",
            "WFM (Winlator File Manager), <a href=\"https://github.com/brunodev85/wfm\">BrunoSX</a>, MIT License",
            "Wine (<a href=\"https://www.winehq.org\">winehq.org</a>)",
            "Box86/Box64 by <a href=\"https://github.com/ptitSeb\">ptitseb</a>",
            "Mesa (Turnip/Zink/VirGL) (<a href=\"https://www.mesa3d.org\">mesa3d.org</a>)",
            "DXVK (<a href=\"https://github.com/doitsujin/dxvk\">github.com/doitsujin/dxvk</a>)",
            "VKD3D (<a href=\"https://gitlab.winehq.org/wine/vkd3d\">gitlab.winehq.org/wine/vkd3d</a>)",
            "CNC DDraw (<a href=\"https://github.com/FunkyFr3sh/cnc-ddraw\">github.com/FunkyFr3sh/cnc-ddraw</a>)",
            "Gladio and Vortek graphics components (their upstream authors)",
            "Winlator © its authors (<a href=\"https://github.com/brunodev85/winlator\">github.com/brunodev85/winlator</a>), LGPL-2.1-or-later"
        );

        TextView tvCreditsAndThirdPartyApps = panel.findViewById(R.id.TVCreditsAndThirdPartyApps);
        tvCreditsAndThirdPartyApps.setText(Html.fromHtml(creditsAndThirdPartyAppsHTML, Html.FROM_HTML_MODE_LEGACY));
        tvCreditsAndThirdPartyApps.setMovementMethod(LinkMovementMethod.getInstance());
        String notice = FileUtils.readString(context, "file_explorer_notice.txt");
        int license = notice.indexOf("MIT License");
        if (license >= 0) ((TextView)panel.findViewById(R.id.TVWfmLicense)).setText(notice.substring(license));
    }
}
