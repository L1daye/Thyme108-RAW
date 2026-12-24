package app.camprobe;

import app.thyme108.compose.BuildConfig;

import org.json.JSONObject;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.Closeable;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketException;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * v0.9.21 opt-in loopback-only HTTP/JSON debug bridge.
 *
 * The server is a plain JDK ServerSocket bound strictly to 127.0.0.1. Camera access is never
 * performed here: every route delegates to a Host implemented by MainActivity, which dispatches
 * onto the Activity UI thread and reuses LegacyActivity's existing state machine.
 */
final class ThymeMcpBridgeServer {
    interface Host {
        JSONObject health(int port) throws Exception;
        JSONObject state() throws Exception;
        JSONObject preview(int maxEdge, int quality) throws Exception;
        JSONObject setParams(JSONObject body) throws Exception;
        JSONObject startCapture(JSONObject body) throws Exception;
        JSONObject jobStatus(String jobId) throws Exception;
        JSONObject cancelJob(String jobId) throws Exception;
        void log(String message);
    }

    static final class BridgeException extends Exception {
        final int status;
        final String code;
        final JSONObject details;

        BridgeException(int status, String code, String message) {
            this(status, code, message, null);
        }

        BridgeException(int status, String code, String message, JSONObject details) {
            super(message == null ? code : message);
            this.status = status;
            this.code = code == null ? "error" : code;
            this.details = details;
        }
    }

    private static final int MAX_HEADER_BYTES = 16 * 1024;
    private static final int MAX_BODY_BYTES = 64 * 1024;
    private static final int SOCKET_TIMEOUT_MS = 8000;
    private static final int DEFAULT_MAX_EDGE = 768;
    private static final int DEFAULT_QUALITY = 75;
    private static final AtomicInteger SERVER_SEQ = new AtomicInteger(1);

    private final int requestedPort;
    private final File tokenFile;
    private final Host host;
    private final Object lifecycleLock = new Object();
    private final Set<Socket> openSockets = Collections.newSetFromMap(new ConcurrentHashMap<Socket, Boolean>());

    private volatile boolean running = false;
    private volatile int boundPort = -1;
    private String token = "";
    private ServerSocket serverSocket;
    private Thread acceptThread;
    private ThreadPoolExecutor workers;

    ThymeMcpBridgeServer(int requestedPort, File tokenFile, Host host) {
        this.requestedPort = requestedPort;
        this.tokenFile = tokenFile;
        this.host = host;
    }

    int getPort() {
        return boundPort > 0 ? boundPort : requestedPort;
    }

    boolean isRunning() {
        return running;
    }

    void start() throws IOException {
        // Defence in depth: even a future accidental caller cannot open the debug bridge in release.
        if (!BuildConfig.DEBUG) throw new IOException("MCP bridge is disabled in release builds");
        synchronized (lifecycleLock) {
            if (running) return;
            String generated = generateToken();
            try {
                writeToken(generated);
                ServerSocket ss = new ServerSocket();
                ss.setReuseAddress(true);
                ss.bind(new InetSocketAddress(InetAddress.getByName("127.0.0.1"), requestedPort), 16);
                serverSocket = ss;
                boundPort = ss.getLocalPort();
                token = generated;
                final int seq = SERVER_SEQ.getAndIncrement();
                workers = new ThreadPoolExecutor(2, 4, 30L, TimeUnit.SECONDS,
                        new ArrayBlockingQueue<Runnable>(16), new ThreadFactory() {
                    private final AtomicInteger workerSeq = new AtomicInteger(1);
                    @Override public Thread newThread(Runnable r) {
                        Thread t = new Thread(r, "ThymeMcpHttp-" + seq + "-" + workerSeq.getAndIncrement());
                        t.setDaemon(true);
                        return t;
                    }
                }, new ThreadPoolExecutor.AbortPolicy());
                workers.allowCoreThreadTimeOut(true);
                running = true;
                acceptThread = new Thread(new Runnable() {
                    @Override public void run() { acceptLoop(); }
                }, "ThymeMcpAccept-" + seq);
                acceptThread.setDaemon(true);
                acceptThread.start();
                log("state=started bind=127.0.0.1 port=" + boundPort + " token=redacted");
            } catch (IOException e) {
                token = "";
                try { tokenFile.delete(); } catch (Throwable ignored) {}
                throw e;
            } catch (Throwable t) {
                token = "";
                try { tokenFile.delete(); } catch (Throwable ignored) {}
                throw new IOException("bridge start failed: " + t.getMessage(), t);
            }
        }
    }

