package com.limelight.binding.input;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import org.junit.Test;

public class InputAgeTest {
    @Test public void aSecondOfMovesIsOneLine() {
        InputAge age = new InputAge();
        for (int i = 0; i < 100; i++) assertNull(age.line(5000 + i * 10 - i % 10, 5000 + i * 10));
        assertEquals("moves 101, age mean 4.5 ms, p95 9, max 9", age.line(6000, 6000));
        // The next second begins empty
        assertNull(age.line(6100, 6120));
        assertEquals("moves 2, age mean 10.0 ms, p95 0, max 20", age.line(7120, 7120));
    }
}
