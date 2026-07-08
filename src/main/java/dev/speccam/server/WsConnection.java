package dev.speccam.server;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Base64;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.function.BiConsumer;

/**
 * Minimal RFC 6455 WebSocket server connection: enough of the protocol
 * (handshake, text frames, ping/pong, close) for the local control panel.
 * No external dependencies.
 */
public final class WsConnection implements Runnable {
    private static final String MAGIC_GUID = "258EAFA5-E914-47DA-95CA-C5AB0DC85B11";

    private final Socket socket;
    private final BiConsumer<WsConnection, String> onMessage;
    private final Runnable onClose;
    private OutputStream out;
    private volatile boolean open = false;

    public WsConnection(Socket socket, BiConsumer<WsConnection, String> onMessage, Runnable onClose) {
        this.socket = socket;
        this.onMessage = onMessage;
        this.onClose = onClose;
    }

    public boolean isOpen() {
        return open;
    }

    @Override
    public void run() {
        try {
            socket.setTcpNoDelay(true);
            InputStream in = socket.getInputStream();
            out = socket.getOutputStream();

            Map<String, String> headers = readHttpRequest(in);
            if (headers == null) {
                close();
                return;
            }
            String key = headers.get("sec-websocket-key");
            if (key == null || !"websocket".equalsIgnoreCase(headers.getOrDefault("upgrade", ""))) {
                // Plain HTTP probe — answer with a short status page so users can
                // verify the server is alive from a browser.
                String body = "SpecCam control server is running. Connect from the SpecCam web panel via WebSocket.";
                String response = "HTTP/1.1 200 OK\r\nContent-Type: text/plain\r\nContent-Length: "
                        + body.getBytes(StandardCharsets.UTF_8).length
                        + "\r\nConnection: close\r\nAccess-Control-Allow-Origin: *\r\n\r\n" + body;
                out.write(response.getBytes(StandardCharsets.UTF_8));
                out.flush();
                close();
                return;
            }

            String accept = Base64.getEncoder().encodeToString(
                    sha1((key + MAGIC_GUID).getBytes(StandardCharsets.UTF_8)));
            String response = "HTTP/1.1 101 Switching Protocols\r\n"
                    + "Upgrade: websocket\r\n"
                    + "Connection: Upgrade\r\n"
                    + "Sec-WebSocket-Accept: " + accept + "\r\n\r\n";
            out.write(response.getBytes(StandardCharsets.UTF_8));
            out.flush();
            open = true;

            readLoop(in);
        } catch (IOException ignored) {
        } finally {
            close();
        }
    }

    private void readLoop(InputStream in) throws IOException {
        while (open) {
            int b0 = in.read();
            if (b0 < 0) return;
            int opcode = b0 & 0x0F;

            int b1 = in.read();
            if (b1 < 0) return;
            boolean masked = (b1 & 0x80) != 0;
            long length = b1 & 0x7F;
            if (length == 126) {
                length = ((long) readByte(in) << 8) | readByte(in);
            } else if (length == 127) {
                length = 0;
                for (int i = 0; i < 8; i++) length = (length << 8) | readByte(in);
            }
            if (length > 1_048_576) {
                // A control panel never sends messages this large; treat as abuse.
                return;
            }

            byte[] mask = new byte[4];
            if (masked) {
                readFully(in, mask);
            }
            byte[] payload = new byte[(int) length];
            readFully(in, payload);
            if (masked) {
                for (int i = 0; i < payload.length; i++) payload[i] ^= mask[i % 4];
            }

            switch (opcode) {
                case 0x1 -> onMessage.accept(this, new String(payload, StandardCharsets.UTF_8));
                case 0x8 -> {
                    sendFrame(0x8, payload);
                    return;
                }
                case 0x9 -> sendFrame(0xA, payload); // ping -> pong
                default -> {
                    // Ignore binary/continuation frames.
                }
            }
        }
    }

    public void sendText(String message) {
        try {
            sendFrame(0x1, message.getBytes(StandardCharsets.UTF_8));
        } catch (IOException e) {
            close();
        }
    }

    private synchronized void sendFrame(int opcode, byte[] payload) throws IOException {
        if (out == null) return;
        ByteArrayOutputStream frame = new ByteArrayOutputStream(payload.length + 10);
        frame.write(0x80 | opcode);
        if (payload.length < 126) {
            frame.write(payload.length);
        } else if (payload.length <= 0xFFFF) {
            frame.write(126);
            frame.write((payload.length >> 8) & 0xFF);
            frame.write(payload.length & 0xFF);
        } else {
            frame.write(127);
            for (int i = 7; i >= 0; i--) frame.write((int) (((long) payload.length >> (8 * i)) & 0xFF));
        }
        frame.write(payload);
        out.write(frame.toByteArray());
        out.flush();
    }

    public void close() {
        boolean wasOpen = open;
        open = false;
        try {
            socket.close();
        } catch (IOException ignored) {
        }
        if (wasOpen && onClose != null) {
            onClose.run();
        }
    }

    // ------------------------------------------------------------------

    private static Map<String, String> readHttpRequest(InputStream in) throws IOException {
        StringBuilder raw = new StringBuilder();
        int prev = -1;
        int c;
        // Read until blank line; cap request size defensively.
        while ((c = in.read()) >= 0 && raw.length() < 16_384) {
            raw.append((char) c);
            if (prev == '\n' && (c == '\r' || c == '\n')) {
                if (c == '\r') in.read(); // consume trailing \n
                break;
            }
            if (c != '\r') prev = c;
        }
        String[] lines = raw.toString().split("\r?\n");
        if (lines.length == 0 || !lines[0].startsWith("GET")) return null;
        Map<String, String> headers = new HashMap<>();
        for (int i = 1; i < lines.length; i++) {
            int colon = lines[i].indexOf(':');
            if (colon > 0) {
                headers.put(lines[i].substring(0, colon).trim().toLowerCase(Locale.ROOT),
                        lines[i].substring(colon + 1).trim());
            }
        }
        return headers;
    }

    private static int readByte(InputStream in) throws IOException {
        int b = in.read();
        if (b < 0) throw new IOException("stream closed");
        return b;
    }

    private static void readFully(InputStream in, byte[] buffer) throws IOException {
        int offset = 0;
        while (offset < buffer.length) {
            int read = in.read(buffer, offset, buffer.length - offset);
            if (read < 0) throw new IOException("stream closed");
            offset += read;
        }
    }

    private static byte[] sha1(byte[] input) {
        try {
            return MessageDigest.getInstance("SHA-1").digest(input);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
