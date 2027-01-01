import org.jetbrains.compose.desktop.application.dsl.TargetFormat
import org.gradle.api.tasks.bundling.Tar
import org.gradle.api.tasks.bundling.Compression
import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

plugins {
    kotlin("jvm") version "2.4.21"
    id("org.jetbrains.kotlin.plugin.compose") version "2.4.21"
    id("org.jetbrains.compose") version "1.13.0"
}

group = "io.github.delosstream"
// One version (DELOS-STREAM/DELOS-linux#8): DELOS for Linux is Android's release (its app/ is Android's main), so its version is
// Android's versionName from app/build.gradle. About, the launcher, jpackage, the archive and the Arch package all take it from here.
val appVersion: String = file("../app/build.gradle").readText().let { gradle ->
    listOf("versionMajor", "versionMinor", "versionPatch").joinToString(".") { name ->
        Regex("def $name = (\\d+)").find(gradle)?.groupValues?.get(1) ?: error("app/build.gradle has no $name")
    }
}
version = appVersion
// A debug build (Android's debug build type): -PdelosDebug. BuildConfig.DEBUG is true and BUILD_TYPE "debug" as in Android's debug
// build (the debug log level, verbose host logging, Debug info's test crash), and it carries
// Android's debug assets; the release workflow and the release packages never pass it.
val delosDebug = providers.gradleProperty("delosDebug").map { it != "false" }.orElse(false)

kotlin { jvmToolchain(17) }

// Compile the Android sources listed in ../shell-desktop/shared-sources.txt, the list the Android gate compiles for the
// desktop too. Copies are generated build outputs, never a second maintained implementation.
fun sharedList(name: String) = file("../shell-desktop/$name").readLines().map(String::trim)
    .filter { it.isNotEmpty() && !it.startsWith("#") }
