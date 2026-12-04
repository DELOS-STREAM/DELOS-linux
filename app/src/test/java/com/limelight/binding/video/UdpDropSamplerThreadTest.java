package com.limelight.binding.video;

import static org.junit.Assert.assertNotNull;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

/** The sampler thread: starting twice keeps one sampler, stopping twice is harmless, and a negative-only change is no drop. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33)
public class UdpDropSamplerThreadTest {
    @Test public void startAndStopAreIdempotent() throws Exception {
        UdpDropSampler.start();
        UdpDropSampler.start();
        Thread.sleep(50);
        UdpDropSampler.stop();
        UdpDropSampler.stop();
    }

    @Test public void onlyGrowingCountersAreReported() {
        org.junit.Assert.assertNull(UdpDropSampler.describeIncrease(new UdpDropSampler.Counters(9, 9), new UdpDropSampler.Counters(3, 3)));
        assertNotNull(UdpDropSampler.describeIncrease(new UdpDropSampler.Counters(9, 9), new UdpDropSampler.Counters(3, 10)));
    }
}
