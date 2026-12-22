package com.arview.cardboard.ui;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.Rect;
import android.util.Log;

import java.io.File;
import java.io.FileOutputStream;
import java.util.ArrayDeque;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** The strokes on the wall. Saved after every change, survives restarts. */
public final class Drawing {
    public static final int WIDTH = 1280;
    public static final int HEIGHT = 800;
    public static final int[] COLORS = {
            0xFFF7F7F8, 0xFFFFD54F, 0xFFFF6B5E, 0xFF64B5F6, 0xFF7BD88F
    };
    private static final String TAG = "ARViewDrawing";
    private static final String FILE_NAME = "wall_drawing.png";
    private static final int UNDO_LEVELS = 4;

    private final File file;
    private final ExecutorService saver = Executors.newSingleThreadExecutor(r -> {
        Thread thread = new Thread(r, "arview-drawing-save");
        thread.setDaemon(true);
        return thread;
    });
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final PorterDuffXfermode clearMode = new PorterDuffXfermode(PorterDuff.Mode.CLEAR);
    private final ArrayDeque<Bitmap> undo = new ArrayDeque<>();
    private Bitmap bitmap;
    private Canvas canvas;
    private boolean dirty;
    private boolean active;
    private float lastX;
    private float lastY;

    /** Index in {@link #COLORS}, or -1 for the eraser. */
    public int tool;

    public Drawing(Context context) {
        file = new File(context.getFilesDir(), FILE_NAME);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeJoin(Paint.Join.ROUND);
    }

    private void open() {
        if (bitmap != null) {
            return;
        }
        bitmap = Bitmap.createBitmap(WIDTH, HEIGHT, Bitmap.Config.ARGB_8888);
        canvas = new Canvas(bitmap);
        dirty = true;
        Bitmap loaded = file.exists() ? BitmapFactory.decodeFile(file.getPath()) : null;
        if (loaded != null) {
            canvas.drawBitmap(loaded, null, new Rect(0, 0, WIDTH, HEIGHT), null);
            loaded.recycle();
        }
    }

    /** The texture was lost with its GL context and needs a new upload. */
    public void markDirty() {
        dirty = true;
    }

    public Bitmap refresh() {
        open();
        if (!dirty) {
            return null;
        }
        dirty = false;
        return bitmap;
    }

    public boolean canUndo() {
        return !undo.isEmpty();
    }

    public void begin(float x, float y) {
        open();
        remember();
        active = true;
        paint.setXfermode(tool < 0 ? clearMode : null);
        paint.setColor(tool < 0 ? Color.BLACK : COLORS[tool]);
        paint.setStrokeWidth(tool < 0 ? 56f : 14f);
        paint.setStyle(Paint.Style.STROKE);
        lastX = x;
        lastY = y;
        canvas.drawPoint(x, y, paint);
        dirty = true;
    }

    public void move(float x, float y) {
        if (!active || Math.hypot(x - lastX, y - lastY) < 1.5) {
            return;
        }
        canvas.drawLine(lastX, lastY, x, y, paint);
        lastX = x;
        lastY = y;
        dirty = true;
    }

    public void end() {
        if (active) {
            active = false;
            save();
        }
    }

    public void undo() {
        Bitmap previous = undo.pollLast();
        if (previous == null) {
            return;
        }
        canvas.drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR);
        canvas.drawBitmap(previous, 0f, 0f, null);
        previous.recycle();
        dirty = true;
        save();
    }

    /** Can be undone, so it needs no confirmation. */
    public void clear() {
        open();
        remember();
        canvas.drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR);
        dirty = true;
        save();
    }

    private void remember() {
        if (undo.size() == UNDO_LEVELS) {
            undo.removeFirst().recycle();
        }
        undo.addLast(bitmap.copy(Bitmap.Config.ARGB_8888, false));
    }

    private void save() {
        final Bitmap copy = bitmap.copy(Bitmap.Config.ARGB_8888, false);
        saver.execute(() -> {
            try (FileOutputStream out = new FileOutputStream(file)) {
                copy.compress(Bitmap.CompressFormat.PNG, 100, out);
            } catch (Throwable t) {
                Log.w(TAG, "Could not save the drawing", t);
            } finally {
                copy.recycle();
            }
        });
    }
}
