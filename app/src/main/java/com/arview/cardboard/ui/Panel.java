package com.arview.cardboard.ui;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.PorterDuff;
import android.graphics.RectF;

import java.util.ArrayList;
import java.util.List;

/**
 * A window painted into a bitmap. One pixel is one millimetre at the normal
 * window size. Knows nothing about OpenGL, so tests can render it to a file.
 */
public abstract class Panel {
    /** Something that can be pointed at and pressed. */
    public static final class Target {
        public final int id;
        public final RectF rect;
        public final float radius;
        /** Keeps firing while held. */
        public boolean repeat;
        /** Follows the pointer while held. */
        public boolean drag;
        /** Painted white, so it needs a dark highlight. */
        public boolean light;
        /** No highlight at all. */
        public boolean plain;

        Target(int id, RectF rect, float radius) {
            this.id = id;
            this.rect = rect;
            this.radius = radius;
        }
    }

    private static final float REACH = 14f;
    private static final float STICKY_REACH = 26f;

    public final int width;
    public final int height;
    protected final Theme theme;
    private final List<Target> targets = new ArrayList<>();
    private Bitmap bitmap;
    private Canvas canvas;
    private boolean dirty = true;

    protected Panel(Theme theme, int width, int height) {
        this.theme = theme;
        this.width = width;
        this.height = height;
    }

    protected abstract void draw(Canvas canvas);

    /** @param x,y position inside the panel in pixels */
    public void press(int id, float x, float y) {
    }

    public void drag(int id, float x, float y) {
    }

    public void release(int id) {
    }

    public final void invalidate() {
        dirty = true;
    }

    /** Repaints if needed. @return the bitmap when it has changed, else null */
    public final Bitmap refresh() {
        if (!dirty) {
            return null;
        }
        dirty = false;
        if (bitmap == null) {
            bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
            canvas = new Canvas(bitmap);
        }
        canvas.drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR);
        targets.clear();
        draw(canvas);
        return bitmap;
    }

    public final List<Target> targets() {
        return targets;
    }

    protected final Target target(int id, RectF rect, float radius) {
        Target target = new Target(id, new RectF(rect), radius);
        targets.add(target);
        return target;
    }

    public final Target find(int id) {
        for (Target target : targets) {
            if (target.id == id) {
                return target;
            }
        }
        return null;
    }

    /**
     * The nearest target within reach. The one already under the pointer gets a
     * wider reach, so the highlight does not flicker on a border.
     */
    public final Target hit(float x, float y, int currentId) {
        Target best = null;
        float bestDistance = Float.MAX_VALUE;
        for (Target target : targets) {
            float dx = Math.max(0f, Math.max(target.rect.left - x, x - target.rect.right));
            float dy = Math.max(0f, Math.max(target.rect.top - y, y - target.rect.bottom));
            float distance = (float) Math.hypot(dx, dy);
            if (target.id == currentId) {
                if (distance > STICKY_REACH) {
                    continue;
                }
                distance -= STICKY_REACH - REACH;
            } else if (distance > REACH) {
                continue;
            }
            if (distance < bestDistance) {
                bestDistance = distance;
                best = target;
            }
        }
        return best;
    }
}