val syncDelosSources = tasks.register<Sync>("syncDelosSources") {
    // The filter below is no input by itself
    inputs.file(buildFile)
    from("../app/src/main/java") { include(sharedList("shared-sources.txt")) }
    // The one line of Android's own in them: the library lies in the jar here (XboxTransportLibrary.kt)
    filesMatching("com/limelight/xbox/NativeXboxTransport.kt") {
        filter { line -> line.replace("System.loadLibrary(\"xbox-transport\")", "loadXboxTransport()") }
    }
    into(layout.buildDirectory.dir("generated/delos"))
}
// Desktop twins of Android-only shell files, kept in the Android repository with the list (Kotlin and the Java
// interfaces such as SharedPreferences); twins listed in pending-twins.txt wait for their shared counterparts.
kotlin.sourceSets.main { kotlin.srcDir("../shell-desktop/src/main/kotlin") }
kotlin.sourceSets.main { kotlin.srcDir("../shell-desktop/src/standin/kotlin") }
sourceSets.main { java.srcDir("../shell-desktop/src/main/java") }
kotlin.sourceSets.main { kotlin.exclude(sharedList("pending-twins.txt")) }
// com.limelight.BuildConfig, generated from app/build.gradle like shell-desktop's.
val generatedBuildConfig = layout.buildDirectory.dir("generated/buildconfig")
val generateBuildConfig = tasks.register<Exec>("generateBuildConfig") {
    inputs.file("../app/build.gradle")
    inputs.file("../shell-desktop/gen_buildconfig.py")
    // The metadata and report URLs (the environment first, then local.properties): a change of either is a new BuildConfig. Without
    // them a build kept the BuildConfig of a build before local.properties had the URLs, and the games had no info
    if (file("../local.properties").exists()) inputs.file("../local.properties")
    inputs.property("metadataUrl", providers.environmentVariable("DELOS_METADATA_URL").orElse(""))
    inputs.property("reportsUrl", providers.environmentVariable("DELOS_REPORTS_URL").orElse(""))
    inputs.property("delosDebug", delosDebug)
    outputs.dir(generatedBuildConfig)
    commandLine(listOf("python3", "../shell-desktop/gen_buildconfig.py", "--app", "../app", "--local", "../local.properties",
        "--out", generatedBuildConfig.get().asFile.path) + (if (delosDebug.get()) listOf("--debug") else emptyList()))
}
kotlin.sourceSets.main { kotlin.srcDir(generateBuildConfig.map { generatedBuildConfig.get() }) }
// The UI sounds, the settings catalogue and the app's assets as /delos/... resources (as in shell-desktop).
val syncAndroidResources = tasks.register<Sync>("syncAndroidResources") {
    into(layout.buildDirectory.dir("generated/android-resources/delos"))
    from("../app/src/main/res/raw") { include("*.wav"); into("raw") }
    from("../app/src/main/res/xml") { include("preferences.xml"); into("xml") }
    from("../app/src/main/assets") { into("assets") }
    if (delosDebug.get()) from("../app/src/debug/assets") { into("assets") }
}
sourceSets.main { resources.srcDir(syncAndroidResources.map { it.destinationDir.parentFile }) }
// R and the text tables of the ten languages for ShellText, generated from the Android strings (as in shell-desktop).
val generatedStrings = layout.buildDirectory.dir("generated/strings")
val generateStrings = tasks.register<Exec>("generateStrings") {
    inputs.dir("../app/src/main/res")
    inputs.file("../shell-desktop/gen_strings.py")
    outputs.dir(generatedStrings)
    commandLine("python3", "../shell-desktop/gen_strings.py", "--res", "../app/src/main/res", "--out", generatedStrings.get().asFile.path)
}
kotlin.sourceSets.main { kotlin.srcDir(generateStrings.map { generatedStrings.get().dir("kotlin") }) }
sourceSets.main { resources.srcDir(generateStrings.map { generatedStrings.get().dir("resources") }) }
kotlin.sourceSets.main { kotlin.srcDir(syncDelosSources.map { it.destinationDir }) }
sourceSets.main { java.srcDir(syncDelosSources.map { it.destinationDir }) }
tasks.named("compileKotlin") { dependsOn(syncDelosSources) }
// XBOX is in debug builds alone (XBOX_SHIPS): they have its half of the stream window in src/debug, with the transport's binding and the
// invented consoles of Android's debug sources; every other build has the empty half in src/release.
val syncXboxDebugSources = tasks.register<Sync>("syncXboxDebugSources") {
    // The filter below is no input by itself
    inputs.file(buildFile)
    from("../app/src/debug/java") {
        include("com/limelight/xbox/XboxLibraryFake.kt", "com/limelight/shell/XboxFakes.kt")
        // The places that are Android's own; the invented games' pictures are drawn by XboxLibraryPictures.kt
        var drawing = false
        filter { line ->
            val skipped = drawing
            if (line.startsWith("    private fun draw(")) drawing = true else if (line == "    }") drawing = false
            when {
                skipped -> ""
                drawing -> "    private fun draw(file: File, address: String, kind: CloudPicture) = drawFakePicture(file, address, kind, NAMES)"
                line.startsWith("import android.content.") -> line.replace("android.content.", "com.limelight.shell.platform.")
                line.startsWith("import android.graphics.") || line.startsWith("import android.text.") -> ""
                else -> line.replace("import android.os.", "import com.limelight.shell.platform.")
            }
        }
    }
    into(layout.buildDirectory.dir("generated/xboxDebug"))
}
// The invented PCs and games of Android's screen previews, for the tests that draw a library (FilmWorldTest)
val syncPreviewFixtures = tasks.register<Sync>("syncPreviewFixtures") {
    // The filter below is no input by itself
    inputs.file(buildFile)
    from("../app/src/debug/java") {
        include("com/limelight/shell/PreviewFixtures.kt")
        // Its artwork, which Android's canvas draws, ends the file
        var artwork = false
        filter { line ->
            if (line.startsWith("internal class PreviewArtworkStore(")) artwork = true
            when {
                artwork || line.startsWith("import android.graphics.") -> ""
                else -> line.replace("import android.content.", "import com.limelight.shell.platform.")
            }
        }
    }
    into(layout.buildDirectory.dir("generated/previewFixtures"))
}
if (delosDebug.get()) {
    kotlin.sourceSets.main { kotlin.srcDir("src/debug/kotlin"); kotlin.srcDir(syncXboxDebugSources.map { it.destinationDir }) }
    kotlin.sourceSets.test { kotlin.srcDir("src/testDebug/kotlin"); kotlin.srcDir(syncPreviewFixtures.map { it.destinationDir }) }
} else {
    kotlin.sourceSets.main { kotlin.srcDir("src/release/kotlin") }
}

