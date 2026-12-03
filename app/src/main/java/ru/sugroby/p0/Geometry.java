package ru.sugroby.p0;

/** Android-free geometry so clamping and calibration can be tested on a JVM. */
public final class Geometry {
    private Geometry() { }

    public static final class Bounds {
        public final int left, top, right, bottom;

        public Bounds(int left, int top, int right, int bottom) {
            this.left = left;
            this.top = top;
            this.right = right;
            this.bottom = bottom;
        }

        public int width() { return right - left; }
        public int height() { return bottom - top; }
        public boolean valid() { return width() > 0 && height() > 0; }
        public boolean contains(Bounds other) {
            return valid() && other.valid() && other.left >= left && other.right <= right
                    && other.top >= top && other.bottom <= bottom;
        }
        public boolean same(Bounds other) {
            return other != null && left == other.left && top == other.top
                    && right == other.right && bottom == other.bottom;
        }
    }

    public static final class Support {
        public final Bounds bounds;
        public final boolean widget;
        public final boolean dock, lineVisible;
        public final float left, right, y;
        public final int index;

        public Support(Bounds bounds, boolean widget, float left, float right, float y, int index) {
            this(bounds, widget, false, true, left, right, y, index);
        }

        public Support(Bounds bounds, boolean widget, boolean dock, boolean lineVisible,
                float left, float right, float y, int index) {
            this.bounds = bounds;
            this.widget = widget;
            this.dock = dock;
            this.lineVisible = lineVisible;
            this.left = left;
            this.right = right;
            this.y = y;
            this.index = index;
        }
    }

    /** Returns null for invalid, offscreen, or collapsed candidate supports. */
    public static Support support(Bounds node, Bounds screen, boolean widget,
            float iconSizePx, float insetPx, float offsetPx, int index) {
        return support(node, screen, widget, false, iconSizePx, insetPx, offsetPx, index);
    }

    public static Support support(Bounds node, Bounds screen, boolean widget, boolean dock,
            float iconSizePx, float insetPx, float offsetPx, int index) {
        if (node == null || screen == null || !screen.contains(node)
                || !Float.isFinite(iconSizePx) || !Float.isFinite(insetPx)
                || !Float.isFinite(offsetPx) || iconSizePx <= 0 || insetPx < 0) {
            return null;
        }
        float width = widget ? node.width() : Math.min(iconSizePx, node.width());
        float centre = node.left + node.width() / 2f;
        float left = centre - width / 2f + insetPx;
        float right = centre + width / 2f - insetPx;
        float y = Math.max(screen.top, Math.min(screen.bottom - 1f, node.top + offsetPx));
        if (right - left < 2f) {
            return null;
        }
        return new Support(node, widget, dock, true, left, right, y, index);
    }

    /** A widget's asymmetric insets and top are independent of icon or dock calibration. */
    public static Support widgetSupport(Bounds node, Bounds screen, Calibration.Widget values,
            float density, int index) {
        if (node == null || screen == null || values == null || !values.enabled
                || !screen.contains(node) || !Float.isFinite(density) || density <= 0) {
            return null;
        }
        float left = Math.min(node.right, node.left + values.leftInsetDp * density);
        float right = Math.max(node.left, node.right - values.rightInsetDp * density);
        float y = Math.max(node.top, Math.min(node.bottom - 1f,
                node.top + values.topOffsetDp * density));
        if (!Float.isFinite(left) || !Float.isFinite(right) || !Float.isFinite(y)
                || right - left < 2f) {
            return null;
        }
        return new Support(node, true, false, true, left, right, y, index);
    }
}
