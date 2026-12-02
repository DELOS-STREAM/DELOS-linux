// SPDX-License-Identifier: GPL-3.0-or-later
package org.delos.backend.v2;
import java.nio.charset.StandardCharsets;
public final class WireTest {
  static int passed;
  static void reject(String text) throws Exception {
    try {
      Wire.parse(text.getBytes(StandardCharsets.UTF_8));
      throw new AssertionError("Accepted invalid JSON");
    } catch (java.io.IOException expected) {
      passed++;
    }
  }
  public static void main(String[] args) throws Exception {
    reject("{\"x\":1,\"x\":2}");
    reject("{\"x\":1,\"\\u0078\":2}");
    reject("{\"a\":{\"x\":1,\"x\":2}}");
    reject("{\"x\":NaN}");
    reject("{\"x\":Infinity}");
    reject("{}{}");
    reject("[]");
    reject("{\"x\":01}");
    reject("{\"x\":"
        + "[".repeat(17) + "0"
        + "]".repeat(17) + "}");
    reject("{\"x\":\""
        + "x".repeat(65536) + "\"}");
    try {
      Wire.parse(new byte[] {'{', '"', 'x', '"', ':', '"', (byte) 0xff, '"', '}'});
      throw new AssertionError();
    } catch (java.io.IOException expected) {
      passed++;
    }
    var large = Wire.parse("{\"counter\":\"9007199254740993\"}".getBytes(StandardCharsets.UTF_8));
    if (!Wire.string(large, "counter").equals("9007199254740993"))
      throw new AssertionError();
    passed++;
    var nested = Wire.parse("{\"a\":1,\"b\":{\"a\":2}}".getBytes(StandardCharsets.UTF_8));
    if (nested.size() != 2)
      throw new AssertionError();
    passed++;
    System.out.println("Wire tests: " + passed + ", failures: 0");
  }
}