val syncDelosTests = tasks.register<Sync>("syncDelosTests") {
    from("../app/src/test/java") { include(sharedList("shared-tests.txt")) }
    into(layout.buildDirectory.dir("generated/delosTests"))
}
kotlin.sourceSets.test { kotlin.srcDir(syncDelosTests.map { it.destinationDir }) }
sourceSets.test { java.srcDir(syncDelosTests.map { it.destinationDir }) }
tasks.named("compileTestKotlin") { dependsOn(syncDelosTests) }
// Android's XBOX tests that need only a context of Robolectric's: here they get the desktop's (AndroidTestPieces.kt), so the same tests
// check the desktop's sealed token, folders and sound. XboxPrefsTest is not among them: it needs DecoderFallback, which the desktop has not.
val syncAndroidXboxTests = tasks.register<Sync>("syncAndroidXboxTests") {
    // The filter below is no input by itself
    inputs.file(buildFile)
    from("../app/src/test/java") {
        include(listOf("Account", "Connection", "Consoles", "Library", "Servers", "Sound", "TokenStore").map { "com/limelight/xbox/Xbox${it}Test.kt" } + listOf("State", "Ways").map { "com/limelight/shell/xbox/XboxCloud${it}Test.kt" } + "com/limelight/ps/PsMicrophoneTest.kt")
        // What the settings say with the cloud, which only a debug build has
        if (delosDebug.get()) include("com/limelight/xbox/XboxPlanPictureTest.kt")
        val androidOnly = Regex("^(import (androidx\\.test|org\\.robolectric|org\\.mockito|org\\.junit\\.runner)\\.|@RunWith|@Config).*")
        filter { line ->
            if (androidOnly.matches(line)) "" else line.replace("import android.", "import com.limelight.shell.platform.")
                .replace("platform.content.", "platform.").replace("platform.os.", "platform.")
                .replace("RuntimeEnvironment.getApplication()", "com.limelight.xbox.newTestContext()")
                .replace(Regex("ApplicationProvider\\.getApplicationContext(<[a-z.]*Context>)?\\(\\)"), "com.limelight.xbox.newTestContext()")
        }
    }
    into(layout.buildDirectory.dir("generated/androidXboxTests"))
}
kotlin.sourceSets.test { kotlin.srcDir(syncAndroidXboxTests.map { it.destinationDir }) }
// The shared tests' fixtures (StreamQpTest and the others), as class-path resources like on Android and in shell-desktop
val syncDelosTestResources = tasks.register<Sync>("syncDelosTestResources") {
    from("../app/src/test/resources") { include("streamqp/**", "ps-remote-play-internet-test-vectors.json", "xbox-wave-prototype.txt") }
    into(layout.buildDirectory.dir("generated/delosTestResources"))
}
sourceSets.test { resources.srcDir(syncDelosTestResources.map { it.destinationDir }) }

// OpenJFX for the PSN sign-in window (LinuxPsSignIn); javafx.web needs the others on the class path
val javafxVersion = "21.0.13.1"
val javafxModules = listOf("base", "graphics", "controls", "media", "web")

dependencies {
    implementation(compose.desktop.currentOs)
    implementation("org.jetbrains.compose.foundation:foundation:1.13.0")
    implementation("org.jetbrains.compose.animation:animation:1.13.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-swing:1.11.0")
    implementation("dev.chrisbanes.haze:haze-blur:2.2.0")
    implementation("dev.chrisbanes.haze:haze-glass:2.2.0")
    implementation("org.jmdns:jmdns:3.6.5")
    implementation("org.bouncycastle:bcprov-jdk18on:1.87")
    implementation("org.bouncycastle:bcpkix-jdk18on:1.87")
    // Keep Linux on the same HTTP implementation and protocol behavior as Android NvHTTP.
    implementation("com.squareup.okhttp3:okhttp:5.5.1")
    implementation("com.google.code.gson:gson:2.15.0")
    implementation("xmlpull:xmlpull:1.1.3.1")
    // The XmlPull parser Android ships in the platform (kXML 2), which NvHTTP and PairingManager read host replies with.
    implementation("net.sf.kxml:kxml2:2.3.0")
    implementation("org.json:json:20250517")
    implementation("com.google.zxing:core:3.5.4")
    // Desktop window-manager requests only; reuse the pinned, cached JNA binding.
    implementation("net.java.dev.jna:jna-platform:5.6.0")
    // Sony's PSN sign-in page in a window of DELOS (LinuxPsSignIn): OpenJFX's web view, its Linux x86-64 builds (the package's
    // architecture). OpenJFX 21 is the LTS line that runs on the code's JDK 17 and the package's JDK 25; its WebKit keeps being updated
    javafxModules.forEach { module -> implementation("org.openjfx:javafx-$module:$javafxVersion:linux") { isTransitive = false } }
    testImplementation(kotlin("test-junit"))
    testImplementation("junit:junit:4.13.2")
    // Reads the public jar's code (PublicJarReach)
    testImplementation("org.ow2.asm:asm-tree:9.9.1")
}

// The third-party libraries a portable release carries beside the natives (DELOS-STREAM/DELOS-linux#18): `-PlinuxNativeBundle=DIR`
// names tools/linux/build-bundled-natives.sh's bundle (DIR/lib: the libraries and bundled-libraries.txt; DIR/licenses). Without it
// the natives use the system's OpenSSL, FFmpeg and libplacebo (the Arch package, development builds).
val linuxNativeBundle: File? = providers.gradleProperty("linuxNativeBundle").orNull?.let { file(it) }

