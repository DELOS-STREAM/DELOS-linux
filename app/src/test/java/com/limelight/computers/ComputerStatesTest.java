package com.limelight.computers;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import com.limelight.nvstream.http.ComputerDetails;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/** The network came or went: every PC gets its new state and the listener hears of it. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33)
public class ComputerStatesTest {
    /** The PC list holds its own lock while it starts or stops the polling, which needs the service's. */
    @Test
    public void theListenerMayWaitForAThreadThatNeedsTheListOfPcs() {
        ComputerManagerService service = Robolectric.buildService(ComputerManagerService.class).get();
        ComputerManagerService.ComputerManagerBinder binder = (ComputerManagerService.ComputerManagerBinder) service.onBind(null);
        ComputerDetails pc = new ComputerDetails();
        pc.uuid = "pc";
        pc.state = ComputerDetails.State.ONLINE;
        List<PollingTuple> tuples = ReflectionHelpers.getField(service, "pollingTuples");
        tuples.add(new PollingTuple(pc, null));
        AtomicBoolean free = new AtomicBoolean();
        ComputerManagerListener listener = details -> {
            CountDownLatch looked = new CountDownLatch(1);
            new Thread(() -> {
                binder.getComputer("pc");
                looked.countDown();
            }).start();
            try {
                free.set(looked.await(2, TimeUnit.SECONDS));
            } catch (InterruptedException e) {
                throw new AssertionError(e);
            }
        };
        ReflectionHelpers.setField(service, "listener", listener);
        service.setStateOfAll(ComputerDetails.State.OFFLINE);
        assertEquals(ComputerDetails.State.OFFLINE, pc.state);
        assertTrue("the two would wait for each other for good", free.get());
    }
}