    void shutdown() {
        ServerSocket ss;
        Thread accept;
        ThreadPoolExecutor pool;
        synchronized (lifecycleLock) {
            if (!running && serverSocket == null && workers == null) return;
            running = false;
            ss = serverSocket;
            accept = acceptThread;
            pool = workers;
            serverSocket = null;
            acceptThread = null;
            workers = null;
        }
        try { if (ss != null) ss.close(); } catch (Throwable ignored) {}
        for (Socket s : new ArrayList<Socket>(openSockets)) closeQuietly(s);
        if (accept != null && accept != Thread.currentThread()) {
            try { accept.join(700L); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
        }
        if (pool != null) {
            pool.shutdownNow();
            if (Thread.currentThread().getName().indexOf("ThymeMcpHttp-") < 0) {
                try { pool.awaitTermination(1200L, TimeUnit.MILLISECONDS); } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
        }
        token = "";
        try { tokenFile.delete(); } catch (Throwable ignored) {}
        log("state=stopped bind=127.0.0.1 port=" + getPort() + " token=deleted");
    }

    private void acceptLoop() {
        while (running) {
            Socket socket = null;
            try {
                ServerSocket ss = serverSocket;
                if (ss == null) break;
                socket = ss.accept();
                socket.setSoTimeout(SOCKET_TIMEOUT_MS);
                socket.setTcpNoDelay(true);
                openSockets.add(socket);
                final Socket accepted = socket;
                final ThreadPoolExecutor pool = workers;
                if (pool == null) { closeQuietly(accepted); openSockets.remove(accepted); break; }
                try {
                    pool.execute(new Runnable() {
                        @Override public void run() { handleConnection(accepted); }
                    });
                } catch (RejectedExecutionException rejected) {
                    openSockets.remove(accepted);
                    try { writeResponse(accepted, jsonResponse(503, errorJson("busy", "Bridge worker pool is full", null))); } catch (Throwable ignored) {}
                    closeQuietly(accepted);
                }
            } catch (SocketException se) {
                if (running) log("accept_socket_error " + se.getMessage());
                break;
            } catch (Throwable t) {
                if (running) log("accept_error " + t.getClass().getSimpleName() + ":" + t.getMessage());
                if (socket != null) { openSockets.remove(socket); closeQuietly(socket); }
            }
        }
    }

    private void handleConnection(Socket socket) {
        long t0 = System.nanoTime();
        String method = "?";
        String path = "?";
        int status = 500;
        boolean shutdownAfterResponse = false;
        try {
            InputStream rawIn = socket.getInputStream();
            OutputStream out = new BufferedOutputStream(socket.getOutputStream(), 16 * 1024);
            HttpRequest request = readRequest(rawIn);
            method = request.method;
            path = request.path;
            if (!"GET".equals(method) && !"POST".equals(method)) {
                status = 405;
                writeResponse(out, socket, jsonResponse(status, errorJson("method_not_allowed", "Only GET and POST are supported", null)));
                return;
            }
            if (request.target.length() > 4096) {
                status = 414;
                writeResponse(out, socket, jsonResponse(status, errorJson("uri_too_long", "Request target is too long", null)));
                return;
            }
            if (!"/health".equals(path)) {
                String supplied = request.headers.get("x-thyme-token");
                if (!constantTimeEquals(token, supplied)) {
                    status = 401;
                    writeResponse(out, socket, jsonResponse(status, errorJson("unauthorized",
                            "Missing or invalid X-Thyme-Token. Read the token from the app-private mcp_bridge_token.txt or pass THYME_BRIDGE_TOKEN.", null)));
                    return;
                }
            }

            HttpResponse response;
            if ("/health".equals(path)) {
                if (!"GET".equals(method)) {
                    response = jsonResponse(405, errorJson("method_not_allowed", "GET /health is required", null));
                } else {
                    JSONObject body = host.health(boundPort);
                    response = jsonResponse(200, body);
                }
            } else if ("/state".equals(path)) {
                if (!"GET".equals(method)) response = jsonResponse(405, errorJson("method_not_allowed", "GET /state is required", null));
                else response = jsonResponse(200, host.state());
            } else if ("/preview".equals(path)) {
                if (!"GET".equals(method)) response = jsonResponse(405, errorJson("method_not_allowed", "GET /preview is required", null));
                else {
                    int maxEdge = intQuery(request.query, "maxEdge", DEFAULT_MAX_EDGE, 64, 2048);
                    int quality = intQuery(request.query, "quality", DEFAULT_QUALITY, 1, 100);
                    response = jsonResponse(200, host.preview(maxEdge, quality));
                }
            } else if ("/params".equals(path)) {
                if (!"POST".equals(method)) response = jsonResponse(405, errorJson("method_not_allowed", "POST /params is required", null));
                else {
                    JSONObject body = parseJsonObject(request.body, "POST /params requires a JSON object body");
                    response = jsonResponse(200, host.setParams(body));
                }
            } else if ("/capture".equals(path)) {
                if (!"POST".equals(method)) response = jsonResponse(405, errorJson("method_not_allowed", "POST /capture is required", null));
                else {
                    JSONObject body = request.body.length == 0 ? new JSONObject() : parseJsonObject(request.body, "POST /capture body must be a JSON object when present");
                    response = jsonResponse(202, host.startCapture(body));
                }
            } else if (path.startsWith("/jobs/")) {
                String rest = path.substring("/jobs/".length());
                if (rest.endsWith("/cancel")) {
                    String id = decodePathSegment(rest.substring(0, rest.length() - "/cancel".length()));
                    if (!"POST".equals(method)) response = jsonResponse(405, errorJson("method_not_allowed", "POST /jobs/{jobId}/cancel is required", null));
                    else {
                        JSONObject result = host.cancelJob(id);
                        response = jsonResponse("canceled".equals(result.optString("status")) ? 200 : 202, result);
                    }
                } else {
                    String id = decodePathSegment(rest);
                    if (!"GET".equals(method)) response = jsonResponse(405, errorJson("method_not_allowed", "GET /jobs/{jobId} is required", null));
                    else response = jsonResponse(200, host.jobStatus(id));
                }
            } else if ("/shutdown".equals(path)) {
                if (!"POST".equals(method)) response = jsonResponse(405, errorJson("method_not_allowed", "POST /shutdown is required", null));
                else {
                    JSONObject body = new JSONObject();
                    body.put("ok", true);
                    body.put("status", "shuttingDown");
                    body.put("message", "Loopback bridge is closing");
                    response = jsonResponse(202, body);
                    shutdownAfterResponse = true;
                }
            } else {
                response = jsonResponse(404, errorJson("not_found", "Unknown bridge endpoint", null));
            }
            status = response.status;
            writeResponse(out, socket, response);
        } catch (BridgeException be) {
            status = be.status;
            try { writeResponse(socket, jsonResponse(be.status, errorJson(be.code, be.getMessage(), be.details))); } catch (Throwable ignored) {}
        } catch (HttpParseException pe) {
            status = pe.status;
            try { writeResponse(socket, jsonResponse(pe.status, errorJson(pe.code, pe.getMessage(), null))); } catch (Throwable ignored) {}
        } catch (Throwable t) {
            status = 500;
            log("handler_error method=" + method + " path=" + safeLogPath(path) + " " + t.getClass().getSimpleName() + ":" + t.getMessage());
            try { writeResponse(socket, jsonResponse(500, errorJson("internal_error", "Bridge internal error", null))); } catch (Throwable ignored) {}
        } finally {
            openSockets.remove(socket);
            closeQuietly(socket);
            long ms = (System.nanoTime() - t0) / 1_000_000L;
            log("req method=" + method + " path=" + safeLogPath(path) + " status=" + status + " ms=" + ms);
            if (shutdownAfterResponse) requestAsyncShutdown();
        }
    }

    private void requestAsyncShutdown() {
        Thread t = new Thread(new Runnable() {
            @Override public void run() {
                try { Thread.sleep(40L); } catch (InterruptedException ignored) {}
                shutdown();
            }
        }, "ThymeMcpShutdown");
        t.setDaemon(true);
        t.start();
    }

    private void writeResponse(Socket socket, HttpResponse response) throws IOException {
        writeResponse(socket.getOutputStream(), socket, response);
    }

    private void writeResponse(OutputStream rawOut, Socket socket, HttpResponse response) throws IOException {
        OutputStream out = rawOut instanceof BufferedOutputStream ? rawOut : new BufferedOutputStream(rawOut, 16 * 1024);
        byte[] body = response.body == null ? new byte[0] : response.body;
        StringBuilder h = new StringBuilder();
        h.append("HTTP/1.1 ").append(response.status).append(' ').append(reason(response.status)).append("\r\n");
        h.append("Content-Type: ").append(response.contentType).append("\r\n");
        h.append("Content-Length: ").append(body.length).append("\r\n");
        h.append("Cache-Control: no-store\r\n");
        h.append("X-Content-Type-Options: nosniff\r\n");
        h.append("Connection: close\r\n\r\n");
        out.write(h.toString().getBytes(StandardCharsets.US_ASCII));
        if (body.length > 0) out.write(body);
        out.flush();
    }

    private static final class HttpRequest {
        String method = "";
        String target = "";
        String path = "";
        String query = "";
        final Map<String, String> headers = new LinkedHashMap<String, String>();
        byte[] body = new byte[0];
    }

    private static final class HttpParseException extends Exception {
        final int status;
        final String code;
        HttpParseException(int status, String code, String message) {
            super(message);
            this.status = status;
            this.code = code;
        }
    }

    private static final class HttpResponse {
        final int status;
        final String contentType;
        final byte[] body;
        HttpResponse(int status, String contentType, byte[] body) {
            this.status = status;
            this.contentType = contentType;
            this.body = body;
        }
    }

    private HttpRequest readRequest(InputStream in) throws IOException, HttpParseException {
        BufferedInputStream bin = new BufferedInputStream(in, 16 * 1024);
        int[] budget = new int[]{MAX_HEADER_BYTES};
        String requestLine = readLine(bin, budget);
        if (requestLine == null || requestLine.isEmpty()) throw new HttpParseException(400, "bad_request", "Empty HTTP request");
        String[] parts = requestLine.split(" ");
        if (parts.length != 3 || !parts[2].startsWith("HTTP/1.")) throw new HttpParseException(400, "bad_request", "Malformed HTTP request line");
        HttpRequest req = new HttpRequest();
        req.method = parts[0].toUpperCase(Locale.US);
        req.target = parts[1];
        int q = req.target.indexOf('?');
        String rawPath = q >= 0 ? req.target.substring(0, q) : req.target;
        req.query = q >= 0 ? req.target.substring(q + 1) : "";
        req.path = rawPath;
        String line;
        int headerCount = 0;
        while ((line = readLine(bin, budget)) != null) {
            if (line.isEmpty()) break;
            if (++headerCount > 80) throw new HttpParseException(431, "headers_too_large", "Too many HTTP headers");
            int colon = line.indexOf(':');
            if (colon <= 0) throw new HttpParseException(400, "bad_request", "Malformed HTTP header");
            String name = line.substring(0, colon).trim().toLowerCase(Locale.US);
            String value = line.substring(colon + 1).trim();
            if (req.headers.containsKey(name)) req.headers.put(name, req.headers.get(name) + ", " + value);
            else req.headers.put(name, value);
        }
        if (req.headers.containsKey("transfer-encoding")) {
            throw new HttpParseException(400, "unsupported_transfer_encoding", "Transfer-Encoding is not supported; send Content-Length");
        }
        long contentLength = 0L;
        if (req.headers.containsKey("content-length")) {
            try { contentLength = Long.parseLong(req.headers.get("content-length").trim()); }
            catch (NumberFormatException nfe) { throw new HttpParseException(400, "bad_content_length", "Invalid Content-Length"); }
            if (contentLength < 0) throw new HttpParseException(400, "bad_content_length", "Invalid Content-Length");
            if (contentLength > MAX_BODY_BYTES) throw new HttpParseException(413, "payload_too_large", "Request body exceeds 65536 bytes");
        }
        if (contentLength > 0L) {
            byte[] body = new byte[(int) contentLength];
            int off = 0;
            while (off < body.length) {
                int n = bin.read(body, off, body.length - off);
                if (n < 0) throw new HttpParseException(400, "incomplete_body", "Request body ended early");
                off += n;
            }
            req.body = body;
        }
        return req;
    }

    private static String readLine(InputStream in, int[] budget) throws IOException, HttpParseException {
        ByteArrayOutputStream bos = new ByteArrayOutputStream(128);
        for (;;) {
            int b = in.read();
            if (b < 0) {
                if (bos.size() == 0) return null;
                break;
            }
            if (--budget[0] < 0) throw new HttpParseException(431, "headers_too_large", "HTTP headers exceed 16384 bytes");
            if (b == '\n') break;
            if (b != '\r') bos.write(b);
            if (bos.size() > 8192) throw new HttpParseException(431, "headers_too_large", "HTTP header line too long");
        }
        return new String(bos.toByteArray(), StandardCharsets.ISO_8859_1);
    }

    private static JSONObject parseJsonObject(byte[] body, String error) throws BridgeException {
        if (body == null || body.length == 0) throw new BridgeException(400, "invalid_json", error);
        try {
            String text = new String(body, StandardCharsets.UTF_8).trim();
            if (!text.startsWith("{")) throw new BridgeException(400, "invalid_json", error);
            return new JSONObject(text);
        } catch (BridgeException be) { throw be; }
        catch (Throwable t) { throw new BridgeException(400, "invalid_json", error); }
    }

    private static int intQuery(String query, String key, int def, int min, int max) throws BridgeException {
        if (query == null || query.isEmpty()) return def;
        Map<String, String> values = parseQuery(query);
        if (!values.containsKey(key)) return def;
        try {
            int v = Integer.parseInt(values.get(key));
            if (v < min || v > max) throw new NumberFormatException();
            return v;
        } catch (Throwable t) {
            throw new BridgeException(400, "invalid_query", key + " must be an integer in [" + min + "," + max + "]");
        }
    }

    private static Map<String, String> parseQuery(String query) {
        Map<String, String> out = new LinkedHashMap<String, String>();
        for (String pair : query.split("&")) {
            if (pair.isEmpty()) continue;
            int eq = pair.indexOf('=');
            String k = eq >= 0 ? pair.substring(0, eq) : pair;
            String v = eq >= 0 ? pair.substring(eq + 1) : "";
            try {
                out.put(URLDecoder.decode(k, "UTF-8"), URLDecoder.decode(v, "UTF-8"));
            } catch (Throwable ignored) {}
        }
        return out;
    }

    private static String decodePathSegment(String raw) throws BridgeException {
        if (raw == null || raw.isEmpty() || raw.indexOf('/') >= 0) throw new BridgeException(404, "not_found", "Unknown job");
        try { return URLDecoder.decode(raw, "UTF-8"); }
        catch (Throwable t) { throw new BridgeException(400, "bad_path", "Invalid path encoding"); }
    }

    private static HttpResponse jsonResponse(int status, JSONObject body) {
        byte[] bytes = body == null ? new byte[0] : body.toString().getBytes(StandardCharsets.UTF_8);
        return new HttpResponse(status, "application/json; charset=utf-8", bytes);
    }

    private static JSONObject errorJson(String code, String message, JSONObject details) {
        JSONObject o = new JSONObject();
        try {
            o.put("ok", false);
            o.put("error", code == null ? "error" : code);
            o.put("message", message == null ? "" : message);
            if (details != null) o.put("details", details);
        } catch (Throwable ignored) {}
        return o;
    }

    private static String reason(int status) {
        switch (status) {
            case 200: return "OK";
            case 202: return "Accepted";
            case 400: return "Bad Request";
            case 401: return "Unauthorized";
            case 404: return "Not Found";
            case 405: return "Method Not Allowed";
            case 409: return "Conflict";
            case 413: return "Payload Too Large";
            case 414: return "URI Too Long";
            case 431: return "Request Header Fields Too Large";
            case 500: return "Internal Server Error";
            case 503: return "Service Unavailable";
            case 504: return "Gateway Timeout";
            default: return "Response";
        }
    }

    private static String safeLogPath(String path) {
        if (path == null) return "?";
        if (path.startsWith("/jobs/")) return "/jobs/{id}";
        return path.length() > 80 ? path.substring(0, 80) : path;
    }

    private static String generateToken() {
        byte[] b = new byte[32];
        new SecureRandom().nextBytes(b);
        StringBuilder sb = new StringBuilder(b.length * 2);
        for (byte x : b) sb.append(String.format(Locale.US, "%02x", x & 0xff));
        return sb.toString();
    }

    private void writeToken(String value) throws IOException {
        File parent = tokenFile.getParentFile();
        if (parent != null && !parent.isDirectory() && !parent.mkdirs()) throw new IOException("token directory unavailable");
        FileOutputStream fos = new FileOutputStream(tokenFile, false);
        try {
            fos.write(value.getBytes(StandardCharsets.US_ASCII));
            fos.flush();
            fos.getFD().sync();
        } finally {
            try { fos.close(); } catch (Throwable ignored) {}
        }
        try {
            tokenFile.setExecutable(false, false);
            tokenFile.setWritable(false, false);
            tokenFile.setReadable(false, false);
            tokenFile.setReadable(true, true);
            tokenFile.setWritable(true, true);
        } catch (Throwable ignored) {}
    }

    private static boolean constantTimeEquals(String expected, String supplied) {
        if (expected == null || expected.isEmpty() || supplied == null) return false;
        byte[] a = expected.getBytes(StandardCharsets.UTF_8);
        byte[] b = supplied.getBytes(StandardCharsets.UTF_8);
        return MessageDigest.isEqual(a, b);
    }

    private void log(String message) {
        try { host.log(message); } catch (Throwable ignored) {}
    }

    private static void closeQuietly(Closeable c) {
        if (c == null) return;
        try { c.close(); } catch (Throwable ignored) {}
    }
}
