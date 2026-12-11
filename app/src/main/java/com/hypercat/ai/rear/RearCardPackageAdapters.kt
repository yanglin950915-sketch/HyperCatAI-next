package com.hypercat.ai.rear

import java.io.File
import org.json.JSONObject

/**
 * Format detection is intentionally conservative.
 *
 * HyperCat interchange and legacy Xiaomi MAML are recognized because their local
 * package markers are implemented in this app. Xiaomi's newer AI-generated rear
 * application-card package contract is not publicly documented, so it is NOT
 * guessed or treated as either format.
 */
enum class RearCardPackageFormat {
    HYPERCAT_INTERCHANGE,
    XIAOMI_MAML_LEGACY,
    UNKNOWN
}

object RearCardPackageAdapters {
    fun detect(directory: File): RearCardPackageFormat {
        val manifest = File(directory, "card.json")
        if (manifest.isFile && manifest.length() <= 32_768) {
            val format = runCatching { JSONObject(manifest.readText()).optString("format") }
                .getOrDefault("")
            if (format == "hypercat-smart-partner") return RearCardPackageFormat.HYPERCAT_INTERCHANGE
            if (format == "xiaomi-maml") return RearCardPackageFormat.XIAOMI_MAML_LEGACY
        }
        if (File(directory, "manifest.xml").isFile &&
            File(directory, "var_config.xml").isFile) {
            return RearCardPackageFormat.XIAOMI_MAML_LEGACY
        }
        return RearCardPackageFormat.UNKNOWN
    }
}
