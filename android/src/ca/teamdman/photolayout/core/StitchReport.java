package ca.teamdman.photolayout.core;

import java.util.Collections;
import java.util.List;

/**
 * Result of executing a PhotoLayout stitching batch.
 */
public final class StitchReport {
    private final String outputFolderLabel;
    private final String outputFolderHandle;
    private final List<WrittenOutput> written;
    private final List<String> failures;
    private final PhotoInput unpaired;
    private final String summary;

    public StitchReport(
        String outputFolderLabel,
        String outputFolderHandle,
        List<WrittenOutput> written,
        List<String> failures,
        PhotoInput unpaired,
        String summary
    ) {
        this.outputFolderLabel = outputFolderLabel;
        this.outputFolderHandle = outputFolderHandle;
        this.written = Collections.unmodifiableList(written);
        this.failures = Collections.unmodifiableList(failures);
        this.unpaired = unpaired;
        this.summary = summary;
    }

    public String outputFolderLabel() {
        return outputFolderLabel;
    }

    public String outputFolderHandle() {
        return outputFolderHandle;
    }

    public List<WrittenOutput> written() {
        return written;
    }

    public List<String> failures() {
        return failures;
    }

    public PhotoInput unpaired() {
        return unpaired;
    }

    public String summary() {
        return summary;
    }
}
