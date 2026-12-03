package ru.sugroby.p0;

import static org.junit.Assert.*;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.junit.Test;

public class DiagnosticRepositoryTest {
    private static DiagnosticRepository.Snapshot sample() {
        return new DiagnosticRepository.Snapshot(true, false, DiagnosticRepository.Scene.UNKNOWN,
                "Контейнер workspace не найден", "test.home", "1 (1)", 12, 0, 0, false,
                100, 100, 1, Collections.singletonList("home_container"), Collections.emptyList());
    }

    @Test public void returningToControlActivityRetainsLastHomeReason() {
        DiagnosticRepository.Snapshot later = sample().withState(true, false,
                DiagnosticRepository.Scene.OTHER_WINDOW, "Активно другое приложение",
                "test.home", "1 (1)", 2);
        assertEquals(DiagnosticRepository.Scene.OTHER_WINDOW, later.scene);
        assertEquals(DiagnosticRepository.Scene.UNKNOWN, later.lastHomeScene);
        assertEquals("Контейнер workspace не найден", later.lastHomeReason);
        assertEquals(12, later.visitedNodes);
        assertTrue(later.toReport().contains("Контейнер workspace не найден"));
    }

    @Test public void differentHomeCannotInheritOldHomeStructuralIds() {
        DiagnosticRepository.Snapshot changed = sample().withState(true, false,
                DiagnosticRepository.Scene.TRANSITION, "HOME изменился",
                "other.home", "1 (1)", 2);
        assertTrue(changed.structuralIds.isEmpty());
        assertEquals(0, changed.visitedNodes);
        assertEquals(0, changed.observedAtMillis);
    }

    @Test public void homeUpgradeResetsPreviousSample() {
        DiagnosticRepository.Snapshot changed = sample().withState(true, false,
                DiagnosticRepository.Scene.TRANSITION, "Версия HOME изменилась",
                "test.home", "2 (2)", 2);
        assertTrue(changed.structuralIds.isEmpty());
        assertEquals(0, changed.visitedNodes);
    }

    @Test public void callerCannotMutatePublishedStructuralIds() {
        List<String> original = new ArrayList<>();
        original.add("workspace");
        DiagnosticRepository.Snapshot value = new DiagnosticRepository.Snapshot(true, false,
                DiagnosticRepository.Scene.HOME_CANDIDATE, "P0", "test.home", "1", 1, 0, 0,
                false, 100, 100, 1, original, Collections.emptyList());
        original.clear();
        assertEquals(Collections.singletonList("workspace"), value.structuralIds);
        try {
            value.structuralIds.add("unexpected");
            fail("Published list must be immutable");
        } catch (UnsupportedOperationException expected) {
            // Contract verified.
        }
    }

    @Test public void controlActivityRoundTripRetainsWidgetHandleAndHomeDensity() {
        WidgetCalibrationBindings bindings = new WidgetCalibrationBindings();
        List<WidgetCalibrationBindings.Target> targets = bindings.reconcile("test.home/v1/1080x2340",
                Collections.singletonList(new LauncherHeuristics.Candidate(
                        new Geometry.Bounds(100, 300, 600, 700), true, false,
                        "", "widget_host", "android.appwidget.AppWidgetHostView")), false);
        DiagnosticRepository.Snapshot home = new DiagnosticRepository.Snapshot(true, true,
                DiagnosticRepository.Scene.HOME_CANDIDATE, "P0", "test.home", "1", 1, 0, 1,
                false, 100, 100, 1, Collections.emptyList(), Collections.emptyList(), targets, 2.8f);
        DiagnosticRepository.Snapshot editor = home.withState(true, false,
                DiagnosticRepository.Scene.OTHER_WINDOW, "Редактор", "test.home", "1", 2);
        assertSame(targets.get(0), editor.widgets.get(0));
        assertTrue(editor.widgets.get(0).isActive());
        assertEquals(2.8f, editor.density, 0.0001f);
        bindings.invalidate();
        assertFalse(editor.widgets.get(0).isActive());
    }

    @Test public void launcherChangeCannotReuseWidgetEditorFromLastHome() {
        WidgetCalibrationBindings bindings = new WidgetCalibrationBindings();
        List<WidgetCalibrationBindings.Target> targets = bindings.reconcile("test.home/v1",
                Collections.singletonList(new LauncherHeuristics.Candidate(
                        new Geometry.Bounds(100, 300, 600, 700), true)), false);
        DiagnosticRepository.Snapshot home = new DiagnosticRepository.Snapshot(true, true,
                DiagnosticRepository.Scene.HOME_CANDIDATE, "P0", "test.home", "1", 1, 0, 1,
                false, 100, 100, 1, Collections.emptyList(), Collections.emptyList(), targets, 3f);
        DiagnosticRepository.Snapshot changed = home.withState(true, false,
                DiagnosticRepository.Scene.TRANSITION, "HOME изменился", "other.home", "1", 2);
        assertTrue(changed.widgets.isEmpty());
        assertEquals(1f, changed.density, 0.0001f);
    }
}
