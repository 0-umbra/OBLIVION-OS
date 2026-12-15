package com.oblivion.os;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.Menu;
import android.view.MenuInflater;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.PopupMenu;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.oblivion.os.container.Container;
import com.oblivion.os.container.ContainerManager;
import com.oblivion.os.contentdialog.ContentDialog;
import com.oblivion.os.contentdialog.StorageInfoDialog;
import com.oblivion.os.core.GoogleChromeIntegration;
import com.oblivion.os.core.PreloaderDialog;
import com.oblivion.os.xenvironment.RootFS;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

public class ContainersFragment extends Fragment {
    private RecyclerView recyclerView;
    private View emptyState;
    private ContainerManager manager;
    private PreloaderDialog preloaderDialog;

    @Override
    public void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setHasOptionsMenu(true);
        preloaderDialog = new PreloaderDialog(getActivity());
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        manager = new ContainerManager(getContext());
        loadContainersList();
        ((AppCompatActivity)getActivity()).getSupportActionBar().setTitle(R.string.containers);
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
        View view = inflater.inflate(R.layout.containers_fragment, container, false);
        recyclerView = view.findViewById(R.id.RecyclerView);
        emptyState = view.findViewById(R.id.EmptyState);

        int spanCount = getResources().getConfiguration().screenWidthDp >= 600 ? 2 : 1;
        recyclerView.setLayoutManager(new GridLayoutManager(recyclerView.getContext(), spanCount));
        view.findViewById(R.id.BTCreateContainer).setOnClickListener((v) -> openContainerCreator());
        view.findViewById(R.id.BTEmptyCreate).setOnClickListener((v) -> openContainerCreator());
        return view;
    }

    private void loadContainersList() {
        ArrayList<Container> containers = manager.getContainers();
        recyclerView.setAdapter(new ContainersAdapter(containers));
        boolean isEmpty = containers.isEmpty();
        emptyState.setVisibility(isEmpty ? View.VISIBLE : View.GONE);
        recyclerView.setVisibility(isEmpty ? View.GONE : View.VISIBLE);
    }

    private void openContainerCreator() {
        if (!RootFS.find(getContext()).isValid()) return;
        ((MainActivity)getActivity()).showFragment(new ContainerDetailFragment());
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

        private class ViewHolder extends RecyclerView.ViewHolder {
            private final View runButton;
            private final View menuButton;
            private final ImageView imageView;
            private final TextView title;
            private final TextView subtitle;

            private ViewHolder(View view) {
                super(view);
                this.imageView = view.findViewById(R.id.ImageView);
                this.title = view.findViewById(R.id.TVTitle);
                this.subtitle = view.findViewById(R.id.TVSubtitle);
                this.runButton = view.findViewById(R.id.BTRun);
                this.menuButton = view.findViewById(R.id.BTMenu);
            }
        }

        public ContainersAdapter(List<Container> data) {
            this.data = data;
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
            holder.runButton.setOnClickListener((view) -> runContainer(item));
            holder.menuButton.setOnClickListener((view) -> showListItemMenu(view, item));
        }

        @Override
        public final int getItemCount() {
            return data.size();
        }

        private void showListItemMenu(View anchorView, Container container) {
            MainActivity activity = (MainActivity)getActivity();
            PopupMenu listItemMenu = new PopupMenu(activity, anchorView);
            listItemMenu.inflate(R.menu.container_popup_menu);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) listItemMenu.setForceShowIcon(true);

            listItemMenu.setOnMenuItemClickListener((menuItem) -> {
                switch (menuItem.getItemId()) {
                    case R.id.menu_item_file_manager:
                        activity.showFragment(new ContainerFileManagerFragment(container.id));
                        break;
                    case R.id.menu_item_google_chrome:
                        showGoogleChromeDialog(activity, container);
                        break;
                    case R.id.menu_item_edit:
                        activity.showFragment(new ContainerDetailFragment(container.id));
                        break;
                    case R.id.menu_item_duplicate:
                        ContentDialog.confirm(getContext(), R.string.do_you_want_to_duplicate_this_container, () -> {
                            preloaderDialog.show(R.string.duplicating_container);
                            manager.duplicateContainerAsync(container, () -> {
                                preloaderDialog.close();
                                loadContainersList();
                            });
                        });
                        break;
                    case R.id.menu_item_remove:
                        ContentDialog.confirm(getContext(), R.string.do_you_want_to_remove_this_container, () -> {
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

        private void runContainer(Container container) {
            Activity activity = getActivity();
            Intent intent = new Intent(activity, XServerDisplayActivity.class);
            intent.putExtra("container_id", container.id);
            activity.startActivity(intent);
        }

        private void showGoogleChromeDialog(MainActivity activity, Container container) {
            ContentDialog dialog = new ContentDialog(activity);
            dialog.setTitle(R.string.google_chrome_title);
            dialog.setIcon(R.drawable.icon_popup_menu_download);
            Button confirmButton = dialog.findViewById(R.id.BTConfirm);

            GoogleChromeIntegration.ChromeInstallation installation =
                    GoogleChromeIntegration.findChromeInstallation(container);
            GoogleChromeIntegration.DownloadsLocation downloads =
                    GoogleChromeIntegration.getPreferredDownloadsLocation(container);

            if (installation != null) {
                dialog.setMessage(getString(R.string.google_chrome_installed_message,
                        installation.dosPath,
                        GoogleChromeIntegration.USER_DATA_DOS_PATH,
                        downloads.dosPath));
                confirmButton.setText(R.string.google_chrome_launch_action);
                dialog.setOnConfirmCallback(() -> {
                    GoogleChromeIntegration.syncContainerIntegration(container);
                    File desktopEntry = GoogleChromeIntegration.getDesktopEntryFile(container);
                    Intent intent = new Intent(activity, XServerDisplayActivity.class);
                    intent.putExtra("container_id", container.id);
                    if (desktopEntry.isFile()) {
                        intent.putExtra("shortcut_path", desktopEntry.getPath());
                    }
                    else {
                        intent.putExtra("exec_path", GoogleChromeIntegration.getDesktopShortcutFile(container).getPath());
                    }
                    activity.startActivity(intent);
                });
            }
            else {
                File existingInstaller = GoogleChromeIntegration.findDownloadedInstaller(container);
                if (existingInstaller != null) {
                    dialog.setMessage(getString(R.string.google_chrome_installer_ready_message,
                            existingInstaller.getAbsolutePath()));
                    confirmButton.setText(R.string.google_chrome_install_action);
                    dialog.setOnConfirmCallback(() -> launchChromeInstaller(activity, container, existingInstaller));
                }
                else {
                    dialog.setMessage(getString(R.string.google_chrome_missing_message, downloads.dosPath));
                    confirmButton.setText(R.string.google_chrome_download_action);
                    dialog.setOnConfirmCallback(() ->
                            GoogleChromeIntegration.downloadOfficialInstaller(activity, container, (installerFile) -> {
                                if (installerFile != null) {
                                    launchChromeInstaller(activity, container, installerFile);
                                }
                                else {
                                    ContentDialog errorDialog = new ContentDialog(activity);
                                    errorDialog.setTitle(R.string.google_chrome_title);
                                    errorDialog.setMessage(R.string.google_chrome_download_failed);
                                    errorDialog.findViewById(R.id.BTCancel).setVisibility(View.GONE);
                                    errorDialog.show();
                                }
                            }));
                }
            }
            dialog.show();
        }

        private void launchChromeInstaller(Activity activity, Container container, File installerFile) {
            File installerShortcut = GoogleChromeIntegration.createInstallerShortcut(container, installerFile);
            Intent intent = new Intent(activity, XServerDisplayActivity.class);
            intent.putExtra("container_id", container.id);
            intent.putExtra("exec_path", installerShortcut.getPath());
            activity.startActivity(intent);
        }
    }
}
