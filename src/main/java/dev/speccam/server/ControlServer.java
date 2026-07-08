package dev.speccam.server;

import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArraySet;

/**
 * Local-only WebSocket server the web control panel connects to. Binds to
 * 127.0.0.1 exclusively, so nothing outside this machine can reach it.
 */
public final class ControlServer {
    private static final ControlServer INSTANCE = new ControlServer();

    public static ControlServer get() {
        return INSTANCE;
    }

    private final Set<WsConnection> connections = new CopyOnWriteArraySet<>();
    private final CommandRouter router = new CommandRouter();
    private ServerSocket serverSocket;
    private Thread acceptThread;
    private volatile boolean running = false;
    private int port = -1;

    private ControlServer() {
    }

    public boolean isRunning() {
        return running;
    }

    public int port() {
        return port;
    }

    public int clientCount() {
        return connections.size();
    }

    public synchronized void start(int port) {
        if (running) return;
        try {
            serverSocket = new ServerSocket(port, 8, InetAddress.getLoopbackAddress());
            this.port = port;
        } catch (IOException e) {
            dev.speccam.SpecCamClient.LOGGER.error("[SpecCam] Could not bind control server on port {}: {}", port, e.getMessage());
            return;
        }
        running = true;
        acceptThread = new Thread(this::acceptLoop, "SpecCam-Control-Server");
        acceptThread.setDaemon(true);
        acceptThread.start();
        dev.speccam.SpecCamClient.LOGGER.info("[SpecCam] Control server listening on ws://127.0.0.1:{}", port);
    }

    private void acceptLoop() {
        while (running) {
            try {
                Socket socket = serverSocket.accept();
                WsConnection[] holder = new WsConnection[1];
                WsConnection connection = new WsConnection(
                        socket,
                        (conn, message) -> router.handle(conn, message),
                        () -> connections.remove(holder[0])
                );
                holder[0] = connection;
                connections.add(connection);
                Thread thread = new Thread(connection, "SpecCam-WS-Client");
                thread.setDaemon(true);
                thread.start();
            } catch (IOException e) {
                if (running) {
                    dev.speccam.SpecCamClient.LOGGER.warn("[SpecCam] Accept failed: {}", e.getMessage());
                }
            }
        }
    }

    public void broadcast(String json) {
        for (WsConnection connection : connections) {
            if (connection.isOpen()) {
                connection.sendText(json);
            }
        }
    }

    public boolean hasClients() {
        for (WsConnection connection : connections) {
            if (connection.isOpen()) return true;
        }
        return false;
    }

    public synchronized void stop() {
        running = false;
        for (WsConnection connection : connections) {
            connection.close();
        }
        connections.clear();
        try {
            if (serverSocket != null) serverSocket.close();
        } catch (IOException ignored) {
        }
    }
}
