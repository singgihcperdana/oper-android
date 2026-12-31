package com.oper.lantransfer;

import android.net.Uri;

import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Thread-safe in-memory state shared between OperHttpServer, OperForegroundService, and MainActivity.
 */
public final class TransferState {

    public static final class SharedItem {
        public final String id;
        public final Uri uri;
        public final String name;
        public final long sizeBytes;
        public final long addedAtMillis;

        public SharedItem(String id, Uri uri, String name, long sizeBytes, long addedAtMillis) {
            this.id = id;
            this.uri = uri;
            this.name = name;
            this.sizeBytes = sizeBytes;
            this.addedAtMillis = addedAtMillis;
        }
    }

    public static final class ActivityItem {
        public final long id;
        public final String name;
        public final long totalBytes;
        public final boolean isUpload; // true = Received (from guest), false = Sent (to guest)
        public final String clientLabel;
        public volatile long transferredBytes;
        public volatile double speedBytesPerSec;
        public volatile boolean done;
        public volatile boolean failed;
        public volatile Uri savedUri;
        public volatile String savedPath;

        public ActivityItem(long id, String name, long totalBytes, boolean isUpload, String clientLabel) {
            this.id = id;
            this.name = name;
            this.totalBytes = totalBytes;
            this.isUpload = isUpload;
            this.clientLabel = clientLabel;
        }

        public int getPercent() {
            if (done) return 100;
            if (totalBytes <= 0) return 0;
            return (int) Math.min(99, (transferredBytes * 100L) / totalBytes);
        }
    }

    public static final class NoteItem {
        public final long id;
        public final String text;
        public final String sender;
        public final long createdAtMillis;

        public NoteItem(long id, String text, String sender, long createdAtMillis) {
            this.id = id;
            this.text = text;
            this.sender = sender;
            this.createdAtMillis = createdAtMillis;
        }
    }

    public interface Listener {
        void onStateChanged();
    }

    private static final String SIZE_FMT_B = " B";
    private static final String SIZE_FMT_KB = "%.1f KB";
    private static final String SIZE_FMT_MB = "%.2f MB";
    private static final String SIZE_FMT_GB = "%.2f GB";

    private static final SecureRandom RANDOM = new SecureRandom();
    private static final TransferState INSTANCE = new TransferState();

    private final CopyOnWriteArrayList<SharedItem> sharedItems = new CopyOnWriteArrayList<>();
    private final CopyOnWriteArrayList<ActivityItem> activities = new CopyOnWriteArrayList<>();
    private final CopyOnWriteArrayList<NoteItem> notes = new CopyOnWriteArrayList<>();
    private final CopyOnWriteArrayList<Listener> listeners = new CopyOnWriteArrayList<>();
    private final Set<String> validSessionTokens = ConcurrentHashMap.newKeySet();
    private final AtomicLong nextActivityId = new AtomicLong(1);
    private final AtomicLong nextNoteId = new AtomicLong(1);
    private final AtomicInteger activeTransfers = new AtomicInteger(0);
    private final AtomicLong syncVersion = new AtomicLong(1);

    private volatile boolean serverRunning = false;
    private volatile String serverUrl = "";
    private volatile boolean pinEnabled = false;
    private volatile String pinCode = generateRandomPin();

    private TransferState() {
    }

    public static TransferState get() {
        return INSTANCE;
    }

    public void addListener(Listener listener) {
        if (!listeners.contains(listener)) {
            listeners.add(listener);
        }
    }

    public void removeListener(Listener listener) {
        listeners.remove(listener);
    }

    public void notifyChanged() {
        for (Listener listener : listeners) {
            listener.onStateChanged();
        }
    }

    public boolean isServerRunning() {
        return serverRunning;
    }

    public void setServerRunning(boolean running, String url) {
        this.serverRunning = running;
        this.serverUrl = url != null ? url : "";
        if (running && pinEnabled) {
            regeneratePin();
        }
        notifyChanged();
    }

    public String getServerUrl() {
        return serverUrl;
    }

    public String getQrUrl() {
        if (serverUrl.isEmpty()) {
            return "";
        }
        return pinEnabled ? (serverUrl + OperConstants.PIN_QUERY_PREFIX + pinCode) : serverUrl;
    }

    public boolean isPinEnabled() {
        return pinEnabled;
    }

