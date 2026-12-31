package com.oper.lantransfer;

import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketException;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Portable Pure Java HTTP/1.1 Server using ServerSocket for Android.
 * Supports optional 4-digit PIN auth, 2-way Quick Note, Auto-Sync, and 64 KB streaming transfers.
 */
public final class OperHttpServer {

    private static final int BUFFER_SIZE = 64 * 1024; // 64 KB
    private static final long PROGRESS_NOTIFY_INTERVAL_MS = 400L;
    private static final String JSON_OK = "{\"ok\":true}";
    private static final String JSON_UNAUTHORIZED = "{\"status\":\"unauthorized\",\"message\":\"PIN required\"}";
    private static final String JSON_INCORRECT_PIN = "{\"ok\":false,\"message\":\"Incorrect PIN\"}";
    private static final String JSON_MISSING_FILENAME = "{\"status\":\"error\",\"message\":\"Missing X-Filename header\"}";
    private static final String JSON_INVALID_FILENAME = "{\"status\":\"error\",\"message\":\"Invalid filename\"}";

    private final Context context;
    private final int port;
    private final ExecutorService executor = Executors.newCachedThreadPool();
    private volatile boolean running = false;
    private ServerSocket serverSocket;

    public OperHttpServer(Context context, int port) {
        this.context = context.getApplicationContext();
        this.port = port;
    }

    public void start() throws IOException {
        if (running) {
            return;
        }
        serverSocket = new ServerSocket(port);
        running = true;
        executor.execute(() -> {
            while (running && !serverSocket.isClosed()) {
                try {
                    Socket client = serverSocket.accept();
                    executor.execute(() -> handleClient(client));
                } catch (IOException e) {
                    if (running) {
                        // Transient accept error
                    }
                }
            }
        });
    }

    public void stop() {
        running = false;
        if (serverSocket != null) {
            try {
                serverSocket.close();
            } catch (IOException ignored) {
            }
        }
        executor.shutdownNow();
    }

    public static String detectLanIp() {
        String secondary = null;
        try {
            Enumeration<NetworkInterface> interfaces = NetworkInterface.getNetworkInterfaces();
            while (interfaces != null && interfaces.hasMoreElements()) {
                NetworkInterface ni = interfaces.nextElement();
                if (!ni.isUp() || ni.isLoopback() || ni.isVirtual()) {
                    continue;
                }
                Enumeration<InetAddress> addresses = ni.getInetAddresses();
                while (addresses.hasMoreElements()) {
                    InetAddress addr = addresses.nextElement();
                    if (addr instanceof Inet4Address && !addr.isLoopbackAddress()) {
                        String ip = addr.getHostAddress();
                        if (ip != null && (ip.startsWith(OperConstants.LAN_PREFIX_192) || ip.startsWith(OperConstants.LAN_PREFIX_10))) {
                            return ip;
                        }
                        if (addr.isSiteLocalAddress() && secondary == null) {
                            secondary = ip;
                        }
                    }
                }
            }
        } catch (SocketException ignored) {
        }
        return secondary != null ? secondary : OperConstants.FALLBACK_LAN_IP;
    }

