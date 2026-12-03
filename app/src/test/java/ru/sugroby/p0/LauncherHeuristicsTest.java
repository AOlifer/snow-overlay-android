package ru.sugroby.p0;

import static org.junit.Assert.*;

import org.junit.Test;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

public class LauncherHeuristicsTest {
    private static final Geometry.Bounds SCREEN = new Geometry.Bounds(0, 0, 1080, 2400);

    private static LauncherHeuristics.Node workspace() {
        return new LauncherHeuristics.Node("test.home:id/workspace", "android.view.ViewGroup",
                SCREEN, false, false, false, false, true, false, false);
    }

    private static LauncherHeuristics.Node icon(int x, boolean ancestor) {
        return new LauncherHeuristics.Node("test.home:id/icon", "launcher.BubbleTextView",
                new Geometry.Bounds(x, 200, x + 80, 320), true, true, false, false,
                true, false, ancestor);
    }

    private static LauncherHeuristics.Result analyze(List<LauncherHeuristics.Node> nodes,
            boolean limited) {
        return LauncherHeuristics.analyze(nodes, SCREEN, 1f, limited);
    }

    @Test public void packageAndIconBoundsAloneDoNotConfirmHome() {
        LauncherHeuristics.Result result = analyze(Collections.singletonList(icon(100, false)), false);
        assertEquals(DiagnosticRepository.Scene.UNKNOWN, result.scene);
    }

    @Test public void workspacePlusIconProducesOnlyExperimentalHomeCandidate() {
        LauncherHeuristics.Result result = analyze(Arrays.asList(workspace(), icon(100, false)), false);
        assertEquals(DiagnosticRepository.Scene.HOME_CANDIDATE, result.scene);
        assertEquals(1, result.candidates.size());
        assertTrue(result.reason.contains("гипотезой P0"));
    }

    @Test public void visibleDrawerMarkerBlocksEvenWhenWorkspaceStillExistsBehindIt() {
        LauncherHeuristics.Node drawer = new LauncherHeuristics.Node("test.home:id/all_apps_container",
                "android.view.ViewGroup", SCREEN, false, false, false, false,
                false, false, false);
        assertEquals(DiagnosticRepository.Scene.APP_DRAWER,
                analyze(Arrays.asList(workspace(), icon(100, false), drawer), false).scene);
    }

    @Test public void folderAndEditMarkersBlockHomeCandidate() {
        for (String id : Arrays.asList("folder_content", "edit_mode_panel")) {
            LauncherHeuristics.Node marker = new LauncherHeuristics.Node(id, "android.view.ViewGroup",
                    SCREEN, false, false, false, false, false, false, false);
            DiagnosticRepository.Scene expected = id.startsWith("folder")
                    ? DiagnosticRepository.Scene.FOLDER : DiagnosticRepository.Scene.EDITING;
            assertEquals(expected, analyze(Arrays.asList(workspace(), marker), false).scene);
        }
    }

    @Test public void focusedEditableFieldBlocksWithoutReadingItsText() {
        LauncherHeuristics.Node input = new LauncherHeuristics.Node("unknown_search_field",
                "android.widget.EditText", new Geometry.Bounds(100, 300, 900, 400),
                true, false, true, true, false, false, false);
        assertEquals(DiagnosticRepository.Scene.SEARCH,
                analyze(Arrays.asList(workspace(), input), false).scene);
    }

    @Test public void incompleteTraversalCannotConfirmHome() {
        assertEquals(DiagnosticRepository.Scene.UNKNOWN,
                analyze(Arrays.asList(workspace(), icon(100, false)), true).scene);
    }

    @Test public void nestedAndDuplicateNodesDoNotProduceDuplicateSupports() {
        LauncherHeuristics.Result result = analyze(Arrays.asList(workspace(),
                icon(100, false), icon(100, true), icon(100, false)), false);
        assertEquals(1, result.candidates.size());
    }

    @Test public void iconOutsideVisibleScreenIsSkipped() {
        LauncherHeuristics.Result result = analyze(Arrays.asList(workspace(), icon(1050, false)), false);
        assertTrue(result.candidates.isEmpty());
    }

    @Test public void signatureTracksGeometryInsteadOfTimeOrUserLabels() {
        long first = analyze(Arrays.asList(workspace(), icon(100, false)), false).signature;
        long same = analyze(Arrays.asList(workspace(), icon(100, false)), false).signature;
        long moved = analyze(Arrays.asList(workspace(), icon(101, false)), false).signature;
        assertEquals(first, same);
        assertNotEquals(first, moved);
    }

    // IDs come from the user's P0-3 report. Bounds/classes/actions are synthetic test inputs.
    private static LauncherHeuristics.Node samsungWorkspace(String id) {
        return new LauncherHeuristics.Node("com.sec.android.app.launcher:id/" + id,
                "android.view.ViewGroup", SCREEN, false, false, false, false,
                LauncherHeuristics.isWorkspace(id), false, false);
    }

