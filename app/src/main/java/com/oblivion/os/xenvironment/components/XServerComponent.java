package com.oblivion.os.xenvironment.components;

import com.oblivion.os.xenvironment.EnvironmentComponent;
import com.oblivion.os.xconnector.XConnectorEpoll;
import com.oblivion.os.xconnector.UnixSocketConfig;
import com.oblivion.os.xserver.XClientConnectionHandler;
import com.oblivion.os.xserver.XClientRequestHandler;
import com.oblivion.os.xserver.XServer;

public class XServerComponent extends EnvironmentComponent {
    private XConnectorEpoll connector;
    private final XServer xServer;
    private final UnixSocketConfig socketConfig;

    public XServerComponent(XServer xServer, UnixSocketConfig socketConfig) {
        this.xServer = xServer;
        this.socketConfig = socketConfig;
    }

    @Override
    public void start() {
        if (connector != null) return;
        connector = new XConnectorEpoll(socketConfig, new XClientConnectionHandler(xServer), new XClientRequestHandler());
        connector.setInitialInputBufferCapacity(4096);
        connector.setInitialOutputBufferCapacity(4096);
        connector.setCanReceiveAncillaryMessages(true);
        connector.start();
    }

    @Override
    public void stop() {
        if (connector != null) {
            connector.destroy();
            connector = null;
        }
    }

    public XServer getXServer() {
        return xServer;
    }
}
