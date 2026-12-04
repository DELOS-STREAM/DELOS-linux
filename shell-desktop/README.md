# shell-desktop

Compiles the Android shell sources that DELOS for Linux shares (`shared-sources.txt`, relative to
`app/src/main/java`) for the desktop with Compose Multiplatform, and runs the shared JVM tests (`shared-tests.txt`).
`src/main/kotlin` holds the desktop twins of the Android-only files those sources need (stage, type, backdrop,
appearance). DELOS for Linux (`linux-desktop` in the Linux fork) builds from the same lists and twins.

Run it with the Android gate: `./gradlew -p shell-desktop test`. Plan: DELOS-STREAM/DELOS-linux#2.

To share more: `python3 shell-desktop/grow.py` tries every shell file without Android imports (and their pure JVM
tests), lets the compiler drop the ones that do not build yet, and adds the rest to the lists. Review the diff, then
run the gate.
