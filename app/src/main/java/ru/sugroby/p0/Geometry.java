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
        public final float left, right, y;
        public final int index;

        public Support(Bounds bounds, boolean widget, float left, float right, float y, int index) {
            this.bounds = bounds;
            this.widget = widget;
            this.left = left;
            this.right = right;
            this.y = y;
            this.index = index;
        }
    }

    /** Returns null for invalid, offscreen, or collapsed candidate supports. */
    public static Support support(Bounds node, Bounds screen, boolean widget,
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
        return new Support(node, widget, left, right, y, index);
    }
}
