package com.limelight.shell.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A narrow settings list stacks as a whole (lead's decision 2026-12-19): one value row that has to stack makes every value row stack, a
 * list where all of them fit stays on one line, and a row that leaves (another tab, a row hidden by a setting) takes its need with it.
 */
class RowStackTest {
    private val aspect = Any()
    private val frameRate = Any()

    @Test
    fun aListWhereEveryRowFitsStaysOnOneLine() {
        val stack = RowStack()
        stack.report(aspect, false)
        stack.report(frameRate, false)
        assertFalse(stack.stacked)
    }

    @Test
    fun oneRowThatHasToStackStacksTheList() {
        val stack = RowStack()
        stack.report(aspect, true)
        stack.report(frameRate, false)
        assertTrue(stack.stacked)
    }

    @Test
    fun theListReturnsToOneLineWhenTheRowFitsAgainOrLeaves() {
        val stack = RowStack()
        stack.report(aspect, true)
        stack.report(frameRate, false)
        stack.report(aspect, false)
        assertFalse(stack.stacked)
        stack.report(aspect, true)
        stack.leave(aspect)
        assertFalse(stack.stacked)
    }
}
