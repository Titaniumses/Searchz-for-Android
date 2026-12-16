package app.searchbridge.browser;

import android.animation.ObjectAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.view.Gravity;
import android.view.animation.AccelerateDecelerateInterpolator;
import android.widget.Button;
import android.widget.TextView;

/** A clickable speech bubble whose tip follows the search button. */
final class HomeSearchHint extends TextView {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path outline = new Path();
    private final Path triangle = new Path();
    private final RectF body = new RectF();
    private final int surface, line, ripple;
    private boolean pointerBelow = true;
    private boolean introduced;
    private float pointerCenter = Float.NaN;
    private ObjectAnimator nudge;

    HomeSearchHint(Context context, int surface, int line, int ink, int ripple, Runnable openSearch) {
        super(context);
        this.surface = surface;
        this.line = line;
        this.ripple = ripple;
        setText(R.string.home_search_hint);
        setTextSize(15);
        setTextColor(ink);
        setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        setGravity(Gravity.CENTER);
        setMinimumHeight(dp(56));
        setMaxWidth(dp(290));
        setFocusable(true);
        setOnClickListener(view -> openSearch.run());
        updatePadding();
        MotionUi.press(this);
    }

    /** True when the magnifier is below this view. */
    void setPointerBelow(boolean below) {
        if (pointerBelow == below) return;
        pointerBelow = below;
        updatePadding();
        updateOutline(getWidth(), getHeight());
        invalidate();
    }

    void setPointerCenter(float localX) {
        if (Float.compare(pointerCenter, localX) == 0) return;
        pointerCenter = localX;
        updateOutline(getWidth(), getHeight());
        invalidate();
    }

    void showIntro() {
        if (introduced) return;
        introduced = true;
        if (!MotionUi.enabled()) return;
        int direction = pointerBelow ? 1 : -1;
        MotionUi.appear(this, 0, -direction * dp(7), 195);
        nudge = ObjectAnimator.ofFloat(this, TRANSLATION_Y, 0f, direction * dp(5), 0f);
        nudge.setInterpolator(new AccelerateDecelerateInterpolator());
        nudge.setStartDelay(245);
        nudge.setDuration(320);
        nudge.setRepeatCount(1);
        nudge.start();
    }

    @Override protected void onDetachedFromWindow() {
        animate().cancel();
        if (nudge != null) {
            nudge.cancel();
            nudge = null;
        }
        super.onDetachedFromWindow();
    }

    @Override public CharSequence getAccessibilityClassName() {
        return Button.class.getName();
    }

    @Override protected void onSizeChanged(int width, int height, int oldWidth, int oldHeight) {
        super.onSizeChanged(width, height, oldWidth, oldHeight);
        updateOutline(width, height);
    }

    @Override protected void onDraw(Canvas canvas) {
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(surface);
        canvas.drawPath(outline, paint);
        if (isPressed() || (isFocused() && !isInTouchMode())) {
            paint.setColor(ripple);
            canvas.drawPath(outline, paint);
        }
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(dp(1));
        paint.setColor(line);
        canvas.drawPath(outline, paint);
        super.onDraw(canvas);
    }

    private void updatePadding() {
        int pointer = dp(8);
        int vertical = dp(10);
        setPaddingRelative(dp(15), vertical + (pointerBelow ? 0 : pointer), dp(15),
                vertical + (pointerBelow ? pointer : 0));
    }

    private void updateOutline(int width, int height) {
        outline.rewind();
        if (width <= 0 || height <= dp(8)) return;

        float inset = dp(1) / 2f;
        float pointer = dp(8);
        float radius = Math.min(dp(16), width / 4f);
        float tipY = pointerBelow ? height - inset : inset;
        float baseY = pointerBelow ? tipY - pointer : tipY + pointer;
        body.set(inset, pointerBelow ? inset : baseY, width - inset, pointerBelow ? baseY : height - inset);
        outline.addRoundRect(body, radius, radius, Path.Direction.CW);

        float requestedCenter = Float.isNaN(pointerCenter) ? width / 2f : pointerCenter;
        float safeInset = Math.min(width / 2f, radius + pointer + inset);
        float center = Math.max(safeInset, Math.min(requestedCenter, width - safeInset));
        float overlapY = pointerBelow ? baseY - inset : baseY + inset;
        triangle.rewind();
        triangle.moveTo(center - pointer, overlapY);
        triangle.lineTo(center, tipY);
        triangle.lineTo(center + pointer, overlapY);
        triangle.close();
        outline.op(triangle, Path.Op.UNION);
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
