package com.winlator.cmod.container

import com.winlator.cmod.components.Component
import org.junit.Assert.assertEquals
import org.junit.Test

class ContainerComponentCopyTest {
    @Test fun deselectionOnlyRemovesTheChosenComponentFromTheCopyPlan() {
        val vc = component("vcredist2022")
        val physx = component("physx")
        val original = ContainerComponentCopy.Plan(7, listOf(vc, physx), listOf("unsupported"))

        val selected = original.without(setOf("physx"))

        assertEquals(7, selected.sourceId)
        assertEquals(listOf("vcredist2022"), selected.names)
        assertEquals(listOf("unsupported"), selected.unsupported)
        assertEquals(listOf("vcredist2022", "physx"), original.names)
    }

    private fun component(name: String) = Component(name, name, "", "ready", emptyList(), emptyList())
}
