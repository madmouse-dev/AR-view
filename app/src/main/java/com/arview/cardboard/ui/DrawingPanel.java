package com.arview.cardboard.ui;

import android.graphics.Canvas;
import android.graphics.RectF;

import com.arview.cardboard.R;

/** The board with its tools. Strokes live in {@link Drawing} on a layer above. */
public final class DrawingPanel extends Panel {
    public static final int BOARD_TOP = 0;
    private static final int CANVAS = 1;
    private static final int COLOR = 10;
    private static final int ERASER = 20;
    private static final int UNDO = 21;
    private static final int CLEAR = 22;

    private final Drawing drawing;

    public DrawingPanel(Theme theme, Drawing drawing) {
        super(theme, Drawing.WIDTH, Drawing.HEIGHT + 132);
        this.drawing = drawing;
    }

    @Override
    protected void draw(Canvas c) {
        theme.round(c, new RectF(0, 0, width, height), Theme.PANEL_RADIUS, Theme.PANEL);
        theme.line(c, 0, Drawing.HEIGHT, width, Drawing.HEIGHT, Theme.TILE_STRONG);
        float y = Drawing.HEIGHT + 66;
        for (int i = 0; i < Drawing.COLORS.length; i++) {
            float x = 84 + i * 104;
            theme.circle(c, x, y, 28, Drawing.COLORS[i]);
            RectF ring = new RectF(x - 42, y - 42, x + 42, y + 42);
            if (drawing.tool == i) {
                theme.outline(c, ring, 42, 5, Theme.ACTIVE);
            }
            target(COLOR + i, ring, 42);
        }
        button(c, ERASER, R.drawable.ic_eraser, 640, y, drawing.tool < 0, true);
        button(c, UNDO, R.drawable.ic_undo, width - 200, y, false, drawing.canUndo());
        button(c, CLEAR, R.drawable.ic_trash, width - 84, y, false, true);
        Target board = target(CANVAS, new RectF(0, 0, width, Drawing.HEIGHT - 16), 0);
        board.drag = true;
        board.plain = true;
    }

    private void button(Canvas c, int id, int icon, float x, float y, boolean on,
                        boolean enabled) {
        if (on) {
            theme.circle(c, x, y, 46, Theme.ACTIVE);
        }
        theme.icon(c, icon, x, y, 56,
                on ? Theme.ON_ACTIVE : enabled ? Theme.TEXT : 0x50FFFFFF);
        target(id, new RectF(x - 46, y - 46, x + 46, y + 46), 46).light = on;
    }

    @Override
    public void press(int id, float x, float y) {
        if (id == CANVAS) {
            drawing.begin(x, y);
        } else if (id == ERASER) {
            drawing.tool = -1;
        } else if (id == UNDO) {
            drawing.undo();
        } else if (id == CLEAR) {
            drawing.clear();
        } else {
            drawing.tool = id - COLOR;
        }
        invalidate();
    }

    @Override
    public void drag(int id, float x, float y) {
        if (id == CANVAS) {
            drawing.move(Math.max(0, Math.min(width, x)),
                    Math.max(0, Math.min(Drawing.HEIGHT, y)));
        }
    }

    @Override
    public void release(int id) {
        drawing.end();
    }
}
