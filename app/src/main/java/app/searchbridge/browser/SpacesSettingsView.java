package app.searchbridge.browser;

import android.app.Activity;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.text.InputFilter;
import android.text.InputType;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.List;

/** Search for macOS's space list adapted for touch. Copyright 2026 Office Commun, MIT. */
final class SpacesSettingsView {
    private static final int MATCH = LinearLayout.LayoutParams.MATCH_PARENT;
    private static final int WRAP = LinearLayout.LayoutParams.WRAP_CONTENT;

    private final Activity host;
    private final BrowserData data;
    private final SettingsView.Palette colors;
    private final Runnable changed;
    private LinearLayout list;
    private LinearLayout editor;
    private EditText nameField;

    SpacesSettingsView(Activity host, BrowserData data, SettingsView.Palette colors, Runnable changed) {
        this.host = host;
        this.data = data;
        this.colors = colors;
        this.changed = changed;
    }

    void fill(LinearLayout list) {
        this.list = list;
        list.removeAllViews();
        TextView create = button(R.string.space_create, true, () -> editName(null));
        add(list, create);
        editor = column();
        editor.setVisibility(View.GONE);
        add(list, editor);

        List<BrowserData.Space> spaces = data.spaces();
        for (int i = 0; i < spaces.size(); i++) {
            add(list, spaceRow(spaces.get(i), i, spaces.size()));
        }
    }

    private View spaceRow(BrowserData.Space space, int index, int size) {
        boolean selected = space == data.currentSpace();
        LinearLayout row = new LinearLayout(host);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setBackground(shape(colors.surface(), 15, selected ? colors.accent() : colors.line()));

        LinearLayout open = new LinearLayout(host);
        open.setGravity(Gravity.CENTER_VERTICAL);
        open.setPaddingRelative(dp(8), dp(6), dp(4), dp(6));
        open.setMinimumHeight(dp(60));
        open.setBackground(ripple(Color.TRANSPARENT, 14));
        open.setSelected(selected);
        open.setFocusable(true);
        open.setOnClickListener(v -> {
            finishEditing();
            data.selectSpace(space);
            reload();
        });
        MotionUi.press(open);

        int iconColor = selected ? colors.accent() : colors.muted();
        Glyph emblem = new Glyph(host, selected ? "check" : "stack", iconColor);
        emblem.setBackground(shape(selected ? colors.tint() : colors.field(), 11, 0));
        LinearLayout.LayoutParams iconSize = new LinearLayout.LayoutParams(dp(37), dp(37));
        iconSize.setMarginEnd(dp(10));
        open.addView(emblem, iconSize);

        String title = space.displayName(host);
        int count = data.tabCount(space, false);
        int pins = data.tabCount(space, true);
        String tabs = host.getResources().getQuantityString(R.plurals.space_tab_count, count, count);
        String summary = pins == 0 ? tabs : host.getString(R.string.space_tabs_and_pins, tabs,
                host.getResources().getQuantityString(R.plurals.space_pin_count, pins, pins));
        open.setContentDescription(host.getString(R.string.space_row_description, title, summary));
        LinearLayout labels = column();
        labels.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        TextView titleView = text(title, 15, colors.ink());
        titleView.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        titleView.setMaxLines(2);
        titleView.setEllipsize(TextUtils.TruncateAt.END);
        labels.addView(titleView, MATCH, WRAP);
        labels.addView(text(summary, 12, colors.muted()), MATCH, WRAP);
        open.addView(labels, new LinearLayout.LayoutParams(0, WRAP, 1));
        row.addView(open, new LinearLayout.LayoutParams(0, WRAP, 1));

        Glyph more = new Glyph(host, "more", colors.muted());
        more.setContentDescription(host.getString(R.string.space_actions, title));
        more.setBackground(ripple(Color.TRANSPARENT, 13));
        more.setFocusable(true);
        more.setOnClickListener(v -> {
            SearchMenu menu = menu(title);
            menu.add("settings", R.string.space_rename, () -> editName(space));
            if (index > 0) menu.add("up", R.string.space_move_up, () -> move(space, -1));
            if (index + 1 < size) menu.add("down", R.string.space_move_down, () -> move(space, 1));
            if (!data.isDefaultSpace(space)) {
                menu.add("close", host.getString(R.string.space_remove), destructive(),
                        () -> confirmRemove(space, v));
            }
            menu.showOverflow(v);
        });
        MotionUi.press(more);
        row.addView(more, new LinearLayout.LayoutParams(dp(48), dp(48)));
        return row;
    }

    private void move(BrowserData.Space space, int step) {
        finishEditing();
        if (data.moveSpace(space, step)) reload();
    }

    private void confirmRemove(BrowserData.Space space, View anchor) {
        SearchMenu menu = menu(host.getString(R.string.space_remove));
        menu.detail(host.getString(R.string.space_remove_confirm, space.displayName(host)));
        menu.add("close", host.getString(R.string.space_remove), destructive(), () -> {
            finishEditing();
            if (data.removeSpace(space)) reload();
        });
        menu.add("back", R.string.cancel, () -> { });
        menu.show(anchor);
    }

