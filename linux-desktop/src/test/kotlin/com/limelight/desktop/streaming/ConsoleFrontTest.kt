// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.streaming

import com.limelight.console.ConsoleConnection
import java.lang.reflect.Proxy
import kotlin.test.Test
import kotlin.test.assertEquals

/** A console hears whether the stream is in front (its microphone is on only then), however early the focus went. */
class ConsoleFrontTest {
    private val told = ArrayList<Boolean>()
    private val console = Proxy.newProxyInstance(javaClass.classLoader, arrayOf(ConsoleConnection::class.java)) { _, method, arguments ->
        if (method.name == "setInFront") told += arguments[0] as Boolean
        null
    } as ConsoleConnection

    @Test fun aFocusLostBeforeTheConsoleWasThereIsNotForgotten() {
        val front = ConsoleFront()
        front.changed(false)
        front.take(console)
        assertEquals(listOf(false), told)
        front.changed(true)
        assertEquals(listOf(false, true), told)
    }

    @Test fun aStreamInFrontSaysSo() {
        val front = ConsoleFront()
        front.take(console)
        front.changed(false)
        assertEquals(listOf(true, false), told)
    }
}
