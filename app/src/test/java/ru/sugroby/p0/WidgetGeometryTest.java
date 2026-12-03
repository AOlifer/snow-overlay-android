package ru.sugroby.p0;

import static org.junit.Assert.*;
import org.junit.Test;

public class WidgetGeometryTest {
    private static final Geometry.Bounds SCREEN = new Geometry.Bounds(0, 0, 1080, 2400);
    private static final Geometry.Bounds WIDGET = new Geometry.Bounds(100, 200, 600, 500);

    @Test public void asymmetricWidgetInsetsScaleWithDensity() {
        Geometry.Support support = Geometry.widgetSupport(WIDGET, SCREEN,
                new Calibration.Widget(true, 10, 30, 40), 2f, 17);
        assertNotNull(support);
        assertEquals(120f, support.left, 0.001f);
        assertEquals(540f, support.right, 0.001f);
        assertEquals(280f, support.y, 0.001f);
        assertEquals(17, support.index);
        assertTrue(support.widget);
        assertFalse(support.dock);
    }

    @Test public void widgetTopCannotLeaveItsOwnContainer() {
        Geometry.Support support = Geometry.widgetSupport(WIDGET, SCREEN,
                new Calibration.Widget(true, 0, 0, 2048), 3f, 1);
        assertNotNull(support);
        assertEquals(499f, support.y, 0.001f);
    }

    @Test public void disabledOrCollapsedWidgetHasNoSupportLine() {
        assertNull(Geometry.widgetSupport(WIDGET, SCREEN, new Calibration.Widget(false, 0, 0, 0), 1f, 1));
        assertNull(Geometry.widgetSupport(WIDGET, SCREEN, new Calibration.Widget(true, 300, 300, 0), 1f, 1));
        assertNull(Geometry.widgetSupport(WIDGET, SCREEN, Calibration.defaultWidget(), Float.NaN, 1));
        assertNull(Geometry.widgetSupport(WIDGET, SCREEN, Calibration.defaultWidget(), 0, 1));
    }

    @Test public void widgetCalibrationDoesNotMoveOrdinaryOrDockSupports() {
        Geometry.Bounds icon = new Geometry.Bounds(100, 100, 300, 350);
        Geometry.Support ordinary = Geometry.support(icon, SCREEN, false, false, 96, 8, 22, 1);
        Geometry.Support dock = Geometry.support(icon, SCREEN, false, true, 96, 8, 36, 2);
        Geometry.Support widget = Geometry.widgetSupport(icon, SCREEN, Calibration.defaultWidget(), 2f, 3);
        assertEquals(122f, ordinary.y, 0.001f);
        assertEquals(136f, dock.y, 0.001f);
        assertEquals(108f, widget.y, 0.001f);
        assertTrue(dock.dock);
        assertFalse(ordinary.dock);
    }

    @Test public void passiveRectangleCanRemainWhenItsLineIsDisabled() {
        Geometry.Support rectangle = new Geometry.Support(WIDGET, true, false, false, 0, 0, 0, 8);
        assertEquals(WIDGET, rectangle.bounds);
        assertFalse(rectangle.lineVisible);
        assertEquals(8, rectangle.index);
    }
}
