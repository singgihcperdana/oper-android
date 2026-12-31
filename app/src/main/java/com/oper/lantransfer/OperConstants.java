package com.oper.lantransfer;

/**
 * Global constants shared across package com.oper.lantransfer.
 */
public final class OperConstants {

    private OperConstants() {
    }

    // Network & URL
    public static final int DEFAULT_PORT = 8080;
    public static final String HTTP_PREFIX = "http://";
    public static final String PIN_QUERY_PREFIX = "/?pin=";
    public static final String FALLBACK_LAN_IP = "127.0.0.1";
    public static final String LAN_PREFIX_192 = "192.168.";
    public static final String LAN_PREFIX_10 = "10.";
    public static final String UNKNOWN_IP = "unknown";

    // Storage & MIME
    public static final String OPER_DIR_NAME = "Oper";
    public static final String DOWNLOAD_OPER_PREFIX = "Download/Oper/";
    public static final String MIME_OCTET_STREAM = "application/octet-stream";
    public static final String ASSET_WEB_INDEX = "web/index.html";

    // HTTP Methods & Paths
    public static final String METHOD_GET = "GET";
    public static final String METHOD_POST = "POST";
    public static final String PATH_ROOT = "/";
    public static final String PATH_INDEX = "/index.html";
    public static final String PATH_API_STATUS = "/api/status";
    public static final String PATH_API_AUTH = "/api/auth";
    public static final String PATH_API_SYNC = "/api/sync";
    public static final String PATH_API_FILES = "/api/files";
    public static final String PATH_API_NOTE = "/api/note";
    public static final String PATH_API_UPLOAD = "/api/upload";
    public static final String PATH_API_DOWNLOAD = "/api/download";

    // HTTP Headers, Cookies & Content Types
    public static final String HEADER_X_FILENAME = "x-filename";
    public static final String HEADER_X_SENDER = "x-sender";
    public static final String HEADER_CONTENT_LENGTH = "content-length";
    public static final String HEADER_USER_AGENT = "user-agent";
    public static final String HEADER_COOKIE = "cookie";
    public static final String SESSION_COOKIE_NAME = "oper_session";
    public static final String QUERY_PARAM_ID = "id";
    public static final String QUERY_PARAM_FILE = "file";

    public static final String CONTENT_TYPE_HTML = "text/html; charset=utf-8";
    public static final String CONTENT_TYPE_JSON = "application/json; charset=utf-8";
    public static final String CONTENT_TYPE_TEXT = "text/plain; charset=utf-8";

    // Sender & Device Labels
    public static final String SENDER_HOST = "Host";
    public static final String SENDER_GUEST_FALLBACK = "Guest";
    public static final String DEVICE_IPHONE = "iPhone";
    public static final String DEVICE_IPAD = "iPad";
    public static final String DEVICE_ANDROID = "Android";
    public static final String DEVICE_WINDOWS = "Windows";
    public static final String DEVICE_MAC = "Mac";
    public static final String DEVICE_LINUX = "Linux";
    public static final String DEVICE_GENERIC = "Device";
    public static final String CLIENT_SEPARATOR = " · ";

    // Date Formats
    public static final String TIME_FORMAT_HM = "HH:mm";
    public static final String DATE_FORMAT_FILE = "MMM d, HH:mm";

    // Foreground Service & Notification
    public static final String SERVICE_ACTION_START = "com.oper.lantransfer.START";
    public static final String SERVICE_ACTION_STOP = "com.oper.lantransfer.STOP";
    public static final String NOTIF_CHANNEL_ID = "oper_server_channel";
    public static final String NOTIF_CHANNEL_NAME = "Oper Local Server";
    public static final String NOTIF_CHANNEL_DESC = "Keeps Oper file transfer server running";
    public static final String NOTIF_TITLE = "Oper • Local File Sharing Active";
    public static final String NOTIF_ACTION_OPEN = "Open";
    public static final String NOTIF_ACTION_STOP = "Stop";
    public static final String WIFI_LOCK_TAG = "Oper:WifiLock";

    // QR Colors
    public static final String QR_DARK_HEX = "#16241B";
}
