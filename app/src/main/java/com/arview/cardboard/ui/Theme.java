package com.arview.cardboard.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.text.TextUtils;

/** Colours and drawing helpers of every window inside the headset. */
public final class Theme {
    public static final int PANEL = 0xF0141416;
    public static final int TILE = 0x14FFFFFF;
    public static final int TILE_STRONG = 0x24FFFFFF;
    public static final int ACTIVE = 0xFFF7F7F8;
    public static final int ON_ACTIVE = 0xFF141416;
    public static final int TEXT = 0xFFF7F7F8;
    public static final int TEXT_2 = 0xFFA8A8B0;
    public static final int DANGER = 0xFFFF6961;
    public static final float PANEL_RADIUS = 56f;

    private static final Typeface REGULAR = Typeface.create("sans-serif", Typeface.NORMAL);
    private static final Typeface MEDIUM =
            Typeface.create("sans-serif-medium", Typeface.NORMAL);

    public final Context context;
    private final android.text.TextPaint text =
            new android.text.TextPaint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);

    public Theme(Context context) {
        this.context = context;
    }

    public String string(int id, Object... args) {
        return context.getString(id, args);
    }

    public void round(Canvas c, RectF rect, float radius, int color) {
        fill.setStyle(Paint.Style.FILL);
        fill.setColor(color);
        c.drawRoundRect(rect, radius, radius, fill);
    }

    public void outline(Canvas c, RectF rect, float radius, float width, int color) {
        fill.setStyle(Paint.Style.STROKE);
        fill.setStrokeWidth(width);
        fill.setColor(color);
        c.drawRoundRect(rect, radius, radius, fill);
    }

    public void circle(Canvas c, float x, float y, float radius, int color) {
        fill.setStyle(Paint.Style.FILL);
        fill.setColor(color);
        c.drawCircle(x, y, radius, fill);
    }

    public void line(Canvas c, float x0, float y0, float x1, float y1, int color) {
        fill.setStyle(Paint.Style.STROKE);
        fill.setStrokeWidth(3f);
        fill.setColor(color);
        c.drawLine(x0, y0, x1, y1, fill);
    }

    /** Draws one line of text centred vertically on y; returns its width. */
    public float text(Canvas c, String value, float x, float y, float size, int color,
                      boolean medium, Paint.Align align, float maxWidth) {
        text.setTypeface(medium ? MEDIUM : REGULAR);
        text.setTextSize(size);
        text.setColor(color);
        text.setTextAlign(align);
        String shown = TextUtils.ellipsize(value, text, maxWidth,
                TextUtils.TruncateAt.END).toString();
        c.drawText(shown, x, y - (text.descent() + text.ascent()) * 0.5f, text);
        return text.measureText(shown);
    }

    public float measure(String value, float size, boolean medium) {
        text.setTypeface(medium ? MEDIUM : REGULAR);
        text.setTextSize(size);
        return text.measureText(value);
    }

    public void icon(Canvas c, int resId, float cx, float cy, float size, int color) {
        Drawable drawable = context.getDrawable(resId);
        if (drawable == null) {
            return;
        }
        drawable = drawable.mutate();
        drawable.setTint(color);
        int half = Math.round(size * 0.5f);
        drawable.setBounds(Math.round(cx) - half, Math.round(cy) - half,
                Math.round(cx) + half, Math.round(cy) + half);
        drawable.draw(c);
    }
}
