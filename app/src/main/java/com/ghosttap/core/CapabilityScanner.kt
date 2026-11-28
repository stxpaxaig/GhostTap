package com.ghosttap.core

import java.lang.reflect.Modifier

/** What the scanner found in the real implementation. */
data class ScanReport(
    val registered: List<String>,
    val candidates: List<String>
)

/** Introspects public ViewModel methods and compares them with registered source mappings. */
object CapabilityScanner {
    private val skipNames = setOf(
        "toString", "hashCode", "equals", "getClass",
        "notify", "notifyAll", "wait", "clone", "finalize"
    )

    fun scan(viewModels: List<Any>, registry: CapabilityRegistry): ScanReport {
        // Keep ownership in the match and support multiple concrete sources.
        val knownSources = registry.all()
            .flatMap { capability ->
                capability.sourceMethod.split(';').mapNotNull { rawSource ->
                    val source = rawSource.substringBefore('(').trim()
                    if (source.isEmpty() || source.startsWith("Manual:") ||
                        source == "IntelViewModel (manual instruction)" || '.' !in source
                    ) {
                        null
                    } else {
                        val owner = source.substringBeforeLast('.').substringAfterLast('.')
                        val method = normalize(source.substringAfterLast('.')) ?: return@mapNotNull null
                        owner to method
                    }
                }
            }
            .groupBy({ it.first }, { it.second })
            .mapValues { (_, methods) -> methods.toSet() }

        data class ScannedMethod(
            val owner: String,
            val normalizedName: String,
            val display: String
        )
        val declaredMethods = mutableListOf<ScannedMethod>()

        for (vm in viewModels) {
            val cls = vm.javaClass
            val clsName = cls.simpleName.ifBlank { cls.name.substringAfterLast('.') }
            for (method in cls.declaredMethods) {
                try {
                    if (method.isSynthetic || method.isBridge) continue
                    if (!Modifier.isPublic(method.modifiers)) continue
                    val raw = method.name
                    if (raw in skipNames || '$' in raw) continue
                    if (raw.startsWith("component") || raw == "copy") continue
                    val normalized = normalize(raw) ?: continue
                    val signature = "$clsName.$raw(" +
                        method.parameterTypes.joinToString(", ") { it.simpleName } + ")"
                    declaredMethods.add(ScannedMethod(clsName, normalized, signature))
                } catch (_: Exception) {
                    // One inaccessible or malformed method must not abort the scan.
                }
            }
        }

        val registered = mutableListOf<String>()
        val candidates = mutableListOf<String>()
        for (method in declaredMethods.distinctBy { it.owner to it.display }) {
            if (method.normalizedName in knownSources[method.owner].orEmpty()) {
                registered.add(method.display)
            } else {
                candidates.add(method.display)
            }
        }
        return ScanReport(registered.sorted(), candidates.sorted())
    }

    /** Normalize Kotlin property accessors to their property name. */
    private fun normalize(raw: String): String? {
        if (raw.startsWith("get") && raw.length > 3 && raw[3].isUpperCase()) {
            return raw.substring(3).replaceFirstChar { it.lowercase() }
        }
        if (raw.startsWith("is") && raw.length > 2 && raw[2].isUpperCase()) {
            return raw.substring(2).replaceFirstChar { it.lowercase() }
        }
        if (raw.startsWith("set") && raw.length > 3 && raw[3].isUpperCase()) {
            return null
        }
        return raw
    }
}