package com.arview.cardboard.gl;

/**
 * Geometry and action ids for the single in-VR settings panel.
 */
public final class SettingsSpec {
    public static final int WIDTH = 1024;
    public static final int HEIGHT = 1234;
    public static final float ASPECT = WIDTH / (float) HEIGHT;

    public static final int ACTION_IPD_MINUS = 2001;
    public static final int ACTION_IPD_PLUS = 2002;
    public static final int ACTION_LENS_MINUS = 2003;
    public static final int ACTION_LENS_PLUS = 2004;
    public static final int ACTION_SCALE_MINUS = 2005;
    public static final int ACTION_SCALE_PLUS = 2006;
    public static final int ACTION_ROTATION_NEXT = 2007;
    public static final int ACTION_HANDS_TOGGLE = 2008;
    public static final int ACTION_ARCORE_TOGGLE = 2009;
    public static final int ACTION_CLOSE = 2010;
    public static final int ACTION_ENV_TOGGLE = 2011;
    public static final int ACTION_SCREEN_DISTANCE_MINUS = 2012;
    public static final int ACTION_SCREEN_DISTANCE_PLUS = 2013;
    public static final int ACTION_SCREEN_SIZE_MINUS = 2014;
    public static final int ACTION_SCREEN_SIZE_PLUS = 2015;
    public static final int ACTION_SCREEN_OFFSET_X_MINUS = 2016;
    public static final int ACTION_SCREEN_OFFSET_X_PLUS = 2017;
    public static final int ACTION_SCREEN_OFFSET_Y_MINUS = 2018;
    public static final int ACTION_SCREEN_OFFSET_Y_PLUS = 2019;
    public static final int ACTION_EYE_VERTICAL_MINUS = 2020;
    public static final int ACTION_EYE_VERTICAL_PLUS = 2021;
    public static final int ACTION_SWAP_EYES_TOGGLE = 2022;
    public static final int ACTION_SCREEN_CONVERGENCE_MINUS = 2023;
    public static final int ACTION_SCREEN_CONVERGENCE_PLUS = 2024;

    public static final float[] ROW_TOPS = {
            148f, 222f, 296f, 370f, 444f, 518f, 592f,
            666f, 740f, 814f, 888f, 962f, 1036f, 1110f
    };
    public static final float ROW_HEIGHT = 60f;
    public static final boolean[] ROW_STEPPER = {
            true, true, true, true, false, false, false, false,
            true, true, true, true, true, false
    };
    public static final float[] CLOSE_RECT = {902f, 44f, 984f, 126f};

    private static final int[][] ROW_ACTIONS = {
            {ACTION_IPD_MINUS, ACTION_IPD_PLUS},
            {ACTION_SCREEN_CONVERGENCE_MINUS, ACTION_SCREEN_CONVERGENCE_PLUS},
            {ACTION_LENS_MINUS, ACTION_LENS_PLUS},
            {ACTION_SCALE_MINUS, ACTION_SCALE_PLUS},
            {ACTION_ROTATION_NEXT},
            {ACTION_HANDS_TOGGLE},
            {ACTION_ARCORE_TOGGLE},
            {ACTION_ENV_TOGGLE},
            {ACTION_SCREEN_DISTANCE_MINUS, ACTION_SCREEN_DISTANCE_PLUS},
            {ACTION_SCREEN_SIZE_MINUS, ACTION_SCREEN_SIZE_PLUS},
            {ACTION_SCREEN_OFFSET_X_MINUS, ACTION_SCREEN_OFFSET_X_PLUS},
            {ACTION_SCREEN_OFFSET_Y_MINUS, ACTION_SCREEN_OFFSET_Y_PLUS},
            {ACTION_EYE_VERTICAL_MINUS, ACTION_EYE_VERTICAL_PLUS},
            {ACTION_SWAP_EYES_TOGGLE}
    };

    public static final int[] CONTROL_ACTIONS;
    public static final float[][] CONTROL_RECTS;

    static {
        int count = 0;
        for (int i = 0; i < ROW_TOPS.length; i++) {
            count += ROW_STEPPER[i] ? 2 : 1;
        }
        count++;
        int[] actions = new int[count];
        float[][] rects = new float[count][];
        int index = 0;
        for (int i = 0; i < ROW_TOPS.length; i++) {
            float top = ROW_TOPS[i];
            float bottom = top + ROW_HEIGHT;
            if (ROW_STEPPER[i]) {
                rects[index] = new float[]{768f, top, 846f, bottom};
                actions[index] = ROW_ACTIONS[i][0];
                index++;
                rects[index] = new float[]{864f, top, 942f, bottom};
                actions[index] = ROW_ACTIONS[i][1];
                index++;
            } else {
                rects[index] = new float[]{768f, top, 942f, bottom};
                actions[index] = ROW_ACTIONS[i][0];
                index++;
            }
        }
        rects[index] = CLOSE_RECT;
        actions[index] = ACTION_CLOSE;
        CONTROL_ACTIONS = actions;
        CONTROL_RECTS = rects;
    }

    private SettingsSpec() {
    }
}
