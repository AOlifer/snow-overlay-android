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
}
