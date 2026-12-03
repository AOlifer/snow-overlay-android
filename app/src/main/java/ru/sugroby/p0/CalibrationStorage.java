package ru.sugroby.p0;

import java.util.LinkedHashMap;
import java.util.Map;

/** Small Android-free persistence boundary for migrations and bounded, value-only profiles. */
public final class CalibrationStorage {
    public static final int MAX_PERSISTENT_WIDGETS = 128;
    public static final int MAX_PROFILES = 32;
    private static final int MAX_SERIALIZED_CHARS = 65536;

    public interface Scalars {
        int getInt(String key, int fallback);
        boolean contains(String key);
        void putInts(Map<String, Integer> values);
    }

    private CalibrationStorage() { }

    public static Calibration.Icon readIcon(Scalars store) {
        return new Calibration.Icon(store.getInt("icon_dp", 48),
                store.getInt("inset_dp", 4), store.getInt("offset_dp", 4));
    }

    public static Calibration.Icon readDock(Scalars store, Calibration.Icon ordinary) {
        if (!store.contains("dock_size_dp") || !store.contains("dock_inset_dp")
                || !store.contains("dock_offset_dp")) {
            // Write the first snapshot: future ordinary-icon edits must not move the dock.
            writeDock(store, ordinary);
            return ordinary;
        }
        return new Calibration.Icon(store.getInt("dock_size_dp", ordinary.sizeDp),
                store.getInt("dock_inset_dp", ordinary.insetDp),
                store.getInt("dock_offset_dp", ordinary.offsetDp));
    }

    public static void writeIcon(Scalars store, Calibration.Icon values) {
        Map<String, Integer> next = new LinkedHashMap<>();
        next.put("icon_dp", values.sizeDp);
        next.put("inset_dp", values.insetDp);
        next.put("offset_dp", values.offsetDp);
        store.putInts(next);
    }

    public static void writeDock(Scalars store, Calibration.Icon values) {
        Map<String, Integer> next = new LinkedHashMap<>();
        next.put("dock_size_dp", values.sizeDp);
        next.put("dock_inset_dp", values.insetDp);
        next.put("dock_offset_dp", values.offsetDp);
        store.putInts(next);
    }

    public static LinkedHashMap<String, Calibration.Widget> decodeWidgets(String text) {
        return decode(text, true, MAX_PERSISTENT_WIDGETS);
    }

    public static String encodeWidgets(Map<String, Calibration.Widget> values) {
        return encode(values, true, MAX_PERSISTENT_WIDGETS);
    }

    public static LinkedHashMap<String, Calibration.Widget> decodeProfiles(String text) {
        return decode(text, false, MAX_PROFILES);
    }

    public static String encodeProfiles(Map<String, Calibration.Widget> values) {
        return encode(values, false, MAX_PROFILES);
    }

    private static boolean validKey(String key, boolean persistent) {
        return key != null && key.matches(persistent ? "p:[a-f0-9]{64}" : "profile-[1-9][0-9]{0,9}");
    }

    private static LinkedHashMap<String, Calibration.Widget> decode(String text,
            boolean persistent, int maximum) {
        LinkedHashMap<String, Calibration.Widget> values = new LinkedHashMap<>();
        if (text == null || text.length() > MAX_SERIALIZED_CHARS) return values;
        for (String line : text.split("\\n")) {
            if (values.size() >= maximum) break;
            String[] parts = line.split("\\|", -1);
            if (parts.length != 5 || !validKey(parts[0], persistent)
                    || !(parts[1].equals("0") || parts[1].equals("1"))) continue;
            try {
                values.put(parts[0], new Calibration.Widget(parts[1].equals("1"),
                        Integer.parseInt(parts[2]), Integer.parseInt(parts[3]), Integer.parseInt(parts[4])));
            } catch (NumberFormatException ignored) {
                // Private stored data can be stale/corrupt; malformed records are never binding hints.
            }
        }
        return values;
    }

    private static String encode(Map<String, Calibration.Widget> values,
            boolean persistent, int maximum) {
        StringBuilder text = new StringBuilder();
        int count = 0;
        for (Map.Entry<String, Calibration.Widget> item : values.entrySet()) {
            if (count >= maximum) break;
            Calibration.Widget value = item.getValue();
            if (!validKey(item.getKey(), persistent) || value == null) continue;
            text.append(item.getKey()).append('|').append(value.enabled ? '1' : '0')
                    .append('|').append(value.leftInsetDp).append('|').append(value.rightInsetDp)
                    .append('|').append(value.topOffsetDp).append('\n');
            count++;
        }
        return text.toString();
    }
}
