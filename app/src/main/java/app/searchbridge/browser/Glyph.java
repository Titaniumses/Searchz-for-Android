package app.searchbridge.browser;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.view.View;

final class Glyph extends View {
    private String shape;
    private final Paint ink = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private static final Typeface MEDIUM = Typeface.create("sans-serif-medium", Typeface.NORMAL);
    private int tint;
    private String badge;
    private boolean privateBadge;
    private float tabToArrow;

    Glyph(Context context, String shape, int tint) {
        super(context);
        this.shape = shape;
        this.tint = tint;
    }

    void setBadge(String badge) {
        if (java.util.Objects.equals(this.badge, badge)) return;
        this.badge = badge;
        invalidate();
    }

    void setTint(int tint) {
        if (this.tint == tint) return;
        this.tint = tint;
        invalidate();
    }

    void setShape(String shape) {
        if (this.shape.equals(shape)) return;
        this.shape = shape;
        invalidate();
    }

    void setPrivateBadge(boolean enabled) {
        if (privateBadge == enabled) return;
        privateBadge = enabled;
        invalidate();
    }

    void setTabToArrow(float progress) {
        if (tabToArrow == progress) return;
        tabToArrow = progress;
        invalidate();
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float density = getResources().getDisplayMetrics().density;
        canvas.save();
        canvas.translate(getWidth() / 2f, getHeight() / 2f);
        canvas.scale(density, density);
        ink.setColor(tint);
        ink.setStrokeWidth(1.7f);
        ink.setStrokeCap(Paint.Cap.ROUND);
        ink.setStrokeJoin(Paint.Join.ROUND);
        ink.setStyle(Paint.Style.STROKE);
        switch (shape) {
            case "back" -> arrow(canvas, -1);
            case "forward" -> arrow(canvas, 1);
            case "close" -> {
                canvas.drawLine(-5, -5, 5, 5, ink);
                canvas.drawLine(5, -5, -5, 5, ink);
            }
            case "plus" -> {
                canvas.drawLine(-6, 0, 6, 0, ink);
                canvas.drawLine(0, -6, 0, 6, ink);
            }
            case "more" -> {
                ink.setStyle(Paint.Style.FILL);
                for (int i = -1; i <= 1; i++) canvas.drawCircle(0, i * 5, 1.15f, ink);
            }
            case "tabs" -> drawTabsAction(canvas);
            case "up", "down" -> {
                int sign = shape.equals("up") ? -1 : 1;
                canvas.drawLine(-5, -2 * sign, 0, 3 * sign, ink);
                canvas.drawLine(0, 3 * sign, 5, -2 * sign, ink);
            }
            case "pin" -> {
                canvas.drawLine(0, 2, 0, 8, ink);
                rect.set(-4, -7, 4, 2);
                canvas.drawRoundRect(rect, 1.6f, 1.6f, ink);
            }
            case "private" -> drawLock(canvas, rect, ink);
            case "http" -> {
                canvas.drawLine(0, -7, -8, 7, ink);
                canvas.drawLine(0, -7, 8, 7, ink);
                canvas.drawLine(-8, 7, 8, 7, ink);
                canvas.drawLine(0, -2, 0, 2, ink);
                ink.setStyle(Paint.Style.FILL);
                canvas.drawCircle(0, 4.5f, 0.9f, ink);
            }
            case "reload" -> {
                rect.set(-7, -7, 7, 7);
                canvas.drawArc(rect, -65, 295, false, ink);
                canvas.drawLine(6, -7, 6, -2, ink);
                canvas.drawLine(1.5f, -2, 6, -2, ink);
            }
            case "reader" -> {
                rect.set(-8, -8, 8, 8);
                canvas.drawRoundRect(rect, 2, 2, ink);
                for (int y = -4; y <= 4; y += 4) canvas.drawLine(-4, y, y == 4 ? 1 : 4, y, ink);
            }
            case "bookmark" -> {
                canvas.drawLine(-5, -8, 5, -8, ink);
                canvas.drawLine(-5, -8, -5, 8, ink);
                canvas.drawLine(5, -8, 5, 8, ink);
                canvas.drawLine(-5, 8, 0, 4, ink);
                canvas.drawLine(5, 8, 0, 4, ink);
            }
            case "copy" -> {
                rect.set(-7, -8, 2, 3);
                canvas.drawRoundRect(rect, 2, 2, ink);
                rect.set(-2, -3, 7, 8);
                canvas.drawRoundRect(rect, 2, 2, ink);
            }
            case "share" -> {
                canvas.drawLine(0, -8, 0, 2, ink);
                canvas.drawLine(0, -8, -3.5f, -4.5f, ink);
                canvas.drawLine(0, -8, 3.5f, -4.5f, ink);
                rect.set(-7, -2, 7, 8);
                canvas.drawRoundRect(rect, 2, 2, ink);
            }
            case "history" -> {
                canvas.drawCircle(0, 0, 8, ink);
                canvas.drawLine(0, -4, 0, 0, ink);
                canvas.drawLine(0, 0, 4, 2, ink);
            }
            case "handoff" -> {
                canvas.drawRoundRect(-9, -6, 3, 3, 2, 2, ink);
                canvas.drawLine(-6, 6, 0, 6, ink);
                canvas.drawRoundRect(4, -2, 9, 8, 1.4f, 1.4f, ink);
            }
            case "shield" -> {
                canvas.drawLine(-7, -5, 0, -8, ink);
                canvas.drawLine(7, -5, 0, -8, ink);
                canvas.drawLine(-7, -5, -6, 3, ink);
                canvas.drawLine(7, -5, 6, 3, ink);
                canvas.drawLine(-6, 3, 0, 8, ink);
                canvas.drawLine(6, 3, 0, 8, ink);
            }
            case "download" -> {
                canvas.drawLine(0, -8, 0, 3, ink);
                canvas.drawLine(0, 3, -4, -1, ink);
                canvas.drawLine(0, 3, 4, -1, ink);
                canvas.drawLine(-7, 7, 7, 7, ink);
            }
            case "settings" -> {
                canvas.drawCircle(0, 0, 5.5f, ink);
                canvas.drawCircle(0, 0, 2.1f, ink);
                for (int index = 0; index < 8; index++) {
                    canvas.drawLine(0, -6, 0, -8, ink);
                    canvas.rotate(45);
                }
            }
            case "desktop" -> {
                rect.set(-8, -7, 8, 4);
                canvas.drawRoundRect(rect, 2, 2, ink);
                canvas.drawLine(0, 4, 0, 8, ink);
                canvas.drawLine(-4, 8, 4, 8, ink);
            }
            case "appearance" -> {
                rect.set(-8, -8, 8, 8);
                canvas.drawCircle(0, 0, 8, ink);
                ink.setStyle(Paint.Style.FILL);
                canvas.drawArc(rect, 90, 180, true, ink);
            }
            case "themes" -> {
                rect.set(-8, -7, 8, 7);
                canvas.drawRoundRect(rect, 2, 2, ink);
                canvas.drawCircle(3, -3, 1.4f, ink);
                canvas.drawLine(-7, 4, -2, -1, ink);
                canvas.drawLine(-2, -1, 2, 4, ink);
                canvas.drawLine(1, 3, 4, 1, ink);
                canvas.drawLine(4, 1, 8, 5, ink);
            }
            case "stack" -> {
                rect.set(-7, -4, 4, 8);
                canvas.drawRoundRect(rect, 2, 2, ink);
                canvas.drawLine(-3, -7, 7, -7, ink);
                canvas.drawLine(7, -7, 7, 4, ink);
            }
            case "browsing" -> {
                canvas.drawCircle(0, 0, 8, ink);
                canvas.drawLine(-8, 0, 8, 0, ink);
                rect.set(-3.3f, -8, 3.3f, 8);
                canvas.drawOval(rect, ink);
            }
            case "check" -> {
                canvas.drawLine(-6, 0, -1, 5, ink);
                canvas.drawLine(-1, 5, 7, -5, ink);
            }
            default -> {
                canvas.drawCircle(-2, -2, 5.5f, ink);
                canvas.drawLine(2, 2, 7, 7, ink);
            }
        }
        canvas.restore();
    }

