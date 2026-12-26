package ca.teamdman.photolayout.core;

/**
 * Record of a single written stitched JPEG output.
 */
public final class WrittenOutput {
    private final String filename;
    private final String handle;

    public WrittenOutput(String filename, String handle) {
        this.filename = filename;
        this.handle = handle;
    }

    public String filename() {
        return filename;
    }

    /**
     * Platform-specific handle (content:// URI string on Android, file path in JVM tests).
     */
    public String handle() {
        return handle;
    }
}
