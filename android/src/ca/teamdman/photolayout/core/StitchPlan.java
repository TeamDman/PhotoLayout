package ca.teamdman.photolayout.core;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Planned pairs with deterministic, collision-free output filenames allocated
 * in input order before parallel processing begins.
 */
public final class StitchPlan {
    public static final class PairJob {
        public final int index;
        public final PhotoInput top;
        public final PhotoInput bottom;
        public final String outputFilename;
        public final String filenameError;

        public PairJob(
            int index,
            PhotoInput top,
            PhotoInput bottom,
            String outputFilename,
            String filenameError
        ) {
            this.index = index;
            this.top = top;
            this.bottom = bottom;
            this.outputFilename = outputFilename;
            this.filenameError = filenameError;
        }

        public String describeError(String reason) {
            return top.displayName() + " + " + bottom.displayName() + ": " + reason;
        }
    }

    private final List<PhotoInput> inputs;
    private final List<PairJob> jobs;
    private final PhotoInput unpaired;

    private StitchPlan(List<PhotoInput> inputs, List<PairJob> jobs, PhotoInput unpaired) {
        this.inputs = Collections.unmodifiableList(new ArrayList<>(inputs));
        this.jobs = Collections.unmodifiableList(jobs);
        this.unpaired = unpaired;
    }

    public static StitchPlan create(List<PhotoInput> inputs, FilenameSeparator separator) {
        if (inputs == null || inputs.size() < 2) {
            throw new IllegalArgumentException("Add at least two images");
        }
        if (separator == null) {
            throw new IllegalArgumentException("Separator must not be null");
        }
        int pairCount = inputs.size() / 2;
        PhotoInput unpaired = (inputs.size() % 2 == 1) ? inputs.get(inputs.size() - 1) : null;

        OutputNames names = new OutputNames(true);
        String[] baseFilenames = new String[pairCount];
        String[] errors = new String[pairCount];

        for (int i = 0; i < pairCount; i++) {
            PhotoInput top = inputs.get(i * 2);
            PhotoInput bottom = inputs.get(i * 2 + 1);
            String topStem = top.stem();
            String bottomStem = bottom.stem();
            if (topStem == null) {
                errors[i] = "Missing first filename";
            } else if (bottomStem == null) {
                errors[i] = "Missing second filename";
            } else {
                String filename = topStem + separator.value() + bottomStem + ".jpg";
                baseFilenames[i] = filename;
                names.reserve(filename);
            }
        }

        List<PairJob> jobs = new ArrayList<>(pairCount);
        for (int i = 0; i < pairCount; i++) {
            PhotoInput top = inputs.get(i * 2);
            PhotoInput bottom = inputs.get(i * 2 + 1);
            String assigned = baseFilenames[i] != null ? names.assign(baseFilenames[i]) : null;
            jobs.add(new PairJob(i, top, bottom, assigned, errors[i]));
        }
        return new StitchPlan(inputs, jobs, unpaired);
    }

    public List<PhotoInput> inputs() {
        return inputs;
    }

    public List<PairJob> jobs() {
        return jobs;
    }

    public PhotoInput unpaired() {
        return unpaired;
    }
}
