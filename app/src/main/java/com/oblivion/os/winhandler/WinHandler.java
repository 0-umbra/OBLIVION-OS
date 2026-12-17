package com.oblivion.os.winhandler;

import android.view.KeyEvent;
import android.view.MotionEvent;

import com.oblivion.os.XServerDisplayActivity;
import com.oblivion.os.core.Callback;
import com.oblivion.os.core.DefaultVersion;
import com.oblivion.os.core.FileUtils;
import com.oblivion.os.core.GeneralComponents;
import com.oblivion.os.core.StringUtils;
import com.oblivion.os.core.diagnostics.DiagnosticLog;
import com.oblivion.os.xserver.XServer;

import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.SocketTimeoutException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

public class WinHandler {
    private static final short SERVER_PORT = 7947;
    private static final short CLIENT_PORT = 7946;
    private volatile DatagramSocket socket;
    protected final ByteBuffer sendData = ByteBuffer.allocate(256).order(ByteOrder.LITTLE_ENDIAN);
    protected final ByteBuffer receiveData = ByteBuffer.allocate(64).order(ByteOrder.LITTLE_ENDIAN);
    private final DatagramPacket sendPacket = new DatagramPacket(sendData.array(), sendData.capacity());
    private final DatagramPacket receivePacket = new DatagramPacket(receiveData.array(), receiveData.capacity());
    private final ArrayDeque<Runnable> actions = new ArrayDeque<>();
    protected volatile boolean initReceived;
    private volatile boolean running;
    private boolean closed;
    private Thread receiveThread;
    private Thread sendThread;
    private volatile OnGetProcessInfoListener onGetProcessInfoListener;
    private OnPreExecListener onPreExecListener;
    private InetAddress localhost;
    protected final XServerDisplayActivity activity;
    private volatile MIDIHandler midiHandler;
    public final GamepadHandler gamepadHandler = new GamepadHandler(this);
    private volatile Callback<String> requestCallback;
    private final Object requestLock = new Object();
    private final Object sendLock = new Object();

    public boolean isReady() { return running && initReceived; }

    public WinHandler(XServerDisplayActivity activity) {
        this.activity = activity;
    }

    protected boolean sendPacket(int port) {
        return sendData.position() > 0 && sendPacket(port, sendData.array());
    }

    protected boolean sendPacket(int port, byte[] data) {
        DatagramSocket current = socket;
        if (current == null || !running) return false;
        synchronized (sendLock) {
            try {
                sendPacket.setData(data);
                sendPacket.setAddress(localhost);
                sendPacket.setPort(port);
                current.send(sendPacket);
                return true;
            }
            catch (IOException e) {
                return false;
            }
        }
    }

    public void exec(final String filename, final String parameters) {
        byte[] filenameBytes = filename.getBytes(StandardCharsets.UTF_8);
        byte[] args = parameters == null ? new byte[0] : parameters.getBytes(StandardCharsets.UTF_8);
        if (filenameBytes.length + args.length > sendData.capacity() - 9) {
            DiagnosticLog.event(activity, "SESSION", "File launch command exceeds Windows bridge limit");
            return;
        }
        addAction(() -> {
            sendData.rewind();
            sendData.put(RequestCodes.EXEC);
            sendData.putInt(filenameBytes.length);
            sendData.put(filenameBytes);
            sendData.putInt(args.length);
            sendData.put(args);
            sendPacket(CLIENT_PORT);
        });
    }

    public void exec(String command) {
        command = command.trim();
        if (command.isEmpty()) return;
        String[] cmdList = command.split(" ", 2);
        final String filename = cmdList[0];
        final String parameters = cmdList.length > 1 ? cmdList[1] : "";
        exec(filename, parameters);
    }

    public void killProcess(final String processName) {
        killProcess(processName, 0);
    }

    public void killProcess(final String processName, final int pid) {
        addAction(() -> {
            sendData.rewind();
            sendData.put(RequestCodes.KILL_PROCESS);
            if (processName != null) {
                byte[] bytes = processName.getBytes();
                int minLength = Math.min(bytes.length, 247);
                sendData.putInt(minLength);
                sendData.put(bytes, 0, minLength);
            }
            else sendData.putInt(0);
            sendData.putInt(pid);
            sendPacket(CLIENT_PORT);
        });
    }

