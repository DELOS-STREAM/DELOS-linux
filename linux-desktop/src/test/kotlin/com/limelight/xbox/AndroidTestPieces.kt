// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.xbox

import com.limelight.shell.platform.Context
import com.limelight.shell.platform.ShellText
import java.lang.reflect.Proxy
import java.nio.file.Files

// What Android's tests take from Robolectric and Mockito (build.gradle.kts, syncAndroidXboxTests)

/** A new app's context with empty folders of its own. */
internal fun newTestContext(): Context {
    // MoonBridge's class is lost for every later test when it is used before its library is there
    com.limelight.desktop.nativeapi.NativeMoonlightCore.load()
    val home = Files.createTempDirectory("delos-xbox-test").toFile().apply { deleteOnExit() }
    return Context(home.resolve("data").apply { mkdirs() }, home.resolve("cache").apply { mkdirs() }, ShellText("en"))
}

/** An interface that does nothing. */
internal fun <T> mock(type: Class<T>): T = type.cast(Proxy.newProxyInstance(type.classLoader, arrayOf(type)) { _, method, _ ->
    when (method.returnType) { Boolean::class.javaPrimitiveType -> false; Int::class.javaPrimitiveType -> 0; else -> null }
})
