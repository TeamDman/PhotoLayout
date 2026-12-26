package ca.teamdman.photolayout.android;

import android.app.Dialog;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import ca.teamdman.photolayout.core.PhotoInput;
import ca.teamdman.photolayout.core.PhotoListState;
import java.util.List;

/**
 * Modal photo preview supporting both single-photo inspection and live
 * 1200x1800 stitched pair preview, with stale-load cancellation and
 * Previous/Next navigation across the selected list.
 */
public final class PreviewDialog {
    private static final int COLOR_NAVY = Color.rgb(15, 34, 58);
    private static final int COLOR_SLATE = Color.rgb(76, 91, 107);
    private static final int COLOR_TEAL = Color.rgb(14, 116, 120);
    private static final int COLOR_TEAL_TINT = Color.rgb(230, 243, 243);
    private static final int COLOR_SURFACE = Color.WHITE;
    private static final int COLOR_FRAME = Color.rgb(238, 241, 245);
    private static final int COLOR_BORDER = Color.rgb(218, 225, 233);
    private static final int COLOR_ERROR = Color.rgb(184, 59, 40);

    private final Context context;
    private final PreviewLoader loader;
    private final List<PhotoInput> items;

    private int currentIndex;
    private boolean showPairMode;
    private int loadGeneration;
    private Bitmap activeBitmap;
    private Dialog dialog;

    private TextView titleView;
    private TextView subtitleView;
    private LinearLayout modeRow;
    private Button singleModeBtn;
    private Button pairModeBtn;
    private ImageView imageView;
    private ProgressBar spinner;
    private TextView statusView;
    private Button prevBtn;
    private Button nextBtn;

    public PreviewDialog(
        Context context,
        PreviewLoader loader,
        List<PhotoInput> items,
        int initialIndex
    ) {
        this.context = context;
        this.loader = loader;
        this.items = items;
        this.currentIndex = Math.max(0, Math.min(initialIndex, items.size() - 1));
    }

    public void show() {
        if (items.isEmpty()) {
            return;
        }
        DisplayMetrics dm = context.getResources().getDisplayMetrics();
        float d = dm.density;

        dialog = new Dialog(context);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);

