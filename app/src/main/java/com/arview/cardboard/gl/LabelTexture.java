package com.arview.cardboard.gl;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.opengl.GLES20;
import android.opengl.GLUtils;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextPaint;

import java.io.InputStream;

import com.arview.cardboard.Settings;
import com.arview.cardboard.R;

/**
 * Renders a Russian text card into a bitmap and uploads it as a GL texture.
 * Must be called on the GL thread with a current EGL context.
 *
 * The bitmap produced by Canvas is premultiplied, so labels have to be drawn
 * with glBlendFunc(GL_ONE, GL_ONE_MINUS_SRC_ALPHA).
 */
public final class LabelTexture {
    public final int textureId;
    public final float aspect;
    private static Bitmap[] environmentThumbnails;

    private LabelTexture(int textureId, int width, int height) {
        this.textureId = textureId;
        this.aspect = width / (float) height;
    }

    public void release() {
        if (textureId != 0) {
            GLES20.glDeleteTextures(1, new int[]{textureId}, 0);
        }
    }

    public static LabelTexture createTitle(Context context, String title, String subtitle) {
        final int width = 768;
        final int height = 256;
        Bitmap bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);
        drawCard(canvas, width, height, 0xE60A1122, 0x665CE1E6, 34f);

        float barTop = 50f;
        float barBottom = height - 50f;
        Paint bar = new Paint(Paint.ANTI_ALIAS_FLAG);
        bar.setShader(new LinearGradient(0f, barTop, 0f, barBottom,
                new int[]{0xFF5CE1E6, 0xFF8B7CFF}, null, Shader.TileMode.CLAMP));
        RectF barRect = new RectF(36f, barTop, 46f, barBottom);
        canvas.drawRoundRect(barRect, 5f, 5f, bar);

        final float textX = 76f;
        final float maxTextWidth = width - textX - 42f;

        Paint titlePaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
        titlePaint.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
        titlePaint.setColor(0xFFF5F8FF);
        titlePaint.setTextSize(fitSize(titlePaint, title, maxTextWidth, 50f, 27f));
        canvas.drawText(title, textX, 120f, titlePaint);

        Paint subtitlePaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
        subtitlePaint.setTypeface(Typeface.create("sans-serif", Typeface.NORMAL));
        subtitlePaint.setColor(0xFFAFC0DE);
        subtitlePaint.setTextSize(fitSize(subtitlePaint, subtitle, maxTextWidth, 28f, 19f));
        canvas.drawText(subtitle, textX, 184f, subtitlePaint);

