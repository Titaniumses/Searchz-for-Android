package app.searchbridge.browser;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.app.Activity;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewOutlineProvider;
import android.view.animation.PathInterpolator;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.PopupWindow;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.core.view.OneShotPreDrawListener;

import java.util.ArrayList;
import java.util.List;

final class SearchMenu {
    private record Action(String icon, String label, int color, Runnable run) { }
    private enum Presentation { STANDARD, OVERFLOW, CONTEXT }

    private static final PathInterpolator OPEN_CURVE = new PathInterpolator(.18f, .82f, .24f, 1f);
    private static final PathInterpolator CLOSE_CURVE = new PathInterpolator(.30f, .11f, .58f, 1f);
    private static final Typeface MEDIUM = Typeface.create("sans-serif-medium", Typeface.NORMAL);

    private final Activity host;
    private final float density;
    private final int surface, line, ink, muted, accent, ripple;
    private final String title;
    private final List<Action> actions = new ArrayList<>();
    private String detail;
    private MenuWindow popup;
    private OverflowSurface overflowSurface;
    private boolean closing;

    SearchMenu(Activity host, String title, int surface, int line, int ink, int muted,
               int accent, int ripple) {
        this.host = host;
        density = host.getResources().getDisplayMetrics().density;
        this.title = title;
        this.surface = surface;
        this.line = line;
        this.ink = ink;
        this.muted = muted;
        this.accent = accent;
        this.ripple = ripple;
    }

    SearchMenu detail(String message) {
        detail = message;
        return this;
    }

    void add(String icon, int label, Runnable action) {
        actions.add(new Action(icon, host.getString(label), ink, action));
    }

    void add(String icon, String label, int color, Runnable action) {
        actions.add(new Action(icon, label, color, action));
    }

    void show(View anchor) {
        show(anchor, Presentation.STANDARD);
    }

    void showOverflow(View anchor) {
        show(anchor, Presentation.OVERFLOW);
    }

    void showContext(View anchor) {
        show(anchor, Presentation.CONTEXT);
    }

    private void show(View anchor, Presentation presentation) {
        if (!anchor.isAttachedToWindow() || host.isFinishing() || host.isDestroyed()
                || actions.isEmpty() || popup != null) return;
        Rect display = new Rect();
        anchor.getWindowVisibleDisplayFrame(display);
        int[] location = new int[2];
        anchor.getLocationOnScreen(location);
        int width = Math.min(dp(344), display.width() - dp(22));
        if (width <= 0) return;

        closing = false;
        LinearLayout card = new LinearLayout(host);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(6), dp(6), dp(6), dp(7));

        TextView heading = new TextView(host);
        heading.setText(title);
        heading.setTextColor(muted);
        heading.setTextSize(13);
        heading.setTypeface(MEDIUM);
        heading.setPadding(dp(13), dp(9), dp(13), dp(8));
        if (presentation == Presentation.CONTEXT) {
            heading.setMaxLines(1);
            heading.setEllipsize(TextUtils.TruncateAt.END);
        }
        if (android.os.Build.VERSION.SDK_INT >= 28) heading.setAccessibilityHeading(true);
        card.addView(heading);
        if (detail != null) {
            TextView subtitle = new TextView(host);
            subtitle.setText(detail);
            subtitle.setTextColor(ink);
            subtitle.setTextSize(15);
            subtitle.setPadding(dp(13), dp(4), dp(13), dp(10));
            card.addView(subtitle);
        }
        View rule = new View(host);
        rule.setBackgroundColor(line);
        LinearLayout.LayoutParams ruleSize = new LinearLayout.LayoutParams(-1, dp(1));
        ruleSize.setMargins(dp(10), 0, dp(10), dp(3));
        card.addView(rule, ruleSize);
        ScrollView scroll = new ScrollView(host);
        ColorStateList rowRipple = ColorStateList.valueOf(ripple);

