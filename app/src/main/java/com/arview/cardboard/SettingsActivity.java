package com.arview.cardboard;

import android.app.Activity;
import android.graphics.Typeface;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import com.arview.cardboard.ui.SettingItem;

/** The same settings as in the headset, for setting up before putting it on. */
public class SettingsActivity extends Activity {
    private Settings settings;
    private LinearLayout list;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        settings = new Settings(this);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setFitsSystemWindows(true);

        LinearLayout header = new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(dp(16), 0, dp(24), 0);
        ImageButton back = icon(R.drawable.ic_back, R.string.back);
        back.setBackground(null);
        back.setOnClickListener(v -> finish());
        header.addView(back, dp(48), dp(48));
        TextView title = text(getString(R.string.settings), 24, R.color.text, true);
        title.setPadding(dp(8), 0, 0, 0);
        header.addView(title);
        root.addView(header, ViewGroup.LayoutParams.MATCH_PARENT, dp(72));

        ScrollView scroll = new ScrollView(this);
        scroll.setVerticalScrollBarEnabled(false);
        list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(dp(16), 0, dp(16), dp(32));
        scroll.addView(list);
        root.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        setContentView(root);
        build();
    }

    private void build() {
        list.removeAllViews();
        for (SettingItem.Group group : SettingItem.catalog(this, settings)) {
            TextView title = text(getString(group.title), 15, R.color.text_secondary, true);
            title.setPadding(dp(20), dp(20), 0, dp(10));
            list.addView(title);
            LinearLayout card = new LinearLayout(this);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setBackgroundResource(R.drawable.bg_surface);
            card.setPadding(0, dp(6), 0, dp(6));
            for (SettingItem item : group.items) {
                card.addView(row(item));
            }
            list.addView(card);
        }
        TextView reset = text(getString(R.string.settings_reset), 16, R.color.danger, true);
        reset.setGravity(Gravity.CENTER);
        reset.setOnClickListener(new View.OnClickListener() {
            private boolean armed;

            @Override
            public void onClick(View v) {
                if (armed) {
                    settings.reset();
                    build();
                    Toast.makeText(SettingsActivity.this, R.string.settings_reset_done,
                            Toast.LENGTH_SHORT).show();
                    return;
                }
                armed = true;
                reset.setText(R.string.confirm_again);
                reset.postDelayed(() -> {
                    armed = false;
                    reset.setText(R.string.settings_reset);
                }, 3000L);
            }
        });
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(56));
        params.topMargin = dp(16);
        list.addView(reset, params);
    }

    private View row(SettingItem item) {
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(20), dp(10), dp(12), dp(10));
        row.setMinimumHeight(dp(68));
        LinearLayout labels = new LinearLayout(this);
        labels.setOrientation(LinearLayout.VERTICAL);
        labels.addView(text(getString(item.title), 16, R.color.text, false));
        labels.addView(text(getString(item.hint), 13, R.color.text_secondary, false));
        row.addView(labels, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        if (item.kind == SettingItem.Kind.STEP) {
            TextView value = text(item.text(), 15, R.color.text, true);
            value.setGravity(Gravity.CENTER);
            ImageButton minus = icon(R.drawable.ic_minus, R.string.settings);
            ImageButton plus = icon(R.drawable.ic_plus, R.string.settings);
            minus.setContentDescription(getString(item.title) + " −");
            plus.setContentDescription(getString(item.title) + " +");
            Runnable refresh = () -> {
                value.setText(item.text());
                minus.setAlpha(item.get() > item.min ? 1f : 0.35f);
                plus.setAlpha(item.get() < item.max ? 1f : 0.35f);
            };
            repeat(minus, () -> {
                item.change(-1);
                refresh.run();
            });
            repeat(plus, () -> {
                item.change(1);
                refresh.run();
            });
            refresh.run();
            row.addView(minus, dp(44), dp(44));
            row.addView(value, dp(72), ViewGroup.LayoutParams.WRAP_CONTENT);
            row.addView(plus, dp(44), dp(44));
        } else if (item.kind == SettingItem.Kind.TOGGLE) {
            Toggle toggle = new Toggle(this);
            toggle.set(item.get() == 1);
            row.addView(toggle, dp(56), dp(34));
            row.setOnClickListener(v -> {
                item.change(1);
                toggle.set(item.get() == 1);
            });
        } else {
            TextView value = text(item.text(), 15, R.color.text, true);
            value.setPadding(dp(12), 0, dp(8), 0);
            row.addView(value);
            row.setOnClickListener(v -> {
                item.change(1);
                value.setText(item.text());
            });
        }
        return row;
    }

    /** Fires once on a tap and keeps going while held. */
    private void repeat(View view, Runnable action) {
        view.setOnClickListener(v -> action.run());
        Runnable[] loop = new Runnable[1];
        loop[0] = () -> {
            if (view.isPressed()) {
                action.run();
                view.postDelayed(loop[0], 80L);
            }
        };
        view.setOnLongClickListener(v -> {
            loop[0].run();
            return true;
        });
    }

    private ImageButton icon(int resId, int description) {
        ImageButton button = new ImageButton(this);
        button.setImageResource(resId);
        button.setBackgroundResource(R.drawable.bg_pill);
        button.setContentDescription(getString(description));
        return button;
    }

    private TextView text(String value, int sp, int color, boolean medium) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextSize(sp);
        view.setTextColor(getColor(color));
        if (medium) {
            view.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        }
        return view;
    }

    private int dp(float value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    /** The switch looks the same as the one in the headset. */
    private static final class Toggle extends View {
        private final android.graphics.Paint paint =
                new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        private boolean on;

        Toggle(android.content.Context context) {
            super(context);
        }

        void set(boolean value) {
            on = value;
            invalidate();
        }

        @Override
        protected void onDraw(android.graphics.Canvas canvas) {
            float h = getHeight();
            float w = getWidth();
            paint.setColor(getContext().getColor(on ? R.color.text : R.color.surface_strong));
            canvas.drawRoundRect(0f, 0f, w, h, h / 2f, h / 2f, paint);
            paint.setColor(getContext().getColor(
                    on ? R.color.on_active : R.color.text_secondary));
            canvas.drawCircle(on ? w - h / 2f : h / 2f, h / 2f, h * 0.36f, paint);
        }
    }
}
