package com.arview.cardboard.gl;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.Rect;
import android.opengl.GLES20;
import android.opengl.GLUtils;
import android.util.Log;

import com.arview.cardboard.R;

import java.io.File;
import java.io.FileOutputStream;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Hand-drawn wall canvas. Strokes are painted into a transparent bitmap and
 * displayed over a static grid/board texture. The transparent layer is saved to
 * app storage after every stroke so drawings survive restarts.
 */
final class DrawingController {
    private static final String TAG = "ARViewDrawing";
    private static final String FILE_NAME = "wall_drawing.png";

    private final Context context;
    private final File file;
    private final String[] colorNames;
    private final ExecutorService saver = Executors.newSingleThreadExecutor(r -> {
        Thread thread = new Thread(r, "arview-drawing-save");
        thread.setDaemon(true);
        return thread;
    });

    private Bitmap bitmap;
    private Canvas canvas;
    private int textureId = 0;
    private boolean initialized = false;
    private boolean glUploaded = false;
    private boolean dirty = false;

    private final Paint linePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint dotPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final PorterDuffXfermode clearXfermode =
            new PorterDuffXfermode(PorterDuff.Mode.CLEAR);

    private int colorIndex = 0;
    private boolean eraser = false;
    private boolean strokeActive = false;
    private boolean lastValid = false;
    private float lastX;
    private float lastY;

    DrawingController(Context context) {
        this.context = context.getApplicationContext();
        this.file = new File(this.context.getFilesDir(), FILE_NAME);
        this.colorNames = new String[]{
                this.context.getString(R.string.drawing_color_white),
                this.context.getString(R.string.drawing_color_yellow),
                this.context.getString(R.string.drawing_color_cyan),
                this.context.getString(R.string.drawing_color_pink),
                this.context.getString(R.string.drawing_color_green)
        };
        linePaint.setStyle(Paint.Style.STROKE);
        linePaint.setStrokeCap(Paint.Cap.ROUND);
        linePaint.setStrokeJoin(Paint.Join.ROUND);
        dotPaint.setStyle(Paint.Style.FILL);
        applyTool();
    }

