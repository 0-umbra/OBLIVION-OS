package com.oblivion.os.contentdialog;

import android.app.Dialog;
import android.content.Context;
import android.util.SparseBooleanArray;
import android.view.LayoutInflater;
import android.view.Gravity;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.preference.PreferenceManager;

import com.oblivion.os.R;
import com.oblivion.os.SettingsFragment;
import com.oblivion.os.core.AppUtils;
import com.oblivion.os.core.Callback;

import java.util.ArrayList;

public class ContentDialog extends Dialog {
    private Runnable onConfirmCallback;
    private Runnable onCancelCallback;
    private final View contentView;

    public ContentDialog(@NonNull Context context) {
        this(context, 0);
    }

    public ContentDialog(@NonNull Context context, int layoutResId) {
        super(context, getDialogTheme(context));
        com.oblivion.os.core.PremiumAppearance.apply(getContext());
        contentView = LayoutInflater.from(getContext()).inflate(R.layout.content_dialog, null);

        if (layoutResId > 0) {
            FrameLayout frameLayout = contentView.findViewById(R.id.FrameLayout);
            frameLayout.setVisibility(View.VISIBLE);
            View view = LayoutInflater.from(getContext()).inflate(layoutResId, frameLayout, false);
            frameLayout.addView(view);
        }

        View confirmButton = contentView.findViewById(R.id.BTConfirm);
        confirmButton.setOnClickListener((v) -> {
            if (onConfirmCallback != null) onConfirmCallback.run();
            dismiss();
        });

        View cancelButton = contentView.findViewById(R.id.BTCancel);
        cancelButton.setOnClickListener((v) -> {
            if (onCancelCallback != null) onCancelCallback.run();
            dismiss();
        });

        FrameLayout safeRegion = new FrameLayout(context);
        int gutter = (int)com.oblivion.os.core.UnitUtils.dpToPx(12);
        safeRegion.setPadding(gutter, gutter, gutter, gutter);
        safeRegion.addView(contentView, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        AppUtils.padForDisplayCutout(safeRegion);
        setContentView(safeRegion);
        com.oblivion.os.widget.GlassForeground.install(contentView);
        if (getWindow() != null) getWindow().setWindowAnimations(com.oblivion.os.core.WorkspaceMotion.enabled(context)
                ? (com.oblivion.os.core.WorkspaceMotion.intensity(context) == 1
                    ? R.style.WorkspaceGentleDialogAnimation : R.style.WorkspaceDialogAnimation) : 0);
        com.oblivion.os.core.WorkspaceMotion.press(confirmButton);
        com.oblivion.os.core.WorkspaceMotion.press(cancelButton);
    }

    private static int getDialogTheme(Context context) {
        int appTheme = PreferenceManager.getDefaultSharedPreferences(context)
            .getInt("app_theme", SettingsFragment.APP_THEME_DEFAULT);
        return appTheme == SettingsFragment.APP_THEME_DARK ? R.style.ContentDialogDark : R.style.ContentDialogLight;
    }

    @Override
    protected void onStart() {
        super.onStart();
        // Dialogs are separate windows: hide the bars here too so the gesture
        // indicator never shows behind an open dialog.
        AppUtils.hideSystemUI(getWindow());
    }

    @Override
    public void onWindowFocusChanged(boolean hasWindowFocus) {
        super.onWindowFocusChanged(hasWindowFocus);
        if (hasWindowFocus) AppUtils.hideSystemUI(getWindow());
    }

    public void enableBackButton() {
        View back = findViewById(R.id.BTDialogBack);
        back.setVisibility(View.VISIBLE);
        back.setOnClickListener(v -> dismiss());
        findViewById(R.id.LLTitleBar).setVisibility(View.VISIBLE);
    }

    public View getContentView() {
        return contentView;
    }

    public void setOnConfirmCallback(Runnable onConfirmCallback) {
        this.onConfirmCallback = onConfirmCallback;
    }

    public void setOnCancelCallback(Runnable onCancelCallback) {
        this.onCancelCallback = onCancelCallback;
    }

    @Override
    public void setTitle(int titleResId) {
        setTitle(getContext().getString(titleResId));
    }

    public void setIcon(int iconResId) {
        ImageView imageView = findViewById(R.id.IVIcon);
        imageView.setImageResource(iconResId);
        imageView.setVisibility(View.VISIBLE);
    }

    public void setTitle(String title) {
        LinearLayout titleBar = findViewById(R.id.LLTitleBar);
        TextView tvTitle = findViewById(R.id.TVTitle);

        if (title != null && !title.isEmpty()) {
            tvTitle.setText(title);
            titleBar.setVisibility(View.VISIBLE);
        }
        else {
            tvTitle.setText("");
            titleBar.setVisibility(View.GONE);
        }
    }

    public void setBottomBarText(String bottomBarText) {
        TextView tvBottomBarText = findViewById(R.id.TVBottomBarText);

        if (bottomBarText != null && !bottomBarText.isEmpty()) {
            tvBottomBarText.setText(bottomBarText);
            tvBottomBarText.setVisibility(View.VISIBLE);
        }
        else {
            tvBottomBarText.setText("");
            tvBottomBarText.setVisibility(View.GONE);
        }
    }

    public void setMessage(int msgResId) {
        setMessage(msgResId, 0);
    }

    public void setMessage(int msgResId, int iconResId) {
        setMessage(getContext().getString(msgResId), iconResId);
    }

    public void setMessage(String message) {
        setMessage(message, 0);
    }

    public void setMessage(String message, int iconResId) {
        LinearLayout messageBox = findViewById(R.id.LLMessageBox);
        TextView tvMessage = findViewById(R.id.TVMessage);
        ImageView imageView = findViewById(R.id.IVMessageIcon);
        imageView.setVisibility(View.GONE);

        if (message != null && !message.isEmpty()) {
            tvMessage.setText(message);
            messageBox.setVisibility(View.VISIBLE);

            if (iconResId > 0) {
                imageView.setImageResource(iconResId);
                imageView.setVisibility(View.VISIBLE);
            }
        }
        else {
            tvMessage.setText("");
            messageBox.setVisibility(View.GONE);
        }
    }

    public static void alert(Context context, int msgResId, Runnable callback) {
        ContentDialog dialog = new ContentDialog(context);
        dialog.setMessage(msgResId, R.drawable.content_dialog_type_alert);
        dialog.setOnConfirmCallback(callback);
        dialog.findViewById(R.id.BTCancel).setVisibility(View.GONE);
        dialog.show();
    }

    public static void confirm(Context context, int msgResId, Runnable callback) {
        ContentDialog dialog = new ContentDialog(context);
        dialog.setCancelable(false);
        dialog.setMessage(msgResId, R.drawable.content_dialog_type_confirm);
        dialog.setOnConfirmCallback(callback);
        dialog.show();
    }

    public static void prompt(Context context, int titleResId, String defaultText, Callback<String> callback) {
        ContentDialog dialog = new ContentDialog(context);

        final EditText editText = dialog.findViewById(R.id.EditText);
        editText.setHint(R.string.untitled);
        if (defaultText != null) editText.setText(defaultText);
        editText.setVisibility(View.VISIBLE);

        dialog.setTitle(titleResId);
        dialog.setOnConfirmCallback(() -> {
            String text = editText.getText().toString().trim();
            if (!text.isEmpty()) callback.call(text);
        });

        dialog.show();
    }

    public static void showSelectionList(Context context, int titleResId, final String[] items, boolean multiSelection, Callback<ArrayList<Integer>> callback) {
        showSelectionList(context, context.getString(titleResId), items, multiSelection, callback);
    }

    public static void showSelectionList(Context context, String title, final String[] items, boolean multiSelection, Callback<ArrayList<Integer>> callback) {
        ContentDialog dialog = new ContentDialog(context);

        final ListView listView = dialog.findViewById(R.id.ListView);
        listView.getLayoutParams().width = AppUtils.getPreferredDialogWidth(context);
        listView.setChoiceMode(multiSelection ? ListView.CHOICE_MODE_MULTIPLE : ListView.CHOICE_MODE_SINGLE);
        int layoutResId = multiSelection ? R.layout.simple_list_item_multiple_choice : R.layout.simple_list_item_single_choice;
        listView.setAdapter(new ArrayAdapter<>(context, layoutResId, items));
        listView.setVisibility(View.VISIBLE);

        dialog.setTitle(title);
        dialog.setOnConfirmCallback(() -> {
            ArrayList<Integer> result = new ArrayList<>();
            SparseBooleanArray checkedItemPositions = listView.getCheckedItemPositions();
            for (int i = 0; i < checkedItemPositions.size(); i++) {
                if (checkedItemPositions.valueAt(i)) result.add(checkedItemPositions.keyAt(i));
            }
            callback.call(result);
        });

        dialog.show();
    }
}
