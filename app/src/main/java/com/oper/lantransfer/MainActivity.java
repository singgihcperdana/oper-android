package com.oper.lantransfer;

import android.Manifest;
import android.app.DownloadManager;
import android.content.ActivityNotFoundException;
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
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * Main screen for Oper - Local File Sharing (Android Host).
 */
public final class MainActivity extends AppCompatActivity implements TransferState.Listener {

    private static final String CLIP_LABEL_URL = "Oper URL";
    private static final String CLIP_LABEL_NOTE = "Oper Quick Note";
    private static final String MIME_ALL = "*/*";
    private static final String DEFAULT_FILE_NAME = "file";
    private static final String UNKNOWN_SIZE = "Unknown size";
    private static final String TOAST_SAVED_DIR = "Files saved in Download/Oper";

    private static final String SUBTITLE_SCAN_QR = "Scan the QR code to join";
    private static final String SUBTITLE_PAUSED = "Sharing paused. Resume or reopen app to share";
    private static final String PIN_PREFIX = "PIN: ";
    private static final String PIN_OFF = "PIN: Off";
    private static final String QR_HELPER_PIN = "Scan QR to join, or enter the PIN when opening URL manually.";
    private static final String QR_HELPER_DEFAULT = "Join the same Wi-Fi or Hotspot, then scan with any camera.";

    private static final String BTN_COPY_URL = "Copy URL";
    private static final String BTN_COPY = "Copy";
    private static final String BTN_COPIED = "Copied";
    private static final String SYMBOL_REMOVE = "✕";
    private static final String CHEVRON_UP = "▲";
    private static final String CHEVRON_DOWN = "▼";
    private static final String TAP_TO_COLLAPSE = "Tap to collapse";
    private static final String TAP_TO_MANAGE_FILES = "Tap to manage shared files";
    private static final String TAP_TO_SHARE_NOTE = "Tap to share a link or short text";
    private static final String TAP_TO_VIEW_ACTIVITY = "Tap to view transfer progress & history";

    private static final String BADGE_ACTIVE_PREFIX = "● ";
    private static final String BADGE_ACTIVE_SUFFIX = " active";
    private static final String BADGE_FAILED = "Failed";
    private static final String BADGE_OPEN = "Open";
    private static final String BADGE_DONE = "Done";
    private static final String DIR_RECEIVED = "Received";
    private static final String DIR_SENT = "Sent";
    private static final String PREFIX_DOWN = "↓ ";
    private static final String PREFIX_UP = "↑ ";
    private static final String PREFIX_FROM = "From ";
    private static final String PREFIX_TO = "To ";
    private static final String PREFIX_SAVED_TO = "Saved to ";
    private static final String SPEED_FMT = " · %.2f MB/s";
    private static final String NO_IMAGE_CLIPBOARD = "No image found in clipboard.";
    private static final String MIME_IMAGE_PREFIX = "image/";
    private static final String VERSION_PREFIX = "Oper ";

    private TextView connectSubtitle;
    private TextView pinTogglePill;
    private TextView pinRefreshBtn;
    private Button resumeButton;
    private View qrSection;
    private ImageView qrImageView;
    private TextView qrHelperText;
    private TextView urlText;
    private Button copyUrlButton;

    private View sharedHeader;
    private TextView sharedCountBadge;
    private TextView sharedSubtitle;
    private TextView sharedChevron;
    private View sharedBody;
    private Button pickFilesButton;
    private Button pasteImageButton;
    private TextView shareNoticeText;
    private LinearLayout sharedListContainer;
    private TextView sharedEmptyText;
    private TextView versionFooterText;

    private View noteHeader;
    private TextView noteBadge;
    private TextView noteSubtitle;
    private TextView noteChevron;
    private View noteBody;
    private EditText noteInput;
    private TextView noteClearBtn;
    private Button noteSaveBtn;
    private LinearLayout noteListContainer;
    private TextView noteEmptyText;

    private View activityHeader;
    private TextView activityBadge;
    private TextView activitySubtitle;
    private TextView activityChevron;
    private View activityBody;
    private TextView openDownloadsButton;
    private TextView clearDoneButton;
    private LinearLayout activityListContainer;
    private TextView activityEmptyText;