    private void handleClient(Socket socket) {
        try (Socket s = socket;
             BufferedInputStream in = new BufferedInputStream(s.getInputStream(), BUFFER_SIZE);
             OutputStream out = s.getOutputStream()) {

            s.setSoTimeout(30_000);
            String requestLine = readLine(in);
            if (requestLine == null || requestLine.isEmpty()) {
                return;
            }

            String[] parts = requestLine.split(" ");
            if (parts.length < 2) {
                sendText(out, 400, "Bad Request");
                return;
            }

            String method = parts[0].toUpperCase(Locale.ROOT);
            String rawTarget = parts[1];

            Map<String, String> headers = new HashMap<>();
            String headerLine;
            while ((headerLine = readLine(in)) != null && !headerLine.isEmpty()) {
                int colon = headerLine.indexOf(':');
                if (colon > 0) {
                    String key = headerLine.substring(0, colon).trim().toLowerCase(Locale.ROOT);
                    String val = headerLine.substring(colon + 1).trim();
                    headers.put(key, val);
                }
            }

            String path = rawTarget;
            String query = "";
            int qIdx = rawTarget.indexOf('?');
            if (qIdx >= 0) {
                path = rawTarget.substring(0, qIdx);
                query = rawTarget.substring(qIdx + 1);
            }

            String remoteIp = s.getInetAddress() != null ? s.getInetAddress().getHostAddress() : OperConstants.UNKNOWN_IP;
            String clientLabel = formatClientLabel(headers.get(OperConstants.HEADER_USER_AGENT), remoteIp);
            String sessionToken = extractCookie(headers.get(OperConstants.HEADER_COOKIE), OperConstants.SESSION_COOKIE_NAME);

            if (OperConstants.METHOD_GET.equals(method) && (OperConstants.PATH_ROOT.equals(path) || OperConstants.PATH_INDEX.equals(path))) {
                serveAssetHtml(out, OperConstants.ASSET_WEB_INDEX);
            } else if (OperConstants.METHOD_GET.equals(method) && OperConstants.PATH_API_STATUS.equals(path)) {
                handleStatus(out, sessionToken);
            } else if (OperConstants.METHOD_POST.equals(method) && OperConstants.PATH_API_AUTH.equals(path)) {
                handleAuth(in, out, headers);
            } else if (!TransferState.get().isAuthorized(sessionToken)) {
                sendJson(out, 401, JSON_UNAUTHORIZED);
            } else if (OperConstants.METHOD_GET.equals(method) && OperConstants.PATH_API_SYNC.equals(path)) {
                handleSync(out);
            } else if (OperConstants.METHOD_GET.equals(method) && OperConstants.PATH_API_FILES.equals(path)) {
                handleListFiles(out);
            } else if (OperConstants.METHOD_POST.equals(method) && OperConstants.PATH_API_NOTE.equals(path)) {
                handleUpdateNote(in, out, headers, clientLabel);
            } else if (OperConstants.METHOD_POST.equals(method) && OperConstants.PATH_API_UPLOAD.equals(path)) {
                s.setSoTimeout(0);
                handleUpload(in, out, headers, clientLabel);
            } else if (OperConstants.METHOD_GET.equals(method) && OperConstants.PATH_API_DOWNLOAD.equals(path)) {
                s.setSoTimeout(0);
                handleDownload(out, query, clientLabel);
            } else {
                sendText(out, 404, "Not Found");
            }
        } catch (IOException ignored) {
        }
    }

    private void serveAssetHtml(OutputStream out, String assetPath) throws IOException {
        byte[] bytes;
        try (InputStream assetIn = context.getAssets().open(assetPath)) {
            ByteArrayOutputStream baos = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int r;
            while ((r = assetIn.read(buf)) != -1) {
                baos.write(buf, 0, r);
            }
            bytes = baos.toByteArray();
        }
        sendBytes(out, 200, OperConstants.CONTENT_TYPE_HTML, bytes);
    }

    private void handleStatus(OutputStream out, String sessionToken) throws IOException {
        TransferState state = TransferState.get();
        boolean pinRequired = state.isPinEnabled();
        boolean authenticated = state.isAuthorized(sessionToken);
        String json = "{\"pinRequired\":" + pinRequired
                + ",\"authenticated\":" + authenticated
                + ",\"syncVersion\":" + state.getSyncVersion() + "}";
        sendJson(out, 200, json);
    }

    private void handleAuth(InputStream in, OutputStream out, Map<String, String> headers) throws IOException {
        String body = readSmallBody(in, headers, 1024);
        String pinCandidate = body.trim();
        TransferState state = TransferState.get();

        if (!state.isPinEnabled()) {
            sendJson(out, 200, JSON_OK);
            return;
        }

        String token = state.issueSessionTokenIfPinMatches(pinCandidate);
        if (token == null) {
            sendJson(out, 401, JSON_INCORRECT_PIN);
            return;
        }

        byte[] bytes = JSON_OK.getBytes(StandardCharsets.UTF_8);
        String respHeaders = "HTTP/1.1 200 OK\r\n"
                + "Content-Type: " + OperConstants.CONTENT_TYPE_JSON + "\r\n"
                + "Set-Cookie: " + OperConstants.SESSION_COOKIE_NAME + "=" + token + "; Path=/; HttpOnly; SameSite=Lax\r\n"
                + "Content-Length: " + bytes.length + "\r\n"
                + "Cache-Control: no-store\r\n"
                + "Connection: close\r\n\r\n";
        out.write(respHeaders.getBytes(StandardCharsets.US_ASCII));
        out.write(bytes);
        out.flush();
    }

