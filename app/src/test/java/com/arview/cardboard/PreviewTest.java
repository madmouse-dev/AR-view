package com.arview.cardboard;

import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Path;
import android.graphics.drawable.Drawable;

import com.arview.cardboard.ui.AppsPanel;
import com.arview.cardboard.ui.Chip;
import com.arview.cardboard.ui.DockPanel;
import com.arview.cardboard.ui.Drawing;
import com.arview.cardboard.ui.DrawingPanel;
import com.arview.cardboard.ui.EnvironmentPanel;
import com.arview.cardboard.ui.Panel;
import com.arview.cardboard.ui.SettingsPanel;
import com.arview.cardboard.ui.Theme;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.io.File;
import java.io.FileOutputStream;

/** Paints every headset window into build/previews and checks its targets. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, application = android.app.Application.class)
public class PreviewTest {
    private final Context context = RuntimeEnvironment.getApplication();
    private final Settings settings = new Settings(context);
    private Theme theme;

    @Before
    public void setUp() {
        theme = new Theme(context);
    }

    @Test
    public void paintsEveryWindow() throws Exception {
        DockPanel dock = new DockPanel(theme, id -> {
        });
        dock.setStatus("14:32", "84%");
        dock.setState(DockPanel.BROWSER, 0, false);
        save(dock, "dock");
        dock.setState(DockPanel.BROWSER, DockPanel.EXIT, true);
        save(dock, "dock_exit");

        SettingsPanel panel = settingsPanel();
        for (int tab = 0; tab < 3; tab++) {
            panel.showTab(tab);
            save(panel, "settings_" + tab);
        }
        AppsPanel apps = new AppsPanel(theme, id -> {
        });
        apps.setRunning(AppsPanel.SHOOTER);
        save(apps, "apps");
        settings.setVrEnvironment(true);
        settings.setBackgroundDimPercent(35);
        save(new EnvironmentPanel(theme, settings, () -> {
        }), "environment");
        save(new DrawingPanel(theme, new Drawing(context)), "drawing");
        Chip chip = new Chip(theme);
        chip.setText(context.getString(R.string.hint_hand));
        save(chip, "chip");
    }

    @Test
    public void legacyIcons() throws Exception {
        int[] sizes = {48, 72, 96, 144, 192};
        for (int size : sizes) {
            for (boolean round : new boolean[]{false, true}) {
                Bitmap bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
                Canvas canvas = new Canvas(bitmap);
                Path clip = new Path();
                float r = round ? size / 2f : size * 0.22f;
                clip.addRoundRect(0, 0, size, size, r, r, Path.Direction.CW);
                canvas.clipPath(clip);
                canvas.drawColor(Theme.ON_ACTIVE);
                Drawable icon = context.getDrawable(R.drawable.ic_launcher_foreground);
                int over = size / 4;
                icon.setBounds(-over, -over, size + over, size + over);
                icon.draw(canvas);
                write(bitmap, "icon" + (round ? "_round_" : "_") + size);
            }
        }
    }

    @Test
    public void stepperStopsAtItsLimits() {
        SettingsPanel panel = settingsPanel();
        panel.refresh();
        for (int i = 0; i < 50; i++) {
            panel.press(300, 0, 0);
        }
        assertTrue(settings.getScreenDistanceCm() == Settings.MAX_SCREEN_DISTANCE_CM);
        for (int i = 0; i < 50; i++) {
            panel.press(200, 0, 0);
        }
        assertTrue(settings.getScreenDistanceCm() == Settings.MIN_SCREEN_DISTANCE_CM);
    }

    @Test
    public void rotationCyclesThroughAuto() {
        SettingsPanel panel = settingsPanel();
        panel.showTab(2);
        panel.refresh();
        int[] expected = {0, 90, 180, 270, -1};
        for (int value : expected) {
            panel.press(402, 0, 0);
            assertTrue(settings.getCameraRotation() == value);
        }
    }

    private SettingsPanel settingsPanel() {
        return new SettingsPanel(theme, settings, new SettingsPanel.Listener() {
            @Override
            public void onSettingChanged() {
            }

            @Override
            public void onHelp() {
            }

            @Override
            public void onReset() {
            }
        });
    }

    private void save(Panel panel, String name) throws Exception {
        Bitmap bitmap = panel.refresh();
        for (Panel.Target target : panel.targets()) {
            assertTrue(name + " target " + target.id + " is inside the window",
                    target.rect.left >= 0 && target.rect.top >= 0
                            && target.rect.right <= panel.width
                            && target.rect.bottom <= panel.height);
            assertTrue(name + " target " + target.id + " is big enough",
                    target.rect.width() >= 80 && target.rect.height() >= 60);
        }
        write(bitmap, name);
    }

    private static void write(Bitmap bitmap, String name) throws Exception {
        File dir = new File("build/previews");
        dir.mkdirs();
        try (FileOutputStream out = new FileOutputStream(new File(dir, name + ".png"))) {
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, out);
        }
    }
}
