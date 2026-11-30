package org.carla.javacpp.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/**
 * Pure Java unit tests for the walker control command.
 */
class WalkerControlTest {

    private static final float SPEED = 1.5f;

    @Test
    void forwardWalksStraightAhead() {
        var control = WalkerControl.forward(SPEED);

        assertEquals(1.0, control.directionX());
        assertEquals(0.0, control.directionY());
        assertEquals(0.0, control.directionZ());
        assertEquals(SPEED, control.speed());
        assertFalse(control.jump());
    }

    @Test
    void forwardJumpingWalksStraightAheadAndJumps() {
        var control = WalkerControl.forwardJumping(SPEED);

        assertEquals(1.0, control.directionX());
        assertEquals(SPEED, control.speed());
        assertTrue(control.jump());
    }

    @Test
    void theSidewaysFactoriesUseTheFrameOfTheWalker() {
        var right = WalkerControl.right(SPEED);
        var left = WalkerControl.left(SPEED);
        var backward = WalkerControl.backward(SPEED);

        assertEquals(0.0, right.directionX());
        assertEquals(1.0, right.directionY());

        assertEquals(0.0, left.directionX());
        assertEquals(-1.0, left.directionY());

        assertEquals(-1.0, backward.directionX());
        assertEquals(0.0, backward.directionY());
    }

    @Test
    void anArbitraryDirectionIsCarriedAsAVector() {
        var control = WalkerControl.of(new Vector3D(0.6, 0.8, 0.0), SPEED);

        assertEquals(0.6, control.directionX());
        assertEquals(0.8, control.directionY());
        assertEquals(0.0, control.directionZ());
        assertEquals(SPEED, control.speed());
        assertFalse(control.jump());

        var direction = control.direction();
        assertEquals(0.6, direction.x());
        assertEquals(0.8, direction.y());
        assertEquals(0.0, direction.z());
    }

    @Test
    void anArbitraryDirectionCanJump() {
        assertTrue(WalkerControl.of(new Vector3D(1.0, 0.0, 0.0), SPEED, true).jump());
    }

    @Test
    void aNullDirectionIsRejected() {
        assertThrows(IllegalArgumentException.class, () -> WalkerControl.of(null, SPEED));
    }
}
