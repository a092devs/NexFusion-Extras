@file:JvmName("PluginBuilderKt")
@file:Suppress("UNUSED")

package app.valenced.plugins

import app.valenced.Logger
import app.valenced.xposed.api.HostScope
import kotlinx.coroutines.flow.MutableSharedFlow
import java.io.File

data class PluginManifest(
    val id: String,
    val name: String,
    val description: String,
    val author: String,
    val contributors: List<String> = emptyList(),
    val icon: String? = null,
    val dependencies: Map<String, Any?> = emptyMap(),
    val version: String = "1.0.0",
)

abstract class Plugin internal constructor(val manifest: PluginManifest) {
    open fun start(ctx: PluginScope) {}
    open fun stop(ctx: PluginScope) {}
}

class PluginBuilder {
    private var startBlock: PluginScope.() -> Unit = {}
    private var stopBlock: PluginScope.() -> Unit = {}

    fun start(block: PluginScope.() -> Unit) {
        startBlock = block
    }

    fun stop(block: PluginScope.() -> Unit) {
        stopBlock = block
    }

    fun build(manifest: PluginManifest): Plugin {
        return object : Plugin(manifest) {
            override fun start(ctx: PluginScope) = ctx.startBlock()
            override fun stop(ctx: PluginScope) = ctx.stopBlock()
        }
    }
}

fun plugin(block: PluginBuilder.() -> Unit): PluginBuilder {
    val builder = PluginBuilder()
    builder.block()
    return builder
}

interface PluginScope : HostScope {
    val log: Logger
    val manifest: PluginManifest
    val pluginDir: File
    val storageDir: File
    val enabled: Boolean
    val startedLate: Boolean
    val errors: MutableSharedFlow<Throwable>
    fun requireReload()
    fun stop()
    fun disable()
}
