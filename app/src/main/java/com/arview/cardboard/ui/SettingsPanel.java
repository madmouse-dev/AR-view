package com.arview.cardboard.ui;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;

import com.arview.cardboard.R;
import com.arview.cardboard.Settings;

import java.util.List;

/** All settings in three tabs. Changes apply at once. */
public final class SettingsPanel extends Panel {
    public interface Listener {
        void onSettingChanged();

        void onHelp();

        void onReset();
    }

    private static final int TAB = 100;
    private static final int MINUS = 200;
    private static final int PLUS = 300;
    private static final int ROW = 400;
    private static final long CONFIRM_MS = 3000L;

    private final Listener listener;
    private final List<SettingItem.Group> groups;
    private final SettingItem help = SettingItem.action(R.string.settings_help);
    private final SettingItem reset = SettingItem.action(R.string.settings_reset);
    private int tab;
    private long resetArmedMs;

    public SettingsPanel(Theme theme, Settings settings, Listener listener) {
        super(theme, 1200, 960);
        this.listener = listener;
        groups = SettingItem.catalog(theme.context, settings);
        List<SettingItem> system = groups.get(2).items;
        system.add(help);
        system.add(reset);
    }

    public void showTab(int index) {
        tab = index;
        invalidate();
    }

    @Override
    protected void draw(Canvas c) {
        theme.round(c, new RectF(0, 0, width, height), Theme.PANEL_RADIUS, Theme.PANEL);
        RectF bar = new RectF(48, 44, width - 48, 148);
        theme.round(c, bar, 52, Theme.TILE);
        float tabWidth = (bar.width() - 16) / groups.size();
        for (int i = 0; i < groups.size(); i++) {
            RectF r = new RectF(bar.left + 8 + i * tabWidth, bar.top + 8,
                    bar.left + 8 + (i + 1) * tabWidth, bar.bottom - 8);
            boolean active = i == tab;
            if (active) {
                theme.round(c, r, 44, Theme.ACTIVE);
            }
            theme.text(c, theme.string(groups.get(i).title), r.centerX(), r.centerY(), 42,
                    active ? Theme.ON_ACTIVE : Theme.TEXT, true, Paint.Align.CENTER,
                    r.width() - 20);
            target(TAB + i, r, 44).light = active;
        }

        List<SettingItem> items = groups.get(tab).items;
        for (int i = 0; i < items.size(); i++) {
            float top = 172 + i * 124;
            row(c, items.get(i), i, new RectF(48, top, width - 48, top + 124));
            if (i > 0) {
                theme.line(c, 72, top, width - 72, top, Theme.TILE);
            }
        }
        if (tab == 2) {
            theme.text(c, theme.string(R.string.settings_restart_note), width / 2f,
                    height - 92, 32, Theme.TEXT_2, false, Paint.Align.CENTER, width - 120);
        }
    }

    private void row(Canvas c, SettingItem item, int index, RectF r) {
        float y = r.centerY();
        boolean armed = item == reset && isArmed();
        theme.text(c, theme.string(armed ? R.string.confirm_again : item.title), r.left + 24, y,
                44, item == reset ? Theme.DANGER : Theme.TEXT, false, Paint.Align.LEFT,
                item.kind == SettingItem.Kind.STEP ? 560 : 780);
        float right = r.right - 16;
        switch (item.kind) {
            case STEP:
                step(c, MINUS + index, R.drawable.ic_minus, right - 400, y,
                        item.get() > item.min);
                theme.text(c, item.text(), right - 222, y, 42, Theme.TEXT, true,
                        Paint.Align.CENTER, 240);
                step(c, PLUS + index, R.drawable.ic_plus, right - 44, y,
                        item.get() < item.max);
                break;
            case TOGGLE:
                boolean on = item.get() == 1;
                RectF track = new RectF(right - 128, y - 38, right, y + 38);
                theme.round(c, track, 38, on ? Theme.ACTIVE : Theme.TILE_STRONG);
                theme.circle(c, on ? track.right - 38 : track.left + 38, y, 29,
                        on ? Theme.ON_ACTIVE : Theme.TEXT_2);
                target(ROW + index, inset(r), 28);
                break;
            case CHOICE:
                theme.text(c, item.text(), right, y, 42, Theme.TEXT, true, Paint.Align.RIGHT,
                        300);
                target(ROW + index, inset(r), 28);
                break;
            default:
                if (item != reset) {
                    theme.icon(c, R.drawable.ic_forward, right - 24, y, 48, Theme.TEXT_2);
                }
                target(ROW + index, inset(r), 28);
                break;
        }
    }

    private static RectF inset(RectF r) {
        return new RectF(r.left, r.top + 8, r.right, r.bottom - 8);
    }

    private void step(Canvas c, int id, int icon, float cx, float cy, boolean enabled) {
        RectF r = new RectF(cx - 46, cy - 46, cx + 46, cy + 46);
        theme.circle(c, cx, cy, 46, Theme.TILE);
        theme.icon(c, icon, cx, cy, 52, enabled ? Theme.TEXT : 0x50FFFFFF);
        target(id, r, 46).repeat = true;
    }

    private boolean isArmed() {
        return now() - resetArmedMs < CONFIRM_MS && resetArmedMs != 0L;
    }

    /** Takes the "press again" label back when its time is over. */
    public void tick() {
        if (resetArmedMs != 0L && !isArmed()) {
            resetArmedMs = 0L;
            invalidate();
        }
    }

    private static long now() {
        return android.os.SystemClock.uptimeMillis();
    }

    @Override
    public void press(int id, float x, float y) {
        if (id >= TAB && id < TAB + groups.size()) {
            tab = id - TAB;
            resetArmedMs = 0L;
            invalidate();
            return;
        }
        List<SettingItem> items = groups.get(tab).items;
        SettingItem item = items.get(id % 100);
        if (item == help) {
            listener.onHelp();
        } else if (item == reset) {
            if (isArmed()) {
                resetArmedMs = 0L;
                listener.onReset();
            } else {
                resetArmedMs = now();
            }
        } else {
            int before = item.get();
            item.change(id >= MINUS && id < MINUS + 100 ? -1 : 1);
            if (item.get() != before) {
                listener.onSettingChanged();
            }
        }
        invalidate();
    }
}
