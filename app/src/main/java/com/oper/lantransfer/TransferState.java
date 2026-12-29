package com.oper.lantransfer;

import android.net.Uri;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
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

    public interface Listener {
        void onStateChanged();
    }

    private static final TransferState INSTANCE = new TransferState();

    private final CopyOnWriteArrayList<SharedItem> sharedItems = new CopyOnWriteArrayList<>();
    private final CopyOnWriteArrayList<ActivityItem> activities = new CopyOnWriteArrayList<>();
    private final CopyOnWriteArrayList<Listener> listeners = new CopyOnWriteArrayList<>();
    private final AtomicLong nextActivityId = new AtomicLong(1);
    private final AtomicInteger activeTransfers = new AtomicInteger(0);

    private volatile boolean serverRunning = false;
    private volatile String serverUrl = "";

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
        notifyChanged();
    }

    public String getServerUrl() {
        return serverUrl;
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
        notifyChanged();
    }

    public void removeSharedItem(String id) {
        sharedItems.removeIf(item -> item.id.equals(id));
        notifyChanged();
    }

    public ActivityItem startActivity(String name, long totalBytes, boolean isUpload, String clientLabel) {
        activeTransfers.incrementAndGet();
        touchActivity();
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
        touchActivity();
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
            return bytes + " B";
        }
        double kb = bytes / 1024.0;
        if (kb < 1024) {
            return String.format(Locale.US, "%.1f KB", kb);
        }
        double mb = kb / 1024.0;
        if (mb < 1024) {
            return String.format(Locale.US, "%.2f MB", mb);
        }
        double gb = mb / 1024.0;
        return String.format(Locale.US, "%.2f GB", gb);
    }
}
