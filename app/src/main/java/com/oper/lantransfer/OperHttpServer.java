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
 * Streams uploads to Download/Oper and downloads from user-picked SharedItems using 64 KB chunks.
 */
public final class OperHttpServer {

    private static final int BUFFER_SIZE = 64 * 1024; // 64 KB
    private static final long PROGRESS_NOTIFY_INTERVAL_MS = 400L;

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
                        if (ip != null && (ip.startsWith("192.168.") || ip.startsWith("10."))) {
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
        return secondary != null ? secondary : "127.0.0.1";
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

            String remoteIp = s.getInetAddress() != null ? s.getInetAddress().getHostAddress() : "unknown";
            String clientLabel = formatClientLabel(headers.get("user-agent"), remoteIp);

            if ("GET".equals(method) && ("/".equals(path) || "/index.html".equals(path))) {
                serveAssetHtml(out, "web/index.html");
            } else if ("GET".equals(method) && "/api/files".equals(path)) {
                handleListFiles(out);
            } else if ("POST".equals(method) && "/api/upload".equals(path)) {
                s.setSoTimeout(0); // Allow long streaming uploads
                handleUpload(in, out, headers, clientLabel);
            } else if ("GET".equals(method) && "/api/download".equals(path)) {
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
        sendBytes(out, 200, "text/html; charset=utf-8", bytes);
    }

    private void handleListFiles(OutputStream out) throws IOException {
        TransferState.get().touchActivity();
        List<TransferState.SharedItem> items = TransferState.get().getSharedItems();
        SimpleDateFormat sdf = new SimpleDateFormat("MMM d, HH:mm", Locale.getDefault());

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
        sendBytes(out, 200, "application/json; charset=utf-8", json.toString().getBytes(StandardCharsets.UTF_8));
    }

    private void handleUpload(InputStream in, OutputStream out, Map<String, String> headers, String clientLabel) throws IOException {
        String rawFilename = headers.get("x-filename");
        if (rawFilename == null || rawFilename.isEmpty()) {
            sendJson(out, 400, "{\"status\":\"error\",\"message\":\"Missing X-Filename header\"}");
            return;
        }

        String decodedName = URLDecoder.decode(rawFilename, StandardCharsets.UTF_8.name());
        String safeName = sanitizeFilename(decodedName);
        if (safeName.isEmpty()) {
            sendJson(out, 400, "{\"status\":\"error\",\"message\":\"Invalid filename\"}");
            return;
        }

        long contentLength = -1L;
        String clHeader = headers.get("content-length");
        if (clHeader != null) {
            try {
                contentLength = Long.parseLong(clHeader.trim());
            } catch (NumberFormatException ignored) {
            }
        }

        TransferState.ActivityItem activity = TransferState.get().startActivity(safeName, Math.max(0, contentLength), true, clientLabel);
        boolean success = false;
        String savedName = safeName;
        long totalRead = 0;

        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                savedName = saveToMediaStoreDownloads(in, safeName, contentLength, activity);
            } else {
                savedName = saveToLegacyDownloads(in, safeName, contentLength, activity);
            }
            totalRead = activity.transferredBytes;
            success = true;
        } catch (IOException e) {
            TransferState.get().finishActivity(activity, false);
            sendJson(out, 500, "{\"status\":\"error\",\"message\":\"" + escapeJson(e.getMessage()) + "\"}");
            return;
        }

        TransferState.get().finishActivity(activity, success);
        String json = "{\"status\":\"ok\",\"filename\":\"" + escapeJson(savedName)
                + "\",\"sizeBytes\":" + totalRead
                + ",\"size\":\"" + escapeJson(TransferState.formatSize(totalRead)) + "\"}";
        sendJson(out, 200, json);
    }

    private String saveToMediaStoreDownloads(InputStream in, String filename, long contentLength, TransferState.ActivityItem activity) throws IOException {
        ContentResolver resolver = context.getContentResolver();
        ContentValues values = new ContentValues();
        values.put(MediaStore.Downloads.DISPLAY_NAME, filename);
        values.put(MediaStore.Downloads.MIME_TYPE, "application/octet-stream");
        values.put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/Oper");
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
        return filename;
    }

    @SuppressWarnings("deprecation")
    private String saveToLegacyDownloads(InputStream in, String filename, long contentLength, TransferState.ActivityItem activity) throws IOException {
        File dir = new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "Oper");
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
                TransferState.get().touchActivity();
                TransferState.get().notifyChanged();
            }
        }
        out.flush();
    }

    private void handleDownload(OutputStream out, String query, String clientLabel) throws IOException {
        String idParam = extractQueryParam(query, "id");
        String fileParam = extractQueryParam(query, "file");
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
                + "Content-Type: application/octet-stream\r\n"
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
                    TransferState.get().touchActivity();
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

    private static String formatClientLabel(String userAgent, String ip) {
        String ua = userAgent != null ? userAgent : "";
        String device;
        if (ua.contains("iPhone") || ua.contains("iPad")) {
            device = ua.contains("iPad") ? "iPad" : "iPhone";
            if (ua.contains("Safari") && !ua.contains("CriOS")) {
                device += " Safari";
            }
        } else if (ua.contains("Android")) {
            device = "Android";
            if (ua.contains("Chrome")) {
                device += " Chrome";
            }
        } else if (ua.contains("Windows")) {
            device = "Windows";
            if (ua.contains("Edg/")) {
                device += " Edge";
            } else if (ua.contains("Chrome")) {
                device += " Chrome";
            }
        } else if (ua.contains("Macintosh")) {
            device = "Mac";
        } else {
            device = "Browser";
        }
        return device + " · " + ip;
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
        sendBytes(out, status, "text/plain; charset=utf-8", text.getBytes(StandardCharsets.UTF_8));
    }

    private static void sendJson(OutputStream out, int status, String json) throws IOException {
        sendBytes(out, status, "application/json; charset=utf-8", json.getBytes(StandardCharsets.UTF_8));
    }

    private static void sendBytes(OutputStream out, int status, String contentType, byte[] body) throws IOException {
        String statusText = status == 200 ? "OK" : status == 400 ? "Bad Request" : status == 404 ? "Not Found" : "Error";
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
