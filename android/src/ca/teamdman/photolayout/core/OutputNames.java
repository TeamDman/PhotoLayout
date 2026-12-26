package ca.teamdman.photolayout.core;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Allocates unique JPEG output filenames in input order without collisions.
 */
public final class OutputNames {
    private final Set<String> reserved = new HashSet<>();
    private final Map<String, Long> nextSuffix = new HashMap<>();
    private final boolean caseInsensitive;

    public OutputNames() {
        this(true);
    }

    public OutputNames(boolean caseInsensitive) {
        this.caseInsensitive = caseInsensitive;
    }

    public void reserve(String name) {
        reserved.add(key(name));
    }

    public String assign(String name) {
        String lookupKey = key(name);
        long suffix = nextSuffix.getOrDefault(lookupKey, 0L);
        if (suffix == 0L) {
            nextSuffix.put(lookupKey, 1L);
            reserved.add(lookupKey);
            return name;
        }
        String stem = FileStem.extract(name);
        if (stem == null) {
            throw new IllegalStateException("JPEG filename has no stem: " + name);
        }
        while (true) {
            String candidate = stem + "_" + suffix + ".jpg";
            suffix++;
            if (reserved.add(key(candidate))) {
                nextSuffix.put(lookupKey, suffix);
                return candidate;
            }
        }
    }

    private String key(String name) {
        return caseInsensitive ? name.toUpperCase(Locale.ROOT) : name;
    }
}
