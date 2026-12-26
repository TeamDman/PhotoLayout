package ca.teamdman.photolayout.android;

import android.content.ContentResolver;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.provider.DocumentsContract;
import ca.teamdman.photolayout.core.RunDirectoryNumber;
import ca.teamdman.photolayout.core.WrittenOutput;
import java.io.IOException;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * Output destination backed by a user-selected Android Storage Access Framework
 * directory tree URI, creating sequential numbered run subfolders (1, 2, 3...).
 */
public final class SafTreeDestination implements OutputDestination {
    private final Uri treeUri;
    private final String label;

    public SafTreeDestination(Uri treeUri, String label) {
        this.treeUri = treeUri;
        this.label = label != null && !label.isEmpty() ? label : formatTreeLabel(treeUri);
    }

    @Override
    public String displayLabel() {
        return label;
    }

    @Override
    public boolean isCustomFolder() {
        return true;
    }

    @Override
    public Uri folderUriOrNull() {
        return treeUri;
    }

    @Override
    public RunSession createRunSession(Context context) throws IOException {
        ContentResolver resolver = context.getContentResolver();
        String rootDocId;
        try {
            rootDocId = DocumentsContract.getTreeDocumentId(treeUri);
        } catch (IllegalArgumentException invalid) {
            throw new IOException("Selected output folder is no longer accessible. Choose a folder again.", invalid);
        }

        Uri rootDocUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, rootDocId);
        Uri childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, rootDocId);

        List<String> existingNames = new ArrayList<>();
        String[] projection = {DocumentsContract.Document.COLUMN_DISPLAY_NAME};
        try (Cursor cursor = resolver.query(childrenUri, projection, null, null, null)) {
            if (cursor == null) {
                throw new IOException("Could not read output folder. Choose the output folder again.");
            }
            int nameIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME);
            while (cursor.moveToNext()) {
                if (nameIdx >= 0) {
                    String name = cursor.getString(nameIdx);
                    if (name != null) {
                        existingNames.add(name);
                    }
                }
            }
        } catch (SecurityException denied) {
            throw new IOException("Permission to access output folder expired. Choose the folder again.", denied);
        }

        long runNumber = RunDirectoryNumber.nextFromExistingNames(existingNames);
        String runName = Long.toString(runNumber);
        Uri runDirUri;
        try {
            runDirUri = DocumentsContract.createDocument(
                resolver,
                rootDocUri,
                DocumentsContract.Document.MIME_TYPE_DIR,
                runName
            );
        } catch (Exception error) {
            throw new IOException("Could not create folder " + label + "/" + runName + ": " + error.getMessage(), error);
        }
        if (runDirUri == null) {
            throw new IOException("Could not create folder " + label + "/" + runName);
        }

        String runLabel = label + "/" + runName;
        String runHandle = runDirUri.toString();

        return new RunSession() {
            @Override
            public String runFolderLabel() {
                return runLabel;
            }

            @Override
            public String runFolderHandle() {
                return runHandle;
            }

            @Override
            public WrittenOutput writeJpeg(String filename, JpegWriter writer) throws IOException {
                Uri fileUri;
                try {
                    fileUri = DocumentsContract.createDocument(
                        resolver,
                        runDirUri,
                        "image/jpeg",
                        filename
                    );
                } catch (Exception error) {
                    throw new IOException("Could not create " + filename + ": " + error.getMessage(), error);
                }
                if (fileUri == null) {
                    throw new IOException("Could not create " + filename);
                }
                boolean committed = false;
                try {
                    try (OutputStream out = resolver.openOutputStream(fileUri, "w")) {
                        if (out == null) {
                            throw new IOException("Could not open output stream for " + filename);
                        }
                        writer.write(out);
                        out.flush();
                    }
                    committed = true;
                    return new WrittenOutput(filename, fileUri.toString());
                } finally {
                    if (!committed) {
                        try {
                            DocumentsContract.deleteDocument(resolver, fileUri);
                        } catch (Exception ignored) {
                        }
                    }
                }
            }
        };
    }

    public static String formatTreeLabel(Uri treeUri) {
        if (treeUri == null) {
            return "Selected folder";
        }
        try {
            String docId = DocumentsContract.getTreeDocumentId(treeUri);
            if (docId != null && !docId.isEmpty()) {
                int colon = docId.indexOf(':');
                if (colon >= 0) {
                    String volume = docId.substring(0, colon);
                    String rel = docId.substring(colon + 1);
                    if ("primary".equalsIgnoreCase(volume)) {
                        return rel.isEmpty() ? "Internal storage" : rel;
                    }
                    return rel.isEmpty() ? volume : volume + "/" + rel;
                }
                return docId;
            }
        } catch (IllegalArgumentException ignored) {
        }
        String last = treeUri.getLastPathSegment();
        return last != null && !last.isEmpty() ? last : treeUri.toString();
    }
}
