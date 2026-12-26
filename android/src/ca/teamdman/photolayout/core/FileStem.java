package ca.teamdman.photolayout.core;

/**
 * Extracts filename stems matching Rust's Path::file_stem semantics.
 */
public final class FileStem {
    private FileStem() {
    }

    public static String extract(String displayName) {
        if (displayName == null) {
            return null;
        }
        String name = stripDirectoryPrefix(displayName).trim();
        if (name.isEmpty() || ".".equals(name) || "..".equals(name)) {
            return null;
        }
        int lastDot = name.lastIndexOf('.');
        String stem;
        if (lastDot <= 0) {
            stem = name;
        } else {
            stem = name.substring(0, lastDot);
        }
        String sanitized = sanitizeForFilename(stem);
        return sanitized.isEmpty() ? null : sanitized;
    }

    private static String stripDirectoryPrefix(String value) {
        int slash = Math.max(value.lastIndexOf('/'), value.lastIndexOf('\\'));
        return slash >= 0 ? value.substring(slash + 1) : value;
    }

    private static String sanitizeForFilename(String stem) {
        StringBuilder out = new StringBuilder(stem.length());
        for (int i = 0; i < stem.length(); i++) {
            char ch = stem.charAt(i);
            if ("/\\<>:\"|?*".indexOf(ch) >= 0 || Character.isISOControl(ch)) {
                out.append('_');
            } else {
                out.append(ch);
            }
        }
        return out.toString();
    }
}
