package com.oblivion.os.xenvironment.components;

import com.oblivion.os.alsaserver.ALSAClient;
import com.oblivion.os.alsaserver.ALSAClientConnectionHandler;
import com.oblivion.os.alsaserver.ALSARequestHandler;
import com.oblivion.os.xconnector.UnixSocketConfig;
import com.oblivion.os.xconnector.XConnectorEpoll;
import com.oblivion.os.xenvironment.EnvironmentComponent;

public class ALSAServerComponent extends EnvironmentComponent {
    private XConnectorEpoll connector;
    private final UnixSocketConfig socketConfig;
    private final ALSAClient.Options options;

    public ALSAServerComponent(UnixSocketConfig socketConfig, ALSAClient.Options options) {
        this.socketConfig = socketConfig;
        this.options = options;
    }

    @Override
    public void start() {
        if (connector != null) return;
        ALSAClient.assignFramesPerBuffer(environment.getContext());
        connector = new XConnectorEpoll(socketConfig, new ALSAClientConnectionHandler(options), new ALSARequestHandler());
        connector.setMultithreadedClients(true);
        connector.start();
    }

    @Override
    public void stop() {
        if (connector != null) {
            connector.destroy();
            connector = null;
        }
    }
}
