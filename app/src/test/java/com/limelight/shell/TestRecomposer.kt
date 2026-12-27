package com.limelight.shell

import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.runtime.Recomposer
import androidx.compose.runtime.snapshots.Snapshot
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.android.asCoroutineDispatcher
import kotlinx.coroutines.launch
import org.robolectric.Shadows.shadowOf
import java.time.Duration

/**
 * A recomposer on this test's own main looper. Compose's window recomposer keeps the looper of the first Robolectric test of the JVM, so in
 * every later one no state change is drawn and no animation runs. Give it to the content as its parent; [run] lets time pass.
 */
internal class TestRecomposer {
    private val clock = BroadcastFrameClock()
    private val context = Handler(Looper.getMainLooper()).asCoroutineDispatcher() + clock
    private var nanos = 0L
    val recomposer = Recomposer(context)

    init { CoroutineScope(context).launch { recomposer.runRecomposeAndApplyChanges() } }

    /** Lets [millis] pass in frames of 16 ms: state changes are composed, delays and animations go on; [frame] draws each. */
    fun run(millis: Int, frame: () -> Unit = {}) {
        repeat(millis / 16 + 1) {
            Snapshot.sendApplyNotifications()
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(16))
            nanos += 16_000_000
            clock.sendFrame(nanos)
            shadowOf(Looper.getMainLooper()).idle()
            frame()
        }
    }
}