    private void editName(BrowserData.Space space) {
        boolean rename = space != null;
        editor.removeAllViews();
        editor.setPadding(dp(10), dp(10), dp(10), dp(4));
        editor.setBackground(shape(colors.surface(), 15, colors.line()));
        EditText input = new EditText(host);
        nameField = input;
        input.setSingleLine(true);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        input.setImeOptions(EditorInfo.IME_ACTION_DONE);
        input.setFilters(new InputFilter[]{new InputFilter.LengthFilter(BrowserData.SPACE_NAME_LIMIT)});
        input.setHint(R.string.space_name);
        input.setTextColor(colors.ink());
        input.setHintTextColor(colors.muted());
        input.setTextSize(15);
        input.setPaddingRelative(dp(12), dp(9), dp(12), dp(9));
        input.setMinimumHeight(dp(48));
        input.setBackground(shape(colors.field(), 12, colors.line()));
        if (rename) input.setText(space.displayName(host));
        add(editor, input);

        Runnable submit = () -> {
            String name = input.getText().toString();
            boolean saved = rename ? data.renameSpace(space, name) : data.createSpace(name) != null;
            if (!saved) {
                input.setError(host.getString(R.string.space_invalid_name));
                return;
            }
            finishEditing();
            reload();
        };
        LinearLayout actions = new LinearLayout(host);
        TextView cancel = button(R.string.cancel, false, this::finishEditing);
        actions.addView(cancel, new LinearLayout.LayoutParams(0, WRAP, 1));
        LinearLayout.LayoutParams acceptSize = new LinearLayout.LayoutParams(0, WRAP, 1);
        acceptSize.setMarginStart(dp(6));
        actions.addView(button(rename ? R.string.space_save_name : R.string.space_create, true, submit),
                acceptSize);
        add(editor, actions);
        input.setOnEditorActionListener((view, action, event) -> {
            if (action != EditorInfo.IME_ACTION_DONE) return false;
            submit.run();
            return true;
        });

        MotionUi.expand(list, editor, true);
        input.requestFocus();
        input.selectAll();
        input.post(() -> {
            if (input == nameField && input.isAttachedToWindow()) {
                input.requestRectangleOnScreen(new android.graphics.Rect(0, 0,
                        input.getWidth(), input.getHeight()), true);
                host.getSystemService(InputMethodManager.class).showSoftInput(input, InputMethodManager.SHOW_IMPLICIT);
            }
        });
    }

    private void finishEditing() {
        EditText input = nameField;
        if (input == null) return;
        nameField = null;
        host.getSystemService(InputMethodManager.class).hideSoftInputFromWindow(input.getWindowToken(), 0);
        input.clearFocus();
        MotionUi.expand(list, editor, false);
    }

    private void reload() {
        fill(list);
        changed.run();
    }

    private SearchMenu menu(String name) {
        return new SearchMenu(host, name, colors.surface(), colors.line(),
                colors.ink(), colors.muted(), colors.accent(), colors.ripple());
    }

    private int destructive() {
        return Color.luminance(colors.surface()) < .35f ? 0xfff9b9af : 0xff98312b;
    }

    private TextView button(int label, boolean primary, Runnable press) {
        TextView button = text(host.getString(label), 15, primary ? colors.accent() : colors.ink());
        button.setGravity(Gravity.CENTER);
        button.setPaddingRelative(dp(10), dp(9), dp(10), dp(9));
        button.setMinimumHeight(dp(48));
        button.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        button.setBackground(ripple(primary ? colors.tint() : colors.field(), 13));
        button.setFocusable(true);
        button.setOnClickListener(v -> press.run());
        MotionUi.press(button);
        return button;
    }

    private void add(LinearLayout parent, View child) {
        LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(MATCH, WRAP);
        size.bottomMargin = dp(6);
        parent.addView(child, size);
    }

    private LinearLayout column() {
        LinearLayout column = new LinearLayout(host);
        column.setOrientation(LinearLayout.VERTICAL);
        return column;
    }

    private TextView text(String label, int size, int color) {
        TextView text = new TextView(host);
        text.setText(label);
        text.setTextSize(size);
        text.setTextColor(color);
        return text;
    }

    private GradientDrawable shape(int color, int radius, int stroke) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(color);
        shape.setCornerRadius(dp(radius));
        if (stroke != 0) shape.setStroke(dp(1), stroke);
        return shape;
    }

    private RippleDrawable ripple(int color, int radius) {
        return new RippleDrawable(ColorStateList.valueOf(colors.ripple()), shape(color, radius, 0),
                shape(Color.WHITE, radius, 0));
    }

    private int dp(int value) {
        return Math.round(value * host.getResources().getDisplayMetrics().density);
    }
}
