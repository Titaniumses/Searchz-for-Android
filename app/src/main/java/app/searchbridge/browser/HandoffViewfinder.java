package app.searchbridge.browser;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.view.View;

import com.journeyapps.barcodescanner.BarcodeView;

/** Highlights the same area the camera decoder reads. */
final class HandoffViewfinder extends View {
    private final Paint ink = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path mask = new Path();
    private final Path mark = new Path();
    private final RectF area = new RectF();
    private final BarcodeView preview;
    private final int accent;

    HandoffViewfinder(Context context, BarcodeView preview, int accent) {
        super(context);
        this.preview = preview;
        this.accent = accent;
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        Rect frame = preview.isPreviewActive() ? preview.getFramingRect() : null;
        if (frame == null) {
            float side = Math.min(dp(300), Math.min(getWidth(), getHeight()) * .8f);
            float left = (getWidth() - side) / 2;
            float top = (getHeight() - side) / 2;
            area.set(left, top, left + side, top + side);
        } else {
            area.set(frame);
        }

        float radius = Math.min(dp(18), area.width() / 4);
        mask.rewind();
        mask.setFillType(Path.FillType.EVEN_ODD);
        mask.addRect(0, 0, getWidth(), getHeight(), Path.Direction.CW);
        mask.addRoundRect(area, radius, radius, Path.Direction.CW);
        ink.setStyle(Paint.Style.FILL);
        ink.setColor(0x88060908);
        canvas.drawPath(mask, ink);

        ink.setStyle(Paint.Style.STROKE);
        ink.setStrokeWidth(dp(1));
        ink.setColor(0x80ffffff);
        canvas.drawRoundRect(area, radius, radius, ink);
        ink.setColor(accent);
        ink.setStrokeWidth(dp(3));
        ink.setStrokeCap(Paint.Cap.ROUND);
        for (int corner = 0; corner < 4; corner++) {
            canvas.save();
            canvas.rotate(90f * corner, area.centerX(), area.centerY());
            mark.rewind();
            float left = area.left, top = area.top;
            float length = Math.min(dp(30), area.width() / 3);
            mark.moveTo(left, top + length);
            mark.lineTo(left, top + radius);
            mark.quadTo(left, top, left + radius, top);
            mark.lineTo(left + length, top);
            canvas.drawPath(mark, ink);
            canvas.restore();
        }
    }

    private float dp(int value) {
        return value * getResources().getDisplayMetrics().density;
    }
}
