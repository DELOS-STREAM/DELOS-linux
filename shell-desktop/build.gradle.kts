// Compiles the Android sources that DELOS for Linux shares (shared-sources.txt) for the desktop, with Compose
// Multiplatform, and runs the shared JVM tests. Part of the Android gate: an Android change that breaks the desktop
// build fails here, not later in the Linux fork. Desktop twins of Android-only files go to src/main/kotlin.
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    kotlin("jvm") version "2.4.21"
    id("org.jetbrains.kotlin.plugin.compose") version "2.4.21"
    // 1.13.0 or newer (Skiko 0.156): 1.12.2 baked a ModulateAlpha layer's alpha into its recording and drew its child layers
    // at full opacity, so the shell's fades (the game overview's backdrop above all) did not fade (ModulateAlphaTest)
    id("org.jetbrains.compose") version "1.13.0"
}

kotlin { compilerOptions { jvmTarget.set(JvmTarget.JVM_17) } }
java { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }

fun listed(name: String) = file(name).readLines().map(String::trim).filter { it.isNotEmpty() && !it.startsWith("#") }

val syncSharedSources = tasks.register<Sync>("syncSharedSources") {
    from("../app/src/main/java") { include(listed("shared-sources.txt")) }
    into(layout.buildDirectory.dir("generated/shared"))
}
val syncSharedTests = tasks.register<Sync>("syncSharedTests") {
    from("../app/src/test/java") { include(listed("shared-tests.txt")) }
    into(layout.buildDirectory.dir("generated/shared-tests"))
}
// R and the text tables of all ten languages, generated from the Android string resources (gen_strings.py).
val generatedStrings = layout.buildDirectory.dir("generated/strings")
val generateStrings = tasks.register<Exec>("generateStrings") {
    inputs.dir("../app/src/main/res")
    inputs.file("gen_strings.py")
    outputs.dir(generatedStrings)
    commandLine("python3", "gen_strings.py", "--res", "../app/src/main/res", "--out", generatedStrings.get().asFile.path)
}
// com.limelight.BuildConfig for the desktop (gen_buildconfig.py): the app's version and Android's metadata settings.
val generatedBuildConfig = layout.buildDirectory.dir("generated/buildconfig")
val generateBuildConfig = tasks.register<Exec>("generateBuildConfig") {
    inputs.file("../app/build.gradle")
    inputs.file("gen_buildconfig.py")
    if (file("../local.properties").exists()) inputs.file("../local.properties")
    outputs.dir(generatedBuildConfig)
    commandLine("python3", "gen_buildconfig.py", "--app", "../app", "--local", "../local.properties", "--out", generatedBuildConfig.get().asFile.path)
}

// Android resources the desktop reads as /delos/... class-path resources: the UI sounds and the intro (res/raw), the
// settings catalogue (res/xml/preferences.xml) and the app's assets.
val syncAndroidResources = tasks.register<Sync>("syncAndroidResources") {
    into(layout.buildDirectory.dir("generated/android-resources/delos"))
    from("../app/src/main/res/raw") { include("*.wav"); into("raw") }
    from("../app/src/main/res/xml") { include("preferences.xml"); into("xml") }
    from("../app/src/main/assets") { into("assets") }
}
// Twins (src/main/kotlin and src/main/java) whose shared counterparts do not build for the desktop yet (pending-twins.txt).
sourceSets.main {
    kotlin.exclude(listed("pending-twins.txt"))
    java.exclude(listed("pending-twins.txt"))
}
sourceSets.main {
    resources.srcDir(syncAndroidResources.map { it.destinationDir.parentFile })
    kotlin.srcDir(generateBuildConfig.map { generatedBuildConfig.get() })
    kotlin.srcDir(generateStrings.map { generatedStrings.get().dir("kotlin") })
    resources.srcDir(generateStrings.map { generatedStrings.get().dir("resources") })
    kotlin.srcDir(syncSharedSources.map { it.destinationDir })
    java.srcDir(syncSharedSources.map { it.destinationDir })
}
sourceSets.test { kotlin.srcDir(syncSharedTests.map { it.destinationDir }) }
sourceSets.test { java.srcDir(syncSharedTests.map { it.destinationDir }) }
// The shared tests' fixtures (StreamQpTest, PsInternetRegistrationTest, XboxWavePictureTest), as class-path resources like on Android
val syncSharedTestResources = tasks.register<Sync>("syncSharedTestResources") {
    from("../app/src/test/resources") { include("streamqp/**", "ps-remote-play-internet-test-vectors.json", "xbox-wave-prototype.txt") }
    into(layout.buildDirectory.dir("generated/shared-test-resources"))
}
sourceSets.test { resources.srcDir(syncSharedTestResources.map { it.destinationDir }) }

dependencies {
    implementation(compose.desktop.currentOs)
    implementation("org.jetbrains.compose.foundation:foundation:1.13.0")
    implementation("org.jetbrains.compose.animation:animation:1.13.0")
    implementation("org.bouncycastle:bcprov-jdk18on:1.87")
    implementation("org.bouncycastle:bcpkix-jdk18on:1.87")
    implementation("com.squareup.okhttp3:okhttp:5.5.1")
    implementation("xmlpull:xmlpull:1.1.3.1")
    implementation("org.json:json:20250517")
    implementation("com.google.code.gson:gson:2.15.0")
    implementation("dev.chrisbanes.haze:haze-blur:2.2.0")
    implementation("dev.chrisbanes.haze:haze-glass:2.2.0")
    implementation("com.google.zxing:core:3.5.4")
    // mDNS discovery of hosts (JmDNSDiscoveryAgent), as in app/build.gradle.
    implementation("org.jmdns:jmdns:3.6.5")
    // The XmlPull parser Android ships in the platform (kXML 2), which NvHTTP and PairingManager read host replies with.
    implementation("net.sf.kxml:kxml2:2.3.0")
    testImplementation(kotlin("test-junit"))
    testImplementation("junit:junit:4.13.2")
}

// The shared tests grew out of the default 512 MB
tasks.withType<Test>().configureEach { maxHeapSize = "768m" }
