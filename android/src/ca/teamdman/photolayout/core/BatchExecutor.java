package ca.teamdman.photolayout.core;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/**
 * Runs a planned stitching batch in parallel while tracking byte-weighted
 * progress and preserving pair order in the resulting report.
 */
public final class BatchExecutor {
    @FunctionalInterface
    public interface ProgressListener {
        void onProgress(BatchProgress.Snapshot snapshot);
    }

    private BatchExecutor() {
    }

    public static StitchReport execute(
        StitchPlan plan,
        String outputFolderLabel,
        String outputFolderHandle,
        PairStitcher stitcher,
        int parallelism,
        ProgressListener listener
    ) {
        List<StitchPlan.PairJob> jobs = plan.jobs();
        int workerCount = Math.max(1, Math.min(parallelism, Math.max(1, jobs.size())));
        long startedNanos = System.nanoTime();
        long[] pairSizes = BatchProgress.pairSizesFromInputs(plan.inputs());
        BatchProgress progress = new BatchProgress(jobs.size(), pairSizes, startedNanos);
        if (listener != null) {
            listener.onProgress(progress.snapshot());
        }

        ExecutorService pool = Executors.newFixedThreadPool(workerCount);
        try {
            List<Future<PairOutcome>> futures = new ArrayList<>(jobs.size());
            for (final StitchPlan.PairJob job : jobs) {
                futures.add(pool.submit(new Callable<PairOutcome>() {
                    @Override
                    public PairOutcome call() {
                        PairOutcome outcome;
                        if (job.filenameError != null) {
                            outcome = PairOutcome.failure(job.describeError(job.filenameError));
                        } else {
                            try {
                                WrittenOutput written = stitcher.stitchPair(
                                    job.top,
                                    job.bottom,
                                    job.outputFilename
                                );
                                outcome = PairOutcome.success(written);
                            } catch (Exception error) {
                                String detail = error.getMessage();
                                if (detail == null || detail.isEmpty()) {
                                    detail = error.getClass().getSimpleName();
                                }
                                outcome = PairOutcome.failure(job.describeError(detail));
                            }
                        }
                        BatchProgress.Snapshot snap = progress.completePair(
                            job.index,
                            System.nanoTime()
                        );
                        if (listener != null) {
                            listener.onProgress(snap);
                        }
                        return outcome;
                    }
                }));
            }

            List<WrittenOutput> written = new ArrayList<>();
            List<String> failures = new ArrayList<>();
            for (int i = 0; i < futures.size(); i++) {
                try {
                    PairOutcome outcome = futures.get(i).get();
                    if (outcome.written != null) {
                        written.add(outcome.written);
                    } else {
                        failures.add(outcome.error);
                    }
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    failures.add(jobs.get(i).describeError("Interrupted while stitching"));
                } catch (ExecutionException exec) {
                    Throwable cause = exec.getCause() != null ? exec.getCause() : exec;
                    String detail = cause.getMessage() != null
                        ? cause.getMessage()
                        : cause.getClass().getSimpleName();
                    failures.add(jobs.get(i).describeError(detail));
                }
            }

            long elapsedNanos = Math.max(0L, System.nanoTime() - startedNanos);
            String summary = progress.summary(elapsedNanos, !failures.isEmpty());
            return new StitchReport(
                outputFolderLabel,
                outputFolderHandle,
                written,
                failures,
                plan.unpaired(),
                summary
            );
        } finally {
            pool.shutdownNow();
        }
    }

    private static final class PairOutcome {
        final WrittenOutput written;
        final String error;

        private PairOutcome(WrittenOutput written, String error) {
            this.written = written;
            this.error = error;
        }

        static PairOutcome success(WrittenOutput written) {
            return new PairOutcome(written, null);
        }

        static PairOutcome failure(String error) {
            return new PairOutcome(null, error);
        }
    }
}
