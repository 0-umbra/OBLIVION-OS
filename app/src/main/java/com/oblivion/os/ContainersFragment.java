package com.oblivion.os;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.Bundle;
import android.view.HapticFeedbackConstants;
import android.view.LayoutInflater;
import android.view.Menu;
import android.view.MenuInflater;
import android.view.MenuItem;
import android.view.MotionEvent;
import android.view.ViewConfiguration;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.PopupMenu;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.view.ViewCompat;
import androidx.fragment.app.Fragment;
import androidx.preference.PreferenceManager;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.oblivion.os.container.Container;
import com.oblivion.os.container.ContainerManager;
import com.oblivion.os.contentdialog.ContentDialog;
import com.oblivion.os.contentdialog.StorageInfoDialog;
import com.oblivion.os.core.PreloaderDialog;
import com.oblivion.os.core.AppUtils;
import com.oblivion.os.xenvironment.RootFS;

import java.util.ArrayList;
import java.util.List;

public class ContainersFragment extends Fragment {
    private RecyclerView recyclerView;
    private View emptyState;
    private View selectedPanel;
    private View listPanel;
    private int selectedContainerId;
    private TextView selectedName;
    private TextView selectedInfo, selectedRuntime, stationStatus;
    private WorkspacePosition placement;
    private TextView launchButton;
    private View picker;
    private View chevron;
    private View outsidePicker;
    private final Runnable refreshSession = new Runnable() {
        @Override public void run() {
            if (selectedPanel == null || !isResumed()) return;
            updateSessionStatus();
            RecyclerView.Adapter<?> adapter = recyclerView.getAdapter();
            if (library && adapter instanceof ContainersAdapter) ((ContainersAdapter) adapter).refreshStatuses();
            if (XServerDisplayActivity.hasContainerSession()) selectedPanel.postDelayed(this, 500);
        }
    };
    private boolean library;
    public ContainersFragment libraryPage() {
        Bundle args = new Bundle();
        args.putBoolean("library", true);
        setArguments(args);
        return this;
    }
    private ContainerManager manager;
    private PreloaderDialog preloaderDialog;

