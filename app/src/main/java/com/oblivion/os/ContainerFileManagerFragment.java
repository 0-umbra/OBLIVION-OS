package com.oblivion.os;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.os.Build;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.Menu;
import android.view.MenuInflater;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.PopupMenu;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.ActionBar;
import androidx.appcompat.app.AppCompatActivity;
import androidx.recyclerview.widget.RecyclerView;

import com.oblivion.os.container.Container;
import com.oblivion.os.container.FileInfo;
import com.oblivion.os.contentdialog.ContentDialog;
import com.oblivion.os.contentdialog.FileInfoDialog;
import com.oblivion.os.core.AppUtils;
import com.oblivion.os.core.FileUtils;
import com.oblivion.os.core.GuestLaunchFormat;
import com.oblivion.os.core.StringUtils;
import com.oblivion.os.core.WineUtils;
import com.oblivion.os.win32.MSIcon;
import com.oblivion.os.win32.MSLink;
import com.oblivion.os.win32.PEParser;
import com.oblivion.os.xenvironment.RootFS;

import java.io.File;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;

public class ContainerFileManagerFragment extends BaseFileManagerFragment<FileInfo> {
    private int containerId;
    private Container container;

    public ContainerFileManagerFragment() {}

    public ContainerFileManagerFragment(int containerId) {
        this(containerId, null);
    }

    public ContainerFileManagerFragment(int containerId, String startPath) {
        Bundle args = new Bundle();
        args.putInt("container_id", containerId);
        args.putString("start_path", startPath);
        setArguments(args);
    }

    @Override
    public void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        Bundle args = getArguments();
        containerId = args != null ? args.getInt("container_id") : 0;
        container = manager.getContainerById(containerId);
        viewStyle = ViewStyle.valueOf(preferences.getString("container_file_manager_view_style", "GRID"));
        
