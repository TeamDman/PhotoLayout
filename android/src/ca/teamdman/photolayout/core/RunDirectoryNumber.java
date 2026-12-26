package ca.teamdman.photolayout.core;

/**
 * Computes sequential numbered run folder names (1, 2, 3, ...).
 */
public final class RunDirectoryNumber {
    private RunDirectoryNumber() {
    }

    public static long nextFromExistingNames(Iterable<String> existingNames) {
        long highest = 0L;
        for (String name : existingNames) {
            Long parsed = parseUnsignedRunNumber(name);
            if (parsed != null && Long.compareUnsigned(parsed, highest) > 0) {
                highest = parsed;
            }
        }
        if (highest == Long.MAX_VALUE) {
            throw new IllegalStateException("No run numbers remain");
        }
        return highest + 1L;
    }

    public static Long parseUnsignedRunNumber(String name) {
        if (name == null || name.isEmpty()) {
            return null;
        }
        for (int i = 0; i < name.length(); i++) {
            char ch = name.charAt(i);
            if (ch < '0' || ch > '9') {
                return null;
            }
        }
        try {
            return Long.parseLong(name);
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    public static String extractFirstSubdirAfterPrefix(String relativePath, String prefix) {
        if (relativePath == null || prefix == null) {
            return null;
        }
        String normalizedPath = relativePath.replace('\\', '/');
        String normalizedPrefix = prefix.replace('\\', '/');
        if (!normalizedPrefix.endsWith("/")) {
            normalizedPrefix = normalizedPrefix + "/";
        }
        if (!normalizedPath.regionMatches(true, 0, normalizedPrefix, 0, normalizedPrefix.length())) {
            return null;
        }
        String remainder = normalizedPath.substring(normalizedPrefix.length());
        if (remainder.isEmpty()) {
            return null;
        }
        int slash = remainder.indexOf('/');
        return slash >= 0 ? remainder.substring(0, slash) : remainder;
    }
}
