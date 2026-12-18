package com.oblivion.os.xenvironment;

import android.content.Context;
import android.util.Log;

import com.oblivion.os.core.FileUtils;
import com.oblivion.os.core.diagnostics.DiagnosticLog;

import java.io.File;
import java.util.ArrayList;
import java.util.Iterator;

public class XEnvironment implements Iterable<EnvironmentComponent> {
    private final Context context;
    private final RootFS rootFS;
    private final ArrayList<EnvironmentComponent> components = new ArrayList<>();
    private int startedCount;

    public XEnvironment(Context context, RootFS rootFS) {
        this.context = context;
        this.rootFS = rootFS;
        DiagnosticLog.event(context, "ENVIRONMENT", "RootFS environment selected; valid=" + rootFS.isValid());
    }

    public Context getContext() {
        return context;
    }

    public RootFS getRootFS() {
        return rootFS;
    }

    public void addComponent(EnvironmentComponent environmentComponent) {
        environmentComponent.environment = this;
        components.add(environmentComponent);
    }

    public <T extends EnvironmentComponent> T getComponent(Class<T> componentClass) {
        for (EnvironmentComponent component : components) {
            if (component.getClass() == componentClass) return (T)component;
        }
        return null;
    }

    @Override
    public Iterator<EnvironmentComponent> iterator() {
        return components.iterator();
    }

    public File getTmpDir() {
        File tmpDir = new File(context.getFilesDir(), "tmp");
        if (!tmpDir.isDirectory()) {
            tmpDir.mkdirs();
            FileUtils.chmod(tmpDir, 0771);
        }
        return tmpDir;
    }

    public void startEnvironmentComponents(java.util.function.BooleanSupplier closing) {
        if (startedCount != 0) throw new IllegalStateException("Environment is already started");
        DiagnosticLog.event(context, "ENVIRONMENT", "Preparing temporary environment directory");
        FileUtils.clear(getTmpDir());
        DiagnosticLog.event(context, "ENVIRONMENT", "Temporary environment directory prepared; starting components");
        for (EnvironmentComponent environmentComponent : this) {
            if (closing.getAsBoolean()) break;
            String name = environmentComponent.getClass().getSimpleName();
            try {
                Log.d("OBLIVION-Startup", "[startup] start component: " + name);
                DiagnosticLog.event(context, "ENVIRONMENT", "Starting component: " + name);
                // Include the current component: start() can fail after allocating resources.
                startedCount++;
                environmentComponent.start();
                Log.d("OBLIVION-Startup", "[startup] component started OK: " + name);
                DiagnosticLog.event(context, "ENVIRONMENT", "Component started: " + name);
            }
            catch (RuntimeException | LinkageError t) {
                Log.e("OBLIVION-Startup", "[startup] component start FAILED: " + name, t);
                DiagnosticLog.exception(context, "ENVIRONMENT", "Component failed to start: " + name, t);
                throw t;
            }
        }
    }

    public boolean stopEnvironmentComponents() {
        boolean clean = true;
        while (startedCount > 0) {
            EnvironmentComponent environmentComponent = components.get(--startedCount);
            try {
                environmentComponent.stop();
            }
            catch (RuntimeException | LinkageError t) {
                clean = false;
                String name = environmentComponent.getClass().getSimpleName();
                Log.e("OBLIVION-Startup", "[startup] component stop error: " + name, t);
                DiagnosticLog.exception(context, "ENVIRONMENT", "Component failed to stop: " + name, t);
            }
        }
        return clean;
    }

    public void onPause() {
        for (int i = 0; i < startedCount; i++) components.get(i).onPause();
    }

    public void onResume() {
        for (int i = 0; i < startedCount; i++) components.get(i).onResume();
    }
}
