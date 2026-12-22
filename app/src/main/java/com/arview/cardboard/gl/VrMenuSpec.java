package com.arview.cardboard.gl;

/**
 * Shared layout of the in-headset menu. The same button rectangles are used by
 * the Canvas renderer that creates the menu texture and by the hit-testing code.
 */
public final class VrMenuSpec {
    private VrMenuSpec() {
    }

    public static final int MENU_WIDTH = 1024;
    public static final int MENU_HEIGHT = 768;
    public static final float MENU_ASPECT = MENU_WIDTH / (float) MENU_HEIGHT;

    public static final int TAB_WIDTH = 512;
    public static final int TAB_HEIGHT = 160;
    public static final float TAB_ASPECT = TAB_WIDTH / (float) TAB_HEIGHT;

    /** {left, top, right, bottom} in menu texture pixels, top-left origin. */
    public static final float[][] BUTTON_RECTS = {
            {64f, 200f, 492f, 430f},
            {532f, 200f, 960f, 430f},
            {64f, 470f, 492f, 700f},
            {532f, 470f, 960f, 700f}
    };

    /** Close cross in the top-right corner of every menu page. */
    public static final float[] CLOSE_RECT = {892f, 44f, 988f, 140f};

    /** Header strip: pinch here to move the whole menu + browser group. */
    public static final float[] MENU_HANDLE_RECT = {0f, 0f, 1024f, 190f};

    // Compact bottom dock. It uses the same four actions as the old home
    // page, but arranges them in one narrow rounded bar.
    public static final int DOCK_WIDTH = 1024;
    public static final int DOCK_HEIGHT = 256;
    public static final float DOCK_ASPECT = DOCK_WIDTH / (float) DOCK_HEIGHT;
    public static final float[] DOCK_HANDLE_RECT = {0f, 0f, 1024f, 80f};
    public static final float[][] DOCK_BUTTON_RECTS = {
            {56f, 88f, 152f, 240f},
            {158f, 88f, 254f, 240f},
            {260f, 88f, 356f, 240f},
            {362f, 88f, 458f, 240f},
            {464f, 88f, 560f, 240f},
            {566f, 88f, 662f, 240f},
            {668f, 88f, 764f, 240f},
            {770f, 88f, 866f, 240f},
            {872f, 88f, 968f, 240f}
    };

    public static final int PAGE_HOME = 0;
    public static final int PAGE_SCENES = 1;
    public static final int PAGE_SETTINGS = 2;
    public static final int PAGE_HELP = 3;

    public static final int ACTION_NONE = 0;
    public static final int ACTION_OPEN_MENU = 1;
    public static final int ACTION_RESUME = 2;
    public static final int ACTION_RECENTER = 3;
    public static final int ACTION_NEXT_SCENE = 4;
    public static final int ACTION_EXIT = 5;
    public static final int ACTION_OPEN_SCENES = 6;
    public static final int ACTION_OPEN_SETTINGS = 7;
    public static final int ACTION_OPEN_HELP = 8;
    public static final int ACTION_BACK = 9;
    public static final int ACTION_UI_CLOSER = 10;
    public static final int ACTION_UI_FARTHER = 11;
    public static final int ACTION_SCENE_0 = 12;
    public static final int ACTION_SCENE_1 = 13;
    public static final int ACTION_SCENE_2 = 14;
    public static final int ACTION_TOGGLE_BROWSER = 15;
    public static final int ACTION_TOGGLE_ENVIRONMENT = 16;
    public static final int ACTION_OPEN_GAMES = 17;
    public static final int ACTION_TOGGLE_MONO = 18;
    public static final int ACTION_OPEN_ENVIRONMENT = 19;
}