    private void handleSync(OutputStream out) throws IOException {
        TransferState state = TransferState.get();
        String filesJson = buildFilesJson(state.getSharedItems());
        String notesJson = buildNotesJson(state.getNotes());
        String json = "{\"syncVersion\":" + state.getSyncVersion()
                + ",\"notes\":" + notesJson
                + ",\"files\":" + filesJson + "}";
        sendJson(out, 200, json);
    }

    private void handleListFiles(OutputStream out) throws IOException {
        String filesJson = buildFilesJson(TransferState.get().getSharedItems());
        sendJson(out, 200, filesJson);
    }

    private void handleUpdateNote(InputStream in, OutputStream out, Map<String, String> headers, String clientLabel) throws IOException {
        String note = readSmallBody(in, headers, 32 * 1024);
        String headerSender = headers.get(OperConstants.HEADER_X_SENDER);
        String sender = clientLabel;
        if (headerSender != null && !headerSender.trim().isEmpty()) {
            String decoded = URLDecoder.decode(headerSender.trim(), StandardCharsets.UTF_8.name());
            if (!decoded.isEmpty()) {
                sender = decoded + " (" + clientLabel + ")";
            }
        }
        TransferState.get().addNote(note, sender);
        sendJson(out, 200, "{\"ok\":true,\"syncVersion\":" + TransferState.get().getSyncVersion() + "}");
    }

    private String buildNotesJson(List<TransferState.NoteItem> items) {
        SimpleDateFormat sdf = new SimpleDateFormat(OperConstants.TIME_FORMAT_HM, Locale.getDefault());
        StringBuilder json = new StringBuilder("[");
        for (int i = 0; i < items.size(); i++) {
            TransferState.NoteItem item = items.get(i);
            if (i > 0) {
                json.append(',');
            }
            json.append("{\"id\":").append(item.id)
                    .append(",\"text\":\"").append(escapeJson(item.text)).append('"')
                    .append(",\"sender\":\"").append(escapeJson(item.sender)).append('"')
                    .append(",\"time\":\"").append(escapeJson(sdf.format(new Date(item.createdAtMillis)))).append("\"}");
        }
        json.append(']');
        return json.toString();
    }

    private String buildFilesJson(List<TransferState.SharedItem> items) {
        SimpleDateFormat sdf = new SimpleDateFormat(OperConstants.DATE_FORMAT_FILE, Locale.getDefault());
        StringBuilder json = new StringBuilder("[");
        for (int i = 0; i < items.size(); i++) {
            TransferState.SharedItem item = items.get(i);
            if (i > 0) {
                json.append(',');
            }
            json.append("{\"id\":\"").append(escapeJson(item.id)).append('"')
                    .append(",\"name\":\"").append(escapeJson(item.name)).append('"')
                    .append(",\"sizeBytes\":").append(item.sizeBytes)
                    .append(",\"size\":\"").append(escapeJson(TransferState.formatSize(item.sizeBytes))).append('"')
                    .append(",\"added\":\"").append(escapeJson(sdf.format(new Date(item.addedAtMillis)))).append("\"}");
        }
        json.append(']');
        return json.toString();
    }

