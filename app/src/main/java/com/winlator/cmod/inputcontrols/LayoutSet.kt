package com.winlator.cmod.inputcontrols

/** Sets reference normal ICP profiles. Negative IDs keep them distinct from profiles and Off (0). */
data class LayoutSlot(val id: Int, val label: String)
data class LayoutSet(val id: Int, val name: String, val slots: List<LayoutSlot>) {
    fun available(ids: Set<Int>) = copy(slots = slots.filter { it.id in ids })

    fun valid() = id < -1 && name.isNotBlank() && slots.size in 2..LIMIT &&
        slots.all { it.id > 0 && it.label.isNotBlank() } &&
        slots.distinctBy { it.id }.size == slots.size &&
        slots.distinctBy { it.label.trim().lowercase() }.size == slots.size

    companion object { const val LIMIT = 5 }
}