    public void setPinEnabled(boolean enabled) {
        this.pinEnabled = enabled;
        if (enabled) {
            regeneratePin();
        } else {
            validSessionTokens.clear();
            notifyChanged();
        }
    }

    public String getPinCode() {
        return pinCode;
    }

    public void regeneratePin() {
        this.pinCode = generateRandomPin();
        this.validSessionTokens.clear();
        notifyChanged();
    }

    public String issueSessionTokenIfPinMatches(String candidatePin) {
        if (!pinEnabled) {
            return "";
        }
        if (candidatePin != null && pinCode.equals(candidatePin.trim())) {
            String token = UUID.randomUUID().toString().replace("-", "");
            validSessionTokens.add(token);
            return token;
        }
        return null;
    }

    public boolean isAuthorized(String sessionToken) {
        if (!pinEnabled) {
            return true;
        }
        return sessionToken != null && validSessionTokens.contains(sessionToken);
    }

    private static String generateRandomPin() {
        return String.valueOf(1000 + RANDOM.nextInt(9000));
    }

    public void addNote(String text, String sender) {
        String clean = text != null ? text.trim() : "";
        if (clean.isEmpty()) {
            return;
        }
        String who = (sender != null && !sender.trim().isEmpty()) ? sender.trim() : OperConstants.SENDER_GUEST_FALLBACK;
        notes.add(0, new NoteItem(nextNoteId.getAndIncrement(), clean, who, System.currentTimeMillis()));
        while (notes.size() > 50) {
            notes.remove(notes.size() - 1);
        }
        syncVersion.incrementAndGet();
        notifyChanged();
    }

    public void clearNotes() {
        if (!notes.isEmpty()) {
            notes.clear();
            syncVersion.incrementAndGet();
            notifyChanged();
        }
    }

    public List<NoteItem> getNotes() {
        return new ArrayList<>(notes);
    }

    public long getSyncVersion() {
        return syncVersion.get();
    }

    public void touchActivity() {
        // Activity hook kept for server request lifecycle
    }

    public int getActiveTransferCount() {
        return activeTransfers.get();
    }

    public List<SharedItem> getSharedItems() {
        return new ArrayList<>(sharedItems);
    }

    public SharedItem findSharedItem(String idOrName) {
        for (SharedItem item : sharedItems) {
            if (item.id.equals(idOrName) || item.name.equals(idOrName)) {
                return item;
            }
        }
        return null;
    }

    public void addSharedItem(SharedItem item) {
        for (SharedItem existing : sharedItems) {
            if (existing.uri.equals(item.uri)) {
                return;
            }
        }
        sharedItems.add(item);
        syncVersion.incrementAndGet();
        notifyChanged();
    }

    public void removeSharedItem(String id) {
        sharedItems.removeIf(item -> item.id.equals(id));
        syncVersion.incrementAndGet();
        notifyChanged();
    }

    public ActivityItem startActivity(String name, long totalBytes, boolean isUpload, String clientLabel) {
        activeTransfers.incrementAndGet();
        ActivityItem item = new ActivityItem(nextActivityId.getAndIncrement(), name, totalBytes, isUpload, clientLabel);
        activities.add(0, item);
        while (activities.size() > 30) {
            activities.remove(activities.size() - 1);
        }
        notifyChanged();
        return item;
    }

    public void finishActivity(ActivityItem item, boolean success) {
        activeTransfers.updateAndGet(v -> Math.max(0, v - 1));
        item.done = success;
        item.failed = !success;
        notifyChanged();
    }

    public void clearCompletedActivities() {
        activities.removeIf(item -> item.done || item.failed);
        notifyChanged();
    }

    public List<ActivityItem> getActivities() {
        return new ArrayList<>(activities);
    }

    public static String formatSize(long bytes) {
        if (bytes < 1024) {
            return bytes + SIZE_FMT_B;
        }
        double kb = bytes / 1024.0;
        if (kb < 1024) {
            return String.format(Locale.US, SIZE_FMT_KB, kb);
        }
        double mb = kb / 1024.0;
        if (mb < 1024) {
            return String.format(Locale.US, SIZE_FMT_MB, mb);
        }
        double gb = mb / 1024.0;
        return String.format(Locale.US, SIZE_FMT_GB, gb);
    }
}
