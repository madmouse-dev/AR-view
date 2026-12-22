package com.arview.cardboard.ui;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;

import com.arview.cardboard.R;

/** The one permanent strip: time, battery and six buttons. */
public final class DockPanel extends Panel {
    public static final int BROWSER = 1;
    public static final int APPS = 2;
    public static final int ENVIRONMENT = 3;
    public static final int SETTINGS = 4;
    public static final int CENTER = 5;
    public static final int EXIT = 6;
    public static final int GRAB = 7;

    private static final int BAR = 188;
    private static final int[] IDS = {BROWSER, APPS, ENVIRONMENT, SETTINGS, CENTER, EXIT};
    private static final int[] ICONS = {
            R.drawable.ic_browser, R.drawable.ic_apps, R.drawable.ic_environment,
            R.drawable.ic_settings, R.drawable.ic_center, R.drawable.ic_exit};
    private static final int[] LABELS = {
            R.string.dock_browser, R.string.dock_apps, R.string.dock_environment,
            R.string.dock_settings, R.string.dock_center, R.string.dock_exit};

    public interface Listener {
        void onDock(int id);
    }

    private final Listener listener;
    private String time = "";
    private String battery = "";
    private int active;
    private int hovered;
    private boolean exitArmed;

    public DockPanel(Theme theme, Listener listener) {
        super(theme, 1220, 280);
        this.listener = listener;
    }

    public void setStatus(String newTime, String newBattery) {
        if (!newTime.equals(time) || !newBattery.equals(battery)) {
            time = newTime;
            battery = newBattery;
            invalidate();
        }
    }

    public void setState(int newActive, int newHovered, boolean newExitArmed) {
        if (newActive != active || newHovered != hovered || newExitArmed != exitArmed) {
            active = newActive;
            hovered = newHovered;
            exitArmed = newExitArmed;
            invalidate();
        }
    }

    @Override
    protected void draw(Canvas c) {
        theme.round(c, new RectF(0, 0, width, BAR), BAR / 2f, Theme.PANEL);
        theme.text(c, time, 72, 74, 60, Theme.TEXT, true, Paint.Align.LEFT, 200);
        theme.text(c, battery, 74, 128, 36, Theme.TEXT_2, false, Paint.Align.LEFT, 200);
        for (int i = 0; i < IDS.length; i++) {
            float cx = 354 + i * 146 + (i >= 4 ? 40 : 0);
            boolean on = IDS[i] == active;
            boolean danger = IDS[i] == EXIT && exitArmed;
            if (on || danger) {
                theme.circle(c, cx, BAR / 2f, 64, danger ? Theme.DANGER : Theme.ACTIVE);
            }
            theme.icon(c, ICONS[i], cx, BAR / 2f, 68,
                    on || danger ? Theme.ON_ACTIVE : Theme.TEXT);
            target(IDS[i], new RectF(cx - 64, BAR / 2f - 64, cx + 64, BAR / 2f + 64), 64)
                    .light = on;
        }
        theme.line(c, 885, 58, 885, BAR - 58, Theme.TILE_STRONG);

        // The handle gives its place to the name of the button being pointed at.
        String label = null;
        for (int i = 0; i < IDS.length; i++) {
            if (IDS[i] == hovered) {
                label = theme.string(IDS[i] == EXIT && exitArmed
                        ? R.string.confirm_again : LABELS[i]);
            }
        }
        float cy = BAR + 48;
        if (label != null) {
            float w = theme.measure(label, 38, true) + 64;
            theme.round(c, new RectF(width / 2f - w / 2, cy - 34, width / 2f + w / 2, cy + 34),
                    34, Theme.PANEL);
            theme.text(c, label, width / 2f, cy, 38, Theme.TEXT, true, Paint.Align.CENTER, 900);
        } else {
            theme.round(c, new RectF(width / 2f - 132, cy - 9, width / 2f + 132, cy + 9), 9,
                    hovered == GRAB ? 0xFFFFFFFF : 0xB0FFFFFF);
        }
        Target grab = target(GRAB, new RectF(width / 2f - 230, BAR + 14, width / 2f + 230,
                height), 30);
        grab.plain = true;
    }

    @Override
    public void press(int id, float x, float y) {
        listener.onDock(id);
    }
}