        for (Action action : actions) {
            LinearLayout row = new ActionRow();
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(6), 0, dp(9), 0);
            row.setMinimumHeight(dp(48));
            row.setBackground(new RippleDrawable(rowRipple, null,
                    boundary(Color.WHITE, 13, 0)));
            row.addView(new Glyph(host, action.icon, action.color == ink ? accent : action.color),
                    new LinearLayout.LayoutParams(dp(40), dp(44)));
            TextView text = new TextView(host);
            text.setText(action.label);
            text.setTextColor(action.color);
            text.setTextSize(15);
            text.setPadding(0, dp(9), 0, dp(9));
            row.addView(text, new LinearLayout.LayoutParams(0, -2, 1));
            row.setContentDescription(action.label);
            row.setFocusable(true);
            row.setOnClickListener(v -> close(scroll, action.run));
            card.addView(row, new LinearLayout.LayoutParams(-1, -2));
        }
        scroll.addView(card, new ScrollView.LayoutParams(-1, -2));

        card.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        int above = location[1] - display.top - dp(9);
        int below = display.bottom - location[1] - anchor.getHeight() - dp(9);
        boolean up = above >= below;
        int idealHeight = Math.min(card.getMeasuredHeight(), dp(610));
        int availableHeight = display.height() - dp(16);
        if (presentation == Presentation.OVERFLOW) {
            availableHeight = Math.min(availableHeight, Math.max(above, below));
        }
        int height = Math.min(idealHeight, availableHeight);
        if (height <= 0) return;
        scroll.setVerticalScrollBarEnabled(card.getMeasuredHeight() > height);
        int x = Math.max(display.left + dp(11),
                Math.min(location[0] + anchor.getWidth() - width, display.right - width - dp(11)));
        int y = up ? location[1] - height - dp(5) : location[1] + anchor.getHeight() + dp(5);
        y = Math.max(display.top + dp(5), Math.min(y, display.bottom - height - dp(5)));

        Rect cardBounds = new Rect(x, y, x + width, y + height);
        Rect bounds = cardBounds;
        View content = scroll;
        if (presentation == Presentation.OVERFLOW && MotionUi.enabled()) {
            int seedRadius = dp(15);
            int centerX = location[0] + anchor.getWidth() / 2;
            int centerY = location[1] + anchor.getHeight() / 2;
            Rect seed = new Rect(centerX - seedRadius, centerY - seedRadius,
                    centerX + seedRadius, centerY + seedRadius);
            OverflowSurface animated = new OverflowSurface(scroll, seed, bounds, display);
            bounds = animated.window;
            overflowSurface = animated;
            content = animated;
        } else {
            scroll.setBackground(boundary(surface, 22, line));
            scroll.setClipToOutline(true);
        }

        int motionOffset = dp(up ? 9 : -9);
        MenuWindow window = new MenuWindow(content, bounds, cardBounds, anchor, scroll, presentation, motionOffset);
        popup = window;
        window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        if (overflowSurface == null) window.setElevation(dp(14));
        window.setInputMethodMode(PopupWindow.INPUT_METHOD_NOT_NEEDED);
        window.setAnimationStyle(0);
        window.setOnDismissListener(() -> {
            anchor.removeOnAttachStateChangeListener(window);
            scroll.animate().cancel();
            if (overflowSurface != null) overflowSurface.stop();
            overflowSurface = null;
            popup = null;
        });
        window.showAtLocation(anchor, Gravity.TOP | Gravity.LEFT, bounds.left, bounds.top);
        anchor.addOnAttachStateChangeListener(window);
        if (overflowSurface != null) {
            OverflowSurface animated = overflowSurface;
            OneShotPreDrawListener.add(animated, () -> {
                if (popup == window && !closing) animated.animateTo(1f, 245, null);
            });
        } else if (presentation == Presentation.CONTEXT) contextIn(scroll, motionOffset);
        else MotionUi.popupIn(scroll, motionOffset);
    }

    private final class ActionRow extends LinearLayout {
        private boolean pressed;

        ActionRow() {
            super(host);
            setBaselineAligned(false);
        }

        @Override protected void drawableStateChanged() {
            super.drawableStateChanged();
            boolean next = isPressed() && isEnabled();
            if (next == pressed) return;
            pressed = next;
            if (!MotionUi.enabled()) {
                animate().cancel();
                setScaleX(1f);
                setScaleY(1f);
                return;
            }
            // Create the press animation only for the row that actually receives a press.
            float scale = next ? .976f : 1f;
            animate().scaleX(scale).scaleY(scale).setStartDelay(0)
                    .setDuration(next ? 85 : 165).setInterpolator(OPEN_CURVE).start();
        }
    }

    private void close(ScrollView scroll, Runnable action) {
        MenuWindow window = popup;
        if (closing || window == null || !window.isShowing()) return;
        closing = true;
        Runnable dismiss = () -> {
            if (!window.isShowing()) return;
            window.dismissImmediately();
            if (action != null && !host.isDestroyed() && !host.isFinishing()) action.run();
        };
        if (overflowSurface != null) overflowSurface.animateTo(0f, 225, dismiss);
        else if (window.presentation == Presentation.CONTEXT) contextOut(scroll, window.motionOffset, dismiss);
        else MotionUi.popupOut(scroll, dismiss);
    }

    private void contextIn(View card, int offset) {
        if (!MotionUi.enabled()) return;
        card.setAlpha(0f);
        card.setScaleX(.955f);
        card.setScaleY(.955f);
        card.setTranslationY(offset);
        card.animate().alpha(1f).scaleX(1f).scaleY(1f).translationY(0f)
                .setDuration(325).setInterpolator(OPEN_CURVE).start();
    }

    private void contextOut(View card, int offset, Runnable dismiss) {
        if (!MotionUi.enabled()) {
            dismiss.run();
            return;
        }
        card.animate().cancel();
        card.animate().alpha(0f).scaleX(.97f).scaleY(.97f).translationY(offset * .7f)
                .setDuration(220).setInterpolator(CLOSE_CURVE).withEndAction(dismiss).start();
    }

    private final class MenuWindow extends PopupWindow implements View.OnAttachStateChangeListener {
        private final View anchor;
        private final ScrollView scroll;
        private final RectF card;
        private final int touchSlop;
        private final Presentation presentation;
        private final int motionOffset;
        private boolean outsideSequence, outsideTap;
        private float downX, downY;

        MenuWindow(View content, Rect bounds, Rect cardBounds, View anchor, ScrollView scroll,
                   Presentation presentation, int motionOffset) {
            super(content, bounds.width(), bounds.height(), true);
            this.anchor = anchor;
            this.scroll = scroll;
            this.presentation = presentation;
            this.motionOffset = motionOffset;
            card = new RectF(cardBounds);
            card.offset(-bounds.left, -bounds.top);
            touchSlop = ViewConfiguration.get(host).getScaledTouchSlop();
            // The modal window sees the whole stream. Wait for UP so Android can cancel edge gestures.
            setTouchInterceptor((decor, event) -> outsideTouch(event));
        }

        private boolean outsideTouch(MotionEvent event) {
            if (closing) return true;
            int action = event.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) {
                downX = event.getX();
                downY = event.getY();
                outsideTap = outsideSequence = !card.contains(downX, downY);
                return outsideSequence;
            }
            if (!outsideSequence) return false;
            if (action == MotionEvent.ACTION_POINTER_DOWN
                    || Math.abs(event.getX() - downX) > touchSlop
                    || Math.abs(event.getY() - downY) > touchSlop) {
                outsideTap = false;
            }
            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                outsideSequence = false;
                if (action == MotionEvent.ACTION_UP && outsideTap) dismiss();
            }
            return true;
        }

        @Override public void dismiss() {
            // The popup asks to dismiss itself for system Back and touches outside its window.
            if ((overflowSurface != null || presentation == Presentation.CONTEXT) && isShowing() && anchor.isAttachedToWindow()
                    && !host.isFinishing() && !host.isDestroyed()) {
                close(scroll, null);
            } else {
                dismissImmediately();
            }
        }

        void dismissImmediately() {
            super.dismiss();
        }

        @Override public void onViewAttachedToWindow(View view) { }

        @Override public void onViewDetachedFromWindow(View view) {
            dismissImmediately();
        }
    }

    private final class OverflowSurface extends FrameLayout {
        private final ScrollView scroll;
        private final Rect window, seed, target;
        private final RectF outline = new RectF();
        private final RectF border = new RectF();
        private final Rect shadow = new Rect();
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final float seedRadius = dp(15), cardRadius = dp(22), strokeWidth = dp(1);
        private final float dotGap = dp(5), dotRadius = dp(1) + .25f;
        private float radius, fraction;
        private ValueAnimator motion;

        OverflowSurface(ScrollView scroll, Rect seedOnScreen, Rect targetOnScreen, Rect display) {
            super(host);
            this.scroll = scroll;
            Rect envelope = new Rect(targetOnScreen);
            envelope.union(seedOnScreen);
            envelope.inset(-dp(8), -dp(8));
            window = new Rect(Math.max(envelope.left, display.left), Math.max(envelope.top, display.top),
                    Math.min(envelope.right, display.right), Math.min(envelope.bottom, display.bottom));
            seed = new Rect(seedOnScreen);
            seed.offset(-window.left, -window.top);
            target = new Rect(targetOnScreen);
            target.offset(-window.left, -window.top);
            FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(target.width(), target.height(),
                    Gravity.TOP | Gravity.LEFT);
            params.leftMargin = target.left;
            params.topMargin = target.top;
            addView(scroll, params);
            setWillNotDraw(false);
            setElevation(dp(12));
            setClipToOutline(true);
            setOutlineProvider(new ViewOutlineProvider() {
                @Override public void getOutline(View view, Outline result) {
                    outline.round(shadow);
                    result.setRoundRect(shadow, radius);
                }
            });
            scroll.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
            drawAt(0f);
        }

        @Override public boolean dispatchTouchEvent(MotionEvent event) {
            if (event.getActionMasked() == MotionEvent.ACTION_DOWN && fraction < .9f) return true;
            return super.dispatchTouchEvent(event);
        }

        @Override protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(surface);
            canvas.drawRoundRect(outline, radius, radius, paint);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(strokeWidth);
            paint.setColor(line);
            float borderRadius = radius - strokeWidth * .5f;
            canvas.drawRoundRect(border, borderRadius, borderRadius, paint);
            if (fraction < .34f) {
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(muted);
                paint.setAlpha(Math.round(Color.alpha(muted) * (1f - fraction / .34f)));
                for (int i = -1; i <= 1; i++) {
                    canvas.drawCircle(seed.exactCenterX(), seed.exactCenterY() + i * dotGap, dotRadius, paint);
                }
            }
        }

        private void drawAt(float amount) {
            fraction = amount;
            outline.set(mix(seed.left, target.left), mix(seed.top, target.top),
                    mix(seed.right, target.right), mix(seed.bottom, target.bottom));
            radius = mix(seedRadius, cardRadius);
            border.set(outline);
            border.inset(strokeWidth * .5f, strokeWidth * .5f);
            scroll.setTranslationX(outline.left - target.left);
            scroll.setTranslationY(outline.top - target.top);
            scroll.setAlpha(Math.max(0f, Math.min(1f, (amount - .68f) / .32f)));
            invalidateOutline();
            invalidate();
        }

        private float mix(float from, float to) {
            return from + (to - from) * fraction;
        }

        void animateTo(float end, long duration, Runnable completion) {
            stop();
            if (end == 0f) {
                scroll.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
            }
            if (!MotionUi.enabled()) {
                drawAt(end);
                if (end == 1f) scroll.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_AUTO);
                if (completion != null) completion.run();
                return;
            }
            motion = ValueAnimator.ofFloat(fraction, end);
            motion.setDuration(duration);
            motion.setInterpolator(end == 1f ? OPEN_CURVE : CLOSE_CURVE);
            motion.addUpdateListener(value -> drawAt((float) value.getAnimatedValue()));
            motion.addListener(new AnimatorListenerAdapter() {
                @Override public void onAnimationEnd(Animator animation) {
                    motion = null;
                    if (end == 1f) scroll.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_AUTO);
                    if (completion != null) completion.run();
                }
            });
            motion.start();
        }

        void stop() {
            if (motion == null) return;
            motion.removeAllListeners();
            motion.cancel();
            motion = null;
        }
    }

    private GradientDrawable boundary(int fill, int radius, int stroke) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(fill);
        shape.setCornerRadius(dp(radius));
        if (stroke != 0) shape.setStroke(dp(1), stroke);
        return shape;
    }

    private int dp(int value) {
        return Math.round(value * density);
    }
}
