package com.arview.cardboard.ui;

import android.content.Context;

import com.arview.cardboard.R;
import com.arview.cardboard.Settings;

import java.util.ArrayList;
import java.util.List;

/** One setting. The headset and the phone screen are built from the same list. */
public final class SettingItem {
    public enum Kind {STEP, TOGGLE, CHOICE, ACTION}

    public interface Getter {
        int get();
    }

    public interface Setter {
        void set(int value);
    }

    public interface Format {
        String format(int value);
    }

    public static final class Group {
        public final int title;
        public final List<SettingItem> items = new ArrayList<>();

        Group(int title) {
            this.title = title;
        }
    }

    public final Kind kind;
    public final int title;
    public final int hint;
    public final int min;
    public final int max;
    public final int step;
    private final Getter getter;
    private final Setter setter;
    private final Format format;

    private SettingItem(Kind kind, int title, int hint, int min, int max, int step,
                        Getter getter, Setter setter, Format format) {
        this.kind = kind;
        this.title = title;
        this.hint = hint;
        this.min = min;
        this.max = max;
        this.step = step;
        this.getter = getter;
        this.setter = setter;
        this.format = format;
    }

    public int get() {
        return getter.get();
    }

    public void set(int value) {
        setter.set(Math.max(min, Math.min(max, value)));
    }

    public void change(int direction) {
        switch (kind) {
            case STEP:
                set(get() + direction * step);
                break;
            case TOGGLE:
                set(1 - get());
                break;
            case CHOICE:
                int next = get() + step;
                set(next > max ? min : next);
                break;
            default:
                break;
        }
    }

    public String text() {
        return format.format(get());
    }

    private static SettingItem step(int title, int hint, int min, int max, int step,
                                    Getter getter, Setter setter, Format format) {
        return new SettingItem(Kind.STEP, title, hint, min, max, step, getter, setter, format);
    }

    private static SettingItem toggle(int title, int hint, Getter getter, Setter setter) {
        return new SettingItem(Kind.TOGGLE, title, hint, 0, 1, 1, getter, setter, v -> "");
    }

    public static List<Group> catalog(Context context, Settings s) {
        Format cm = v -> context.getString(R.string.value_cm, v);
        Format metres = v -> context.getString(R.string.value_m, v / 100f);
        Format percent = v -> context.getString(R.string.value_percent, v);
        Format mm = v -> context.getString(R.string.value_mm, v);
        Format signedCm = v -> v == 0 ? cm.format(0)
                : context.getString(R.string.value_signed_cm, v);
        Format signedMm = v -> v == 0 ? mm.format(0)
                : context.getString(R.string.value_signed_mm, v);
        Format signedPercent = v -> v == 0 ? percent.format(0)
                : context.getString(R.string.value_signed_percent, v);

        Group screen = new Group(R.string.settings_tab_screen);
        screen.items.add(step(R.string.settings_distance, R.string.settings_distance_hint,
                Settings.MIN_SCREEN_DISTANCE_CM, Settings.MAX_SCREEN_DISTANCE_CM, 25,
                s::getScreenDistanceCm, s::setScreenDistanceCm, metres));
        screen.items.add(step(R.string.settings_size, R.string.settings_size_hint,
                Settings.MIN_SCREEN_SIZE_PCT, Settings.MAX_SCREEN_SIZE_PCT, 5,
                s::getScreenSizePercent, s::setScreenSizePercent, percent));
        screen.items.add(step(R.string.settings_offset_x, R.string.settings_offset_x_hint,
                Settings.MIN_SCREEN_OFFSET_CM, Settings.MAX_SCREEN_OFFSET_CM, 2,
                s::getScreenOffsetXCm, s::setScreenOffsetXCm, signedCm));
        screen.items.add(step(R.string.settings_offset_y, R.string.settings_offset_y_hint,
                Settings.MIN_SCREEN_OFFSET_CM, Settings.MAX_SCREEN_OFFSET_CM, 2,
                s::getScreenOffsetYCm, s::setScreenOffsetYCm, signedCm));
        screen.items.add(toggle(R.string.settings_mono, R.string.settings_mono_hint,
                () -> s.isMonoView() ? 1 : 0, v -> s.setMonoView(v == 1)));

        Group lenses = new Group(R.string.settings_tab_lenses);
        lenses.items.add(step(R.string.settings_ipd, R.string.settings_ipd_hint,
                Settings.MIN_IPD_MM, Settings.MAX_IPD_MM, 1,
                s::getIpdMm, s::setIpdMm, mm));
        lenses.items.add(step(R.string.settings_convergence, R.string.settings_convergence_hint,
                Settings.MIN_SCREEN_CONVERGENCE_PCT, Settings.MAX_SCREEN_CONVERGENCE_PCT, 1,
                s::getScreenConvergencePercent, s::setScreenConvergencePercent, signedPercent));
        lenses.items.add(step(R.string.settings_lens, R.string.settings_lens_hint,
                0, 60, 2, s::getLensPercent, s::setLensPercent, percent));
        lenses.items.add(step(R.string.settings_scale, R.string.settings_scale_hint,
                80, 120, 2, s::getScalePercent, s::setScalePercent, percent));
        lenses.items.add(step(R.string.settings_eye_vertical,
                R.string.settings_eye_vertical_hint,
                Settings.MIN_EYE_VERTICAL_MM, Settings.MAX_EYE_VERTICAL_MM, 1,
                s::getEyeVerticalMm, s::setEyeVerticalMm, signedMm));
        lenses.items.add(toggle(R.string.settings_swap_eyes, R.string.settings_swap_eyes_hint,
                () -> s.isSwapEyes() ? 1 : 0, v -> s.setSwapEyes(v == 1)));

        Group system = new Group(R.string.settings_tab_system);
        system.items.add(toggle(R.string.settings_hands, R.string.settings_hands_hint,
                () -> s.isHandTracking() ? 1 : 0, v -> s.setHandTracking(v == 1)));
        system.items.add(toggle(R.string.settings_arcore, R.string.settings_arcore_hint,
                () -> s.isUseArCore() ? 1 : 0, v -> s.setUseArCore(v == 1)));
        system.items.add(new SettingItem(Kind.CHOICE, R.string.settings_rotation,
                R.string.settings_rotation_hint, -90, 270, 90,
                () -> s.getCameraRotation() < 0 ? -90 : s.getCameraRotation(),
                v -> s.setCameraRotation(v < 0 ? -1 : v),
                v -> v < 0 ? context.getString(R.string.rotation_auto)
                        : context.getString(R.string.rotation_deg, v)));

        List<Group> groups = new ArrayList<>();
        groups.add(screen);
        groups.add(lenses);
        groups.add(system);
        return groups;
    }

    /** A row that only does something, such as the reset. */
    static SettingItem action(int title) {
        return new SettingItem(Kind.ACTION, title, 0, 0, 0, 0, () -> 0, v -> {
        }, v -> "");
    }
}
