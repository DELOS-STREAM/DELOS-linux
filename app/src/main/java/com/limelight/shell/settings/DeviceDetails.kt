package com.limelight.shell.settings

import java.util.Locale
import kotlin.math.roundToInt

/**
 * What DELOS found on this device (owner, 2026-12-14; prototype `build/bench-proto/f.html`, variant F2): the device benchmark's second
 * slide and Settings → About → Device details show it as a table. The platform's reader (`platformDeviceDetails`) fills it; a fact the
 * platform does not tell stays null and its row is left out ([rows]).
 */
data class DeviceDetails(
    /** The device's name as people know it: "AYN Odin 2 Portal Max", "Steam Deck OLED". */
    val device: String? = null,
    /** The system and its version: "Android 13". */
    val platform: String? = null,
    /** The chip's marketing name: "Snapdragon 8 Gen 2". */
    val processor: String? = null,
    val cores: Int? = null,
    /** The GPU as its driver names it, without trademark signs: "Adreno 740". */
    val graphicsChip: String? = null,
    /** The graphics API version and the driver's own version: "OpenGL ES 3.2 · Adreno driver 744.12". */
    val graphicsDriver: String? = null,
    /** The device's own display: its size, highest refresh rate and HDR. */
    val display: GpuDisplay? = null,
    /** The memory in the size the device is sold with: 12 for a 12 GB device that reports 11.2 GiB. */
    val memoryGb: Int? = null,
) {
    /** The table's rows, in its order. */
    enum class Row { DEVICE, PLATFORM, PROCESSOR, GRAPHICS_CHIP, GRAPHICS_DRIVER, DISPLAY, MEMORY }

    /** The words of the values in the player's language: "8 cores", "12 GB", "120 Hz" and the HDR tag. */
    class Units(val cores: (Int) -> String, val gigabytes: (Int) -> String, val hertz: (Int) -> String, val hdr: String)

    /** The rows that have a value, in the table's order, each with its value as shown. */
    fun rows(units: Units): List<Pair<Row, String>> {
        val processorLine = listOfNotNull(processor.shown(), cores?.takeIf { it > 0 }?.let(units.cores)).joinToString(SEPARATOR)
        val displayLine = display?.takeIf { it.width > 0 && it.height > 0 }?.let { d ->
            listOfNotNull("${d.width} × ${d.height}", d.refreshHz.roundToInt().takeIf { it > 0 }?.let(units.hertz), units.hdr.takeIf { d.hdr }) // l10n-ignore: a resolution's numbers
                .joinToString(SEPARATOR)
        }
        return listOf(
            Row.DEVICE to device.shown(),
            Row.PLATFORM to platform.shown(),
            Row.PROCESSOR to processorLine.ifEmpty { null },
            Row.GRAPHICS_CHIP to graphicsChip.shown(),
            Row.GRAPHICS_DRIVER to graphicsDriver.shown(),
            Row.DISPLAY to displayLine,
            Row.MEMORY to memoryGb?.takeIf { it > 0 }?.let(units.gigabytes),
        ).mapNotNull { (row, value) -> value?.let { row to it } }
    }

    companion object {
        const val SEPARATOR = " · " // l10n-ignore: a separator

        private fun String?.shown(): String? = this?.trim()?.takeIf { it.isNotEmpty() }

        /**
         * Devices whose model name (Build.MODEL, lower case) is not what people call them, with their maker. The AYN Odin 2 and Odin 2
         * Portal ([WITH_EDITIONS]) are sold as Base, Pro and Max with 8, 12 and 16 GB of memory and report the same model name for all
         * three.
         */
        private val KNOWN_DEVICES = mapOf(
            "odin2" to "AYN Odin 2", // l10n-ignore: a device's name
            "odin2 portal" to "AYN Odin 2 Portal", // l10n-ignore: a device's name
            "odin2 mini" to "AYN Odin 2 Mini", // l10n-ignore: a device's name
        )
        private val ODIN_EDITIONS = mapOf(8 to "Base", 12 to "Pro", 16 to "Max") // l10n-ignore: product names
        private val WITH_EDITIONS = setOf("odin2", "odin2 portal")

        /**
         * The device's name from its [manufacturer] and [model] (Android's Build values): a known device by its sold name (an Odin 2
         * with its edition by [memoryGb]), else the maker (capitalized) and the model, the maker once when the model starts with it.
         */
        fun deviceName(manufacturer: String?, model: String?, memoryGb: Int? = null): String? {
            val name = model.shown() ?: return manufacturer.shown()
            val key = name.lowercase(Locale.ROOT)
            KNOWN_DEVICES[key]?.let { known ->
                val edition = memoryGb?.takeIf { key in WITH_EDITIONS }?.let { ODIN_EDITIONS[it] }
                return if (edition != null) "$known $edition" else known
            }
            val maker = manufacturer.shown()?.let { m -> m.replaceFirstChar { it.titlecase(Locale.ROOT) } } ?: return name
            return if (name.lowercase(Locale.ROOT).startsWith(maker.lowercase(Locale.ROOT))) name else "$maker $name"
        }

        /** Chip ids (Android's Build.SOC_MODEL, upper case) and their marketing names. */
        private val KNOWN_CHIPS = mapOf(
            "SM8850" to "Snapdragon 8 Elite Gen 5", // l10n-ignore: chip names
            "SM8750" to "Snapdragon 8 Elite", // l10n-ignore: chip names
            "SM8735" to "Snapdragon 8s Gen 4", // l10n-ignore: chip names
            "SM8650" to "Snapdragon 8 Gen 3", // l10n-ignore: chip names
            "SM8635" to "Snapdragon 8s Gen 3", // l10n-ignore: chip names
            "SM8550" to "Snapdragon 8 Gen 2", // l10n-ignore: chip names
            // The same chip in its IoT edition, as AYN's Odin 2 family reports it
            "QCS8550" to "Snapdragon 8 Gen 2", // l10n-ignore: chip names
            "SM8475" to "Snapdragon 8+ Gen 1", // l10n-ignore: chip names
            "SM8450" to "Snapdragon 8 Gen 1", // l10n-ignore: chip names
            "SM8350" to "Snapdragon 888", // l10n-ignore: chip names
            "SM8250" to "Snapdragon 865", // l10n-ignore: chip names
            "SM8150" to "Snapdragon 855", // l10n-ignore: chip names
            "SM7675" to "Snapdragon 7+ Gen 3", // l10n-ignore: chip names
            "SM7550" to "Snapdragon 7 Gen 3", // l10n-ignore: chip names
            "SM7475" to "Snapdragon 7+ Gen 2", // l10n-ignore: chip names
            "SM7450" to "Snapdragon 7 Gen 1", // l10n-ignore: chip names
            "SM7325" to "Snapdragon 778G", // l10n-ignore: chip names
            "SM6375" to "Snapdragon 695", // l10n-ignore: chip names
            "SM6225" to "Snapdragon 680", // l10n-ignore: chip names
            "MT6991" to "Dimensity 9400", // l10n-ignore: chip names
            "MT6989" to "Dimensity 9300", // l10n-ignore: chip names
            "MT6985" to "Dimensity 9200", // l10n-ignore: chip names
            "MT6983" to "Dimensity 9000", // l10n-ignore: chip names
            "MT6897" to "Dimensity 8300", // l10n-ignore: chip names
            "MT6896" to "Dimensity 8200", // l10n-ignore: chip names
            "MT6895" to "Dimensity 8100", // l10n-ignore: chip names
            "S5E9945" to "Exynos 2400", // l10n-ignore: chip names
            "S5E9925" to "Exynos 2200", // l10n-ignore: chip names
        )

        /** Chip makers as Android names them (Build.SOC_MANUFACTURER) and as they call themselves. */
        private val CHIP_MAKERS = mapOf("qti" to "Qualcomm", "qualcomm" to "Qualcomm", "mediatek" to "MediaTek", "samsung" to "Samsung") // l10n-ignore: company names

        /**
         * The chip's marketing name from its [maker] and [model] (Build.SOC_MANUFACTURER and SOC_MODEL, "QTI" and "SM8550": "Snapdragon 8
         * Gen 2"); an unknown id as the maker and the id ("Qualcomm SM4450"); null without a model.
         */
        fun chipName(maker: String?, model: String?): String? {
            val id = model.shown() ?: return null
            val upper = id.uppercase(Locale.ROOT)
            KNOWN_CHIPS.entries.firstOrNull { upper.startsWith(it.key) }?.let { return it.value }
            val brand = maker.shown()?.let { CHIP_MAKERS[it.lowercase(Locale.ROOT)] ?: it } ?: return id
            return if (upper.startsWith(brand.uppercase(Locale.ROOT))) id else "$brand $id"
        }

        /** A known chip id alone (an older Android's Build.HARDWARE, "mt6983"), else null: such values are usually a code name. */
        fun knownChip(id: String?): String? {
            val upper = id.shown()?.uppercase(Locale.ROOT) ?: return null
            return KNOWN_CHIPS.entries.firstOrNull { upper.startsWith(it.key) }?.value
        }

        /** The number of CPUs in the kernel's list ("0-7", "0-3,4-7", "0"; /sys/devices/system/cpu/possible); null when unreadable. */
        fun coreCount(list: String?): Int? {
            val parts = list.shown()?.split(',') ?: return null
            var count = 0
            for (part in parts) {
                val bounds = part.trim().split('-').map { it.trim().toIntOrNull() ?: return null }
                count += when (bounds.size) {
                    1 -> 1
                    2 -> (bounds[1] - bounds[0] + 1).takeIf { it > 0 } ?: return null
                    else -> return null
                }
            }
            return count.takeIf { it > 0 }
        }

        /** The memory sizes devices are sold with, in GB. */
        private val MEMORY_SIZES = listOf(1, 2, 3, 4, 6, 8, 10, 12, 16, 18, 20, 24, 32, 48, 64, 96, 128)

        /**
         * The sold memory size for [totalBytes] the system reports: the system keeps part of the memory for itself, so the total is
         * always a little under the size sold; it is the smallest sold size (GiB, as memory is sold) at least as large. Beyond 128 GB in
         * steps of 64. Null for no memory.
         */
        fun memoryGb(totalBytes: Long): Int? {
            if (totalBytes <= 0) return null
            val gib = totalBytes / (1024.0 * 1024.0 * 1024.0)
            return MEMORY_SIZES.firstOrNull { it >= gib } ?: (kotlin.math.ceil(gib / 64.0).toInt() * 64)
        }

        /** The GPU's name from GL_RENDERER: trademark signs and the driver's parenthesised details gone ("Adreno (TM) 740": "Adreno 740"). */
        fun graphicsChip(renderer: String?): String? {
            val text = renderer.shown() ?: return null
            val clean = text.replace(Regex("""\((TM|R|tm|r)\)|™|®"""), "")
                .replace(Regex("""\s*\(.*\)\s*$"""), "")
                .replace(Regex("""\s+"""), " ").trim()
            return clean.ifEmpty { null }
        }

        /**
         * The graphics API and the driver's version from GL_VERSION: "OpenGL ES 3.2 V@0744.12 (GIT@…)" is "OpenGL ES 3.2 · Adreno driver
         * 744.12", "OpenGL ES 3.2 v1.r38p1-01eac0" is "OpenGL ES 3.2 · Mali driver r38p1", "4.6 (Core Profile) Mesa 24.1.2" is "OpenGL 4.6 ·
         * Mesa 24.1.2"; another driver's text follows the API up to its first parenthesis.
         */
        fun graphicsDriver(version: String?): String? {
            val text = version.shown() ?: return null
            val api = Regex("""^(OpenGL ES|OpenGL)?\s*(\d+\.\d+)""").find(text)
            val apiName = api?.let { (if (it.groupValues[1] == "OpenGL ES") "OpenGL ES " else "OpenGL ") + it.groupValues[2] } // l10n-ignore: API names
            val rest = (if (api != null) text.substring(api.range.last + 1) else text).trim()
            val driver = Regex("""V@0*(\d+(?:\.\d+)*)""").find(rest)?.let { "Adreno driver ${it.groupValues[1]}" } // l10n-ignore: a driver's name
                ?: Regex("""v\d+\.(r\d+p\d+)""").find(rest)?.let { "Mali driver ${it.groupValues[1]}" } // l10n-ignore: a driver's name
                ?: Regex("""Mesa\s+\S+""").find(rest)?.value
                ?: rest.replace(Regex("""\(.*?\)"""), " ").replace(Regex("""\s+"""), " ").trim().takeIf { it.isNotEmpty() && it.length <= 40 }
            return listOfNotNull(apiName, driver).joinToString(SEPARATOR).ifEmpty { null }
        }
    }
}
