package ru.sugroby.p0;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.MagnificationConfig;
import android.app.KeyguardManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.res.Configuration;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.util.DisplayMetrics;
import android.view.Display;
import android.view.Gravity;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** Structure-only P0 probe. It does not read node text, send gestures, or capture the screen. */
public final class P0AccessibilityService extends AccessibilityService {
    private static final long SETTLE_MS = 260;
    private static final long CONFIRM_MS = 160;
    private static final int MAX_NODES = 900;
    private static final int MAX_DEPTH = 32;
    private static final int MAX_CHILDREN = 120;
    private static final long MAX_TRAVERSAL_MS = 100;
    private static WeakReference<P0AccessibilityService> live = new WeakReference<>(null);

    private final Handler handler = new Handler(Looper.getMainLooper());
    private WindowManager windowManager;
    private DiagnosticOverlayView overlay;
    private String launcherPackage = "не определён";
    private String launcherVersion = "не определена";
    private String launcherIdentity = "";
    private boolean homeChanged;
    private long revision;
    private boolean connected;
    private boolean receiverRegistered;
    private Runnable pending;
    private final WidgetCalibrationBindings widgetBindings = new WidgetCalibrationBindings();
    private boolean calibrationUiExpected;
    private Runnable pendingWidgetEditor;