    private void handleUpload(InputStream in, OutputStream out, Map<String, String> headers, String clientLabel) throws IOException {
        String rawFilename = headers.get(OperConstants.HEADER_X_FILENAME);
        if (rawFilename == null || rawFilename.isEmpty()) {
            sendJson(out, 400, JSON_MISSING_FILENAME);
            return;
        }

        String decodedName = URLDecoder.decode(rawFilename, StandardCharsets.UTF_8.name());
        String safeName = sanitizeFilename(decodedName);
        if (safeName.isEmpty()) {
            sendJson(out, 400, JSON_INVALID_FILENAME);
            return;
        }

        long contentLength = parseContentLength(headers);
        TransferState.ActivityItem activity = TransferState.get().startActivity(safeName, Math.max(0, contentLength), true, clientLabel);
        String savedName;
        long totalRead;

        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                savedName = saveToMediaStoreDownloads(in, safeName, contentLength, activity);
            } else {
                savedName = saveToLegacyDownloads(in, safeName, contentLength, activity);
            }
            totalRead = activity.transferredBytes;
        } catch (IOException e) {
            TransferState.get().finishActivity(activity, false);
            sendJson(out, 500, "{\"status\":\"error\",\"message\":\"" + escapeJson(e.getMessage()) + "\"}");
            return;
        }

        TransferState.get().finishActivity(activity, true);
        String json = "{\"status\":\"ok\",\"filename\":\"" + escapeJson(savedName)
                + "\",\"sizeBytes\":" + totalRead
                + ",\"size\":\"" + escapeJson(TransferState.formatSize(totalRead)) + "\"}";
        sendJson(out, 200, json);
    }

    private String saveToMediaStoreDownloads(InputStream in, String filename, long contentLength, TransferState.ActivityItem activity) throws IOException {
        ContentResolver resolver = context.getContentResolver();
        ContentValues values = new ContentValues();
        values.put(MediaStore.Downloads.DISPLAY_NAME, filename);
        values.put(MediaStore.Downloads.MIME_TYPE, OperConstants.MIME_OCTET_STREAM);
        values.put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/" + OperConstants.OPER_DIR_NAME);
        values.put(MediaStore.Downloads.IS_PENDING, 1);

        Uri itemUri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values);
        if (itemUri == null) {
            throw new IOException("Unable to create file in Download/Oper");
        }

        try (OutputStream fileOut = resolver.openOutputStream(itemUri)) {
            if (fileOut == null) {
                throw new IOException("Unable to open output stream");
            }
            streamInputToOutput(in, fileOut, contentLength, activity);
        } catch (IOException e) {
            resolver.delete(itemUri, null, null);
            throw e;
        }

        ContentValues publish = new ContentValues();
        publish.put(MediaStore.Downloads.IS_PENDING, 0);
        resolver.update(itemUri, publish, null, null);
        activity.savedUri = itemUri;
        activity.savedPath = OperConstants.DOWNLOAD_OPER_PREFIX + filename;
        return filename;
    }

    @SuppressWarnings("deprecation")
    private String saveToLegacyDownloads(InputStream in, String filename, long contentLength, TransferState.ActivityItem activity) throws IOException {
        File dir = new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), OperConstants.OPER_DIR_NAME);
        if (!dir.exists() && !dir.mkdirs()) {
            throw new IOException("Unable to create Download/Oper directory");
        }
        File target = resolveUniqueFile(dir, filename);
        try (FileOutputStream fileOut = new FileOutputStream(target)) {
            streamInputToOutput(in, fileOut, contentLength, activity);
        } catch (IOException e) {
            if (target.exists()) {
                //noinspection ResultOfMethodCallIgnored
                target.delete();
            }
            throw e;
        }
        activity.savedPath = OperConstants.DOWNLOAD_OPER_PREFIX + target.getName();
        return target.getName();
    }

    private void streamInputToOutput(InputStream in, OutputStream out, long contentLength, TransferState.ActivityItem activity) throws IOException {
        byte[] buffer = new byte[BUFFER_SIZE];
        long total = 0;
        long lastNotifyTime = System.currentTimeMillis();
        long lastNotifyBytes = 0;

        while (contentLength < 0 || total < contentLength) {
            int toRead = buffer.length;
            if (contentLength >= 0) {
                long remaining = contentLength - total;
                if (remaining <= 0) {
                    break;
                }
                toRead = (int) Math.min(buffer.length, remaining);
            }
            int read = in.read(buffer, 0, toRead);
            if (read == -1) {
                if (contentLength > 0 && total < contentLength) {
                    throw new IOException("Connection closed before upload finished");
                }
                break;
            }
            out.write(buffer, 0, read);
            total += read;
            activity.transferredBytes = total;

            long now = System.currentTimeMillis();
            long dt = now - lastNotifyTime;
            if (dt >= PROGRESS_NOTIFY_INTERVAL_MS) {
                activity.speedBytesPerSec = ((total - lastNotifyBytes) * 1000.0) / dt;
                lastNotifyTime = now;
                lastNotifyBytes = total;
                TransferState.get().notifyChanged();
            }
        }
        out.flush();
    }

    private void handleDownload(OutputStream out, String query, String clientLabel) throws IOException {
        String idParam = extractQueryParam(query, OperConstants.QUERY_PARAM_ID);
        String fileParam = extractQueryParam(query, OperConstants.QUERY_PARAM_FILE);
        String lookup = idParam != null ? idParam : fileParam;
        if (lookup == null || lookup.isEmpty()) {
            sendText(out, 400, "Missing file parameter");
            return;
        }

        String decodedLookup = URLDecoder.decode(lookup, StandardCharsets.UTF_8.name());
        TransferState.SharedItem item = TransferState.get().findSharedItem(decodedLookup);
        if (item == null) {
            sendText(out, 404, "File not found");
            return;
        }

        String asciiFallback = item.name.replaceAll("[^\\x20-\\x7E]", "_").replace("\"", "_");
        String utf8Encoded = URLEncoder.encode(item.name, StandardCharsets.UTF_8.name()).replace("+", "%20");

        String headerBlock = "HTTP/1.1 200 OK\r\n"
                + "Content-Type: " + OperConstants.MIME_OCTET_STREAM + "\r\n"
                + "Content-Disposition: attachment; filename=\"" + asciiFallback + "\"; filename*=UTF-8''" + utf8Encoded + "\r\n"
                + (item.sizeBytes >= 0 ? "Content-Length: " + item.sizeBytes + "\r\n" : "")
                + "Connection: close\r\n\r\n";
        out.write(headerBlock.getBytes(StandardCharsets.US_ASCII));

        TransferState.ActivityItem activity = TransferState.get().startActivity(item.name, item.sizeBytes, false, clientLabel);
        byte[] buffer = new byte[BUFFER_SIZE];
        long total = 0;
        long lastNotifyTime = System.currentTimeMillis();
        long lastNotifyBytes = 0;

        try (InputStream fileIn = context.getContentResolver().openInputStream(item.uri)) {
            if (fileIn == null) {
                throw new IOException("Cannot open shared file");
            }
            int read;
            while ((read = fileIn.read(buffer)) != -1) {
                out.write(buffer, 0, read);
                total += read;
                activity.transferredBytes = total;

                long now = System.currentTimeMillis();
                long dt = now - lastNotifyTime;
                if (dt >= PROGRESS_NOTIFY_INTERVAL_MS) {
                    activity.speedBytesPerSec = ((total - lastNotifyBytes) * 1000.0) / dt;
                    lastNotifyTime = now;
                    lastNotifyBytes = total;
                    TransferState.get().notifyChanged();
                }
            }
            out.flush();
            TransferState.get().finishActivity(activity, true);
        } catch (IOException e) {
            TransferState.get().finishActivity(activity, false);
            throw e;
        }
    }

    private static long parseContentLength(Map<String, String> headers) {
        String clHeader = headers.get(OperConstants.HEADER_CONTENT_LENGTH);
        if (clHeader != null) {
            try {
                return Long.parseLong(clHeader.trim());
            } catch (NumberFormatException ignored) {
            }
        }
        return -1L;
    }

    private static String readSmallBody(InputStream in, Map<String, String> headers, int maxBytes) throws IOException {
        long cl = parseContentLength(headers);
        if (cl <= 0) {
            return "";
        }
        int toRead = (int) Math.min(cl, maxBytes);
        ByteArrayOutputStream baos = new ByteArrayOutputStream(toRead);
        byte[] buf = new byte[1024];
        int remaining = toRead;
        while (remaining > 0) {
            int r = in.read(buf, 0, Math.min(buf.length, remaining));
            if (r == -1) break;
            baos.write(buf, 0, r);
            remaining -= r;
        }
        return baos.toString(StandardCharsets.UTF_8.name());
    }

    private static String extractCookie(String cookieHeader, String name) {
        if (cookieHeader == null || cookieHeader.isEmpty()) {
            return null;
        }
        for (String part : cookieHeader.split(";")) {
            String trimmed = part.trim();
            int eq = trimmed.indexOf('=');
            if (eq > 0 && name.equals(trimmed.substring(0, eq).trim())) {
                return trimmed.substring(eq + 1).trim();
            }
        }
        return null;
    }

    private static String formatClientLabel(String userAgent, String ip) {
        String ua = userAgent != null ? userAgent : "";
        String device;
        if (ua.contains(OperConstants.DEVICE_IPHONE)) {
            device = OperConstants.DEVICE_IPHONE;
        } else if (ua.contains(OperConstants.DEVICE_IPAD)) {
            device = OperConstants.DEVICE_IPAD;
        } else if (ua.contains(OperConstants.DEVICE_ANDROID)) {
            device = OperConstants.DEVICE_ANDROID;
        } else if (ua.contains(OperConstants.DEVICE_WINDOWS)) {
            device = OperConstants.DEVICE_WINDOWS;
        } else if (ua.contains("Macintosh")) {
            device = OperConstants.DEVICE_MAC;
        } else if (ua.contains(OperConstants.DEVICE_LINUX)) {
            device = OperConstants.DEVICE_LINUX;
        } else {
            device = OperConstants.DEVICE_GENERIC;
        }
        return device + OperConstants.CLIENT_SEPARATOR + ip;
    }

    private static File resolveUniqueFile(File dir, String filename) {
        File candidate = new File(dir, filename);
        if (!candidate.exists()) {
            return candidate;
        }
        int dot = filename.lastIndexOf('.');
        String base = dot > 0 ? filename.substring(0, dot) : filename;
        String ext = dot > 0 ? filename.substring(dot) : "";
        int count = 1;
        while (true) {
            File next = new File(dir, base + " (" + count + ")" + ext);
            if (!next.exists()) {
                return next;
            }
            count++;
        }
    }

    private static String sanitizeFilename(String raw) {
        String normalized = raw.replace('\\', '/');
        int lastSlash = normalized.lastIndexOf('/');
        String base = lastSlash >= 0 ? normalized.substring(lastSlash + 1) : normalized;
        base = base.replaceAll("[\\x00-\\x1F\\x7F<>:\"|?*]", "_").trim();
        if (".".equals(base) || "..".equals(base)) {
            return "";
        }
        return base;
    }

    private static String extractQueryParam(String rawQuery, String key) {
        if (rawQuery == null || rawQuery.isEmpty()) {
            return null;
        }
        for (String pair : rawQuery.split("&")) {
            int idx = pair.indexOf('=');
            String k = idx >= 0 ? pair.substring(0, idx) : pair;
            if (key.equals(k)) {
                return idx >= 0 ? pair.substring(idx + 1) : "";
            }
        }
        return null;
    }

    private static String readLine(InputStream in) throws IOException {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        int b;
        while ((b = in.read()) != -1) {
            if (b == '\n') {
                break;
            }
            if (b != '\r') {
                baos.write(b);
            }
        }
        if (b == -1 && baos.size() == 0) {
            return null;
        }
        return baos.toString(StandardCharsets.UTF_8.name());
    }

    private static void sendText(OutputStream out, int status, String text) throws IOException {
        sendBytes(out, status, OperConstants.CONTENT_TYPE_TEXT, text.getBytes(StandardCharsets.UTF_8));
    }

    private static void sendJson(OutputStream out, int status, String json) throws IOException {
        sendBytes(out, status, OperConstants.CONTENT_TYPE_JSON, json.getBytes(StandardCharsets.UTF_8));
    }

    private static void sendBytes(OutputStream out, int status, String contentType, byte[] body) throws IOException {
        String statusText = status == 200 ? "OK" : status == 400 ? "Bad Request" : status == 401 ? "Unauthorized" : status == 404 ? "Not Found" : "Error";
        String headers = "HTTP/1.1 " + status + " " + statusText + "\r\n"
                + "Content-Type: " + contentType + "\r\n"
                + "Content-Length: " + body.length + "\r\n"
                + "Cache-Control: no-store\r\n"
                + "Connection: close\r\n\r\n";
        out.write(headers.getBytes(StandardCharsets.US_ASCII));
        out.write(body);
        out.flush();
    }

    private static String escapeJson(String s) {
        if (s == null) return "";
        StringBuilder sb = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '"': sb.append("\\\""); break;
                case '\\': sb.append("\\\\"); break;
                case '\n': sb.append("\\n"); break;
                case '\r': sb.append("\\r"); break;
                case '\t': sb.append("\\t"); break;
                default:
                    if (c < 0x20) {
                        sb.append(String.format(Locale.US, "\\u%04x", (int) c));
                    } else {
                        sb.append(c);
                    }
            }
        }
        return sb.toString();
    }
}
