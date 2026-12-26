package ca.teamdman.photolayout.core;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.AffineTransform;
import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.ImageOutputStream;

/**
 * End-to-end host JVM image stitching test mirroring Rust's tests/stitch_cli.rs
 * and verifying the repository's example images when present.
 */
public final class EndToEndStitchTest {
    public static void main(String[] args) throws Exception {
        testPortraitAndLandscapePixelParity();
        testParallelSameNamedInputsCollisionOrder();
        testRealExamplePhotosIfPresent();
        System.out.println("EndToEndStitchTest passed.");
    }

    private static void testPortraitAndLandscapePixelParity() throws Exception {
        Path tempDir = Files.createTempDirectory("photolayout-e2e-");
        try {
            // Mirror tests/stitch_cli.rs: 30x40 portrait (top red, bottom green) + 40x30 blue landscape
            BufferedImage portrait = new BufferedImage(30, 40, BufferedImage.TYPE_INT_RGB);
            for (int y = 0; y < 40; y++) {
                int rgb = y < 20 ? new Color(240, 0, 0).getRGB() : new Color(0, 240, 0).getRGB();
                for (int x = 0; x < 30; x++) {
                    portrait.setRGB(x, y, rgb);
                }
            }
            Path topPath = tempDir.resolve("portrait.png");
            ImageIO.write(portrait, "png", topPath.toFile());

            BufferedImage landscape = new BufferedImage(40, 30, BufferedImage.TYPE_INT_RGB);
            for (int y = 0; y < 30; y++) {
                for (int x = 0; x < 40; x++) {
                    landscape.setRGB(x, y, new Color(0, 0, 240).getRGB());
                }
            }
            Path bottomPath = tempDir.resolve("landscape.png");
            ImageIO.write(landscape, "png", bottomPath.toFile());

            Path extraPath = tempDir.resolve("extra.png");
            Files.write(extraPath, new byte[0]);

            List<PhotoInput> inputs = List.of(
                new PhotoInput(topPath.toString(), "portrait.png", Files.size(topPath)),
                new PhotoInput(bottomPath.toString(), "landscape.png", Files.size(bottomPath)),
                new PhotoInput(extraPath.toString(), "extra.png", 0L)
            );
            StitchPlan plan = StitchPlan.create(inputs, FilenameSeparator.DEFAULT);
            Path runDir = tempDir.resolve("1");
            Files.createDirectory(runDir);

            StitchReport report = BatchExecutor.execute(
                plan,
                runDir.toString(),
                runDir.toString(),
                awtStitcher(runDir),
                2,
                null
            );

            assertTrue(report.failures().isEmpty(), "no failures: " + report.failures());
            assertTrue(report.written().size() == 1, "1 written jpeg");
            assertTrue(report.unpaired() != null && "extra.png".equals(report.unpaired().displayName()), "unpaired tracked");
            assertTrue("portrait+landscape.jpg".equals(report.written().get(0).filename()), "output filename");

            BufferedImage out = ImageIO.read(new File(report.written().get(0).handle()));
            assertTrue(out.getWidth() == 1200 && out.getHeight() == 1800, "1200x1800 dimensions");

            // Exact pixel checks from Rust tests/stitch_cli.rs lines 46-48:
            // (100, 400) -> GREEN > 220 (old bottom rotated CW to left)
            Color leftTop = new Color(out.getRGB(100, 400));
            assertTrue(leftTop.getGreen() > 220, "left side of top panel should be green, got " + leftTop);
            // (1100, 400) -> RED > 220 (old top rotated CW to right)
            Color rightTop = new Color(out.getRGB(1100, 400));
            assertTrue(rightTop.getRed() > 220, "right side of top panel should be red, got " + rightTop);
            // (600, 1300) -> BLUE > 220 (bottom landscape)
            Color bottomCenter = new Color(out.getRGB(600, 1300));
            assertTrue(bottomCenter.getBlue() > 220, "bottom panel should be blue, got " + bottomCenter);
        } finally {
            deleteRecursive(tempDir);
        }
    }

    private static void testParallelSameNamedInputsCollisionOrder() throws Exception {
        Path tempDir = Files.createTempDirectory("photolayout-collide-");
        try {
            List<PhotoInput> inputs = new ArrayList<>();
            for (int i = 0; i < 4; i++) {
                Path folder = tempDir.resolve("source-" + i);
                Files.createDirectory(folder);
                Path file = folder.resolve("image.png");
                BufferedImage img = new BufferedImage(4, 3, BufferedImage.TYPE_INT_RGB);
                Color c = i < 2 ? new Color(240, 0, 0) : new Color(0, 0, 240);
                for (int y = 0; y < 3; y++) {
                    for (int x = 0; x < 4; x++) {
                        img.setRGB(x, y, c.getRGB());
                    }
                }
                ImageIO.write(img, "png", file.toFile());
                inputs.add(new PhotoInput(file.toString(), "image.png", Files.size(file)));
            }

            StitchPlan plan = StitchPlan.create(inputs, FilenameSeparator.DEFAULT);
            Path runDir = tempDir.resolve("1");
            Files.createDirectory(runDir);

            StitchReport report = BatchExecutor.execute(
                plan,
                runDir.toString(),
                runDir.toString(),
                awtStitcher(runDir),
                4,
                null
            );

            assertTrue(report.failures().isEmpty(), "no failures");
            assertTrue(report.written().size() == 2, "2 written jpegs");
            assertTrue("image+image.jpg".equals(report.written().get(0).filename()), "first name");
            assertTrue("image+image_1.jpg".equals(report.written().get(1).filename()), "second name");

            BufferedImage first = ImageIO.read(new File(report.written().get(0).handle()));
            BufferedImage second = ImageIO.read(new File(report.written().get(1).handle()));
            assertTrue(new Color(first.getRGB(600, 450)).getRed() > 220, "first jpeg is red");
            assertTrue(new Color(second.getRGB(600, 450)).getBlue() > 220, "second jpeg is blue");
        } finally {
            deleteRecursive(tempDir);
        }
    }

