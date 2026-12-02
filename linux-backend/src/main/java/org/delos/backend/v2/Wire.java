// SPDX-License-Identifier: GPL-3.0-or-later
package org.delos.backend.v2;
import com.google.gson.*;
import com.google.gson.stream.*;
import java.io.*;
import java.nio.*;
import java.nio.channels.SocketChannel;
import java.nio.charset.*;
import java.util.*;
/** Bounded UTF-8 NDJSON. Gson token reader rejects duplicate keys before object construction. */
public final class Wire {
  public static final int MAX_BYTES = 65536;
  private Wire() {}
  public static JsonObject parse(byte[] bytes) throws IOException {
    if (bytes.length >= MAX_BYTES)
      throw new IOException("Frame limit");
    final String text;
    try {
      text = StandardCharsets.UTF_8.newDecoder()
                 .onMalformedInput(CodingErrorAction.REPORT)
                 .onUnmappableCharacter(CodingErrorAction.REPORT)
                 .decode(ByteBuffer.wrap(bytes))
                 .toString();
    } catch (CharacterCodingException e) {
      throw new IOException("Invalid UTF-8");
    }
    try {
      JsonReader reader = new JsonReader(new StringReader(text));
      reader.setStrictness(Strictness.STRICT);
      JsonElement value = read(reader, 0);
      if (reader.peek() != JsonToken.END_DOCUMENT || !value.isJsonObject())
        throw new IOException("Invalid envelope");
      return value.getAsJsonObject();
    } catch (IllegalStateException | NumberFormatException e) {
      throw new IOException("Invalid JSON", e);
    }
  }
  private static JsonElement read(JsonReader reader, int depth) throws IOException {
    if (depth > 16)
      throw new IOException("Depth limit");
    return switch (reader.peek()) {
      case BEGIN_OBJECT -> {
        reader.beginObject();
        JsonObject value = new JsonObject();
        Set<String> keys = new HashSet<>();
        while (reader.hasNext()) {
          String key = reader.nextName();
          if (!keys.add(key))
            throw new IOException("Duplicate key");
          value.add(key, read(reader, depth + 1));
        }
        reader.endObject();
        yield value;
      }
      case BEGIN_ARRAY -> {
        reader.beginArray();
        JsonArray value = new JsonArray();
        while (reader.hasNext()) value.add(read(reader, depth + 1));
        reader.endArray();
        yield value;
      }
      case STRING -> new JsonPrimitive(reader.nextString());
      case NUMBER -> {
        String number = reader.nextString();
        if (number.length() > 128)
          throw new IOException("Number limit");
        yield new JsonPrimitive(new java.math.BigDecimal(number));
      }
      case BOOLEAN -> new JsonPrimitive(reader.nextBoolean());
      case NULL -> {
        reader.nextNull();
        yield JsonNull.INSTANCE;
      }
      default -> throw new IOException("Invalid JSON token");
    };
  }
  public static JsonObject object(Object... pairs) {
    JsonObject value = new JsonObject();
    for (int i = 0; i < pairs.length; i += 2) {
      Object x = pairs[i + 1];
      value.add((String) pairs[i],
          x == null                        ? JsonNull.INSTANCE
              : x instanceof JsonElement j ? j
              : x instanceof Boolean b     ? new JsonPrimitive(b)
              : x instanceof Number n      ? new JsonPrimitive(n)
                                           : new JsonPrimitive(x.toString()));
    }
    return value;
  }
  public static String string(JsonObject object, String key) {
    JsonElement e = object.get(key);
    if (e == null || !e.isJsonPrimitive() || !e.getAsJsonPrimitive().isString())
      throw new IllegalArgumentException("Missing string field " + key);
    return e.getAsString();
  }
  public static final class Channel implements AutoCloseable {
    private final SocketChannel socket;
    private final java.nio.channels.Selector readable, writable;
    private final ByteBuffer input = ByteBuffer.allocate(4096);
    private final ByteArrayOutputStream line = new ByteArrayOutputStream();
    public Channel(SocketChannel socket) throws IOException {
      this.socket = socket;
      socket.configureBlocking(false);
      readable = java.nio.channels.Selector.open();
      writable = java.nio.channels.Selector.open();
      socket.register(readable, java.nio.channels.SelectionKey.OP_READ);
      socket.register(writable, java.nio.channels.SelectionKey.OP_WRITE);
      input.limit(0);
    }
    public JsonObject read(long timeoutMs) throws IOException {
      long end = System.nanoTime() + timeoutMs * 1000000L;
      while (System.nanoTime() < end) {
        while (input.hasRemaining()) {
          byte b = input.get();
          if (b == '\n') {
            byte[] bytes = line.toByteArray();
            line.reset();
            return parse(bytes);
          }
          line.write(b);
          if (line.size() >= MAX_BYTES)
            throw new IOException("Frame limit");
        }
        input.clear();
        int count = socket.read(input);
        input.flip();
        if (count < 0)
          throw new EOFException("Worker IPC closed");
        if (count == 0) {
          readable.select(Math.max(1, (end - System.nanoTime()) / 1000000L));
          readable.selectedKeys().clear();
        }
      }
      return null;
    }
    public synchronized void write(JsonObject value) throws IOException {
      byte[] bytes = (value + "\n").getBytes(StandardCharsets.UTF_8);
      if (bytes.length > MAX_BYTES)
        throw new IOException("Frame limit");
      ByteBuffer output = ByteBuffer.wrap(bytes);
      long end = System.nanoTime() + 1000000000L;
      while (output.hasRemaining()) {
        if (System.nanoTime() > end)
          throw new IOException("IPC writer stalled");
        if (socket.write(output) == 0) {
          writable.select(Math.max(1, (end - System.nanoTime()) / 1000000L));
          writable.selectedKeys().clear();
        }
      }
    }
    public void close() throws IOException {
      readable.wakeup();
      writable.wakeup();
      socket.close();
      readable.close();
      writable.close();
    }
  }
}