tasks.processResources {
    from("../app/src/main/res/mipmap-xxxhdpi/ic_launcher.png") { rename { "delos-icon.png" } }
    from("../app/src/main/res/font") { into("fonts") }
    from("../app/src/main/res/values/strings.xml") { into("delos") }
    from("../app/src/main/res/values/strings_firstrun.xml") { into("delos") }
    from("../app/src/main/res/values/strings_devices.xml") { into("delos") }
    from("../app/src/main/res/values/strings_settings_help.xml") { into("delos") }
    from("../LICENSE") { into("licenses/delos") }
    from("package/linux/runtime-licenses") { into("licenses/linux-runtime") }
    from("../app/src/main/assets/licenses") { into("licenses/upstream") }
    from("../app/src/main/assets/avatars") { into("avatars") }
    from("../app/src/main/assets/artwork") { into("artwork") }
    from("../third_party") {
        include("**/*LICENSE*", "**/*OFL*", "**/*NOTICE*")
        into("licenses/third_party")
    }
    from("package/linux/MOONLIGHT_QT_NOTICE.txt") { into("licenses/upstream/moonlight-qt") }
    from("package/linux/JNA_NOTICE.txt") { into("licenses/jna") }
    from("package/openjfx-licenses") { into("licenses/openjfx") }
    linuxNativeBundle?.let { bundle -> from(bundle.resolve("licenses")) { into("licenses/bundled-native") } }
}

tasks.test {
    maxHeapSize = "768m"
    maxParallelForks = 1
    systemProperty("java.awt.headless", "true")
    systemProperty("delos.debugBuild", delosDebug.get())
    testLogging { events("failed", "skipped"); exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL }
}

// The public build has nothing of XBOX (XBOX_SHIPS), as Android's R8 leaves it out there: neither the protocol nor the screens nor their
// texts. What stays is what every start asks: the switches, the side's colours in PlatformSide, the side menu's question and the
// empty holders behind the start screen's pager and the hint bar. PublicJarTest runs the shell from this jar.
if (!delosDebug.get()) tasks.jar {
    exclude("com/limelight/xbox/**", "com/limelight/shell/companion/CompanionXbox*", "com/limelight/shell/companion/Xbox*")
    exclude { element ->
        element.path.startsWith("com/limelight/shell/xbox/") && !element.isDirectory &&
            element.name.removeSuffix(".class").substringBefore('$') !in
            listOf("XboxSupportKt", "XboxColorsKt", "XboxSideMenuKt", "XboxStart", "XboxCloudBar", "XboxCloudSheet", "CloudNote")
    }
    val texts = listOf("strings_xbox.xml", "strings_xbox_cloud.xml").map { file("../app/src/main/res/values/$it") }
    // The rule below is no input by itself
    inputs.files(texts, buildFile)
    filesMatching("delos/strings/*.json") {
        // Its own file's, and the few beside others, which all name it (the first stream's hint, the menu's tour, a settings section)
        val own = Regex("name=\"([a-z0-9_]+)\"").findAll(texts.joinToString { it.readText() }).map { it.groupValues[1] }.toSet()
        val named = Regex("[a-z0-9_]*xbox[a-z0-9_]*")
        fun isIts(name: Any?) = name in own || name is String && named.matches(name)
        // ids.json keeps its places, since an id is a place; the tables lose the texts. One that is asked for all the same (the shell makes its
        // menus' labels ahead) is empty
        filter { line ->
            val table = groovy.json.JsonSlurper().parseText(line) as Map<*, *>
            fun without(value: Any?): Any? = when (value) {
                is Map<*, *> -> value.filterKeys { !isIts(it) }.mapValues { without(it.value) } +
                    (if (value.any { (name, text) -> isIts(name) && text is String }) mapOf("-" to "") else emptyMap())
                is List<*> -> value.map { if (isIts(it)) "-" else it }
                else -> value
            }
            groovy.json.JsonOutput.toJson(without(table))
        }
    }
}
val publicJarTest = tasks.register<Test>("publicJarTest") {
    onlyIf { !delosDebug.get() }
    testClassesDirs = sourceSets.test.get().output.classesDirs
    classpath = files(tasks.jar) + sourceSets.test.get().output + (sourceSets.test.get().runtimeClasspath - sourceSets.main.get().output)
    filter { includeTestsMatching("com.limelight.desktop.PublicJarTest") }
    maxHeapSize = "768m"
    systemProperty("java.awt.headless", "true")
    systemProperty("delos.publicJar", tasks.jar.get().archiveFile.get().asFile.absolutePath)
}
tasks.named("test") { dependsOn(publicJarTest) }

