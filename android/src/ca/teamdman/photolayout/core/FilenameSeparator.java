package ca.teamdman.photolayout.core;

/**
 * Validated separator inserted between paired input file stems.
 */
public final class FilenameSeparator {
    public static final FilenameSeparator DEFAULT = parse("+");

    private static final String FORBIDDEN = "/\\<>:\"|?*";

    private final String value;

    private FilenameSeparator(String value) {
        this.value = value;
    }

    public static FilenameSeparator parse(String raw) {
        if (raw == null) {
            throw new IllegalArgumentException("Separator must not be null");
        }
        for (int i = 0; i < raw.length(); i++) {
            char ch = raw.charAt(i);
            if (FORBIDDEN.indexOf(ch) >= 0 || Character.isISOControl(ch)) {
                throw new IllegalArgumentException(
                    "The separator contains a character that cannot be used in a filename"
                );
            }
        }
        return new FilenameSeparator(raw);
    }

    public String value() {
        return value;
    }

    @Override
    public String toString() {
        return value;
    }

    @Override
    public boolean equals(Object obj) {
        return obj instanceof FilenameSeparator && value.equals(((FilenameSeparator) obj).value);
    }

    @Override
    public int hashCode() {
        return value.hashCode();
    }
}
