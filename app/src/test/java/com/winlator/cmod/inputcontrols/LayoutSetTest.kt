package com.winlator.cmod.inputcontrols

import org.junit.Assert.*
import org.junit.Test

class LayoutSetTest {
    @Test fun secondLayoutCanBeEditedBeforeTheFirstAndReopenedWithoutDuplicates() {
        val members = mutableListOf(LayoutSlot(0, "Walk"), LayoutSlot(0, "Drive"))
        val created = mutableListOf<String>()
        fun create(name: String): Int { created += name; return 100 + created.size }
        members[1] = members[1].withProfile("GTA 5", ::create)
        assertEquals(0, members[0].id)
        assertEquals(101, members[1].id)
        members[1] = members[1].withProfile("GTA 5", ::create)
        val saved = LayoutSet(-2, "GTA 5", members.map { it.withProfile("GTA 5", ::create) })
        assertTrue(saved.valid())
        assertEquals(listOf(102, 101), saved.slots.map { it.id })
        assertEquals(listOf("GTA 5 · Drive", "GTA 5 · Walk"), created)
    }

    @Test fun existingLayoutOpensWithoutAllocatingAProfile() {
        val slot = LayoutSlot(3, "Walk")
        assertSame(slot, slot.withProfile("") { error("must reuse the profile") })
    }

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
