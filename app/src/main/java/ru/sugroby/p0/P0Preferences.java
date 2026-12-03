package ru.sugroby.p0;

import android.content.Context;
import android.content.SharedPreferences;

/** Local diagnostic choices only. No launcher content is persisted. */
public final class P0Preferences {
    private P0Preferences() { }

    public static final class Settings {
        public final boolean consentAccepted;
        public final boolean enabled;
        public final int horizontalInsetDp;
        public final int verticalOffsetDp;
        public final int iconSizeDp;

        private Settings(boolean consent, boolean enabled, int inset, int offset, int size) {
            this.consentAccepted = consent;
            this.enabled = consent && enabled;
            this.horizontalInsetDp = clamp(inset, 0, 40);
            this.verticalOffsetDp = clamp(offset, -48, 96);
            this.iconSizeDp = clamp(size, 16, 120);
        }
    }

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences("p0_local", Context.MODE_PRIVATE);
    }

    public static Settings read(Context context) {
        SharedPreferences p = prefs(context);
        return new Settings(p.getBoolean("consent", false), p.getBoolean("enabled", false),
                p.getInt("inset_dp", 4), p.getInt("offset_dp", 4), p.getInt("icon_dp", 48));
    }

    public static void acceptConsent(Context context) {
        prefs(context).edit().putBoolean("consent", true).apply();
    }

    public static void revokeConsent(Context context) {
        prefs(context).edit().putBoolean("enabled", false).putBoolean("consent", false).apply();
        P0AccessibilityService.refreshSettings();
    }

    public static void setEnabled(Context context, boolean enabled) {
        prefs(context).edit().putBoolean("enabled", enabled && read(context).consentAccepted).apply();
        P0AccessibilityService.refreshSettings();
    }

    public static void setCalibration(Context context, int insetDp, int offsetDp, int iconDp) {
        Settings values = new Settings(true, false, insetDp, offsetDp, iconDp);
        prefs(context).edit().putInt("inset_dp", values.horizontalInsetDp)
                .putInt("offset_dp", values.verticalOffsetDp).putInt("icon_dp", values.iconSizeDp).apply();
        P0AccessibilityService.refreshSettings();
    }

    private static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(value, max));
    }
}
