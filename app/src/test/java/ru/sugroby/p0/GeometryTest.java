package ru.sugroby.p0;

import static org.junit.Assert.*;

import org.junit.Test;

public class GeometryTest {
    private static final Geometry.Bounds SCREEN = new Geometry.Bounds(0, 0, 1080, 2400);

    @Test public void rejectsInvalidAndPartiallyOffscreenNodes() {
        assertNull(Geometry.support(new Geometry.Bounds(100, 100, 100, 200), SCREEN,
                false, 48, 4, 0, 1));
        assertNull(Geometry.support(new Geometry.Bounds(-1, 100, 100, 200), SCREEN,
                false, 48, 4, 0, 1));
        assertNull(Geometry.support(null, SCREEN, false, 48, 4, 0, 1));
    }

    @Test public void iconSupportUsesCalibratedImageWidthInsideLargerLabelBounds() {
        Geometry.Support support = Geometry.support(new Geometry.Bounds(100, 200, 300, 360),
                SCREEN, false, 96, 8, 12, 3);
        assertNotNull(support);
        assertEquals(160, support.left, .001);
        assertEquals(240, support.right, .001);
        assertEquals(212, support.y, .001);
        assertEquals(3, support.index);
        assertFalse(support.widget);
    }

    @Test public void widgetUsesWholeContainerWidthAndInsets() {
        Geometry.Support support = Geometry.support(new Geometry.Bounds(100, 200, 700, 500),
                SCREEN, true, 96, 8, 0, 1);
        assertNotNull(support);
        assertEquals(108, support.left, .001);
        assertEquals(692, support.right, .001);
        assertTrue(support.widget);
    }

    @Test public void supportCannotExtendBeyondNarrowNodeOrScreen() {
        Geometry.Support support = Geometry.support(new Geometry.Bounds(10, 5, 50, 80),
                SCREEN, false, 200, 4, -40, 1);
        assertNotNull(support);
        assertEquals(14, support.left, .001);
        assertEquals(46, support.right, .001);
        assertEquals(0, support.y, .001);
        support = Geometry.support(new Geometry.Bounds(10, 2300, 100, 2390),
                SCREEN, false, 48, 4, 1000, 1);
        assertNotNull(support);
        assertEquals(2399, support.y, .001);
    }

    @Test public void rejectsCollapsedOrNonfiniteCalibration() {
        Geometry.Bounds node = new Geometry.Bounds(100, 200, 180, 300);
        assertNull(Geometry.support(node, SCREEN, false, 48, 24, 0, 1));
        assertNull(Geometry.support(node, SCREEN, false, Float.NaN, 4, 0, 1));
        assertNull(Geometry.support(node, SCREEN, false, 48, Float.POSITIVE_INFINITY, 0, 1));
        assertNull(Geometry.support(node, SCREEN, false, 48, 4, Float.NaN, 1));
    }
}
