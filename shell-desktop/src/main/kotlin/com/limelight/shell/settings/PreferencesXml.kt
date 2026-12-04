package com.limelight.shell.settings

import com.limelight.R
import com.limelight.shell.platform.ShellText
import javax.xml.stream.XMLInputFactory
import javax.xml.stream.XMLStreamConstants
import javax.xml.stream.XMLStreamReader

/*
 * DELOS for Linux reads the same classic preferences XML (app/src/main/res/xml/preferences.xml, packaged as
 * /delos/xml/preferences.xml on the class path) with Java's StAX parser; resource names resolve through the generated R
 * (Android: settings/PreferencesXml.android.kt).
 */

/** An element of the preferences XML: its tag [name] and its attributes, valid while [readPreferencesXml] visits it. */
internal class PreferenceElement internal constructor(val name: String, private val reader: XMLStreamReader) {
    /** The resource id attribute [attr] of [namespace] names (`@string/…`, `@array/…`), else 0. */
    fun resourceValue(namespace: String?, attr: String): Int {
        val value = value(namespace, attr) ?: return 0
        if (!value.startsWith("@")) return 0
        val type = value.substring(1).substringBefore('/')
        val entry = value.substringAfter('/')
        return resourceId(type, entry)
    }

    /** The attribute's value as written, null when the element has none. */
    fun value(namespace: String?, attr: String): String? {
        for (i in 0 until reader.attributeCount) {
            val ns = reader.getAttributeNamespace(i)?.takeIf { it.isNotEmpty() }
            if (ns == namespace && reader.getAttributeLocalName(i) == attr) return reader.getAttributeValue(i)
        }
        return null
    }

    /** The attribute as a number, [default] when the element has none (or it is not a number). */
    fun intValue(namespace: String?, attr: String, default: Int): Int = value(namespace, attr)?.toIntOrNull() ?: default
}

/** Calls [visit] with every element of the preferences XML, in document order. */
internal fun readPreferencesXml(@Suppress("UNUSED_PARAMETER") resources: ShellText, visit: (PreferenceElement) -> Unit) {
    val input = PreferenceElement::class.java.getResourceAsStream("/delos/xml/preferences.xml")
        ?: error("Missing /delos/xml/preferences.xml (app/src/main/res/xml/preferences.xml)")
    input.use {
        val factory = XMLInputFactory.newInstance().apply { setProperty(XMLInputFactory.IS_NAMESPACE_AWARE, true) }
        val reader = factory.createXMLStreamReader(it, "UTF-8")
        try {
            while (reader.hasNext()) {
                if (reader.next() == XMLStreamConstants.START_ELEMENT) visit(PreferenceElement(reader.localName, reader))
            }
        } finally {
            reader.close()
        }
    }
}

/** The name of resource [id] (`category_audio_settings` for `R.string.category_audio_settings`). */
internal fun resourceEntryName(@Suppress("UNUSED_PARAMETER") resources: ShellText, id: Int): String =
    names[id] ?: throw IllegalArgumentException("No resource 0x${id.toString(16)}")

/** The id of the string resource [name], 0 when there is none. */
internal fun stringId(@Suppress("UNUSED_PARAMETER") res: ShellText, name: String): Int = resourceId("string", name)

private val tables: Map<String, Class<*>> = mapOf("string" to R.string::class.java, "plurals" to R.plurals::class.java, "array" to R.array::class.java)

private fun resourceId(type: String, name: String): Int =
    runCatching { tables[type]?.getField(name)?.takeIf { it.type == Int::class.javaPrimitiveType }?.getInt(null) }.getOrNull() ?: 0

/** Every generated id by its value, for [resourceEntryName]. */
private val names: Map<Int, String> by lazy {
    tables.values.flatMap { table -> table.fields.filter { it.type == Int::class.javaPrimitiveType }.map { it.getInt(null) to it.name } }.toMap()
}
