package com.limelight.shell.settings

import android.annotation.SuppressLint
import android.util.AttributeSet
import android.util.Xml
import com.limelight.R
import com.limelight.shell.platform.ShellText
import org.xmlpull.v1.XmlPullParser

/*
 * The classic preferences XML (res/xml/preferences.xml) and resource names, read through Android's resources; DELOS for Linux has a
 * twin (shell-desktop/.../settings/PreferencesXml.kt).
 */

/** An element of the preferences XML: its tag [name] and its attributes, valid while [readPreferencesXml] visits it. */
internal class PreferenceElement(val name: String, private val attrs: AttributeSet) {
    /** The resource id attribute [attr] of [namespace] names (`@string/…`, `@array/…`), else 0. */
    fun resourceValue(namespace: String?, attr: String): Int = attrs.getAttributeResourceValue(namespace, attr, 0)

    /** The attribute's value as written, null when the element has none. */
    fun value(namespace: String?, attr: String): String? = attrs.getAttributeValue(namespace, attr)

    /** The attribute as a number, [default] when the element has none. */
    fun intValue(namespace: String?, attr: String, default: Int): Int = attrs.getAttributeIntValue(namespace, attr, default)
}

/** Calls [visit] with every element of the preferences XML, in document order. */
internal fun readPreferencesXml(resources: ShellText, visit: (PreferenceElement) -> Unit) {
    resources.getXml(R.xml.preferences).use { parser ->
        while (parser.next() != XmlPullParser.END_DOCUMENT) {
            if (parser.eventType != XmlPullParser.START_TAG) continue
            visit(PreferenceElement(parser.name, Xml.asAttributeSet(parser)))
        }
    }
}

/** The name of resource [id] (`category_audio_settings` for `R.string.category_audio_settings`). */
internal fun resourceEntryName(resources: ShellText, id: Int): String = resources.getResourceEntryName(id)

/** The id of the string resource [name], 0 when there is none. */
@SuppressLint("DiscouragedApi") // the help keys are built from setting keys; res/raw/keep.xml keeps the resources
internal fun stringId(res: ShellText, name: String): Int =
    res.getIdentifier(name, "string", res.getResourcePackageName(R.string.help_dynamic_fps))
