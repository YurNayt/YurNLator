package com.winlator.cmod.inputcontrols

import org.junit.Assert.*
import org.junit.Test

class LayoutSetTest {
    private val slots = (1..6).map { LayoutSlot(it, "Mode $it") }
    private fun group(size: Int) = LayoutSet(-2, "GTA 5", slots.take(size))

    @Test fun acceptsOnlyTwoToFiveMembers() {
        for (size in 0..6) assertEquals(size in 2..5, group(size).valid())
    }

    @Test fun titlesAndProfileIdsMustBeDistinct() {
        val set = group(2)
        assertFalse(set.copy(slots = slots.take(1) + LayoutSlot(1, "Flight")).valid())
        assertFalse(set.copy(slots = slots.take(1) + LayoutSlot(3, " mode 1 ")).valid())
        assertFalse(set.copy(id = 3).valid())
        assertFalse(set.copy(id = 0).valid())
        assertFalse(set.copy(name = "  ").valid())
    }

    @Test fun deletedMembersAreSkippedWithoutReordering() {
        val available = group(5).available(setOf(5, 2, 4))
        assertEquals(listOf(2, 4, 5), available.slots.map { it.id })
        assertEquals(-2, available.id)
        assertTrue(group(3).available(emptySet()).slots.isEmpty())
    }
}
