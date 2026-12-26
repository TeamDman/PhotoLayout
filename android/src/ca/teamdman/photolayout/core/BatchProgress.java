package ca.teamdman.photolayout.core;

import java.util.List;
import java.util.Locale;

/**
 * Byte-weighted batch progress, throughput, ETA, and summary formatting
 * matching PhotoLayout desktop.
 */
public final class BatchProgress {
    public static final class Estimate {
        public final double bytesPerSecond;
        public final long remainingSeconds;

        public Estimate(double bytesPerSecond, long remainingSeconds) {
            this.bytesPerSecond = bytesPerSecond;
            this.remainingSeconds = remainingSeconds;
        }
    }

    public static final class Snapshot {
        public final int pairsDone;
        public final int totalPairs;
        public final boolean hasBytes;
        public final long bytesDone;
        public final long bytesTotal;
        public final long sampleElapsedNanos;

        public Snapshot(
            int pairsDone,
            int totalPairs,
            boolean hasBytes,
            long bytesDone,
            long bytesTotal,
            long sampleElapsedNanos
        ) {
            this.pairsDone = pairsDone;
            this.totalPairs = totalPairs;
            this.hasBytes = hasBytes;
            this.bytesDone = bytesDone;
            this.bytesTotal = bytesTotal;
            this.sampleElapsedNanos = sampleElapsedNanos;
        }

        public float fraction() {
            if (!hasBytes) {
                return totalPairs == 0 ? 0f : (float) pairsDone / totalPairs;
            }
            if (bytesTotal == 0L) {
                return 0f;
            }
            return (float) ((double) bytesDone / bytesTotal);
        }

        public Estimate estimate() {
            return BatchProgress.estimate(hasBytes, bytesDone, bytesTotal, sampleElapsedNanos);
        }

        public String primaryText() {
            if (!hasBytes) {
                return pairsDone + " of " + totalPairs + " pairs processed. Input sizes unavailable.";
            }
            return formatSize(bytesDone) + " of " + formatSize(bytesTotal) + " processed";
        }

        public String detailText() {
            if (!hasBytes) {
                return "";
            }
            long remaining = Math.max(0L, bytesTotal - bytesDone);
            Estimate est = estimate();
            if (est == null) {
                return formatSize(remaining) + " remaining · Estimating throughput and ETA…";
            }
            return formatSize(remaining)
                + " remaining · "
                + formatSize(est.bytesPerSecond)
                + "/s average · ETA "
                + formatDuration(est.remainingSeconds);
        }
    }

    private final int totalPairs;
    private final long[] pairSizes;
    private final boolean hasBytes;
    private final long bytesTotal;
    private final long startedNanos;

    private int pairsDone;
    private long bytesDone;
    private long sampleElapsedNanos;

    public BatchProgress(int totalPairs, long[] pairSizes, long startedNanos) {
        this.totalPairs = totalPairs;
        this.pairSizes = pairSizes;
        this.startedNanos = startedNanos;
        Long total = sumPairSizes(pairSizes);
        this.hasBytes = total != null;
        this.bytesTotal = total != null ? total : 0L;
    }

    public static long[] pairSizesFromInputs(List<PhotoInput> inputs) {
        int pairCount = inputs.size() / 2;
        long[] sizes = new long[pairCount];
        for (int i = 0; i < pairCount; i++) {
            Long first = inputs.get(i * 2).sizeBytes();
            Long second = inputs.get(i * 2 + 1).sizeBytes();
            if (first == null || second == null || first < 0 || second < 0) {
                return null;
            }
            if (Long.MAX_VALUE - first < second) {
                return null;
            }
            sizes[i] = first + second;
        }
        return sizes;
    }

    private static Long sumPairSizes(long[] sizes) {
        if (sizes == null) {
            return null;
        }
        long total = 0L;
        for (long size : sizes) {
            if (size < 0 || Long.MAX_VALUE - total < size) {
                return null;
            }
            total += size;
        }
        return total;
    }

    public synchronized Snapshot completePair(int index, long nowNanos) {
        pairsDone++;
        sampleElapsedNanos = Math.max(0L, nowNanos - startedNanos);
        if (hasBytes && pairSizes != null) {
            bytesDone += pairSizes[index];
        }
        return snapshotLocked();
    }

    public synchronized Snapshot snapshot() {
        return snapshotLocked();
    }

    private Snapshot snapshotLocked() {
        return new Snapshot(
            pairsDone,
            totalPairs,
            hasBytes,
            bytesDone,
            bytesTotal,
            sampleElapsedNanos
        );
    }

    public synchronized Estimate estimateForElapsedNanos(long elapsedNanos) {
        return estimate(hasBytes, bytesDone, bytesTotal, elapsedNanos);
    }

    public static Estimate estimate(
        boolean hasBytes,
        long bytesDone,
        long bytesTotal,
        long elapsedNanos
    ) {
        if (!hasBytes || bytesDone <= 0L || elapsedNanos <= 0L) {
            return null;
        }
        double elapsedSeconds = elapsedNanos / 1_000_000_000.0;
        double rate = bytesDone / elapsedSeconds;
        long remainingBytes = Math.max(0L, bytesTotal - bytesDone);
        long remainingSeconds = (long) Math.ceil(remainingBytes / rate);
        return new Estimate(rate, remainingSeconds);
    }

    public synchronized String summary(long elapsedNanos, boolean hadFailures) {
        String action = hadFailures ? "Attempted" : "Processed";
        int photos = pairsDone * 2;
        String elapsed = formatDuration(Math.max(0L, elapsedNanos / 1_000_000_000L));
        if (hasBytes) {
            return action + " " + photos + " photos (" + formatSize(bytesDone) + ") in " + elapsed + ".";
        }
        return action + " " + photos + " photos in " + elapsed + ". Input size unavailable.";
    }

    public static String formatSize(double bytes) {
        String[] units = {"B", "KB", "MB", "GB", "TB", "PB", "EB"};
        int unit = 0;
        double scaled = bytes;
        while (scaled >= 1000.0 && unit < units.length - 1) {
            scaled /= 1000.0;
            unit++;
        }
        if (unit == 0) {
            return String.format(Locale.US, "%.0f B", scaled);
        }
        return String.format(Locale.US, "%.1f %s", scaled, units[unit]);
    }

    public static String formatDuration(long seconds) {
        if (seconds < 60L) {
            return seconds + "s";
        }
        if (seconds < 3600L) {
            return (seconds / 60L) + "m " + (seconds % 60L) + "s";
        }
        if (seconds < 86400L) {
            return (seconds / 3600L) + "h " + ((seconds / 60L) % 60L) + "m";
        }
        return (seconds / 86400L) + "d " + ((seconds / 3600L) % 24L) + "h";
    }
}