    public void listProcesses() {
        addAction(() -> {
            sendData.rewind();
            sendData.put(RequestCodes.LIST_PROCESSES);
            sendData.putInt(0);

            OnGetProcessInfoListener listener = onGetProcessInfoListener;
            if (!sendPacket(CLIENT_PORT) && listener != null) {
                listener.onGetProcessInfo(0, 0, null);
            }
        });
    }

    public void setProcessAffinity(final String processName, final int affinityMask) {
        addAction(() -> {
            byte[] bytes = processName.getBytes();
            if (bytes.length > sendData.capacity() - 10) return;
            sendData.rewind();
            sendData.put(RequestCodes.SET_PROCESS_AFFINITY);
            sendData.putInt(9 + bytes.length);
            sendData.putInt(0);
            sendData.putInt(affinityMask);
            sendData.put((byte)bytes.length);
            sendData.put(bytes);
            sendPacket(CLIENT_PORT);
        });
    }

    public void setProcessAffinity(final int pid, final int affinityMask) {
        addAction(() -> {
            sendData.rewind();
            sendData.put(RequestCodes.SET_PROCESS_AFFINITY);
            sendData.putInt(9);
            sendData.putInt(pid);
            sendData.putInt(affinityMask);
            sendData.put((byte)0);
            sendPacket(CLIENT_PORT);
        });
    }

    public void mouseEvent(int flags, int dx, int dy, int wheelDelta) {
        if (!initReceived) return;
        addAction(() -> {
            sendData.rewind();
            sendData.put(RequestCodes.MOUSE_EVENT);
            sendData.putInt(10);
            sendData.putInt(flags);
            sendData.putShort((short)dx);
            sendData.putShort((short)dy);
            sendData.putShort((short)wheelDelta);
            sendData.put((byte)((flags & MouseEventFlags.MOVE) != 0 ? 1 : 0)); // cursor pos feedback
            sendPacket(CLIENT_PORT);
        });
    }

    public void keyboardEvent(byte vkey, int flags) {
        if (!initReceived) return;
        addAction(() -> {
            sendData.rewind();
            sendData.put(RequestCodes.KEYBOARD_EVENT);
            sendData.put(vkey);
            sendData.putInt(flags);
            sendPacket(CLIENT_PORT);
        });
    }

    public void bringToFront(final String processName) {
        bringToFront(processName, 0);
    }

    public void bringToFront(final String processName, final long handle) {
        addAction(() -> {
            sendData.rewind();
            sendData.put(RequestCodes.BRING_TO_FRONT);
            byte[] bytes = processName.getBytes();
            int minLength = Math.min(bytes.length, 242);
            sendData.putInt(minLength);
            sendData.put(bytes, 0, minLength);
            sendData.putLong(handle);
            sendPacket(CLIENT_PORT);
        });
    }

    public void showDesktop() {
        addAction(() -> {
            sendData.rewind();
            sendData.put(RequestCodes.SHOW_DESKTOP);
            sendData.putInt(0);
            sendPacket(CLIENT_PORT);
        });
    }

    public void showWindow(final long handle, final int nCmdShow) {
        addAction(() -> {
            sendData.rewind();
            sendData.put(RequestCodes.SHOW_WINDOW);
            sendData.putLong(handle);
            sendData.putInt(nCmdShow);
            sendPacket(CLIENT_PORT);
        });
    }

    public void setClipboardData(final String data) {
        addAction(() -> {
            sendData.rewind();
            byte[] bytes = data.getBytes();
            int minLength = Math.min(bytes.length, 251);
            sendData.put(RequestCodes.SET_CLIPBOARD_DATA);
            sendData.putInt(minLength);
            sendData.put(bytes, 0, minLength);
            sendPacket(CLIENT_PORT);
        });
    }

