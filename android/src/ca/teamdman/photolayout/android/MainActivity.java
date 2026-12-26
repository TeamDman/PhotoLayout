package ca.teamdman.photolayout.android;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.DocumentsContract;
import android.provider.MediaStore;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.WindowInsets;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import ca.teamdman.photolayout.R;
import ca.teamdman.photolayout.core.BatchExecutor;
import ca.teamdman.photolayout.core.BatchProgress;
import ca.teamdman.photolayout.core.FilenameSeparator;
import ca.teamdman.photolayout.core.PhotoInput;
import ca.teamdman.photolayout.core.PhotoListState;
import ca.teamdman.photolayout.core.StitchPlan;
import ca.teamdman.photolayout.core.StitchReport;
import ca.teamdman.photolayout.core.WrittenOutput;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Main phone screen for PhotoLayout: pick JPEG/PNG files in pairing order,
 * preview individual photos or stitched pairs, choose output folder, and
 * write 1200x1800 JPEGs into numbered run directories.
 */
public final class MainActivity extends Activity {
    private static final int REQUEST_PICK_FILES = 1001;
    private static final int REQUEST_PICK_OUTPUT_FOLDER = 1002;

    private static final int COLOR_CANVAS = Color.rgb(245, 247, 249);
    private static final int COLOR_SURFACE = Color.WHITE;
    private static final int COLOR_BORDER = Color.rgb(221, 227, 234);
    private static final int COLOR_DIVIDER = Color.rgb(235, 239, 244);
    private static final int COLOR_NAVY = Color.rgb(15, 34, 58);
    private static final int COLOR_SLATE = Color.rgb(76, 91, 107);
    private static final int COLOR_TEAL = Color.rgb(14, 116, 120);
    private static final int COLOR_RIPPLE_DARK = Color.argb(38, 15, 34, 58);
    private static final int COLOR_RIPPLE_LIGHT = Color.argb(64, 255, 255, 255);
    private static final int COLOR_SUBTLE_BG = Color.rgb(239, 243, 247);
    private static final int COLOR_ERROR = Color.rgb(184, 59, 40);

    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final ExecutorService metadataExecutor = Executors.newSingleThreadExecutor();
    private final ExecutorService batchCoordinator = Executors.newSingleThreadExecutor();
    private final PhotoListState photoList = new PhotoListState();

    private PickerPreferences preferences;
    private PreviewLoader previewLoader;
    private OutputDestination outputDestination;
    private String separatorText = "+";
    private boolean runningBatch;
    private boolean resolvingInputs;

    private BatchProgress.Snapshot currentProgress;
    private StitchReport lastReport;
    private final List<String> messages = new ArrayList<>();

    // UI references
    private TextView outputPathView;
    private Button chooseFolderBtn;
    private Button openFolderBtn;
    private Button resetFolderBtn;

    private TextView photoCountView;
    private Button addFilesBtn;
    private Button clearFilesBtn;
    private EditText separatorInput;
    private TextView separatorErrorView;
    private TextView emptyListHintView;
    private LinearLayout photoRowsContainer;

    private Button beginBtn;
    private LinearLayout progressContainer;
    private ProgressBar progressBar;
    private TextView progressPrimaryView;
    private TextView progressDetailView;

    private LinearLayout resultsCard;
    private LinearLayout resultsMessagesContainer;
    private LinearLayout resultsActionsRow;
    private Button openResultsBtn;
    private Button shareResultsBtn;
    private LinearLayout writtenFilesContainer;

    private float density;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        density = getResources().getDisplayMetrics().density;
        preferences = new PickerPreferences(this);
        previewLoader = new PreviewLoader(getContentResolver());
        outputDestination = preferences.loadOutputDestination(this);
        separatorText = preferences.loadSeparator();

