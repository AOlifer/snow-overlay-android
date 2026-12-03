package ru.sugroby.p0;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/** Process-memory diagnostics. Never retains accessibility nodes, user text, or screenshots. */
public final class DiagnosticRepository {
    public enum Scene {
        DISCONNECTED, DISABLED, SCREEN_OFF, LOCKED, UNSUPPORTED_DISPLAY, TRANSITION,
        OTHER_WINDOW, UNKNOWN, FOLDER, SEARCH, APP_DRAWER, EDITING, HOME_CANDIDATE
    }

    public interface Listener {
        void onDiagnosticChanged(Snapshot snapshot);
    }

    public static final class Snapshot {
        public final boolean serviceConnected, overlayVisible, treeLimited;
        public final Scene scene;
        public final Scene lastHomeScene;
        public final String lastHomeReason;
        public final String reason, launcherPackage, launcherVersion;
        public final int visitedNodes, iconCount, widgetCount;
        public final long observedAtMillis, stateAtMillis, revision;
        public final List<String> structuralIds;
        public final List<Geometry.Support> supports;
        public final List<WidgetCalibrationBindings.Target> widgets;
        public final float density;

        public Snapshot(boolean connected, boolean visible, Scene scene, String reason,
                String home, String version, int visited, int icons, int widgets, boolean limited,
                long observedAt, long stateAt, long revision, List<String> ids,
                List<Geometry.Support> supports) {
            this(connected, visible, scene, reason, home, version, visited, icons, widgets,
                    limited, observedAt, stateAt, revision, ids, supports,
                    observedAt > 0 ? scene : Scene.UNKNOWN,
                    observedAt > 0 ? reason : "HOME ещё не исследован", Collections.emptyList(), 1f);
        }

        public Snapshot(boolean connected, boolean visible, Scene scene, String reason,
                String home, String version, int visited, int icons, int widgetCount, boolean limited,
                long observedAt, long stateAt, long revision, List<String> ids,
                List<Geometry.Support> supports, List<WidgetCalibrationBindings.Target> targets,
                float density) {
            this(connected, visible, scene, reason, home, version, visited, icons, widgetCount,
                    limited, observedAt, stateAt, revision, ids, supports,
                    observedAt > 0 ? scene : Scene.UNKNOWN,
                    observedAt > 0 ? reason : "HOME ещё не исследован", targets, density);
        }

        private Snapshot(boolean connected, boolean visible, Scene scene, String reason,
                String home, String version, int visited, int icons, int widgets, boolean limited,
                long observedAt, long stateAt, long revision, List<String> ids,
                List<Geometry.Support> supports, Scene homeScene, String homeReason,
                List<WidgetCalibrationBindings.Target> targets, float density) {
            this.serviceConnected = connected;
            this.overlayVisible = visible;
            this.scene = scene;
            this.lastHomeScene = homeScene;
            this.lastHomeReason = homeReason;
            this.reason = reason;
            this.launcherPackage = home;
            this.launcherVersion = version;
            this.visitedNodes = visited;
            this.iconCount = icons;
            this.widgetCount = widgets;
            this.treeLimited = limited;
            this.observedAtMillis = observedAt;
            this.stateAtMillis = stateAt;
            this.revision = revision;
            this.structuralIds = Collections.unmodifiableList(new ArrayList<>(ids));
            this.supports = Collections.unmodifiableList(new ArrayList<>(supports));
            this.widgets = Collections.unmodifiableList(new ArrayList<>(targets));
            this.density = density;
        }

        public Snapshot withState(boolean connected, boolean visible, Scene nextScene,
                String nextReason, String home, String version, long nextRevision) {
            boolean sameSource = launcherPackage.equals(home) && launcherVersion.equals(version);
            return new Snapshot(connected, visible, nextScene, nextReason, home, version,
                    sameSource ? visitedNodes : 0, sameSource ? iconCount : 0,
                    sameSource ? widgetCount : 0, sameSource && treeLimited,
                    sameSource ? observedAtMillis : 0, System.currentTimeMillis(), nextRevision,
                    sameSource ? structuralIds : Collections.emptyList(),
                    sameSource ? supports : Collections.emptyList(),
                    sameSource ? lastHomeScene : Scene.UNKNOWN,
                    sameSource ? lastHomeReason : "HOME изменился; предыдущее наблюдение сброшено",
                    sameSource ? widgets : Collections.emptyList(), sameSource ? density : 1f);
        }

        Snapshot withHomeResult(Scene homeScene, String homeReason) {
            return new Snapshot(serviceConnected, overlayVisible, scene, reason,
                    launcherPackage, launcherVersion, visitedNodes, iconCount, widgetCount,
                    treeLimited, observedAtMillis, stateAtMillis, revision, structuralIds,
                    supports, homeScene, homeReason, widgets, density);
        }

        public String toReport() {
            return "Сцена: " + scene + "\nПричина: " + reason
                    + "\nСлужба: " + serviceConnected + "; слой: " + overlayVisible
                    + "\nHOME: " + launcherPackage + "\nВерсия HOME: " + launcherVersion
                    + "\nПоследняя оценка HOME: " + lastHomeScene
                    + "\nПоследняя причина HOME: " + lastHomeReason
                    + "\nВремя последнего чтения HOME (Unix ms): " + observedAtMillis
                    + "\nПосещено узлов: " + visitedNodes + "; обход ограничен: " + treeLimited
                    + "\nКандидаты иконок: " + iconCount + "; виджетов: " + widgetCount
                    + "\nРевизия: " + revision
                    + "\nСтруктурные узлы HOME (до 48 записей, без текстов):\n" + String.join("\n", structuralIds)
                    + "\nРаспознавание сцены и опор — гипотеза P0, совместимость не подтверждена.";
        }
    }

    private static final CopyOnWriteArrayList<Listener> LISTENERS = new CopyOnWriteArrayList<>();
    private static volatile Snapshot latest = new Snapshot(false, false, Scene.DISCONNECTED,
            "Служба специальных возможностей не подключена", "не определён", "не определена",
            0, 0, 0, false, 0, System.currentTimeMillis(), 0,
            Collections.emptyList(), Collections.emptyList());

    private DiagnosticRepository() { }
    public static Snapshot latest() { return latest; }
    public static void addListener(Listener listener) { LISTENERS.addIfAbsent(listener); }
    public static void removeListener(Listener listener) { LISTENERS.remove(listener); }

    static void publish(Snapshot snapshot) {
        latest = snapshot;
        for (Listener listener : LISTENERS) {
            listener.onDiagnosticChanged(snapshot);
        }
    }
}
