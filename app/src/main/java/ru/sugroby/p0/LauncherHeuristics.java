package ru.sugroby.p0;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/** Experimental structure-only adapter. A match is a P0 hypothesis, never device certification. */
public final class LauncherHeuristics {
    private LauncherHeuristics() { }

    public static final class Node {
        public final String id, className;
        public final String identityHash;
        public final Geometry.Bounds bounds;
        public final boolean clickable, longClickable, editable, focused;
        public final boolean inWorkspace, inDock, candidateAncestor;

        public Node(String id, String className, Geometry.Bounds bounds, boolean clickable,
                boolean longClickable, boolean editable, boolean focused, boolean inWorkspace,
                boolean inDock, boolean candidateAncestor) {
            this(id, className, bounds, clickable, longClickable, editable, focused,
                    inWorkspace, inDock, candidateAncestor, "");
        }

        public Node(String id, String className, Geometry.Bounds bounds, boolean clickable,
                boolean longClickable, boolean editable, boolean focused, boolean inWorkspace,
                boolean inDock, boolean candidateAncestor, String identityHash) {
            this.id = leafId(id);
            this.className = className == null ? "" : className;
            this.identityHash = normalizedIdentity(identityHash);
            this.bounds = bounds;
            this.clickable = clickable;
            this.longClickable = longClickable;
            this.editable = editable;
            this.focused = focused;
            this.inWorkspace = inWorkspace;
            this.inDock = inDock;
            this.candidateAncestor = candidateAncestor;
        }
    }

    public static final class Candidate {
        public final Geometry.Bounds bounds;
        public final boolean widget;
        public final boolean dock;
        public final String identityHash, structuralId, className;
        Candidate(Geometry.Bounds bounds, boolean widget) {
            this(bounds, widget, false, "", "", "");
        }

        public Candidate(Geometry.Bounds bounds, boolean widget, boolean dock,
                String identityHash, String structuralId, String className) {
            this.bounds = bounds;
            this.widget = widget;
            this.dock = dock;
            this.identityHash = normalizedIdentity(identityHash);
            this.structuralId = structuralId == null ? "" : structuralId;
            this.className = className == null ? "" : className;
        }
    }

    private static String normalizedIdentity(String value) {
        return value != null && value.matches("[a-fA-F0-9]{64}")
                ? value.toLowerCase(Locale.ROOT) : "";
    }

    public static final class Result {
        public final DiagnosticRepository.Scene scene;
        public final String reason;
        public final List<Candidate> candidates;
        public final long signature;

        Result(DiagnosticRepository.Scene scene, String reason, List<Candidate> candidates,
                long signature) {
            this.scene = scene;
            this.reason = reason;
            this.candidates = Collections.unmodifiableList(new ArrayList<>(candidates));
            this.signature = signature;
        }
    }

    public static String leafId(String id) {
        if (id == null) {
            return "";
        }
        int slash = id.lastIndexOf('/');
        return id.substring(slash + 1).toLowerCase(Locale.ROOT);
    }

    public static boolean isWorkspace(String id) {
        String s = leafId(id);
        return s.equals("workspace") || s.equals("home_workspace")
                || s.equals("workspace_content") || s.equals("home_screen_workspace")
                || s.equals("workspace_pager") || s.equals("workspace_pot_view")
                || s.equals("workspace_fast_recycler_view");
    }

    public static boolean isDock(String id) {
        String s = leafId(id);
        return s.equals("hotseat") || s.equals("hotseat_layout") || s.equals("dock")
                || s.equals("home_dock") || s.equals("dock_layout")
                || s.equals("hotseat_container") || s.equals("hotseat_cell_layout");
    }

    public static boolean isWidget(Node n) {
        String cls = n.className.toLowerCase(Locale.ROOT);
        return cls.contains("appwidgethostview") || n.id.equals("widget_host")
                || n.id.equals("app_widget_host") || n.id.equals("appwidget_host");
    }

    public static boolean isIcon(Node n, float density) {
        if (!(n.inWorkspace || n.inDock) || n.candidateAncestor || !n.bounds.valid()) {
            return false;
        }
        if (n.bounds.width() < 20 * density || n.bounds.height() < 20 * density
                || n.bounds.width() > 180 * density || n.bounds.height() > 200 * density) {
            return false;
        }
        String cls = n.className.toLowerCase(Locale.ROOT);
        boolean iconClass = cls.endsWith("bubbletextview") || cls.endsWith("foldericon")
                || cls.endsWith("iconview") || cls.endsWith("shortcutview");
        boolean iconId = n.id.equals("icon") || n.id.equals("app_icon")
                || n.id.equals("icon_container") || n.id.equals("folder_icon")
                || n.id.equals("icon_label") || n.id.equals("folder_icon_container")
                || n.id.equals("folder_icon_view");
        return !isWidget(n) && (iconClass || (iconId && (n.clickable || n.longClickable)));
    }