    private boolean sharedOpen = false;
    private boolean noteOpen = false;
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
        connectSubtitle = findViewById(R.id.connectSubtitle);
        pinTogglePill = findViewById(R.id.pinTogglePill);
        pinRefreshBtn = findViewById(R.id.pinRefreshBtn);
        resumeButton = findViewById(R.id.resumeButton);
        qrSection = findViewById(R.id.qrSection);
        qrImageView = findViewById(R.id.qrImageView);
        qrHelperText = findViewById(R.id.qrHelperText);
        urlText = findViewById(R.id.urlText);
        copyUrlButton = findViewById(R.id.copyUrlButton);

        sharedHeader = findViewById(R.id.sharedHeader);
        sharedCountBadge = findViewById(R.id.sharedCountBadge);
        sharedSubtitle = findViewById(R.id.sharedSubtitle);
        sharedChevron = findViewById(R.id.sharedChevron);
        sharedBody = findViewById(R.id.sharedBody);
        pickFilesButton = findViewById(R.id.pickFilesButton);
        pasteImageButton = findViewById(R.id.pasteImageButton);
        shareNoticeText = findViewById(R.id.shareNoticeText);
        sharedListContainer = findViewById(R.id.sharedListContainer);
        sharedEmptyText = findViewById(R.id.sharedEmptyText);
        versionFooterText = findViewById(R.id.versionFooterText);
        populateVersionFooter();

        noteHeader = findViewById(R.id.noteHeader);
        noteBadge = findViewById(R.id.noteBadge);
        noteSubtitle = findViewById(R.id.noteSubtitle);
        noteChevron = findViewById(R.id.noteChevron);
        noteBody = findViewById(R.id.noteBody);
        noteInput = findViewById(R.id.noteInput);
        noteClearBtn = findViewById(R.id.noteClearBtn);
        noteSaveBtn = findViewById(R.id.noteSaveBtn);
        noteListContainer = findViewById(R.id.noteListContainer);
        noteEmptyText = findViewById(R.id.noteEmptyText);

