package ca.teamdman.photolayout.android;

import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.os.Environment;
import android.provider.MediaStore;
import ca.teamdman.photolayout.core.RunDirectoryNumber;
import ca.teamdman.photolayout.core.WrittenOutput;
import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * Default output destination saving numbered runs into Pictures/PhotoLayout/<N>/
 * via Android MediaStore with atomic IS_PENDING publishing.
 */
public final class MediaStoreDestination implements OutputDestination {
    private static final String BASE_RELATIVE_PATH = "Pictures/PhotoLayout";

    @Override
    public String displayLabel() {
        return BASE_RELATIVE_PATH;
    }

    @Override
    public boolean isCustomFolder() {
        return false;
    }

    @Override
    public Uri folderUriOrNull() {
        return null;
    }

    @Override
    public RunSession createRunSession(Context context) throws IOException {
        ContentResolver resolver = context.getContentResolver();
        List<String> existingNames = new ArrayList<>();

        Uri collection = MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY);
        String[] projection = {MediaStore.Images.Media.RELATIVE_PATH};
        String selection = MediaStore.Images.Media.RELATIVE_PATH + " LIKE ?";
        String[] selectionArgs = {BASE_RELATIVE_PATH + "/%"};

        try (Cursor cursor = resolver.query(collection, projection, selection, selectionArgs, null)) {
            if (cursor != null) {
                int relIdx = cursor.getColumnIndex(MediaStore.Images.Media.RELATIVE_PATH);
                while (cursor.moveToNext()) {
                    if (relIdx >= 0) {
                        String relPath = cursor.getString(relIdx);
                        String subdir = RunDirectoryNumber.extractFirstSubdirAfterPrefix(
                            relPath,
                            BASE_RELATIVE_PATH
                        );
                        if (subdir != null) {
                            existingNames.add(subdir);
                        }
                    }
                }
            }
        } catch (RuntimeException ignored) {
            // Fall through to filesystem check below.
        }

        try {
            File picturesDir = Environment.getExternalStoragePublicDirectory(
                Environment.DIRECTORY_PICTURES
            );
            File baseDir = new File(picturesDir, "PhotoLayout");
            String[] list = baseDir.list();
            if (list != null) {
                for (String name : list) {
                    existingNames.add(name);
                }
            }
        } catch (SecurityException ignored) {
            // Scoped storage may hide sibling entries; MediaStore query already covered app outputs.
        }

        long runNumber = RunDirectoryNumber.nextFromExistingNames(existingNames);
        String runRelPath = BASE_RELATIVE_PATH + "/" + runNumber + "/";
        String runLabel = BASE_RELATIVE_PATH + "/" + runNumber;

        return new RunSession() {
            @Override
            public String runFolderLabel() {
                return runLabel;
            }

            @Override
            public String runFolderHandle() {
                return null;
            }

            @Override
            public WrittenOutput writeJpeg(String filename, JpegWriter writer) throws IOException {
                ContentValues values = new ContentValues();
                values.put(MediaStore.Images.Media.DISPLAY_NAME, filename);
                values.put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg");
                values.put(MediaStore.Images.Media.RELATIVE_PATH, runRelPath);
                values.put(MediaStore.Images.Media.IS_PENDING, 1);

                Uri itemUri = resolver.insert(collection, values);
                if (itemUri == null) {
                    throw new IOException("Could not create " + filename + " in " + runLabel);
                }
                boolean committed = false;
                try {
                    try (OutputStream out = resolver.openOutputStream(itemUri, "w")) {
                        if (out == null) {
                            throw new IOException("Could not open output stream for " + filename);
                        }
                        writer.write(out);
                        out.flush();
                    }
                    ContentValues publish = new ContentValues();
                    publish.put(MediaStore.Images.Media.IS_PENDING, 0);
                    resolver.update(itemUri, publish, null, null);
                    committed = true;
                    return new WrittenOutput(filename, itemUri.toString());
                } finally {
                    if (!committed) {
                        try {
                            resolver.delete(itemUri, null, null);
                        } catch (RuntimeException ignored) {
                        }
                    }
                }
            }
        };
    }
}
