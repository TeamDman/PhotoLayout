package ca.teamdman.photolayout.core;

public final class CoreContractTest {
    public static void main(String[] args) {
        testFilenameSeparator();
        testFileStem();
        testOutputNamesCollisions();
        testRunDirectoryNumber();
        testPanelTransformGeometry();
        testBatchProgress();
        testPhotoListState();
        System.out.println("CoreContractTest passed.");
    }

    private static void testFilenameSeparator() {
        assertEq("+", FilenameSeparator.DEFAULT.value(), "default separator");
        assertEq("_", FilenameSeparator.parse("_").value(), "underscore separator");
        assertEq("", FilenameSeparator.parse("").value(), "empty separator allowed");
        assertEq(" - ", FilenameSeparator.parse(" - ").value(), "spaces allowed");

        String[] invalid = {"/", "\\", "<", ">", ":", "\"", "|", "?", "*", "\n", "\0", "a/b"};
        for (String bad : invalid) {
            boolean threw = false;
            try {
                FilenameSeparator.parse(bad);
            } catch (IllegalArgumentException expected) {
                threw = true;
            }
            assertTrue(threw, "separator should be rejected: " + bad);
        }
    }

    private static void testFileStem() {
        assertEq("photo", FileStem.extract("photo.jpg"), "simple jpg");
        assertEq("a.b", FileStem.extract("a.b.png"), "multi-dot png");
        assertEq(".hidden", FileStem.extract(".hidden"), "dotfile without ext");
        assertEq(".hidden", FileStem.extract(".hidden.jpg"), "dotfile with ext");
        assertEq("plain", FileStem.extract("plain"), "no extension");
        assertEq("photo", FileStem.extract("folder/photo.jpeg"), "strip path");
        assertTrue(FileStem.extract("") == null, "empty stem");
        assertTrue(FileStem.extract(".") == null, "dot stem");
        assertTrue(FileStem.extract("..") == null, "dotdot stem");
    }

    private static void testOutputNamesCollisions() {
        OutputNames names = new OutputNames(true);
        names.reserve("a+b.jpg");
        names.reserve("a+b_1.jpg");
        names.reserve("A+B.jpg");

        assertEq("a+b.jpg", names.assign("a+b.jpg"), "first keeps base");
        assertEq("a+b_1.jpg", names.assign("a+b_1.jpg"), "reserved explicit _1 kept");
        // Third collides with A+B.jpg and skips already-reserved a+b_1.jpg -> gets _2
        assertEq("A+B_2.jpg", names.assign("A+B.jpg"), "case-insensitive collision skips _1");
    }

    private static void testRunDirectoryNumber() {
        assertEq(1L, RunDirectoryNumber.nextFromExistingNames(java.util.List.of()), "empty -> 1");
        assertEq(
            5L,
            RunDirectoryNumber.nextFromExistingNames(java.util.List.of("1", "4", "notes", "-9", "3a")),
            "highest numeric 4 -> 5"
        );
        assertEq(
            "4",
            RunDirectoryNumber.extractFirstSubdirAfterPrefix("Pictures/PhotoLayout/4/", "Pictures/PhotoLayout"),
            "extract mediastore run number"
        );
        assertEq(
            "12",
            RunDirectoryNumber.extractFirstSubdirAfterPrefix("Pictures/PhotoLayout/12/nested/", "Pictures/PhotoLayout/"),
            "extract nested run number"
        );
        assertTrue(
            RunDirectoryNumber.extractFirstSubdirAfterPrefix("Pictures/Other/4/", "Pictures/PhotoLayout") == null,
            "ignore other prefixes"
        );
    }

    private static void testPanelTransformGeometry() {
        // Portrait 30x40 (matches Rust tests/stitch_cli.rs)
        PanelTransform portrait = PanelTransform.forSource(30, 40);
        assertTrue(portrait.rotateClockwise(), "portrait rotates clockwise");
        assertEq(40, portrait.rotatedWidth(), "rotated width");
        assertEq(30, portrait.rotatedHeight(), "rotated height");
        assertClose(30.0, portrait.scale(), 1e-6, "exact 4:3 portrait scale");
        assertTrue(portrait.decodeTargetSize() == null, "small image not downsampled");

        // Top-center (15, 0) in portrait should rotate 90 deg CW to right edge (1200, 450)
        double[] mappedTop = portrait.mapPointToCanvas(15.0, 0.0, 0);
        assertClose(1200.0, mappedTop[0], 1e-6, "portrait top -> right X");
        assertClose(450.0, mappedTop[1], 1e-6, "portrait top -> center Y");

        // Bottom-center (15, 40) in portrait should rotate 90 deg CW to left edge (0, 450)
        double[] mappedBottom = portrait.mapPointToCanvas(15.0, 40.0, 0);
        assertClose(0.0, mappedBottom[0], 1e-6, "portrait bottom -> left X");
        assertClose(450.0, mappedBottom[1], 1e-6, "portrait bottom -> center Y");

        // Wide landscape 2048x1024 (2:1) on bottom panel (panelTopY = 900)
        PanelTransform wide = PanelTransform.forSource(2048, 1024);
        assertTrue(!wide.rotateClockwise(), "landscape does not rotate");
        assertClose(900.0 / 1024.0, wide.scale(), 1e-6, "fill height scale");
        double[] center = wide.mapPointToCanvas(1024.0, 512.0, 900);
        assertClose(600.0, center[0], 1e-6, "center X");
        assertClose(1350.0, center[1], 1e-6, "bottom panel center Y");

        // High-res phone photo 3000x4000 -> downsampled decode size should be 900x1200
        PanelTransform phonePortrait = PanelTransform.forSource(3000, 4000);
        int[] target = phonePortrait.decodeTargetSize();
        assertTrue(target != null, "high-res image downsampled");
        assertEq(900, target[0], "phone portrait target W");
        assertEq(1200, target[1], "phone portrait target H");
    }

