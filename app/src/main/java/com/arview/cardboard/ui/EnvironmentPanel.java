package com.arview.cardboard.ui;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.util.Log;

import com.arview.cardboard.R;
import com.arview.cardboard.Settings;

import java.io.InputStream;

/** Real room or a virtual place, and how dark it is. */
public final class EnvironmentPanel extends Panel {
    public static final int MAP_COUNT = 6;
    private static final int CAMERA = 1;
    private static final int VIRTUAL = 2;
    private static final int DIM = 3;
    private static final int MAP = 10;
    private static final float TRACK_LEFT = 360f;
    private static final float TRACK_RIGHT = 1010f;

    public interface Listener {
        void onEnvironmentChanged();
    }

    private final Settings settings;
    private final Listener listener;
    private final Bitmap[] thumbs = new Bitmap[MAP_COUNT];
    private final Paint picture = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private boolean loaded;

    public EnvironmentPanel(Theme theme, Settings settings, Listener listener) {
        super(theme, 1200, 890);
        this.settings = settings;
        this.listener = listener;
    }

    @Override
    protected void draw(Canvas c) {
        load();
        theme.round(c, new RectF(0, 0, width, height), Theme.PANEL_RADIUS, Theme.PANEL);
        boolean virtual = settings.isVrEnvironment();
        RectF bar = new RectF(48, 44, width - 48, 148);
        theme.round(c, bar, 52, Theme.TILE);
        segment(c, CAMERA, R.string.environment_camera,
                new RectF(bar.left + 8, bar.top + 8, bar.centerX(), bar.bottom - 8), !virtual);
        segment(c, VIRTUAL, R.string.environment_virtual,
                new RectF(bar.centerX(), bar.top + 8, bar.right - 8, bar.bottom - 8), virtual);

        String[] names = theme.context.getResources()
                .getStringArray(R.array.environment_map_names);
        for (int i = 0; i < MAP_COUNT; i++) {
            float left = 48 + i % 3 * 374;
            float top = 180 + i / 3 * 282;
            RectF r = new RectF(left, top, left + 356, top + 196);
            if (thumbs[i] != null) {
                thumbnail(c, thumbs[i], r);
            } else {
                theme.round(c, r, 32, Theme.TILE);
            }
            boolean selected = virtual && settings.getEnvironmentMap() == i;
            if (selected) {
                RectF ring = new RectF(r);
                ring.inset(3, 3);
                theme.outline(c, ring, 29, 7, Theme.ACTIVE);
            }
            theme.text(c, names[i], r.centerX(), r.bottom + 36, 36,
                    selected ? Theme.TEXT : Theme.TEXT_2, selected, Paint.Align.CENTER, 340);
            target(MAP + i, r, 32);
        }

        float y = 802;
        int dim = settings.getBackgroundDimPercent();
        theme.text(c, theme.string(R.string.environment_dim), 72, y, 42, Theme.TEXT, false,
                Paint.Align.LEFT, 270);
        theme.round(c, new RectF(TRACK_LEFT, y - 8, TRACK_RIGHT, y + 8), 8, Theme.TILE_STRONG);
        float knob = TRACK_LEFT + (TRACK_RIGHT - TRACK_LEFT) * dim / 100f;
        theme.round(c, new RectF(TRACK_LEFT, y - 8, knob, y + 8), 8, Theme.ACTIVE);
        theme.circle(c, knob, y, 28, Theme.ACTIVE);
        theme.text(c, theme.string(R.string.value_percent, dim), width - 60, y, 40, Theme.TEXT,
                true, Paint.Align.RIGHT, 130);
        Target slider = target(DIM, new RectF(TRACK_LEFT - 30, y - 50, TRACK_RIGHT + 30, y + 50),
                50);
        slider.drag = true;
        slider.plain = true;
    }

    private void segment(Canvas c, int id, int title, RectF r, boolean active) {
        if (active) {
            theme.round(c, r, 44, Theme.ACTIVE);
        }
        theme.text(c, theme.string(title), r.centerX(), r.centerY(), 42,
                active ? Theme.ON_ACTIVE : Theme.TEXT, true, Paint.Align.CENTER,
                r.width() - 20);
        target(id, r, 44).light = active;
    }

    private void thumbnail(Canvas c, Bitmap bitmap, RectF r) {
        float scale = Math.max(r.width() / bitmap.getWidth(), r.height() / bitmap.getHeight());
        Matrix m = new Matrix();
        m.setScale(scale, scale);
        m.postTranslate(r.centerX() - bitmap.getWidth() * scale / 2f,
                r.centerY() - bitmap.getHeight() * scale / 2f);
        BitmapShader shader = new BitmapShader(bitmap, Shader.TileMode.CLAMP,
                Shader.TileMode.CLAMP);
        shader.setLocalMatrix(m);
        picture.setShader(shader);
        c.drawRoundRect(r, 32, 32, picture);
        picture.setShader(null);
    }

    private void load() {
        if (loaded) {
            return;
        }
        loaded = true;
        for (int i = 0; i < MAP_COUNT; i++) {
            try (InputStream in = theme.context.getAssets()
                    .open("environment/thumb_" + i + ".jpg")) {
                thumbs[i] = BitmapFactory.decodeStream(in);
            } catch (Throwable t) {
                Log.w("ARViewEnvironment", "No thumbnail " + i, t);
            }
        }
    }

    @Override
    public void press(int id, float x, float y) {
        if (id == DIM) {
            drag(id, x, y);
            return;
        }
        if (id == CAMERA) {
            settings.setVrEnvironment(false);
        } else if (id == VIRTUAL) {
            settings.setVrEnvironment(true);
        } else {
            settings.setEnvironmentMap(id - MAP);
            settings.setVrEnvironment(true);
        }
        invalidate();
        listener.onEnvironmentChanged();
    }

    @Override
    public void drag(int id, float x, float y) {
        if (id != DIM) {
            return;
        }
        float t = Math.max(0f, Math.min(1f, (x - TRACK_LEFT) / (TRACK_RIGHT - TRACK_LEFT)));
        // Full black would hide the room completely, which is not safe on foot.
        int percent = Math.min(90, Math.round(t * 20f) * 5);
        if (percent != settings.getBackgroundDimPercent()) {
            settings.setBackgroundDimPercent(percent);
            invalidate();
            listener.onEnvironmentChanged();
        }
    }
}
