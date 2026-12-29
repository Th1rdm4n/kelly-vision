package com.muse.kellyvision;

import org.json.JSONObject;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;

/**
 * Tiny HTTP listener for setup pairing. Runs only while the setup
 * screen is showing. The Windows setup app:
 *   GET  /ping   -> {"ok":true,"app":"kelly-vision",...,
 *                    "config_applied":bool,"last_send_id":"..."}
 *   POST /config {"pairing_code":"123456","send_id":"...","config":{...}}
 * The success reply is written and flushed BEFORE the config is
 * handed to the app, and /ping reports the last accepted send_id so
 * the PC can confirm a send whose reply was lost in transit.
 * Protocol is documented in CONFIG.md.
 */
public class PairingServer {
    public static final int PORT = 8848;

    public interface Callback {
        /** Called on the server thread with the pushed config object. */
        void onConfig(JSONObject configJson);
    }

    private final String pairingCode;
    private final Callback callback;
    private volatile boolean running;
    private ServerSocket socket;
    private Thread thread;

    // The last config this server accepted, for /ping confirmations.
    // The PC tags every send with a "send_id"; if its POST connection
    // drops before the reply comes back, it re-pings and compares —
    // a match means the setup landed even though the reply was lost.
    private volatile boolean configApplied;
    private volatile String lastSendId = "";

    public PairingServer(String pairingCode, Callback callback) {
        this.pairingCode = pairingCode;
        this.callback = callback;
    }

    public void start() {
        running = true;
        thread = new Thread(() -> {
            try {
                socket = new ServerSocket(PORT);
                socket.setSoTimeout(1000);
                while (running) {
                    try {
                        Socket s = socket.accept();
                        handle(s);
                    } catch (SocketTimeoutException ignored) {
                        // loop to check `running`
                    } catch (IOException e) {
                        if (running) break;
                    }
                }
            } catch (IOException ignored) {
                // port busy etc. — setup screen keeps showing the code;
                // MainActivity surfaces status via /ping from the PC.
            } finally {
                closeQuietly();
            }
        }, "kelly-pairing");
        thread.start();
    }

    public void stop() {
        running = false;
        closeQuietly();
    }

    private void closeQuietly() {
        try {
            if (socket != null) socket.close();
        } catch (IOException ignored) { }
    }

    private void handle(Socket s) {
        try {
            s.setSoTimeout(10000);
            // The request is read as raw BYTES throughout. (v0.1.6 and
            // earlier read the body as decoded chars counted against
            // the Content-Length BYTE count; any non-ASCII character —
            // an emoji in a category name is enough — made the char
            // count smaller than the byte count, so the read blocked
            // until the socket timed out and the socket closed with
            // no reply at all. The PC then reported "the TV stopped
            // answering" even though the TV was sitting right there.
            // Test configs were pure ASCII, which is why it hid.)
            InputStream in = new BufferedInputStream(s.getInputStream());
            String requestLine = readLine(in);
            if (requestLine == null) { s.close(); return; }
            int contentLength = 0;
            String line;
            while ((line = readLine(in)) != null && !line.isEmpty()) {
                if (line.toLowerCase().startsWith("content-length:")) {
                    contentLength = Integer.parseInt(line.substring(15).trim());
                }
            }
            String[] parts = requestLine.split(" ");
            String method = parts.length > 0 ? parts[0] : "";
            String path = parts.length > 1 ? parts[1] : "";
            OutputStream out = s.getOutputStream();
            if ("GET".equals(method) && "/ping".equals(path)) {
                respond(out, 200, "{\"ok\":true,\"app\":\"kelly-vision\","
                        + "\"version\":\"0.1.13\","
                        + "\"config_applied\":" + configApplied + ","
                        + "\"last_send_id\":\"" + lastSendId + "\"}");
            } else if ("POST".equals(method) && "/config".equals(path)) {
                byte[] buf = new byte[Math.max(0, contentLength)];
                int read = 0;
                while (read < buf.length) {
                    int n = in.read(buf, read, buf.length - read);
                    if (n < 0) break;
                    read += n;
                }
                JSONObject body = new JSONObject(
                        new String(buf, 0, read, StandardCharsets.UTF_8));
                String code = body.optString("pairing_code", "");
                JSONObject cfg = body.optJSONObject("config");
                if (cfg != null && pairingCode.equals(code)) {
                    // Record the acceptance, put the reply ON THE WIRE,
                    // and only then hand the config to the app to apply
                    // (save + reload). Applying first risks the reload
                    // tearing this connection down before the PC has
                    // read the reply — a successful send that looks
                    // like a failure.
                    lastSendId = sanitizeSendId(body.optString("send_id", ""));
                    configApplied = true;
                    respond(out, 200, "{\"ok\":true}");
                    out.flush();
                    callback.onConfig(cfg);
                } else {
                    respond(out, 403, "{\"ok\":false,\"error\":\"bad_code_or_config\"}");
                }
            } else {
                respond(out, 404, "{\"ok\":false,\"error\":\"not_found\"}");
            }
            out.flush();
            s.close();
        } catch (Exception ignored) {
            try { s.close(); } catch (IOException e) { /* already gone */ }
        }
    }

    /** One header line, read byte-wise (headers are ASCII). Returns
     *  null on immediate EOF. */
    private static String readLine(InputStream in) throws IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        int c;
        boolean any = false;
        while ((c = in.read()) >= 0) {
            any = true;
            if (c == '\n') break;
            if (c != '\r') b.write(c);
        }
        if (!any) return null;
        return new String(b.toByteArray(), StandardCharsets.UTF_8);
    }

    /** send_id is PC-generated hex; keep only JSON-safe characters so
     *  it can be embedded in the /ping reply verbatim. */
    private static String sanitizeSendId(String id) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < id.length() && sb.length() < 64; i++) {
            char c = id.charAt(i);
            if ((c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z')
                    || (c >= '0' && c <= '9') || c == '-') {
                sb.append(c);
            }
        }
        return sb.toString();
    }

    private void respond(OutputStream out, int status, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        String head = "HTTP/1.1 " + status + (status == 200 ? " OK" : " Error") + "\r\n"
                + "Content-Type: application/json\r\n"
                + "Content-Length: " + bytes.length + "\r\n"
                + "Connection: close\r\n\r\n";
        out.write(head.getBytes(StandardCharsets.UTF_8));
        out.write(bytes);
    }
}
