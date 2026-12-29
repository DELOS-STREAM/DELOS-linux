package com.limelight.shell.xbox

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.limelight.xbox.CloudGame
import com.limelight.xbox.XboxAccountState
import com.limelight.xbox.XboxEntry
import com.limelight.xbox.XboxFailure
import com.limelight.xbox.XboxKept
import com.limelight.xbox.XboxOffering
import com.limelight.xbox.XboxStatus
import com.limelight.xbox.XboxTarget
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The ways to play a game: which are there, which can be pressed, where the focus begins, and how the rows stand. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class XboxCloudWaysTest {
    private val game = CloudGame("GAME1", XboxTarget(XboxOffering.CLOUD, "T"), "Game", true)
    private val account = XboxAccountState(signedIn = true)
    private fun console(id: String, status: XboxStatus = XboxStatus.ON) = XboxEntry(XboxKept(id, "Console $id", "XboxSeriesX"), status, emptySet())
    private fun ways(verdict: CloudStart, vararg consoles: XboxEntry, installed: Map<String, Set<String>> = emptyMap(), account: XboxAccountState = this.account) =
        CloudWay.of(game, verdict, consoles.toList(), account, installed)
    private fun first(ways: List<CloudWay>?, last: String? = null) = CloudWay.first(ways!!) { it.id == last }.id

    @Test fun withoutAConsoleThereIsNothingToChoose() {
        for (verdict in CloudStart.entries) assertNull(ways(verdict))
    }

    @Test fun theCloudComesFirstThenEachConsoleInItsOrder() {
        assertEquals(listOf(CloudWay.CLOUD, "b", "a"), ways(CloudStart.NOW, console("b"), console("a"))!!.map { it.id })
    }

    @Test fun onlyTheConsolesOwnAnswerSaysThatTheGameIsNotThere() {
        fun downloads(installed: Map<String, Set<String>>) = ways(CloudStart.NOW, console("a"), installed = installed)!![1].download
        assertFalse("no answer yet, or none to be had", downloads(emptyMap()))
        assertFalse(downloads(mapOf("another" to emptySet())))
        assertTrue(downloads(mapOf("a" to setOf("GAME2"))))
        assertFalse(downloads(mapOf("a" to setOf("GAME1"))))
    }

    @Test fun aWayKeepsItsIdWhateverTheAnswersAre() {
        val ids = CloudStart.entries.flatMap { verdict -> listOf(emptyMap(), mapOf("a" to emptySet<String>()), mapOf("a" to setOf("GAME1"))).map { ways(verdict, console("a"), installed = it)!!.map(CloudWay::id) } }
        assertEquals(1, ids.toSet().size)
    }

    @Test fun theCloudIsClosedOnlyWhereItCannotStartTheGame() {
        val closed = CloudStart.entries.filter { !ways(it, console("a"))!![0].open }
        assertEquals(listOf(CloudStart.OUTSIDE, CloudStart.NO_HOURS), closed)
    }

    @Test fun thereIsAlwaysAWayToPress() {
        for (verdict in CloudStart.entries) for (status in XboxStatus.entries) for (state in listOf(account, XboxAccountState(signedIn = false, failure = XboxFailure.SIGNED_OUT))) {
            val ways = ways(verdict, console("a", status), account = state)!!
            assertTrue("$verdict, $status", ways.first { it.id == first(ways) }.open)
        }
    }

    @Test fun theFocusBeginsOnWhatWasUsedLastElseOnTheCloudElseOnAConsoleThatGoes() {
        val two = arrayOf(console("off", XboxStatus.OFF), console("on"))
        assertEquals(CloudWay.CLOUD, first(ways(CloudStart.NOW, *two)))
        assertEquals("on", first(ways(CloudStart.NOW, *two), last = "on"))
        assertEquals(CloudWay.CLOUD, first(ways(CloudStart.NOW, *two), last = CloudWay.CLOUD))
        assertEquals("the hours are gone", "on", first(ways(CloudStart.NO_HOURS, *two), last = CloudWay.CLOUD))
        assertEquals("a console that is no longer there", CloudWay.CLOUD, first(ways(CloudStart.WAIT, *two), last = "sold"))
        assertEquals("nothing goes for sure: the page of what is wrong", "off", first(ways(CloudStart.OUTSIDE, two[0])))
    }

    @Test fun theWayUsedLastIsKeptPerGameWithoutTheConsolesId() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val memory = CloudWayMemory(context)
        val (cloud, a) = ways(CloudStart.NOW, console("SECRET-ID"))!!
        assertFalse(memory.last(game, cloud))
        memory.use(game, a)
        assertTrue(CloudWayMemory(context).last(game, a))
        assertFalse(memory.last(game, cloud))
        assertFalse(memory.last(game.copy(id = "GAME2"), a))
        assertFalse(context.getSharedPreferences("xbox_cloud", 0).all.values.any { "SECRET" in it.toString() })
        memory.use(game, cloud)
        assertTrue(memory.last(game, cloud))
    }

    @Test fun theRowsTakeTheFirstFormThatFits() {
        fun fit(side: Boolean, line: Boolean, tall: Float, room: Float) = CloudWaysFit.of({ low -> if (low) line else side }, { if (it.low) tall / 2 else tall }, room)
        assertEquals(CloudWaysFit(stack = false, low = false), fit(side = true, line = true, tall = 500f, room = 800f))
        assertEquals(CloudWaysFit(stack = true, low = false), fit(side = false, line = true, tall = 500f, room = 800f))
        assertEquals("too high: one line for a fact", CloudWaysFit(stack = false, low = true), fit(side = true, line = true, tall = 900f, room = 800f))
        assertEquals(CloudWaysFit(stack = true, low = true), fit(side = true, line = false, tall = 900f, room = 800f))
    }

    @Test fun aRowHoldsItsTextsAndNeverGetsLowerThanThePrototypes() {
        for (low in listOf(false, true)) for (stack in listOf(false, true)) for (size in listOf(1f, 1.3f, 1.8f)) {
            val (label, first, second) = listOf(35f * size, 31f * size, 30f * size)
            val row = CloudWaysFit(stack, low).row(label, first, second)
            val facts = if (low) first else first + 4f + second
            assertTrue(row >= (if (low) 76f else 108f))
            assertTrue("$stack $low $size", row >= (if (low) 16f else 28f) + if (stack) label + 4f + facts else maxOf(label, facts))
        }
    }

    @Test fun theButtonsOfGameInfoStandBesideEachOtherWhileTheyFit() {
        assertEquals(WaysForm.ROW, WaysForm.of(listOf(400f, 400f), listOf(300f, 200f), 860f))
        assertEquals(WaysForm.BESIDE, WaysForm.of(listOf(400f, 400f), listOf(300f, 200f), 800f))
        assertEquals(WaysForm.UNDER, WaysForm.of(listOf(400f, 400f), listOf(300f, 200f), 700f))
        assertEquals("a fact wider than its button counts", WaysForm.BESIDE, WaysForm.of(listOf(300f, 300f), listOf(420f, 300f), 780f))
    }
}
