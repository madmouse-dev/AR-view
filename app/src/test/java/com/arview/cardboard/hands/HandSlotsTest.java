package com.arview.cardboard.hands;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class HandSlotsTest {
    private final HandSlots slots = new HandSlots();
    private final boolean[] fresh = new boolean[2];

    private int[] two(float ax, float bx, long t) {
        return slots.assign(2, new float[]{ax, bx}, new float[]{100, 100},
                new float[]{80, 80}, new int[]{-1, -1}, new float[]{.9f, .8f}, t, fresh);
    }

    private int[] one(float x, long t) {
        return slots.assign(1, new float[]{x}, new float[]{100}, new float[]{80},
                new int[]{-1}, new float[]{.9f}, t, fresh);
    }

    @Test
    public void swappedOrderKeepsSlots() {
        assertArrayEquals(new int[]{0, 1}, two(100, 400, 0));
        assertArrayEquals(new int[]{1, 0}, two(402, 104, 33));
        assertFalse(fresh[0] || fresh[1]);
    }

    @Test
    public void remainingHandKeepsItsSlot() {
        two(100, 400, 0);
        assertEquals(1, one(405, 33)[0]);
        assertFalse(fresh[1]);
    }

    @Test
    public void duplicateIsDropped() {
        assertArrayEquals(new int[]{0, -1}, two(100, 110, 0));
    }

    @Test
    public void lostHandFreesSlot() {
        two(100, 400, 0);
        one(100, 150);
        one(100, 300);
        assertTrue(slots.isUsed(0));
        assertFalse(slots.isUsed(1));
        assertArrayEquals(new int[]{0, 1}, two(100, 300, 333));
        assertTrue(fresh[1]);
    }
}