    private static void testBatchProgress() {
        // Matches Rust batch_progress::tests::eta_weights_pairs_by_input_bytes
        long[] sizes = {5_000L, 45_000L, 50_000L};
        long t0 = 1_000_000_000L;
        BatchProgress progress = new BatchProgress(3, sizes, t0);
        assertTrue(progress.estimateForElapsedNanos(2_000_000_000L) == null, "no estimate before first pair");

        BatchProgress.Snapshot s1 = progress.completePair(0, t0 + 2_000_000_000L);
        assertEq(5_000L, s1.bytesDone, "bytesDone after pair 0");
        assertEq(100_000L, s1.bytesTotal, "bytesTotal");
        BatchProgress.Estimate est = s1.estimate();
        assertTrue(est != null, "estimate available");
        assertClose(2_500.0, est.bytesPerSecond, 1e-6, "rate");
        assertEq(38L, est.remainingSeconds, "eta");
        assertEq("2.5 KB", BatchProgress.formatSize(2_500.0), "formatSize");
        assertEq("1m 35s", BatchProgress.formatDuration(95L), "formatDuration");

        // Matches completion_summary_shows_photos_bytes_and_time
        long[] sixPairs = {5_000_000L, 5_000_000L, 5_000_000L, 5_000_000L, 5_000_000L, 5_000_000L};
        BatchProgress full = new BatchProgress(6, sixPairs, 0L);
        for (int i = 0; i < sixPairs.length; i++) {
            full.completePair(i, 90_000_000_000L);
        }
        assertEq(
            "Processed 12 photos (30.0 MB) in 1m 30s.",
            full.summary(90_000_000_000L, false),
            "summary wording"
        );

        // Matches byte_progress_accounts_for_out_of_order_completions
        BatchProgress ooo = new BatchProgress(3, sizes, 0L);
        BatchProgress.Snapshot a = ooo.completePair(2, 1_000_000_000L);
        assertEq(1, a.pairsDone, "pairsDone 1");
        assertEq(50_000L, a.bytesDone, "pair 2 bytes");
        BatchProgress.Snapshot b = ooo.completePair(0, 2_000_000_000L);
        assertEq(2, b.pairsDone, "pairsDone 2");
        assertEq(55_000L, b.bytesDone, "pair 2 + pair 0 bytes");
    }

    private static void testPhotoListState() {
        PhotoListState list = new PhotoListState();
        PhotoInput p1 = new PhotoInput("content://1", "a.jpg", 100L);
        PhotoInput p2 = new PhotoInput("content://2", "b.jpg", 200L);
        PhotoInput p3 = new PhotoInput("content://3", "c.jpg", 300L);

        PhotoListState.AddResult r1 = list.addAll(java.util.List.of(p1));
        assertEq(1, r1.addedCount, "added 1");
        assertEq(0, r1.skippedDuplicates, "0 skipped");
        assertTrue(list.isOddCount(), "1 is odd");

        PhotoListState.AddResult r2 = list.addAll(java.util.List.of(p1, p2, p2));
        assertEq(1, r2.addedCount, "added 1 distinct");
        assertEq(2, r2.skippedDuplicates, "skipped 2 duplicates");
        assertTrue(!list.isOddCount(), "2 is even");
        assertEq("1 top", PhotoListState.slotLabel(0), "slot 0");
        assertEq("1 bottom", PhotoListState.slotLabel(1), "slot 1");

        list.addAll(java.util.List.of(p3));
        assertTrue(list.moveUp(2), "move p3 up");
        assertEq("content://3", list.items().get(1).id(), "p3 moved to index 1");
        assertTrue(list.moveDown(0), "move p1 down");
        assertEq("content://1", list.items().get(1).id(), "p1 moved to index 1");
    }

    private static void assertTrue(boolean cond, String msg) {
        if (!cond) {
            throw new AssertionError("Assertion failed: " + msg);
        }
    }

    private static void assertEq(Object expected, Object actual, String msg) {
        if (!java.util.Objects.equals(expected, actual)) {
            throw new AssertionError(msg + ": expected <" + expected + "> but got <" + actual + ">");
        }
    }

    private static void assertClose(double expected, double actual, double eps, String msg) {
        if (Math.abs(expected - actual) > eps) {
            throw new AssertionError(msg + ": expected " + expected + " +/- " + eps + " but got " + actual);
        }
    }
}
