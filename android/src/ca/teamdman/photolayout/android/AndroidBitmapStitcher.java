package ca.teamdman.photolayout.android;

import android.content.ContentResolver;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ImageDecoder;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.net.Uri;
import android.util.Size;
import ca.teamdman.photolayout.core.PairStitcher;
import ca.teamdman.photolayout.core.PanelTransform;
import ca.teamdman.photolayout.core.PhotoInput;
import ca.teamdman.photolayout.core.WrittenOutput;
import java.io.IOException;

/**
 * Android ImageDecoder + Canvas stitcher producing exact 1200x1800 JPEGs
 * (quality 75, portrait photos rotated 90 degrees clockwise, scaled and
 * center-cropped to fill each 1200x900 half).
 */
public final class AndroidBitmapStitcher implements PairStitcher {
    private final ContentResolver resolver;
    private final OutputDestination.RunSession session;

    public AndroidBitmapStitcher(ContentResolver resolver, OutputDestination.RunSession session) {
        this.resolver = resolver;
        this.session = session;
    }

    @Override
    public WrittenOutput stitchPair(PhotoInput top, PhotoInput bottom, String outputFilename)
        throws IOException {
        Bitmap canvasBitmap = renderPairBitmap(
            resolver,
            Uri.parse(top.id()),
            top.displayName(),
            Uri.parse(bottom.id()),
            bottom.displayName(),
            PanelTransform.PANEL_WIDTH,
            PanelTransform.PANEL_HEIGHT
        );
        try {
            return session.writeJpeg(outputFilename, out -> {
                if (!canvasBitmap.compress(
                    Bitmap.CompressFormat.JPEG,
                    PanelTransform.JPEG_QUALITY,
                    out
                )) {
                    throw new IOException("JPEG encoding failed for " + outputFilename);
                }
            });
        } finally {
            canvasBitmap.recycle();
        }
    }

    /**
     * Renders a pair of photos onto a two-panel bitmap of size (panelW x 2*panelH).
     * Used both for full-resolution 1200x1800 export and scaled in-app pair previews.
     */
    public static Bitmap renderPairBitmap(
        ContentResolver resolver,
        Uri topUri,
        String topLabel,
        Uri bottomUri,
        String bottomLabel,
        int panelWidth,
        int panelHeight
    ) throws IOException {
        Bitmap canvasBitmap = Bitmap.createBitmap(
            panelWidth,
            panelHeight * 2,
            Bitmap.Config.ARGB_8888
        );
        boolean success = false;
        try {
            Canvas canvas = new Canvas(canvasBitmap);
            canvas.drawColor(Color.BLACK);
            Paint paint = new Paint(
                Paint.FILTER_BITMAP_FLAG | Paint.DITHER_FLAG | Paint.ANTI_ALIAS_FLAG
            );

            Bitmap topBitmap = decodeForPanel(resolver, topUri, topLabel, panelWidth, panelHeight);
            try {
                drawPanel(canvas, topBitmap, 0, panelWidth, panelHeight, paint);
            } finally {
                topBitmap.recycle();
            }

            Bitmap bottomBitmap = decodeForPanel(
                resolver,
                bottomUri,
                bottomLabel,
                panelWidth,
                panelHeight
            );
            try {
                drawPanel(canvas, bottomBitmap, panelHeight, panelWidth, panelHeight, paint);
            } finally {
                bottomBitmap.recycle();
            }

            success = true;
            return canvasBitmap;
        } finally {
            if (!success) {
                canvasBitmap.recycle();
            }
        }
    }

    private static Bitmap decodeForPanel(
        ContentResolver resolver,
        Uri uri,
        String displayName,
        int panelWidth,
        int panelHeight
    ) throws IOException {
        try {
            ImageDecoder.Source source = ImageDecoder.createSource(resolver, uri);
            return ImageDecoder.decodeBitmap(source, (decoder, info, src) -> {
                decoder.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
                decoder.setMutableRequired(false);
                Size size = info.getSize();
                int origW = size.getWidth();
                int origH = size.getHeight();
                if (origW <= 0 || origH <= 0) {
                    return;
                }
                if (panelWidth == PanelTransform.PANEL_WIDTH
                    && panelHeight == PanelTransform.PANEL_HEIGHT) {
                    int[] target = PanelTransform.forSource(origW, origH).decodeTargetSize();
                    if (target != null) {
                        decoder.setTargetSize(target[0], target[1]);
                    }
                } else {
                    boolean portrait = origH > origW;
                    int rotW = portrait ? origH : origW;
                    int rotH = portrait ? origW : origH;
                    double scale = Math.max((double) panelWidth / rotW, (double) panelHeight / rotH);
                    if (scale < 1.0) {
                        int targetW = Math.max(1, (int) Math.ceil(origW * scale));
                        int targetH = Math.max(1, (int) Math.ceil(origH * scale));
                        if (targetW < origW || targetH < origH) {
                            decoder.setTargetSize(
                                Math.min(origW, targetW),
                                Math.min(origH, targetH)
                            );
                        }
                    }
                }
            });
        } catch (IOException | RuntimeException error) {
            throw new IOException("Could not decode " + displayName + ": " + error.getMessage(), error);
        }
    }

    private static void drawPanel(
        Canvas canvas,
        Bitmap bitmap,
        int panelTopY,
        int panelWidth,
        int panelHeight,
        Paint paint
    ) {
        int srcW = bitmap.getWidth();
        int srcH = bitmap.getHeight();
        boolean rotateClockwise = srcH > srcW;
        int rotW = rotateClockwise ? srcH : srcW;
        int rotH = rotateClockwise ? srcW : srcH;
        float scale = (float) Math.max((double) panelWidth / rotW, (double) panelHeight / rotH);

        canvas.save();
        canvas.clipRect(0, panelTopY, panelWidth, panelTopY + panelHeight);
        Matrix matrix = new Matrix();
        matrix.postTranslate(-srcW / 2.0f, -srcH / 2.0f);
        if (rotateClockwise) {
            matrix.postRotate(90.0f);
        }
        matrix.postScale(scale, scale);
        matrix.postTranslate(panelWidth / 2.0f, panelTopY + panelHeight / 2.0f);
        canvas.drawBitmap(bitmap, matrix, paint);
        canvas.restore();
    }
}