        buildUi();
        refreshAll();
        handleIncomingShareIntent(getIntent());
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleIncomingShareIntent(intent);
    }

    @Override
    protected void onDestroy() {
        previewLoader.shutdown();
        metadataExecutor.shutdownNow();
        batchCoordinator.shutdownNow();
        super.onDestroy();
    }

    private void buildUi() {
        LinearLayout rootContainer = new LinearLayout(this);
        rootContainer.setOrientation(LinearLayout.VERTICAL);
        rootContainer.setBackgroundColor(COLOR_CANVAS);

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setBackgroundColor(COLOR_CANVAS);
        rootContainer.addView(scroll, new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.MATCH_PARENT
        ));

        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        int baseH = dp(16);
        int baseV = dp(14);
        content.setPadding(baseH, baseV, baseH, baseV);
        scroll.addView(content, new ScrollView.LayoutParams(
            ScrollView.LayoutParams.MATCH_PARENT,
            ScrollView.LayoutParams.WRAP_CONTENT
        ));

        // Keep system bars, display cutout, and IME outside the scroll viewport so
        // scrolled content never slides behind the status bar or navigation bar.
        rootContainer.setOnApplyWindowInsetsListener((view, insets) -> {
            android.graphics.Insets sys = insets.getInsets(
                WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout() | WindowInsets.Type.ime()
            );
            view.setPadding(sys.left, sys.top, sys.right, sys.bottom);
            return insets;
        });

        // Header
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams headerParams = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        );
        headerParams.bottomMargin = dp(14);
        content.addView(header, headerParams);

        ImageView iconView = new ImageView(this);
        iconView.setImageResource(R.mipmap.ic_launcher);
        iconView.setContentDescription("PhotoLayout icon");
        LinearLayout.LayoutParams iconParams = new LinearLayout.LayoutParams(dp(40), dp(40));
        iconParams.rightMargin = dp(12);
        header.addView(iconView, iconParams);

        LinearLayout titleCol = new LinearLayout(this);
        titleCol.setOrientation(LinearLayout.VERTICAL);
        header.addView(titleCol, new LinearLayout.LayoutParams(
            0,
            LinearLayout.LayoutParams.WRAP_CONTENT,
            1f
        ));

        TextView appTitle = new TextView(this);
        appTitle.setText("PhotoLayout");
        appTitle.setTextSize(22);
        appTitle.setTypeface(null, Typeface.BOLD);
        appTitle.setTextColor(COLOR_NAVY);
        titleCol.addView(appTitle);

        TextView appSubtitle = new TextView(this);
        appSubtitle.setText("Pairs JPEG and PNG photos into 1200 × 1800 printable JPEGs.");
        appSubtitle.setTextSize(13);
        appSubtitle.setTextColor(COLOR_SLATE);
        titleCol.addView(appSubtitle);

        // Section 1: Output folder
        LinearLayout outputSection = makeSection(content);
        TextView outputHeading = makeSectionLabel("Output folder");
        outputSection.addView(outputHeading);

        outputPathView = new TextView(this);
        outputPathView.setTextSize(15);
        outputPathView.setTypeface(null, Typeface.BOLD);
        outputPathView.setTextColor(COLOR_NAVY);
        outputPathView.setPadding(0, dp(4), 0, dp(10));
        outputSection.addView(outputPathView);

        LinearLayout folderBtnRow = new LinearLayout(this);
        folderBtnRow.setOrientation(LinearLayout.HORIZONTAL);
        outputSection.addView(folderBtnRow, new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ));

        chooseFolderBtn = makeSecondaryButton("Choose folder");
        chooseFolderBtn.setOnClickListener(v -> launchOutputFolderPicker());
        LinearLayout.LayoutParams chooseParams = new LinearLayout.LayoutParams(0, dp(44), 1f);
        chooseParams.rightMargin = dp(8);
        folderBtnRow.addView(chooseFolderBtn, chooseParams);

        openFolderBtn = makeSecondaryButton("Open folder");
        openFolderBtn.setOnClickListener(v -> openOutputFolder());
        LinearLayout.LayoutParams openParams = new LinearLayout.LayoutParams(0, dp(44), 1f);
        folderBtnRow.addView(openFolderBtn, openParams);

        resetFolderBtn = new Button(this);
        resetFolderBtn.setText("Use default (Pictures/PhotoLayout)");
        resetFolderBtn.setAllCaps(false);
        resetFolderBtn.setTextSize(13);
        resetFolderBtn.setTextColor(COLOR_TEAL);
        resetFolderBtn.setBackgroundColor(Color.TRANSPARENT);
        resetFolderBtn.setStateListAnimator(null);
        resetFolderBtn.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        resetFolderBtn.setPadding(0, dp(8), 0, 0);
        resetFolderBtn.setMinHeight(dp(36));
        resetFolderBtn.setOnClickListener(v -> {
            preferences.clearCustomOutputFolder();
            outputDestination = new MediaStoreDestination();
            refreshOutputSection();
        });
        outputSection.addView(resetFolderBtn);

        // Section 2: Photos & separator
        LinearLayout photosSection = makeSection(content);

        LinearLayout photosHeader = new LinearLayout(this);
        photosHeader.setOrientation(LinearLayout.HORIZONTAL);
        photosHeader.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams phParams = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        );
        phParams.bottomMargin = dp(10);
        photosSection.addView(photosHeader, phParams);

        TextView photosLabel = makeSectionLabel("Photos");
        photosHeader.addView(photosLabel, new LinearLayout.LayoutParams(
            0,
            LinearLayout.LayoutParams.WRAP_CONTENT,
            1f
        ));

        photoCountView = new TextView(this);
        photoCountView.setTextSize(13);
        photoCountView.setFontFeatureSettings("tnum");
        photoCountView.setTextColor(COLOR_SLATE);
        photosHeader.addView(photoCountView);

        LinearLayout photoActionRow = new LinearLayout(this);
        photoActionRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams parParams = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        );
        parParams.bottomMargin = dp(12);
        photosSection.addView(photoActionRow, parParams);

        addFilesBtn = makePrimaryButton("Add files");
        addFilesBtn.setOnClickListener(v -> launchPhotoPicker());
        LinearLayout.LayoutParams addParams = new LinearLayout.LayoutParams(0, dp(46), 1.4f);
        addParams.rightMargin = dp(8);
        photoActionRow.addView(addFilesBtn, addParams);

        clearFilesBtn = makeSecondaryButton("Clear");
        clearFilesBtn.setOnClickListener(v -> {
            photoList.clear();
            refreshPhotoList();
            refreshControls();
        });
        LinearLayout.LayoutParams clearParams = new LinearLayout.LayoutParams(0, dp(46), 1f);
        photoActionRow.addView(clearFilesBtn, clearParams);

        // Filename separator row
        LinearLayout sepRow = new LinearLayout(this);
        sepRow.setOrientation(LinearLayout.HORIZONTAL);
        sepRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams sepRowParams = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        );
        sepRowParams.bottomMargin = dp(4);
        photosSection.addView(sepRow, sepRowParams);

        TextView sepLabel = new TextView(this);
        sepLabel.setText("Filename separator");
        sepLabel.setTextSize(14);
        sepLabel.setTextColor(COLOR_NAVY);
        sepRow.addView(sepLabel, new LinearLayout.LayoutParams(
            0,
            LinearLayout.LayoutParams.WRAP_CONTENT,
            1f
        ));

        separatorInput = new EditText(this);
        separatorInput.setText(separatorText);
        separatorInput.setSingleLine(true);
        separatorInput.setTextSize(15);
        separatorInput.setTextColor(COLOR_NAVY);
        separatorInput.setGravity(Gravity.CENTER);
        separatorInput.setPadding(dp(12), dp(8), dp(12), dp(8));
        GradientDrawable editBg = new GradientDrawable();
        editBg.setColor(COLOR_SUBTLE_BG);
        editBg.setCornerRadius(dp(8));
        editBg.setStroke(dp(1), COLOR_BORDER);
        separatorInput.setBackground(editBg);
        separatorInput.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                separatorText = s.toString();
                preferences.saveSeparator(separatorText);
                validateSeparatorInline();
            }
        });
        sepRow.addView(separatorInput, new LinearLayout.LayoutParams(dp(96), dp(40)));

        separatorErrorView = new TextView(this);
        separatorErrorView.setTextSize(12);
        separatorErrorView.setTextColor(COLOR_ERROR);
        separatorErrorView.setPadding(0, dp(2), 0, dp(8));
        separatorErrorView.setVisibility(View.GONE);
        photosSection.addView(separatorErrorView);

        View divider = makeDivider();
        LinearLayout.LayoutParams divParams = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            dp(1)
        );
        divParams.topMargin = dp(8);
        divParams.bottomMargin = dp(8);
        photosSection.addView(divider, divParams);

        emptyListHintView = new TextView(this);
        emptyListHintView.setText(
            "Add JPEG or PNG files in pairing order, or share photos from Gallery to PhotoLayout. Tap any photo to preview it."
        );
        emptyListHintView.setTextSize(14);
        emptyListHintView.setTextColor(COLOR_SLATE);
        emptyListHintView.setPadding(0, dp(8), 0, dp(8));
        photosSection.addView(emptyListHintView);

        photoRowsContainer = new LinearLayout(this);
        photoRowsContainer.setOrientation(LinearLayout.VERTICAL);
        photosSection.addView(photoRowsContainer, new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ));

        // Section 3: Begin + Progress
        beginBtn = makePrimaryButton("Begin");
        beginBtn.setTextSize(16);
        beginBtn.setOnClickListener(v -> onBeginClicked());
        LinearLayout.LayoutParams beginParams = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            dp(52)
        );
        beginParams.bottomMargin = dp(12);
        content.addView(beginBtn, beginParams);

        progressContainer = makeSection(content);
        progressContainer.setVisibility(View.GONE);

        progressBar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progressBar.setMax(1000);
        progressBar.setProgressTintList(ColorStateList.valueOf(COLOR_TEAL));
        LinearLayout.LayoutParams pbParams = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            dp(8)
        );
        pbParams.bottomMargin = dp(8);
        progressContainer.addView(progressBar, pbParams);

        progressPrimaryView = new TextView(this);
        progressPrimaryView.setTextSize(14);
        progressPrimaryView.setTypeface(null, Typeface.BOLD);
        progressPrimaryView.setTextColor(COLOR_NAVY);
        progressPrimaryView.setFontFeatureSettings("tnum");
        progressContainer.addView(progressPrimaryView);

        progressDetailView = new TextView(this);
        progressDetailView.setTextSize(13);
        progressDetailView.setTextColor(COLOR_SLATE);
        progressDetailView.setFontFeatureSettings("tnum");
        progressDetailView.setPadding(0, dp(2), 0, 0);
        progressContainer.addView(progressDetailView);

        // Section 4: Results
        resultsCard = makeSection(content);
        resultsCard.setVisibility(View.GONE);

        TextView resultsLabel = makeSectionLabel("Results");
        LinearLayout.LayoutParams rlParams = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        );
        rlParams.bottomMargin = dp(6);
        resultsCard.addView(resultsLabel, rlParams);

        resultsMessagesContainer = new LinearLayout(this);
        resultsMessagesContainer.setOrientation(LinearLayout.VERTICAL);
        resultsCard.addView(resultsMessagesContainer, new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ));

        resultsActionsRow = new LinearLayout(this);
        resultsActionsRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams raParams = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        );
        raParams.topMargin = dp(10);
        raParams.bottomMargin = dp(6);
        resultsCard.addView(resultsActionsRow, raParams);

        openResultsBtn = makeSecondaryButton("Open results");
        openResultsBtn.setOnClickListener(v -> openResults());
        LinearLayout.LayoutParams orParams = new LinearLayout.LayoutParams(0, dp(44), 1f);
        orParams.rightMargin = dp(8);
        resultsActionsRow.addView(openResultsBtn, orParams);

        shareResultsBtn = makePrimaryButton("Share JPEGs");
        shareResultsBtn.setOnClickListener(v -> shareResults());
        LinearLayout.LayoutParams srParams = new LinearLayout.LayoutParams(0, dp(44), 1f);
        resultsActionsRow.addView(shareResultsBtn, srParams);

        writtenFilesContainer = new LinearLayout(this);
        writtenFilesContainer.setOrientation(LinearLayout.VERTICAL);
        resultsCard.addView(writtenFilesContainer, new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ));

        setContentView(rootContainer);
    }

    private void launchPhotoPicker() {
        if (runningBatch) {
            return;
        }
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("image/*");
        intent.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"image/jpeg", "image/png"});
        intent.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
        intent.addFlags(
            Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION
        );
        Uri lastInput = preferences.loadLastInputUri();
        if (lastInput != null) {
            intent.putExtra(DocumentsContract.EXTRA_INITIAL_URI, lastInput);
        }
        try {
            startActivityForResult(intent, REQUEST_PICK_FILES);
        } catch (ActivityNotFoundException error) {
            Toast.makeText(this, "No file picker is available on this device.", Toast.LENGTH_LONG)
                .show();
        }
    }

    private void launchOutputFolderPicker() {
        if (runningBatch) {
            return;
        }
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
        intent.addFlags(
            Intent.FLAG_GRANT_READ_URI_PERMISSION
                | Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION
        );
        Uri currentFolder = outputDestination.folderUriOrNull();
        if (currentFolder != null) {
            intent.putExtra(DocumentsContract.EXTRA_INITIAL_URI, currentFolder);
        }
        try {
            startActivityForResult(intent, REQUEST_PICK_OUTPUT_FOLDER);
        } catch (ActivityNotFoundException error) {
            Toast.makeText(this, "No folder picker is available on this device.", Toast.LENGTH_LONG)
                .show();
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (resultCode != RESULT_OK || data == null) {
            return;
        }
        if (requestCode == REQUEST_PICK_OUTPUT_FOLDER) {
            Uri treeUri = data.getData();
            if (treeUri != null) {
                int flags = data.getFlags()
                    & (Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
                if (flags == 0) {
                    flags = Intent.FLAG_GRANT_READ_URI_PERMISSION
                        | Intent.FLAG_GRANT_WRITE_URI_PERMISSION;
                }
                try {
                    getContentResolver().takePersistableUriPermission(treeUri, flags);
                } catch (SecurityException ignored) {
                }
                String label = SafTreeDestination.formatTreeLabel(treeUri);
                preferences.saveCustomOutputFolder(treeUri, label);
                outputDestination = new SafTreeDestination(treeUri, label);
                refreshOutputSection();
            }
        } else if (requestCode == REQUEST_PICK_FILES) {
            List<Uri> picked = extractUrisFromIntent(data);
            if (!picked.isEmpty()) {
                preferences.saveLastInputUri(picked.get(picked.size() - 1));
                for (Uri uri : picked) {
                    try {
                        getContentResolver().takePersistableUriPermission(
                            uri,
                            Intent.FLAG_GRANT_READ_URI_PERMISSION
                        );
                    } catch (SecurityException ignored) {
                    }
                }
                addIncomingUrisAsync(picked);
            }
        }
    }

    private void handleIncomingShareIntent(Intent intent) {
        if (intent == null) {
            return;
        }
        String action = intent.getAction();
        List<Uri> shared = new ArrayList<>();
        if (Intent.ACTION_SEND.equals(action)) {
            Uri uri = getParcelableUri(intent, Intent.EXTRA_STREAM);
            if (uri != null) {
                shared.add(uri);
            }
        } else if (Intent.ACTION_SEND_MULTIPLE.equals(action)) {
            ArrayList<Uri> list = getParcelableUriList(intent, Intent.EXTRA_STREAM);
            if (list != null) {
                shared.addAll(list);
            }
        }
        if (shared.isEmpty()) {
            return;
        }
        if (runningBatch) {
            Toast.makeText(
                this,
                "Wait for the current batch to finish before adding shared photos.",
                Toast.LENGTH_LONG
            ).show();
            return;
        }
        addIncomingUrisAsync(shared);
    }

    private void addIncomingUrisAsync(List<Uri> uris) {
        resolvingInputs = true;
        refreshControls();
        metadataExecutor.execute(() -> {
            List<PhotoInput> resolved = new ArrayList<>(uris.size());
            for (Uri uri : uris) {
                resolved.add(PhotoMetadataResolver.resolve(getContentResolver(), uri));
            }
            mainHandler.post(() -> {
                resolvingInputs = false;
                PhotoListState.AddResult result = photoList.addAll(resolved);
                refreshPhotoList();
                refreshControls();
                if (result.skippedDuplicates > 0) {
                    showDuplicatesSkippedDialog(result.skippedDuplicates);
                }
            });
        });
    }

    private void onBeginClicked() {
        if (runningBatch || resolvingInputs || photoList.isEmpty()) {
            return;
        }
        FilenameSeparator separator;
        try {
            separator = FilenameSeparator.parse(separatorText);
        } catch (IllegalArgumentException invalid) {
            messages.clear();
            messages.add(invalid.getMessage());
            lastReport = null;
            refreshResultsSection();
            return;
        }

        if (photoList.isOddCount()) {
            showUnevenPhotosDialog(photoList.size());
            return;
        }

        StitchPlan plan;
        try {
            plan = StitchPlan.create(photoList.items(), separator);
        } catch (IllegalArgumentException invalid) {
            messages.clear();
            messages.add(invalid.getMessage());
            lastReport = null;
            refreshResultsSection();
            return;
        }

        runningBatch = true;
        currentProgress = null;
        lastReport = null;
        messages.clear();
        refreshAll();

        final OutputDestination destination = outputDestination;
        final int totalPairs = plan.jobs().size();
        final int parallelism = Math.min(Math.max(2, Runtime.getRuntime().availableProcessors() / 2), 4);

        batchCoordinator.execute(() -> {
            try {
                OutputDestination.RunSession session = destination.createRunSession(this);
                AndroidBitmapStitcher stitcher = new AndroidBitmapStitcher(
                    getContentResolver(),
                    session
                );
                StitchReport report = BatchExecutor.execute(
                    plan,
                    session.runFolderLabel(),
                    session.runFolderHandle(),
                    stitcher,
                    parallelism,
                    snapshot -> mainHandler.post(() -> {
                        currentProgress = snapshot;
                        refreshProgressSection();
                    })
                );
                mainHandler.post(() -> {
                    runningBatch = false;
                    currentProgress = null;
                    lastReport = report;
                    messages.clear();
                    messages.add(
                        "Wrote " + report.written().size() + " of " + totalPairs + " JPEGs."
                    );
                    messages.add(report.summary());
                    messages.add("Output folder: " + report.outputFolderLabel());
                    messages.addAll(report.failures());
                    refreshAll();
                });
            } catch (IOException | RuntimeException error) {
                String detail = error.getMessage() != null
                    ? error.getMessage()
                    : error.getClass().getSimpleName();
                mainHandler.post(() -> {
                    runningBatch = false;
                    currentProgress = null;
                    lastReport = null;
                    messages.clear();
                    messages.add(detail);
                    refreshAll();
                });
            }
        });
    }

    private void showUnevenPhotosDialog(int count) {
        new AlertDialog.Builder(this)
            .setTitle("Uneven number of photos")
            .setMessage(
                "You selected " + count
                    + " photos. Add or remove one photo so every photo has a partner. No JPEGs were written."
            )
            .setPositiveButton("OK", null)
            .show();
    }

    private void showDuplicatesSkippedDialog(int count) {
        String message = count == 1
            ? "Skipped 1 file that was already in the list."
            : "Skipped " + count + " files that were already in the list.";
        new AlertDialog.Builder(this)
            .setTitle("Duplicates skipped")
            .setMessage(message)
            .setPositiveButton("OK", null)
            .show();
    }

    private void openOutputFolder() {
        Uri folderUri = outputDestination.folderUriOrNull();
        if (folderUri != null) {
            tryOpenDirectoryUri(folderUri, outputDestination.displayLabel());
            return;
        }
        if (lastReport != null && !lastReport.written().isEmpty()) {
            openSingleImageUri(Uri.parse(lastReport.written().get(0).handle()));
            return;
        }
        Intent gallery = new Intent(Intent.ACTION_VIEW);
        gallery.setDataAndType(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, "image/*");
        try {
            startActivity(gallery);
        } catch (ActivityNotFoundException error) {
            Toast.makeText(
                this,
                "Saved JPEGs appear in Pictures/PhotoLayout in your Photos or Files app.",
                Toast.LENGTH_LONG
            ).show();
        }
    }

    private void openResults() {
        if (lastReport == null) {
            return;
        }
        if (lastReport.outputFolderHandle() != null) {
            Uri runDirUri = Uri.parse(lastReport.outputFolderHandle());
            if (tryOpenDirectoryUriQuiet(runDirUri)) {
                return;
            }
        }
        if (!lastReport.written().isEmpty()) {
            openSingleImageUri(Uri.parse(lastReport.written().get(0).handle()));
        }
    }

    private void shareResults() {
        if (lastReport == null || lastReport.written().isEmpty()) {
            return;
        }
        List<WrittenOutput> written = lastReport.written();
        ArrayList<Uri> uris = new ArrayList<>(written.size());
        ClipData clipData = null;
        for (WrittenOutput item : written) {
            Uri uri = Uri.parse(item.handle());
            uris.add(uri);
            if (clipData == null) {
                clipData = ClipData.newRawUri(item.filename(), uri);
            } else {
                clipData.addItem(new ClipData.Item(uri));
            }
        }
        Intent share;
        if (uris.size() == 1) {
            share = new Intent(Intent.ACTION_SEND);
            share.putExtra(Intent.EXTRA_STREAM, uris.get(0));
        } else {
            share = new Intent(Intent.ACTION_SEND_MULTIPLE);
            share.putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris);
        }
        share.setType("image/jpeg");
        share.setClipData(clipData);
        share.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try {
            startActivity(Intent.createChooser(share, "Share stitched JPEGs"));
        } catch (ActivityNotFoundException error) {
            Toast.makeText(this, "No app available to share JPEGs.", Toast.LENGTH_SHORT).show();
        }
    }

    private void openSingleImageUri(Uri uri) {
        Intent view = new Intent(Intent.ACTION_VIEW);
        view.setDataAndType(uri, "image/jpeg");
        view.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try {
            startActivity(view);
        } catch (ActivityNotFoundException error) {
            Toast.makeText(this, "No image viewer available for this file.", Toast.LENGTH_SHORT)
                .show();
        }
    }

    private void tryOpenDirectoryUri(Uri dirUri, String label) {
        if (!tryOpenDirectoryUriQuiet(dirUri)) {
            Toast.makeText(
                this,
                "Could not open " + label + " directly. Open it from the Files app.",
                Toast.LENGTH_LONG
            ).show();
        }
    }

    private boolean tryOpenDirectoryUriQuiet(Uri dirUri) {
        Intent view = new Intent(Intent.ACTION_VIEW);
        view.setDataAndType(dirUri, DocumentsContract.Document.MIME_TYPE_DIR);
        view.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try {
            startActivity(view);
            return true;
        } catch (ActivityNotFoundException ignored) {
            return false;
        }
    }

    private void refreshAll() {
        refreshOutputSection();
        validateSeparatorInline();
        refreshPhotoList();
        refreshControls();
        refreshProgressSection();
        refreshResultsSection();
    }

    private void refreshOutputSection() {
        outputPathView.setText(outputDestination.displayLabel());
        resetFolderBtn.setVisibility(outputDestination.isCustomFolder() ? View.VISIBLE : View.GONE);
    }

    private void validateSeparatorInline() {
        try {
            FilenameSeparator.parse(separatorText);
            separatorErrorView.setVisibility(View.GONE);
        } catch (IllegalArgumentException invalid) {
            separatorErrorView.setText(invalid.getMessage());
            separatorErrorView.setVisibility(View.VISIBLE);
        }
    }

    private void refreshControls() {
        boolean idle = !runningBatch && !resolvingInputs;
        chooseFolderBtn.setEnabled(idle);
        chooseFolderBtn.setAlpha(idle ? 1.0f : 0.45f);
        addFilesBtn.setEnabled(idle);
        addFilesBtn.setAlpha(idle ? 1.0f : 0.45f);
        resetFolderBtn.setEnabled(idle);
        separatorInput.setEnabled(idle);

        boolean canClear = idle && !photoList.isEmpty();
        clearFilesBtn.setEnabled(canClear);
        clearFilesBtn.setAlpha(canClear ? 1.0f : 0.45f);

        boolean canBegin = idle && !photoList.isEmpty();
        beginBtn.setEnabled(canBegin);
        beginBtn.setAlpha(canBegin ? 1.0f : 0.45f);
        beginBtn.setText(runningBatch ? "Stitching…" : "Begin");
    }

    private void refreshPhotoList() {
        List<PhotoInput> items = photoList.items();
        if (items.isEmpty()) {
            photoCountView.setText("0 photos");
            photoCountView.setTextColor(COLOR_SLATE);
            emptyListHintView.setVisibility(View.VISIBLE);
            photoRowsContainer.removeAllViews();
            return;
        }

        emptyListHintView.setVisibility(View.GONE);
        if (photoList.isOddCount()) {
            photoCountView.setText(
                items.size() + (items.size() == 1 ? " photo · 1 unpaired" : " photos · 1 unpaired")
            );
            photoCountView.setTextColor(COLOR_ERROR);
        } else {
            int pairs = photoList.pairCount();
            photoCountView.setText(
                items.size() + " photos · " + pairs + (pairs == 1 ? " pair" : " pairs")
            );
            photoCountView.setTextColor(COLOR_SLATE);
        }

        photoRowsContainer.removeAllViews();
        boolean idle = !runningBatch && !resolvingInputs;
        for (int i = 0; i < items.size(); i++) {
            if (i > 0) {
                View sep = makeDivider();
                LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    dp(1)
                );
                // Add a slightly stronger visual separation between pairs.
                if (i % 2 == 0) {
                    sep.setBackgroundColor(COLOR_BORDER);
                }
                photoRowsContainer.addView(sep, sp);
            }
            photoRowsContainer.addView(buildPhotoRow(items, i, idle));
        }
    }

    private View buildPhotoRow(List<PhotoInput> items, int index, boolean idle) {
        PhotoInput item = items.get(index);
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(8), 0, dp(8));

        ImageView thumb = new ImageView(this);
        thumb.setScaleType(ImageView.ScaleType.CENTER_CROP);
        GradientDrawable thumbBg = new GradientDrawable();
        thumbBg.setColor(COLOR_SUBTLE_BG);
        thumbBg.setCornerRadius(dp(6));
        thumb.setBackground(thumbBg);
        thumb.setClipToOutline(true);
        thumb.setTag(item.id());
        Bitmap cached = previewLoader.cachedThumbnail(item.id());
        if (cached != null && !cached.isRecycled()) {
            thumb.setImageBitmap(cached);
        } else {
            previewLoader.loadThumbnail(item.id(), (uriStr, bitmap) -> {
                if (bitmap != null && uriStr.equals(thumb.getTag())) {
                    thumb.setImageBitmap(bitmap);
                }
            });
        }
        LinearLayout.LayoutParams thumbParams = new LinearLayout.LayoutParams(dp(46), dp(46));
        thumbParams.rightMargin = dp(10);
        row.addView(thumb, thumbParams);

        LinearLayout infoCol = new LinearLayout(this);
        infoCol.setOrientation(LinearLayout.VERTICAL);
        infoCol.setClickable(true);
        infoCol.setOnClickListener(v -> new PreviewDialog(this, previewLoader, items, index).show());
        thumb.setOnClickListener(v -> new PreviewDialog(this, previewLoader, items, index).show());

        TextView nameView = new TextView(this);
        nameView.setText(item.displayName());
        nameView.setTextSize(14);
        nameView.setTextColor(COLOR_NAVY);
        nameView.setSingleLine(true);
        nameView.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        infoCol.addView(nameView);

        StringBuilder meta = new StringBuilder(PhotoListState.slotLabel(index));
        if (item.sizeBytes() != null) {
            meta.append(" · ").append(BatchProgress.formatSize(item.sizeBytes()));
        }
        TextView metaView = new TextView(this);
        metaView.setText(meta.toString());
        metaView.setTextSize(12);
        metaView.setFontFeatureSettings("tnum");
        metaView.setTextColor(
            (index == items.size() - 1 && items.size() % 2 == 1) ? COLOR_ERROR : COLOR_SLATE
        );
        infoCol.addView(metaView);

        LinearLayout.LayoutParams infoParams = new LinearLayout.LayoutParams(
            0,
            LinearLayout.LayoutParams.WRAP_CONTENT,
            1f
        );
        infoParams.rightMargin = dp(6);
        row.addView(infoCol, infoParams);

        Button upBtn = makeRowIconButton("↑", "Move " + item.displayName() + " up", idle && index > 0);
        upBtn.setOnClickListener(v -> {
            if (photoList.moveUp(index)) {
                refreshPhotoList();
            }
        });
        row.addView(upBtn, makeRowBtnParams());

        Button downBtn = makeRowIconButton(
            "↓",
            "Move " + item.displayName() + " down",
            idle && index < items.size() - 1
        );
        downBtn.setOnClickListener(v -> {
            if (photoList.moveDown(index)) {
                refreshPhotoList();
            }
        });
        row.addView(downBtn, makeRowBtnParams());

        Button removeBtn = makeRowIconButton("×", "Remove " + item.displayName(), idle);
        removeBtn.setTextColor(COLOR_ERROR);
        removeBtn.setOnClickListener(v -> {
            photoList.removeAt(index);
            refreshPhotoList();
            refreshControls();
        });
        LinearLayout.LayoutParams rmParams = makeRowBtnParams();
        rmParams.rightMargin = 0;
        row.addView(removeBtn, rmParams);

        return row;
    }

    private void refreshProgressSection() {
        if (!runningBatch) {
            progressContainer.setVisibility(View.GONE);
            return;
        }
        progressContainer.setVisibility(View.VISIBLE);
        if (currentProgress == null) {
            progressBar.setIndeterminate(true);
            progressPrimaryView.setText("Reading input sizes…");
            progressDetailView.setVisibility(View.GONE);
            return;
        }
        progressBar.setIndeterminate(false);
        int progressPermille = Math.max(0, Math.min(1000, Math.round(currentProgress.fraction() * 1000f)));
        progressBar.setProgress(progressPermille);
        progressPrimaryView.setText(currentProgress.primaryText());
        String detail = currentProgress.detailText();
        if (detail.isEmpty()) {
            progressDetailView.setVisibility(View.GONE);
        } else {
            progressDetailView.setText(detail);
            progressDetailView.setVisibility(View.VISIBLE);
        }
    }

    private void refreshResultsSection() {
        if (messages.isEmpty() && lastReport == null) {
            resultsCard.setVisibility(View.GONE);
            return;
        }
        resultsCard.setVisibility(View.VISIBLE);
        resultsMessagesContainer.removeAllViews();

        int errorStartIndex = lastReport != null ? 3 : 0;
        for (int i = 0; i < messages.size(); i++) {
            TextView line = new TextView(this);
            line.setText(messages.get(i));
            line.setTextSize(i == 0 && lastReport != null ? 15 : 13);
            if (i == 0 && lastReport != null) {
                line.setTypeface(null, Typeface.BOLD);
            }
            boolean isFailure = lastReport == null || i >= errorStartIndex;
            line.setTextColor(isFailure ? COLOR_ERROR : (i == 0 ? COLOR_NAVY : COLOR_SLATE));
            line.setPadding(0, dp(2), 0, dp(2));
            resultsMessagesContainer.addView(line);
        }

        boolean hasWritten = lastReport != null && !lastReport.written().isEmpty();
        resultsActionsRow.setVisibility(hasWritten ? View.VISIBLE : View.GONE);
        writtenFilesContainer.removeAllViews();

        if (hasWritten) {
            View div = makeDivider();
            LinearLayout.LayoutParams divParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(1)
            );
            divParams.topMargin = dp(8);
            divParams.bottomMargin = dp(4);
            writtenFilesContainer.addView(div, divParams);

            for (WrittenOutput output : lastReport.written()) {
                TextView itemView = new TextView(this);
                itemView.setText(output.filename());
                itemView.setTextSize(14);
                itemView.setTextColor(COLOR_TEAL);
                itemView.setSingleLine(true);
                itemView.setEllipsize(TextUtils.TruncateAt.MIDDLE);
                itemView.setPadding(0, dp(8), 0, dp(8));
                itemView.setMinHeight(dp(40));
                itemView.setGravity(Gravity.CENTER_VERTICAL);
                itemView.setOnClickListener(v -> openSingleImageUri(Uri.parse(output.handle())));
                writtenFilesContainer.addView(itemView);
            }
        }
    }

    private LinearLayout makeSection(LinearLayout parent) {
        LinearLayout section = new LinearLayout(this);
        section.setOrientation(LinearLayout.VERTICAL);
        section.setPadding(dp(16), dp(14), dp(16), dp(14));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(COLOR_SURFACE);
        bg.setCornerRadius(dp(12));
        bg.setStroke(dp(1), COLOR_BORDER);
        section.setBackground(bg);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        );
        params.bottomMargin = dp(12);
        parent.addView(section, params);
        return section;
    }

    private TextView makeSectionLabel(String text) {
        TextView view = new TextView(this);
        view.setText(text);
        view.setTextSize(13);
        view.setTypeface(null, Typeface.BOLD);
        view.setTextColor(COLOR_SLATE);
        return view;
    }

    private Button makePrimaryButton(String text) {
        Button btn = new Button(this);
        btn.setText(text);
        btn.setAllCaps(false);
        btn.setTextSize(14);
        btn.setTypeface(null, Typeface.BOLD);
        btn.setTextColor(Color.WHITE);
        btn.setStateListAnimator(null);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(COLOR_TEAL);
        bg.setCornerRadius(dp(10));
        btn.setBackground(new RippleDrawable(ColorStateList.valueOf(COLOR_RIPPLE_LIGHT), bg, null));
        return btn;
    }

    private Button makeSecondaryButton(String text) {
        Button btn = new Button(this);
        btn.setText(text);
        btn.setAllCaps(false);
        btn.setTextSize(14);
        btn.setTextColor(COLOR_NAVY);
        btn.setStateListAnimator(null);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(COLOR_SURFACE);
        bg.setCornerRadius(dp(10));
        bg.setStroke(dp(1), COLOR_BORDER);
        btn.setBackground(new RippleDrawable(ColorStateList.valueOf(COLOR_RIPPLE_DARK), bg, null));
        return btn;
    }

    private Button makeRowIconButton(String symbol, String contentDesc, boolean enabled) {
        Button btn = new Button(this);
        btn.setText(symbol);
        btn.setContentDescription(contentDesc);
        btn.setAllCaps(false);
        btn.setTextSize(15);
        btn.setTextColor(COLOR_NAVY);
        btn.setPadding(0, 0, 0, 0);
        btn.setMinimumWidth(0);
        btn.setMinimumHeight(0);
        btn.setStateListAnimator(null);
        btn.setEnabled(enabled);
        btn.setAlpha(enabled ? 1.0f : 0.30f);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(COLOR_SUBTLE_BG);
        bg.setCornerRadius(dp(8));
        btn.setBackground(new RippleDrawable(ColorStateList.valueOf(COLOR_RIPPLE_DARK), bg, null));
        return btn;
    }

    private LinearLayout.LayoutParams makeRowBtnParams() {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(dp(36), dp(36));
        p.rightMargin = dp(4);
        return p;
    }

    private View makeDivider() {
        View v = new View(this);
        v.setBackgroundColor(COLOR_DIVIDER);
        return v;
    }

    private int dp(int value) {
        return Math.round(value * density);
    }

    private static List<Uri> extractUrisFromIntent(Intent data) {
        List<Uri> uris = new ArrayList<>();
        ClipData clip = data.getClipData();
        if (clip != null && clip.getItemCount() > 0) {
            for (int i = 0; i < clip.getItemCount(); i++) {
                Uri uri = clip.getItemAt(i).getUri();
                if (uri != null) {
                    uris.add(uri);
                }
            }
        } else if (data.getData() != null) {
            uris.add(data.getData());
        }
        return uris;
    }

    @SuppressWarnings("deprecation")
    private static Uri getParcelableUri(Intent intent, String key) {
        if (Build.VERSION.SDK_INT >= 33) {
            return intent.getParcelableExtra(key, Uri.class);
        }
        return intent.getParcelableExtra(key);
    }

    @SuppressWarnings("deprecation")
    private static ArrayList<Uri> getParcelableUriList(Intent intent, String key) {
        if (Build.VERSION.SDK_INT >= 33) {
            return intent.getParcelableArrayListExtra(key, Uri.class);
        }
        return intent.getParcelableArrayListExtra(key);
    }
}
