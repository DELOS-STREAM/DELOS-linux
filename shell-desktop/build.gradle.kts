// Compiles the Android sources that DELOS for Linux shares (shared-sources.txt) for the desktop, with Compose
// Multiplatform, and runs the shared JVM tests. Part of the Android gate: an Android change that breaks the desktop
// build fails here, not later in the Linux fork. Desktop twins of Android-only files go to src/main/kotlin.
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    kotlin("jvm") version "2.4.21"
    id("org.jetbrains.kotlin.plugin.compose") version "2.4.21"
    id("org.jetbrains.compose") version "1.12.2"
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
sourceSets.main {
    kotlin.srcDir(syncSharedSources.map { it.destinationDir })
    java.srcDir(syncSharedSources.map { it.destinationDir })
}
sourceSets.test { kotlin.srcDir(syncSharedTests.map { it.destinationDir }) }

dependencies {
    implementation(compose.desktop.currentOs)
    implementation("org.jetbrains.compose.foundation:foundation:1.12.2")
    implementation("org.jetbrains.compose.animation:animation:1.12.2")
    implementation("org.bouncycastle:bcprov-jdk18on:1.87")
    implementation("org.bouncycastle:bcpkix-jdk18on:1.87")
    implementation("com.squareup.okhttp3:okhttp:5.5.1")
    implementation("xmlpull:xmlpull:1.1.3.1")
    testImplementation(kotlin("test-junit"))
    testImplementation("junit:junit:4.13.2")
}
