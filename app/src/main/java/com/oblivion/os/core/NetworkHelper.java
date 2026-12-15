package com.oblivion.os.core;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.LinkAddress;
import android.net.LinkProperties;
import android.net.Network;
import android.net.NetworkInfo;
import android.net.ProxyInfo;
import android.net.Uri;
import android.system.OsConstants;

import androidx.annotation.NonNull;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.net.Inet4Address;
import java.net.Inet6Address;
import java.net.InetAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;

public class NetworkHelper {
    private static final int MAX_NAMESERVERS = 3;
    private static final String[] FALLBACK_DNS_SERVERS = {"8.8.8.8", "8.8.4.4"};
    private final ConnectivityManager connectivityManager;

    public static class IFAddress {
        public String name = "eth0";
        public int flags = 0;
        public int family = OsConstants.AF_INET;
        public int scopeId = 0;
        public String address = "0";
        public String netmask = "0";

        @NonNull
        @Override
        public String toString() {
            return name+","+flags+","+family+","+scopeId+","+address+","+netmask;
        }
    }

    public NetworkHelper(Context context) {
        connectivityManager = (ConnectivityManager)context.getSystemService(Context.CONNECTIVITY_SERVICE);
    }

    public String getIPv4Address() {
        if (!isConnected()) return null;

        Network activeNetwork = connectivityManager.getActiveNetwork();
        LinkProperties linkProperties = connectivityManager.getLinkProperties(activeNetwork);
        if (linkProperties == null) return null;

        List<LinkAddress> linkAddresses = linkProperties.getLinkAddresses();
        for (LinkAddress linkAddress : linkAddresses) {
            InetAddress address = linkAddress.getAddress();
            if (address instanceof Inet4Address) return address.getHostAddress();
        }
        return null;
    }

    public List<IFAddress> getIFAddresses() {
        ArrayList<IFAddress> result = new ArrayList<>();
        Network activeNetwork = connectivityManager.getActiveNetwork();
        if (activeNetwork == null) return result;

        LinkProperties linkProperties = connectivityManager.getLinkProperties(activeNetwork);
        if (linkProperties == null) return result;

        List<LinkAddress> linkAddresses = linkProperties.getLinkAddresses();
        for (LinkAddress linkAddress : linkAddresses) {
            InetAddress address = linkAddress.getAddress();
            if (!(address instanceof Inet4Address || address instanceof Inet6Address)) continue;

            IFAddress ifAddress = new IFAddress();
            if (address instanceof Inet6Address) {
                ifAddress.family = OsConstants.AF_INET6;
                ifAddress.scopeId = ((Inet6Address)address).getScopeId();
            }

            ifAddress.address = address.getHostAddress();
            ifAddress.netmask = formatNetmask(linkAddress.getPrefixLength(), address instanceof Inet6Address);
            ifAddress.flags =  OsConstants.IFF_UP | OsConstants.IFF_RUNNING;

            result.add(ifAddress);
        }
        return result;
    }

    public List<String> getDnsServers() {
        Network activeNetwork = connectivityManager.getActiveNetwork();
        if (activeNetwork == null) return Collections.emptyList();

        LinkProperties linkProperties = connectivityManager.getLinkProperties(activeNetwork);
        if (linkProperties == null) return Collections.emptyList();

        List<String> servers = new ArrayList<>();
        for (InetAddress dnsServer : linkProperties.getDnsServers()) {
            if (dnsServer == null) continue;
            String hostAddress = dnsServer.getHostAddress();
            if (hostAddress != null && !hostAddress.trim().isEmpty()) {
                servers.add(hostAddress.trim());
            }
        }
        return servers;
    }

    public String getHttpProxySummary() {
        Network activeNetwork = connectivityManager.getActiveNetwork();
        if (activeNetwork == null) return "";

        LinkProperties linkProperties = connectivityManager.getLinkProperties(activeNetwork);
        if (linkProperties == null) return "";

        ProxyInfo proxyInfo = linkProperties.getHttpProxy();
        if (proxyInfo == null) return "";

        Uri pacUrl = proxyInfo.getPacFileUrl();
        if (pacUrl != null && pacUrl != Uri.EMPTY) {
            String host = pacUrl.getHost();
            return host != null && !host.isEmpty() ? "pac:" + host : "pac";
        }

        String host = proxyInfo.getHost();
        if (host == null || host.trim().isEmpty()) return "";
        int port = proxyInfo.getPort();
        return port > 0 ? host.trim() + ":" + port : host.trim();
    }

