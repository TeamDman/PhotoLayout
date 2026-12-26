package ca.teamdman.photolayout.android;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.UriPermission;
import android.net.Uri;
import ca.teamdman.photolayout.core.FilenameSeparator;
import java.util.List;

/**
 * Remembers the user's output folder, last input picker location, and filename
 * separator between launches.
 */
public final class PickerPreferences {
    private static final String PREFS_NAME = "photolayout_preferences";
    private static final String KEY_OUTPUT_TREE_URI = "output_tree_uri";
    private static final String KEY_OUTPUT_TREE_LABEL = "output_tree_label";
    private static final String KEY_LAST_INPUT_URI = "last_input_uri";
    private static final String KEY_SEPARATOR = "separator";

    private final SharedPreferences prefs;

    public PickerPreferences(Context context) {
        this.prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }

    public OutputDestination loadOutputDestination(Context context) {
        String uriText = prefs.getString(KEY_OUTPUT_TREE_URI, null);
        if (uriText == null || uriText.isEmpty()) {
            return new MediaStoreDestination();
        }
        Uri treeUri = Uri.parse(uriText);
        if (!hasPersistedWritePermission(context, treeUri)) {
            clearCustomOutputFolder();
            return new MediaStoreDestination();
        }
        String label = prefs.getString(KEY_OUTPUT_TREE_LABEL, null);
        return new SafTreeDestination(treeUri, label);
    }

    public void saveCustomOutputFolder(Uri treeUri, String label) {
        prefs.edit()
            .putString(KEY_OUTPUT_TREE_URI, treeUri.toString())
            .putString(KEY_OUTPUT_TREE_LABEL, label)
            .apply();
    }

    public void clearCustomOutputFolder() {
        prefs.edit()
            .remove(KEY_OUTPUT_TREE_URI)
            .remove(KEY_OUTPUT_TREE_LABEL)
            .apply();
    }

    public Uri loadLastInputUri() {
        String uriText = prefs.getString(KEY_LAST_INPUT_URI, null);
        return uriText != null && !uriText.isEmpty() ? Uri.parse(uriText) : null;
    }

    public void saveLastInputUri(Uri uri) {
        if (uri != null) {
            prefs.edit().putString(KEY_LAST_INPUT_URI, uri.toString()).apply();
        }
    }

    public String loadSeparator() {
        return prefs.getString(KEY_SEPARATOR, FilenameSeparator.DEFAULT.value());
    }

    public void saveSeparator(String value) {
        prefs.edit().putString(KEY_SEPARATOR, value != null ? value : "+").apply();
    }

    private static boolean hasPersistedWritePermission(Context context, Uri treeUri) {
        List<UriPermission> permissions = context.getContentResolver().getPersistedUriPermissions();
        for (UriPermission perm : permissions) {
            if (treeUri.equals(perm.getUri()) && perm.isReadPermission() && perm.isWritePermission()) {
                return true;
            }
        }
        return false;
    }
}
