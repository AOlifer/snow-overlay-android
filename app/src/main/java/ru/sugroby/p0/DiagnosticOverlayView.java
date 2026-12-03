package ru.sugroby.p0;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.view.View;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Passive canvas. Its WindowManager window must be NOT_TOUCHABLE and NOT_FOCUSABLE. */
final class DiagnosticOverlayView extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float density;
    private final int[] location = new int[2];
    private List<Geometry.Support> supports = Collections.emptyList();
    private boolean drawing;

    DiagnosticOverlayView(Context context) {
        super(context);
        density = getResources().getDisplayMetrics().density;
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        setClickable(false);
        setLongClickable(false);
        setFocusable(false);
        setFocusableInTouchMode(false);
        setBackgroundColor(Color.TRANSPARENT);
    }

    void show(List<Geometry.Support> next) {
        supports = new ArrayList<>(next);
        drawing = true;
        invalidate();
    }

    void clear() {
        drawing = false;
        supports = Collections.emptyList();
        invalidate();
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (!drawing) {
            return;
        }
        getLocationOnScreen(location);
        canvas.save();
        canvas.translate(-location[0], -location[1]);
        paint.setStrokeWidth(1.5f * density);
        paint.setTextSize(11 * density);
        for (Geometry.Support support : supports) {
            Geometry.Bounds b = support.bounds;
            paint.setStyle(Paint.Style.STROKE);
            paint.setColor(support.widget ? 0xFFFFB74D : 0xFF40C4FF);
            canvas.drawRect(b.left, b.top, b.right, b.bottom, paint);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(support.widget ? 0xFFFF80AB : 0xFF69F0AE);
            if (support.lineVisible) {
                canvas.drawLine(support.left, support.y, support.right, support.y, paint);
                canvas.drawCircle(support.left, support.y, 2 * density, paint);
                canvas.drawCircle(support.right, support.y, 2 * density, paint);
            }
            canvas.drawText(support.index + (support.lineVisible ? "" : " · без линии"), b.left + 2 * density,
                    Math.min(b.bottom - 2 * density, b.top + 13 * density), paint);
        }
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xD9000000);
        canvas.drawRoundRect(8 * density, 38 * density, 306 * density, 66 * density,
                6 * density, 6 * density, paint);
        paint.setColor(Color.WHITE);
        paint.setTextSize(12 * density);
        int lines = 0;
        for (Geometry.Support support : supports) if (support.lineVisible) lines++;
        canvas.drawText("P0 · гипотеза HOME · опоры: " + lines + "/" + supports.size(), 14 * density,
                56 * density, paint);
        canvas.restore();
    }
}
