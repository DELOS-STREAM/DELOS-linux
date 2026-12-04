// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.nativeapi

import org.jetbrains.skia.DirectContext
import org.jetbrains.skiko.SkiaLayer
import java.awt.Component
import java.awt.Container
import java.awt.Window
import java.lang.reflect.Field
import java.lang.reflect.Modifier
import java.util.IdentityHashMap

/**
 * The Skia GPU context of the DELOS window being drawn, for the video's GPU frames ([FfmpegVideoRenderer]). Skiko keeps it inside
 * its OpenGL renderer and has no API for it, so it is found by reflection from the window's [SkiaLayer] (renderer, then its Skia
 * context), and matched to the GL context current on the drawing thread. Null when the window does not draw with GL.
 */
internal object SkikoGlContext {
    private var cachedHandle = 0L
    private var cached: DirectContext? = null

    /** On the drawing thread, inside the window's draw. */
    fun current(): DirectContext? {
        val handle = NativeVideoFrames.currentGlContext()
        if (handle == 0L) return null
        cached?.let { if (handle == cachedHandle && !it.isClosed) return it }
        val renderers = Window.getWindows().asSequence().flatMap { layers(it) }.flatMap { openGlRenderers(it) }.toList()
        // Skiko's Linux renderer holds its GLX context's handle; with one GL window, that window is the one drawing
        val renderer = renderers.firstOrNull { renderer -> longFields(renderer).any { it == handle } } ?: renderers.singleOrNull()
        cached = renderer?.let { fieldsOf(it).firstNotNullOfOrNull { field -> field.get(it) as? DirectContext } }
        cachedHandle = handle
        return cached
    }

    /** The graphics API (Skiko's name) the DELOS window draws with, null without a window. */
    fun windowRenderApi(): String? =
        Window.getWindows().asSequence().filter { it.isShowing }.flatMap { layers(it) }.firstOrNull()?.renderApi?.name

    private fun layers(component: Component): Sequence<SkiaLayer> = sequence {
        if (component is SkiaLayer) yield(component)
        if (component is Container) for (child in component.components) yieldAll(layers(child))
    }

    /** The OpenGL renderers reachable from [layer] through Skiko's own objects. */
    private fun openGlRenderers(layer: SkiaLayer): Sequence<Any> {
        val found = mutableListOf<Any>()
        val seen = IdentityHashMap<Any, Unit>()
        var level = listOf<Any>(layer)
        repeat(6) {
            val next = mutableListOf<Any>()
            for (holder in level) {
                if (seen.put(holder, Unit) != null) continue
                if (isOpenGlRenderer(holder.javaClass)) {
                    found += holder
                    continue
                }
                for (field in fieldsOf(holder)) {
                    val value = runCatching { field.get(holder) }.getOrNull() ?: continue
                    if (value.javaClass.name.startsWith(SKIKO)) next += value
                }
            }
            level = next
        }
        return found.asSequence()
    }

    private fun isOpenGlRenderer(type: Class<*>): Boolean =
        generateSequence(type) { it.superclass }.any { it.name == "$SKIKO.renderer.AbstractOpenGLRenderer" }

    /** [holder]'s instance fields that hold objects or longs, made readable. */
    private fun fieldsOf(holder: Any): Sequence<Field> = generateSequence(holder.javaClass) { it.superclass }
        .flatMap { it.declaredFields.asSequence() }
        .filter { !Modifier.isStatic(it.modifiers) && (!it.type.isPrimitive || it.type == java.lang.Long.TYPE) }
        .filter { runCatching { it.isAccessible = true }.isSuccess }

    private fun longFields(holder: Any): Sequence<Long> =
        fieldsOf(holder).filter { it.type == java.lang.Long.TYPE }.mapNotNull { runCatching { it.getLong(holder) }.getOrNull() }

    private const val SKIKO = "org.jetbrains.skiko"
}