    public String getExecutablePath(final int processId) {
        if (!isReady()) return "";
        synchronized (requestLock) {
            AtomicReference<String> path = new AtomicReference<>("");
            CountDownLatch response = new CountDownLatch(1);
            requestCallback = value -> {
                path.set(value);
                response.countDown();
            };
            addAction(() -> {
                sendData.rewind();
                sendData.put(RequestCodes.GET_EXECUTABLE_PATH);
                sendData.putInt(processId);
                if (!sendPacket(CLIENT_PORT)) response.countDown();
            });
            try {
                response.await(2, TimeUnit.SECONDS);
            }
            catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            finally {
                requestCallback = null;
            }
            return path.get();
        }
    }

    protected void addAction(Runnable action) {
        synchronized (actions) {
            if (!running || actions.size() >= 256) return;
            actions.add(action);
            actions.notifyAll();
        }
    }

    public OnGetProcessInfoListener getOnGetProcessInfoListener() {
        return onGetProcessInfoListener;
    }

    public void setOnGetProcessInfoListener(OnGetProcessInfoListener onGetProcessInfoListener) {
        synchronized (actions) {
            this.onGetProcessInfoListener = onGetProcessInfoListener;
        }
    }

    public void setOnPreExecListener(OnPreExecListener onPreExecListener) {
        this.onPreExecListener = onPreExecListener;
    }

