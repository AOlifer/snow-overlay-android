package ru.sugroby.p0;

import static org.junit.Assert.*;

import org.junit.Test;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

public class WidgetCalibrationBindingsTest {
    private static final String CONTEXT = "home/version-18|1080x2340|density-450";
    private static final Geometry.Bounds BOX = new Geometry.Bounds(100, 200, 600, 500);

    private static LauncherHeuristics.Candidate widget(String identity) {
        return new LauncherHeuristics.Candidate(BOX, true, false,
                WidgetCalibrationBindings.hashIdentity(identity), "widget_host", "home.WidgetHost");
    }

    @Test public void stableObservationKeepsTheHandleDuringAnActivityRoundTrip() {
        WidgetCalibrationBindings bindings = new WidgetCalibrationBindings();
        WidgetCalibrationBindings.Target first = bindings.reconcile(CONTEXT, Collections.singletonList(widget(null))).get(0);
        WidgetCalibrationBindings.Target again = bindings.reconcile(CONTEXT, Collections.singletonList(widget(null))).get(0);
        assertSame(first, again);
        assertTrue(first.isActive());
        assertFalse(first.persistent);
        assertEquals(1, first.index);
    }

    @Test public void pageTransitionExpiresOldEditorsEvenForIdenticalLayouts() {
        WidgetCalibrationBindings bindings = new WidgetCalibrationBindings();
        WidgetCalibrationBindings.Target first = bindings.reconcile(CONTEXT, Collections.singletonList(widget(null))).get(0);
        bindings.invalidate();
        WidgetCalibrationBindings.Target second = bindings.reconcile(CONTEXT, Collections.singletonList(widget(null))).get(0);
        assertFalse(first.isActive());
        assertTrue(second.isActive());
        assertNotEquals(first.key, second.key);
    }

    @Test public void aProducerIdDoesNotAuthorizePersistenceWithoutAdapterEvidence() {
        WidgetCalibrationBindings.Target target = new WidgetCalibrationBindings()
                .reconcile(CONTEXT, Collections.singletonList(widget("opaque-widget-id"))).get(0);
        assertTrue(target.hasIdentity);
        assertFalse(target.persistent);
        assertTrue(target.key.startsWith("t:"));
    }

    @Test public void trustedUniqueIdUsesAnOpaqueContextAndBoundsScopedKey() {
        List<LauncherHeuristics.Candidate> input = Collections.singletonList(widget("opaque-widget-id"));
        WidgetCalibrationBindings.Target first = new WidgetCalibrationBindings().reconcile(CONTEXT, input, true).get(0);
        WidgetCalibrationBindings.Target restored = new WidgetCalibrationBindings().reconcile(CONTEXT, input, true).get(0);
        WidgetCalibrationBindings.Target otherConfig = new WidgetCalibrationBindings().reconcile(CONTEXT + "|font-large", input, true).get(0);
        assertTrue(first.persistent);
        assertEquals(first.key, restored.key);
        assertNotEquals(first.key, otherConfig.key);
        assertTrue(first.key.matches("p:[a-f0-9]{64}"));
        assertFalse(first.key.contains("opaque-widget-id"));
    }

    @Test public void duplicateProducerIdsCannotCreatePersistentBindings() {
        LauncherHeuristics.Candidate duplicate = new LauncherHeuristics.Candidate(
                new Geometry.Bounds(100, 600, 600, 900), true, false,
                WidgetCalibrationBindings.hashIdentity("same"), "widget_host", "home.WidgetHost");
        List<WidgetCalibrationBindings.Target> targets = new WidgetCalibrationBindings()
                .reconcile(CONTEXT, Arrays.asList(widget("same"), duplicate), true);
        assertEquals(2, targets.size());
        assertFalse(targets.get(0).persistent);
        assertFalse(targets.get(1).persistent);
        assertNotEquals(targets.get(0).key, targets.get(1).key);
    }

    @Test public void replacementAtTheSameCoordinatesInvalidatesThePreviousHandle() {
        WidgetCalibrationBindings bindings = new WidgetCalibrationBindings();
        WidgetCalibrationBindings.Target first = bindings.reconcile(CONTEXT, Collections.singletonList(widget("first"))).get(0);
        WidgetCalibrationBindings.Target next = bindings.reconcile(CONTEXT, Collections.singletonList(widget("second"))).get(0);
        assertFalse(first.isActive());
        assertNotEquals(first.key, next.key);
    }

    @Test public void structuralReplacementAlsoChangesAProvenPersistentKey() {
        WidgetCalibrationBindings bindings = new WidgetCalibrationBindings();
        WidgetCalibrationBindings.Target first = bindings.reconcile(CONTEXT, Collections.singletonList(widget("same")), true).get(0);
        LauncherHeuristics.Candidate replacement = new LauncherHeuristics.Candidate(BOX, true, false,
                WidgetCalibrationBindings.hashIdentity("same"), "another_widget_host", "home.OtherHost");
        WidgetCalibrationBindings.Target next = bindings.reconcile(CONTEXT, Collections.singletonList(replacement), true).get(0);
        assertFalse(first.isActive());
        assertNotEquals(first.key, next.key);
    }

    @Test public void movingAnOrdinaryIconInvalidatesUnidentifiedWidgetLayoutBindings() {
        WidgetCalibrationBindings bindings = new WidgetCalibrationBindings();
        LauncherHeuristics.Candidate icon = new LauncherHeuristics.Candidate(
                new Geometry.Bounds(20, 20, 80, 120), false, false, "", "icon", "home.Icon");
        WidgetCalibrationBindings.Target first = bindings.reconcile(CONTEXT, Arrays.asList(icon, widget(null))).get(0);
        assertEquals(2, first.index);
        LauncherHeuristics.Candidate moved = new LauncherHeuristics.Candidate(
                new Geometry.Bounds(25, 20, 85, 120), false, false, "", "icon", "home.Icon");
        WidgetCalibrationBindings.Target next = bindings.reconcile(CONTEXT, Arrays.asList(moved, widget(null))).get(0);
        assertFalse(first.isActive());
        assertNotEquals(first.key, next.key);
    }

    @Test public void configurationChangesOrUnknownContextExpireTargets() {
        WidgetCalibrationBindings bindings = new WidgetCalibrationBindings();
        WidgetCalibrationBindings.Target first = bindings.reconcile(CONTEXT, Collections.singletonList(widget(null))).get(0);
        WidgetCalibrationBindings.Target changed = bindings.reconcile(CONTEXT.replace("450", "420"), Collections.singletonList(widget(null))).get(0);
        assertFalse(first.isActive());
        assertTrue(changed.isActive());
        assertTrue(bindings.reconcile("", Collections.singletonList(widget(null))).isEmpty());
        assertFalse(changed.isActive());
    }

    @Test public void bindingsAreBoundedAndOversizedInputFailsClosed() {
        WidgetCalibrationBindings bindings = new WidgetCalibrationBindings();
        List<LauncherHeuristics.Candidate> candidates = new ArrayList<>();
        for (int i = 0; i < 80; i++) candidates.add(new LauncherHeuristics.Candidate(
                new Geometry.Bounds(i, 10, i + 100, 110), true, false, "", "host", "home.WidgetHost"));
        List<WidgetCalibrationBindings.Target> targets = bindings.reconcile(CONTEXT, candidates);
        assertEquals(64, targets.size());
        WidgetCalibrationBindings.Target first = targets.get(0);
        while (candidates.size() < 121) candidates.add(widget(null));
        assertTrue(bindings.reconcile(CONTEXT, candidates).isEmpty());
        assertFalse(first.isActive());
    }
}
