package ca.teamdman.photolayout.android;

import android.content.ContentResolver;
import android.content.res.AssetFileDescriptor;
import android.database.Cursor;
import android.net.Uri;
import android.provider.OpenableColumns;
import ca.teamdman.photolayout.core.PhotoInput;
import java.io.IOException;

/**
 * Resolves display filenames and byte sizes for Android content:// photo URIs.
 */
public final class PhotoMetadataResolver {
    private PhotoMetadataResolver() {
    }

    public static PhotoInput resolve(ContentResolver resolver, Uri uri) {
        String displayName = null;
        Long sizeBytes = null;

        String[] projection = {OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE};
        try (Cursor cursor = resolver.query(uri, projection, null, null, null)) {
            if (cursor != null && cursor.moveToFirst()) {
                int nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                if (nameIdx >= 0 && !cursor.isNull(nameIdx)) {
                    displayName = cursor.getString(nameIdx);
                }
                int sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE);
                if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) {
                    long value = cursor.getLong(sizeIdx);
                    if (value >= 0L) {
                        sizeBytes = value;
                    }
                }
            }
        } catch (RuntimeException ignored) {
        }

        if (sizeBytes == null) {
            try (AssetFileDescriptor afd = resolver.openAssetFileDescriptor(uri, "r")) {
                if (afd != null && afd.getLength() >= 0L) {
                    sizeBytes = afd.getLength();
                }
            } catch (IOException | RuntimeException ignored) {
            }
        }

        if (displayName == null || displayName.trim().isEmpty()) {
            String segment = uri.getLastPathSegment();
            if (segment != null && !segment.trim().isEmpty()) {
                int colon = segment.lastIndexOf(':');
                int slash = segment.lastIndexOf('/');
                int cut = Math.max(colon, slash);
                displayName = cut >= 0 && cut + 1 < segment.length()
                    ? segment.substring(cut + 1)
                    : segment;
            } else {
                displayName = "photo.jpg";
            }
        }

        return new PhotoInput(uri.toString(), displayName, sizeBytes);
    }
}