        String startPath = args != null ? args.getString("start_path") : null;
        if (startPath != null && container != null) setCurrentWorkingPath(WineUtils.unixToDOSPath(startPath, container));
    }

    @Override
    public void refreshContent() {
        super.refreshContent();

        FileInfo parent = !folderStack.isEmpty() ? folderStack.peek() : null;
        ArrayList<FileInfo> files = container != null ? manager.loadFiles(container, parent) : new ArrayList<>();
        recyclerView.setAdapter(new FileInfoAdapter(files));
        emptyTextView.setVisibility(files.isEmpty() ? View.VISIBLE : View.GONE);
        updateActionBarTitle();
    }

    @Override
    public void onCreateOptionsMenu(Menu menu, MenuInflater menuInflater) {
        menuInflater.inflate(R.menu.container_file_manager_menu, menu);
        refreshViewStyleMenuItem(menu.findItem(R.id.menu_item_view_style));
    }

    private void createFolder() {
        clearClipboard();
        if (folderStack.isEmpty()) return;

        ContentDialog.prompt(getContext(), R.string.new_folder, null, (name) -> {
            File file = new File(folderStack.peek().toFile(), name);
            if (file.isDirectory()) {
                AppUtils.showToast(getContext(), R.string.there_already_file_with_that_name);
            }
            else {
                file.mkdir();
                refreshContent();
            }
        });
    }

    private void instantiateClipboard(FileInfo file, boolean cutMode) {
        clearClipboard();
        clipboard = new Clipboard(new File[]{new File(file.path)}, cutMode);
        pasteButton.setVisibility(View.VISIBLE);
    }

    private void addFavorite(FileInfo file) {
        Context context = getContext();
        File favoritesDir = new File(container.getUserDir(), context.getString(R.string.favorites));
        File targetFile = new File(favoritesDir, FileUtils.getBasename(file.name)+".lnk");

        if (!targetFile.exists()) {
            MSLink.LinkInfo linkInfo = new MSLink.LinkInfo();
            linkInfo.targetPath = WineUtils.unixToDOSPath(file.path, container);
            linkInfo.isDirectory = file.type == FileInfo.Type.DIRECTORY;
            boolean success = MSLink.createFile(linkInfo, targetFile);
            if (success) AppUtils.showToast(context, R.string.file_added_to_favorites);
        }
    }

    @Override
    protected void pasteFiles() {
        if (folderStack.isEmpty()) {
            clearClipboard();
            AppUtils.showToast(getContext(), R.string.you_cannot_paste_files_here);
            return;
        }

        clipboard.targetDir = folderStack.peek().toFile();
        super.pasteFiles();
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem menuItem) {
        int itemId = menuItem.getItemId();
        switch (itemId) {
            case R.id.menu_item_home:
                folderStack.clear();
                refreshContent();
                return true;
            case R.id.menu_item_view_style:
                setViewStyle(viewStyle == ViewStyle.GRID ? ViewStyle.LIST : ViewStyle.GRID);
                preferences.edit().putString("container_file_manager_view_style", viewStyle.name()).apply();
                refreshViewStyleMenuItem(menuItem);
                return true;
            case R.id.menu_item_new_folder:
                createFolder();
                return true;
            default:
                return super.onOptionsItemSelected(menuItem);
        }
    }

    private void setCurrentWorkingPath(String dosPath) {
        dosPath = StringUtils.removeEndSlash(dosPath);
        String[] names = dosPath.split("\\\\");
        String basePath = "";

        folderStack.clear();
        for (String name : names) {
            if (!name.isEmpty()) {
                dosPath = WineUtils.dosToUnixPath(basePath+name, container);
                if (basePath.isEmpty() && name.matches("[A-Za-z]:")) {
                    folderStack.push(new FileInfo(container, name, dosPath, FileInfo.Type.DRIVE));
                }
                else folderStack.push(new FileInfo(container, dosPath, FileInfo.Type.DIRECTORY));
                basePath += name+"\\";
            }
        }

        updateActionBarTitle();
    }

    private String getCurrentWorkingPath() {
        if (!folderStack.isEmpty()) {
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < folderStack.size(); i++) {
                if (i > 0) sb.append("\\");
                sb.append(folderStack.elementAt(i).getDisplayName());
            }

            if (folderStack.size() == 1) sb.append("\\");
            return sb.toString();
        }
        else return "";
    }

    private void updateActionBarTitle() {
        AppCompatActivity activity = (AppCompatActivity)getActivity();
        ActionBar actionBar = activity != null ? activity.getSupportActionBar() : null;
        if (actionBar != null) {
            actionBar.setTitle(getHomeTitle());
            actionBar.setSubtitle(folderStack.isEmpty() ? (container == null ? null : container.getName()) : getCurrentWorkingPath());
        }
    }

    @Override
    public void onDestroyView() {
        AppCompatActivity activity = (AppCompatActivity)getActivity();
        ActionBar actionBar = activity != null ? activity.getSupportActionBar() : null;
        if (actionBar != null) actionBar.setSubtitle(null);
        super.onDestroyView();
    }

    @Override
    protected String getHomeTitle() {
        return getString(R.string.file_manager);
    }

    private static class LoadIconTask {
        private final Executor executor = Executors.newSingleThreadExecutor();
        private final ContainerFileManagerFragment fragment;
        private final WeakReference<ImageView> imageViewWeakRef;
        private boolean canceled = false;

        private LoadIconTask(ContainerFileManagerFragment fragment, ImageView imageView) {
            this.fragment = fragment;
            this.imageViewWeakRef = new WeakReference<>(imageView);
        }

        public void loadAsync(FileInfo file) {
            executor.execute(() -> {
                final Object icon = fragment.getIconForFile(file);
                final ImageView imageView = imageViewWeakRef.get();
                if (imageView != null && !canceled) {
                    imageView.post(() -> {
                        if (canceled) return;
                        if (icon instanceof Bitmap) {
                            imageView.setImageBitmap((Bitmap)icon);
                        }
                        else imageView.setImageResource((Integer)icon);
                    });
                }
            });
        }

        public void cancel() {
            canceled = true;
        }
    }

    private class FileInfoAdapter extends RecyclerView.Adapter<FileInfoAdapter.ViewHolder> {
        private final List<FileInfo> data;

        private class ViewHolder extends RecyclerView.ViewHolder {
            private final ImageView runButton;
            private final ImageView menuButton;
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

        public FileInfoAdapter(List<FileInfo> data) {
            this.data = data;
        }

        @NonNull
        @Override
        public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            int resource = viewStyle == ViewStyle.LIST ? R.layout.file_list_item : R.layout.file_grid_item;
            return new ViewHolder(LayoutInflater.from(parent.getContext()).inflate(resource, parent, false));
        }

        @Override
        public void onBindViewHolder(@NonNull ViewHolder holder, int position) {
            Context context = getContext();
            final FileInfo item = data.get(position);

            FileInfo.Type type = item.type;
            if (item.type == FileInfo.Type.DRIVE) {
                String driveText = getContext().getString(R.string.drive);
                holder.title.setText(driveText+" ("+item.name+")");
            }
            else {
                MSLink.LinkInfo linkInfo = item.getLinkinfo();
                if (linkInfo != null && linkInfo.isDirectory) type = FileInfo.Type.DIRECTORY;
                holder.title.setText(item.getDisplayName());
            }

            holder.subtitle.setVisibility(View.GONE);
            holder.runButton.setImageResource(R.drawable.icon_open);

            if (type == FileInfo.Type.DIRECTORY && !folderStack.isEmpty()) {
                holder.subtitle.setText(item.getItemCount()+" "+context.getString(R.string.items));
                holder.subtitle.setVisibility(View.VISIBLE);
            }
            else if (type == FileInfo.Type.FILE) {
                holder.runButton.setImageResource(R.drawable.icon_run);
                holder.subtitle.setText(StringUtils.formatBytes(item.getSize()));
                holder.subtitle.setVisibility(View.VISIBLE);
            }

            if (type == FileInfo.Type.FILE) {
                holder.imageView.setImageResource(R.drawable.container_file);
                LoadIconTask loadIconTask = (LoadIconTask)holder.imageView.getTag();
                if (loadIconTask != null) loadIconTask.cancel();

                loadIconTask = new LoadIconTask(ContainerFileManagerFragment.this, holder.imageView);
                loadIconTask.loadAsync(item);
                holder.imageView.setTag(loadIconTask);
            }
            else holder.imageView.setImageResource((Integer)getIconForFile(item));

            holder.imageView.setOnClickListener((v) -> openFile(item));
            holder.runButton.setOnClickListener((v) -> openFile(item));
            holder.menuButton.setOnClickListener((v) -> showListItemMenu(v, item));
        }

        @Override
        public final int getItemCount() {
            return data.size();
        }

        private void showListItemMenu(View anchorView, final FileInfo file) {
            final Context context = getContext();
            if (context == null) return;
            PopupMenu listItemMenu = new PopupMenu(context, anchorView);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) listItemMenu.setForceShowIcon(true);

            listItemMenu.inflate(R.menu.file_manager_popup_menu);

            Menu menu = listItemMenu.getMenu();
            menu.add(0, R.id.container_file_open, 0, R.string.container_file_open);
            menu.findItem(R.id.menu_item_settings).setVisible(false);
            menu.findItem(R.id.menu_item_file_location).setVisible(false);

            if (folderStack.isEmpty()) {
                menu.findItem(R.id.menu_item_cut).setVisible(false);
                menu.findItem(R.id.menu_item_remove).setVisible(false);
                menu.findItem(R.id.menu_item_rename).setVisible(false);
                menu.findItem(R.id.menu_item_add_favorite).setVisible(false);
            }
            else if (folderStack.peek().name.equals("Favorites")) {
                menu.findItem(R.id.menu_item_add_favorite).setVisible(false);
            }

            listItemMenu.setOnMenuItemClickListener((menuItem) -> {
                int itemId = menuItem.getItemId();
                switch (itemId) {
                    case R.id.container_file_open:
                        openFile(file);
                        break;
                    case R.id.menu_item_copy:
                    case R.id.menu_item_cut:
                        instantiateClipboard(file, itemId == R.id.menu_item_cut);
                        break;
                    case R.id.menu_item_remove:
                        clearClipboard();
                        ContentDialog.confirm(context, R.string.do_you_want_to_remove_this_file, () -> removeFile(file.toFile()));
                        break;
                    case R.id.menu_item_rename:
                        clearClipboard();
                        ContentDialog.prompt(context, R.string.rename, file.name, (newName) -> {
                            file.renameTo(newName);
                            refreshContent();
                        });
                        break;
                    case R.id.menu_item_add_favorite:
                        addFavorite(file);
                        break;
                    case R.id.menu_item_info:
                        (new FileInfoDialog(context, file, container)).show();
                        break;
                }
                return true;
            });
            listItemMenu.show();
        }

        private void openFile(FileInfo file) {
            Activity activity = getActivity();
            MSLink.LinkInfo linkInfo = file.getLinkinfo();
            boolean isFile = linkInfo != null ? !linkInfo.isDirectory : file.type == FileInfo.Type.FILE;

            if (isFile) {
                if (activity == null) return;
                final String extension = FileUtils.getExtension(file.toFile().getName()).toLowerCase(java.util.Locale.ROOT);
                FILE_PREFLIGHT.execute(() -> {
                    GuestLaunchFormat format = GuestLaunchFormat.inspect(file.toFile());
                    java.io.File linkTarget = format.kind == GuestLaunchFormat.Kind.LINK ? file.getLinkFile() : null;
                    GuestLaunchFormat rejected = format.blocksOpen(extension) ? format : null;
                    if (rejected == null && linkTarget != null && linkTarget.isFile()) {
                        GuestLaunchFormat target = GuestLaunchFormat.inspect(linkTarget);
                        if (target.blocksOpen(FileUtils.getExtension(linkTarget.getName()))) rejected = target;
                    }
                    final GuestLaunchFormat blocked = rejected;
                    activity.runOnUiThread(() -> {
                        if (getActivity() != activity || !isResumed() || activity.isFinishing()) return;
                        if (blocked != null) {
                            showLaunchWarning(activity, blocked);
                            return;
                        }
                        Intent intent = new Intent(activity, XServerDisplayActivity.class);
                        intent.putExtra("container_id", container.id);
                        intent.putExtra("exec_path", file.path);
                        // A renamed PE is dispatched by the checked Windows worker, not its file association.
                        intent.putExtra(XServerDisplayActivity.OPEN_GUEST_DOCUMENT,
                                !(format.kind == GuestLaunchFormat.Kind.PE && extension.equals("exe")) &&
                                !extension.equals("bat") && !extension.equals("cmd"));
                        activity.startActivity(intent);
                    });
                });
            }
            else {
                folderStack.push(file);
                refreshContent();
            }
        }
    }

    private static final java.util.concurrent.Executor FILE_PREFLIGHT =
            java.util.concurrent.Executors.newSingleThreadExecutor();

    private static void showLaunchWarning(Activity activity, GuestLaunchFormat format) {
        String message;
        switch (format.kind) {
            case ELF:
                message = activity.getString(R.string.container_launch_elf, format.architecture()); break;
            case PE:
                message = activity.getString(R.string.container_launch_pe, format.architecture()); break;
            case ZIP: case XZ: case TAR: case GZIP:
                String description = format.kind == GuestLaunchFormat.Kind.XZ ? "XZ (including .tar.xz)" : format.kind.name();
                message = activity.getString(R.string.container_launch_archive, description); break;
            default:
                message = activity.getString(R.string.container_launch_unknown);
        }
        ContentDialog dialog = new ContentDialog(activity);
        dialog.setTitle(activity.getString(R.string.container_launch_blocked));
        dialog.setMessage(message);
        dialog.findViewById(R.id.BTCancel).setVisibility(View.GONE);
        dialog.show();
    }

    public Object getIconForFile(FileInfo file) {
        if (file.type == FileInfo.Type.DIRECTORY) {
            Context context = getContext();
            if (file.path.endsWith(RootFS.USER+"/"+context.getString(R.string.documents))) {
                return R.drawable.container_folder_documents;
            }
            else if (file.path.endsWith(RootFS.USER+"/"+context.getString(R.string.favorites))) {
                return R.drawable.container_folder_favorites;
            }
            else return R.drawable.container_folder;
        }
        else if (file.type == FileInfo.Type.DRIVE) {
            return R.drawable.container_drive;
        }
        else {
            String extension = FileUtils.getExtension(file.path);

            switch (extension) {
                case "exe": {
                    Bitmap bitmap = PEParser.extractIcon(file.toFile());
                    return bitmap != null ? bitmap : R.drawable.container_file_window;
                }
                case "bat": {
                    return R.drawable.container_file_window;
                }
                case "ico": {
                    Bitmap bitmap = MSIcon.decodeFile(file.toFile());
                    if (bitmap != null) return bitmap;
                    break;
                }
                case "dll":
                    return R.drawable.container_file_library;
                case "lnk": {
                    MSLink.LinkInfo linkInfo = file.getLinkinfo();
                    if (linkInfo != null) {
                        if (linkInfo.isDirectory) {
                            return R.drawable.container_folder;
                        }
                        else {
                            String targetPath = linkInfo.iconLocation != null ? linkInfo.iconLocation : linkInfo.targetPath;
                            targetPath = WineUtils.dosToUnixPath(targetPath, container);

                            Bitmap bitmap;
                            if (targetPath.endsWith(".ico")) {
                                bitmap = MSIcon.decodeFile(new File(targetPath));
                            }
                            else bitmap = PEParser.extractIcon(new File(targetPath), linkInfo.iconIndex);
                            if (bitmap != null) return bitmap;
                        }
                    }
                    return R.drawable.container_file_link;
                }
            }

            return R.drawable.container_file;
        }
    }
}
