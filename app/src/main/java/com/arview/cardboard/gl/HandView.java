package com.arview.cardboard.gl;

import com.arview.cardboard.hands.HandState;

/**
 * Draws the hands. Over the camera picture the real hand is already visible, so
 * only the fingertips are marked near a pinch. In a virtual place the whole
 * hand is drawn.
 */
final class HandView {
    private static final int[] BONES = {
            0, 1, 0, 5, 0, 17, 5, 9, 9, 13, 13, 17, 0, 9, 0, 13,
            1, 2, 2, 3, 3, 4, 5, 6, 6, 7, 7, 8, 9, 10, 10, 11, 11, 12,
            13, 14, 14, 15, 15, 16, 17, 18, 18, 19, 19, 20
    };
    /** Bones before this index belong to the palm and are thicker. */
    private static final int PALM_END = 16;
    private static final int SKIN = 0xFFE4E4E8;
    private static final int EDGE = 0xFF2A2A2E;

    private HandView() {
    }

    static void draw(Quads quads, HandState hands, float aspect, int viewportHeight,
                     boolean fullHand) {
        quads.beginScreen(aspect, viewportHeight);
        for (int h = 0; h < 2; h++) {
            if (!hands.present[h]) {
                continue;
            }
            float[] p = hands.points[h];
            float palm = Math.max(0.05f, (float) Math.hypot((p[18] - p[0]) * aspect,
                    p[19] - p[1]));
            if (fullHand) {
                hand(quads, p, aspect, palm);
            } else {
                tips(quads, p, aspect, hands.pinchStrength[h]);
            }
            if (hands.menuProgress[h] > 0f) {
                float x = (p[0] + p[10] + p[18] + p[26] + p[34]) / 5f * aspect;
                float y = (p[1] + p[11] + p[19] + p[27] + p[35]) / 5f;
                float size = Math.max(0.10f, Math.min(0.24f, palm * 0.8f));
                quads.circle(x, y, size + 0.03f, 0f, 0xA0141416, 1f, 1f);
                quads.circle(x, y, size, 0.018f, 0xFFFFFFFF, 0.25f, 1f);
                quads.circle(x, y, size, 0.018f, 0xFFFFFFFF, 1f, hands.menuProgress[h]);
            }
        }
    }

    private static void hand(Quads quads, float[] p, float aspect, float palm) {
        for (int pass = 0; pass < 2; pass++) {
            float grow = pass == 0 ? palm * 0.045f : 0f;
            int color = pass == 0 ? EDGE : SKIN;
            for (int i = 0; i < BONES.length; i += 2) {
                int a = BONES[i] * 2;
                int b = BONES[i + 1] * 2;
                float width = palm * (i < PALM_END ? 0.26f : 0.17f) + grow;
                quads.capsule(p[a] * aspect, p[a + 1], p[b] * aspect, p[b + 1], width, color,
                        1f);
            }
            // Fills the gaps between the bones of the palm.
            for (float k = 0.45f; k < 0.95f; k += 0.2f) {
                quads.capsule(mix(p[0], p[10], k) * aspect, mix(p[1], p[11], k),
                        mix(p[0], p[34], k) * aspect, mix(p[1], p[35], k),
                        palm * 0.24f + grow, color, 1f);
            }
        }
    }

    private static float mix(float a, float b, float k) {
        return a + (b - a) * k;
    }

    private static void tips(Quads quads, float[] p, float aspect, float strength) {
        float alpha = Math.max(0f, Math.min(1f, (strength - 0.25f) / 0.45f));
        for (int tip = 4; tip <= 8; tip += 4) {
            quads.circle(p[tip * 2] * aspect, p[tip * 2 + 1], 0.040f, 0f, 0x90000000, alpha, 1f);
            quads.circle(p[tip * 2] * aspect, p[tip * 2 + 1], 0.026f, 0f, 0xFFFFFFFF, alpha, 1f);
        }
    }

    /** A faint line from the knuckles to the cursor. */
    static void beam(Quads quads, float[] hand, float cursorX, float cursorY, float aspect,
                     int viewportHeight) {
        quads.beginScreen(aspect, viewportHeight);
        float x = (hand[10] + hand[18]) * 0.5f * aspect;
        float y = (hand[11] + hand[19]) * 0.5f;
        quads.capsule(x, y, cursorX * aspect, cursorY, 0.006f, 0xFFFFFFFF, 0.28f);
    }
}