    @Override
    public void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        library = getArguments() != null && getArguments().getBoolean("library");
        setHasOptionsMenu(!library);
        if (savedInstanceState != null) selectedContainerId = savedInstanceState.getInt("selected_container_id");
        preloaderDialog = new PreloaderDialog(getActivity());
    }

    @Override
    public void onSaveInstanceState(@NonNull Bundle state) {
        state.putInt("selected_container_id", selectedContainerId);
        super.onSaveInstanceState(state);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        manager = new ContainerManager(getContext());
        loadContainersList();
        AppCompatActivity activity = (AppCompatActivity)getActivity();
        if (activity != null && activity.getSupportActionBar() != null) activity.getSupportActionBar().setTitle(R.string.app_name);
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
        View view = inflater.inflate(library ? R.layout.premium_container_library : R.layout.containers_fragment, container, false);
        recyclerView = view.findViewById(R.id.RecyclerView);
        emptyState = view.findViewById(R.id.EmptyState);
        selectedPanel = view.findViewById(R.id.SelectedPanel);
        listPanel = view.findViewById(R.id.ContainerListPanel);
        selectedName = view.findViewById(R.id.TVSelectedName);
        selectedInfo = view.findViewById(R.id.TVSelectedInfo);
        selectedRuntime = view.findViewById(R.id.TVStationRuntime);
        stationStatus = view.findViewById(R.id.TVStationStatus);

        picker = view.findViewById(R.id.BTWorkspacePicker);
        chevron = view.findViewById(R.id.IVWorkspaceChevron);
        outsidePicker = view.findViewById(R.id.WorkspacePickerScrim);
        launchButton = view.findViewById(R.id.BTSelectedLaunch);
        com.oblivion.os.core.WorkspaceMotion.press(launchButton);
        if (!library) {
            picker.setOnClickListener(v -> setPickerOpen(listPanel.getVisibility() != View.VISIBLE));
            outsidePicker.setOnClickListener(v -> setPickerOpen(false));
            setPickerOpen(false);
            View dock = view.findViewById(R.id.WorkspaceDockColumn);
            View console = view.findViewById(R.id.LaunchConsole);
            placement = new WorkspacePosition(console, dock, picker);
            // WorkspaceHomeLayout measures widths before layout, so new fragments
            // and inset changes use the same available travel when restoring a position.
            View.OnLayoutChangeListener positionDock = (v, l, t, r, b, ol, ot, or, ob) -> placement.apply();
            console.addOnLayoutChangeListener(positionDock);
            dock.addOnLayoutChangeListener(positionDock);
        }
        recyclerView.setLayoutManager(new LinearLayoutManager(recyclerView.getContext()));
        view.findViewById(library ? R.id.BTLibraryCreate : R.id.BTEmptyCreate).setOnClickListener(v -> openContainerCreator());

        view.findViewById(R.id.BTSelectedLaunch).setOnClickListener((v) -> {
            Container selected = getSelectedContainer();
            if (selected != null) runContainer(selected);
        });
        view.findViewById(R.id.BTSelectedEdit).setOnClickListener((v) -> {
            Container selected = getSelectedContainer();
            MainActivity activity = (MainActivity)getActivity();
            if (selected != null && activity != null) {
                activity.showFragment(new ContainerDetailFragment(selected.id));
            }
        });
        return view;
    }

    private void loadContainersList() {
        ArrayList<Container> containers = manager.getContainers();
        ContainersAdapter adapter = new ContainersAdapter(containers);
        recyclerView.setAdapter(adapter);
        boolean isEmpty = containers.isEmpty();
        emptyState.setVisibility(isEmpty ? View.VISIBLE : View.GONE);
        setPickerOpen(false);
        if (selectedPanel != null) selectedPanel.setVisibility(isEmpty ? View.GONE : View.VISIBLE);
        updateSelectedPanel();
    }

    private Container getSelectedContainer() {
        RecyclerView.Adapter<?> adapter = recyclerView.getAdapter();
        if (!(adapter instanceof ContainersAdapter)) return null;
        ContainersAdapter containersAdapter = (ContainersAdapter)adapter;
        int position = containersAdapter.selectedPosition;
        if (position < 0 || position >= containersAdapter.getItemCount()) return null;
        return containersAdapter.data.get(position);
    }

    /** Keeps the launch console in sync with the selected row. */
    private void updateSelectedPanel() {
        if (selectedPanel == null) return;
        Container selected = getSelectedContainer();
        if (selected == null) {
            selectedPanel.setVisibility(View.GONE);
            return;
        }
        selectedPanel.setVisibility(View.VISIBLE);
        selectedName.setText(selected.getName());
        if (library) selectedInfo.setText(getString(R.string.container_summary, selected.getScreenSize(), selected.getWineVersion()));
        else {
            selectedInfo.setText(selected.getScreenSize());
            selectedRuntime.setText(selected.getWineVersion());
        }
        updateSessionStatus();
    }

    /** Store fractions of available travel, not device pixels, across viewport changes. */
    private static final class WorkspacePosition {
        private static final String KEY_X = "launcher_dock_x";
        private static final String KEY_Y = "launcher_dock_y";
        private static final long HOLD_MS = 2000;
        private final View root, dock, selector;
        private final SharedPreferences prefs;
        private final int slop;
        private float x, y, downX, downY, startX, startY;
        private boolean pending, dragging, keepClearOfPip;
        private final Runnable activate = this::activateDrag;

        WorkspacePosition(View root, View dock, View selector) {
            this.root = root;
            this.dock = dock;
            this.selector = selector;
            prefs = PreferenceManager.getDefaultSharedPreferences(root.getContext());
            // New installs place the complete selected-container glass console at bottom-right.
            // Existing manually positioned consoles retain their saved fractions.
            x = clamp(prefs.getFloat(KEY_X, root.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL ? 0f : 1f));
            y = clamp(prefs.getFloat(KEY_Y, 1f));
            slop = ViewConfiguration.get(root.getContext()).getScaledTouchSlop();
            ViewCompat.addAccessibilityAction(selector, root.getResources().getString(R.string.move_workspace), (v, args) -> {
                if (travelX() == 0) {
                    if (keepClearOfPip) return false;
                    y = y < .5f ? 1f : 0f;
                } else x = x < .5f ? 1f : 0f;
                apply();
                save();
                return true;
            });
            selector.setOnTouchListener((v, event) -> {
                switch (event.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        cancel();
                        downX = event.getRawX();
                        downY = event.getRawY();
                        startX = x;
                        startY = y;
                        pending = true;
                        v.setPressed(true);
                        v.postDelayed(activate, HOLD_MS);
                        break;
                    case MotionEvent.ACTION_MOVE:
                        if (dragging) move(event);
                        else if (pending && movedBeyondSlop(event)) cancel();
                        break;
                    case MotionEvent.ACTION_UP:
                        boolean click = pending && !movedBeyondSlop(event);
                        if (dragging) {
                            move(event);
                            save();
                            dragging = false;
                        }
                        cancel();
                        if (click) v.performClick();
                        break;
                    case MotionEvent.ACTION_POINTER_DOWN:
                    case MotionEvent.ACTION_CANCEL:
                        cancel();
                        break;
                    default:
                        break;
                }
                return true;
            });
        }

        private void activateDrag() {
            if (!pending || !selector.isShown() || !selector.hasWindowFocus()) { cancel(); return; }
            pending = false;
            dragging = true;
            selector.getParent().requestDisallowInterceptTouchEvent(true);
            selector.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
            selector.setAlpha(.78f);
        }

        private boolean movedBeyondSlop(MotionEvent event) {
            return Math.hypot(event.getRawX() - downX, event.getRawY() - downY) > slop;
        }

        private void move(MotionEvent event) {
            if (travelX() > 0) x = clamp(startX + (event.getRawX() - downX) / travelX());
            if (!keepClearOfPip && travelY() > 0) y = clamp(startY + (event.getRawY() - downY) / travelY());
            apply();
        }

        void cancel() {
            selector.removeCallbacks(activate);
            pending = false;
            if (dragging) {
                dragging = false;
                x = startX;
                y = startY;
                apply();
            }
            if (selector.getParent() != null) selector.getParent().requestDisallowInterceptTouchEvent(false);
            selector.setPressed(false);
            selector.setAlpha(1f);
        }

        private float travelX() { return Math.max(0, root.getWidth() - root.getPaddingLeft() - root.getPaddingRight() - dock.getWidth()); }
        private float travelY() { return Math.max(0, root.getHeight() - root.getPaddingTop() - root.getPaddingBottom() - dock.getHeight()); }
        private static float clamp(float value) { return Math.max(0, Math.min(1, value)); }
        private void save() { prefs.edit().putFloat(KEY_X, x).putFloat(KEY_Y, y).apply(); }
        void keepClearOfPip(boolean enabled) {
            if (keepClearOfPip == enabled) return;
            cancel();
            keepClearOfPip = enabled;
            apply();
        }
        void apply() {
            dock.setTranslationX(root.getPaddingLeft() + x * travelX() - dock.getLeft());
            dock.setTranslationY(root.getPaddingTop() + (keepClearOfPip ? 0f : y * travelY()) - dock.getTop());
        }
    }

    private void setPickerOpen(boolean open) {
        if (listPanel == null) return;
        listPanel.animate().cancel();
        listPanel.setVisibility(open ? View.VISIBLE : View.GONE);
        boolean animate = open && com.oblivion.os.core.WorkspaceMotion.enabled(listPanel.getContext());
        listPanel.setAlpha(animate ? .82f : 1f);
        if (animate) listPanel.animate().alpha(1f).setDuration(com.oblivion.os.core.WorkspaceMotion.duration(listPanel.getContext(), 150)).start();
        outsidePicker.setVisibility(open ? View.VISIBLE : View.GONE);
        chevron.setRotation(open ? 180 : 0);
        picker.setContentDescription(getString(open ? R.string.close_workspace_picker : R.string.workspace_picker_summary,
                selectedName.getText()));
    }

    boolean dismissPicker() {
        if (listPanel == null || listPanel.getVisibility() != View.VISIBLE) return false;
        setPickerOpen(false);
        return true;
    }

    @Override public void onResume() {
        super.onResume();
        refreshSession.run();
    }

    @Override public void onPause() {
        selectedPanel.removeCallbacks(refreshSession);
        if (placement != null) placement.cancel();
        setPickerOpen(false);
        super.onPause();
    }

    private void updateSessionStatus() {
        Container selected = getSelectedContainer();
        if (selected == null) return;
        XServerDisplayActivity.ContainerPhase phase = XServerDisplayActivity.containerPhase(selected.id);
        if (stationStatus != null) {
            int status = XServerDisplayActivity.hasContainerSession() ? R.string.station_busy : R.string.station_ready;
            if (phase == XServerDisplayActivity.ContainerPhase.RUNNING) status = R.string.station_running;
            else if (phase == XServerDisplayActivity.ContainerPhase.STARTING) status = R.string.station_starting;
            else if (phase == XServerDisplayActivity.ContainerPhase.STOPPING) status = R.string.station_stopping;
            stationStatus.setText(status);
            stationStatus.setTextColor(AppUtils.getThemeColor(requireContext(), status == R.string.station_running
                    ? R.attr.colorSuccess : R.attr.colorSecondaryText));
        }
        // Android places PiP in the lower corner by default, over the dock's return button.
        // Avoid that corner only for the pinned session; never overwrite the saved position.
        if (placement != null) placement.keepClearOfPip(phase == XServerDisplayActivity.ContainerPhase.RUNNING
                && XServerDisplayActivity.isContainerPinned(selected.id));
        launchButton.setEnabled(phase != XServerDisplayActivity.ContainerPhase.STARTING &&
                phase != XServerDisplayActivity.ContainerPhase.STOPPING &&
                (phase == XServerDisplayActivity.ContainerPhase.RUNNING || !XServerDisplayActivity.hasContainerSession()));
        launchButton.setText(phase == XServerDisplayActivity.ContainerPhase.RUNNING ? R.string.workspace_resume : R.string.start_container);
        if (picker != null) picker.setContentDescription(getString(listPanel.getVisibility() == View.VISIBLE
                ? R.string.close_workspace_picker : R.string.workspace_picker_summary, selected.getName()));
    }

    private void runContainer(Container container) {
        Activity activity = getActivity();
        if (activity == null) return;
        Intent intent = new Intent(activity, XServerDisplayActivity.class);
        boolean resume = XServerDisplayActivity.containerPhase(container.id) == XServerDisplayActivity.ContainerPhase.RUNNING;
        if (!resume) intent.putExtra("container_id", container.id);
        if (!resume && XServerDisplayActivity.hasContainerSession()) return;
        activity.startActivity(intent);
    }

    private void openContainerCreator() {
        Context context = getContext();
        MainActivity activity = (MainActivity)getActivity();
        if (context == null || activity == null || !RootFS.find(context).isValid()) return;
        activity.showFragment(new ContainerDetailFragment());
    }

    @Override
    public void onCreateOptionsMenu(Menu menu, MenuInflater menuInflater) {
        menuInflater.inflate(R.menu.containers_menu, menu);
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem menuItem) {
        if (menuItem.getItemId() == R.id.menu_item_add) {
            openContainerCreator();
            return true;
        }
        else return super.onOptionsItemSelected(menuItem);
    }

    private class ContainersAdapter extends RecyclerView.Adapter<ContainersAdapter.ViewHolder> {
        private final List<Container> data;
        // Reference-style selected state: one row is always visibly selected.
        private int selectedPosition = 0;

        private class ViewHolder extends RecyclerView.ViewHolder {
            private final View menuButton;
            private final ImageView imageView;
            private final TextView title;
            private final TextView subtitle;

            private ViewHolder(View view) {
                super(view);
                this.imageView = view.findViewById(R.id.ImageView);
                this.title = view.findViewById(R.id.TVTitle);
                this.subtitle = view.findViewById(R.id.TVSubtitle);
                this.menuButton = view.findViewById(R.id.BTMenu);
            }
        }

        private final XServerDisplayActivity.ContainerPhase[] phases;
        private boolean hasSession;

        public ContainersAdapter(List<Container> data) {
            this.data = data;
            this.phases = library ? new XServerDisplayActivity.ContainerPhase[data.size()] : null;
            if (phases != null) {
                hasSession = XServerDisplayActivity.hasContainerSession();
                for (int i = 0; i < data.size(); i++) phases[i] = XServerDisplayActivity.containerPhase(data.get(i).id);
            }
            setHasStableIds(true);
            for (int i = 0; i < data.size(); i++) {
                if (data.get(i).id == selectedContainerId) { selectedPosition = i; break; }
            }
            if (!data.isEmpty()) selectedContainerId = data.get(selectedPosition).id;
        }

        void refreshStatuses() {
            boolean sessionNow = XServerDisplayActivity.hasContainerSession();
            boolean availabilityChanged = sessionNow != hasSession;
            hasSession = sessionNow;
            for (int i = 0; i < data.size(); i++) {
                XServerDisplayActivity.ContainerPhase phase = XServerDisplayActivity.containerPhase(data.get(i).id);
                if (phase != phases[i] || availabilityChanged) {
                    phases[i] = phase;
                    notifyItemChanged(i);
                }
            }
        }

        @Override
        public final ViewHolder onCreateViewHolder(ViewGroup parent, int viewType) {
            return new ViewHolder(LayoutInflater.from(parent.getContext()).inflate(library ? R.layout.premium_container_list_item : R.layout.container_list_item, parent, false));
        }

        @Override
        public void onBindViewHolder(final ViewHolder holder, int position) {
            final Container item = data.get(position);
            holder.imageView.setImageResource(R.drawable.icon_container);
            holder.title.setText(item.getName());
            holder.subtitle.setText(getString(R.string.container_summary,
                item.getScreenSize(), item.getWineVersion()));
            holder.itemView.setSelected(position == selectedPosition);
            if (library) {
                XServerDisplayActivity.ContainerPhase phase = phases[position];
                TextView status = holder.itemView.findViewById(R.id.TVContainerPhase);
                status.setText(phase.label);
                View run = holder.itemView.findViewById(R.id.BTLibraryRun);
                run.setContentDescription(getString(phase == XServerDisplayActivity.ContainerPhase.RUNNING
                        ? R.string.workspace_resume : R.string.start_container) + ": " + item.getName());
                run.setEnabled(phase == XServerDisplayActivity.ContainerPhase.RUNNING || !XServerDisplayActivity.hasContainerSession());
                run.setOnClickListener(v -> runContainer(item));
            }
            final int rowPosition = position;
            holder.itemView.setOnClickListener((view) -> {
                setPickerOpen(false);
                if (rowPosition == selectedPosition) return;
                int previous = selectedPosition;
                selectedPosition = rowPosition;
                selectedContainerId = item.id;
                notifyItemChanged(previous);
                notifyItemChanged(selectedPosition);
                updateSelectedPanel();
            });
            // Launch lives on the floating card for the selected container;
            // every row keeps its management overflow.
            holder.menuButton.setOnClickListener((view) -> showListItemMenu(view, item));
        }

        @Override
        public long getItemId(int position) { return data.get(position).id; }

        @Override
        public final int getItemCount() {
            return data.size();
        }

        private void showListItemMenu(View anchorView, Container container) {
            final MainActivity activity = (MainActivity)getActivity();
            final Context context = getContext();
            if (activity == null || context == null) return;
            PopupMenu listItemMenu = new PopupMenu(activity, anchorView);
            listItemMenu.inflate(R.menu.container_popup_menu);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) listItemMenu.setForceShowIcon(true);

            listItemMenu.setOnMenuItemClickListener((menuItem) -> {
                switch (menuItem.getItemId()) {
                    case R.id.menu_item_file_manager:
                        activity.showFragment(new ContainerFileManagerFragment(container.id));
                        break;
                    case R.id.menu_item_edit:
                        activity.showFragment(new ContainerDetailFragment(container.id));
                        break;
                    case R.id.menu_item_duplicate:
                        ContentDialog.confirm(context, R.string.do_you_want_to_duplicate_this_container, () -> {
                            preloaderDialog.show(R.string.duplicating_container);
                            manager.duplicateContainerAsync(container, () -> {
                                preloaderDialog.close();
                                loadContainersList();
                            });
                        });
                        break;
                    case R.id.menu_item_remove:
                        ContentDialog.confirm(context, R.string.do_you_want_to_remove_this_container, () -> {
                            preloaderDialog.show(R.string.removing_container);
                            manager.removeContainerAsync(container, () -> {
                                preloaderDialog.close();
                                loadContainersList();
                            });
                        });
                        break;
                    case R.id.menu_item_info:
                        (new StorageInfoDialog(activity, container)).show();
                        break;
                }
                return true;
            });
            listItemMenu.show();
        }
    }
}