    @Test public void samsungWorkspaceIdsMakeChildIconsCandidates() {
        for (String id : Arrays.asList("workspace_pot_view", "workspace_fast_recycler_view")) {
            LauncherHeuristics.Node parent = samsungWorkspace(id);
            LauncherHeuristics.Node child = new LauncherHeuristics.Node("icon", "android.widget.ImageView",
                    new Geometry.Bounds(100, 200, 180, 280), true, false, false, false,
                    parent.inWorkspace, false, false);
            LauncherHeuristics.Result result = analyze(Arrays.asList(parent, child), false);
            assertEquals(DiagnosticRepository.Scene.HOME_CANDIDATE, result.scene);
            assertEquals(1, result.candidates.size());
        }
    }

    @Test public void samsungDockIconsAreCountedWithWorkspace() {
        for (String id : Arrays.asList("hotseat_container", "hotseat_cell_layout")) {
            LauncherHeuristics.Node child = new LauncherHeuristics.Node("icon_container", "android.view.ViewGroup",
                    new Geometry.Bounds(100, 2100, 180, 2220), false, true, false, false,
                    false, LauncherHeuristics.isDock(id), false);
            LauncherHeuristics.Result result = analyze(Arrays.asList(
                    samsungWorkspace("workspace_pot_view"), child), false);
            assertEquals(DiagnosticRepository.Scene.HOME_CANDIDATE, result.scene);
            assertEquals(1, result.candidates.size());
        }
    }

    @Test public void samsungHomeOrCellLayoutAloneDoesNotConfirmHome() {
        for (String id : Arrays.asList("home_screen", "wscelllayout", "wscelllayoutcontainer")) {
            LauncherHeuristics.Node parent = samsungWorkspace(id);
            assertFalse(parent.inWorkspace);
            assertEquals(DiagnosticRepository.Scene.UNKNOWN,
                    analyze(Arrays.asList(parent, icon(100, false)), false).scene);
        }
    }

    @Test public void samsungClosedFolderIsCandidateAndNotAnOpenFolderScene() {
        for (String id : Arrays.asList("folder_icon_container", "folder_icon_view")) {
            LauncherHeuristics.Node folder = new LauncherHeuristics.Node(id, "android.view.ViewGroup",
                    new Geometry.Bounds(100, 200, 180, 320), true, false, false, false,
                    LauncherHeuristics.isWorkspace("workspace_pot_view"), false, false);
            LauncherHeuristics.Result result = analyze(Arrays.asList(samsungWorkspace("workspace_pot_view"), folder), false);
            assertEquals(DiagnosticRepository.Scene.HOME_CANDIDATE, result.scene);
            assertEquals(1, result.candidates.size());
        }
    }

    @Test public void samsungWorkspaceDoesNotOverrideBlockingSceneMarkers() {
        for (String id : Arrays.asList("folder_content", "search_results", "apps_container", "edit_mode")) {
            LauncherHeuristics.Node marker = new LauncherHeuristics.Node(id, "android.view.ViewGroup",
                    SCREEN, false, false, false, false, false, false, false);
            assertNotEquals(DiagnosticRepository.Scene.HOME_CANDIDATE,
                    analyze(Arrays.asList(samsungWorkspace("workspace_pot_view"), marker), false).scene);
        }
    }

    @Test public void samsungIdsDoNotBypassIconActionOrAncestorGuards() {
        for (String id : Arrays.asList("icon", "icon_container", "folder_icon_container", "folder_icon_view")) {
            LauncherHeuristics.Node passive = new LauncherHeuristics.Node(id, "android.widget.ImageView",
                    new Geometry.Bounds(100, 200, 180, 280), false, false, false, false,
                    true, false, false);
            assertFalse(LauncherHeuristics.isIcon(passive, 1f));
            LauncherHeuristics.Node nested = new LauncherHeuristics.Node(id, "android.widget.ImageView",
                    passive.bounds, true, true, false, false, true, false, true);
            assertFalse(LauncherHeuristics.isIcon(nested, 1f));
        }
    }

    @Test public void changingUnprovenWidgetIdDoesNotChangeTheGeometryStabilitySignature() {
        LauncherHeuristics.Node first = new LauncherHeuristics.Node("widget_host",
                "android.appwidget.AppWidgetHostView", new Geometry.Bounds(100, 300, 600, 700),
                false, false, false, false, true, false, false,
                WidgetCalibrationBindings.hashIdentity("first"));
        LauncherHeuristics.Node second = new LauncherHeuristics.Node("widget_host",
                first.className, first.bounds, false, false, false, false, true, false, false,
                WidgetCalibrationBindings.hashIdentity("second"));
        assertEquals(analyze(Arrays.asList(workspace(), first), false).signature,
                analyze(Arrays.asList(workspace(), second), false).signature);
        WidgetCalibrationBindings bindings = new WidgetCalibrationBindings();
        WidgetCalibrationBindings.Target old = bindings.reconcile("test.home/v1",
                analyze(Arrays.asList(workspace(), first), false).candidates).get(0);
        bindings.reconcile("test.home/v1", analyze(Arrays.asList(workspace(), second), false).candidates);
        assertFalse(old.isActive());
    }
}
