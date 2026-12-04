import org.jetbrains.compose.desktop.application.dsl.TargetFormat
import org.gradle.api.tasks.bundling.Tar
import org.gradle.api.tasks.bundling.Compression
import java.security.MessageDigest

plugins {
    kotlin("jvm") version "2.4.21"
    id("org.jetbrains.kotlin.plugin.compose") version "2.4.21"
    id("org.jetbrains.compose") version "1.13.0"
}

group = "io.github.delosstream"
version = "1.3.3-linux-dev"

kotlin { jvmToolchain(17) }

// Compile the Android sources listed in ../shell-desktop/shared-sources.txt, the list the Android gate compiles for the
// desktop too. Copies are generated build outputs, never a second maintained implementation.
fun sharedList(name: String) = file("../shell-desktop/$name").readLines().map(String::trim)
    .filter { it.isNotEmpty() && !it.startsWith("#") }
val syncDelosSources = tasks.register<Sync>("syncDelosSources") {
    from("../app/src/main/java") { include(sharedList("shared-sources.txt")) }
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
    outputs.dir(generatedBuildConfig)
    commandLine("python3", "../shell-desktop/gen_buildconfig.py", "--app", "../app", "--local", "../local.properties",
        "--out", generatedBuildConfig.get().asFile.path)
}
kotlin.sourceSets.main { kotlin.srcDir(generateBuildConfig.map { generatedBuildConfig.get() }) }
// The UI sounds, the settings catalogue and the app's assets as /delos/... resources (as in shell-desktop).
val syncAndroidResources = tasks.register<Sync>("syncAndroidResources") {
    into(layout.buildDirectory.dir("generated/android-resources/delos"))
    from("../app/src/main/res/raw") { include("*.wav"); into("raw") }
    from("../app/src/main/res/xml") { include("preferences.xml"); into("xml") }
    from("../app/src/main/assets") { into("assets") }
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

val syncDelosTests = tasks.register<Sync>("syncDelosTests") {
    from("../app/src/test/java") { include(sharedList("shared-tests.txt")) }
    into(layout.buildDirectory.dir("generated/delosTests"))
}
kotlin.sourceSets.test { kotlin.srcDir(syncDelosTests.map { it.destinationDir }) }
tasks.named("compileTestKotlin") { dependsOn(syncDelosTests) }

dependencies {
    implementation(compose.desktop.currentOs)
    implementation("org.jetbrains.compose.foundation:foundation:1.13.0")
    implementation("org.jetbrains.compose.animation:animation:1.13.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-swing:1.11.0")
    implementation("dev.chrisbanes.haze:haze-blur:2.1.0")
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
    testImplementation(kotlin("test-junit"))
    testImplementation("junit:junit:4.13.2")
}

tasks.processResources {
    from("../app/src/main/res/mipmap-xxxhdpi/ic_launcher.png") { rename { "delos-icon.png" } }
    from("../app/src/main/res/font") { into("fonts") }
    from("../app/src/main/res/values/strings.xml") { into("delos") }
    from("../app/src/main/res/values/strings_firstrun.xml") { into("delos") }
    from("../app/src/main/res/values/strings_devices.xml") { into("delos") }
    from("../app/src/main/res/values/strings_settings_help.xml") { into("delos") }
    from("../LICENSE") { into("licenses/delos") }
    from("../app/src/main/assets/licenses") { into("licenses/upstream") }
    from("../app/src/main/assets/avatars") { into("avatars") }
    from("../app/src/main/assets/artwork") { into("artwork") }
    from("../third_party") {
        include("**/*LICENSE*", "**/*OFL*", "**/*NOTICE*")
        into("licenses/third_party")
    }
    from("native/moonlight-qt/LICENSE") { into("licenses/upstream/moonlight-qt-6.2.0") }
    from("native/moonlight-qt-delos-worker.patch") { into("licenses/upstream/moonlight-qt-6.2.0") }
    from("native/MOONLIGHT_WORKER_SOURCE.md") { into("licenses/upstream/moonlight-qt-6.2.0") }
    from("package/linux/JNA_NOTICE.txt") { into("licenses/jna") }
}

tasks.test {
    maxHeapSize = "768m"
    maxParallelForks = 1
    systemProperty("java.awt.headless", "true")
    testLogging { events("failed", "skipped"); exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL }
}

val nativeBuildDirectory = layout.buildDirectory.dir("native-build")
val nativeLibraryDirectory = layout.buildDirectory.dir("native")
val moonlightWorkerBinary = nativeLibraryDirectory.map { it.file("delos-stream-worker") }
val verifyPinnedPreview27Worker = tasks.register("verifyPinnedPreview27Worker") {
    val worker = moonlightWorkerBinary.get().asFile
    inputs.file(worker)
    doLast {
        val digest = MessageDigest.getInstance("SHA-256").digest(worker.readBytes())
            .joinToString("") { "%02x".format(it) }
        check(digest == "620fec44fbd6494318ac10f6365e539d057a019386e3167bfdb8e3226f796f27") {
            "Linux previews must reuse the verified Preview 26 Moonlight worker unchanged; got SHA-256 $digest"
        }
        logger.lifecycle("Verified unchanged Preview 26 Moonlight worker SHA-256: $digest")
    }
}
val buildMoonlightQtWorker = tasks.register<Exec>("buildMoonlightQtWorker") {
    doFirst {
        check(providers.gradleProperty("approvedWorkerRebuild").orNull == "true") {
            "Rebuilding the verified worker requires explicit maintainer approval; reuse build/native/delos-stream-worker."
        }
    }
    workingDir(projectDir)
    commandLine(
        "bash", "native/build-moonlight-worker.sh",
        file("native/moonlight-qt").absolutePath,
        file("native/moonlight-qt-delos-worker.patch").absolutePath,
        layout.buildDirectory.dir("native-build/moonlight-worker").get().asFile.absolutePath,
        moonlightWorkerBinary.get().asFile.absolutePath,
    )
    inputs.files(fileTree("native/moonlight-qt") {
        exclude(".git/**", "**/.git/**")
    })
    inputs.file(file("native/moonlight-qt-delos-worker.patch"))
    outputs.file(moonlightWorkerBinary)
}
val moonlightCoreSource = file("../app/src/main/jni/moonlight-core/moonlight-common-c")
val moonlightCoreBuild = file("../build-linux/core")
val moonlightCoreLibrary = file("../build-linux/core/libmoonlight-common-c.so")
val configureMoonlightCore = tasks.register<Exec>("configureMoonlightCore") {
    workingDir(projectDir)
    commandLine("cmake", "-S", moonlightCoreSource.absolutePath, "-B", moonlightCoreBuild.absolutePath,
        "-DCMAKE_BUILD_TYPE=Release", "-DCMAKE_BUILD_RPATH=\$ORIGIN", "-DCMAKE_INSTALL_RPATH=\$ORIGIN")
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
val configureSdlController = tasks.register<Exec>("configureSdlController") {
    dependsOn(buildMoonlightCore)
    workingDir(projectDir)
    commandLine("cmake", "-S", "src/native", "-B", nativeBuildDirectory.get().asFile.absolutePath,
        "-DCMAKE_LIBRARY_OUTPUT_DIRECTORY=${nativeLibraryDirectory.get().asFile.absolutePath}")
}
val buildNativeAdapters = tasks.register<Exec>("buildNativeAdapters") {
    dependsOn(configureSdlController)
    workingDir(projectDir)
    commandLine("cmake", "--build", nativeBuildDirectory.get().asFile.absolutePath, "--parallel", "2")
    inputs.files(fileTree("src/native"))
    inputs.files(fileTree(moonlightCoreSource.parentFile) {
        include("callbacks.c", "simplejni.c", "minisdl.c", "minisdl.h", "controller_*.h", "usb_ids.h")
    })
    outputs.files(
        nativeLibraryDirectory.map { it.file("libdelos-sdl-controller.so") },
        nativeLibraryDirectory.map { it.file("libdelos-core-bridge.so") },
        nativeLibraryDirectory.map { it.file("libdelos-trailer.so") },
    )
}
tasks.register("buildSdlController") { dependsOn(buildNativeAdapters) }

val sdlVideoSmoke = tasks.register<Exec>("sdlVideoSmoke") {
    dependsOn(buildNativeAdapters)
    environment("SDL_VIDEODRIVER", "dummy")
    commandLine(nativeBuildDirectory.get().file("delos-sdl-video-smoke").asFile.absolutePath)
}
tasks.named("test") { dependsOn(sdlVideoSmoke) }

val bundledNativeResources = tasks.register<Sync>("bundleLinuxNativeLibraries") {
    dependsOn(buildNativeAdapters, verifyPinnedPreview27Worker)
    from(moonlightCoreLibrary)
    from(nativeLibraryDirectory) {
        include("libdelos-core-bridge.so", "libdelos-sdl-controller.so", "libdelos-trailer.so")
    }
    from(moonlightWorkerBinary)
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
    dependsOn(buildNativeAdapters, verifyPinnedPreview27Worker)
    systemProperty("delos.sdl.library", nativeLibraryDirectory.get().file("libdelos-sdl-controller.so").asFile.absolutePath)
    systemProperty("delos.core.library", nativeLibraryDirectory.get().file("libdelos-core-bridge.so").asFile.absolutePath)
    systemProperty("delos.trailer.library", nativeLibraryDirectory.get().file("libdelos-trailer.so").asFile.absolutePath)
}
tasks.withType<Test>().configureEach {
    dependsOn(buildNativeAdapters)
    systemProperty("delos.core.library", nativeLibraryDirectory.get().file("libdelos-core-bridge.so").asFile.absolutePath)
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
        jvmArgs += listOf("-Xmx768m")
        nativeDistributions {
            targetFormats(TargetFormat.Deb)
            packageName = "delos-linux-preview"
            packageVersion = "1.6.3"
            description = "DELOS native Linux port — development preview"
            vendor = "DELOS contributors"
            licenseFile.set(project.file("../LICENSE"))
            // jdk.unsupported: Gson builds the stored profiles without constructors; java.logging: LimeLog
            modules("java.desktop", "java.xml", "java.logging", "jdk.unsupported")
            linux {
                iconFile.set(project.file("../app/src/main/res/mipmap-xxxhdpi/ic_launcher.png"))
            }
        }
    }
}

val linuxAppImage = layout.buildDirectory.dir("compose/binaries/main/app/delos-linux-preview")
val previewVersion = "32"
val previewDirectoryName = "delos-linux-1.3.3-preview-$previewVersion-x86_64"
val linuxTarball = layout.buildDirectory.file("distributions/$previewDirectoryName.tar.gz")
val moonlightWorkerSourceArchiveName = "moonlight-qt-v6.2.0-delos-worker-source-preview-$previewVersion.tar.gz"
val moonlightWorkerSourceArchive = layout.buildDirectory.file("distributions/$moonlightWorkerSourceArchiveName")
val packageMoonlightWorkerSource = tasks.register<Tar>("packageMoonlightWorkerSource") {
    from("native/moonlight-qt") {
        exclude(".git/**", "**/.git/**")
        into("moonlight-qt")
    }
    from("native/moonlight-qt-delos-worker.patch") { into("patches") }
    from("native/MOONLIGHT_WORKER_SOURCE.md") { into("patches") }
    archiveFileName.set(moonlightWorkerSourceArchiveName)
    destinationDirectory.set(layout.buildDirectory.dir("distributions"))
    compression = Compression.GZIP
    isPreserveFileTimestamps = false
    isReproducibleFileOrder = true
}
val prepareLinuxLauncher = tasks.register("prepareLinuxLauncher") {
    dependsOn("createDistributable")
    inputs.file("package/linux/delos-linux-preview.sh")
    inputs.file("package/linux/delos-linux-diagnostics.sh")
    outputs.file(linuxAppImage.map { it.file("bin/delos-linux-preview") })
    doLast {
        val appRoot = linuxAppImage.get().asFile
        val runtimeBin = appRoot.resolve("lib/runtime/bin")
        val javaSource = file("${System.getProperty("java.home")}/bin/java")
        check(javaSource.isFile) { "Build JDK java executable not found: $javaSource" }
        runtimeBin.mkdirs()
        javaSource.copyTo(runtimeBin.resolve("java"), overwrite = true)
        runtimeBin.resolve("java").setExecutable(true, false)
        appRoot.resolve("bin/delos-linux-preview").apply {
            writeBytes(file("package/linux/delos-linux-preview.sh").readBytes())
            setExecutable(true, false)
        }
        appRoot.resolve("delos-linux-diagnostics.sh").apply {
            writeBytes(file("package/linux/delos-linux-diagnostics.sh").readBytes())
            setExecutable(true, false)
        }
    }
}
val packageLinuxTar = tasks.register<Tar>("packageLinuxTar") {
    dependsOn(prepareLinuxLauncher)
    mustRunAfter(tasks.test)
    doFirst { check(!linuxTarball.get().asFile.exists()) { "Preserve existing preview archives; choose a new preview version." } }
    from("../UPSTREAM_SYNC.md")
    inputs.property("executableFileMode", "0755-bin-runtime-installer")
    from(linuxAppImage)
    from("package/linux") {
        // The app-image already receives the executable diagnostic launcher in
        // prepareLinuxLauncher; do not add a second copy at the same archive path.
        exclude("delos-linux-diagnostics.sh")
        // The engine A/B's moving-source tools are for developers, not players
        exclude("benchmark/**")
    }
    into(previewDirectoryName)
    archiveFileName.set("$previewDirectoryName.tar.gz")
    destinationDirectory.set(layout.buildDirectory.dir("distributions"))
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
    dependsOn(packageLinuxTar, packageMoonlightWorkerSource)
    inputs.file(linuxTarball)
    inputs.file(moonlightWorkerSourceArchive)
    val checksumFile = layout.buildDirectory.file("distributions/$previewDirectoryName.tar.gz.sha256")
    val sourceChecksumFile = layout.buildDirectory.file("distributions/$moonlightWorkerSourceArchiveName.sha256")
    outputs.file(checksumFile)
    outputs.file(sourceChecksumFile)
    doLast {
        listOf(linuxTarball.get().asFile to checksumFile.get().asFile,
            moonlightWorkerSourceArchive.get().asFile to sourceChecksumFile.get().asFile).forEach { (archive, checksum) ->
            val digest = MessageDigest.getInstance("SHA-256").digest(archive.readBytes())
                .joinToString("") { "%02x".format(it) }
            checksum.apply {
                parentFile.mkdirs()
                writeText("$digest  ${archive.name}\n")
            }
        }
    }
}
