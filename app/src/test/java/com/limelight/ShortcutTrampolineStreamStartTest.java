package com.limelight;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.robolectric.Shadows.shadowOf;

import android.app.ActivityOptions;
import android.app.Application;
import android.content.Intent;
import android.view.View;

import androidx.test.core.app.ApplicationProvider;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowActivity;

/**
 * A shortcut or {@code art://launch} link opens the stream the way a launch from Home does (DELOS-android #182): with the
 * scale-up that only fades the stream in over the launch scene, never with the system's default slide (no options).
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33, shadows = {com.limelight.shadows.ShadowMoonBridge.class, com.limelight.shadows.ShadowGameManager.class})
public class ShortcutTrampolineStreamStartTest {
    /** ActivityOptions' (hidden) key of the animation type a start carries. */
    private static final String ANIM_TYPE = "android:activity.animType";

    @Test
    public void theStreamOpensWithTheLaunchScenesEntranceNotTheSystemSlide() {
        Application app = ApplicationProvider.getApplicationContext();
        // A trampoline with a window to start from (this one names no valid PC, so it starts nothing itself)
        ShortcutTrampoline trampoline = Robolectric.buildActivity(ShortcutTrampoline.class,
                new Intent(app, ShortcutTrampoline.class).putExtra(ShortcutTrampoline.UUID_EXTRA, "not a PC")).create().get();
        ShadowActivity shadow = shadowOf(trampoline);
        while (shadow.getNextStartedActivity() != null) { /* drop anything the rejected input started */ }

        trampoline.startStream(new Intent(app, DelosStreamActivity.class));

        ShadowActivity.IntentForResult started = shadow.getNextStartedActivityForResult();
        assertNotNull(started);
        assertEquals(DelosStreamActivity.class.getName(), started.intent.getComponent().getClassName());
        assertNotNull("a start without options gets the system's slide", started.options);
        int scaleUp = ActivityOptions.makeScaleUpAnimation(new View(app), 0, 0, 1, 1).toBundle().getInt(ANIM_TYPE);
        assertNotEquals(0, scaleUp);
        assertEquals(scaleUp, started.options.getInt(ANIM_TYPE));
    }
}
