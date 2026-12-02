// SPDX-License-Identifier: GPL-3.0-or-later
package org.delos.backend;
import java.nio.*;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.regex.Pattern;
public final class WorkerLog {
    private WorkerLog() {}
    public static String failure(Path log) throws Exception {
        try(var channel=FileChannel.open(log,StandardOpenOption.READ)) {
            long size=channel.size(); long offset=Math.max(0,size-1024*1024);
            var bytes=ByteBuffer.allocate((int)(size-offset)); channel.position(offset);
            while(bytes.hasRemaining() && channel.read(bytes)>0) {}
            bytes.flip(); var matches=Pattern.compile("DELOS_STREAM_ERROR:([^\\r\\n\"]+)").matcher(StandardCharsets.UTF_8.decode(bytes));
            // Do not expose worker text: it can contain host details or session URLs.
            return matches.find()?"Worker reported a streaming failure; inspect private diagnostics":null;
        }
    }
}
