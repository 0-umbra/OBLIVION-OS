package com.oblivion.os.xenvironment.components;

import com.oblivion.os.sysvshm.SysVSHMConnectionHandler;
import com.oblivion.os.sysvshm.SysVSHMRequestHandler;
import com.oblivion.os.sysvshm.SysVSharedMemory;
import com.oblivion.os.xconnector.UnixSocketConfig;
import com.oblivion.os.xconnector.XConnectorEpoll;
import com.oblivion.os.xenvironment.EnvironmentComponent;
import com.oblivion.os.xserver.SHMSegmentManager;
import com.oblivion.os.xserver.XServer;

public class SysVSharedMemoryComponent extends EnvironmentComponent {
    private XConnectorEpoll connector;
    public final UnixSocketConfig socketConfig;
    private SysVSharedMemory sysVSharedMemory;
    private final XServer xServer;

    public SysVSharedMemoryComponent(XServer xServer, UnixSocketConfig socketConfig) {
        this.xServer = xServer;
        this.socketConfig = socketConfig;
    }

    @Override
    public void start() {
        if (connector != null) return;
        sysVSharedMemory = new SysVSharedMemory();
        connector = new XConnectorEpoll(socketConfig, new SysVSHMConnectionHandler(sysVSharedMemory), new SysVSHMRequestHandler());
        connector.start();

        xServer.setSHMSegmentManager(new SHMSegmentManager(sysVSharedMemory));
    }

    @Override
    public void stop() {
        if (connector != null) {
            connector.destroy();
            connector = null;
        }

        sysVSharedMemory.deleteAll();
    }
}
