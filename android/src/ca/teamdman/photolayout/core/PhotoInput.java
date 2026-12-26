package ca.teamdman.photolayout.core;

import java.util.Objects;

/**
 * Immutable input photo entry selected by the user.
 */
public final class PhotoInput {
    private final String id;
    private final String displayName;
    private final Long sizeBytes;

    public PhotoInput(String id, String displayName, Long sizeBytes) {
        if (id == null || id.isEmpty()) {
            throw new IllegalArgumentException("Photo input ID must not be empty");
        }
        this.id = id;
        this.displayName = displayName != null && !displayName.isEmpty() ? displayName : id;
        this.sizeBytes = (sizeBytes != null && sizeBytes >= 0L) ? sizeBytes : null;
    }

    public String id() {
        return id;
    }

    public String displayName() {
        return displayName;
    }

    public Long sizeBytes() {
        return sizeBytes;
    }

    public String stem() {
        return FileStem.extract(displayName);
    }

    @Override
    public boolean equals(Object obj) {
        return obj instanceof PhotoInput && id.equals(((PhotoInput) obj).id);
    }

    @Override
    public int hashCode() {
        return Objects.hashCode(id);
    }
}
