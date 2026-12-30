package com.remotelink

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RemoteTouchCommandValidatorTest {
    @Test
    fun acceptsValidDownMoveAndUpMessages() {
        for (action in listOf("down", "move", "up")) {
            val command = RemoteTouchCommandValidator.validate(
                action, 7, 1920, 1080, 960.0, 540.0
            )
            assertEquals(action, command?.action)
            assertEquals(7, command?.pointerId)
            assertEquals(960f, command?.imageX)
            assertEquals(540f, command?.imageY)
        }
    }

    @Test
    fun rejectsUnsupportedActions() {
        assertNull(RemoteTouchCommandValidator.validate(
            "cancelled", 1, 100, 100, 10.0, 10.0
        ))
    }

    @Test
    fun rejectsPointerIdsOutsideUnsignedRange() {
        assertNull(RemoteTouchCommandValidator.validate("down", -1, 100, 100, 1.0, 1.0))
        assertNull(RemoteTouchCommandValidator.validate("down", 65536, 100, 100, 1.0, 1.0))
    }

    @Test
    fun rejectsInvalidImageDimensions() {
        assertNull(RemoteTouchCommandValidator.validate("down", 1, 0, 100, 1.0, 1.0))
        assertNull(RemoteTouchCommandValidator.validate("down", 1, 100, 8193, 1.0, 1.0))
    }

    @Test
    fun rejectsNegativeAndOutOfRangeCoordinates() {
        assertNull(RemoteTouchCommandValidator.validate("down", 1, 100, 100, -0.01, 1.0))
        assertNull(RemoteTouchCommandValidator.validate("move", 1, 100, 100, 1.0, 100.0))
        assertNull(RemoteTouchCommandValidator.validate("up", 1, 100, 100, 100.0, 1.0))
    }

    @Test
    fun rejectsNonFiniteCoordinates() {
        assertNull(RemoteTouchCommandValidator.validate("down", 1, 100, 100, Double.NaN, 1.0))
        assertNull(RemoteTouchCommandValidator.validate("move", 1, 100, 100, 1.0, Double.POSITIVE_INFINITY))
    }

    @Test
    fun acceptsFirstAndLastValidImageCoordinates() {
        assertEquals(0f, RemoteTouchCommandValidator.validate(
            "down", 0, 100, 100, 0.0, 0.0
        )?.imageX)
        assertEquals(99f, RemoteTouchCommandValidator.validate(
            "up", 65535, 100, 100, 99.0, 99.0
        )?.imageY)
    }
}