    private static void testRealExamplePhotosIfPresent() throws Exception {
        Path exampleDir = null;
        for (Path candidate : List.of(Path.of("..", "example"), Path.of("example"))) {
            if (Files.isDirectory(candidate)) {
                exampleDir = candidate;
                break;
            }
        }
        if (exampleDir == null) {
            return;
        }
        List<PhotoInput> inputs = new ArrayList<>();
        try (var stream = Files.list(exampleDir)) {
            List<Path> sorted = stream
                .filter(Files::isRegularFile)
                .sorted()
                .collect(java.util.stream.Collectors.toList());
            for (Path p : sorted) {
                inputs.add(new PhotoInput(p.toString(), p.getFileName().toString(), Files.size(p)));
            }
        }
        assertTrue(inputs.size() == 6, "expected 6 example photos");

        Path tempDir = Files.createTempDirectory("photolayout-examples-");
        try {
            StitchPlan plan = StitchPlan.create(inputs, FilenameSeparator.DEFAULT);
            StitchReport report = BatchExecutor.execute(
                plan,
                tempDir.toString(),
                tempDir.toString(),
                awtStitcher(tempDir),
                3,
                null
            );
            assertTrue(report.failures().isEmpty(), "example stitch failures: " + report.failures());
            assertTrue(report.written().size() == 3, "3 pairs written");
            for (WrittenOutput item : report.written()) {
                BufferedImage img = ImageIO.read(new File(item.handle()));
                assertTrue(img.getWidth() == 1200 && img.getHeight() == 1800, "1200x1800 for " + item.filename());
            }
        } finally {
            deleteRecursive(tempDir);
        }
    }

    private static PairStitcher awtStitcher(Path runDir) {
        return (top, bottom, outputFilename) -> {
            BufferedImage topImg = ImageIO.read(new File(top.id()));
            BufferedImage bottomImg = ImageIO.read(new File(bottom.id()));
            if (topImg == null) {
                throw new IllegalArgumentException("Could not decode " + top.displayName());
            }
            if (bottomImg == null) {
                throw new IllegalArgumentException("Could not decode " + bottom.displayName());
            }
            BufferedImage canvas = new BufferedImage(
                PanelTransform.CANVAS_WIDTH,
                PanelTransform.CANVAS_HEIGHT,
                BufferedImage.TYPE_INT_RGB
            );
            Graphics2D g = canvas.createGraphics();
            try {
                g.setColor(Color.BLACK);
                g.fillRect(0, 0, PanelTransform.CANVAS_WIDTH, PanelTransform.CANVAS_HEIGHT);
                g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
                drawPanel(g, topImg, 0);
                drawPanel(g, bottomImg, PanelTransform.PANEL_HEIGHT);
            } finally {
                g.dispose();
            }
            Path output = runDir.resolve(outputFilename);
            ImageWriter writer = ImageIO.getImageWritersByFormatName("jpeg").next();
            try (ImageOutputStream ios = ImageIO.createImageOutputStream(output.toFile())) {
                writer.setOutput(ios);
                ImageWriteParam param = writer.getDefaultWriteParam();
                param.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
                param.setCompressionQuality(PanelTransform.JPEG_QUALITY / 100.0f);
                writer.write(null, new IIOImage(canvas, null, null), param);
            } finally {
                writer.dispose();
            }
            return new WrittenOutput(outputFilename, output.toString());
        };
    }

    private static void drawPanel(Graphics2D g, BufferedImage src, int panelTopY) {
        PanelTransform tx = PanelTransform.forSource(src.getWidth(), src.getHeight());
        Graphics2D panelG = (Graphics2D) g.create();
        try {
            panelG.clipRect(0, panelTopY, PanelTransform.PANEL_WIDTH, PanelTransform.PANEL_HEIGHT);
            AffineTransform at = new AffineTransform();
            at.translate(PanelTransform.PANEL_WIDTH / 2.0, panelTopY + PanelTransform.PANEL_HEIGHT / 2.0);
            at.scale(tx.scale(), tx.scale());
            if (tx.rotateClockwise()) {
                at.rotate(Math.PI / 2.0);
            }
            at.translate(-src.getWidth() / 2.0, -src.getHeight() / 2.0);
            panelG.drawImage(src, at, null);
        } finally {
            panelG.dispose();
        }
    }

    private static void deleteRecursive(Path dir) {
        try (var walk = Files.walk(dir)) {
            walk.sorted((a, b) -> b.compareTo(a)).forEach(path -> {
                try {
                    Files.deleteIfExists(path);
                } catch (Exception ignored) {
                }
            });
        } catch (Exception ignored) {
        }
    }

    private static void assertTrue(boolean cond, String msg) {
        if (!cond) {
            throw new AssertionError("Assertion failed: " + msg);
        }
    }
}
