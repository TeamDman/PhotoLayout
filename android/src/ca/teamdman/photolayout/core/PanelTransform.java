package ca.teamdman.photolayout.core;

/**
 * Pure image geometry for PhotoLayout's 1200x1800 two-panel layout.
 * Portrait photos (height > width) rotate 90 degrees clockwise, and each
 * photo is uniformly scaled and center-cropped to fill its 1200x900 half.
 */
public final class PanelTransform {
    public static final int CANVAS_WIDTH = 1200;
    public static final int PANEL_WIDTH = 1200;
    public static final int PANEL_HEIGHT = 900;
    public static final int CANVAS_HEIGHT = 2 * PANEL_HEIGHT;
    public static final int JPEG_QUALITY = 75;
    public static final long MAX_DECODE_PIXELS = 16_000_000L;

    private final int sourceWidth;
    private final int sourceHeight;
    private final boolean rotateClockwise;
    private final int rotatedWidth;
    private final int rotatedHeight;
    private final double scale;

    private PanelTransform(int sourceWidth, int sourceHeight) {
        if (sourceWidth <= 0 || sourceHeight <= 0) {
            throw new IllegalArgumentException(
                "Invalid image dimensions: " + sourceWidth + "x" + sourceHeight
            );
        }
        this.sourceWidth = sourceWidth;
        this.sourceHeight = sourceHeight;
        this.rotateClockwise = sourceHeight > sourceWidth;
        this.rotatedWidth = rotateClockwise ? sourceHeight : sourceWidth;
        this.rotatedHeight = rotateClockwise ? sourceWidth : sourceHeight;
        this.scale = Math.max(
            (double) PANEL_WIDTH / rotatedWidth,
            (double) PANEL_HEIGHT / rotatedHeight
        );
    }

    public static PanelTransform forSource(int width, int height) {
        return new PanelTransform(width, height);
    }

    public int sourceWidth() {
        return sourceWidth;
    }

    public int sourceHeight() {
        return sourceHeight;
    }

    public boolean rotateClockwise() {
        return rotateClockwise;
    }

    public int rotatedWidth() {
        return rotatedWidth;
    }

    public int rotatedHeight() {
        return rotatedHeight;
    }

    public double scale() {
        return scale;
    }

    /**
     * Returns downsampled decode dimensions [width, height] when the original
     * image is larger than needed for a 1200x900 panel, or null when decoding
     * at native resolution is preferable.
     */
    public int[] decodeTargetSize() {
        if (scale >= 1.0) {
            return null;
        }
        double decodeScale = scale;
        long projectedW = Math.max(1L, (long) Math.ceil(sourceWidth * decodeScale));
        long projectedH = Math.max(1L, (long) Math.ceil(sourceHeight * decodeScale));
        if (projectedW * projectedH > MAX_DECODE_PIXELS) {
            double clamp = Math.sqrt((double) MAX_DECODE_PIXELS / ((double) projectedW * projectedH));
            projectedW = Math.max(1L, (long) Math.floor(projectedW * clamp));
            projectedH = Math.max(1L, (long) Math.floor(projectedH * clamp));
        }
        int targetW = (int) Math.min(sourceWidth, projectedW);
        int targetH = (int) Math.min(sourceHeight, projectedH);
        if (targetW >= sourceWidth && targetH >= sourceHeight) {
            return null;
        }
        return new int[]{targetW, targetH};
    }

    /**
     * Maps a point in source pixel coordinates to canvas coordinates for a panel
     * starting at panelTopY (0 for top panel, 900 for bottom panel).
     */
    public double[] mapPointToCanvas(double srcX, double srcY, int panelTopY) {
        double cx = srcX - sourceWidth / 2.0;
        double cy = srcY - sourceHeight / 2.0;
        double rx;
        double ry;
        if (rotateClockwise) {
            // 90 degrees clockwise in screen coordinates (+X right, +Y down): (x, y) -> (-y, x)
            rx = -cy;
            ry = cx;
        } else {
            rx = cx;
            ry = cy;
        }
        double outX = rx * scale + PANEL_WIDTH / 2.0;
        double outY = ry * scale + panelTopY + PANEL_HEIGHT / 2.0;
        return new double[]{outX, outY};
    }
}