val nativeBuildDirectory = layout.buildDirectory.dir("native-build")
val nativeLibraryDirectory = layout.buildDirectory.dir("native")
val moonlightCoreSource = file("../app/src/main/jni/moonlight-core/moonlight-common-c")
val moonlightCoreBuild = file("../build-linux/core")
val moonlightCoreLibrary = file("../build-linux/core/libmoonlight-common-c.so")
val configureMoonlightCore = tasks.register<Exec>("configureMoonlightCore") {
    workingDir(projectDir)
    commandLine("cmake", "-S", moonlightCoreSource.absolutePath, "-B", moonlightCoreBuild.absolutePath,
        "-DCMAKE_BUILD_TYPE=Release", "-DCMAKE_BUILD_RPATH=\$ORIGIN", "-DCMAKE_INSTALL_RPATH=\$ORIGIN",
        // RUNPATH $ORIGIN alone: no build path of a linked library (a bundled OpenSSL's prefix) in the shipped core
        "-DCMAKE_BUILD_WITH_INSTALL_RPATH=ON")
    inputs.dir(moonlightCoreSource)
    inputs.property("nativeBuildType", "Release")
    inputs.property("nativeRpath", "\$ORIGIN")
    outputs.file(moonlightCoreBuild.resolve("CMakeCache.txt"))
}
val buildMoonlightCore = tasks.register<Exec>("buildMoonlightCore") {
    dependsOn(configureMoonlightCore)
    workingDir(projectDir)
    commandLine("cmake", "--build", moonlightCoreBuild.absolutePath, "--parallel", "2")
    inputs.dir(moonlightCoreSource)
    inputs.property("nativeBuildType", "Release")
    outputs.file(moonlightCoreLibrary)
}
// The XBOX transport, in a debug build alone (Android: DELOS_XBOX_TRANSPORT=1): its libraries from the pinned sources, then the tests of
// its C code. Any other build neither fetches nor compiles anything of it.
val xboxTransportDirectory = file("../build/xbox-transport")
val buildXboxTransportLibraries = tasks.register<Exec>("buildXboxTransportLibraries") {
    onlyIf { delosDebug.get() }
    workingDir("..")
    environment("XBOX_BUILD_DIR", xboxTransportDirectory.absolutePath)
    commandLine("sh", "tools/linux/build-xbox-transport-libs.sh")
}
val xboxTransportTest = tasks.register<Exec>("xboxTransportTest") {
    onlyIf { delosDebug.get() }
    dependsOn(buildXboxTransportLibraries)
    workingDir("..")
    environment("XBOX_BUILD_DIR", xboxTransportDirectory.absolutePath)
    commandLine("sh", "tools/xbox/test-transport.sh")
    // Run again only when the code, its tests or the libraries change
    inputs.files(fileTree("../app/src/main/jni/xbox-transport") { include("*.c", "*.cpp", "*.h", "tests/**") }, "../tools/xbox/test-transport.sh",
        "../tools/xbox/build-transport-libs.sh", "../tools/linux/build-xbox-transport-libs.sh")
    outputs.dir(xboxTransportDirectory.resolve("tests"))
}
if (delosDebug.get()) tasks.named("test") { dependsOn(xboxTransportTest) }
val configureSdlController = tasks.register<Exec>("configureSdlController") {
    dependsOn(buildMoonlightCore, buildXboxTransportLibraries)
    workingDir(projectDir)
    commandLine("cmake", "-S", "src/native", "-B", nativeBuildDirectory.get().asFile.absolutePath,
        "-DCMAKE_LIBRARY_OUTPUT_DIRECTORY=${nativeLibraryDirectory.get().asFile.absolutePath}",
        "-DDELOS_XBOX_LIBS=${if (delosDebug.get()) xboxTransportDirectory.absolutePath else ""}")
}
val buildNativeAdapters = tasks.register<Exec>("buildNativeAdapters") {
    dependsOn(configureSdlController)
    workingDir(projectDir)
    commandLine("cmake", "--build", nativeBuildDirectory.get().asFile.absolutePath, "--parallel", "2")
    inputs.files(fileTree("src/native"))
    inputs.files(fileTree(moonlightCoreSource.parentFile) {
        include("callbacks.c", "simplejni.c", "minisdl.c", "minisdl.h", "controller_*.h", "usb_ids.h")
    })
    // PyroWave's vendored codec and Android's framing and shaders (pyrowave_video.cpp)
    inputs.files(fileTree("../app/src/main/jni/pyrowave"), fileTree("../app/src/main/jni/pyrowave-renderer") {
        include("pyrowaveframing.*", "shaders_spv.h")
    })
    inputs.property("delosDebug", delosDebug)
    if (delosDebug.get()) {
        inputs.files(fileTree("../app/src/main/jni/xbox-transport") { include("*.c", "*.cpp", "*.h") })
        outputs.file(nativeLibraryDirectory.map { it.file("libdelos-xbox-transport.so") })
    }
    outputs.files(
        nativeLibraryDirectory.map { it.file("libdelos-sdl-controller.so") },
        nativeLibraryDirectory.map { it.file("libdelos-core-bridge.so") },
        nativeLibraryDirectory.map { it.file("libdelos-trailer.so") },
        nativeLibraryDirectory.map { it.file("libdelos-volume.so") },
        nativeLibraryDirectory.map { it.file("libdelos-hdr.so") },
        nativeLibraryDirectory.map { it.file("libdelos-core-fallback.so") },
    )
}
tasks.register("buildSdlController") { dependsOn(buildNativeAdapters) }

val sdlVideoSmoke = tasks.register<Exec>("sdlVideoSmoke") {
    dependsOn(buildNativeAdapters)
    environment("SDL_VIDEODRIVER", "dummy")
    commandLine(nativeBuildDirectory.get().file("delos-sdl-video-smoke").asFile.absolutePath)
}
tasks.named("test") { dependsOn(sdlVideoSmoke) }

