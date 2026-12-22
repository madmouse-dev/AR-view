package com.arview.cardboard.ui;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;

import java.util.ArrayList;
import java.util.List;

/** A short message on a dark pill: hints, warnings and game scores. */
public final class Chip extends Panel {
    private static final float SIZE = 46f;
    private static final float LINE = 62f;
    private static final float MAX_TEXT = 1040f;

    private String text = "";
    /** Size of the pill around the current text. */
    public float pillWidth;
    public float pillHeight;

    public Chip(Theme theme) {
        super(theme, 1160, 300);
    }

    public void setText(String value) {
        if (!value.equals(text)) {
            text = value;
            invalidate();
        }
    }

    @Override
    protected void draw(Canvas c) {
        List<String> lines = new ArrayList<>();
        String line = "";
        for (String word : text.split(" ")) {
            String longer = line.isEmpty() ? word : line + " " + word;
            if (!line.isEmpty() && theme.measure(longer, SIZE, true) > MAX_TEXT) {
                lines.add(line);
                line = word;
            } else {
                line = longer;
            }
        }
        lines.add(line);
        float widest = 0f;
        for (String l : lines) {
            widest = Math.max(widest, theme.measure(l, SIZE, true));
        }
        pillWidth = Math.min(width, widest + 104);
        pillHeight = Math.min(height, lines.size() * LINE + 50);
        float left = (width - pillWidth) / 2f;
        float top = (height - pillHeight) / 2f;
        theme.round(c, new RectF(left, top, left + pillWidth, top + pillHeight),
                Math.min(56f, pillHeight / 2f), Theme.PANEL);
        for (int i = 0; i < lines.size(); i++) {
            theme.text(c, lines.get(i), width / 2f, top + 25 + LINE * (i + 0.5f), SIZE,
                    Theme.TEXT, true, Paint.Align.CENTER, MAX_TEXT + 20);
        }
    }
}