        activityHeader = findViewById(R.id.activityHeader);
        activityBadge = findViewById(R.id.activityBadge);
        activitySubtitle = findViewById(R.id.activitySubtitle);
        activityChevron = findViewById(R.id.activityChevron);
        activityBody = findViewById(R.id.activityBody);
        openDownloadsButton = findViewById(R.id.openDownloadsButton);
        clearDoneButton = findViewById(R.id.clearDoneButton);
        activityListContainer = findViewById(R.id.activityListContainer);
        activityEmptyText = findViewById(R.id.activityEmptyText);
    }

    private void setupInteractions() {
        resumeButton.setOnClickListener(v -> OperForegroundService.start(this));

        pinTogglePill.setOnClickListener(v -> {
            TransferState state = TransferState.get();
            state.setPinEnabled(!state.isPinEnabled());
        });

        pinRefreshBtn.setOnClickListener(v -> TransferState.get().regeneratePin());

        copyUrlButton.setOnClickListener(v -> {
            String url = TransferState.get().getServerUrl();
            copyToClipboard(CLIP_LABEL_URL, url);
            copyUrlButton.setText(BTN_COPIED);
            copyUrlButton.postDelayed(() -> copyUrlButton.setText(BTN_COPY_URL), 2000);
        });

        sharedHeader.setOnClickListener(v -> {
            sharedOpen = !sharedOpen;
            renderState();
        });

        pickFilesButton.setOnClickListener(v -> openFilePicker());

        pasteImageButton.setOnClickListener(v -> pasteImageFromClipboard());

        noteHeader.setOnClickListener(v -> {
            noteOpen = !noteOpen;
            renderState();
        });

        noteClearBtn.setOnClickListener(v -> TransferState.get().clearNotes());

        noteSaveBtn.setOnClickListener(v -> {
            String text = noteInput.getText().toString().trim();
            if (!text.isEmpty()) {
                TransferState.get().addNote(text, OperConstants.SENDER_HOST);
                noteInput.setText("");
            }
        });

        activityHeader.setOnClickListener(v -> {
            activityOpen = !activityOpen;
            renderState();
        });

        openDownloadsButton.setOnClickListener(v -> openDownloadsFolder());

        clearDoneButton.setOnClickListener(v -> TransferState.get().clearCompletedActivities());
    }

    private void populateVersionFooter() {
        try {
            String versionName = getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
            if (versionName != null && !versionName.isEmpty()) {
                versionFooterText.setText(VERSION_PREFIX + versionName);
            }
        } catch (PackageManager.NameNotFoundException ignored) {
        }
    }

    private void pasteImageFromClipboard() {
        ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        if (cm == null || !cm.hasPrimaryClip() || cm.getPrimaryClip() == null) {
            showShareNotice(NO_IMAGE_CLIPBOARD);
            return;
        }
        ClipData clip = cm.getPrimaryClip();
        int addedCount = 0;
        for (int i = 0; i < clip.getItemCount(); i++) {
            Uri uri = clip.getItemAt(i).getUri();
            if (uri != null) {
                String mime = getContentResolver().getType(uri);
                if (mime == null || mime.startsWith(MIME_IMAGE_PREFIX)) {
                    addSharedUri(uri);
                    addedCount++;
                }
            }
        }
        if (addedCount > 0) {
            shareNoticeText.setVisibility(View.GONE);
        } else {
            showShareNotice(NO_IMAGE_CLIPBOARD);
        }
    }

    private void showShareNotice(String message) {
        shareNoticeText.setText(message);
        shareNoticeText.setVisibility(View.VISIBLE);
        shareNoticeText.removeCallbacks(hideShareNoticeRunnable);
        shareNoticeText.postDelayed(hideShareNoticeRunnable, 3000L);
    }

    private final Runnable hideShareNoticeRunnable = () -> {
        if (shareNoticeText != null) {
            shareNoticeText.setVisibility(View.GONE);
        }
    };

    private void copyToClipboard(String label, String text) {
        ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        if (cm != null && text != null && !text.isEmpty()) {
            cm.setPrimaryClip(ClipData.newPlainText(label, text));
        }
    }

    private void openDownloadsFolder() {
        try {
            startActivity(new Intent(DownloadManager.ACTION_VIEW_DOWNLOADS));
        } catch (ActivityNotFoundException e) {
            Toast.makeText(this, TOAST_SAVED_DIR, Toast.LENGTH_SHORT).show();
        }
    }

    private void openReceivedFile(TransferState.ActivityItem item) {
        if (item.savedUri != null) {
            Intent viewIntent = new Intent(Intent.ACTION_VIEW);
            viewIntent.setData(item.savedUri);
            viewIntent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            try {
                startActivity(Intent.createChooser(viewIntent, item.name));
                return;
            } catch (ActivityNotFoundException ignored) {
            }
        }
        openDownloadsFolder();
    }

    private void openFilePicker() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType(MIME_ALL);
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
        String name = DEFAULT_FILE_NAME;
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
        boolean pinEnabled = state.isPinEnabled();

        if (running) {
            connectSubtitle.setText(SUBTITLE_SCAN_QR);
            resumeButton.setVisibility(View.GONE);
            qrSection.setVisibility(View.VISIBLE);

            pinTogglePill.setVisibility(View.VISIBLE);
            if (pinEnabled) {
                pinTogglePill.setText(PIN_PREFIX + state.getPinCode());
                pinTogglePill.setBackgroundResource(R.drawable.bg_pill_active);
                pinTogglePill.setTextColor(ContextCompat.getColor(this, R.color.forest));
                pinRefreshBtn.setVisibility(View.VISIBLE);
                qrHelperText.setText(QR_HELPER_PIN);
            } else {
                pinTogglePill.setText(PIN_OFF);
                pinTogglePill.setBackgroundResource(R.drawable.bg_pill_stopped);
                pinTogglePill.setTextColor(ContextCompat.getColor(this, R.color.muted));
                pinRefreshBtn.setVisibility(View.GONE);
                qrHelperText.setText(QR_HELPER_DEFAULT);
            }

            urlText.setText(state.getServerUrl());
            String qrUrl = state.getQrUrl();
            if (!qrUrl.isEmpty() && !qrUrl.equals(lastQrUrl)) {
                lastQrUrl = qrUrl;
                Bitmap qrBmp = QrCodeGenerator.toBitmap(qrUrl, 480);
                qrImageView.setImageBitmap(qrBmp);
            }
        } else {
            connectSubtitle.setText(SUBTITLE_PAUSED);
            pinTogglePill.setVisibility(View.GONE);
            pinRefreshBtn.setVisibility(View.GONE);
            resumeButton.setVisibility(View.VISIBLE);
            qrSection.setVisibility(View.GONE);
        }

        renderSharedPanel(state);
        renderNotePanel(state);
        renderActivityPanel(state);
    }

    private void renderSharedPanel(TransferState state) {
        List<TransferState.SharedItem> items = state.getSharedItems();
        sharedCountBadge.setText(String.valueOf(items.size()));
        sharedSubtitle.setText(sharedOpen ? TAP_TO_COLLAPSE : TAP_TO_MANAGE_FILES);
        sharedChevron.setText(sharedOpen ? CHEVRON_UP : CHEVRON_DOWN);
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
            sizeView.setText(item.sizeBytes >= 0 ? TransferState.formatSize(item.sizeBytes) : UNKNOWN_SIZE);
            sizeView.setTextColor(ContextCompat.getColor(this, R.color.muted));
            sizeView.setTextSize(12f);

            info.addView(nameView);
            info.addView(sizeView);

            TextView removeBtn = new TextView(this);
            removeBtn.setText(SYMBOL_REMOVE);
            removeBtn.setTextColor(ContextCompat.getColor(this, R.color.muted));
            removeBtn.setTextSize(16f);
            removeBtn.setPadding(dp(12), dp(6), dp(6), dp(6));
            removeBtn.setOnClickListener(v -> state.removeSharedItem(item.id));

            row.addView(info);
            row.addView(removeBtn);
            sharedListContainer.addView(row);
        }
    }

    private void renderNotePanel(TransferState state) {
        List<TransferState.NoteItem> notes = state.getNotes();
        if (notes.isEmpty()) {
            noteBadge.setVisibility(View.GONE);
            noteSubtitle.setText(noteOpen ? TAP_TO_COLLAPSE : TAP_TO_SHARE_NOTE);
        } else {
            noteBadge.setVisibility(View.VISIBLE);
            noteBadge.setText(String.valueOf(notes.size()));
            noteSubtitle.setText(noteOpen ? TAP_TO_COLLAPSE : notes.get(0).text);
        }
        noteChevron.setText(noteOpen ? CHEVRON_UP : CHEVRON_DOWN);
        noteBody.setVisibility(noteOpen ? View.VISIBLE : View.GONE);

        if (!noteOpen) {
            return;
        }

        noteClearBtn.setVisibility(notes.isEmpty() ? View.GONE : View.VISIBLE);
        noteEmptyText.setVisibility(notes.isEmpty() ? View.VISIBLE : View.GONE);
        noteListContainer.removeAllViews();

        SimpleDateFormat sdf = new SimpleDateFormat(OperConstants.TIME_FORMAT_HM, Locale.getDefault());
        for (TransferState.NoteItem item : notes) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(0, dp(8), 0, dp(8));

            LinearLayout info = new LinearLayout(this);
            info.setOrientation(LinearLayout.VERTICAL);
            info.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

            TextView metaView = new TextView(this);
            metaView.setText(item.sender + OperConstants.CLIENT_SEPARATOR + sdf.format(new Date(item.createdAtMillis)));
            metaView.setTextColor(ContextCompat.getColor(this, R.color.forest));
            metaView.setTextSize(11f);
            metaView.setTypeface(null, android.graphics.Typeface.BOLD);

            TextView textView = new TextView(this);
            textView.setText(item.text);
            textView.setTextColor(ContextCompat.getColor(this, R.color.ink));
            textView.setTextSize(14f);

            info.addView(metaView);
            info.addView(textView);

            TextView copyBtn = new TextView(this);
            copyBtn.setText(BTN_COPY);
            copyBtn.setBackgroundResource(R.drawable.bg_btn_secondary);
            copyBtn.setTextColor(ContextCompat.getColor(this, R.color.forest));
            copyBtn.setTextSize(12f);
            copyBtn.setTypeface(null, android.graphics.Typeface.BOLD);
            copyBtn.setPadding(dp(10), dp(6), dp(10), dp(6));
            copyBtn.setOnClickListener(v -> {
                copyToClipboard(CLIP_LABEL_NOTE, item.text);
                copyBtn.setText(BTN_COPIED);
                copyBtn.postDelayed(() -> copyBtn.setText(BTN_COPY), 1500);
            });

            row.addView(info);
            row.addView(copyBtn);
            noteListContainer.addView(row);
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
                activityBadge.setText(BADGE_ACTIVE_PREFIX + activeCount + BADGE_ACTIVE_SUFFIX);
                activityBadge.setBackgroundResource(R.drawable.bg_pill_active);
                activityBadge.setTextColor(ContextCompat.getColor(this, R.color.forest));
            } else {
                activityBadge.setText(String.valueOf(items.size()));
                activityBadge.setBackgroundResource(R.drawable.bg_soft_tile);
                activityBadge.setTextColor(ContextCompat.getColor(this, R.color.forest));
            }
        }

        activitySubtitle.setText(activityOpen ? TAP_TO_COLLAPSE : TAP_TO_VIEW_ACTIVITY);
        activityChevron.setText(activityOpen ? CHEVRON_UP : CHEVRON_DOWN);
        activityBody.setVisibility(activityOpen ? View.VISIBLE : View.GONE);

        if (!activityOpen) {
            return;
        }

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
            nameView.setText((item.isUpload ? PREFIX_DOWN : PREFIX_UP) + item.name);
            nameView.setTextColor(ContextCompat.getColor(this, R.color.ink));
            nameView.setTextSize(14f);
            nameView.setTypeface(null, android.graphics.Typeface.BOLD);

            TextView statusBadge = new TextView(this);
            statusBadge.setPadding(dp(8), dp(2), dp(8), dp(2));
            statusBadge.setTextSize(12f);
            statusBadge.setTypeface(null, android.graphics.Typeface.BOLD);
            if (item.failed) {
                statusBadge.setText(BADGE_FAILED);
                statusBadge.setBackgroundResource(R.drawable.bg_pill_stopped);
                statusBadge.setTextColor(ContextCompat.getColor(this, R.color.muted));
            } else if (item.done) {
                statusBadge.setText(item.isUpload ? BADGE_OPEN : BADGE_DONE);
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

            String dirLabel = item.isUpload ? DIR_RECEIVED : DIR_SENT;
            String sizeLabel = TransferState.formatSize(item.totalBytes > 0 ? item.totalBytes : item.transferredBytes);
            String speedLabel = (!item.done && !item.failed && item.speedBytesPerSec > 0)
                    ? String.format(Locale.US, SPEED_FMT, item.speedBytesPerSec / (1024.0 * 1024.0))
                    : "";

            TextView metaView = new TextView(this);
            metaView.setText(dirLabel + OperConstants.CLIENT_SEPARATOR + sizeLabel + speedLabel);
            metaView.setTextColor(ContextCompat.getColor(this, R.color.muted));
            metaView.setTextSize(12f);
            row.addView(metaView);

            if (item.clientLabel != null && !item.clientLabel.isEmpty()) {
                TextView clientView = new TextView(this);
                clientView.setText((item.isUpload ? PREFIX_FROM : PREFIX_TO) + item.clientLabel);
                clientView.setTextColor(ContextCompat.getColor(this, R.color.muted));
                clientView.setTextSize(11f);
                row.addView(clientView);
            }

            if (item.done && item.isUpload && item.savedPath != null) {
                TextView pathView = new TextView(this);
                pathView.setText(PREFIX_SAVED_TO + item.savedPath);
                pathView.setTextColor(ContextCompat.getColor(this, R.color.forest));
                pathView.setTextSize(11f);
                row.addView(pathView);

                row.setClickable(true);
                row.setFocusable(true);
                row.setOnClickListener(v -> openReceivedFile(item));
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
