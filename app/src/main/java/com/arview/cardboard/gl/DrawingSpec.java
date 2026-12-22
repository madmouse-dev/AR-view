package com.arview.cardboard.gl;

/** Shared geometry for the wall drawing app. */
final class DrawingSpec {
    private DrawingSpec() {
    }

    public static final int WIDTH = 1280;
    public static final int HEIGHT = 800;
    public static final float ASPECT = WIDTH / (float) HEIGHT;
    public static final int TOOLBAR_HEIGHT = 128;

    public static final float WALL_WORLD_WIDTH = 2.20f;
    public static final float WALL_WORLD_HEIGHT =
            WALL_WORLD_WIDTH * HEIGHT / WIDTH;
    public static final float[] WALL_CENTER = {0f, 0.12f, -2.40f};

    public static final int[] COLORS = {
            0xFFFFFFFF, 0xFFFFD54F, 0xFF5CE1E6, 0xFFFF6B8A, 0xFF7BE3B0
    };
    public static final float[][] SWATCH_RECTS = {
            {200f, 28f, 264f, 92f},
            {274f, 28f, 338f, 92f},
            {348f, 28f, 412f, 92f},
            {422f, 28f, 486f, 92f},
            {496f, 28f, 560f, 92f}
    };
    public static final float[] ERASER_RECT = {600f, 28f, 760f, 92f};
    public static final float[] CLEAR_RECT = {780f, 28f, 1040f, 92f};
}