    public static String formatResolvConf(List<String> dnsServers) {
        LinkedHashSet<String> globalOrIpv4 = new LinkedHashSet<>();
        LinkedHashSet<String> linkLocalIpv6 = new LinkedHashSet<>();

        if (dnsServers != null) {
            for (String candidate : dnsServers) {
                if (candidate == null) continue;
                String trimmed = candidate.trim();
                if (!isNumericIpLiteral(trimmed)) continue;

                String lower = trimmed.toLowerCase(Locale.ENGLISH);
                if (lower.startsWith("fe80:")) {
                    linkLocalIpv6.add(trimmed);
                }
                else {
                    globalOrIpv4.add(trimmed);
                }
            }
        }

        LinkedHashSet<String> selected = new LinkedHashSet<>();
        for (String server : globalOrIpv4) {
            if (selected.size() >= MAX_NAMESERVERS) break;
            selected.add(server);
        }
        for (String server : linkLocalIpv6) {
            if (selected.size() >= MAX_NAMESERVERS) break;
            selected.add(server);
        }
        if (selected.isEmpty()) {
            Collections.addAll(selected, FALLBACK_DNS_SERVERS);
        }

        StringBuilder content = new StringBuilder();
        for (String server : selected) {
            content.append("nameserver ").append(server).append('\n');
        }
        return content.toString();
    }

    public static String formatEtcHosts() {
        return mergeEtcHosts("");
    }

    public static String mergeEtcHosts(String existingContent) {
        StringBuilder result = new StringBuilder();
        result.append("127.0.0.1\tlocalhost\n");
        result.append("::1\tlocalhost\n");

        if (existingContent == null || existingContent.isEmpty()) {
            return result.toString();
        }

        String[] lines = existingContent.split("\\r?\\n|\\r", -1);
        for (String rawLine : lines) {
            String trimmed = rawLine.trim();
            if (trimmed.isEmpty()) continue;

            if (trimmed.startsWith("#")) {
                result.append(trimmed).append('\n');
                continue;
            }

            int hashIndex = rawLine.indexOf('#');
            String mappingPart = (hashIndex >= 0 ? rawLine.substring(0, hashIndex) : rawLine).trim();
            String commentPart = hashIndex >= 0 ? rawLine.substring(hashIndex).trim() : null;
            if (mappingPart.isEmpty()) continue;

            String[] tokens = mappingPart.split("\\s+");
            if (tokens.length < 2) continue;

            String ip = tokens[0];
            if (!isNumericIpLiteral(ip)) continue;

            List<String> nonLocalhostNames = new ArrayList<>();
            boolean removedLocalhost = false;
            for (int i = 1; i < tokens.length; i++) {
                String hostname = tokens[i];
                if (isLocalhostHostname(hostname)) {
                    removedLocalhost = true;
                }
                else {
                    nonLocalhostNames.add(hostname);
                }
            }

            if (nonLocalhostNames.isEmpty()) {
                continue;
            }

            if (!removedLocalhost) {
                result.append(trimmed).append('\n');
            }
            else {
                result.append(ip).append('\t').append(String.join(" ", nonLocalhostNames));
                if (commentPart != null && !commentPart.isEmpty()) {
                    result.append('\t').append(commentPart);
                }
                result.append('\n');
            }
        }

        return result.toString();
    }

    public static void updateEtcHostsFile(File hostsFile) throws IOException {
        File parentDir = hostsFile.getParentFile();
        if (parentDir != null && !parentDir.isDirectory() && !parentDir.mkdirs() && !parentDir.isDirectory()) {
            throw new IOException("Unable to create directory: " + parentDir);
        }

        String existing = "";
        if (hostsFile.isFile()) {
            existing = new String(Files.readAllBytes(hostsFile.toPath()), StandardCharsets.UTF_8);
        }

        String updated = mergeEtcHosts(existing);
        writeFileAtomically(hostsFile, updated);
    }

