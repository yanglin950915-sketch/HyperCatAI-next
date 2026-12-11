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
    XIAOMI_AI_PARTNER,
    XIAOMI_AI_APPLICATION,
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
        // Xiaomi .mtz theme archives keep AI companion resources below
        // MIUI/.ai_companion/maml/<resource-id>/ rather than at the ZIP root.
        // Search only a bounded depth/count because the archive has already been
        // extracted under the importer's entry and expanded-size limits.
        val xiaomiResourceDir = directory.walkTopDown()
            .maxDepth(8)
            .filter { it.isDirectory }
            .take(512)
            .firstOrNull { candidate ->
                val description = File(candidate, "description.xml")
                description.isFile && description.length() in 1..256_000 &&
                    File(candidate, "rearscreen").exists()
            }
        if (xiaomiResourceDir != null) {
            val parsed = runCatching {
                XiaomiRearCardCatalog.parseDescriptionXml(File(xiaomiResourceDir, "description.xml").readText())
            }.getOrNull()
            when (parsed?.resourceType?.lowercase()) {
                "ai-mate" -> return RearCardPackageFormat.XIAOMI_AI_PARTNER
                "ai" -> return RearCardPackageFormat.XIAOMI_AI_APPLICATION
            }
        }
        return RearCardPackageFormat.UNKNOWN
    }
}
