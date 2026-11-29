package com.routecopilot.map

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MapProjectionTest {
    @Test fun origin() {
        assertEquals(.5, MapProjection.x(0.0), .000001)
        assertEquals(.5, MapProjection.y(0.0), .000001)
    }
    @Test fun longitudeAndLatitudeDirection() {
        assertTrue(MapProjection.x(-48.0) > MapProjection.x(-49.0))
        assertTrue(MapProjection.y(-1.0) < MapProjection.y(-2.0))
    }
}
