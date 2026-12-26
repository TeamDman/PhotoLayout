package ca.teamdman.photolayout.core;

/**
 * Platform adapter that loads two input photos, stitches them into a 1200x1800
 * JPEG, and writes the result under outputFilename.
 */
@FunctionalInterface
public interface PairStitcher {
    WrittenOutput stitchPair(PhotoInput top, PhotoInput bottom, String outputFilename) throws Exception;
}
