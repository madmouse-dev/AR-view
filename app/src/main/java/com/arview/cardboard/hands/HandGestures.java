package com.arview.cardboard.hands;

/**
 * Pinch, fist and menu gestures of one hand.
 *
 * Distances combine the picture with MediaPipe's metric 3D landmarks. The
 * picture alone reports a pinch whenever two fingers overlap from the camera's
 * point of view, and misses it when the palm is turned edge-on.
 */
final class HandGestures {
    // Ratios to the palm length (wrist to middle knuckle, about 9 cm).
    private static final float PINCH_ENTER = 0.29f;
    private static final float PINCH_EXIT = 0.44f;
    private static final float PINCH_FAR = 0.85f;
    private static final float FIST_ENTER = 1.50f;
    private static final float FIST_EXIT = 1.68f;
    private static final float MENU_ENTER = 0.42f;
    private static final float MENU_EXIT = 0.62f;
    private static final float EXTENDED = 1.45f;
    private static final long MENU_HOLD_MS = 280L;

    private static final int[] FINGERTIPS = {8, 12, 16, 20};
    private static final int[][] PALM_BONES = {{0, 5}, {0, 9}, {0, 17}, {5, 17}};

    private int pinchVotes;
    private int fistVotes;
    private long menuSinceMs;

    boolean pinch;
    /** 0 for an open hand, 1 for a closed pinch. Drives the cursor animation. */
    float pinchStrength;
    boolean fist;
    /** 0 to 1 while thumb and little finger are held together. */
    float menuProgress;

    void reset() {
        pinchVotes = 0;
        fistVotes = 0;
        menuSinceMs = 0L;
        pinch = false;
        pinchStrength = 0f;
        fist = false;
        menuProgress = 0f;
    }

    /**
     * @param px 21 * (x, y) in pixels
     * @param world 21 * (x, y, z) in metres, or null when unavailable
     */
    void update(float[] px, float[] world, long nowMs) {
        float palm = world == null ? 0f : length3(world, 0, 9);
        boolean metric = palm > 0.02f;
        // Pixels per metre. Foreshortening only makes bones look shorter, so
        // the longest-looking palm bone gives the best scale.
        float scale = 0f;
        if (metric) {
            for (int[] bone : PALM_BONES) {
                float real = length3(world, bone[0], bone[1]);
                if (real > 0.01f) {
                    scale = Math.max(scale, length2(px, bone[0], bone[1]) / real);
                }
            }
            metric = scale > 1f;
        }
        if (!metric) {
            world = null;
            palm = Math.max(1f, length2(px, 0, 9));
            scale = 1f;
        }

        float pinchRatio = distance(px, world, scale, 4, 8) / palm;
        pinchStrength = clamp01((PINCH_FAR - pinchRatio) / (PINCH_FAR - PINCH_ENTER));
        pinchVotes = vote(pinchVotes, pinch
                ? pinchRatio > PINCH_EXIT : pinchRatio < PINCH_ENTER);
        boolean certain = pinch
                ? pinchRatio > PINCH_EXIT * 1.45f : pinchRatio < PINCH_ENTER * 0.65f;
        if (pinchVotes >= 2 || certain) {
            pinch = !pinch;
            pinchVotes = 0;
        }

        float reach = 0f;
        for (int tip : FINGERTIPS) {
            reach = Math.max(reach, distance(px, world, scale, 0, tip) / palm);
        }
        fistVotes = vote(fistVotes, fist ? reach > FIST_EXIT : reach < FIST_ENTER);
        if (fistVotes >= 2) {
            fist = !fist;
            fistVotes = 0;
        }

        // Index and middle fingers must stay straight, otherwise a relaxed or
        // half-closed hand would open the menu by itself.
        boolean straight = distance(px, world, scale, 0, 8) / palm > EXTENDED
                && distance(px, world, scale, 0, 12) / palm > EXTENDED;
        float touch = distance(px, world, scale, 4, 20) / palm;
        boolean menu = straight && !pinch && !fist
                && touch < (menuSinceMs > 0L ? MENU_EXIT : MENU_ENTER);
        if (!menu) {
            menuSinceMs = 0L;
            menuProgress = 0f;
        } else {
            if (menuSinceMs == 0L) {
                menuSinceMs = nowMs;
            }
            menuProgress = clamp01((nowMs - menuSinceMs) / (float) MENU_HOLD_MS);
        }
    }

    private static int vote(int votes, boolean agrees) {
        return agrees ? votes + 1 : 0;
    }

    /** The picture distance is a lower bound; 3D adds the depth component. */
    private static float distance(float[] px, float[] world, float scale, int a, int b) {
        float flat = length2(px, a, b) / scale;
        if (world == null) {
            return flat;
        }
        return Math.max(flat, 0.7f * length3(world, a, b) + 0.3f * flat);
    }

    private static float length2(float[] p, int a, int b) {
        return (float) Math.hypot(p[a * 2] - p[b * 2], p[a * 2 + 1] - p[b * 2 + 1]);
    }

    private static float length3(float[] p, int a, int b) {
        float dx = p[a * 3] - p[b * 3];
        float dy = p[a * 3 + 1] - p[b * 3 + 1];
        float dz = p[a * 3 + 2] - p[b * 3 + 2];
        return (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
    }

    private static float clamp01(float v) {
        return v < 0f ? 0f : Math.min(v, 1f);
    }
}
