package com.limelight.shell.data

import android.text.TextUtils
import java.util.Locale

/** Whether [locale] is written right to left (Android's layout direction of the locale). */
internal fun isRightToLeft(locale: Locale): Boolean = TextUtils.getLayoutDirectionFromLocale(locale) == 1

/** [text] with the characters HTML gives a meaning (`<`, `>`, `&`, `'`, `"`) escaped. */
internal fun htmlEncode(text: String): String = TextUtils.htmlEncode(text)