    public static Result analyze(List<Node> nodes, Geometry.Bounds screen, float density,
            boolean limited) {
        List<Candidate> candidates = new ArrayList<>();
        boolean workspace = false;
        DiagnosticRepository.Scene blocked = null;
        for (Node node : nodes) {
            workspace |= isWorkspace(node.id);
            DiagnosticRepository.Scene exclusion = exclusion(node);
            if (exclusion != null) {
                blocked = exclusion;
            }
            boolean widget = isWidget(node) && (node.inWorkspace || node.inDock)
                    && !node.candidateAncestor;
            if (!widget && !isIcon(node, density)) {
                continue;
            }
            if (!screen.contains(node.bounds)) {
                continue;
            }
            boolean duplicate = false;
            for (Candidate old : candidates) {
                if (old.bounds.same(node.bounds) || old.bounds.contains(node.bounds)) {
                    duplicate = true;
                    break;
                }
            }
            if (!duplicate && candidates.size() < 120) {
                candidates.add(new Candidate(node.bounds, widget, node.inDock,
                        node.identityHash, node.id, node.className));
            } else if (candidates.size() >= 120) {
                limited = true;
            }
        }
        long signature = 17;
        for (Candidate item : candidates) {
            signature = signature * 31 + item.bounds.left;
            signature = signature * 31 + item.bounds.top;
            signature = signature * 31 + item.bounds.right;
            signature = signature * 31 + item.bounds.bottom;
            signature = signature * 31 + (item.widget ? 1 : 0);
            signature = signature * 31 + (item.dock ? 1 : 0);
            // Scene stability uses geometry. Unproven producer IDs belong to the separate
            // calibration lease fingerprint and must not hide an otherwise stable scene.
        }
        if (limited) {
            return new Result(DiagnosticRepository.Scene.UNKNOWN,
                    "Достигнут предел обхода дерева; рисование заблокировано", candidates, signature);
        }
        if (blocked != null) {
            return new Result(blocked, "Найден структурный признак папки, поиска, списка или редактирования",
                    candidates, signature);
        }
        if (!workspace) {
            return new Result(DiagnosticRepository.Scene.UNKNOWN,
                    "Контейнер рабочего стола не узнан. Скопируйте структурный отчёт после возврата в приложение",
                    candidates, signature);
        }
        return new Result(DiagnosticRepository.Scene.HOME_CANDIDATE,
                "Найден workspace; распознавание сцены и геометрии пока является гипотезой P0",
                candidates, signature);
    }

    /** Bounded, structure-only sample for an explicitly copied P0 report. */
    public static String describeNode(Node node, float density) {
        String type = node.className;
        if (type.length() > 96 || !type.matches("[A-Za-z0-9_.$]+")) type = "unknown";
        return node.id + " | class=" + type
                + " | bounds=" + node.bounds.left + "," + node.bounds.top + ","
                + node.bounds.right + "," + node.bounds.bottom
                + " | click=" + node.clickable + "; long=" + node.longClickable
                + "; edit=" + node.editable + "; focus=" + node.focused
                + "; workspace=" + node.inWorkspace + "; dock=" + node.inDock
                + "; nested=" + node.candidateAncestor
                + "; icon=" + isIcon(node, density) + "; widget=" + isWidget(node);
    }

    private static DiagnosticRepository.Scene exclusion(Node node) {
        String id = node.id;
        if (id.equals("folder_content") || id.equals("folder_view")
                || id.equals("folder_scroll") || id.equals("folder_container")) {
            return DiagnosticRepository.Scene.FOLDER;
        }
        if (id.equals("search_results") || id.equals("search_result_container")
                || id.equals("search_recycler_view") || (node.editable && node.focused)) {
            return DiagnosticRepository.Scene.SEARCH;
        }
        if (id.equals("apps_view") || id.equals("apps_container")
                || id.equals("all_apps_container") || id.equals("all_apps_recycler_view")
                || id.equals("apps_recycler_view") || id.equals("apps_grid")
                || id.equals("apps_grid_view") || id.equals("apps_paged_view")) {
            return DiagnosticRepository.Scene.APP_DRAWER;
        }
        if (id.equals("overview_panel") || id.equals("overview_actions_view")
                || id.equals("edit_mode") || id.equals("edit_mode_panel")
                || id.equals("widget_picker") || id.equals("widgets_list_view")
                || id.equals("widgets_recycler_view") || id.equals("drop_target_bar")) {
            return DiagnosticRepository.Scene.EDITING;
        }
        return null;
    }
}
