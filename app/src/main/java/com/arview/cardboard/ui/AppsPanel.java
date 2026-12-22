package com.arview.cardboard.ui;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;

import com.arview.cardboard.R;

/** Four apps, one press to start. */
public final class AppsPanel extends Panel {
    public static final int SANDBOX = 1;
    public static final int SHOOTER = 2;
    public static final int DRAWING = 3;
    public static final int CLIMB = 4;

    public interface Listener {
        /** Pressing the running app closes it. */
        void onApp(int id);
    }

    private static final int[] ICONS = {R.drawable.ic_cube, R.drawable.ic_target,
            R.drawable.ic_brush, R.drawable.ic_mountain};
    private static final int[] TITLES = {R.string.app_sandbox, R.string.app_shooter,
            R.string.app_drawing, R.string.app_climb};
    private static final int[] HINTS = {R.string.app_sandbox_hint, R.string.app_shooter_hint,
            R.string.app_drawing_hint, R.string.app_climb_hint};

    private final Listener listener;
    private int running;

    public AppsPanel(Theme theme, Listener listener) {
        super(theme, 1200, 620);
        this.listener = listener;
    }

    public void setRunning(int id) {
        if (id != running) {
            running = id;
            invalidate();
        }
    }

    @Override
    protected void draw(Canvas c) {
        theme.round(c, new RectF(0, 0, width, height), Theme.PANEL_RADIUS, Theme.PANEL);
        for (int i = 0; i < 4; i++) {
            float left = 44 + i % 2 * 568;
            float top = 44 + i / 2 * 278;
            RectF r = new RectF(left, top, left + 544, top + 254);
            boolean on = running == i + 1;
            theme.round(c, r, 40, on ? Theme.ACTIVE : Theme.TILE);
            theme.icon(c, ICONS[i], left + 72, top + 76, 84, on ? Theme.ON_ACTIVE : Theme.TEXT);
            theme.text(c, theme.string(TITLES[i]), left + 36, top + 160, 46,
                    on ? Theme.ON_ACTIVE : Theme.TEXT, true, Paint.Align.LEFT, 470);
            theme.text(c, theme.string(on ? R.string.app_close : HINTS[i]), left + 36,
                    top + 212, 33, on ? 0xFF55555C : Theme.TEXT_2, false, Paint.Align.LEFT, 480);
            target(i + 1, r, 40).light = on;
        }
    }

    @Override
    public void press(int id, float x, float y) {
        listener.onApp(id);
    }
}
