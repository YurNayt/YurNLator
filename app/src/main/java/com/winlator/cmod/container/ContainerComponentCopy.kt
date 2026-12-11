package com.winlator.cmod.container

import android.content.Context
import com.winlator.cmod.components.ComponentCatalog
import com.winlator.cmod.components.Component
import com.winlator.cmod.components.ComponentInstallRecords
import com.winlator.cmod.components.ComponentInstaller
import com.winlator.cmod.components.PrefixInstalledDetector

/** Plans and reinstalls only catalog components that are known to be installed in the source. */
object ContainerComponentCopy {
    data class Plan(val sourceId: Int, val components: List<Component>, val unsupported: List<String>) {
        val names: List<String> get() = components.map { it.name }
        fun without(deselected: Set<String>) = copy(components = components.filterNot { it.name in deselected })
    }

    @JvmStatic fun preview(context: Context, source: Container): Plan {
        val loaded = ComponentCatalog.load().ifEmpty { ComponentCatalog.byName.values.toList() }
        require(loaded.isNotEmpty()) { "Windows component catalog is unavailable" }
        val catalog = loaded.associateBy { it.name }
        val installed = ComponentInstallRecords.recorded(context, source.id) + PrefixInstalledDetector.detect(source)
        val supported = installed.mapNotNull { name -> catalog[name]?.takeIf(ComponentInstaller::isInstallable) }
            .sortedBy { it.name }
        return Plan(source.id, supported, (installed - supported.map { it.name }.toSet()).sorted())
    }

    /** Called with an unpublished staging container. A failure aborts publication of the whole copy. */
    @JvmStatic fun install(context: Context, source: Container, staged: Container, plan: Plan) {
        require(source.id == plan.sourceId && source.id != staged.id) { "Component copy plan changed" }
        val installed = ComponentInstallRecords.recorded(context, source.id) + PrefixInstalledDetector.detect(source)
        require(plan.names.all { it in installed }) { "Source components changed during copy" }
        for (component in plan.components) {
            if (Thread.currentThread().isInterrupted) throw InterruptedException("Container copy cancelled")
            require(ComponentInstaller.isInstallable(component)) { "Component is no longer supported: ${component.name}" }
            val error = ComponentInstaller.install(context, staged, component) {}
            require(error == null) { "${component.name}: $error" }
            ComponentInstallRecords.add(context, staged.id, component.name)
        }
    }
}
