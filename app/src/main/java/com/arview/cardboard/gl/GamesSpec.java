package com.arview.cardboard.gl;

/** Layout of the in-headset game selector. */
final class GamesSpec {
    private GamesSpec() {
    }

    public static final int WIDTH = 1024;
    public static final int HEIGHT = 768;
    public static final float ASPECT = WIDTH / (float) HEIGHT;

    public static final float[] CLOSE_RECT = {892f, 44f, 988f, 140f};
    public static final float[][] OPTION_RECTS = {
            {44f, 156f, 488f, 396f},
            {536f, 156f, 980f, 396f},
            {44f, 410f, 488f, 650f},
            {536f, 410f, 980f, 650f}
    };

    public static final float GAME_WORLD_WIDTH = 1.35f;
    public static final float GAME_WORLD_HEIGHT = 1.0125f;

    public static final int ACTION_NONE = 0;
    public static final int ACTION_SANDBOX = 3001;
    public static final int ACTION_SHOOTER = 3002;
    public static final int ACTION_CLOSE = 3003;
    public static final int ACTION_DRAWING = 3004;
    public static final int ACTION_CLIMB = 3005;
    public static final int[] OPTION_ACTIONS = {
            ACTION_SANDBOX, ACTION_SHOOTER, ACTION_DRAWING, ACTION_CLIMB
    };
    public static final int[] ACTIONS = {
            ACTION_SANDBOX, ACTION_SHOOTER, ACTION_DRAWING, ACTION_CLIMB,
            ACTION_CLOSE
    };
}
