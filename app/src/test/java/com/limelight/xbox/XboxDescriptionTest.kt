package com.limelight.xbox

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The texts of the negotiation: offer, answer, candidates, and the first packet of the input channel. */
class XboxDescriptionTest {
    private val peer = XboxLocalPeer("ufrag", "password", "AA:BB", "77")

    @Test fun theOfferHasThreeSectionsWithTheBandwidthRightAfterTheConnectionLine() {
        val offer = XboxOffer.build(XboxOfferProfile.BROWSER, 20_000_000, peer)
        assertTrue(offer.endsWith("\r\n") && "\n\n" !in offer)
        val lines = offer.trim().split("\r\n")
        assertEquals(listOf("m=audio 9 UDP/TLS/RTP/SAVPF 111", "m=video 9 UDP/TLS/RTP/SAVPF 127 125 106 107 102 103",
            "m=application 9 UDP/DTLS/SCTP webrtc-datachannel"), lines.filter { it.startsWith("m=") })
        assertEquals("b=AS:20000", lines[lines.indexOfFirst { it.startsWith("m=video") } + 2])
        assertEquals(3, lines.count { it == "a=setup:active" })
        // Main profile, then constrained baseline, then baseline, each in packetization mode 1 with every feedback kind
        assertEquals(listOf("4d", "42e0", "4200"), lines.filter { "profile-level-id=" in it }.map { it.substringAfter("profile-level-id=") }
            .mapIndexed { i, id -> id.take(if (i == 0) 2 else 4) })
        for (kind in listOf("goog-remb", "ccm fir", "nack", "nack pli")) for (pt in listOf(127, 106, 102)) assertTrue("a=rtcp-fb:$pt $kind" in lines)
        val sized = XboxOffer.build(XboxOfferProfile.SIZED, 20_000_000, peer)
        assertTrue("max-fs=8160;max-mbps=489600" in sized && "rtx" !in sized)
    }

    @Test fun anAnswerIsReadWithAndWithoutSourcesAndRetransmission() {
        val answer = XboxDescription.read(FakeService.answerSdp())
        assertNull(answer.problem())
        assertEquals(Secrets.ITS_UFRAG, answer.usernameFragment)
        assertEquals("audio: 111 opus/48000/2 · sendonly · no SSRC", answer.media[0].summary())
        assertEquals("video: 127 H264/90000 packetization-mode=1;profile-level-id=4d001f, 125 rtx/90000 apt=127 · sendonly", answer.media[1].summary())
    }

    @Test fun anUnusableAnswerSaysWhy() {
        val good = FakeService.answerSdp()
        for ((sdp, why) in listOf(
            FakeService.answerSdp(role = "active") to "wrong_dtls_role",
            FakeService.answerSdp(video = "m=video 0 UDP/TLS/RTP/SAVPF 127") to "video_refused",
            good.replace("H264/90000", "VP8/90000") to "video_refused",
            good.lines().filterNot { "ice-pwd" in it }.joinToString("\n") to "no_ice_credentials",
            good.lines().filterNot { "fingerprint" in it }.joinToString("\n") to "no_fingerprint",
            good.substringBefore("m=application") to "no_data_channels",
            good.substringBefore("m=video") to "no_video",
        )) assertEquals(why, XboxDescription.read(sdp).problem())
    }

    @Test fun teredoAddressesGiveTheAddressAndPortInside() {
        for ((address, inner) in listOf(
            // RFC 4380, 4: client 192.0.2.45, port 40000
            "2001:0000:4136:E378:8000:63BF:3FFF:FDD2" to ("192.0.2.45" to 40000),
            "2001:0:4136:e378:8000:63bf:3fff:fdd2" to ("192.0.2.45" to 40000),
            "2001::ffff:ffff" to ("0.0.0.0" to 65535),
            "2001:0:0:0:0:dcd5:3f57:fe9b" to ("192.168.1.100" to 9002),
            "2001:db8::1" to null, "2a00:1028::1" to null, "192.0.2.45" to null, "console.local" to null, "2001:0:1" to null, "2001:0::1::2" to null,
        )) assertEquals(address, inner, XboxAddress.teredo(address))
    }

    private fun candidate(address: String, port: Int = 9002, transport: String = "UDP", tail: String = "") =
        XboxCandidate("candidate:1 1 $transport 100 $address $port typ host$tail")

    @Test fun theConsolesCandidatesAreExpanded() {
        val remote = listOf(candidate("2001:0:4136:e378:8000:63bf:3fff:fdd2"), candidate("192.168.1.9", 9, "TCP", " tcptype active"), candidate("192.168.1.9", 50500))
        fun result(ipv6: Boolean) = XboxCandidates.expand(remote, ipv6).map { "${it.address} ${it.port}" }
        val inner = listOf("192.0.2.45 40000", "192.0.2.45 9002")
        assertEquals(inner + "192.168.1.9 50500", result(ipv6 = false))
        assertEquals(listOf("2001:0:4136:e378:8000:63bf:3fff:fdd2 9002") + inner + "192.168.1.9 50500", result(ipv6 = true))
        // The port inside is 9002 itself: one candidate, not two
        assertEquals(1, XboxCandidates.expand(listOf(candidate("2001:0:0:0:0:dcd5:3f57:fe9b")), false).size)
        assertTrue(XboxCandidates.expand(remote, true).all { it.valid && it.transport == "udp" })
    }