    static void drawLock(Canvas canvas, RectF rect, Paint ink) {
        rect.set(-6.5f, -1, 6.5f, 8);
        canvas.drawRoundRect(rect, 2.4f, 2.4f, ink);
        rect.set(-4, -7.5f, 4, 0);
        canvas.drawArc(rect, 180, 180, false, ink);
        canvas.drawLine(0, 2, 0, 4.5f, ink);
    }

    private void drawTabsAction(Canvas canvas) {
        int fullAlpha = ink.getAlpha();
        if (tabToArrow < .72f) {
            float box = 1f - tabToArrow / .72f;
            ink.setAlpha(Math.round(fullAlpha * box));
            float halfHeight = 7f + 2f * box;
            rect.set(-9, -halfHeight, 9, halfHeight);
            canvas.drawRoundRect(rect, 4, 4, ink);
            ink.setStyle(Paint.Style.FILL);
            ink.setAlpha(Math.round(fullAlpha * Math.max(0f, 1f - tabToArrow / .48f)));
            if (privateBadge) canvas.drawCircle(8.2f, -8.2f, 2.6f, ink);
            ink.setTypeface(MEDIUM);
            ink.setTextAlign(Paint.Align.CENTER);
            ink.setTextSize(badge != null && badge.length() > 2 ? 8f : 10.5f);
            if (badge != null) canvas.drawText(badge, 0, -(ink.ascent() + ink.descent()) / 2, ink);
        }
        if (tabToArrow > .2f) {
            float reveal = (tabToArrow - .2f) / .8f;
            ink.setStyle(Paint.Style.STROKE);
            ink.setAlpha(Math.round(fullAlpha * reveal));
            canvas.save();
            canvas.scale(.78f + .22f * reveal, 1f);
            arrow(canvas, 1);
            canvas.restore();
        }
        ink.setAlpha(fullAlpha);
    }

    private void arrow(Canvas canvas, int sign) {
        canvas.drawLine(-7 * sign, 0, 7 * sign, 0, ink);
        canvas.drawLine(7 * sign, 0, 1 * sign, -6, ink);
        canvas.drawLine(7 * sign, 0, 1 * sign, 6, ink);
    }
}
