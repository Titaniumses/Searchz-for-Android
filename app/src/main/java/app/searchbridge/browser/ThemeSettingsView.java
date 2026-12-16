package app.searchbridge.browser;

import android.app.Activity;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.EnumMap;

final class ThemeSettingsView {
    private static final int MATCH = LinearLayout.LayoutParams.MATCH_PARENT;
    private static final int WRAP = LinearLayout.LayoutParams.WRAP_CONTENT;

    private final Activity host;
    private final HomeTheme themes;
    private final SettingsView.Palette palette;
    private final boolean dark;
    private final Runnable onChanged;
    private final EnumMap<HomeTheme.Choice, View> options = new EnumMap<>(HomeTheme.Choice.class);
    private final EnumMap<HomeTheme.Choice, Glyph> indicators = new EnumMap<>(HomeTheme.Choice.class);
    private final int paper;
    private View previewFill;
    private View previewFade;
    private HomeTheme.Choice shownChoice;

    ThemeSettingsView(Activity host, HomeTheme themes, SettingsView.Palette palette,
                      boolean dark, int paper, Runnable onChanged) {
        this.host = host;
        this.themes = themes;
        this.palette = palette;
        this.dark = dark;
        this.onChanged = onChanged;
        this.paper = paper;
    }

    void fill(LinearLayout list) {
        fillPreview(list);
        fillChoices(list);
    }

    void fillPreview(LinearLayout body) {
        section(body, R.string.home_theme_preview);
        LinearLayout.LayoutParams previewParams = new LinearLayout.LayoutParams(MATCH, dp(132));
        previewParams.bottomMargin = dp(8);
        body.addView(preview(), previewParams);
    }

    void fillChoices(LinearLayout list) {
        TextView plain = action(R.string.home_theme_plain, () -> choose(HomeTheme.Choice.OFF));
        options.put(HomeTheme.Choice.OFF, plain);
        add(list, plain);

        section(list, R.string.home_theme_solids);
        addChoices(list, false);
        section(list, R.string.home_theme_gradients);
        addChoices(list, true);
        update(false);
    }

    private FrameLayout preview() {
        FrameLayout frame = new FrameLayout(host);
        frame.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        frame.setBackground(shape(palette.line(), 19, 0));
        frame.setClipToOutline(true);
        frame.setPadding(dp(1), dp(1), dp(1), dp(1));

        FrameLayout canvas = new FrameLayout(host);
        canvas.setBackground(shape(paper, 18, 0));
        canvas.setClipToOutline(true);
        frame.addView(canvas, new FrameLayout.LayoutParams(MATCH, MATCH));
        previewFill = new View(host);
        canvas.addView(previewFill, new FrameLayout.LayoutParams(MATCH, MATCH));
        previewFade = new View(host);
        canvas.addView(previewFade, new FrameLayout.LayoutParams(MATCH, MATCH));

        LinearLayout symbol = column();
        symbol.setGravity(Gravity.CENTER_HORIZONTAL);
        Glyph icon = new Glyph(host, "search", palette.accent());
        icon.setBackground(shape(palette.tint(), 12, 0));
        symbol.addView(icon, dp(36), dp(36));
        TextView title = text(host.getString(R.string.app_name), 24, palette.ink());
        title.setTypeface(Typeface.create("serif", Typeface.NORMAL));
        LinearLayout.LayoutParams label = new LinearLayout.LayoutParams(WRAP, WRAP);
        label.topMargin = dp(4);
        symbol.addView(title, label);
        canvas.addView(symbol, new FrameLayout.LayoutParams(WRAP, WRAP, Gravity.CENTER));
        return frame;
    }

    private void addChoices(LinearLayout list, boolean gradients) {
        int columns = choiceColumns();
        LinearLayout choices = null;
        for (HomeTheme.Choice choice : HomeTheme.Choice.values()) {
            if (choice == HomeTheme.Choice.OFF || choice.gradient() != gradients) continue;
            if (choices == null || choices.getChildCount() == columns) {
                choices = row();
                add(list, choices);
            }
            FrameLayout box = swatch(choice);
            options.put(choice, box);
            weighted(choices, box);
        }
    }

    private int choiceColumns() {
        Configuration config = host.getResources().getConfiguration();
        if (config.screenWidthDp >= 520 && config.fontScale < 1.3f) return 4;
        if (config.screenWidthDp >= 350 && config.fontScale < 1.5f) return 3;
        if (config.screenWidthDp >= 315 && config.fontScale < 1.7f) return 2;
        return 1;
    }

