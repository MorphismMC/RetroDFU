package net.morphismmc.retrodfu

import java.io.File
import net.morphismmc.retrodfu.PatchMappings.Call

internal class PatchReport(private val mappings: PatchMappings) {
    private val adapterHits = mutableMapOf<String, Int>()
    private val stubHits = mutableMapOf<Call, Int>()

    fun record(type: String) {
        adapterHits.merge(type, 1, Int::plus)
    }

    fun record(call: Call) {
        stubHits.merge(call, 1, Int::plus)
    }

    fun writeTo(file: File) {
        file.bufferedWriter().use { out ->
            out.appendLine("Adapters")
            for ((source, target) in mappings.adapters.toSortedMap()) {
                out.appendLine("${adapterHits[source] ?: 0}  $source -> $target")
            }
            out.appendLine()
            out.appendLine("Stubs")
            val calls =
                mappings.stubs.keys.sortedWith(
                    compareBy(Call::owner, Call::name, Call::descriptor, Call::isStatic)
                )
            for (call in calls) {
                val target = mappings.stubs.getValue(call)
                val kind = if (call.isStatic) "static" else "instance"
                val within = if (target.caller.isEmpty()) "" else " within ${target.caller}"
                out.append(
                    "${stubHits[call] ?: 0}  $kind ${call.owner}.${call.name}${call.descriptor}"
                )
                out.appendLine(" -> ${target.owner}.${target.name}${target.descriptor}$within")
            }
        }
    }
}
