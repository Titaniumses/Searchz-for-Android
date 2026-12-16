package app.searchbridge.browser;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.widget.FrameLayout;

/** The home mark's tinted silhouette is drawn behind an independently animated glyph. */
final class HomeSearchMark extends FrameLayout {
    enum Shape { SQUIRCLE, CIRCLE, SOFT_GEAR }

    private static final int POINTS = 32;
    private static final float[][] CONTOURS = createContours();
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path outline = new Path();
    private final float[] points = new float[POINTS * 2];
    private final Glyph glyph;

    HomeSearchMark(Context context, int glyphColor, int plateColor) {
        super(context);
        setWillNotDraw(false);
        glyph = new Glyph(context, "search", glyphColor);
        addView(glyph, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        fill.setColor(plateColor);
        setContour(Shape.SQUIRCLE, Shape.SQUIRCLE, 0f);
    }

    Glyph glyph() {
        return glyph;
    }

    void setAppearance(boolean privatePage, int glyphColor, int plateColor) {
        glyph.setShape(privatePage ? "private" : "search");
        glyph.setTint(glyphColor);
        if (fill.getColor() != plateColor) {
            fill.setColor(plateColor);
            invalidate();
        }
    }

    void setContour(Shape from, Shape to, float progress) {
        float[] start = CONTOURS[from.ordinal()];
        float[] end = CONTOURS[to.ordinal()];
        for (int i = 0; i < points.length; i++) {
            points[i] = start[i] + (end[i] - start[i]) * progress;
        }
        // The contour points share tangents across each join, including during interpolation.
        outline.rewind();
        outline.moveTo(points[0], points[1]);
        for (int current = 0; current < points.length; current += 2) {
            int previous = (current + points.length - 2) % points.length;
            int next = (current + 2) % points.length;
            int following = (current + 4) % points.length;
            outline.cubicTo(
                    points[current] + (points[next] - points[previous]) / 6f,
                    points[current + 1] + (points[next + 1] - points[previous + 1]) / 6f,
                    points[next] - (points[following] - points[current]) / 6f,
                    points[next + 1] - (points[following + 1] - points[current + 1]) / 6f,
                    points[next], points[next + 1]);
        }
        outline.close();
        invalidate();
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float radius = Math.min(getWidth(), getHeight()) / 2f;
        canvas.save();
        canvas.translate(getWidth() / 2f, getHeight() / 2f);
        canvas.scale(radius, radius);
        canvas.drawPath(outline, fill);
        canvas.restore();
    }

    private static float[][] createContours() {
        float[][] contours = new float[Shape.values().length][POINTS * 2];
        for (int i = 0; i < POINTS; i++) {
            double angle = 2 * Math.PI * i / POINTS;
            double x = Math.cos(angle);
            double y = Math.sin(angle);
            setPoint(contours[Shape.SQUIRCLE.ordinal()], i, x, y, squircleRadius(x, y));
            setPoint(contours[Shape.CIRCLE.ordinal()], i, x, y, 1);
            setPoint(contours[Shape.SOFT_GEAR.ordinal()], i, x, y, .91 + .09 * Math.cos(8 * angle));
        }
        return contours;
    }

    private static void setPoint(float[] contour, int i, double x, double y, double radius) {
        contour[2 * i] = (float) (x * radius);
        contour[2 * i + 1] = (float) (y * radius);
    }

    private static double squircleRadius(double x, double y) {
        // Match the resting Search button's 20dp corners in its 58dp box.
        double corner = 20d / 29;
        double inset = 1 - corner;
        double horizontal = Math.abs(x);
        double vertical = Math.abs(y);
        double larger = Math.max(horizontal, vertical);
        if (Math.min(horizontal, vertical) <= larger * inset) return 1 / larger;
        double projection = (horizontal + vertical) * inset;
        return projection + Math.sqrt(corner * corner + projection * projection - 2 * inset * inset);
    }
}
