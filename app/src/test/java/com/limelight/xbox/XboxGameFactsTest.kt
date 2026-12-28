package com.limelight.xbox

import com.limelight.shell.data.GameDetailsParser
import com.limelight.shell.data.MetadataCandidate
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate

/** Which entry of the PC side's sources is a game of the cloud: the same one or none. */
class XboxGameFactsTest {
    private val record = CloudDetails("GAME1", publisher = "Xbox Game Studios", developer = "Playground Games", released = LocalDate.of(2021, 11, 9))

    @Test fun whatTheStoreAddsToANameIsNoPartOfIt() {
        for ((name, title) in listOf("Some Game (Xbox Series X|S)" to "Some Game (Xbox Series X|S)", "Some Game for Xbox One" to "Some Game", "Some Game - Xbox Series X|S Edition" to "Some Game",
            "Some Game for Xbox One and Xbox Series X|S" to "Some Game", "Some Game: Windows Edition" to "Some Game", "Some Game for Windows 10" to "Some Game", "Windows" to "Windows", "Some Game® - Deluxe Edition" to "Some Game®", "Some Game Digital Deluxe Edition" to "Some Game", "Some Game: Definitive Edition" to "Some Game: Definitive Edition",
            "The Xbox Story" to "The Xbox Story")) assertEquals(title, XboxGameFacts.title(name))
    }

    @Test fun oneEntryIsTheGameOrNone() {
        fun match(vararg entries: Pair<String, Int?>) = XboxGameFacts.match("Forza", record, entries.mapIndexed { i, (name, year) -> MetadataCandidate(i + 1L, name, year) })?.id
        assertEquals(1L, match("FORZA" to null))
        assertEquals("a sequel and a longer title are other games", null, match("Forza 2" to 2021, "Forza: Horizon" to 2021))
        assertEquals("the same spelling", 2L, match("Forza Remastered" to 2021, "Forza" to 1999))
        assertEquals("the same year", 2L, match("Forza" to 1999, "Forza" to 2022))
        assertEquals("more than one is left", null, match("Forza" to 2021, "Forza" to 2021))
        assertEquals(null, match("Forza" to 1999, "Forza" to null))
    }

    @Test fun aNameAloneIsNotEnough() {
        fun sure(company: String?, year: Int?, record: CloudDetails = this.record) = XboxGameFacts.sure(GameDetailsParser.parse(json("id" to 1, "name" to "Forza",
            "companies" to listOfNotNull(company?.let { json("name" to it, "developer" to true) })).toString())!!, MetadataCandidate(1, "Forza", year), record)
        assertEquals("the studio agrees, whatever it adds to its name", true, sure("Playground Games Ltd.", null))
        assertEquals("so does the year", true, sure("Turn 10 Studios", 2022))
        assertEquals(false, sure("Turn 10 Studios", 2005))
        assertEquals(false, sure(null, null))
        assertEquals("nothing to compare with", false, sure("Playground Games", 2021, CloudDetails("GAME1")))
    }
}
