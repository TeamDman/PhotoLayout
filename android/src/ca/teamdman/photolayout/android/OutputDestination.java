package ca.teamdman.photolayout.android;

import android.content.Context;
import android.net.Uri;
import ca.teamdman.photolayout.core.WrittenOutput;
import java.io.IOException;
import java.io.OutputStream;

/**
 * Abstraction over where stitched JPEG batches are stored on Android:
 * either the default MediaStore folder (Pictures/PhotoLayout) or a
 * user-selected SAF directory tree.
 */
public interface OutputDestination {
    @FunctionalInterface
    interface JpegWriter {
        void write(OutputStream out) throws IOException;
    }

    interface RunSession {
        String runFolderLabel();
        String runFolderHandle();
        WrittenOutput writeJpeg(String filename, JpegWriter writer) throws IOException;
    }

    String displayLabel();

    boolean isCustomFolder();

    Uri folderUriOrNull();

    RunSession createRunSession(Context context) throws IOException;
}