        LinearLayout root = new LinearLayout(context);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(d, 18), dp(d, 18), dp(d, 18), dp(d, 16));
        GradientDrawable rootBg = new GradientDrawable();
        rootBg.setColor(COLOR_SURFACE);
        rootBg.setCornerRadius(dp(d, 16));
        root.setBackground(rootBg);

        titleView = new TextView(context);
        titleView.setTextSize(17);
        titleView.setTypeface(null, Typeface.BOLD);
        titleView.setTextColor(COLOR_NAVY);
        titleView.setSingleLine(true);
        titleView.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        root.addView(titleView);

        subtitleView = new TextView(context);
        subtitleView.setTextSize(13);
        subtitleView.setTextColor(COLOR_SLATE);
        subtitleView.setPadding(0, dp(d, 4), 0, dp(d, 10));
        root.addView(subtitleView);

        modeRow = new LinearLayout(context);
        modeRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams modeRowParams = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        );
        modeRowParams.bottomMargin = dp(d, 10);
        root.addView(modeRow, modeRowParams);

        singleModeBtn = makeModeButton(d, "Selected photo");
        singleModeBtn.setOnClickListener(v -> {
            if (showPairMode) {
                showPairMode = false;
                loadCurrent();
            }
        });
        pairModeBtn = makeModeButton(d, "Stitched pair");
        pairModeBtn.setOnClickListener(v -> {
            if (!showPairMode && hasPartner(currentIndex)) {
                showPairMode = true;
                loadCurrent();
            }
        });

        LinearLayout.LayoutParams segLeft = new LinearLayout.LayoutParams(0, dp(d, 38), 1f);
        segLeft.rightMargin = dp(d, 4);
        LinearLayout.LayoutParams segRight = new LinearLayout.LayoutParams(0, dp(d, 38), 1f);
        segRight.leftMargin = dp(d, 4);
        modeRow.addView(singleModeBtn, segLeft);
        modeRow.addView(pairModeBtn, segRight);

        FrameLayout frame = new FrameLayout(context);
        GradientDrawable frameBg = new GradientDrawable();
        frameBg.setColor(COLOR_FRAME);
        frameBg.setCornerRadius(dp(d, 10));
        frameBg.setStroke(dp(d, 1), COLOR_BORDER);
        frame.setBackground(frameBg);
        int previewHeight = Math.min(dp(d, 420), (int) (dm.heightPixels * 0.50f));
        LinearLayout.LayoutParams frameParams = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            previewHeight
        );
        frameParams.bottomMargin = dp(d, 12);
        root.addView(frame, frameParams);

        imageView = new ImageView(context);
        imageView.setScaleType(ImageView.ScaleType.FIT_CENTER);
        imageView.setPadding(dp(d, 8), dp(d, 8), dp(d, 8), dp(d, 8));
        frame.addView(imageView, new FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.MATCH_PARENT
        ));

        spinner = new ProgressBar(context);
        FrameLayout.LayoutParams spinParams = new FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.WRAP_CONTENT,
            FrameLayout.LayoutParams.WRAP_CONTENT,
            Gravity.CENTER
        );
        frame.addView(spinner, spinParams);

        statusView = new TextView(context);
        statusView.setTextSize(14);
        statusView.setTextColor(COLOR_ERROR);
        statusView.setGravity(Gravity.CENTER);
        statusView.setPadding(dp(d, 16), dp(d, 16), dp(d, 16), dp(d, 16));
        statusView.setVisibility(View.GONE);
        frame.addView(statusView, new FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.MATCH_PARENT
        ));

        LinearLayout footer = new LinearLayout(context);
        footer.setOrientation(LinearLayout.HORIZONTAL);
        footer.setGravity(Gravity.CENTER_VERTICAL);
        root.addView(footer, new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ));

        prevBtn = makeFooterButton(d, "Previous", false);
        prevBtn.setOnClickListener(v -> {
            if (currentIndex > 0) {
                currentIndex--;
                loadCurrent();
            }
        });
        nextBtn = makeFooterButton(d, "Next", false);
        nextBtn.setOnClickListener(v -> {
            if (currentIndex < items.size() - 1) {
                currentIndex++;
                loadCurrent();
            }
        });
        Button closeBtn = makeFooterButton(d, "Close", true);
        closeBtn.setOnClickListener(v -> dialog.dismiss());

        LinearLayout.LayoutParams prevParams = new LinearLayout.LayoutParams(0, dp(d, 44), 1f);
        prevParams.rightMargin = dp(d, 6);
        LinearLayout.LayoutParams nextParams = new LinearLayout.LayoutParams(0, dp(d, 44), 1f);
        nextParams.rightMargin = dp(d, 6);
        LinearLayout.LayoutParams closeParams = new LinearLayout.LayoutParams(0, dp(d, 44), 1f);
        footer.addView(prevBtn, prevParams);
        footer.addView(nextBtn, nextParams);
        footer.addView(closeBtn, closeParams);

        dialog.setContentView(root);
        dialog.setOnDismissListener(ignored -> {
            loadGeneration++;
            recycleActiveBitmap();
        });

        Window window = dialog.getWindow();
        if (window != null) {
            window.setBackgroundDrawableResource(android.R.color.transparent);
            WindowManager.LayoutParams lp = window.getAttributes();
            lp.width = Math.min(dp(d, 520), (int) (dm.widthPixels * 0.94f));
            lp.height = WindowManager.LayoutParams.WRAP_CONTENT;
            window.setAttributes(lp);
        }

        dialog.show();
        loadCurrent();
    }

    private boolean hasPartner(int index) {
        int pairStart = (index / 2) * 2;
        return pairStart + 1 < items.size();
    }

    private void loadCurrent() {
        loadGeneration++;
        final int gen = loadGeneration;
        PhotoInput item = items.get(currentIndex);
        boolean partnerAvailable = hasPartner(currentIndex);
        if (!partnerAvailable) {
            showPairMode = false;
        }

        float d = context.getResources().getDisplayMetrics().density;
        modeRow.setVisibility(partnerAvailable ? View.VISIBLE : View.GONE);
        styleModeButton(singleModeBtn, !showPairMode, d);
        styleModeButton(pairModeBtn, showPairMode, d);

        prevBtn.setEnabled(currentIndex > 0);
        prevBtn.setAlpha(currentIndex > 0 ? 1.0f : 0.45f);
        nextBtn.setEnabled(currentIndex < items.size() - 1);
        nextBtn.setAlpha(currentIndex < items.size() - 1 ? 1.0f : 0.45f);

        recycleActiveBitmap();
        imageView.setImageBitmap(null);
        spinner.setVisibility(View.VISIBLE);
        statusView.setVisibility(View.GONE);

        if (showPairMode) {
            int pairStart = (currentIndex / 2) * 2;
            PhotoInput top = items.get(pairStart);
            PhotoInput bottom = items.get(pairStart + 1);
            int pairNumber = (currentIndex / 2) + 1;
            titleView.setText("Pair " + pairNumber + " preview (1200 × 1800)");
            subtitleView.setText("Top: " + top.displayName() + "  ·  Bottom: " + bottom.displayName());
            loader.loadPairPreview(top, bottom, gen, (doneGen, result) -> {
                if (doneGen != loadGeneration || dialog == null || !dialog.isShowing()) {
                    if (result.bitmap != null) {
                        result.bitmap.recycle();
                    }
                    return;
                }
                spinner.setVisibility(View.GONE);
                if (result.bitmap != null) {
                    activeBitmap = result.bitmap;
                    imageView.setImageBitmap(result.bitmap);
                } else {
                    statusView.setText("Could not preview this pair: " + result.error);
                    statusView.setVisibility(View.VISIBLE);
                }
            });
        } else {
            titleView.setText(item.displayName());
            subtitleView.setText("Slot " + PhotoListState.slotLabel(currentIndex) + " · Loading preview…");
            loader.loadSinglePreview(item.id(), gen, (doneGen, result) -> {
                if (doneGen != loadGeneration || dialog == null || !dialog.isShowing()) {
                    if (result.bitmap != null) {
                        result.bitmap.recycle();
                    }
                    return;
                }
                spinner.setVisibility(View.GONE);
                if (result.bitmap != null) {
                    activeBitmap = result.bitmap;
                    imageView.setImageBitmap(result.bitmap);
                    String orientationNote = result.originalHeight > result.originalWidth
                        ? "portrait, rotates 90° clockwise"
                        : "landscape";
                    subtitleView.setText(
                        "Slot " + PhotoListState.slotLabel(currentIndex)
                            + " · " + result.originalWidth + " × " + result.originalHeight
                            + " (" + orientationNote + ")"
                    );
                } else {
                    subtitleView.setText("Slot " + PhotoListState.slotLabel(currentIndex));
                    statusView.setText("Could not preview this photo: " + result.error);
                    statusView.setVisibility(View.VISIBLE);
                }
            });
        }
    }

    private void recycleActiveBitmap() {
        if (activeBitmap != null) {
            imageView.setImageBitmap(null);
            if (!activeBitmap.isRecycled()) {
                activeBitmap.recycle();
            }
            activeBitmap = null;
        }
    }

    private Button makeModeButton(float d, String label) {
        Button btn = new Button(context);
        btn.setText(label);
        btn.setAllCaps(false);
        btn.setTextSize(13);
        btn.setPadding(dp(d, 8), 0, dp(d, 8), 0);
        btn.setStateListAnimator(null);
        return btn;
    }

    private void styleModeButton(Button btn, boolean selected, float d) {
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(d, 8));
        if (selected) {
            bg.setColor(COLOR_TEAL_TINT);
            bg.setStroke(dp(d, 1), COLOR_TEAL);
            btn.setTextColor(COLOR_TEAL);
            btn.setTypeface(null, Typeface.BOLD);
        } else {
            bg.setColor(COLOR_FRAME);
            bg.setStroke(dp(d, 1), COLOR_BORDER);
            btn.setTextColor(COLOR_SLATE);
            btn.setTypeface(null, Typeface.NORMAL);
        }
        btn.setBackground(bg);
    }

    private Button makeFooterButton(float d, String label, boolean primary) {
        Button btn = new Button(context);
        btn.setText(label);
        btn.setAllCaps(false);
        btn.setTextSize(14);
        btn.setStateListAnimator(null);
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(d, 8));
        if (primary) {
            bg.setColor(COLOR_TEAL);
            btn.setTextColor(Color.WHITE);
            btn.setTypeface(null, Typeface.BOLD);
        } else {
            bg.setColor(COLOR_SURFACE);
            bg.setStroke(dp(d, 1), COLOR_BORDER);
            btn.setTextColor(COLOR_NAVY);
        }
        btn.setBackground(bg);
        return btn;
    }

    private static int dp(float density, int value) {
        return Math.round(value * density);
    }
}