    /** One-shot navigation requested explicitly in the calibration Activity. */
    public static boolean requestWidgetEditor() {
        P0AccessibilityService service = live.get();
        if (service == null || !service.connected || !P0Preferences.read(service).enabled) return false;
        service.cancelWidgetEditor();
        service.pendingWidgetEditor = () -> {
            service.pendingWidgetEditor = null;
            DiagnosticRepository.Snapshot snapshot = DiagnosticRepository.latest();
            PowerManager power = (PowerManager) service.getSystemService(POWER_SERVICE);
            KeyguardManager keyguard = (KeyguardManager) service.getSystemService(KEYGUARD_SERVICE);
            if (!service.connected || !P0Preferences.read(service).enabled
                    || power == null || !power.isInteractive() || keyguard == null
                    || keyguard.isKeyguardLocked() || !snapshot.overlayVisible
                    || snapshot.scene != DiagnosticRepository.Scene.HOME_CANDIDATE) return;
            AccessibilityNodeInfo root = null;
            try {
                root = Build.VERSION.SDK_INT >= 33
                        ? service.getRootInActiveWindow(0) : service.getRootInActiveWindow();
                if (root == null) return;
                if (!service.launcherPackage.contentEquals(emptyIfNull(root.getPackageName()))) return;
                DisplayMetrics currentDisplay = new DisplayMetrics();
                service.windowManager.getDefaultDisplay().getRealMetrics(currentDisplay);
                Geometry.Bounds currentScreen = new Geometry.Bounds(0, 0,
                        currentDisplay.widthPixels, currentDisplay.heightPixels);
                if (currentScreen.width() >= currentScreen.height() || service.magnified()
                        || service.checkWindows(root.getWindowId(), currentScreen) != null) return;
                Intent editor = new Intent(service, MainActivity.class)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP
                                | Intent.FLAG_ACTIVITY_SINGLE_TOP)
                        .putExtra(MainActivity.EXTRA_REFRESH_WIDGET_TARGETS, true);
                service.startActivity(editor);
            } catch (RuntimeException unavailable) {
                service.calibrationUiExpected = false;
                service.clearOverlay();
                service.widgetBindings.invalidate();
                service.publishState(DiagnosticRepository.Scene.UNKNOWN,
                        "Android не открыл редактор страницы; вернитесь в приложение вручную", false);
            } finally {
                if (root != null) root.recycle();
            }
        };
        service.handler.postDelayed(service.pendingWidgetEditor, 8000);
        return true;
    }

    public static void cancelWidgetEditorRequest() {
        P0AccessibilityService service = live.get();
        if (service != null) service.cancelWidgetEditor();
    }

    private void cancelWidgetEditor() {
        if (pendingWidgetEditor != null) {
            handler.removeCallbacks(pendingWidgetEditor);
            pendingWidgetEditor = null;
        }
    }

    private final BroadcastReceiver screenReceiver = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            widgetBindings.invalidate();
            invalidateScene(DiagnosticRepository.Scene.TRANSITION,
                    "Изменилось состояние экрана или блокировки", SETTLE_MS);
        }
    };

    private final MagnificationController.OnMagnificationChangedListener magnificationListener =
            (controller, region, scale, centerX, centerY) -> {
                widgetBindings.invalidate();
                invalidateScene(DiagnosticRepository.Scene.UNSUPPORTED_DISPLAY,
                        "Изменилось системное увеличение экрана", SETTLE_MS);
            };

    /** Called by local settings UI; there is no remote or exported control receiver. */
    public static void refreshSettings() {
        P0AccessibilityService service = live.get();
        if (service != null) {
            service.handler.post(() -> {
                if (service.connected) {
                    service.invalidateScene(DiagnosticRepository.Scene.TRANSITION,
                            "Настройки изменены; повторная проверка рабочего стола", SETTLE_MS);
                }
            });
        }
    }

    @Override protected void onServiceConnected() {
        super.onServiceConnected();
        connected = true;
        live = new WeakReference<>(this);
        windowManager = (WindowManager) getSystemService(WINDOW_SERVICE);
        IntentFilter filter = new IntentFilter();
        filter.addAction(Intent.ACTION_SCREEN_OFF);
        filter.addAction(Intent.ACTION_SCREEN_ON);
        filter.addAction(Intent.ACTION_USER_PRESENT);
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(screenReceiver, filter, Context.RECEIVER_NOT_EXPORTED);
        } else {
            registerReceiver(screenReceiver, filter);
        }
        receiverRegistered = true;
        getMagnificationController().addListener(magnificationListener, handler);
        resolveHome();
        invalidateScene(DiagnosticRepository.Scene.TRANSITION,
                "Служба подключена; ожидание стабильного домашнего экрана", SETTLE_MS);
    }

    @Override public void onAccessibilityEvent(AccessibilityEvent event) {
        if (event == null || !connected) {
            return;
        }
        // Only event type and package metadata are inspected. Never call event.getSource/getText.
        int type = event.getEventType();
        String eventPackage = emptyIfNull(event.getPackageName());
        if (type == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            if (getPackageName().equals(eventPackage)
                    && MainActivity.class.getName().contentEquals(emptyIfNull(event.getClassName()))) {
                calibrationUiExpected = true;
            } else if (!launcherPackage.equals(eventPackage) && !getPackageName().equals(eventPackage)) {
                if (!(calibrationUiExpected && inputMethodWindow(event.getWindowId()))) {
                    // Expire immediately: a short visit to another app may finish before probe().
                    calibrationUiExpected = false;
                    widgetBindings.invalidate();
                }
            }
        }
        if (launcherPackage.equals(eventPackage)) {
            if (type == AccessibilityEvent.TYPE_VIEW_SCROLLED) {
                widgetBindings.invalidate();
            } else if (type == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED
                    && DiagnosticRepository.latest().scene == DiagnosticRepository.Scene.HOME_CANDIDATE) {
                int changes = event.getContentChangeTypes();
                if (changes == AccessibilityEvent.CONTENT_CHANGE_TYPE_UNDEFINED
                        || (changes & AccessibilityEvent.CONTENT_CHANGE_TYPE_SUBTREE) != 0) {
                    widgetBindings.invalidate();
                }
            }
        }
        boolean global = type == AccessibilityEvent.TYPE_WINDOWS_CHANGED
                || type == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED;
        if (global || launcherPackage.contentEquals(emptyIfNull(event.getPackageName()))) {
            invalidateScene(DiagnosticRepository.Scene.TRANSITION,
                    "Изменилось окно или содержимое HOME; старые опоры скрыты", SETTLE_MS);
        }
    }

    @Override public void onInterrupt() {
        widgetBindings.invalidate();
        revision++;
        cancelPending();
        clearOverlay();
        publishState(DiagnosticRepository.Scene.UNKNOWN,
                "Система прервала службу; ожидается новое событие", false);
    }

    @Override public void onConfigurationChanged(Configuration configuration) {
        super.onConfigurationChanged(configuration);
        widgetBindings.invalidate();
        removeOverlay();
        invalidateScene(DiagnosticRepository.Scene.UNSUPPORTED_DISPLAY,
                "Изменились ориентация или масштаб; геометрия сброшена", SETTLE_MS);
    }

    @Override public void onDestroy() {
        cancelWidgetEditor();
        widgetBindings.invalidate();
        connected = false;
        revision++;
        cancelPending();
        removeOverlay();
        if (receiverRegistered) {
            unregisterReceiver(screenReceiver);
            receiverRegistered = false;
        }
        getMagnificationController().removeListener(magnificationListener);
        if (live.get() == this) {
            live.clear();
        }
        publishState(DiagnosticRepository.Scene.DISCONNECTED,
                "Служба отключена; диагностическое окно снято", false);
        super.onDestroy();
    }

    private static String emptyIfNull(CharSequence sequence) {
        return sequence == null ? "" : sequence.toString();
    }

    private void invalidateScene(DiagnosticRepository.Scene scene, String reason, long delay) {
        revision++;
        cancelPending();
        clearOverlay();
        publishState(scene, reason, false);
        final long expected = revision;
        pending = () -> probe(expected, null, 0);
        handler.postDelayed(pending, delay);
    }

    private void cancelPending() {
        if (pending != null) {
            handler.removeCallbacks(pending);
            pending = null;
        }
    }

    private void publishState(DiagnosticRepository.Scene scene, String reason, boolean visible) {
        DiagnosticRepository.publish(DiagnosticRepository.latest().withState(connected, visible,
                scene, reason, launcherPackage, launcherVersion, revision));
    }

    private void publishHomeState(DiagnosticRepository.Scene scene, String reason) {
        DiagnosticRepository.publish(DiagnosticRepository.latest().withState(connected, false,
                scene, reason, launcherPackage, launcherVersion, revision).withHomeResult(scene, reason));
    }

    private void probe(long expected, Long signature, int attempts) {
        pending = null;
        if (!connected || revision != expected) {
            return;
        }
        try {
            probeChecked(expected, signature, attempts);
        } catch (RuntimeException error) {
            // Deliberately do not log exception details: vendor errors may embed tree content.
            clearOverlay();
            widgetBindings.invalidate();
            publishState(DiagnosticRepository.Scene.UNKNOWN,
                    "Не удалось прочитать доступную структуру. Ожидается новое событие", false);
        }
    }

    @SuppressWarnings("deprecation")
    private void probeChecked(long expected, Long signature, int attempts) {
        P0Preferences.Settings settings = P0Preferences.read(this);
        if (!settings.consentAccepted || !settings.enabled) {
            widgetBindings.invalidate();
            removeOverlay();
            publishState(DiagnosticRepository.Scene.DISABLED,
                    "Диагностика выключена или объяснение доступа не принято", false);
            return;
        }
        PowerManager power = (PowerManager) getSystemService(POWER_SERVICE);
        if (power == null || !power.isInteractive()) {
            widgetBindings.invalidate();
            clearOverlay();
            publishState(DiagnosticRepository.Scene.SCREEN_OFF, "Экран выключен", false);
            return;
        }
        KeyguardManager keyguard = (KeyguardManager) getSystemService(KEYGUARD_SERVICE);
        if (keyguard == null || keyguard.isKeyguardLocked()) {
            widgetBindings.invalidate();
            clearOverlay();
            publishState(DiagnosticRepository.Scene.LOCKED, "Экран заблокирован", false);
            return;
        }
        DisplayMetrics display = new DisplayMetrics();
        windowManager.getDefaultDisplay().getRealMetrics(display);
        Geometry.Bounds screen = new Geometry.Bounds(0, 0, display.widthPixels, display.heightPixels);
        if (getResources().getConfiguration().orientation != Configuration.ORIENTATION_PORTRAIT
                || screen.width() >= screen.height() || magnified()) {
            widgetBindings.invalidate();
            clearOverlay();
            publishState(DiagnosticRepository.Scene.UNSUPPORTED_DISPLAY,
                    "P0 требует портретный основной экран без системного увеличения", false);
            return;
        }
        if (!resolveHome()) {
            widgetBindings.invalidate();
            clearOverlay();
            publishState(DiagnosticRepository.Scene.UNKNOWN,
                    "Не удалось определить выбранный домашний экран Android", false);
            return;
        }
        AccessibilityNodeInfo root = Build.VERSION.SDK_INT >= 33
                ? getRootInActiveWindow(0) : getRootInActiveWindow();
        if (root == null) {
            widgetBindings.invalidate();
            clearOverlay();
            publishState(DiagnosticRepository.Scene.UNKNOWN,
                    "Активное окно не предоставило доступный корневой узел", false);
            return;
        }
        try {
            // A foreign root is used only for its package metadata, never traversed.
            String rootPackage = emptyIfNull(root.getPackageName());
            if (!launcherPackage.equals(rootPackage)) {
                calibrationUiExpected = getPackageName().equals(rootPackage)
                        || (calibrationUiExpected && inputMethodWindow(root.getWindowId()));
                if (!calibrationUiExpected) widgetBindings.invalidate();
                clearOverlay();
                publishState(DiagnosticRepository.Scene.OTHER_WINDOW,
                        "Активно другое приложение; его дерево не анализируется", false);
                return;
            }
            // Attach only a blank, non-touchable canvas; this also provides real system insets
            // on older Android versions. Unknown scenes never receive drawable primitives.
            if (!ensureOverlay()) {
                widgetBindings.invalidate();
                publishHomeState(DiagnosticRepository.Scene.UNKNOWN,
                        "Система не разрешила диагностическое окно");
                return;
            }
            String windowBlock = checkWindows(root.getWindowId(), screen);
            if (windowBlock != null) {
                if (!calibrationUiExpected) widgetBindings.invalidate();
                clearOverlay();
                publishHomeState(DiagnosticRepository.Scene.OTHER_WINDOW, windowBlock);
                return;
            }
            calibrationUiExpected = false;
            Traversal traversal = new Traversal(display.density);
            traversal.visit(root, 0, false, false, false);
            LauncherHeuristics.Result result = LauncherHeuristics.analyze(traversal.nodes,
                    screen, display.density, traversal.limited);
            boolean candidateHome = result.scene == DiagnosticRepository.Scene.HOME_CANDIDATE;
            Long previousSignature = homeChanged ? null : signature;
            boolean stable = candidateHome && previousSignature != null
                    && previousSignature == result.signature;
            if (!candidateHome) widgetBindings.invalidate();
            String calibrationContext = launcherIdentity + "/" + screen.width() + "x" + screen.height()
                    + "/density=" + Float.floatToIntBits(display.density);
            List<WidgetCalibrationBindings.Target> widgetTargets = stable
                    ? widgetBindings.reconcile(calibrationContext, result.candidates, false)
                    : Collections.emptyList();
            List<Geometry.Support> supports = new ArrayList<>();
            int icons = 0;
            int widgets = 0;
            int objectIndex = 0;
            Calibration.Icon ordinary = new Calibration.Icon(settings.iconSizeDp,
                    settings.horizontalInsetDp, settings.verticalOffsetDp);
            for (LauncherHeuristics.Candidate candidate : result.candidates) {
                objectIndex++;
                if (candidate.widget) {
                    widgets++;
                } else {
                    icons++;
                }
                Geometry.Support support;
                if (candidate.widget) {
                    WidgetCalibrationBindings.Target target = null;
                    for (WidgetCalibrationBindings.Target item : widgetTargets) {
                        if (item.index == objectIndex) { target = item; break; }
                    }
                    Calibration.Widget values = target == null ? Calibration.defaultWidget()
                            : P0Preferences.readWidget(this, target);
                    support = Geometry.widgetSupport(candidate.bounds, screen, values,
                            display.density, objectIndex);
                } else {
                    Calibration.Icon values = candidate.dock ? settings.dock : ordinary;
                    support = Geometry.support(candidate.bounds, screen, false, candidate.dock,
                            values.sizeDp * display.density, values.insetDp * display.density,
                            values.offsetDp * display.density, objectIndex);
                }
                if (support == null) support = new Geometry.Support(candidate.bounds,
                        candidate.widget, candidate.dock, false, candidate.bounds.left,
                        candidate.bounds.right, candidate.bounds.top, objectIndex);
                supports.add(support);
            }
            if (revision != expected) {
                return;
            }
            boolean visible = stable && showOverlay(supports);
            DiagnosticRepository.Scene scene = candidateHome && !stable
                    ? DiagnosticRepository.Scene.TRANSITION : result.scene;
            String reason = result.reason;
            if (candidateHome && !stable) {
                reason = "Проверка стабильности геометрии двумя чтениями; слой скрыт";
            } else if (stable && !visible) {
                scene = DiagnosticRepository.Scene.UNKNOWN;
                reason = "Система не разрешила диагностическое окно";
            }
            DiagnosticRepository.publish(new DiagnosticRepository.Snapshot(connected, visible,
                    scene, reason, launcherPackage, launcherVersion, traversal.visited,
                    icons, widgets, traversal.limited, System.currentTimeMillis(),
                    System.currentTimeMillis(), revision, new ArrayList<>(traversal.ids), supports,
                    widgetTargets, display.density));
            if (candidateHome && !stable && attempts < 3) {
                int nextAttempt = homeChanged ? 1 : attempts + 1;
                pending = () -> probe(expected, result.signature, nextAttempt);
                handler.postDelayed(pending, CONFIRM_MS);
            }
        } finally {
            root.recycle();
        }
    }

    @SuppressWarnings("deprecation")
    private boolean magnified() {
        if (Build.VERSION.SDK_INT >= 33) {
            MagnificationConfig config = getMagnificationController().getMagnificationConfig();
            return config != null && config.getScale() > 1.001f;
        }
        return getMagnificationController().getScale() > 1.001f;
    }

    private boolean resolveHome() {
        Intent home = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME);
        ResolveInfo result = getPackageManager().resolveActivity(home, PackageManager.MATCH_DEFAULT_ONLY);
        if (result == null || result.activityInfo == null || result.activityInfo.packageName == null
                || result.activityInfo.packageName.equals("android")) {
            launcherPackage = "не определён";
            launcherVersion = "не определена";
            homeChanged = !launcherIdentity.isEmpty();
            launcherIdentity = "";
            return false;
        }
        String resolved = result.activityInfo.packageName;
        String version = "не определена";
        long updatedAt = 0;
        try {
            PackageInfo info = getPackageManager().getPackageInfo(resolved, 0);
            long code = Build.VERSION.SDK_INT >= 28 ? info.getLongVersionCode() : info.versionCode;
            version = String.valueOf(info.versionName) + " (" + code + ")";
            updatedAt = info.lastUpdateTime;
        } catch (PackageManager.NameNotFoundException ignored) {
            // Package visibility/updates may make version metadata unavailable.
        }
        String identity = resolved + "/" + version + "/" + updatedAt;
        homeChanged = !identity.equals(launcherIdentity);
        launcherPackage = resolved;
        launcherVersion = version;
        if (homeChanged) {
            widgetBindings.invalidate();
            launcherIdentity = identity;
            clearOverlay();
            DiagnosticRepository.publish(new DiagnosticRepository.Snapshot(connected, false,
                    DiagnosticRepository.Scene.TRANSITION, "HOME или его версия изменились; старое наблюдение сброшено",
                    launcherPackage, launcherVersion, 0, 0, 0, false, 0,
                    System.currentTimeMillis(), revision, Collections.emptyList(), Collections.emptyList()));
        }
        return true;
    }

    @SuppressWarnings("deprecation")
    private boolean inputMethodWindow(int windowId) {
        if (windowId < 0) return false;
        List<AccessibilityWindowInfo> windows = null;
        try {
            windows = getWindows();
            if (windows == null) return false;
            for (AccessibilityWindowInfo window : windows) {
                if (window.getId() == windowId) {
                    return window.getType() == AccessibilityWindowInfo.TYPE_INPUT_METHOD;
                }
            }
            return false;
        } catch (RuntimeException unavailable) {
            return false;
        } finally {
            if (windows != null) for (AccessibilityWindowInfo window : windows) window.recycle();
        }
    }

    @SuppressWarnings("deprecation")
    private String checkWindows(int homeId, Geometry.Bounds screen) {
        List<AccessibilityWindowInfo> windows = getWindows();
        if (windows == null || windows.isEmpty()) {
            return "Система не предоставила список окон; видимость HOME не подтверждена";
        }
        try {
            AccessibilityWindowInfo home = null;
            for (AccessibilityWindowInfo window : windows) {
                if (window.getId() == homeId) {
                    home = window;
                    break;
                }
            }
            if (home == null || home.getType() != AccessibilityWindowInfo.TYPE_APPLICATION
                    || !(home.isActive() || home.isFocused())) {
                return "HOME не является активным окном приложения";
            }
            if (Build.VERSION.SDK_INT >= 30 && home.getDisplayId() != Display.DEFAULT_DISPLAY) {
                return "Дополнительный дисплей не исследован в P0";
            }
            Rect homeBounds = new Rect();
            home.getBoundsInScreen(homeBounds);
            if (homeBounds.width() < screen.width() * 0.9f
                    || homeBounds.height() < screen.height() * 0.7f) {
                return "HOME не занимает основной экран; режим окна не исследован";
            }
            int ownWindow = ownOverlayWindowId();
            for (AccessibilityWindowInfo window : windows) {
                if (window.getId() == homeId || window.getId() == ownWindow
                        || window.getLayer() <= home.getLayer()) {
                    continue;
                }
                if (Build.VERSION.SDK_INT >= 30 && window.getDisplayId() != Display.DEFAULT_DISPLAY) {
                    continue;
                }
                int type = window.getType();
                if (type == AccessibilityWindowInfo.TYPE_SYSTEM) {
                    Rect rect = new Rect();
                    window.getBoundsInScreen(rect);
                    if (systemBarStrip(rect, screen)) {
                        continue;
                    }
                }
                return "HOME перекрыт другим окном; содержимое перекрытия не читается";
            }
            return null;
        } finally {
            for (AccessibilityWindowInfo window : windows) {
                window.recycle();
            }
        }
    }

    @SuppressWarnings("deprecation")
    private boolean systemBarStrip(Rect rect, Geometry.Bounds screen) {
        int left = 0, top = 0, right = 0, bottom = 0;
        if (Build.VERSION.SDK_INT >= 30) {
            android.graphics.Insets bars = windowManager.getMaximumWindowMetrics().getWindowInsets()
                    .getInsetsIgnoringVisibility(WindowInsets.Type.statusBars() | WindowInsets.Type.navigationBars());
            left = bars.left;
            top = bars.top;
            right = bars.right;
            bottom = bars.bottom;
        } else if (overlay != null && overlay.getRootWindowInsets() != null) {
            WindowInsets insets = overlay.getRootWindowInsets();
            left = insets.getStableInsetLeft();
            top = insets.getStableInsetTop();
            right = insets.getStableInsetRight();
            bottom = insets.getStableInsetBottom();
        }
        // A missing inset is not replaced with a guessed fraction of the display.
        return (top > 0 && rect.top <= screen.top && rect.bottom <= screen.top + top
                && rect.width() >= screen.width() * 0.95f)
                || (bottom > 0 && rect.bottom >= screen.bottom && rect.top >= screen.bottom - bottom
                && rect.width() >= screen.width() * 0.95f)
                || (left > 0 && rect.left <= screen.left && rect.right <= screen.left + left
                && rect.height() >= screen.height() * 0.95f)
                || (right > 0 && rect.right >= screen.right && rect.left >= screen.right - right
                && rect.height() >= screen.height() * 0.95f);
    }

    private int ownOverlayWindowId() {
        if (overlay == null || !overlay.isAttachedToWindow()) {
            return -1;
        }
        AccessibilityNodeInfo own = overlay.createAccessibilityNodeInfo();
        if (own == null) {
            return -1;
        }
        try {
            return own.getWindowId();
        } finally {
            own.recycle();
        }
    }

    private boolean showOverlay(List<Geometry.Support> supports) {
        if (!ensureOverlay()) {
            return false;
        }
        overlay.show(supports);
        return true;
    }

    private boolean ensureOverlay() {
        try {
            if (overlay == null) {
                DiagnosticOverlayView next = new DiagnosticOverlayView(this);
                WindowManager.LayoutParams params = new WindowManager.LayoutParams(
                        WindowManager.LayoutParams.MATCH_PARENT,
                        WindowManager.LayoutParams.MATCH_PARENT,
                        WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                        WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                                | WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                                | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                        PixelFormat.TRANSLUCENT);
                params.gravity = Gravity.TOP | Gravity.START;
                params.setTitle("Сугробы P0 — геометрия");
                if (Build.VERSION.SDK_INT >= 28) {
                    params.layoutInDisplayCutoutMode =
                            WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
                }
                windowManager.addView(next, params);
                overlay = next;
            }
            return true;
        } catch (RuntimeException error) {
            removeOverlay();
            return false;
        }
    }

    private void clearOverlay() {
        // Keep a passive transparent window to avoid a self-induced windows-changed loop.
        // It draws nothing and cannot receive input. Disable/destroy removes the window.
        if (overlay != null) {
            overlay.clear();
        }
    }

    private void removeOverlay() {
        if (overlay != null) {
            overlay.clear();
            try {
                windowManager.removeViewImmediate(overlay);
            } catch (RuntimeException ignored) {
                // Window may already have been removed by the system.
            }
            overlay = null;
        }
    }

    private final class Traversal {
        final List<LauncherHeuristics.Node> nodes = new ArrayList<>();
        final Set<String> ids = new LinkedHashSet<>();
        final long started = SystemClock.uptimeMillis();
        final float density;
        int visited;
        boolean limited;

        Traversal(float density) { this.density = density; }

        @SuppressWarnings("deprecation")
        void visit(AccessibilityNodeInfo node, int depth, boolean workspace,
                boolean dock, boolean candidateAncestor) {
            if (visited >= MAX_NODES || depth >= MAX_DEPTH
                    || SystemClock.uptimeMillis() - started > MAX_TRAVERSAL_MS) {
                limited = true;
                return;
            }
            // Embedded provider trees are not inspected, even though hosted by the launcher.
            String pkg = emptyIfNull(node.getPackageName());
            if ((!pkg.isEmpty() && !pkg.equals(launcherPackage)) || !node.isVisibleToUser()) {
                return;
            }
            visited++;
            String id = node.getViewIdResourceName();
            workspace |= LauncherHeuristics.isWorkspace(id);
            dock |= LauncherHeuristics.isDock(id);
            Rect bounds = new Rect();
            node.getBoundsInScreen(bounds);
            LauncherHeuristics.Node record = new LauncherHeuristics.Node(id,
                    emptyIfNull(node.getClassName()), new Geometry.Bounds(bounds.left, bounds.top,
                    bounds.right, bounds.bottom), node.isClickable(), node.isLongClickable(),
                    node.isEditable(), node.isFocused(), workspace, dock, candidateAncestor);
            boolean widget = LauncherHeuristics.isWidget(record);
            if (widget && pkg.equals(launcherPackage) && Build.VERSION.SDK_INT >= 33) {
                String uniqueId = node.getUniqueId();
                String identity = uniqueId != null && uniqueId.length() <= 256
                        ? WidgetCalibrationBindings.hashIdentity(uniqueId) : "";
                record = new LauncherHeuristics.Node(id, record.className, record.bounds,
                        record.clickable, record.longClickable, record.editable, record.focused,
                        workspace, dock, candidateAncestor, identity);
            }
            nodes.add(record);
            if (id != null && id.startsWith(launcherPackage + ":id/") && ids.size() < 48) {
                String safe = LauncherHeuristics.leafId(id);
                if (safe.length() <= 96 && safe.matches("[a-z0-9_]+")) {
                    ids.add(LauncherHeuristics.describeNode(record, density));
                }
            }
            if (widget) {
                return; // Container geometry suffices; never traverse widget provider content.
            }
            boolean descendantCandidate = candidateAncestor || LauncherHeuristics.isIcon(record, density);
            int count = node.getChildCount();
            if (count > MAX_CHILDREN) {
                limited = true;
                return;
            }
            for (int i = 0; i < count; i++) {
                if (limited) {
                    break;
                }
                AccessibilityNodeInfo child = node.getChild(i);
                if (child != null) {
                    try {
                        visit(child, depth + 1, workspace, dock, descendantCandidate);
                    } finally {
                        child.recycle();
                    }
                } else {
                    limited = true;
                }
            }
        }
    }
}