    @Test fun candidateListsAreReadWithNumbersOrTextsAndTheirEnd() {
        val one = """{"candidate":"a=candidate:1 1 UDP 100 192.168.1.9 50500 typ host ","sdpMid":"","sdpMLineIndex":%s}"""
        val open = XboxCandidates.read("[${one.format("1")},${one.format("\"1\"")}]")!!
        assertEquals(listOf("1", "1"), open.candidates.map { it.mid })
        assertFalse(open.complete)
        val done = XboxCandidates.read("""[{"candidate":"nonsense"},{"candidate":"a=end-of-candidates"}]""")!!
        assertTrue(done.complete && done.candidates.isEmpty())
        assertNull(XboxCandidates.read("{}"))
    }

    @Test fun ourCandidatesAreJsonTextsInsideJson() {
        val body = parseObject(XboxCandidates.body(listOf(candidate("192.168.1.2")), "uf"))!!
        assertEquals("iceCandidate", body.text("messageType"))
        val entries = body.getAsJsonArray("candidate").map { parseObject(it.asString)!! }
        assertEquals("candidate:1 1 UDP 100 192.168.1.2 9002 typ host", entries[0].text("candidate"))
        assertEquals("uf", entries[0].text("usernameFragment"))
        assertEquals("a=end-of-candidates", entries.last().text("candidate"))
    }

    @Test fun theConfigurationsAddressesBecomeCandidates() {
        val found = XboxCandidates.fromConfiguration(json("ipV4Address" to "192.168.1.9", "ipV4Port" to 50500, "ipV6Address" to "fd00::1", "ipV6Port" to 50501))
        assertEquals(listOf("192.168.1.9 50500", "192.168.1.9 9002", "fd00::1 50501"), found.map { "${it.address} ${it.port}" })
        assertTrue(XboxCandidates.fromConfiguration(json("ipV4Address" to "not an address", "ipV4Port" to 5)).isEmpty())
    }

    @Test fun addressesAreNamedByTheirReachAndNeverShown() {
        for ((kind, addresses) in mapOf(
            "IPv4 local network" to listOf("10.1.2.3", "192.168.0.1", "172.16.0.1", "172.31.255.1"),
            "IPv4 internet" to listOf("172.15.0.1", "172.32.0.1", "192.0.2.1", "169.1.1.1", "100.63.0.1", "100.128.0.1", "11.0.0.1"),
            "IPv4 link-local" to listOf("169.254.3.4"), "IPv4 loopback" to listOf("127.0.0.1"), "IPv4 carrier network" to listOf("100.64.0.1", "100.127.9.9"),
            "IPv6 Teredo" to listOf("2001:0:4136:e378:8000:63bf:3fff:fdd2"), "IPv6 link-local" to listOf("fe80::1%wlan0", "FEBF::1"),
            "IPv6 local network" to listOf("fd00::1", "fc12::"), "IPv6 internet" to listOf("2a00:1028::1", "::ffff:192.0.2.1"),
            "name" to listOf("a1b2.local", "1.2.3", "1.2.3.256", "1.2.3.1000", "1..2.3", "1:2:3", "12345::1", "::1::", "1:2:3:4:5:6:7:8:9", "1:2:3:4:5:6:7::8:9", "g::1", "1.2.3.4::1", ""),
        )) for (address in addresses) {
            assertEquals(address, kind, XboxAddress.kind(address))
            if (address.isNotEmpty()) assertEquals(address, "host $kind", candidate(address).kind)
        }
        assertEquals("srflx TCP IPv4 loopback", XboxCandidate("candidate:1 1 tcp 1 127.0.0.1 9 typ srflx").kind)
        for ((address, reaches) in mapOf("2a00:1028::1" to true, "fd00::1" to true, "fe80::1" to false, "::" to false, "::1" to true, "192.0.2.1" to false)) assertEquals(address, reaches, XboxAddress.routedIpv6(address))
        assertEquals("the IPv4 address written into an IPv6 one", listOf(0, 0, 0, 0, 0, 0xFFFF, 0xC000, 0x0201), XboxAddress.groups("::ffff:192.0.2.1"))
    }

    @Test fun aCandidateNeedsEveryPart() {
        val whole = "candidate:1 1 UDP 100 192.0.2.1 9002 typ host"
        assertTrue(XboxCandidate(whole).valid)
        for (broken in listOf("", "candidate:1", "1 1 UDP 100 192.0.2.1 9002 typ host", "candidate:1 1 UDP 100", "candidate:1 1 UDP 100 192.0.2.1", "candidate:1 1 UDP 100 192.0.2.1 0 typ host",
            "candidate:1 1 UDP 100 192.0.2.1 70000 typ host", "candidate:1 1 UDP 100 192.0.2.1 x typ host", "candidate:1 1 UDP 100 192.0.2.1 9002 typ", "candidate:1 1 UDP 100 192.0.2.1 9002 raddr host"))
            assertFalse(broken, XboxCandidate(broken).valid)
        assertEquals("a priority that is no number", 0L, XboxCandidate(whole.replace("100", "many")).priority)
        val read = XboxCandidates.read(gson(listOf(json("candidate" to "a=$whole", "sdpMid" to "0").toString(), json("sdpMid" to "0"), 5, listOf(1), json("candidate" to whole))))!!
        assertEquals("a text, no candidate, a number, a list, no section", listOf("0", "0"), read.candidates.map { it.mid })
        assertFalse(read.complete)
    }

    private fun gson(values: List<Any>) = json("list" to values).getAsJsonArray("list").toString()

    @Test fun aConfigurationWithoutPortsStillGivesTheConsolesOwn() {
        fun found(vararg fields: Pair<String, Any>) = XboxCandidates.fromConfiguration(json(*fields)).map { "${it.address} ${it.port}" }
        assertEquals(listOf("192.0.2.1 9002"), found("ipV4Address" to "192.0.2.1"))
        assertEquals(listOf("192.0.2.1 9002"), found("ipV4Address" to "192.0.2.1", "ipV4Port" to 0, "ipV6Address" to "2a00::1", "ipV6Port" to 70_000))
        assertEquals(emptyList<String>(), found("ipV6Address" to "console.local", "ipV6Port" to 5))
        assertEquals(emptyList<String>(), found())
    }

    @Test fun thePlayBodyAndTheDeviceInfoDeclareTheSameSystem() {
        for (identity in XboxIdentity.entries) {
            val settings = XboxSession.playBody(XboxTarget.console("id"), identity, "cs-CZ", 60).child("settings")!!
            assertEquals(identity.os, settings.text("osName"))
            assertEquals(identity.os, parseObject(identity.deviceInfo)!!.child("dev")!!.child("os")!!.text("name"))
            assertFalse(settings.flag("useIceConnection"))
        }
        assertNotNull(parseObject(XboxExchange.offerBody("v=0"))!!.child("configuration")!!.child("chatConfiguration"))
    }

    @Test fun theSecondOfferDiffersOnlyInTheSoundItSends() {
        val first = XboxOffer.build(XboxOfferProfile.BROWSER, 20_000_000, peer).lines()
        val second = XboxOffer.build(XboxOfferProfile.BROWSER, 20_000_000, peer, microphone = -2).lines()
        assertEquals(listOf("o=- ${peer.sessionId} 2 IN IP4 127.0.0.1", "a=recvonly"), first.filterIndexed { i, line -> line !in second || i == first.indexOf("a=recvonly") })
        assertEquals(listOf("o=- ${peer.sessionId} 3 IN IP4 127.0.0.1", "a=sendrecv", "a=ssrc:4294967294 cname:delos", "a=ssrc:4294967294 msid:delos microphone"), second.filter { it !in first })
        assertTrue("in the audio section", second.indexOf("a=sendrecv") < second.indexOfFirst { it.startsWith("m=video") })
        assertEquals("the picture is only received", 1, second.count { it == "a=recvonly" })
        val body = parseObject(XboxExchange.microphoneBody("v=0"))!!
        assertEquals("2", body.text("requestId"))
        assertTrue(body.child("configuration")!!.flag("isMediaStreamsChatRenegotiation"))
        assertFalse("never in the first", "Renegotiation" in XboxExchange.offerBody("v=0"))
    }

    @Test fun anAnswerThatDoesNotTakeTheMicrophoneSaysWhy() {
        val sdp = FakeService.answerSdp()
        val first = XboxDescription.read(sdp)
        val taken = sdp.replaceFirst("a=sendonly", "a=sendrecv")
        fun problem(text: String) = XboxDescription.read(text).microphoneProblem(first)
        assertNull(problem(taken))
        assertNull(problem(sdp.replaceFirst("a=sendonly", "a=recvonly")))
        assertNull("nothing about the connection is no change of it", problem(taken.lines().filter { !it.startsWith("a=ice") && !it.startsWith("a=fingerprint") }.joinToString("\r\n")))
        assertEquals("not_received", problem(sdp))
        assertEquals("audio_refused", problem(taken.replace("m=audio 9", "m=audio 0")))
        assertEquals("audio_refused", problem("v=0\r\nm=video 9 X 127\r\n"))
        assertEquals("no_opus", problem(taken.replace("opus/48000/2", "PCMU/8000")))
        assertEquals("stream_refused", problem(taken.replace("m=video 9", "m=video 0")))
        for (secret in listOf(Secrets.ITS_UFRAG, Secrets.ITS_PASSWORD, Secrets.FINGERPRINT)) assertEquals("another_connection", problem(taken.replace(secret, "CC")))
    }
}