    private static void writeFileAtomically(File targetFile, String content) throws IOException {
        File parentDir = targetFile.getParentFile();
        if (parentDir == null) {
            throw new IOException("Target file has no parent directory: " + targetFile);
        }

        File tempFile = File.createTempFile("." + targetFile.getName() + "-", ".tmp", parentDir);
        boolean moved = false;
        try {
            try (FileOutputStream out = new FileOutputStream(tempFile)) {
                out.write(content.getBytes(StandardCharsets.UTF_8));
                out.flush();
                out.getFD().sync();
            }
            tempFile.setReadable(true, false);

            try {
                Files.move(tempFile.toPath(), targetFile.toPath(),
                        StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            }
            catch (AtomicMoveNotSupportedException e) {
                Files.move(tempFile.toPath(), targetFile.toPath(),
                        StandardCopyOption.REPLACE_EXISTING);
            }
            moved = true;
        }
        finally {
            if (!moved && tempFile.exists()) {
                tempFile.delete();
            }
        }
    }

    private static boolean isLocalhostHostname(String hostname) {
        return "localhost".equalsIgnoreCase(hostname) || "localhost.".equalsIgnoreCase(hostname);
    }

    private static boolean isNumericIpLiteral(String value) {
        if (value == null || value.isEmpty() || value.length() > 64) return false;
        if (value.indexOf(':') != -1) {
            int zoneIndex = value.indexOf('%');
            String addrPart = zoneIndex >= 0 ? value.substring(0, zoneIndex) : value;
            if (zoneIndex >= 0) {
                String zone = value.substring(zoneIndex + 1);
                if (zone.isEmpty() || !zone.matches("[A-Za-z0-9._-]+")) return false;
            }
            if (addrPart.isEmpty()) return false;
            for (int i = 0; i < addrPart.length(); i++) {
                char c = addrPart.charAt(i);
                boolean isHex = (c >= '0' && c <= '9') || (c >= 'a' && c <= 'f') || (c >= 'A' && c <= 'F');
                if (!isHex && c != ':' && c != '.') return false;
            }
            return addrPart.indexOf(':') != -1;
        }

        String[] octets = value.split("\\.", -1);
        if (octets.length != 4) return false;
        for (String octet : octets) {
            if (octet.isEmpty() || octet.length() > 3) return false;
            int parsed = 0;
            for (int i = 0; i < octet.length(); i++) {
                char c = octet.charAt(i);
                if (c < '0' || c > '9') return false;
                parsed = parsed * 10 + (c - '0');
            }
            if (parsed > 255) return false;
        }
        return true;
    }

    public static String formatIpAddress(int ipAddress) {
        return (ipAddress & 255)+"."+((ipAddress >> 8) & 255)+"."+((ipAddress >> 16) & 255)+"."+((ipAddress >> 24) & 255);
    }

    public static String formatNetmask(int prefixLength) {
        return formatNetmask(prefixLength, prefixLength > 32);
    }

    public static String formatNetmask(int prefixLength, boolean isIpv6) {
        if (!isIpv6) {
            if (prefixLength < 0 || prefixLength > 32) return "";
            long mask = prefixLength == 0 ? 0L : (0xffffffffL << (32 - prefixLength)) & 0xffffffffL;
            return ((mask >> 24) & 0xff) + "." + ((mask >> 16) & 0xff) + "." + ((mask >> 8) & 0xff) + "." + (mask & 0xff);
        }
        if (prefixLength < 0 || prefixLength > 128) return "";
        int[] groups = new int[8];
        int remaining = prefixLength;
        for (int i = 0; i < 8; i++) {
            int bits = Math.min(Math.max(remaining, 0), 16);
            groups[i] = bits == 0 ? 0 : ((0xffff << (16 - bits)) & 0xffff);
            remaining -= bits;
        }

        // Compress the longest contiguous run of zero groups (RFC 5952).
        int bestStart = -1;
        int bestLength = 0;
        int currentStart = -1;
        int currentLength = 0;
        for (int i = 0; i < 8; i++) {
            if (groups[i] == 0) {
                if (currentStart == -1) {
                    currentStart = i;
                    currentLength = 1;
                }
                else {
                    currentLength++;
                }
                if (currentLength > bestLength) {
                    bestStart = currentStart;
                    bestLength = currentLength;
                }
            }
            else {
                currentStart = -1;
                currentLength = 0;
            }
        }
        if (bestLength < 2) {
            bestStart = -1;
            bestLength = 0;
        }

        StringBuilder result = new StringBuilder();
        for (int i = 0; i < 8; i++) {
            if (i == bestStart) {
                result.append("::");
                i += bestLength - 1;
                continue;
            }
            if (result.length() > 0 && result.charAt(result.length() - 1) != ':') {
                result.append(':');
            }
            result.append(Integer.toHexString(groups[i]));
        }
        return result.toString();
    }

    public boolean isConnected() {
        NetworkInfo networkInfo = connectivityManager.getActiveNetworkInfo();
        if (networkInfo == null) return false;
        int type = networkInfo.getType();
        return networkInfo.isAvailable() && networkInfo.isConnectedOrConnecting() && (type == ConnectivityManager.TYPE_WIFI || type == ConnectivityManager.TYPE_ETHERNET  || type == ConnectivityManager.TYPE_MOBILE);
    }
}
