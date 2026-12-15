package com.limelight.shell.data

import com.limelight.nvstream.http.ComputerDetails
import org.junit.Assert.assertEquals
import org.junit.Test

class StartOrderTest {
    private fun pc(name: String, online: Boolean, paired: Boolean = true) =
        Pc(uuid = name, name = name, serverName = name, online = online, paired = paired, runningGameId = 0, canWake = false, details = ComputerDetails())

    @Test
    fun onlinePcsComeFirstThenEachGroupByName() {
        val pcs = listOf(pc("attic", false), pc("Zeta", true), pc("Living room", false), pc("gaming", true), pc("new", true, paired = false))
        assertEquals(listOf("gaming", "Zeta", "attic", "Living room"), startOrder(pcs).map { it.name })
    }
}
