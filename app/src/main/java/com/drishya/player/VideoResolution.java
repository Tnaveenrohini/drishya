package com.drishya.player;

/** Video labels based on measured dimensions, not the file name or display size. */
public final class VideoResolution {
    private VideoResolution() {}

    public static String label(int width, int height) {
        if (width <= 0 || height <= 0) return null;
        int shortEdge = Math.min(width, height);
        int longEdge = Math.max(width, height);
        // Normalize orientation. Cinema crops retain the original width while removing
        // letterboxed rows. Only infer a tier from established widths and a plausible
        // widescreen crop; show exact dimensions for other nonstandard frames.
        boolean wideCrop = longEdge * 9L > shortEdge * 16L && longEdge <= shortEdge * 3L;
        if (near(shortEdge, 4320) || (wideCrop && near(longEdge, 7680))) return "8K";
        if (near(shortEdge, 2160) || (wideCrop && (near(longEdge, 3840) || near(longEdge, 4096)))) return "4K";
        if (near(shortEdge, 1440) || (wideCrop && near(longEdge, 2560))) return "1440p";
        if (near(shortEdge, 1080) || (wideCrop && (near(longEdge, 1920) || near(longEdge, 2048)))) return "1080p";
        if (near(shortEdge, 720) || (wideCrop && near(longEdge, 1280))) return "720p";
        if (near(shortEdge, 576)) return "576p";
        if (near(shortEdge, 480)) return "480p";
        if (near(shortEdge, 360)) return "360p";
        if (near(shortEdge, 240)) return "240p";
        return width + " × " + height;
    }

    // Some encoders pad a stream to the next multiple of 16 pixels.
    private static boolean near(int actual, int nominal) {
        return actual == nominal || actual == (nominal + 15) / 16 * 16;
    }
}
