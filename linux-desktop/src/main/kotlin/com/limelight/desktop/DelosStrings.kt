// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop

import javax.xml.parsers.DocumentBuilderFactory

/** Read the actual bundled DELOS strings; no copied translations or Android resources runtime. */
object DelosStrings {
    private val strings: Map<String, String> by lazy {
        val factory = DocumentBuilderFactory.newInstance().apply {
            setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
            setFeature("http://xml.org/sax/features/external-general-entities", false)
            setFeature("http://xml.org/sax/features/external-parameter-entities", false)
            isXIncludeAware = false
            isExpandEntityReferences = false
        }
        listOf("strings.xml", "strings_firstrun.xml", "strings_devices.xml", "strings_settings_help.xml").flatMap { file ->
            checkNotNull(javaClass.getResourceAsStream("/delos/$file")).use { input ->
                val nodes = factory.newDocumentBuilder().parse(input).getElementsByTagName("string")
                (0 until nodes.length).map { index ->
                    val node = nodes.item(index)
                    node.attributes.getNamedItem("name").nodeValue to node.textContent
                        .replace("\\'", "'").replace("\\\"", "\"").replace("\\n", "\n")
                }
            }
        }.toMap()
    }

    operator fun get(key: String): String = strings.getValue(key)
}
