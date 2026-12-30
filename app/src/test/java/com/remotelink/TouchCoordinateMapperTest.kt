package com.remotelink

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TouchCoordinateMapperTest {
    @Test
    fun mapsImageCoordinatesProportionallyToDisplayPixels() {
        assertEquals(
            ScreenPoint(500, 250),
            TouchCoordinateMapper.map(250f, 125f, 500, 250, 1000, 500)
        )
    }

    @Test
    fun mapsTheLastValidImagePixelInsideDisplayBounds() {
        assertEquals(
            ScreenPoint(999, 499),
            TouchCoordinateMapper.map(499f, 249f, 500, 250, 1000, 500)
        )
    }

    @Test
    fun rejectsCoordinatesOutsideTheImage() {
        assertNull(TouchCoordinateMapper.map(-0.1f, 1f, 500, 250, 1000, 500))
        assertNull(TouchCoordinateMapper.map(500f, 1f, 500, 250, 1000, 500))
        assertNull(TouchCoordinateMapper.map(1f, 250f, 500, 250, 1000, 500))
    }

    @Test
    fun rejectsNonFiniteCoordinates() {
        assertNull(TouchCoordinateMapper.map(Float.NaN, 1f, 500, 250, 1000, 500))
        assertNull(TouchCoordinateMapper.map(1f, Float.POSITIVE_INFINITY, 500, 250, 1000, 500))
    }

    @Test
    fun rejectsInvalidImageAndDisplayDimensions() {
        assertNull(TouchCoordinateMapper.map(1f, 1f, 0, 250, 1000, 500))
        assertNull(TouchCoordinateMapper.map(1f, 1f, 8193, 250, 1000, 500))
        assertNull(TouchCoordinateMapper.map(1f, 1f, 500, 250, 0, 500))
    }

    @Test
    fun handlesPortraitAndLandscapeDisplaysWithoutAxisSwapping() {
        assertEquals(
            ScreenPoint(300, 1200),
            TouchCoordinateMapper.map(100f, 400f, 400, 800, 1200, 2400)
        )
        assertEquals(
            ScreenPoint(800, 300),
            TouchCoordinateMapper.map(400f, 100f, 800, 400, 1600, 1200)
        )
    }
}
