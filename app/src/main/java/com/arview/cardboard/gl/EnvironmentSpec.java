package com.arview.cardboard.gl;

/**
 * Layout of the separate VR background panel: six PBR environment maps and a
 * background dimming slider.
 */
public final class EnvironmentSpec {
    public static final int WIDTH = 1024;
    public static final int HEIGHT = 900;
    public static final float ASPECT = WIDTH / (float) HEIGHT;
    public static final float WORLD_WIDTH = 1.40f;
    public static final float WORLD_HEIGHT = WORLD_WIDTH / ASPECT;

    public static final int MAP_COUNT = 6;
    public static final int ACTION_NONE = 0;
    public static final int ACTION_CLOSE = 3100;
    public static final int ACTION_DIM_SLIDER = 3101;
    public static final int ACTION_MAP_BASE = 3110;

    /** {left, top, right, bottom} in texture pixels, top-left origin. */
    public static final float[][] MAP_CARD_RECTS = {
            {56f, 150f, 348f, 378f},
            {366f, 150f, 658f, 378f},
            {676f, 150f, 968f, 378f},
            {56f, 396f, 348f, 624f},
            {366f, 396f, 658f, 624f},
            {676f, 396f, 968f, 624f}
    };

    public static final float[] CLOSE_RECT = {880f, 36f, 976f, 132f};
    public static final float[] DIM_TRACK_RECT = {100f, 758f, 924f, 786f};
    public static final float[] DIM_TOUCH_RECT = {70f, 700f, 954f, 844f};

    private EnvironmentSpec() {
    }
}