    private void sendLoop() {
        try {
            while (running) {
                final Runnable action;
                synchronized (actions) {
                    while (running && (!initReceived || actions.isEmpty())) actions.wait();
                    if (!running) break;
                    action = actions.removeFirst();
                }
                action.run();
            }
        }
        catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    public void stop() {
        closed = true;
        running = false;
        initReceived = false;
        if (socket != null) socket.close(); // Unblocks both receive and a pending payload.
        synchronized (actions) {
            actions.clear();
            actions.notifyAll();
        }
        Callback<String> pendingRequest = requestCallback;
        if (pendingRequest != null) pendingRequest.call("");
        join(receiveThread);
        join(sendThread);
        onGetProcessInfoListener = null;
        onPreExecListener = null;
        if (midiHandler != null) {
            midiHandler.close();
            midiHandler.destroy();
        }
    }

    private void join(Thread thread) {
        if (thread == null) return;
        try {
            thread.join(2200);
            if (thread.isAlive()) DiagnosticLog.event(activity, "SESSION", thread.getName() + " did not stop in time");
        }
        catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private int readPayloadLength() {
        int length = receiveData.getInt();
        if (length < 0 || length > 65507) throw new IllegalArgumentException("Invalid payload length");
        return length;
    }

    private void handleRequest(byte requestCode, final int port) throws IOException {
        switch (requestCode) {
            case RequestCodes.INIT: {
                initReceived = true;

                synchronized (actions) {
                    actions.notify();
                }
                break;
            }
            case RequestCodes.GET_PROCESS: {
                OnGetProcessInfoListener listener = onGetProcessInfoListener;
                if (listener == null) return;
                receiveData.position(receiveData.position() + 4);
                int numProcesses = receiveData.getShort();
                int index = receiveData.getShort();
                int pid = receiveData.getInt();
                long memoryUsage = receiveData.getLong();
                int affinityMask = receiveData.getInt();
                boolean wow64Process = receiveData.get() == 1;

                byte[] bytes = new byte[32];
                receiveData.get(bytes);
                String name = StringUtils.fromANSIString(bytes);

                listener.onGetProcessInfo(index, numProcesses, new ProcessInfo(pid, name, memoryUsage, affinityMask, wow64Process));
                break;
            }
            case RequestCodes.GET_GAMEPAD: {
                gamepadHandler.handleGetGamepadRequest(port);
                break;
            }
            case RequestCodes.RELEASE_GAMEPAD: {
                gamepadHandler.handleReleaseGamepadRequest(port);
                break;
            }
            case RequestCodes.SET_GAMEPAD_STATE: {
                gamepadHandler.handleSetGamepadStateRequest(port);
                break;
            }
            case RequestCodes.CURSOR_POS_FEEDBACK: {
                short x = receiveData.getShort();
                short y = receiveData.getShort();
                XServer xServer = activity.getXServer();
                xServer.pointer.setX(x);
                xServer.pointer.setY(y);
                activity.getXServerView().requestRender();
                break;
            }
            case RequestCodes.OPEN_URL: {
                int requestLength = readPayloadLength();
                byte[] data = new byte[requestLength];
                socket.receive(new DatagramPacket(data, data.length));
                activity.runOnUiThread(() -> {
                    if (running && !activity.isFinishing() && !activity.isDestroyed()) FileUtils.openIntent(activity, new String(data));
                });
                break;
            }
            case RequestCodes.MIDI_OPEN: {
                boolean isMidiOut = receiveData.get() == 1;
                MIDIHandler midi = getMIDIhandler();
                if (isMidiOut) {
                    midi.open(() -> {
                        if (running && midi.init()) {
                            String soundfont = activity.getPreferences().getString("soundfont", DefaultVersion.SOUNDFONT);
                            midi.loadSoundFont(GeneralComponents.getDefinitivePath(GeneralComponents.Type.SOUNDFONT, activity, soundfont));
                        }
                    });
                }
                else {
                    midiHandler.outputPortConnect();
                    midiHandler.addClient(port);
                }
                break;
            }
            case RequestCodes.MIDI_CLOSE: {
                if (midiHandler != null) {
                    midiHandler.outputPortDisconnect();
                    midiHandler.close();
                }
                break;
            }
            case RequestCodes.GET_EXECUTABLE_PATH: {
                int requestLength = readPayloadLength();
                String path = "";
                if (requestLength > 0) {
                    byte[] data = new byte[requestLength];
                    socket.receive(new DatagramPacket(data, data.length));
                    path = new String(data, StandardCharsets.UTF_16LE);
                }
                Callback<String> callback = requestCallback;
                if (callback != null) callback.call(path);
                break;
            }
            case RequestCodes.PRE_EXEC: {
                int requestLength = readPayloadLength();
                boolean shouldExit = false;
                if (requestLength > 0) {
                    byte[] data = new byte[requestLength];
                    socket.receive(new DatagramPacket(data, data.length));
                    String path = new String(data, StandardCharsets.UTF_8);
                    if (onPreExecListener != null) shouldExit = onPreExecListener.onPreExec(path);
                }
                sendPacket(port, new byte[]{(byte)(shouldExit ? 1 : 0)});
                break;
            }
        }
    }

    /** Bind synchronously on the session worker before the guest sends INIT. */
    public void start() throws IOException {
        if (closed || running) return;
        localhost = InetAddress.getByAddress(new byte[]{127, 0, 0, 1});
        DatagramSocket server = new DatagramSocket(null);
        try {
            server.bind(new InetSocketAddress(localhost, SERVER_PORT));
            server.setSoTimeout(1000);
        }
        catch (IOException e) {
            server.close();
            throw e;
        }
        socket = server;
        running = true;
        sendThread = new Thread(this::sendLoop, "windows-bridge-send");
        receiveThread = new Thread(() -> {
            try {
                while (running) {
                    try {
                        receivePacket.setLength(receiveData.capacity());
                        server.receive(receivePacket);
                        if (!running) break;
                        receiveData.clear();
                        receiveData.limit(receivePacket.getLength());
                        handleRequest(receiveData.get(), receivePacket.getPort());
                    }
                    catch (SocketTimeoutException ignored) { /* Idle, or a guest payload did not arrive. */ }
                    catch (java.nio.BufferUnderflowException | IllegalArgumentException e) {
                        DiagnosticLog.exception(activity, "SESSION", "Invalid Windows bridge message", e);
                    }
                }
            }
            catch (IOException e) {
                if (running) DiagnosticLog.exception(activity, "SESSION", "Windows bridge stopped receiving", e);
            }
            finally {
                running = false;
                server.close();
                synchronized (actions) { actions.notifyAll(); }
            }
        }, "windows-bridge-receive");
        sendThread.start();
        receiveThread.start();
    }

    public boolean onGenericMotionEvent(MotionEvent event) {
        return gamepadHandler.onGenericMotionEvent(event);
    }

    public boolean onKeyEvent(KeyEvent event) {
        return gamepadHandler.onKeyEvent(event);
    }

    public synchronized MIDIHandler getMIDIhandler() {
        if (midiHandler == null) midiHandler = new MIDIHandler(this);
        return midiHandler;
    }
}