    void init() {
        if (bitmap == null) {
            bitmap = Bitmap.createBitmap(DrawingSpec.WIDTH, DrawingSpec.HEIGHT,
                    Bitmap.Config.ARGB_8888);
            canvas = new Canvas(bitmap);
            canvas.clipRect(0f, DrawingSpec.TOOLBAR_HEIGHT,
                    DrawingSpec.WIDTH, DrawingSpec.HEIGHT);
            load();
        }
        int[] ids = new int[1];
        GLES20.glGenTextures(1, ids, 0);
        textureId = ids[0];
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, textureId);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D,
                GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D,
                GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D,
                GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D,
                GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE);
        GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bitmap, 0);
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0);
        glUploaded = true;
        dirty = false;
        initialized = true;
    }

    int getTextureId() {
        return textureId;
    }

    String getToolLabel() {
        return eraser ? context.getString(R.string.drawing_eraser_tool)
                : colorNames[colorIndex];
    }

    int getColorIndex() {
        return colorIndex;
    }

    boolean isEraser() {
        return eraser;
    }

    void onPinchDown(float u, float v) {
        if (!initialized || u < 0f || u > 1f || v < 0f || v > 1f) {
            strokeActive = false;
            return;
        }
        final float x = u * DrawingSpec.WIDTH;
        final float y = v * DrawingSpec.HEIGHT;

        for (int i = 0; i < DrawingSpec.SWATCH_RECTS.length; i++) {
            if (inRect(x, y, DrawingSpec.SWATCH_RECTS[i])) {
                colorIndex = i;
                eraser = false;
                applyTool();
                strokeActive = false;
                return;
            }
        }
        if (inRect(x, y, DrawingSpec.ERASER_RECT)) {
            eraser = true;
            applyTool();
            strokeActive = false;
            return;
        }
        if (inRect(x, y, DrawingSpec.CLEAR_RECT)) {
            clear();
            strokeActive = false;
            return;
        }
        if (y < DrawingSpec.TOOLBAR_HEIGHT) {
            strokeActive = false;
            return;
        }
        applyTool();
        strokeActive = true;
        lastValid = true;
        lastX = x;
        lastY = y;
        drawDot(x, y);
        dirty = true;
    }

    void onPinchMove(float u, float v) {
        if (!initialized || !strokeActive) {
            return;
        }
        if (u < 0f || u > 1f || v < 0f || v > 1f) {
            lastValid = false;
            return;
        }
        final float x = u * DrawingSpec.WIDTH;
        final float y = v * DrawingSpec.HEIGHT;
        if (y < DrawingSpec.TOOLBAR_HEIGHT) {
            lastValid = false;
            return;
        }
        applyTool();
        if (lastValid) {
            canvas.drawLine(lastX, lastY, x, y, linePaint);
        } else {
            drawDot(x, y);
        }
        lastX = x;
        lastY = y;
        lastValid = true;
        dirty = true;
    }

    void onPinchUp() {
        if (!strokeActive) {
            return;
        }
        strokeActive = false;
        lastValid = false;
        scheduleSave();
    }

    void uploadIfDirty() {
        if (!initialized || textureId == 0 || !dirty || bitmap == null) {
            return;
        }
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, textureId);
        if (glUploaded) {
            GLUtils.texSubImage2D(GLES20.GL_TEXTURE_2D, 0, 0, 0, bitmap);
        } else {
            GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bitmap, 0);
            glUploaded = true;
        }
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0);
        dirty = false;
    }

    private void applyTool() {
        float width = eraser ? 34f : 16f;
        linePaint.setStrokeWidth(width);
        linePaint.setColor(eraser ? Color.BLACK : DrawingSpec.COLORS[colorIndex]);
        linePaint.setXfermode(eraser ? clearXfermode : null);
        dotPaint.setColor(eraser ? Color.BLACK : DrawingSpec.COLORS[colorIndex]);
        dotPaint.setXfermode(eraser ? clearXfermode : null);
    }

    private void drawDot(float x, float y) {
        canvas.drawCircle(x, y, linePaint.getStrokeWidth() * 0.5f, dotPaint);
    }

    private void clear() {
        canvas.drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR);
        dirty = true;
        scheduleSave();
    }

    private static boolean inRect(float x, float y, float[] r) {
        return x >= r[0] && x <= r[2] && y >= r[1] && y <= r[3];
    }

    private void load() {
        if (!file.exists()) {
            return;
        }
        Bitmap loaded = null;
        try {
            loaded = BitmapFactory.decodeFile(file.getAbsolutePath());
            if (loaded != null) {
                canvas.drawBitmap(loaded, null,
                        new Rect(0, 0, DrawingSpec.WIDTH, DrawingSpec.HEIGHT), null);
            }
        } catch (Throwable t) {
            Log.w(TAG, "Could not load drawing", t);
        } finally {
            if (loaded != null) {
                loaded.recycle();
            }
        }
    }

    private void scheduleSave() {
        if (bitmap == null) {
            return;
        }
        final Bitmap copy;
        try {
            copy = bitmap.copy(Bitmap.Config.ARGB_8888, false);
        } catch (Throwable t) {
            Log.w(TAG, "Could not snapshot drawing", t);
            return;
        }
        if (copy == null) {
            return;
        }
        saver.execute(() -> {
            FileOutputStream out = null;
            try {
                out = new FileOutputStream(file);
                copy.compress(Bitmap.CompressFormat.PNG, 100, out);
            } catch (Throwable t) {
                Log.w(TAG, "Could not save drawing", t);
            } finally {
                if (out != null) {
                    try {
                        out.close();
                    } catch (Throwable ignored) {
                    }
                }
                copy.recycle();
            }
        });
    }
}
