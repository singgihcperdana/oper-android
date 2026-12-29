package com.oper.lantransfer;

import android.Manifest;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.OpenableColumns;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;

import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * Main screen for Oper — LAN File Transfer (Android Host).
 */
public final class MainActivity extends AppCompatActivity implements TransferState.Listener {

    private TextView statusPill;
    private TextView connectSubtitle;
    private Button resumeButton;
    private View qrSection;
    private ImageView qrImageView;
    private TextView urlText;
    private Button copyUrlButton;

    private View sharedHeader;
    private TextView sharedCountBadge;
    private TextView sharedSubtitle;
    private TextView sharedChevron;
    private View sharedBody;
    private Button pickFilesButton;
    private LinearLayout sharedListContainer;
    private TextView sharedEmptyText;

    private View activityHeader;
    private TextView activityBadge;
    private TextView activitySubtitle;
    private TextView activityChevron;
    private View activityBody;
    private TextView activityPausedNote;
    private TextView clearDoneButton;
    private LinearLayout activityListContainer;
    private TextView activityEmptyText;

    private boolean sharedOpen = false;
    private boolean activityOpen = false;
    private String lastQrUrl = "";

    private final ActivityResultLauncher<Intent> pickFilesLauncher =
            registerForActivityResult(new ActivityResultContracts.StartActivityForResult(), result -> {
                if (result.getResultCode() != RESULT_OK || result.getData() == null) {
                    return;
                }
                Intent data = result.getData();
                if (data.getClipData() != null) {
                    ClipData clip = data.getClipData();
                    for (int i = 0; i < clip.getItemCount(); i++) {
                        addSharedUri(clip.getItemAt(i).getUri());
                    }
                } else if (data.getData() != null) {
                    addSharedUri(data.getData());
                }
            });

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);
        bindViews();
        setupInteractions();
        requestNeededPermissions();

        // Auto-start server when app opens
        OperForegroundService.start(this);
    }

    @Override
    protected void onStart() {
        super.onStart();
        TransferState.get().addListener(this);
        renderState();
    }

    @Override
    protected void onStop() {
        TransferState.get().removeListener(this);
        super.onStop();
    }

    @Override
    public void onStateChanged() {
        runOnUiThread(this::renderState);
    }

    private void bindViews() {
        statusPill = findViewById(R.id.statusPill);
        connectSubtitle = findViewById(R.id.connectSubtitle);
        resumeButton = findViewById(R.id.resumeButton);
        qrSection = findViewById(R.id.qrSection);
        qrImageView = findViewById(R.id.qrImageView);
        urlText = findViewById(R.id.urlText);
        copyUrlButton = findViewById(R.id.copyUrlButton);

        sharedHeader = findViewById(R.id.sharedHeader);
        sharedCountBadge = findViewById(R.id.sharedCountBadge);
        sharedSubtitle = findViewById(R.id.sharedSubtitle);
        sharedChevron = findViewById(R.id.sharedChevron);
        sharedBody = findViewById(R.id.sharedBody);
        pickFilesButton = findViewById(R.id.pickFilesButton);
        sharedListContainer = findViewById(R.id.sharedListContainer);
        sharedEmptyText = findViewById(R.id.sharedEmptyText);

        activityHeader = findViewById(R.id.activityHeader);
        activityBadge = findViewById(R.id.activityBadge);
        activitySubtitle = findViewById(R.id.activitySubtitle);
        activityChevron = findViewById(R.id.activityChevron);
        activityBody = findViewById(R.id.activityBody);
        activityPausedNote = findViewById(R.id.activityPausedNote);
        clearDoneButton = findViewById(R.id.clearDoneButton);
        activityListContainer = findViewById(R.id.activityListContainer);
        activityEmptyText = findViewById(R.id.activityEmptyText);
    }

    private void setupInteractions() {
        resumeButton.setOnClickListener(v -> OperForegroundService.start(this));

        copyUrlButton.setOnClickListener(v -> {
            String url = TransferState.get().getServerUrl();
            ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null && !url.isEmpty()) {
                cm.setPrimaryClip(ClipData.newPlainText("Oper URL", url));
                copyUrlButton.setText("Copied");
                copyUrlButton.postDelayed(() -> copyUrlButton.setText("Copy URL"), 2000);
            }
        });

        sharedHeader.setOnClickListener(v -> {
            sharedOpen = !sharedOpen;
            renderState();
        });

        pickFilesButton.setOnClickListener(v -> openFilePicker());

        activityHeader.setOnClickListener(v -> {
            activityOpen = !activityOpen;
            renderState();
        });

        clearDoneButton.setOnClickListener(v -> TransferState.get().clearCompletedActivities());
    }

    private void openFilePicker() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("*/*");
        intent.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        pickFilesLauncher.launch(intent);
    }

    private void addSharedUri(Uri uri) {
        if (uri == null) return;
        try {
            getContentResolver().takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
        } catch (SecurityException ignored) {
        }
        String name = "file";
        long size = -1L;
        try (Cursor cursor = getContentResolver().query(uri, null, null, null, null)) {
            if (cursor != null && cursor.moveToFirst()) {
                int nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                int sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE);
                if (nameIdx >= 0) {
                    name = cursor.getString(nameIdx);
                }
                if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) {
                    size = cursor.getLong(sizeIdx);
                }
            }
        }
        TransferState.get().addSharedItem(
                new TransferState.SharedItem(UUID.randomUUID().toString(), uri, name, size, System.currentTimeMillis()));
    }

    private void renderState() {
        TransferState state = TransferState.get();
        boolean running = state.isServerRunning();

        if (running) {
            statusPill.setText("● Active");
            statusPill.setBackgroundResource(R.drawable.bg_pill_active);
            statusPill.setTextColor(ContextCompat.getColor(this, R.color.active_text));
            connectSubtitle.setText("Scan the QR code to join");
            resumeButton.setVisibility(View.GONE);
            qrSection.setVisibility(View.VISIBLE);

            String url = state.getServerUrl();
            urlText.setText(url);
            if (!url.isEmpty() && !url.equals(lastQrUrl)) {
                lastQrUrl = url;
                Bitmap qrBmp = QrCodeGenerator.toBitmap(url, 480);
                qrImageView.setImageBitmap(qrBmp);
            }
        } else {
            statusPill.setText("○ Stopped");
            statusPill.setBackgroundResource(R.drawable.bg_pill_stopped);
            statusPill.setTextColor(ContextCompat.getColor(this, R.color.muted));
            connectSubtitle.setText("Sharing paused. Resume or reopen app to share");
            resumeButton.setVisibility(View.VISIBLE);
            qrSection.setVisibility(View.GONE);
        }

        renderSharedPanel(state);
        renderActivityPanel(state);
    }

    private void renderSharedPanel(TransferState state) {
        List<TransferState.SharedItem> items = state.getSharedItems();
        sharedCountBadge.setText(String.valueOf(items.size()));
        sharedSubtitle.setText(sharedOpen ? "Tap to collapse" : "Tap to manage shared files");
        sharedChevron.setText(sharedOpen ? "▲" : "▼");
        sharedBody.setVisibility(sharedOpen ? View.VISIBLE : View.GONE);

        if (!sharedOpen) {
            return;
        }

        sharedListContainer.removeAllViews();
        sharedEmptyText.setVisibility(items.isEmpty() ? View.VISIBLE : View.GONE);

        for (TransferState.SharedItem item : items) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(0, dp(8), 0, dp(8));

            LinearLayout info = new LinearLayout(this);
            info.setOrientation(LinearLayout.VERTICAL);
            LinearLayout.LayoutParams infoParams = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
            info.setLayoutParams(infoParams);

            TextView nameView = new TextView(this);
            nameView.setText(item.name);
            nameView.setTextColor(ContextCompat.getColor(this, R.color.ink));
            nameView.setTextSize(14f);
            nameView.setTypeface(null, android.graphics.Typeface.BOLD);
            nameView.setSingleLine(true);
            nameView.setEllipsize(TextUtils.TruncateAt.MIDDLE);

            TextView sizeView = new TextView(this);
            sizeView.setText(item.sizeBytes >= 0 ? TransferState.formatSize(item.sizeBytes) : "Unknown size");
            sizeView.setTextColor(ContextCompat.getColor(this, R.color.muted));
            sizeView.setTextSize(12f);

            info.addView(nameView);
            info.addView(sizeView);

            TextView removeBtn = new TextView(this);
            removeBtn.setText("✕");
            removeBtn.setTextColor(ContextCompat.getColor(this, R.color.muted));
            removeBtn.setTextSize(16f);
            removeBtn.setPadding(dp(12), dp(6), dp(6), dp(6));
            removeBtn.setOnClickListener(v -> state.removeSharedItem(item.id));

            row.addView(info);
            row.addView(removeBtn);
            sharedListContainer.addView(row);
        }
    }

    private void renderActivityPanel(TransferState state) {
        List<TransferState.ActivityItem> items = state.getActivities();
        int activeCount = state.getActiveTransferCount();

        if (items.isEmpty()) {
            activityBadge.setVisibility(View.GONE);
        } else {
            activityBadge.setVisibility(View.VISIBLE);
            if (activeCount > 0) {
                activityBadge.setText("● " + activeCount + " active");
                activityBadge.setBackgroundResource(R.drawable.bg_pill_active);
                activityBadge.setTextColor(ContextCompat.getColor(this, R.color.forest));
            } else {
                activityBadge.setText(String.valueOf(items.size()));
                activityBadge.setBackgroundResource(R.drawable.bg_soft_tile);
                activityBadge.setTextColor(ContextCompat.getColor(this, R.color.forest));
            }
        }

        activitySubtitle.setText(activityOpen ? "Tap to collapse" : "Tap to view transfer progress & history");
        activityChevron.setText(activityOpen ? "▲" : "▼");
        activityBody.setVisibility(activityOpen ? View.VISIBLE : View.GONE);

        if (!activityOpen) {
            return;
        }

        activityPausedNote.setVisibility(View.GONE);
        boolean hasDone = false;
        for (TransferState.ActivityItem item : items) {
            if (item.done || item.failed) {
                hasDone = true;
                break;
            }
        }
        clearDoneButton.setVisibility(hasDone ? View.VISIBLE : View.GONE);
        activityEmptyText.setVisibility(items.isEmpty() ? View.VISIBLE : View.GONE);

        activityListContainer.removeAllViews();
        for (TransferState.ActivityItem item : items) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.VERTICAL);
            row.setPadding(0, dp(8), 0, dp(8));

            LinearLayout top = new LinearLayout(this);
            top.setOrientation(LinearLayout.HORIZONTAL);
            top.setGravity(Gravity.CENTER_VERTICAL);

            TextView nameView = new TextView(this);
            nameView.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
            nameView.setText((item.isUpload ? "↓ " : "↑ ") + item.name);
            nameView.setTextColor(ContextCompat.getColor(this, R.color.ink));
            nameView.setTextSize(14f);
            nameView.setTypeface(null, android.graphics.Typeface.BOLD);

            TextView statusBadge = new TextView(this);
            statusBadge.setPadding(dp(8), dp(2), dp(8), dp(2));
            statusBadge.setTextSize(12f);
            statusBadge.setTypeface(null, android.graphics.Typeface.BOLD);
            if (item.failed) {
                statusBadge.setText("Failed");
                statusBadge.setBackgroundResource(R.drawable.bg_pill_stopped);
                statusBadge.setTextColor(ContextCompat.getColor(this, R.color.muted));
            } else if (item.done) {
                statusBadge.setText("Done");
                statusBadge.setBackgroundResource(R.drawable.bg_soft_tile);
                statusBadge.setTextColor(ContextCompat.getColor(this, R.color.forest));
            } else {
                statusBadge.setText(item.getPercent() + "%");
                statusBadge.setBackgroundResource(R.drawable.bg_pill_active);
                statusBadge.setTextColor(ContextCompat.getColor(this, R.color.forest));
            }

            top.addView(nameView);
            top.addView(statusBadge);
            row.addView(top);

            String dirLabel = item.isUpload ? "Received" : "Sent";
            String sizeLabel = TransferState.formatSize(item.totalBytes > 0 ? item.totalBytes : item.transferredBytes);
            String speedLabel = (!item.done && !item.failed && item.speedBytesPerSec > 0)
                    ? String.format(Locale.US, " · %.2f MB/s", item.speedBytesPerSec / (1024.0 * 1024.0))
                    : "";

            TextView metaView = new TextView(this);
            metaView.setText(dirLabel + " · " + sizeLabel + speedLabel);
            metaView.setTextColor(ContextCompat.getColor(this, R.color.muted));
            metaView.setTextSize(12f);
            row.addView(metaView);

            if (item.clientLabel != null && !item.clientLabel.isEmpty()) {
                TextView clientView = new TextView(this);
                clientView.setText((item.isUpload ? "From " : "To ") + item.clientLabel);
                clientView.setTextColor(ContextCompat.getColor(this, R.color.muted));
                clientView.setTextSize(11f);
                row.addView(clientView);
            }

            if (!item.done && !item.failed) {
                ProgressBar bar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
                bar.setMax(100);
                bar.setProgress(item.getPercent());
                LinearLayout.LayoutParams barParams = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, dp(6));
                barParams.topMargin = dp(6);
                bar.setLayoutParams(barParams);
                row.addView(bar);
            }

            activityListContainer.addView(row);
        }
    }

    private void requestNeededPermissions() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                    != PackageManager.PERMISSION_GRANTED) {
                ActivityCompat.requestPermissions(this,
                        new String[]{Manifest.permission.POST_NOTIFICATIONS}, 101);
            }
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.WRITE_EXTERNAL_STORAGE)
                    != PackageManager.PERMISSION_GRANTED) {
                ActivityCompat.requestPermissions(this,
                        new String[]{Manifest.permission.WRITE_EXTERNAL_STORAGE}, 102);
            }
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == 101 && grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
            OperForegroundService.start(this);
        }
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
