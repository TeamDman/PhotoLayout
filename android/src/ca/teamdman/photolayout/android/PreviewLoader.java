package ca.teamdman.photolayout.android;

import android.content.ContentResolver;
import android.graphics.Bitmap;
import android.graphics.ImageDecoder;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;
import android.util.Size;
import ca.teamdman.photolayout.core.PhotoInput;
import java.io.IOException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Asynchronous thumbnail, full-photo preview, and live stitched-pair preview loader.
 */
public final class PreviewLoader {
    public static final class SinglePreviewResult {
        public final Bitmap bitmap;
        public final int originalWidth;
        public final int originalHeight;
        public final String error;

        public SinglePreviewResult(
            Bitmap bitmap,
            int originalWidth,
            int originalHeight,
            String error
        ) {
            this.bitmap = bitmap;
            this.originalWidth = originalWidth;
            this.originalHeight = originalHeight;
            this.error = error;
        }
    }

    public static final class PairPreviewResult {
        public final Bitmap bitmap;
        public final String error;

        public PairPreviewResult(Bitmap bitmap, String error) {
            this.bitmap = bitmap;
            this.error = error;
        }
    }

    @FunctionalInterface
    public interface ThumbnailCallback {
        void onThumbnail(String uriString, Bitmap bitmap);
    }

    @FunctionalInterface
    public interface SinglePreviewCallback {
        void onSinglePreview(int generation, SinglePreviewResult result);
    }

    @FunctionalInterface
    public interface PairPreviewCallback {
        void onPairPreview(int generation, PairPreviewResult result);
    }

    private static final int THUMBNAIL_MAX_PX = 144;
    private static final int PREVIEW_MAX_PX = 1024;
    private static final int PAIR_PREVIEW_PANEL_W = 480;
    private static final int PAIR_PREVIEW_PANEL_H = 360;

    private final ContentResolver resolver;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final ExecutorService executor = Executors.newFixedThreadPool(2);
    private final LruCache<String, Bitmap> thumbnailCache = new LruCache<String, Bitmap>(8 * 1024) {
        @Override
        protected int sizeOf(String key, Bitmap value) {
            return Math.max(1, value.getAllocationByteCount() / 1024);
        }
    };

    public PreviewLoader(ContentResolver resolver) {
        this.resolver = resolver;
    }

    public Bitmap cachedThumbnail(String uriString) {
        return thumbnailCache.get(uriString);
    }

    public void loadThumbnail(String uriString, ThumbnailCallback callback) {
        Bitmap cached = thumbnailCache.get(uriString);
        if (cached != null && !cached.isRecycled()) {
            callback.onThumbnail(uriString, cached);
            return;
        }
        executor.execute(() -> {
            Bitmap decoded = null;
            try {
                decoded = decodeScaled(Uri.parse(uriString), THUMBNAIL_MAX_PX, null);
                if (decoded != null) {
                    thumbnailCache.put(uriString, decoded);
                }
            } catch (IOException | RuntimeException ignored) {
            }
            Bitmap result = decoded;
            mainHandler.post(() -> callback.onThumbnail(uriString, result));
        });
    }

    public void loadSinglePreview(
        String uriString,
        int generation,
        SinglePreviewCallback callback
    ) {
        executor.execute(() -> {
            SinglePreviewResult result;
            try {
                int[] dims = new int[2];
                Bitmap bitmap = decodeScaled(Uri.parse(uriString), PREVIEW_MAX_PX, dims);
                result = new SinglePreviewResult(bitmap, dims[0], dims[1], null);
            } catch (IOException | RuntimeException error) {
                String msg = error.getMessage() != null
                    ? error.getMessage()
                    : error.getClass().getSimpleName();
                result = new SinglePreviewResult(null, 0, 0, msg);
            }
            SinglePreviewResult finalResult = result;
            mainHandler.post(() -> callback.onSinglePreview(generation, finalResult));
        });
    }

    public void loadPairPreview(
        PhotoInput top,
        PhotoInput bottom,
        int generation,
        PairPreviewCallback callback
    ) {
        executor.execute(() -> {
            PairPreviewResult result;
            try {
                Bitmap bitmap = AndroidBitmapStitcher.renderPairBitmap(
                    resolver,
                    Uri.parse(top.id()),
                    top.displayName(),
                    Uri.parse(bottom.id()),
                    bottom.displayName(),
                    PAIR_PREVIEW_PANEL_W,
                    PAIR_PREVIEW_PANEL_H
                );
                result = new PairPreviewResult(bitmap, null);
            } catch (IOException | RuntimeException error) {
                String msg = error.getMessage() != null
                    ? error.getMessage()
                    : error.getClass().getSimpleName();
                result = new PairPreviewResult(null, msg);
            }
            PairPreviewResult finalResult = result;
            mainHandler.post(() -> callback.onPairPreview(generation, finalResult));
        });
    }

    private Bitmap decodeScaled(Uri uri, int maxEdgePx, int[] outOriginalDims) throws IOException {
        ImageDecoder.Source source = ImageDecoder.createSource(resolver, uri);
        return ImageDecoder.decodeBitmap(source, (decoder, info, src) -> {
            decoder.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
            Size size = info.getSize();
            int w = size.getWidth();
            int h = size.getHeight();
            if (outOriginalDims != null && outOriginalDims.length >= 2) {
                outOriginalDims[0] = w;
                outOriginalDims[1] = h;
            }
            if (w > maxEdgePx || h > maxEdgePx) {
                double scale = Math.min((double) maxEdgePx / w, (double) maxEdgePx / h);
                int targetW = Math.max(1, (int) Math.round(w * scale));
                int targetH = Math.max(1, (int) Math.round(h * scale));
                decoder.setTargetSize(targetW, targetH);
            }
        });
    }

    public void shutdown() {
        executor.shutdownNow();
        thumbnailCache.evictAll();
    }
}