// The surround layouts and the stereo fold (DELOS-STREAM/DELOS-android#176), no sound server. `-PsurroundSink=NAME -PsurroundSinkChannels=N`
// also plays a 5.1 and a 7.1 test signal into that (null) sink and checks each speaker's tone on its monitor.
val surroundSmoke = tasks.register<Exec>("surroundSmoke") {
    dependsOn(buildNativeAdapters)
    val program = nativeBuildDirectory.get().file("delos-surround-smoke").asFile
    onlyIf { program.isFile }
    val sink = providers.gradleProperty("surroundSink").orNull
    val sinkChannels = providers.gradleProperty("surroundSinkChannels").getOrElse("8")
    commandLine(listOf(program.absolutePath) + (if (sink != null) listOf("--sink", sink, "--sink-channels", sinkChannels) else emptyList()))
}
tasks.named("test") { dependsOn(surroundSmoke) }

// The sound output's waits and recovery (DELOS-STREAM/DELOS-linux#57) against a made-up sound server.
val audioOutputSmoke = tasks.register<Exec>("audioOutputSmoke") {
    dependsOn(buildNativeAdapters)
    val program = nativeBuildDirectory.get().file("delos-audio-output-smoke").asFile
    onlyIf { program.isFile }
    commandLine(program.absolutePath)
}
tasks.named("test") { dependsOn(audioOutputSmoke) }

// The HDR presenter's check (DELOS-STREAM/DELOS-linux#7): a P010 HDR10 test picture through its mapping and renderer without a window,
// skipped where there is no Vulkan device. `-PhdrSmokeWindow` also shows it in the stream window's HDR10 swapchain for two seconds
// (in a desktop or gamescope session); without it the tests never open a window.
val videoPlacementSmoke = tasks.register<Exec>("videoPlacementSmoke") {
    dependsOn(buildNativeAdapters)
    commandLine(nativeBuildDirectory.get().file("delos-video-placement-smoke").asFile.absolutePath)
}
tasks.named("test") { dependsOn(videoPlacementSmoke) }

// The bridge's limits for a stream request (stream_limits.h), without a host or a decoder.
val streamLimitsSmoke = tasks.register<Exec>("streamLimitsSmoke") {
    dependsOn(buildNativeAdapters)
    commandLine(nativeBuildDirectory.get().file("delos-stream-limits-smoke").asFile.absolutePath)
}
tasks.named("test") { dependsOn(streamLimitsSmoke) }

val hdrSmoke = tasks.register<Exec>("hdrSmoke") {
    dependsOn(buildNativeAdapters)
    val window = providers.gradleProperty("hdrSmokeWindow").isPresent
    val program = nativeBuildDirectory.get().file("delos-hdr-smoke").asFile
    // A test run without the native build (macOS, `-x buildNativeAdapters`) has no program to run
    onlyIf { program.isFile }
    commandLine(listOfNotNull(program.absolutePath, "--window".takeIf { window }))
    if (!window) doFirst { environment.remove("DISPLAY"); environment.remove("WAYLAND_DISPLAY") }
}
tasks.named("test") { dependsOn(hdrSmoke) }

val bundledNativeResources = tasks.register<Sync>("bundleLinuxNativeLibraries") {
    dependsOn(buildNativeAdapters)
    from(moonlightCoreLibrary)
    from(nativeLibraryDirectory) {
        include("libdelos-core-bridge.so", "libdelos-core-fallback.so", "libdelos-sdl-controller.so", "libdelos-trailer.so",
            "libdelos-volume.so", "libdelos-hdr.so")
        // A debug build before this one may have left it in the folder
        if (delosDebug.get()) include("libdelos-xbox-transport.so")
    }
    linuxNativeBundle?.let { bundle -> from(bundle.resolve("lib")) }
    into(layout.buildDirectory.dir("generated/nativeResources/native/linux-x86_64"))
}
tasks.processResources {
    dependsOn(bundledNativeResources)
    from(bundledNativeResources.map { it.destinationDir }) {
        into("native/linux-x86_64")
    }
}

