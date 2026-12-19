package com.oblivion.os.contentdialog;

import android.content.Context;
import android.hardware.input.InputManager;
import android.view.View;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.CheckBox;
import android.widget.RadioGroup;
import android.widget.Spinner;
import android.widget.TextView;

import com.oblivion.os.R;
import com.oblivion.os.core.AppUtils;
import com.oblivion.os.core.KeyValueSet;
import com.oblivion.os.inputcontrols.ControlsProfile;
import com.oblivion.os.inputcontrols.ExternalController;
import com.oblivion.os.inputcontrols.InputControlsManager;
import com.oblivion.os.winhandler.GamepadPlayerConfig;

import java.util.ArrayList;

public class GamepadPlayerConfigDialog extends ContentDialog {
    private InputControlsManager manager;
    private final Spinner source;
    private final RadioGroup modeToggle;
    private final TextView connectionStatus;
    private final InputManager inputManager;
    private final ArrayList<String> connectedNames = new ArrayList<>();
    private final InputManager.InputDeviceListener deviceListener = new InputManager.InputDeviceListener() {
        @Override public void onInputDeviceAdded(int id) { refreshControllers(); }
        @Override public void onInputDeviceRemoved(int id) { refreshControllers(); }
        @Override public void onInputDeviceChanged(int id) { refreshControllers(); }
    };

    public GamepadPlayerConfigDialog(final View anchor, byte number) {
        super(anchor.getContext(), R.layout.gamepad_player_config_dialog);
        setIcon(R.drawable.icon_gamepad);
        Context context = anchor.getContext();
        setTitle(context.getString(R.string.player)+" #"+(number+1));

        KeyValueSet config = new KeyValueSet(anchor.getTag());

        source = findViewById(R.id.SSource);
        connectionStatus = findViewById(R.id.TVControllerConnection);
        inputManager = context.getSystemService(InputManager.class);
        byte mode = (byte)config.getInt("mode");
        final String selectedValue = config.get("name");
        modeToggle = findViewById(R.id.RGMode);
        modeToggle.check(mode == GamepadPlayerConfig.MODE_EXTERNAL_CONTROLLER ? R.id.RBExternalController : R.id.RBControlsProfile);
        modeToggle.setOnCheckedChangeListener((radioGroup, checkedId) -> {
            loadSourceSpinner((byte)(checkedId == R.id.RBExternalController ? GamepadPlayerConfig.MODE_EXTERNAL_CONTROLLER : GamepadPlayerConfig.MODE_CONTROLS_PROFILE), source, selectedValue);
        });
        loadSourceSpinner(mode, source, selectedValue);
        source.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> parent, View view, int position, long id) { updateConnectionStatus(); }
            @Override public void onNothingSelected(AdapterView<?> parent) { updateConnectionStatus(); }
        });

        final CheckBox cbEnableVibration = findViewById(R.id.CBEnableVibration);
        cbEnableVibration.setChecked(config.getBoolean("vibration"));

        setOnConfirmCallback(() -> {
            KeyValueSet newConfig = new KeyValueSet();
            newConfig.put("mode", modeToggle.getCheckedRadioButtonId() == R.id.RBExternalController ? GamepadPlayerConfig.MODE_EXTERNAL_CONTROLLER : GamepadPlayerConfig.MODE_CONTROLS_PROFILE);
            newConfig.put("name", source.getSelectedItemPosition() > 0 ? source.getSelectedItem().toString() : "");
            newConfig.put("vibration", cbEnableVibration.isChecked() ? "1" : "0");
            anchor.setTag(newConfig.toString());
        });
    }

    @Override
    protected void onStart() {
        super.onStart();
        if (inputManager != null) inputManager.registerInputDeviceListener(deviceListener, null);
        refreshControllers();
    }

    @Override
    protected void onStop() {
        if (inputManager != null) inputManager.unregisterInputDeviceListener(deviceListener);
        super.onStop();
    }

    private void refreshControllers() {
        if (isShowing() && modeToggle.getCheckedRadioButtonId() == R.id.RBExternalController) {
            // Keep the draft (including a disconnected saved device) untouched.
            String selected = source.getSelectedItemPosition() > 0 ? source.getSelectedItem().toString() : "";
            loadSourceSpinner(GamepadPlayerConfig.MODE_EXTERNAL_CONTROLLER, source, selected);
        }
    }

    private void updateConnectionStatus() {
        if (modeToggle.getCheckedRadioButtonId() != R.id.RBExternalController) {
            connectionStatus.setVisibility(View.GONE);
            return;
        }
        connectionStatus.setVisibility(View.VISIBLE);
        if (source.getSelectedItemPosition() > 0) {
            connectionStatus.setText(connectedNames.contains(source.getSelectedItem().toString())
                    ? R.string.selected_controller_connected : R.string.selected_controller_disconnected);
        } else {
            connectionStatus.setText(connectedNames.isEmpty() ? R.string.no_external_controllers_connected
                    : R.string.external_controllers_available);
        }
    }

    private void loadSourceSpinner(byte mode, Spinner spinner, String selectedValue) {
        Context context = spinner.getContext();
        ArrayList<String> items = new ArrayList<>();
        items.add(context.getString(R.string.auto));
        connectedNames.clear();

        if (mode == GamepadPlayerConfig.MODE_EXTERNAL_CONTROLLER) {
            ArrayList<ExternalController> controllers = ExternalController.getControllers();
            for (ExternalController controller : controllers) {
                connectedNames.add(controller.getName());
                items.add(controller.getName());
            }
        }
        else {
            if (manager == null) manager = new InputControlsManager(context);
            final ArrayList<ControlsProfile> profiles = manager.getProfiles();
            for (ControlsProfile profile : profiles) {
                profile.loadElements(null);
                if (profile.isVirtualGamepad()) items.add(profile.getName());
            }
        }

        if (!selectedValue.isEmpty() && !items.contains(selectedValue)) items.add(selectedValue);
        spinner.setAdapter(new ArrayAdapter<>(context, android.R.layout.simple_spinner_dropdown_item, items));
        AppUtils.setSpinnerSelectionFromValue(spinner, selectedValue);
        updateConnectionStatus();
    }
}
