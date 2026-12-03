package ru.sugroby.p0;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Local choices and manual profiles; no labels, node trees or coordinate-only durable IDs. */
public final class P0Preferences {
    private static final int MAX_TEMPORARY_WIDGETS = 64;
    private static final LinkedHashMap<String, Calibration.Widget> temporaryWidgets = new LinkedHashMap<>();
    private P0Preferences() { }

    public static final class Settings {
        public final boolean consentAccepted, enabled;
        public final int horizontalInsetDp, verticalOffsetDp, iconSizeDp;
        public final Calibration.Icon icons, dock;

        private Settings(boolean consent, boolean enabled, Calibration.Icon icons, Calibration.Icon dock) {
            this.consentAccepted = consent;
            this.enabled = consent && enabled;
            this.icons = icons;
            this.dock = dock;
            horizontalInsetDp = icons.insetDp;
            verticalOffsetDp = icons.offsetDp;
            iconSizeDp = icons.sizeDp;
        }
    }

    public static final class WidgetProfile {
        public final String id, label;
        public final Calibration.Widget values;

        private WidgetProfile(String id, Calibration.Widget values) {
            this.id = id;
            this.label = "Профиль " + id.substring("profile-".length());
            this.values = values;
        }
    }

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences("p0_local", Context.MODE_PRIVATE);
    }

    private static CalibrationStorage.Scalars scalars(SharedPreferences preferences) {
        return new CalibrationStorage.Scalars() {
            @Override public int getInt(String key, int fallback) { return preferences.getInt(key, fallback); }
            @Override public boolean contains(String key) { return preferences.contains(key); }
            @Override public void putInts(Map<String, Integer> values) {
                SharedPreferences.Editor editor = preferences.edit();
                for (Map.Entry<String, Integer> value : values.entrySet()) {
                    editor.putInt(value.getKey(), value.getValue());
                }
                editor.apply();
            }
        };
    }

    public static Settings read(Context context) {
        SharedPreferences p = prefs(context);
        CalibrationStorage.Scalars store = scalars(p);
        Calibration.Icon icons = CalibrationStorage.readIcon(store);
        return new Settings(p.getBoolean("consent", false), p.getBoolean("enabled", false),
                icons, CalibrationStorage.readDock(store, icons));
    }

    public static void acceptConsent(Context context) { prefs(context).edit().putBoolean("consent", true).apply(); }

    public static void revokeConsent(Context context) {
        prefs(context).edit().putBoolean("enabled", false).putBoolean("consent", false).apply();
        P0AccessibilityService.refreshSettings();
    }

    public static void setEnabled(Context context, boolean enabled) {
        prefs(context).edit().putBoolean("enabled", enabled && read(context).consentAccepted).apply();
        P0AccessibilityService.refreshSettings();
    }

    public static void setCalibration(Context context, int insetDp, int offsetDp, int iconDp) {
        CalibrationStorage.writeIcon(scalars(prefs(context)), new Calibration.Icon(iconDp, insetDp, offsetDp));
        P0AccessibilityService.refreshSettings();
    }

    public static void setDockCalibration(Context context, int insetDp, int offsetDp, int iconDp) {
        CalibrationStorage.writeDock(scalars(prefs(context)), new Calibration.Icon(iconDp, insetDp, offsetDp));
        P0AccessibilityService.refreshSettings();
    }

    public static void resetDockCalibration(Context context) {
        CalibrationStorage.Scalars store = scalars(prefs(context));
        CalibrationStorage.writeDock(store, CalibrationStorage.readIcon(store));
        P0AccessibilityService.refreshSettings();
    }

    public static synchronized Calibration.Widget readWidget(Context context,
            WidgetCalibrationBindings.Target target) {
        if (target == null || !target.isActive()) return Calibration.defaultWidget();
        Calibration.Widget result = target.persistent
                ? CalibrationStorage.decodeWidgets(prefs(context).getString("widget_values_v1", "")).get(target.key)
                : temporaryWidgets.get(target.key);
        return result == null ? Calibration.defaultWidget() : result;
    }

    public static synchronized boolean setWidgetCalibration(Context context,
            WidgetCalibrationBindings.Target target, Calibration.Widget values) {
        if (target == null || values == null || !target.isActive()) return false;
        if (target.persistent) {
            SharedPreferences p = prefs(context);
            LinkedHashMap<String, Calibration.Widget> map = CalibrationStorage.decodeWidgets(p.getString("widget_values_v1", ""));
            map.remove(target.key);
            while (map.size() >= CalibrationStorage.MAX_PERSISTENT_WIDGETS) map.remove(map.keySet().iterator().next());
            map.put(target.key, values);
            p.edit().putString("widget_values_v1", CalibrationStorage.encodeWidgets(map)).apply();
        } else {
            temporaryWidgets.remove(target.key);
            while (temporaryWidgets.size() >= MAX_TEMPORARY_WIDGETS) {
                temporaryWidgets.remove(temporaryWidgets.keySet().iterator().next());
            }
            temporaryWidgets.put(target.key, values);
        }
        P0AccessibilityService.refreshSettings();
        return true;
    }

    public static synchronized boolean resetWidgetCalibration(Context context,
            WidgetCalibrationBindings.Target target) {
        if (target == null || !target.isActive()) return false;
        temporaryWidgets.remove(target.key);
        if (target.persistent) {
            SharedPreferences p = prefs(context);
            LinkedHashMap<String, Calibration.Widget> map = CalibrationStorage.decodeWidgets(p.getString("widget_values_v1", ""));
            map.remove(target.key);
            p.edit().putString("widget_values_v1", CalibrationStorage.encodeWidgets(map)).apply();
        }
        P0AccessibilityService.refreshSettings();
        return true;
    }

    public static synchronized void clearTemporaryWidgetCalibrations() { temporaryWidgets.clear(); }

    /** Profiles contain only manual values and an automatic label, never an object binding. */
    public static synchronized List<WidgetProfile> savedWidgetProfiles(Context context) {
        List<WidgetProfile> profiles = new ArrayList<>();
        for (Map.Entry<String, Calibration.Widget> entry : CalibrationStorage.decodeProfiles(
                prefs(context).getString("widget_profiles_v1", "")).entrySet()) {
            profiles.add(new WidgetProfile(entry.getKey(), entry.getValue()));
        }
        return Collections.unmodifiableList(profiles);
    }

    public static synchronized WidgetProfile saveWidgetProfile(Context context,
            WidgetCalibrationBindings.Target target) {
        if (target == null || !target.isActive()) return null;
        SharedPreferences p = prefs(context);
        LinkedHashMap<String, Calibration.Widget> map = CalibrationStorage.decodeProfiles(p.getString("widget_profiles_v1", ""));
        if (map.size() >= CalibrationStorage.MAX_PROFILES) return null;
        int next = Math.max(1, p.getInt("widget_profile_next", 1));
        for (int attempt = 0; attempt <= CalibrationStorage.MAX_PROFILES; attempt++) {
            if (next == Integer.MAX_VALUE) return null;
            String id = "profile-" + next;
            if (!map.containsKey(id)) {
                Calibration.Widget values = readWidget(context, target);
                if (!target.isActive()) return null;
                map.put(id, values);
                p.edit().putString("widget_profiles_v1", CalibrationStorage.encodeProfiles(map))
                        .putInt("widget_profile_next", next + 1).apply();
                return new WidgetProfile(id, values);
            }
            next++;
        }
        return null;
    }

    public static synchronized boolean applyWidgetProfile(Context context,
            WidgetCalibrationBindings.Target target, String profileId) {
        if (target == null || !target.isActive()) return false;
        Calibration.Widget values = CalibrationStorage.decodeProfiles(
                prefs(context).getString("widget_profiles_v1", "")).get(profileId);
        return values != null && setWidgetCalibration(context, target, values);
    }

    public static synchronized boolean deleteWidgetProfile(Context context, String profileId) {
        SharedPreferences p = prefs(context);
        LinkedHashMap<String, Calibration.Widget> map = CalibrationStorage.decodeProfiles(p.getString("widget_profiles_v1", ""));
        if (map.remove(profileId) == null) return false;
        p.edit().putString("widget_profiles_v1", CalibrationStorage.encodeProfiles(map)).apply();
        return true;
    }
}
