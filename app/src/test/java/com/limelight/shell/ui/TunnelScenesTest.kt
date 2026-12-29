package com.limelight.shell.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** What a GL compiler refuses on the device only: the version line anywhere but first, a scene without an entry, or two of them. */
class TunnelScenesTest {
    @Test fun everySceneIsAWholeProgram() {
        val sources = LaunchTunnel.entries.map(TunnelScenes::fragment)
        assertEquals("each tunnel has a scene of its own", sources.size, sources.toSet().size)
        for (source in sources + TunnelScenes.DUST_VERTEX + TunnelScenes.DUST_FRAGMENT) {
            assertTrue(source.startsWith("#version 300 es\n"))
            assertEquals(1, Regex("""#version""").findAll(source).count())
            assertEquals(1, Regex("""void main\(\)""").findAll(source).count())
            assertEquals(source.count { it == '{' }, source.count { it == '}' })
        }
        for (source in sources) assertTrue("the dust needs the depth", "outDepth" in source)
    }

    /** What the window's own shader language does not know. */
    @Test fun theClassicOneIsAlsoOneShaderWithoutOpenGl() {
        val single = TunnelScenes.single()
        for (word in listOf("#", "layout", "outColor", "gl_", "BASE", "sampler")) assertTrue(word, word !in single)
        assertEquals(1, Regex("""vec4 main\(vec2""").findAll(single).count())
        assertEquals(single.count { it == '{' }, single.count { it == '}' })
    }
}
