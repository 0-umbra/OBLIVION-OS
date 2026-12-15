package com.oblivion.os.xenvironment.components;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.LinkProperties;
import android.net.Network;

import androidx.annotation.NonNull;

import com.oblivion.os.core.FileUtils;
import com.oblivion.os.core.NetworkHelper;
import com.oblivion.os.core.diagnostics.DiagnosticLog;
import com.oblivion.os.xenvironment.EnvironmentComponent;

import java.io.File;
import java.io.IOException;
import java.util.List;

public class NetworkInfoUpdateComponent extends EnvironmentComponent {
    private ConnectivityManager connectivityManager;
    private ConnectivityManager.NetworkCallback networkCallback;

    @Override
    public void start() {
        Context context = environment.getContext();
        final NetworkHelper networkHelper = new NetworkHelper(context);
        syncNetworkFiles(context, networkHelper);

        connectivityManager = (ConnectivityManager)context.getSystemService(Context.CONNECTIVITY_SERVICE);
        if (connectivityManager != null) {
            networkCallback = new ConnectivityManager.NetworkCallback() {
                @Override
                public void onAvailable(@NonNull Network network) {
                    syncNetworkFiles(context, networkHelper);
                }

                @Override
                public void onLinkPropertiesChanged(@NonNull Network network, @NonNull LinkProperties linkProperties) {
                    syncNetworkFiles(context, networkHelper);
                }

                @Override
                public void onLost(@NonNull Network network) {
                    syncNetworkFiles(context, networkHelper);
                }
            };
            try {
                connectivityManager.registerDefaultNetworkCallback(networkCallback);
            }
            catch (RuntimeException e) {
                DiagnosticLog.exception(context, "NETWORK", "Unable to register default network callback", e);
                networkCallback = null;
            }
        }
    }

    @Override
    public void stop() {
        if (connectivityManager != null && networkCallback != null) {
            try {
                connectivityManager.unregisterNetworkCallback(networkCallback);
            }
            catch (RuntimeException ignored) {}
            networkCallback = null;
        }
        connectivityManager = null;
    }

    private synchronized void syncNetworkFiles(Context context, NetworkHelper networkHelper) {
        List<NetworkHelper.IFAddress> ifAddresses = networkHelper.getIFAddresses();
        List<String> dnsServers = networkHelper.getDnsServers();
        updateIFAddrsFile(ifAddresses);
        updateEtcHostsFile(context);
        String resolvConf = updateEtcResolvConf(dnsServers);

        String proxySummary = networkHelper.getHttpProxySummary();
        String dnsSummary = resolvConf.trim().replace("nameserver ", "").replace('\n', ',');
        DiagnosticLog.event(context, "NETWORK",
                "Synced network config: ifaddrs=" + ifAddresses.size()
                        + ", dns=" + (dnsSummary.isEmpty() ? "none" : dnsSummary)
                        + (proxySummary.isEmpty() ? "" : ", proxy=" + proxySummary));
    }

    private void updateIFAddrsFile(List<NetworkHelper.IFAddress> ifAddresses) {
        File tmpDir = environment.getRootFS().getTmpDir();
        if (!tmpDir.isDirectory()) tmpDir.mkdirs();
        File file = new File(tmpDir, "ifaddrs");

        StringBuilder content = new StringBuilder();
        if (!ifAddresses.isEmpty()) {
            for (NetworkHelper.IFAddress ifAddress : ifAddresses) {
                if (content.length() > 0) content.append('\n');
                content.append(ifAddress.toString());
            }
        }
        else {
            content.append((new NetworkHelper.IFAddress()).toString());
        }

        FileUtils.writeString(file, content.toString());
    }

    private void updateEtcHostsFile(Context context) {
        File hostsFile = new File(environment.getRootFS().getRootDir(), "etc/hosts");
        try {
            NetworkHelper.updateEtcHostsFile(hostsFile);
        }
        catch (IOException e) {
            DiagnosticLog.exception(context, "NETWORK", "Unable to update etc/hosts", e);
        }
    }

    private String updateEtcResolvConf(List<String> dnsServers) {
        File etcDir = new File(environment.getRootFS().getRootDir(), "etc");
        if (!etcDir.isDirectory()) etcDir.mkdirs();
        File file = new File(etcDir, "resolv.conf");
        String content = NetworkHelper.formatResolvConf(dnsServers);
        FileUtils.writeString(file, content);
        return content;
    }
}