    private FrameLayout swatch(HomeTheme.Choice choice) {
        String title = host.getString(choice.label);
        FrameLayout box = new FrameLayout(host);
        box.setFocusable(true);
        box.setContentDescription(title);
        box.setOnClickListener(v -> choose(choice));
        MotionUi.press(box);

        LinearLayout content = column();
        content.setPadding(dp(7), dp(7), dp(7), dp(8));
        content.setGravity(Gravity.CENTER_HORIZONTAL);
        content.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        View sample = new View(host);
        sample.setBackground(themes.background(choice, dark, paper));
        sample.setOutlineProvider(new android.view.ViewOutlineProvider() {
            @Override public void getOutline(View view, android.graphics.Outline outline) {
                outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), dp(11));
            }
        });
        sample.setClipToOutline(true);
        content.addView(sample, MATCH, dp(45));
        TextView label = text(title, 13, palette.ink());
        label.setGravity(Gravity.CENTER);
        label.setPadding(0, dp(6), 0, 0);
        content.addView(label, MATCH, WRAP);
        box.addView(content, new FrameLayout.LayoutParams(MATCH, MATCH));

        Glyph chosen = new Glyph(host, "check", palette.surface());
        chosen.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        chosen.setBackground(shape(palette.accent(), 9, 0));
        chosen.setVisibility(View.GONE);
        FrameLayout.LayoutParams marker = new FrameLayout.LayoutParams(dp(23), dp(23), Gravity.TOP | Gravity.END);
        marker.topMargin = dp(10);
        marker.setMarginEnd(dp(10));
        box.addView(chosen, marker);
        indicators.put(choice, chosen);
        return box;
    }

    private void choose(HomeTheme.Choice choice) {
        if (themes.choice() == choice) return;
        themes.select(choice);
        update(true);
        onChanged.run();
    }

    private void update(boolean animate) {
        HomeTheme.Choice current = themes.choice();
        HomeTheme.Choice previous = shownChoice;
        previewFade.animate().cancel();
        previewFill.setBackground(themes.background(current, dark, paper));
        if (animate && MotionUi.enabled() && previous != null) {
            previewFade.setBackground(themes.background(previous, dark, paper));
            previewFade.setAlpha(1f);
            previewFade.animate().alpha(0f).setDuration(220)
                    .withEndAction(() -> previewFade.setBackground(null)).start();
        } else {
            previewFade.setAlpha(0f);
            previewFade.setBackground(null);
        }
        shownChoice = current;
        if (previous == null) {
            for (HomeTheme.Choice choice : options.keySet()) style(choice, choice == current, false);
        } else {
            style(previous, false, false);
            style(current, true, animate);
        }
    }

    private void style(HomeTheme.Choice choice, boolean selected, boolean animate) {
        View view = options.get(choice);
        view.setSelected(selected);
        Glyph indicator = indicators.get(choice);
        if (indicator != null) {
            indicator.animate().cancel();
            indicator.setAlpha(1f);
            indicator.setTranslationY(0f);
            indicator.setScaleX(1f);
            indicator.setScaleY(1f);
            indicator.setVisibility(selected ? View.VISIBLE : View.GONE);
            if (animate) MotionUi.popupIn(indicator, dp(3));
        }
        if (!selected) {
            view.setBackground(clickable(palette.surface(), palette.line()));
            return;
        }
        GradientDrawable fill = shape(palette.tint(), 14, palette.accent());
        fill.setOrientation(GradientDrawable.Orientation.TL_BR);
        fill.setColors(new int[] {palette.tint(), palette.surface()});
        view.setBackground(new RippleDrawable(ColorStateList.valueOf(palette.ripple()), fill,
                shape(Color.WHITE, 14, 0)));
    }

    private TextView action(int label, Runnable callback) {
        TextView view = text(host.getString(label), 15, palette.ink());
        view.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        view.setGravity(Gravity.CENTER);
        view.setMinHeight(dp(48));
        view.setPadding(dp(10), dp(7), dp(10), dp(7));
        view.setBackground(clickable(palette.surface(), palette.line()));
        view.setFocusable(true);
        view.setOnClickListener(tap -> callback.run());
        MotionUi.press(view);
        return view;
    }

    private void section(LinearLayout list, int label) {
        TextView heading = text(host.getString(label), 13, palette.muted());
        heading.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        heading.setPaddingRelative(dp(7), dp(14), dp(7), dp(8));
        if (android.os.Build.VERSION.SDK_INT >= 28) heading.setAccessibilityHeading(true);
        list.addView(heading, MATCH, WRAP);
    }

    private TextView text(String value, int size, int color) {
        TextView label = new TextView(host);
        label.setText(value);
        label.setTextSize(size);
        label.setTextColor(color);
        return label;
    }

    private RippleDrawable clickable(int fill, int stroke) {
        return new RippleDrawable(ColorStateList.valueOf(palette.ripple()),
                shape(fill, 14, stroke), shape(Color.WHITE, 14, 0));
    }

    private GradientDrawable shape(int color, int radius, int stroke) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(color);
        shape.setCornerRadius(dp(radius));
        if (stroke != 0) shape.setStroke(dp(1), stroke);
        return shape;
    }

    private void weighted(LinearLayout container, View view) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, WRAP, 1);
        if (container.getChildCount() != 0) params.setMarginStart(dp(6));
        container.addView(view, params);
    }

    private void add(LinearLayout container, View view) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(MATCH, WRAP);
        params.bottomMargin = dp(6);
        container.addView(view, params);
    }

    private LinearLayout row() {
        LinearLayout row = new LinearLayout(host);
        row.setBaselineAligned(false);
        return row;
    }

    private LinearLayout column() {
        LinearLayout row = row();
        row.setOrientation(LinearLayout.VERTICAL);
        return row;
    }

    private int dp(int value) {
        return Math.round(value * host.getResources().getDisplayMetrics().density);
    }
}