        return upload(bitmap, width, height);
    }

    public static LabelTexture createHint(Context context, String text) {
        final int width = 1024;
        final int height = 220;
        Bitmap bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);
        drawCard(canvas, width, height, 0xCC0A1122, 0x3D5CE1E6, 30f);

        TextPaint paint = new TextPaint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
        paint.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        paint.setColor(0xFFE9F1FF);
        paint.setTextSize(34f);

        StaticLayout layout = null;
        for (float size = 36f; size >= 20f; size -= 1f) {
            paint.setTextSize(size);
            layout = buildLayout(text, paint, width - 96);
            if (layout.getLineCount() <= 2) {
                break;
            }
        }
        if (layout != null) {
            canvas.save();
            canvas.translate(48f, Math.max(0f, (height - layout.getHeight()) / 2f));
            layout.draw(canvas);
            canvas.restore();
        }
        return upload(bitmap, width, height);
    }

    public static LabelTexture createStatus(String text) {
        final int width = 512;
        final int height = 128;
        Bitmap bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);
        drawCard(canvas, width, height, 0xCC0A1122, 0x665CE1E6, 56f);

        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
        paint.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        paint.setColor(0xFFE9F1FF);
        paint.setTextAlign(Paint.Align.CENTER);
        paint.setTextSize(fitSize(paint, text, width - 92f, 42f, 24f));
        Paint.FontMetrics fm = paint.getFontMetrics();
        float baseline = height / 2f - (fm.ascent + fm.descent) / 2f;
        canvas.drawText(text, width / 2f, baseline, paint);
        return upload(bitmap, width, height);
    }

    /** Wider single-line status used by the in-game HUD. */
    public static LabelTexture createGameStatus(String text) {
        final int width = 768;
        final int height = 128;
        Bitmap bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);
        drawCard(canvas, width, height, 0xCC0A1122, 0x665CE1E6, 56f);

        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
        paint.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        paint.setColor(0xFFE9F1FF);
        paint.setTextAlign(Paint.Align.CENTER);
        paint.setTextSize(fitSize(paint, text, width - 100f, 40f, 24f));
        Paint.FontMetrics fm = paint.getFontMetrics();
        float baseline = height / 2f - (fm.ascent + fm.descent) / 2f;
        canvas.drawText(text, width / 2f, baseline, paint);
        return upload(bitmap, width, height);
    }

    public static LabelTexture createMessage(Context context, String text) {
        final int width = 768;
        final int height = 384;
        Bitmap bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);
        drawCard(canvas, width, height, 0xF20A1122, 0x665CE1E6, 36f);

        TextPaint paint = new TextPaint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
        paint.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        paint.setColor(0xFFF5F8FF);
        paint.setTextSize(38f);

        StaticLayout layout = null;
        for (float size = 42f; size >= 22f; size -= 2f) {
            paint.setTextSize(size);
            layout = buildLayout(text, paint, width - 132);
            if (layout.getHeight() <= height - 108) {
                break;
            }
        }
        if (layout != null) {
            canvas.save();
            canvas.translate(66f, Math.max(24f, (height - layout.getHeight()) / 2f));
            layout.draw(canvas);
            canvas.restore();
        }
        return upload(bitmap, width, height);
    }

    public static LabelTexture createMenu(Context context, String title, String hint,
                                          String[] buttonLabels) {
        final int width = VrMenuSpec.MENU_WIDTH;
        final int height = VrMenuSpec.MENU_HEIGHT;
        Bitmap bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);
        drawCard(canvas, width, height, 0xF20A1122, 0x665CE1E6, 38f);

        Paint accent = new Paint(Paint.ANTI_ALIAS_FLAG);
        accent.setShader(new LinearGradient(0f, 50f, 0f, 164f,
                new int[]{0xFF5CE1E6, 0xFF8B7CFF}, null, Shader.TileMode.CLAMP));
        canvas.drawRoundRect(new RectF(46f, 50f, 56f, 164f), 5f, 5f, accent);

        Paint titlePaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
        titlePaint.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
        titlePaint.setColor(0xFFF5F8FF);
        titlePaint.setTextSize(fitSize(titlePaint, title, width - 150f, 62f, 36f));
        canvas.drawText(title, 76f, 122f, titlePaint);

        Paint hintPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
        hintPaint.setTypeface(Typeface.create("sans-serif", Typeface.NORMAL));
        hintPaint.setColor(0xFFAFC0DE);
        hintPaint.setTextSize(fitSize(hintPaint, hint, width - 150f, 29f, 19f));
        canvas.drawText(hint, 76f, 172f, hintPaint);

        Paint buttonFill = new Paint(Paint.ANTI_ALIAS_FLAG);
        buttonFill.setColor(0xF2131C31);
        Paint buttonStroke = new Paint(Paint.ANTI_ALIAS_FLAG);
        buttonStroke.setStyle(Paint.Style.STROKE);
        buttonStroke.setStrokeWidth(3f);
        buttonStroke.setColor(0x805CE1E6);
        Paint labelPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
        labelPaint.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        labelPaint.setColor(0xFFF5F8FF);
        labelPaint.setTextAlign(Paint.Align.CENTER);

        for (int i = 0; i < VrMenuSpec.BUTTON_RECTS.length && i < buttonLabels.length; i++) {
            float[] r = VrMenuSpec.BUTTON_RECTS[i];
            RectF rect = new RectF(r[0], r[1], r[2], r[3]);
            canvas.drawRoundRect(rect, 32f, 32f, buttonFill);
            canvas.drawRoundRect(rect, 32f, 32f, buttonStroke);

            String text = buttonLabels[i];
            labelPaint.setTextSize(fitSize(labelPaint, text, rect.width() - 44f, 42f, 24f));
            Paint.FontMetrics fm = labelPaint.getFontMetrics();
            float baseline = rect.centerY() - (fm.ascent + fm.descent) / 2f;
            canvas.drawText(text, rect.centerX(), baseline, labelPaint);
        }
        drawGrip(canvas);
        return upload(bitmap, width, height);
    }

    /**
     * Compact pill-shaped dock used above the browser window. Icon buttons
     * sit under a narrow grab strip. The shape intentionally
     * matches the narrow universal-menu bar from the reference screenshot.
     */
    public static LabelTexture createDock(Context context, String[] buttonLabels) {
        final int width = VrMenuSpec.DOCK_WIDTH;
        final int height = VrMenuSpec.DOCK_HEIGHT;
        Bitmap bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);
        drawCard(canvas, width, height, 0xF20A1122, 0x805CE1E6, 120f);

        Paint grip = new Paint(Paint.ANTI_ALIAS_FLAG);
        grip.setColor(0x995CE1E6);
        grip.setStrokeWidth(5f);
        grip.setStrokeCap(Paint.Cap.ROUND);
        canvas.drawLine(478f, 24f, 546f, 24f, grip);
        canvas.drawLine(478f, 40f, 546f, 40f, grip);
        canvas.drawLine(478f, 56f, 546f, 56f, grip);

        Paint buttonFill = new Paint(Paint.ANTI_ALIAS_FLAG);
        buttonFill.setColor(0xCC131C31);
        Paint buttonStroke = new Paint(Paint.ANTI_ALIAS_FLAG);
        buttonStroke.setStyle(Paint.Style.STROKE);
        buttonStroke.setStrokeWidth(2.5f);
        buttonStroke.setColor(0x665CE1E6);
        Paint labelPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
        labelPaint.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        labelPaint.setColor(0xFFF5F8FF);
        labelPaint.setTextAlign(Paint.Align.CENTER);

        final int[] iconColors = {
                0xFF5CE1E6, 0xFFFFC857, 0xFF8B7CFF, 0xFF7BE3B0,
                0xFFFF9B6B, 0xFF9ED8FF, 0xFFFF6B8A, 0xFF7CC4FF, 0xFFFF3B5C
        };
        for (int i = 0; i < VrMenuSpec.DOCK_BUTTON_RECTS.length
                && i < buttonLabels.length; i++) {
            float[] r = VrMenuSpec.DOCK_BUTTON_RECTS[i];
            RectF rect = new RectF(r[0], r[1], r[2], r[3]);
            canvas.drawRoundRect(rect, 40f, 40f, buttonFill);
            canvas.drawRoundRect(rect, 40f, 40f, buttonStroke);

            Paint iconPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
            iconPaint.setColor(iconColors[i % iconColors.length]);
            iconPaint.setStyle(Paint.Style.STROKE);
            iconPaint.setStrokeWidth(5f);
            iconPaint.setStrokeCap(Paint.Cap.ROUND);
            iconPaint.setStrokeJoin(Paint.Join.ROUND);
            drawDockIcon(canvas, i, rect.centerX(), rect.top + 54f, 68f, iconPaint);

            String text = buttonLabels[i];
            labelPaint.setTextSize(fitSize(labelPaint, text, rect.width() - 20f, 28f, 12f));
            Paint.FontMetrics fm = labelPaint.getFontMetrics();
            float baseline = rect.bottom - 12f - fm.descent;
            canvas.drawText(text, rect.centerX(), baseline, labelPaint);
        }
        return upload(bitmap, width, height);
    }

    /**
     * Separate VR background panel. It shows the bundled PBR environment maps
     * as thumbnails and a slider for dimming the backdrop.
     */
    public static LabelTexture createEnvironmentPanel(Context context, int selectedMap,
                                                      int dimPercent) {
        final int width = EnvironmentSpec.WIDTH;
        final int height = EnvironmentSpec.HEIGHT;
        Bitmap bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);
        drawCard(canvas, width, height, 0xF20A1122, 0x665CE1E6, 38f);

        Paint accent = new Paint(Paint.ANTI_ALIAS_FLAG);
        accent.setShader(new LinearGradient(0f, 36f, 0f, 116f,
                new int[]{0xFF5CE1E6, 0xFF8B7CFF}, null, Shader.TileMode.CLAMP));
        canvas.drawRoundRect(new RectF(46f, 40f, 56f, 120f), 5f, 5f, accent);

        Paint titlePaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
        titlePaint.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
        titlePaint.setColor(0xFFF5F8FF);
        String title = context.getString(R.string.vr_environment_title);
        titlePaint.setTextSize(fitSize(titlePaint, title, width - 260f, 54f, 32f));
        canvas.drawText(title, 76f, 102f, titlePaint);

        drawSettingsClose(canvas, EnvironmentSpec.CLOSE_RECT);

        String[] names = context.getResources()
                .getStringArray(R.array.environment_map_names);
        Bitmap[] thumbs = loadEnvironmentThumbnails(context);
        Paint namePaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
        namePaint.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        namePaint.setTextAlign(Paint.Align.CENTER);
        namePaint.setColor(0xFFF5F8FF);
        Paint thumbPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        Paint cardFill = new Paint(Paint.ANTI_ALIAS_FLAG);
        Paint cardStroke = new Paint(Paint.ANTI_ALIAS_FLAG);
        cardStroke.setStyle(Paint.Style.STROKE);

        for (int i = 0; i < EnvironmentSpec.MAP_CARD_RECTS.length; i++) {
            float[] r = EnvironmentSpec.MAP_CARD_RECTS[i];
            RectF card = new RectF(r[0], r[1], r[2], r[3]);
            boolean selected = i == selectedMap;
            cardFill.setColor(selected ? 0xFF172A44 : 0xFF101A2E);
            canvas.drawRoundRect(card, 22f, 22f, cardFill);

            RectF thumbRect = new RectF(r[0] + 10f, r[1] + 10f,
                    r[2] - 10f, r[1] + 146f);
            Bitmap thumb = thumbs != null && i < thumbs.length ? thumbs[i] : null;
            if (thumb != null) {
                canvas.save();
                canvas.clipRect(thumbRect);
                canvas.drawBitmap(thumb, null, thumbRect, thumbPaint);
                canvas.restore();
            } else {
                Paint fallback = new Paint(Paint.ANTI_ALIAS_FLAG);
                fallback.setShader(new LinearGradient(thumbRect.left, thumbRect.top,
                        thumbRect.right, thumbRect.bottom,
                        new int[]{0xFF203C62, 0xFF101A2E}, null, Shader.TileMode.CLAMP));
                canvas.drawRect(thumbRect, fallback);
            }

            cardStroke.setStrokeWidth(selected ? 5f : 2f);
            cardStroke.setColor(selected ? 0xFF5CE1E6 : 0x665CE1E6);
            canvas.drawRoundRect(card, 22f, 22f, cardStroke);

            String name = names != null && i < names.length ? names[i] : "";
            namePaint.setTextSize(fitSize(namePaint, name, card.width() - 28f, 32f, 20f));
            canvas.drawText(name, card.centerX(), r[3] - 28f, namePaint);

            if (selected) {
                Paint badge = new Paint(Paint.ANTI_ALIAS_FLAG);
                badge.setColor(0xCC5CE1E6);
                RectF badgeRect = new RectF(r[2] - 122f, r[1] + 20f,
                        r[2] - 18f, r[1] + 52f);
                canvas.drawRoundRect(badgeRect, 16f, 16f, badge);
                Paint badgeText = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
                badgeText.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
                badgeText.setColor(0xFF081322);
                badgeText.setTextAlign(Paint.Align.CENTER);
                badgeText.setTextSize(16f);
                canvas.drawText(context.getString(R.string.vr_environment_selected),
                        badgeRect.centerX(), badgeRect.centerY() + 6f, badgeText);
            }
        }

        Paint labelPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
        labelPaint.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        labelPaint.setColor(0xFFF5F8FF);
        labelPaint.setTextSize(32f);
        canvas.drawText(context.getString(R.string.vr_environment_dim), 60f, 696f, labelPaint);

        Paint valuePaint = new Paint(labelPaint);
        valuePaint.setTextAlign(Paint.Align.RIGHT);
        valuePaint.setColor(0xFF5CE1E6);
        canvas.drawText(context.getString(R.string.vr_environment_dim_value, dimPercent),
                width - 60f, 696f, valuePaint);

        float[] track = EnvironmentSpec.DIM_TRACK_RECT;
        RectF trackRect = new RectF(track[0], track[1], track[2], track[3]);
        Paint trackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        trackPaint.setColor(0xFF091221);
        canvas.drawRoundRect(trackRect, 16f, 16f, trackPaint);
        Paint trackStroke = new Paint(Paint.ANTI_ALIAS_FLAG);
        trackStroke.setStyle(Paint.Style.STROKE);
        trackStroke.setStrokeWidth(2f);
        trackStroke.setColor(0x665CE1E6);
        canvas.drawRoundRect(trackRect, 16f, 16f, trackStroke);

        float knobX = track[0] + (track[2] - track[0]) * dimPercent / 100f;
        float knobY = (track[1] + track[3]) * 0.5f;
        if (knobX > track[0] + 2f) {
            RectF fill = new RectF(track[0], track[1], knobX, track[3]);
            Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
            fillPaint.setShader(new LinearGradient(track[0], 0f, track[2], 0f,
                    new int[]{0xFF5CE1E6, 0xFF8B7CFF}, null, Shader.TileMode.CLAMP));
            canvas.drawRoundRect(fill, 16f, 16f, fillPaint);
        }
        Paint knob = new Paint(Paint.ANTI_ALIAS_FLAG);
        knob.setColor(0xFFF5F8FF);
        canvas.drawCircle(knobX, knobY, 28f, knob);
        Paint knobRing = new Paint(Paint.ANTI_ALIAS_FLAG);
        knobRing.setStyle(Paint.Style.STROKE);
        knobRing.setStrokeWidth(4f);
        knobRing.setColor(0xFF5CE1E6);
        canvas.drawCircle(knobX, knobY, 28f, knobRing);

        Paint hintPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
        hintPaint.setColor(0xFF9FB0CC);
        hintPaint.setTextSize(fitSize(hintPaint,
                context.getString(R.string.vr_environment_hint), width - 120f, 24f, 18f));
        canvas.drawText(context.getString(R.string.vr_environment_hint), 60f, 878f, hintPaint);
        return upload(bitmap, width, height);
    }

    private static Bitmap[] loadEnvironmentThumbnails(Context context) {
        if (environmentThumbnails != null) {
            return environmentThumbnails;
        }
        Bitmap[] thumbs = new Bitmap[EnvironmentSpec.MAP_COUNT];
        for (int i = 0; i < thumbs.length; i++) {
            try (InputStream input = context.getAssets()
                    .open("environment/thumb_" + i + ".jpg")) {
                BitmapFactory.Options options = new BitmapFactory.Options();
                options.inScaled = false;
                options.inPreferredConfig = Bitmap.Config.ARGB_8888;
                thumbs[i] = BitmapFactory.decodeStream(input, null, options);
            } catch (Throwable ignored) {
            }
        }
        environmentThumbnails = thumbs;
        return thumbs;
    }

    private static void drawDockIcon(Canvas canvas, int index, float cx, float cy,
                                     float size, Paint paint) {
        final float r = size * 0.36f;
        switch (index) {
            case 0: {
                // Browser: a small globe.
                canvas.drawCircle(cx, cy, r, paint);
                RectF oval = new RectF(cx - r * 0.46f, cy - r, cx + r * 0.46f, cy + r);
                canvas.drawOval(oval, paint);
                canvas.drawLine(cx - r, cy, cx + r, cy, paint);
                break;
            }
            case 1: {
                // Settings: a gear.
                canvas.drawCircle(cx, cy, r * 0.62f, paint);
                canvas.drawCircle(cx, cy, r * 0.22f, paint);
                for (int i = 0; i < 8; i++) {
                    double angle = Math.PI * 2.0 * i / 8.0;
                    float cos = (float) Math.cos(angle);
                    float sin = (float) Math.sin(angle);
                    canvas.drawLine(cx + cos * r * 0.78f, cy + sin * r * 0.78f,
                            cx + cos * r * 1.22f, cy + sin * r * 1.22f, paint);
                }
                break;
            }
            case 2: {
                // Help: a question mark inside a round outline.
                canvas.drawCircle(cx, cy, r, paint);
                Paint text = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
                text.setColor(paint.getColor());
                text.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
                text.setTextAlign(Paint.Align.CENTER);
                text.setTextSize(size * 0.72f);
                Paint.FontMetrics fm = text.getFontMetrics();
                canvas.drawText("?", cx, cy - (fm.ascent + fm.descent) / 2f, text);
                break;
            }
            case 3: {
                // Recenter: crosshair.
                canvas.drawCircle(cx, cy, r, paint);
                canvas.drawCircle(cx, cy, r * 0.34f, paint);
                canvas.drawLine(cx - r * 1.25f, cy, cx - r * 0.55f, cy, paint);
                canvas.drawLine(cx + r * 0.55f, cy, cx + r * 1.25f, cy, paint);
                canvas.drawLine(cx, cy - r * 1.25f, cx, cy - r * 0.55f, paint);
                canvas.drawLine(cx, cy + r * 0.55f, cx, cy + r * 1.25f, paint);
                break;
            }
            case 4: {
                // Environment: a VR headset.
                RectF goggles = new RectF(cx - r * 1.35f, cy - r * 0.65f,
                        cx + r * 1.35f, cy + r * 0.78f);
                canvas.drawRoundRect(goggles, r * 0.6f, r * 0.6f, paint);
                canvas.drawCircle(cx - r * 0.55f, cy + r * 0.05f, r * 0.28f, paint);
                canvas.drawCircle(cx + r * 0.55f, cy + r * 0.05f, r * 0.28f, paint);
                break;
            }
            case 5: {
                // VR background: a small landscape and sun.
                canvas.drawCircle(cx, cy - r * 0.18f, r * 0.44f, paint);
                canvas.drawLine(cx - r * 1.3f, cy + r * 0.62f,
                        cx + r * 1.3f, cy + r * 0.62f, paint);
                canvas.drawLine(cx - r * 1.05f, cy + r * 0.62f,
                        cx - r * 0.35f, cy - r * 0.08f, paint);
                canvas.drawLine(cx - r * 0.35f, cy - r * 0.08f,
                        cx + r * 0.15f, cy + r * 0.36f, paint);
                canvas.drawLine(cx + r * 0.15f, cy + r * 0.36f,
                        cx + r * 0.72f, cy - r * 0.2f, paint);
                canvas.drawLine(cx + r * 0.72f, cy - r * 0.2f,
                        cx + r * 1.08f, cy + r * 0.62f, paint);
                break;
            }
            case 6: {
                // Game: a small isometric cube.
                canvas.drawLine(cx, cy - r, cx + r, cy - r * 0.5f, paint);
                canvas.drawLine(cx + r, cy - r * 0.5f, cx, cy, paint);
                canvas.drawLine(cx, cy, cx - r, cy - r * 0.5f, paint);
                canvas.drawLine(cx - r, cy - r * 0.5f, cx, cy - r, paint);
                canvas.drawLine(cx - r, cy - r * 0.5f, cx - r, cy + r * 0.35f, paint);
                canvas.drawLine(cx + r, cy - r * 0.5f, cx + r, cy + r * 0.35f, paint);
                canvas.drawLine(cx, cy, cx, cy + r * 0.85f, paint);
                canvas.drawLine(cx - r, cy + r * 0.35f, cx, cy + r * 0.85f, paint);
                canvas.drawLine(cx, cy + r * 0.85f, cx + r, cy + r * 0.35f, paint);
                break;
            }
            case 7: {
                // One flat screen: a single monitor instead of the stereo pair.
                RectF screen = new RectF(cx - r * 1.18f, cy - r * 0.88f,
                        cx + r * 1.18f, cy + r * 0.55f);
                canvas.drawRoundRect(screen, r * 0.18f, r * 0.18f, paint);
                canvas.drawLine(cx, cy + r * 0.55f, cx, cy + r * 0.98f, paint);
                canvas.drawLine(cx - r * 0.48f, cy + r * 0.98f,
                        cx + r * 0.48f, cy + r * 0.98f, paint);
                break;
            }
            case 8:
            default: {
                // Exit: power symbol.
                RectF arc = new RectF(cx - r, cy - r, cx + r, cy + r);
                canvas.drawArc(arc, -60f, 300f, false, paint);
                canvas.drawLine(cx, cy - r * 1.15f, cx, cy - r * 0.10f, paint);
                break;
            }
        }
    }

    public static LabelTexture createSettingsPanel(Context context, Settings settings) {
        final int width = SettingsSpec.WIDTH;
        final int height = SettingsSpec.HEIGHT;
        Bitmap bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);
        drawCard(canvas, width, height, 0xF20A1122, 0x665CE1E6, 38f);

        Paint accent = new Paint(Paint.ANTI_ALIAS_FLAG);
        accent.setShader(new LinearGradient(0f, 50f, 0f, 130f,
                new int[]{0xFF5CE1E6, 0xFF8B7CFF}, null, Shader.TileMode.CLAMP));
        canvas.drawRoundRect(new RectF(46f, 50f, 56f, 130f), 5f, 5f, accent);

        Paint titlePaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
        titlePaint.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
        titlePaint.setColor(0xFFF5F8FF);
        String title = context.getString(R.string.vr_menu_settings_title);
        titlePaint.setTextSize(fitSize(titlePaint, title, width - 240f, 58f, 34f));
        canvas.drawText(title, 76f, 112f, titlePaint);

        drawSettingsClose(canvas, SettingsSpec.CLOSE_RECT);

        String[] labels = {
                context.getString(R.string.settings_ipd),
                context.getString(R.string.settings_screen_convergence),
                context.getString(R.string.settings_lens),
                context.getString(R.string.settings_scale),
                context.getString(R.string.settings_rotation),
                context.getString(R.string.hands_title),
                context.getString(R.string.settings_arcore),
                context.getString(R.string.settings_environment),
                context.getString(R.string.settings_screen_distance),
                context.getString(R.string.settings_screen_size),
                context.getString(R.string.settings_screen_offset_x),
                context.getString(R.string.settings_screen_offset_y),
                context.getString(R.string.settings_eye_vertical),
                context.getString(R.string.settings_swap_eyes)
        };
        String rotation = settings.getCameraRotation() < 0
                ? context.getString(R.string.rotation_auto)
                : context.getString(R.string.rotation_deg, settings.getCameraRotation());
        String[] values = {
                settings.getIpdMm() + " " + context.getString(R.string.unit_mm),
                context.getString(R.string.value_signed_percent,
                        settings.getScreenConvergencePercent()),
                settings.getLensPercent() + " %",
                settings.getScalePercent() + " %",
                rotation,
                context.getString(settings.isHandTracking()
                        ? R.string.settings_on : R.string.settings_off),
                context.getString(settings.isUseArCore()
                        ? R.string.settings_on : R.string.settings_off),
                settings.isVrEnvironment() ? "VR" : "AR",
                context.getString(R.string.value_cm, settings.getScreenDistanceCm()),
                context.getString(R.string.value_percent, settings.getScreenSizePercent()),
                context.getString(R.string.value_signed_cm, settings.getScreenOffsetXCm()),
                context.getString(R.string.value_signed_cm, settings.getScreenOffsetYCm()),
                context.getString(R.string.value_signed_mm, settings.getEyeVerticalMm()),
                context.getString(settings.isSwapEyes()
                        ? R.string.settings_on : R.string.settings_off)
        };

        Paint labelPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
        labelPaint.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        labelPaint.setColor(0xFFE9F1FF);
        Paint valuePaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
        valuePaint.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        valuePaint.setColor(0xFFE9F1FF);
        valuePaint.setTextAlign(Paint.Align.CENTER);
        Paint buttonFill = new Paint(Paint.ANTI_ALIAS_FLAG);
        buttonFill.setColor(0xE6131C31);
        Paint buttonStroke = new Paint(Paint.ANTI_ALIAS_FLAG);
        buttonStroke.setStyle(Paint.Style.STROKE);
        buttonStroke.setStrokeWidth(2.5f);
        buttonStroke.setColor(0x805CE1E6);
        Paint buttonText = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
        buttonText.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        buttonText.setColor(0xFFF5F8FF);
        buttonText.setTextAlign(Paint.Align.CENTER);

        int controlIndex = 0;
        for (int i = 0; i < SettingsSpec.ROW_TOPS.length; i++) {
            float top = SettingsSpec.ROW_TOPS[i];
            float bottom = top + SettingsSpec.ROW_HEIGHT;
            boolean stepper = SettingsSpec.ROW_STEPPER[i];
            float labelRight = stepper ? 554f : 724f;
            labelPaint.setTextSize(fitSize(labelPaint, labels[i], labelRight - 64f, 32f, 21f));
            Paint.FontMetrics lfm = labelPaint.getFontMetrics();
            float labelBaseline = (top + bottom) * 0.5f - (lfm.ascent + lfm.descent) * 0.5f;
            canvas.drawText(labels[i], 64f, labelBaseline, labelPaint);
            buttonText.setColor(0xFFF5F8FF);

            if (stepper) {
                valuePaint.setTextSize(fitSize(valuePaint, values[i], 170f, 32f, 22f));
                Paint.FontMetrics vfm = valuePaint.getFontMetrics();
                float valueBaseline = (top + bottom) * 0.5f - (vfm.ascent + vfm.descent) * 0.5f;
                canvas.drawText(values[i], 662f, valueBaseline, valuePaint);
                drawSettingsButton(canvas, SettingsSpec.CONTROL_RECTS[controlIndex],
                        "-", buttonText, buttonFill, buttonStroke, 40f);
                drawSettingsButton(canvas, SettingsSpec.CONTROL_RECTS[controlIndex + 1],
                        "+", buttonText, buttonFill, buttonStroke, 40f);
                controlIndex += 2;
            } else {
                float[] rect = SettingsSpec.CONTROL_RECTS[controlIndex];
                if (i == 7) {
                    buttonText.setColor(settings.isVrEnvironment()
                            ? 0xFFFFC857 : 0xFF5CE1E6);
                }
                drawSettingsButton(canvas, rect, values[i], buttonText,
                        buttonFill, buttonStroke, 30f);
                controlIndex++;
            }
        }

        Paint notePaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
        notePaint.setTypeface(Typeface.create("sans-serif", Typeface.NORMAL));
        notePaint.setColor(0xFF9FB2D0);
        String note = context.getString(R.string.settings_footer_note);
        notePaint.setTextSize(fitSize(notePaint, note, width - 130f, 22f, 16f));
        canvas.drawText(note, 64f, height - 36f, notePaint);
        return upload(bitmap, width, height);
    }

    private static void drawSettingsButton(Canvas canvas, float[] r, String text,
                                           Paint textPaint, Paint fill, Paint stroke,
                                           float textSize) {
        RectF rect = new RectF(r[0], r[1], r[2], r[3]);
        canvas.drawRoundRect(rect, 18f, 18f, fill);
        canvas.drawRoundRect(rect, 18f, 18f, stroke);
        textPaint.setTextSize(fitSize(textPaint, text, rect.width() - 18f,
                textSize, 16f));
        Paint.FontMetrics fm = textPaint.getFontMetrics();
        float baseline = rect.centerY() - (fm.ascent + fm.descent) / 2f;
        canvas.drawText(text, rect.centerX(), baseline, textPaint);
    }

    public static LabelTexture createGamesPanel(Context context) {
        final int width = GamesSpec.WIDTH;
        final int height = GamesSpec.HEIGHT;
        Bitmap bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);
        drawCard(canvas, width, height, 0xF20A1122, 0x665CE1E6, 38f);

        Paint accent = new Paint(Paint.ANTI_ALIAS_FLAG);
        accent.setShader(new LinearGradient(0f, 50f, 0f, 130f,
                new int[]{0xFF5CE1E6, 0xFF8B7CFF}, null, Shader.TileMode.CLAMP));
        canvas.drawRoundRect(new RectF(46f, 50f, 56f, 130f), 5f, 5f, accent);

        Paint titlePaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
        titlePaint.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
        titlePaint.setColor(0xFFF5F8FF);
        String title = context.getString(R.string.games_title);
        titlePaint.setTextSize(fitSize(titlePaint, title, width - 240f, 58f, 34f));
        canvas.drawText(title, 76f, 112f, titlePaint);
        drawSettingsClose(canvas, GamesSpec.CLOSE_RECT);

        String[] titles = {
                context.getString(R.string.games_sandbox_title),
                context.getString(R.string.games_shooter_title),
                context.getString(R.string.games_drawing_title),
                context.getString(R.string.games_climb_title)
        };
        String[] descriptions = {
                context.getString(R.string.games_sandbox_desc),
                context.getString(R.string.games_shooter_desc),
                context.getString(R.string.games_drawing_desc),
                context.getString(R.string.games_climb_desc)
        };
        int[] accents = {0xFF5CE1E6, 0xFFFFC857, 0xFF8B7CFF, 0xFF6FE39A};
        for (int i = 0; i < GamesSpec.OPTION_RECTS.length; i++) {
            float[] r = GamesSpec.OPTION_RECTS[i];
            RectF rect = new RectF(r[0], r[1], r[2], r[3]);
            Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
            fill.setColor(0xE6131C31);
            canvas.drawRoundRect(rect, 26f, 26f, fill);
            Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
            stroke.setStyle(Paint.Style.STROKE);
            stroke.setStrokeWidth(3f);
            stroke.setColor(accents[i]);
            canvas.drawRoundRect(rect, 26f, 26f, stroke);

            Paint icon = new Paint(Paint.ANTI_ALIAS_FLAG);
            icon.setColor(accents[i]);
            icon.setStyle(Paint.Style.STROKE);
            icon.setStrokeWidth(7f);
            icon.setStrokeCap(Paint.Cap.ROUND);
            icon.setStrokeJoin(Paint.Join.ROUND);
            drawGameIcon(canvas, icon, i, rect.left + 68f, rect.centerY());

            float textLeft = rect.left + 132f;
            float textWidth = rect.width() - 156f;

            Paint cardTitle = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
            cardTitle.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
            cardTitle.setColor(accents[i]);
            cardTitle.setTextSize(fitSize(cardTitle, titles[i], textWidth, 40f, 26f));
            Paint.FontMetrics fm = cardTitle.getFontMetrics();
            float baseline = rect.top + 64f - (fm.ascent + fm.descent) / 2f;
            canvas.drawText(titles[i], textLeft, baseline, cardTitle);

            TextPaint descriptionPaint = new TextPaint(
                    Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
            descriptionPaint.setTypeface(Typeface.create("sans-serif", Typeface.NORMAL));
            descriptionPaint.setColor(0xFFC9D6EE);
            descriptionPaint.setTextSize(28f);
            StaticLayout layout = null;
            for (float size = 28f; size >= 20f; size -= 1f) {
                descriptionPaint.setTextSize(size);
                layout = buildLayout(descriptions[i], descriptionPaint,
                        (int) textWidth);
                if (layout.getHeight() <= 132f) {
                    break;
                }
            }
            if (layout != null) {
                canvas.save();
                canvas.translate(textLeft, rect.top + 96f);
                layout.draw(canvas);
                canvas.restore();
            }
        }

        Paint hint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
        hint.setTypeface(Typeface.create("sans-serif", Typeface.NORMAL));
        hint.setColor(0xFF9FB2D0);
        String hintText = context.getString(R.string.games_hint);
        hint.setTextSize(fitSize(hint, hintText, width - 130f, 24f, 18f));
        canvas.drawText(hintText, 64f, height - 36f, hint);
        return upload(bitmap, width, height);
    }

    private static void drawGameIcon(Canvas canvas, Paint icon, int index,
                                     float cx, float cy) {
        if (index == 0) {
            float s = 34f;
            canvas.drawLine(cx, cy - s, cx + s, cy - s * 0.5f, icon);
            canvas.drawLine(cx + s, cy - s * 0.5f, cx, cy, icon);
            canvas.drawLine(cx, cy, cx - s, cy - s * 0.5f, icon);
            canvas.drawLine(cx - s, cy - s * 0.5f, cx, cy - s, icon);
            canvas.drawLine(cx - s, cy - s * 0.5f, cx - s, cy + s * 0.35f, icon);
            canvas.drawLine(cx + s, cy - s * 0.5f, cx + s, cy + s * 0.35f, icon);
            canvas.drawLine(cx, cy, cx, cy + s * 0.85f, icon);
            canvas.drawLine(cx - s, cy + s * 0.35f, cx, cy + s * 0.85f, icon);
            canvas.drawLine(cx, cy + s * 0.85f, cx + s, cy + s * 0.35f, icon);
        } else if (index == 1) {
            canvas.drawCircle(cx, cy, 32f, icon);
            canvas.drawCircle(cx, cy, 12f, icon);
            canvas.drawLine(cx - 44f, cy, cx - 21f, cy, icon);
            canvas.drawLine(cx + 21f, cy, cx + 44f, cy, icon);
            canvas.drawLine(cx, cy - 44f, cx, cy - 21f, icon);
            canvas.drawLine(cx, cy + 21f, cx, cy + 44f, icon);
        } else if (index == 2) {
            // Drawing: a diagonal pencil.
            canvas.drawLine(cx - 23f, cy + 23f, cx + 22f, cy - 22f, icon);
            canvas.drawLine(cx - 14f, cy + 31f, cx + 30f, cy - 13f, icon);
            canvas.drawLine(cx - 14f, cy + 31f, cx - 23f, cy + 23f, icon);
            canvas.drawLine(cx + 30f, cy - 13f, cx + 22f, cy - 22f, icon);
            canvas.drawLine(cx - 23f, cy + 23f, cx - 30f, cy + 30f, icon);
        } else {
            // Climbing: a mountain peak with a flag.
            canvas.drawLine(cx - 42f, cy + 30f, cx - 12f, cy - 34f, icon);
            canvas.drawLine(cx - 12f, cy - 34f, cx + 6f, cy - 4f, icon);
            canvas.drawLine(cx + 6f, cy - 4f, cx + 23f, cy - 27f, icon);
            canvas.drawLine(cx + 23f, cy - 27f, cx + 43f, cy + 30f, icon);
            canvas.drawLine(cx - 42f, cy + 30f, cx + 43f, cy + 30f, icon);
            canvas.drawLine(cx - 21f, cy - 18f, cx - 12f, cy - 3f, icon);
            canvas.drawLine(cx - 12f, cy - 3f, cx - 1f, cy - 19f, icon);
            canvas.drawLine(cx - 21f, cy - 18f, cx - 1f, cy - 19f, icon);
            canvas.drawLine(cx + 4f, cy - 36f, cx + 4f, cy - 52f, icon);
            canvas.drawLine(cx + 4f, cy - 52f, cx + 20f, cy - 46f, icon);
            canvas.drawLine(cx + 20f, cy - 46f, cx + 4f, cy - 40f, icon);
        }
    }

    public static LabelTexture createDrawingBackground(Context context,
                                                       int selectedColorIndex,
                                                       boolean eraserSelected) {
        final int width = DrawingSpec.WIDTH;
        final int height = DrawingSpec.HEIGHT;
        Bitmap bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);
        drawCard(canvas, width, height, 0xE60A1122, 0x805CE1E6, 34f);

        Paint header = new Paint(Paint.ANTI_ALIAS_FLAG);
        header.setColor(0xF2131C31);
        canvas.drawRoundRect(new RectF(10f, 10f, width - 10f,
                DrawingSpec.TOOLBAR_HEIGHT), 26f, 26f, header);

        Paint accent = new Paint(Paint.ANTI_ALIAS_FLAG);
        accent.setColor(0xFF5CE1E6);
        accent.setStrokeWidth(3f);
        canvas.drawLine(34f, DrawingSpec.TOOLBAR_HEIGHT, width - 34f,
                DrawingSpec.TOOLBAR_HEIGHT, accent);

        Paint titlePaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
        titlePaint.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
        titlePaint.setColor(0xFFF5F8FF);
        String title = context.getString(R.string.drawing_title);
        titlePaint.setTextSize(fitSize(titlePaint, title, 150f, 48f, 30f));
        canvas.drawText(title, 38f, 86f, titlePaint);
        Paint subtitle = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
        subtitle.setTypeface(Typeface.create("sans-serif", Typeface.NORMAL));
        subtitle.setColor(0xFF9FB2D0);
        String hintText = context.getString(R.string.drawing_wall_hint);
        subtitle.setTextSize(fitSize(subtitle, hintText, 500f, 19f, 15f));
        canvas.drawText(hintText, 38f, 116f, subtitle);

        Paint edge = new Paint(Paint.ANTI_ALIAS_FLAG);
        edge.setStyle(Paint.Style.STROKE);
        edge.setStrokeWidth(4f);
        for (int i = 0; i < DrawingSpec.SWATCH_RECTS.length; i++) {
            float[] r = DrawingSpec.SWATCH_RECTS[i];
            RectF rect = new RectF(r[0], r[1], r[2], r[3]);
            Paint swatch = new Paint(Paint.ANTI_ALIAS_FLAG);
            swatch.setColor(DrawingSpec.COLORS[i]);
            canvas.drawRoundRect(rect, 16f, 16f, swatch);
            boolean selected = !eraserSelected && i == selectedColorIndex;
            edge.setStrokeWidth(selected ? 9f : 4f);
            edge.setColor(selected ? 0xFFFFFFFF : 0xCCE9F1FF);
            canvas.drawRoundRect(rect, 16f, 16f, edge);
        }

        Paint buttonFill = new Paint(Paint.ANTI_ALIAS_FLAG);
        buttonFill.setColor(0xCC131C31);
        Paint buttonEdge = new Paint(Paint.ANTI_ALIAS_FLAG);
        buttonEdge.setStyle(Paint.Style.STROKE);
        buttonEdge.setStrokeWidth(3f);
        buttonEdge.setColor(0xAA5CE1E6);
        Paint buttonText = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
        buttonText.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        buttonText.setColor(0xFFE9F1FF);
        buttonText.setTextAlign(Paint.Align.CENTER);

        RectF eraser = new RectF(DrawingSpec.ERASER_RECT[0], DrawingSpec.ERASER_RECT[1],
                DrawingSpec.ERASER_RECT[2], DrawingSpec.ERASER_RECT[3]);
        canvas.drawRoundRect(eraser, 18f, 18f, buttonFill);
        buttonEdge.setStrokeWidth(eraserSelected ? 8f : 3f);
        buttonEdge.setColor(eraserSelected ? 0xFFFFFFFF : 0xAA5CE1E6);
        canvas.drawRoundRect(eraser, 18f, 18f, buttonEdge);
        String eraserText = context.getString(R.string.drawing_eraser);
        buttonText.setTextSize(fitSize(buttonText, eraserText, eraser.width() - 20f, 26f, 18f));
        Paint.FontMetrics efm = buttonText.getFontMetrics();
        canvas.drawText(eraserText, eraser.centerX(),
                eraser.centerY() - (efm.ascent + efm.descent) / 2f, buttonText);

        RectF clear = new RectF(DrawingSpec.CLEAR_RECT[0], DrawingSpec.CLEAR_RECT[1],
                DrawingSpec.CLEAR_RECT[2], DrawingSpec.CLEAR_RECT[3]);
        canvas.drawRoundRect(clear, 18f, 18f, buttonFill);
        buttonEdge.setStrokeWidth(3f);
        buttonEdge.setColor(0xAA5CE1E6);
        canvas.drawRoundRect(clear, 18f, 18f, buttonEdge);
        String clearText = context.getString(R.string.drawing_clear);
        buttonText.setTextSize(fitSize(buttonText, clearText, clear.width() - 20f, 26f, 18f));
        Paint.FontMetrics cfm = buttonText.getFontMetrics();
        canvas.drawText(clearText, clear.centerX(),
                clear.centerY() - (cfm.ascent + cfm.descent) / 2f, buttonText);

        Paint grid = new Paint(Paint.ANTI_ALIAS_FLAG);
        grid.setColor(0x245CE1E6);
        grid.setStrokeWidth(2f);
        final float top = DrawingSpec.TOOLBAR_HEIGHT + 8f;
        final float bottom = height - 20f;
        final float left = 26f;
        final float right = width - 26f;
        for (float x = left; x <= right; x += 64f) {
            canvas.drawLine(x, top, x, bottom, grid);
        }
        for (float y = top; y <= bottom; y += 64f) {
            canvas.drawLine(left, y, right, y, grid);
        }
        Paint border = new Paint(Paint.ANTI_ALIAS_FLAG);
        border.setStyle(Paint.Style.STROKE);
        border.setStrokeWidth(3f);
        border.setColor(0x665CE1E6);
        canvas.drawRect(left, top, right, bottom, border);
        return upload(bitmap, width, height);
    }

    private static void drawSettingsClose(Canvas canvas, float[] r) {
        RectF rect = new RectF(r[0], r[1], r[2], r[3]);
        Paint bg = new Paint(Paint.ANTI_ALIAS_FLAG);
        bg.setColor(0xF2131C31);
        canvas.drawRoundRect(rect, 26f, 26f, bg);
        bg.setStyle(Paint.Style.STROKE);
        bg.setStrokeWidth(3f);
        bg.setColor(0x805CE1E6);
        canvas.drawRoundRect(rect, 26f, 26f, bg);
        Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
        line.setColor(0xFFE9F1FF);
        line.setStrokeWidth(7f);
        line.setStrokeCap(Paint.Cap.ROUND);
        float cx = rect.centerX();
        float cy = rect.centerY();
        float d = 18f;
        canvas.drawLine(cx - d, cy - d, cx + d, cy + d, line);
        canvas.drawLine(cx + d, cy - d, cx - d, cy + d, line);
    }

    public static LabelTexture createHelp(Context context, String title, String hint,
                                          String body, String backLabel) {
        final int width = VrMenuSpec.MENU_WIDTH;
        final int height = VrMenuSpec.MENU_HEIGHT;
        Bitmap bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);
        drawCard(canvas, width, height, 0xF20A1122, 0x665CE1E6, 38f);

        Paint accent = new Paint(Paint.ANTI_ALIAS_FLAG);
        accent.setShader(new LinearGradient(0f, 50f, 0f, 130f,
                new int[]{0xFF5CE1E6, 0xFF8B7CFF}, null, Shader.TileMode.CLAMP));
        canvas.drawRoundRect(new RectF(46f, 50f, 56f, 130f), 5f, 5f, accent);

        Paint titlePaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
        titlePaint.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
        titlePaint.setColor(0xFFF5F8FF);
        titlePaint.setTextSize(fitSize(titlePaint, title, width - 240f, 58f, 34f));
        canvas.drawText(title, 76f, 112f, titlePaint);

        Paint hintPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
        hintPaint.setTypeface(Typeface.create("sans-serif", Typeface.NORMAL));
        hintPaint.setColor(0xFFAFC0DE);
        hintPaint.setTextSize(fitSize(hintPaint, hint, width - 240f, 27f, 18f));
        canvas.drawText(hint, 76f, 158f, hintPaint);

        TextPaint bodyPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
        bodyPaint.setTypeface(Typeface.create("sans-serif", Typeface.NORMAL));
        bodyPaint.setColor(0xFFE9F1FF);
        StaticLayout layout = null;
        for (float size = 36f; size >= 20f; size -= 1f) {
            bodyPaint.setTextSize(size);
            layout = StaticLayout.Builder.obtain(body, 0, body.length(), bodyPaint, width - 140)
                    .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                    .setIncludePad(false)
                    .setLineSpacing(8f, 1f)
                    .build();
            if (layout.getHeight() <= height - 200f - 300f) {
                break;
            }
        }
        if (layout != null) {
            canvas.save();
            canvas.translate(70f, 190f);
            layout.draw(canvas);
            canvas.restore();
        }

        Paint buttonFill = new Paint(Paint.ANTI_ALIAS_FLAG);
        buttonFill.setColor(0xF2131C31);
        Paint buttonStroke = new Paint(Paint.ANTI_ALIAS_FLAG);
        buttonStroke.setStyle(Paint.Style.STROKE);
        buttonStroke.setStrokeWidth(3f);
        buttonStroke.setColor(0x805CE1E6);
        Paint labelPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
        labelPaint.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        labelPaint.setColor(0xFFF5F8FF);
        labelPaint.setTextAlign(Paint.Align.CENTER);
        drawMenuButton(canvas, 2, backLabel, buttonFill, buttonStroke, labelPaint);
        drawGrip(canvas);
        return upload(bitmap, width, height);
    }

    public static LabelTexture createMenuTab(Context context, String text) {
        final int width = VrMenuSpec.TAB_WIDTH;
        final int height = VrMenuSpec.TAB_HEIGHT;
        Bitmap bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);
        drawCard(canvas, width, height, 0xD90A1122, 0x995CE1E6, 42f);

        Paint iconPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        iconPaint.setColor(0xFF5CE1E6);
        iconPaint.setStrokeWidth(7f);
        iconPaint.setStrokeCap(Paint.Cap.ROUND);
        canvas.drawLine(52f, 56f, 112f, 56f, iconPaint);
        canvas.drawLine(52f, 80f, 112f, 80f, iconPaint);
        canvas.drawLine(52f, 104f, 112f, 104f, iconPaint);

        Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
        textPaint.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        textPaint.setColor(0xFFF5F8FF);
        textPaint.setTextSize(fitSize(textPaint, text, width - 180f, 54f, 32f));
        Paint.FontMetrics fm = textPaint.getFontMetrics();
        float baseline = height / 2f - (fm.ascent + fm.descent) / 2f;
        canvas.drawText(text, 136f, baseline, textPaint);
        return upload(bitmap, width, height);
    }

    public static LabelTexture createResizeGrip() {
        final int size = 96;
        Bitmap bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);
        RectF rect = new RectF(6f, 6f, size - 6f, size - 6f);

        Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        fill.setColor(0xCC0A1122);
        canvas.drawRoundRect(rect, 20f, 20f, fill);

        Paint border = new Paint(Paint.ANTI_ALIAS_FLAG);
        border.setStyle(Paint.Style.STROKE);
        border.setStrokeWidth(4f);
        border.setColor(0xCC5CE1E6);
        canvas.drawRoundRect(rect, 20f, 20f, border);

        Paint grip = new Paint(Paint.ANTI_ALIAS_FLAG);
        grip.setColor(0xFFE9F1FF);
        grip.setStrokeWidth(7f);
        grip.setStrokeCap(Paint.Cap.ROUND);
        canvas.drawLine(36f, 80f, 80f, 36f, grip);
        canvas.drawLine(54f, 80f, 80f, 54f, grip);
        canvas.drawLine(72f, 80f, 80f, 72f, grip);
        return upload(bitmap, size, size);
    }

    private static StaticLayout buildLayout(String text, TextPaint paint, int width) {
        return StaticLayout.Builder.obtain(text, 0, text.length(), paint, width)
                .setAlignment(Layout.Alignment.ALIGN_CENTER)
                .setIncludePad(false)
                .setLineSpacing(7f, 1f)
                .build();
    }

    private static void drawMenuButton(Canvas canvas, int index, String text,
                                       Paint buttonFill, Paint buttonStroke, Paint labelPaint) {
        float[] r = VrMenuSpec.BUTTON_RECTS[index];
        RectF rect = new RectF(r[0], r[1], r[2], r[3]);
        canvas.drawRoundRect(rect, 32f, 32f, buttonFill);
        canvas.drawRoundRect(rect, 32f, 32f, buttonStroke);
        labelPaint.setTextSize(fitSize(labelPaint, text, rect.width() - 44f, 42f, 24f));
        Paint.FontMetrics fm = labelPaint.getFontMetrics();
        float baseline = rect.centerY() - (fm.ascent + fm.descent) / 2f;
        canvas.drawText(text, rect.centerX(), baseline, labelPaint);
    }

    private static void drawGrip(Canvas canvas) {
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        paint.setColor(0x995CE1E6);
        paint.setStrokeWidth(7f);
        paint.setStrokeCap(Paint.Cap.ROUND);
        final float x1 = 930f;
        final float x2 = 970f;
        final float y = 84f;
        canvas.drawLine(x1, y - 12f, x2, y - 12f, paint);
        canvas.drawLine(x1, y, x2, y, paint);
        canvas.drawLine(x1, y + 12f, x2, y + 12f, paint);
    }

    private static void drawCard(Canvas canvas, int width, int height,
                                 int fill, int stroke, float radius) {
        Paint bg = new Paint(Paint.ANTI_ALIAS_FLAG);
        bg.setColor(fill);
        RectF rect = new RectF(2f, 2f, width - 2f, height - 2f);
        canvas.drawRoundRect(rect, radius, radius, bg);
        bg.setStyle(Paint.Style.STROKE);
        bg.setStrokeWidth(2f);
        bg.setColor(stroke);
        canvas.drawRoundRect(rect, radius, radius, bg);
    }

    private static float fitSize(Paint paint, String text, float maxWidth,
                                 float maxSize, float minSize) {
        float size = maxSize;
        paint.setTextSize(size);
        while (paint.measureText(text) > maxWidth && size > minSize) {
            size -= 1f;
            paint.setTextSize(size);
        }
        return size;
    }

    private static LabelTexture upload(Bitmap bitmap, int width, int height) {
        int[] ids = new int[1];
        GLES20.glGenTextures(1, ids, 0);
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, ids[0]);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER,
                GLES20.GL_LINEAR);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER,
                GLES20.GL_LINEAR);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S,
                GLES20.GL_CLAMP_TO_EDGE);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T,
                GLES20.GL_CLAMP_TO_EDGE);
        GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bitmap, 0);
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0);
        bitmap.recycle();
        return new LabelTexture(ids[0], width, height);
    }
}
