package com.limelight.shell.data

import java.awt.ComponentOrientation
import java.util.Locale

/** Whether [locale] is written right to left (Java's orientation of the locale's language: Arabic, Hebrew, Persian, Urdu, Yiddish). */
internal fun isRightToLeft(locale: Locale): Boolean = !ComponentOrientation.getOrientation(locale).isLeftToRight

/** [text] with the characters HTML gives a meaning (`<`, `>`, `&`, `'`, `"`) escaped, as Android's TextUtils.htmlEncode does. */
internal fun htmlEncode(text: String): String = buildString(text.length) {
    for (c in text) when (c) {
        '<' -> append("&lt;")
        '>' -> append("&gt;")
        '&' -> append("&amp;")
        '\'' -> append("&#39;")
        '"' -> append("&quot;")
        else -> append(c)
    }
}
