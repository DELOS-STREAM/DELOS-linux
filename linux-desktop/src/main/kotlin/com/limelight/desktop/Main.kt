// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop

import com.limelight.desktop.discovery.LinuxHostDiscovery
import com.limelight.desktop.input.SdlController
import com.limelight.desktop.nativeapi.LinuxGraphicsDiagnostics
import com.limelight.desktop.nativeapi.NativeMoonlightConnection
import com.limelight.desktop.nativeapi.NativeMoonlightCore
import com.limelight.desktop.protocol.LinuxClientIdentity
import com.limelight.desktop.protocol.LinuxGameStreamTransport
import com.limelight.desktop.protocol.LinuxHostCertificateStore
import com.limelight.desktop.storage.LinuxKnownHostStore
import java.nio.file.Path

fun main(args: Array<String>) {
    // The installer window (delos-installer.sh, DELOS-linux#45): its own small window, beside a running DELOS too
    if ("--installer" in args) {
        com.limelight.desktop.installer.InstallerWindow.run(args)
        return
    }
    if ("--process-builder-smoke" in args) {
        val process = ProcessBuilder("/bin/sh", "-c", "printf 'child-process-ok\\n'")
            .redirectErrorStream(true).start()
        val output = process.inputStream.bufferedReader().use { it.readText() }
        val status = process.waitFor()
        check(status == 0 && output.trim() == "child-process-ok") {
            "ProcessBuilder smoke failed: exit=$status output=${output.trim()}"
        }
        println("PASS: bundled-runtime ProcessBuilder launched jspawnhelper child successfully")
        return
    }
    if ("--bundle-smoke" in args) {
        check(NativeMoonlightCore.loadBundled()) { "Bundled DELOS Moonlight libraries failed to load from the XDG cache" }
        checkNotNull(com.limelight.xbox.XboxTransports.factory) { "Bundled XBOX transport failed to load from the XDG cache" }
        check(SdlController.initializeBundled()) { "Bundled SDL controller adapter failed to load or initialize" }
        try {
            val probe = NativeMoonlightCore.probe()
            repeat(3) { SdlController.poll() }
            println("PASS: packaged JNI bridge loaded its adjacent Moonlight core; ${probe.stages.size} core stages available; XBOX transport loaded; SDL initialized with ${SdlController.connectedControllers()} controller(s)")
        } finally { SdlController.close() }
        return
    }
    if ("--controller-smoke" in args) {
        check(SdlController.initialize()) { "The SDL2 controller library failed to load or initialize" }
        try {
            repeat(4) { SdlController.poll() }
            println("PASS: SDL2 initialized and polled; ${SdlController.connectedControllers()} mapped game controller(s) connected")
        } finally { SdlController.close() }
        return
    }
    if ("--core-smoke" in args) {
        val probe = NativeMoonlightCore.probe()
        println("PASS: moonlight-common-c JNI bridge called ${probe.stages.size} stage names, launch query parameters, and clock ${probe.firstClockMillis} -> ${probe.secondClockMillis} ms")
        return
    }
    if ("--connection-smoke" in args) {
        println("PASS: moonlight-common-c ${NativeMoonlightCore.connectionSmoke()}")
        return
    }
    if (args.firstOrNull() == "--video-smoke") {
        require(args.size in 3..4 && (args.size == 3 || args[3] == "--software")) {
            "Usage: --video-smoke h264|hevc ANNEX_B_FILE [--software]"
        }
        val format = when (args[1].lowercase()) {
            "h264" -> NativeMoonlightConnection.VIDEO_FORMAT_H264
            "hevc", "h265" -> NativeMoonlightConnection.VIDEO_FORMAT_H265
            else -> error("Video smoke codec must be h264 or hevc")
        }
        val samplePath = Path.of(args[2])
        require(java.nio.file.Files.size(samplePath) in 1..(32L * 1024 * 1024)) { "Video smoke input must be 1 byte to 32 MiB" }
        val forceSoftware = args.size == 4
        val result = NativeMoonlightCore.videoSmoke(format, java.nio.file.Files.readAllBytes(samplePath), forceSoftware)
        println("PASS: FFmpeg decoded local ${args[1].uppercase()} sample $result")
        return
    }
    if ("--graphics-diagnostics" in args || "--graphics-benchmark" in args) {
        val sizeIndex = args.indexOf("--size")
        val dimensions = if (sizeIndex >= 0) args.getOrNull(sizeIndex + 1)?.split('x') else null
        require(dimensions == null || dimensions.size == 2) { "Graphics diagnostic size must be WIDTHxHEIGHT" }
        val width = dimensions?.get(0)?.toIntOrNull() ?: 1920
        val height = dimensions?.get(1)?.toIntOrNull() ?: 1080
        val fpsIndex = args.indexOf("--fps")
        val fps = if (fpsIndex >= 0) args.getOrNull(fpsIndex + 1)?.toIntOrNull() ?: error("FPS must be an integer") else 60
        require(width in 64..8192 && height in 64..8192 && fps in 1..240) { "Graphics benchmark dimensions/FPS are out of range" }
        println(LinuxGraphicsDiagnostics.report(width = width, height = height, fps = fps))
        return
    }
    if (args.firstOrNull() == "--trailer-smoke") {
        require(args.size in 2..3) { "Usage: --trailer-smoke URL [SECONDS]" }
        val seconds = args.getOrNull(2)?.toDoubleOrNull() ?: 10.0
        println("PASS: Steam trailer played through FFmpeg ${com.limelight.desktop.nativeapi.TrailerSmoke.run(args[1], seconds)}")
        return
    }
    if ("--audio-smoke" in args) {
        require(args.size == 1) { "Usage: --audio-smoke" }
        println("PASS: generated Opus decoder smoke ${NativeMoonlightCore.audioSmoke()}")
        return
    }
    if ("--discovery-smoke" in args) {
        val discovery = LinuxHostDiscovery()
        try {
            discovery.start()
            Thread.sleep(5_000)
            println("PASS: GameStream mDNS listener started; ${discovery.hosts.value.size} compatible host(s) validated")
        } finally { discovery.close() }
        return
    }
    if (args.firstOrNull() == "--transport-diagnostics") {
        require(args.size == 2) { "Usage: --transport-diagnostics REQUEST_COUNT (uses the saved Lees-Pc pairing)" }
        val requestCount = args[1].toInt().also { require(it in 20..100) { "Request count must be 20..100" } }
        System.setProperty("delos.transport.traceConnections", "true")
        val host = LinuxKnownHostStore().load().firstOrNull { it.displayName.equals("Lees-Pc", ignoreCase = true) }
            ?: error("No saved Lees-Pc host was found; diagnostics will not create or replace pairing data")
        val certificate = LinuxHostCertificateStore().load(host)
            ?: error("The saved Lees-Pc certificate pin is unavailable; diagnostics will not pair or replace it")
        val identity = LinuxClientIdentity()
        val transport = LinuxGameStreamTransport(host.addresses.first(), host.port, identity,
            pinnedServerCertificate = certificate, initialHttpsPort = host.httpsPort)
        try {
            var successes = 0
            repeat(requestCount) { index ->
                val started = System.nanoTime()
                try {
                    val xml = transport.serverInfo()
                    val paired = transport.extractXmlString(xml, "PairStatus", false) == "1"
                    check(paired) { "Pinned HTTPS did not confirm this saved client identity as paired" }
                    successes++
                    println("[DELOS transport diagnostic] serverinfo ${index + 1}/$requestCount OK ${(System.nanoTime() - started) / 1_000_000} ms PairStatus=1")
                } catch (failure: Exception) {
                    println("[DELOS transport diagnostic] serverinfo ${index + 1}/$requestCount FAILED ${(System.nanoTime() - started) / 1_000_000} ms: ${failure.message ?: failure.javaClass.simpleName}")
                }
            }
            check(successes > 0) { "No authenticated serverinfo request succeeded; applist/artwork were not attempted" }
            if (successes != requestCount) {
                val started = System.nanoTime()
                transport.serverInfo()
                println("[DELOS transport diagnostic] authenticated serverinfo recovery ${(System.nanoTime() - started) / 1_000_000} ms")
            }
            val listStarted = System.nanoTime()
            val apps = transport.appList()
            println("[DELOS transport diagnostic] authenticated applist OK ${(System.nanoTime() - listStarted) / 1_000_000} ms; ${apps.size} application(s)")
            val app = apps.firstOrNull { it.name.contains("Cemu", ignoreCase = true) } ?: apps.firstOrNull()
            if (app == null) {
                println("[DELOS transport diagnostic] artwork skipped: host returned no applications")
            } else {
                val artStarted = System.nanoTime()
                val bytes = transport.appBoxArt(app)
                println("[DELOS transport diagnostic] authenticated artwork OK ${(System.nanoTime() - artStarted) / 1_000_000} ms; appId=${app.id}; ${bytes.size} bytes")
            }
            println("[DELOS transport diagnostic] sequential serverinfo success=$successes/$requestCount; existing paired identity and pinned host certificate were used")
        } finally { transport.close() }
        return
    }
    if ("--help" in args) {
        println("DELOS for Linux: [art://LINK] --size WIDTHxHEIGHT --fullscreen --smoke-window --controller-smoke --core-smoke --bundle-smoke --connection-smoke --video-smoke h264|hevc FILE [--software] --audio-smoke --trailer-smoke URL [SECONDS] --discovery-smoke --graphics-diagnostics [--size WIDTHxHEIGHT --fps N] --graphics-benchmark --transport-diagnostics COUNT")
        return
    }
    runLinuxShell(args)
}
