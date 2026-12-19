package com.oblivion.os;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.Bundle;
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
import com.oblivion.os.widget.WorkspacePickerPanel;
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
    private TextView selectedInfo;
    private TextView selectedState;
    private TextView launchButton;
    private View picker;
    private View chevron;
    private View outsidePicker;
    private final Runnable refreshSession = new Runnable() {
        @Override public void run() {
            if (selectedPanel == null || !isResumed()) return;
            updateSessionStatus();
            if (XServerDisplayActivity.hasContainerSession()) selectedPanel.postDelayed(this, 500);
        }
    };
    private ContainerManager manager;
    private PreloaderDialog preloaderDialog;

    @Override
    public void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setHasOptionsMenu(true);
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
        View view = inflater.inflate(R.layout.containers_fragment, container, false);
        recyclerView = view.findViewById(R.id.RecyclerView);
        emptyState = view.findViewById(R.id.EmptyState);
        selectedPanel = view.findViewById(R.id.SelectedPanel);
        listPanel = view.findViewById(R.id.ContainerListPanel);
        selectedName = view.findViewById(R.id.TVSelectedName);
        selectedInfo = view.findViewById(R.id.TVSelectedInfo);
        selectedState = view.findViewById(R.id.TVSelectedState);

        picker = view.findViewById(R.id.BTWorkspacePicker);
        chevron = view.findViewById(R.id.IVWorkspaceChevron);
        outsidePicker = view.findViewById(R.id.WorkspacePickerScrim);
        launchButton = view.findViewById(R.id.BTSelectedLaunch);
        picker.setOnClickListener(v -> setPickerOpen(listPanel.getVisibility() != View.VISIBLE));
        outsidePicker.setOnClickListener(v -> setPickerOpen(false));
        setPickerOpen(false);
        View dock = view.findViewById(R.id.WorkspaceDockColumn);
        View emptyCard = view.findViewById(R.id.EmptyWorkspaceCard);
        WorkspacePickerPanel shelf = (WorkspacePickerPanel) listPanel;
        AppUtils.padForLauncherActions(view);
        WorkspacePosition placement = new WorkspacePosition(view, dock, view.findViewById(R.id.BTMoveWorkspace));
        View.OnLayoutChangeListener fitDock = (v, left, top, right, bottom, pl, pt, pr, pb) -> {
            int gutter = Math.round(32 * v.getResources().getDisplayMetrics().density);
            int maxWidth = Math.round(356 * v.getResources().getDisplayMetrics().density);
            int usableWidth = view.getWidth() - view.getPaddingLeft() - view.getPaddingRight();
            setWidth(dock, Math.min(maxWidth + gutter, usableWidth));
            setWidth(emptyCard, Math.min(maxWidth, Math.max(1, usableWidth - gutter)));
            int available = view.getHeight() - view.getPaddingTop() - view.getPaddingBottom();
            shelf.setHeightLimit(Math.max(0, available - selectedPanel.getHeight() - dock.getPaddingBottom()));
            placement.apply();
        };
        view.addOnLayoutChangeListener(fitDock);
        dock.addOnLayoutChangeListener(fitDock);
        selectedPanel.addOnLayoutChangeListener(fitDock);
        recyclerView.setLayoutManager(new LinearLayoutManager(recyclerView.getContext()));
        view.findViewById(R.id.BTEmptyCreate).setOnClickListener((v) -> openContainerCreator());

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

    /** Keeps the floating launch card in sync with the selected row. */
    private void updateSelectedPanel() {
        if (selectedPanel == null) return;
        Container selected = getSelectedContainer();
        if (selected == null) {
            selectedPanel.setVisibility(View.GONE);
            return;
        }
        selectedPanel.setVisibility(View.VISIBLE);
        selectedName.setText(selected.getName());
        selectedInfo.setText(getString(R.string.container_summary,
            selected.getScreenSize(), selected.getWineVersion()));
        updateSessionStatus();
    }

    private static void setWidth(View target, int width) {
        if (width <= 0 || target.getLayoutParams().width == width) return;
        ViewGroup.LayoutParams params = target.getLayoutParams();
        params.width = width;
        target.setLayoutParams(params);
    }

    /** Store fractions of available travel, not device pixels, across viewport changes. */
    private static final class WorkspacePosition {
        private static final String KEY_X = "launcher_dock_x";
        private static final String KEY_Y = "launcher_dock_y";
        private final View root, dock;
        private final SharedPreferences prefs;
        private float x, y, downX, downY, startX, startY;
        private static final int NO_POINTER = -1;
        private int pointer = NO_POINTER;
        private boolean dragging;

        WorkspacePosition(View root, View dock, View handle) {
            this.root = root;
            this.dock = dock;
            prefs = PreferenceManager.getDefaultSharedPreferences(root.getContext());
            x = clamp(prefs.getFloat(KEY_X, root.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL ? 0f : 1f));
            y = clamp(prefs.getFloat(KEY_Y, 1f));
            int slop = ViewConfiguration.get(root.getContext()).getScaledTouchSlop();
            handle.setOnClickListener(v -> {
                if (travelX() == 0) y = y < .5f ? 1f : 0f;
                else x = x < .5f ? 1f : 0f;
                apply();
                save();
            });
            handle.setOnTouchListener((v, event) -> {
                switch (event.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        pointer = event.getPointerId(0);
                        downX = event.getRawX();
                        downY = event.getRawY();
                        startX = x;
                        startY = y;
                        dragging = false;
                        v.setPressed(true);
                        return true;
                    case MotionEvent.ACTION_MOVE:
                        if (event.getPointerId(0) != pointer) return true;
                        updateDrag(v, event, slop);
                        return true;
                    case MotionEvent.ACTION_POINTER_UP:
                        if (event.getPointerId(event.getActionIndex()) != pointer) return true;
                        // End the gesture rather than jumping to a second finger.
                        if (dragging) save();
                        dragging = false;
                        pointer = NO_POINTER;
                        v.setPressed(false);
                        return true;
                    case MotionEvent.ACTION_UP:
                        v.setPressed(false);
                        if (pointer == NO_POINTER) return true;
                        updateDrag(v, event, slop);
                        if (dragging) save();
                        else v.performClick();
                        pointer = NO_POINTER;
                        return true;
                    case MotionEvent.ACTION_CANCEL:
                        v.setPressed(false);
                        if (dragging) save();
                        pointer = NO_POINTER;
                        return true;
                    default:
                        return true;
                }
            });
        }

        private void updateDrag(View handle, MotionEvent event, int slop) {
            float dx = event.getRawX() - downX, dy = event.getRawY() - downY;
            if (!dragging && Math.hypot(dx, dy) <= slop) return;
            dragging = true;
            handle.setPressed(false);
            if (travelX() > 0) x = clamp(startX + dx / travelX());
            if (travelY() > 0) y = clamp(startY + dy / travelY());
            apply();
        }

        private float travelX() { return Math.max(0, root.getWidth() - root.getPaddingLeft() - root.getPaddingRight() - dock.getWidth()); }
        private float travelY() { return Math.max(0, root.getHeight() - root.getPaddingTop() - root.getPaddingBottom() - dock.getHeight()); }
        private static float clamp(float value) { return Math.max(0, Math.min(1, value)); }
        private void save() { prefs.edit().putFloat(KEY_X, x).putFloat(KEY_Y, y).apply(); }
        void apply() {
            dock.setTranslationX(root.getPaddingLeft() + x * travelX() - dock.getLeft());
            dock.setTranslationY(root.getPaddingTop() + y * travelY() - dock.getTop());
        }
    }

    private void setPickerOpen(boolean open) {
        listPanel.animate().cancel();
        listPanel.setVisibility(open ? View.VISIBLE : View.GONE);
        listPanel.setAlpha(open ? 0f : 1f);
        if (open) listPanel.animate().alpha(1f).setDuration(150).start();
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
        setPickerOpen(false);
        super.onPause();
    }

    private void updateSessionStatus() {
        Container selected = getSelectedContainer();
        if (selected == null) return;
        XServerDisplayActivity.ContainerPhase phase = XServerDisplayActivity.containerPhase(selected.id);
        String label = getString(phase.label);
        if (!label.contentEquals(selectedState.getText())) selectedState.setText(label);
        launchButton.setEnabled(phase != XServerDisplayActivity.ContainerPhase.STARTING &&
                phase != XServerDisplayActivity.ContainerPhase.STOPPING &&
                (phase == XServerDisplayActivity.ContainerPhase.RUNNING || !XServerDisplayActivity.hasContainerSession()));
        launchButton.setText(phase == XServerDisplayActivity.ContainerPhase.RUNNING ? R.string.workspace_resume : R.string.start_container);
        picker.setContentDescription(getString(listPanel.getVisibility() == View.VISIBLE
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

        public ContainersAdapter(List<Container> data) {
            this.data = data;
            setHasStableIds(true);
            for (int i = 0; i < data.size(); i++) {
                if (data.get(i).id == selectedContainerId) { selectedPosition = i; break; }
            }
            if (!data.isEmpty()) selectedContainerId = data.get(selectedPosition).id;
        }

        @Override
        public final ViewHolder onCreateViewHolder(ViewGroup parent, int viewType) {
            return new ViewHolder(LayoutInflater.from(parent.getContext()).inflate(R.layout.container_list_item, parent, false));
        }

        @Override
        public void onBindViewHolder(final ViewHolder holder, int position) {
            final Container item = data.get(position);
            holder.imageView.setImageResource(R.drawable.icon_container);
            holder.title.setText(item.getName());
            holder.subtitle.setText(getString(R.string.container_summary,
                item.getScreenSize(), item.getWineVersion()));
            holder.itemView.setSelected(position == selectedPosition);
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
