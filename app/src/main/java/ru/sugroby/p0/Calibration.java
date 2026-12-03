package ru.sugroby.p0;

/** Values only. No launcher content or coordinate guesses are persisted in these records. */
public final class Calibration {
    private Calibration() { }

    public static final class Icon {
        public final int sizeDp, insetDp, offsetDp;

        public Icon(int sizeDp, int insetDp, int offsetDp) {
            this.sizeDp = clamp(sizeDp, 16, 120);
            this.insetDp = clamp(insetDp, 0, 40);
            this.offsetDp = clamp(offsetDp, -48, 96);
        }
    }

    public static final class Widget {
        public final boolean enabled;
        public final int leftInsetDp, rightInsetDp, topOffsetDp;

        public Widget(boolean enabled, int leftInsetDp, int rightInsetDp, int topOffsetDp) {
            this.enabled = enabled;
            this.leftInsetDp = clamp(leftInsetDp, 0, 2048);
            this.rightInsetDp = clamp(rightInsetDp, 0, 2048);
            this.topOffsetDp = clamp(topOffsetDp, 0, 2048);
        }
    }

    public static Icon defaultIcon() { return new Icon(48, 4, 4); }
    public static Widget defaultWidget() { return new Widget(true, 4, 4, 4); }

    static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(value, max));
    }
}
