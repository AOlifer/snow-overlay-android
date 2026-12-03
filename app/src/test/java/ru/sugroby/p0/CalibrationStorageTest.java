package ru.sugroby.p0;

import static org.junit.Assert.*;

import org.junit.Test;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;

public class CalibrationStorageTest {
    private static final class Memory implements CalibrationStorage.Scalars {
        final Map<String, Integer> values = new HashMap<>();
        @Override public int getInt(String key, int fallback) { return values.getOrDefault(key, fallback); }
        @Override public boolean contains(String key) { return values.containsKey(key); }
        @Override public void putInts(Map<String, Integer> values) { this.values.putAll(values); }
    }

    @Test public void migrationKeepsElevenDpAndSnapshotsDockOnlyOnce() {
        Memory store = new Memory();
        store.values.put("offset_dp", 11);
        Calibration.Icon icons = CalibrationStorage.readIcon(store);
        assertEquals(11, icons.offsetDp);
        assertEquals(11, CalibrationStorage.readDock(store, icons).offsetDp);
        CalibrationStorage.writeIcon(store, new Calibration.Icon(64, 3, 21));
        assertEquals(21, CalibrationStorage.readIcon(store).offsetDp);
        Calibration.Icon dock = CalibrationStorage.readDock(store, CalibrationStorage.readIcon(store));
        assertEquals(11, dock.offsetDp);
        assertEquals(48, dock.sizeDp);
        assertEquals(4, dock.insetDp);
    }

    @Test public void dockEditsNeverOverwriteOrdinaryIconValues() {
        Memory store = new Memory();
        CalibrationStorage.writeIcon(store, new Calibration.Icon(48, 4, 11));
        CalibrationStorage.writeDock(store, new Calibration.Icon(72, 9, 17));
        Calibration.Icon icons = CalibrationStorage.readIcon(store);
        assertEquals(48, icons.sizeDp);
        assertEquals(4, icons.insetDp);
        assertEquals(11, icons.offsetDp);
        assertEquals(17, CalibrationStorage.readDock(store, icons).offsetDp);
    }

    @Test public void freshWidgetDoesNotInheritOrdinaryOrDockOffset() {
        Memory store = new Memory();
        CalibrationStorage.writeIcon(store, new Calibration.Icon(48, 4, 11));
        CalibrationStorage.writeDock(store, new Calibration.Icon(48, 4, 18));
        Calibration.Widget widget = Calibration.defaultWidget();
        assertTrue(widget.enabled);
        assertEquals(4, widget.topOffsetDp);
        assertEquals(4, widget.leftInsetDp);
        assertEquals(4, widget.rightInsetDp);
    }

    @Test public void profileRoundTripPreservesDisabledStateAndAsymmetricInsets() {
        Map<String, Calibration.Widget> profiles = new LinkedHashMap<>();
        profiles.put("profile-1", new Calibration.Widget(false, 23, 7, 42));
        profiles.put("profile-2", new Calibration.Widget(true, 3, 29, 11));
        Map<String, Calibration.Widget> restored = CalibrationStorage.decodeProfiles(CalibrationStorage.encodeProfiles(profiles));
        assertEquals(2, restored.size());
        assertFalse(restored.get("profile-1").enabled);
        assertEquals(23, restored.get("profile-1").leftInsetDp);
        assertEquals(7, restored.get("profile-1").rightInsetDp);
        assertEquals(42, restored.get("profile-1").topOffsetDp);
        assertEquals(29, restored.get("profile-2").rightInsetDp);
    }

    @Test public void temporaryBindingsCannotLeakIntoPersistentStorage() {
        Map<String, Calibration.Widget> values = new LinkedHashMap<>();
        values.put("t:1:3:0", new Calibration.Widget(true, 1, 2, 3));
        values.put("p:" + "a".repeat(64), new Calibration.Widget(false, 4, 5, 6));
        Map<String, Calibration.Widget> restored = CalibrationStorage.decodeWidgets(CalibrationStorage.encodeWidgets(values));
        assertEquals(1, restored.size());
        assertTrue(restored.containsKey("p:" + "a".repeat(64)));
        assertFalse(restored.values().iterator().next().enabled);
    }

    @Test public void profilesContainValuesWithoutAutomaticObjectBindings() {
        String identityKey = "p:" + "f".repeat(64);
        Map<String, Calibration.Widget> mixed = new LinkedHashMap<>();
        mixed.put(identityKey, new Calibration.Widget(true, 20, 10, 30));
        mixed.put("profile-7", new Calibration.Widget(true, 20, 10, 30));
        String encoded = CalibrationStorage.encodeProfiles(mixed);
        assertFalse(encoded.contains(identityKey));
        assertEquals(1, CalibrationStorage.decodeProfiles(encoded).size());
    }

    @Test public void corruptRecordsAreIgnoredAndUnsafeCoordinatesAreClamped() {
        String source = "profile-1|1|-5|999999|3\nprofile-2|bad|1|2|3\n"
                + "profile-3|1|broken|2|3\n../bad|1|2|3|4\n";
        Map<String, Calibration.Widget> restored = CalibrationStorage.decodeProfiles(source);
        assertEquals(1, restored.size());
        assertEquals(0, restored.get("profile-1").leftInsetDp);
        assertEquals(2048, restored.get("profile-1").rightInsetDp);
    }

    @Test public void persistedCollectionsHaveHardBounds() {
        Map<String, Calibration.Widget> profiles = new LinkedHashMap<>();
        Map<String, Calibration.Widget> objects = new LinkedHashMap<>();
        StringBuilder unboundedProfiles = new StringBuilder();
        for (int i = 1; i <= 160; i++) {
            Calibration.Widget values = new Calibration.Widget(true, i, 4, 4);
            profiles.put("profile-" + i, values);
            objects.put("p:" + String.format(java.util.Locale.ROOT, "%064x", i), values);
            unboundedProfiles.append("profile-").append(i).append("|1|4|4|4\n");
        }
        assertEquals(32, CalibrationStorage.decodeProfiles(CalibrationStorage.encodeProfiles(profiles)).size());
        assertEquals(32, CalibrationStorage.decodeProfiles(unboundedProfiles.toString()).size());
        assertEquals(128, CalibrationStorage.decodeWidgets(CalibrationStorage.encodeWidgets(objects)).size());
        assertTrue(CalibrationStorage.decodeProfiles("x".repeat(65537)).isEmpty());
    }
}