tasks.withType<JavaExec>().configureEach {
    if (name != "run") return@configureEach
    dependsOn(buildNativeAdapters)
    systemProperty("delos.sdl.library", nativeLibraryDirectory.get().file("libdelos-sdl-controller.so").asFile.absolutePath)
    systemProperty("delos.core.library", nativeLibraryDirectory.get().file("libdelos-core-bridge.so").asFile.absolutePath)
    systemProperty("delos.trailer.library", nativeLibraryDirectory.get().file("libdelos-trailer.so").asFile.absolutePath)
    systemProperty("delos.volume.library", nativeLibraryDirectory.get().file("libdelos-volume.so").asFile.absolutePath)
    systemProperty("delos.hdr.library", nativeLibraryDirectory.get().file("libdelos-hdr.so").asFile.absolutePath)
}
tasks.withType<Test>().configureEach {
    dependsOn(buildNativeAdapters)
    systemProperty("delos.core.library", nativeLibraryDirectory.get().file("libdelos-core-bridge.so").asFile.absolutePath)
    systemProperty("delos.hdr.library", nativeLibraryDirectory.get().file("libdelos-hdr.so").asFile.absolutePath)
    // The HDR window's tests (HdrInterfacePacingTest) open a window: only with -PhdrSmokeWindow, as hdrSmoke's window part
    if (providers.gradleProperty("hdrSmokeWindow").isPresent) systemProperty("delos.hdrWindowTests", "1")
}
// The video pacing in a real window on the desktop (DELOS-STREAM/DELOS-linux#6): a synthetic clip, no host. Not part of `test`.
tasks.register<JavaExec>("windowPacingSmoke") {
    dependsOn(buildNativeAdapters, tasks.named("testClasses"))
    classpath = sourceSets.test.get().runtimeClasspath
    mainClass = "com.limelight.desktop.streaming.WindowPacingSmokeKt"
    args(providers.gradleProperty("smokeSeconds").getOrElse("10"), providers.gradleProperty("smokeDecoder").getOrElse("hardware"),
        providers.gradleProperty("smokeFps").getOrElse("90"), providers.gradleProperty("smokeJitterMs").getOrElse("0"),
        providers.gradleProperty("smokeAnimate").getOrElse("still"), providers.gradleProperty("smokeArrival").getOrElse("none"))
    systemProperty("delos.core.library", nativeLibraryDirectory.get().file("libdelos-core-bridge.so").asFile.absolutePath)
    providers.gradleProperty("smokeJvmArgs").orNull?.let { jvmArgs(it.split(' ')) }
}

compose.desktop {
    application {
        mainClass = "com.limelight.desktop.MainKt"
        // The runtime the package carries. A JDK 21 or older built with a dynamic libstdc++ (Ubuntu's, Arch's) gives jpackage's
        // launcher an abort at exit ("pure virtual method called", JDK-8348560; KDE shows a crash report): packages are made
        // with a JDK 22 or newer (DELOS_PACKAGING_JDK), the code still targets 17.
        providers.environmentVariable("DELOS_PACKAGING_JDK").orNull?.let { javaHome = it }
        // AWT's X display and lock, for the stream's keyboard grab (KeyboardGrab): internal to java.desktop
        jvmArgs += listOf("-Xmx768m", "--add-exports=java.desktop/sun.awt=ALL-UNNAMED", "--add-exports=java.desktop/sun.awt.X11=ALL-UNNAMED")
        nativeDistributions {
            targetFormats(TargetFormat.Deb)
            packageName = "delos-linux"
            packageVersion = appVersion
            description = "DELOS game streaming client"
            vendor = "DELOS team"
            licenseFile.set(project.file("../LICENSE"))
            // jdk.unsupported: Gson builds the stored profiles without constructors; java.logging: LimeLog. java.net.http, jdk.jsobject
            // and jdk.xml.dom: OpenJFX's web view (the PSN sign-in window, LinuxPsSignIn)
            modules("java.desktop", "java.xml", "java.logging", "jdk.unsupported", "java.net.http", "jdk.jsobject", "jdk.xml.dom")
            linux {
                iconFile.set(project.file("../app/src/main/res/mipmap-xxxhdpi/ic_launcher.png"))
            }
        }
    }
}

val linuxAppImage = layout.buildDirectory.dir("compose/binaries/main/app/delos-linux")
val releaseDirectoryName = "delos-linux-$appVersion-x86_64"
// A same-version remediation gets an isolated directory; never overwrite verified assets.
val previewArtifactDirectory = providers.gradleProperty("previewArtifactDirectory").orNull
previewArtifactDirectory?.let {
    require(it.matches(Regex("[A-Za-z0-9][A-Za-z0-9_-]*"))) { "Use one safe artifact directory name" }
}
val previewDistributions = "distributions" + (previewArtifactDirectory?.let { "/$it" } ?: "")
val linuxTarball = layout.buildDirectory.file("$previewDistributions/$releaseDirectoryName.tar.gz")
val prepareLinuxLauncher = tasks.register("prepareLinuxLauncher") {
    dependsOn("createDistributable")
    inputs.file("package/linux/delos-linux.sh")
    inputs.file("package/linux/delos-linux-diagnostics.sh")
    inputs.property("appVersion", appVersion)
    outputs.file(linuxAppImage.map { it.file("bin/delos-linux") })
    doLast {
        val appRoot = linuxAppImage.get().asFile
        val runtimeBin = appRoot.resolve("lib/runtime/bin")
        val javaSource = file("${System.getProperty("java.home")}/bin/java")
        check(javaSource.isFile) { "Build JDK java executable not found: $javaSource" }
        runtimeBin.mkdirs()
        javaSource.copyTo(runtimeBin.resolve("java"), overwrite = true)
        runtimeBin.resolve("java").setExecutable(true, false)
        appRoot.resolve("bin/delos-linux").apply {
            // The launcher names the version jpackage's own launcher would (jpackage.app-version)
            writeText(file("package/linux/delos-linux.sh").readText().replace("@APP_VERSION@", appVersion))
            setExecutable(true, false)
        }
        appRoot.resolve("delos-linux-diagnostics.sh").apply {
            writeBytes(file("package/linux/delos-linux-diagnostics.sh").readBytes())
            setExecutable(true, false)
        }
    }
}

