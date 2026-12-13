package com.limelight.preferences;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class PearlNetTest {
    @Test
    public void aModelThisBuildNoLongerHasReadsAsTheDefault() {
        for (String stored : new String[]{null, "", "nacre-2", "gq1", "Nacre 1.2"})
            assertEquals(stored, PearlNet.DEFAULT, PearlNet.fromValue(stored));
        for (PearlNet net : PearlNet.values()) assertEquals(net, PearlNet.fromValue(net.value()));
    }

    @Test
    public void aRowPositionOutsideTheListKeepsTheNearestModel() {
        PearlNet[] all = PearlNet.values();
        assertEquals(all[0], PearlNet.fromIndex(-1));
        assertEquals(all[all.length - 1], PearlNet.fromIndex(all.length));
        for (PearlNet net : all) assertEquals(net, PearlNet.fromIndex(net.index()));
    }
}