/**
 * OpenJFX's natives beside its JARs in [appDir], where JavaFX loads them from (NativeLibLoader: the folder of its JAR), instead of a
 * copy it would unpack into ~/.openjfx/cache at the first sign-in; the JARs keep no second copy. JavaFX Media's are among them: WebKit
 * asks it what media it plays while a page loads, and crashes when it cannot load (LinuxPsSignIn checks it first). Its FFmpeg plugins
 * each need one FFmpeg version; the ones this system cannot load are skipped. Part of every distributable (createDistributable).
 */
fun unpackJavafxNatives(appDir: File) {
    val jars = appDir.listFiles { file -> file.name.startsWith("javafx-") && file.name.endsWith(".jar") }.orEmpty()
    check(jars.any { it.name.startsWith("javafx-web-") }) { "The distributable lacks OpenJFX's web view" }
    for (jar in jars) {
        val rewritten = ByteArrayOutputStream()
        ZipFile(jar).use { zip ->
            ZipOutputStream(rewritten).use { out ->
                for (entry in zip.entries().asSequence()) {
                    if (entry.name.endsWith(".so")) {
                        appDir.resolve(entry.name.substringAfterLast('/')).outputStream().use { zip.getInputStream(entry).copyTo(it) }
                        continue
                    }
                    out.putNextEntry(ZipEntry(entry.name).apply { time = entry.time })
                    zip.getInputStream(entry).use { it.copyTo(out) }
                    out.closeEntry()
                }
            }
        }
        jar.writeBytes(rewritten.toByteArray())
    }
    check(listOf("libjfxwebkit.so", "libglassgtk3.so", "libjfxmedia.so").all { appDir.resolve(it).isFile }) { "OpenJFX's natives were not unpacked" }
}
// Compose registers its packaging tasks after the build script has run; only a Linux build makes the Linux app image
if (System.getProperty("os.name") == "Linux") tasks.matching { it.name == "createDistributable" }.configureEach {
    doLast { unpackJavafxNatives(linuxAppImage.get().asFile.resolve("lib/app")) }
}

val packageLinuxTar = tasks.register<Tar>("packageLinuxTar") {
    dependsOn(prepareLinuxLauncher)
    mustRunAfter(tasks.test)
    doFirst { check(!linuxTarball.get().asFile.exists()) { "Preserve existing release archives; build a new version." } }
    from("../UPSTREAM_SYNC.md")
    inputs.property("executableFileMode", "0755-bin-runtime-installer")
    from(linuxAppImage)
    from("package/linux") {
        // The app-image already receives the executable diagnostic launcher in
        // prepareLinuxLauncher; do not add a second copy at the same archive path.
        exclude("delos-linux-diagnostics.sh")
        // The engine A/B's moving-source tools are for developers, not players
        exclude("benchmark/**")
        // Developer Python bytecode retains absolute co_filename build paths.
        exclude("**/__pycache__/**", "**/*.pyc", "**/*.pyo")
    }
    into(releaseDirectoryName)
    archiveFileName.set("$releaseDirectoryName.tar.gz")
    destinationDirectory.set(layout.buildDirectory.dir(previewDistributions))
    compression = Compression.GZIP
    isPreserveFileTimestamps = false
    isReproducibleFileOrder = true
    eachFile {
        if (name.endsWith(".sh") || path.startsWith("bin/") || path.contains("/bin/") ||
            name == "jspawnhelper" || name == "jexec") {
            permissions { unix("0755") }
        }
    }
}
tasks.register<Exec>("packagedRuntimeSmoke") {
    dependsOn(packageLinuxTar)
    commandLine("bash", "package/linux/smoke-packaged-runtime.sh", linuxTarball.get().asFile.absolutePath)
}
tasks.register("writeLinuxTarChecksum") {
    dependsOn(packageLinuxTar)
    inputs.file(linuxTarball)
    val checksumFile = layout.buildDirectory.file("$previewDistributions/$releaseDirectoryName.tar.gz.sha256")
    outputs.file(checksumFile)
    doLast {
        val archive = linuxTarball.get().asFile
        val digest = MessageDigest.getInstance("SHA-256").digest(archive.readBytes())
            .joinToString("") { "%02x".format(it) }
        checksumFile.get().asFile.apply {
            parentFile.mkdirs()
            writeText("$digest  ${archive.name}\n")
        }
    }
}
