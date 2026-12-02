// SPDX-License-Identifier: GPL-3.0-or-later
package org.delos.backend;

import java.nio.file.*;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.MessageDigest;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/** Standalone baseline adapter. Uses an owner-private, explicitly supplied legacy QSettings profile. */
public final class LegacyWorkerDriver implements Backend.Driver {
    public static final String SHA256 = "620fec44fbd6494318ac10f6365e539d057a019386e3167bfdb8e3226f796f27";
    private final Path executable, profile, logs;
    public LegacyWorkerDriver(Path executable, Path profile, Path logs) { this.executable=executable; this.profile=profile; this.logs=logs; }
    public Backend.Capabilities capabilities() { return Backend.legacyCapabilities(); }
    public static String digest(Path executable) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(executable)));
    }
    private static String setting(String text, String name) {
        return text.lines().filter(s -> s.startsWith(name+"=")).map(s -> s.substring(name.length()+1)).findFirst().orElse("");
    }
    public Backend.Running launch(Backend.Request request, AtomicBoolean cancelled) throws Exception {
        if (!digest(executable).equals(SHA256)) throw new IllegalArgumentException("Worker checksum mismatch");
        if (!Files.isRegularFile(profile, LinkOption.NOFOLLOW_LINKS) || Files.size(profile)>1024*1024)
            throw new IllegalArgumentException("Invalid private profile");
        var permissions=Files.getPosixFilePermissions(profile);
        if (permissions.stream().anyMatch(p -> p.name().startsWith("GROUP_") || p.name().startsWith("OTHERS_")))
            throw new IllegalArgumentException("Profile must be owner-private");
        String text=Files.readString(profile);
        if (!setting(text,"1\\apps\\size").equals("1") || !setting(text,"1\\apps\\1\\id").equals(""+request.appId()) ||
            !setting(text,"1\\apps\\1\\name").equals(request.appTitle()) || !setting(text,"1\\manualaddress").equals(request.host()) ||
            !setting(text,"1\\manualport").equals(""+request.port()))
            throw new IllegalArgumentException("Profile host/application mismatch; simple unescaped titles required by baseline CLI");
        Path root=Files.createTempDirectory("delos-backend-", PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rwx------")));
        try {
            Path config=Files.createDirectories(root.resolve("config/Moonlight Game Streaming Project"));
            Files.writeString(config.resolve("Moonlight.conf"),text, StandardOpenOption.CREATE_NEW);
            Files.setPosixFilePermissions(config.resolve("Moonlight.conf"), PosixFilePermissions.fromString("rw-------"));
            Files.createDirectories(logs);
            Path log=Files.createTempFile(logs,"worker-", ".log",PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")));
            var c=request.configuration();
            List<String> command=List.of(executable.toAbsolutePath().toString(),"stream",request.host(),request.appTitle(),
                "--resolution",c.width()+"x"+c.height(),"--fps",""+c.fps(),"--bitrate",""+c.bitrateKbps(),
                "--display-mode",c.fullscreen()?"fullscreen":"windowed","--video-codec",c.codec().equals("H264")?"H.264":"HEVC",
                "--video-decoder",c.softwareDecode()?"software":"auto","--audio-config",switch(c.audioChannels()) {case 6 -> "5.1-surround"; case 8 -> "7.1-surround"; default -> "stereo";},
                "--delos-worker","--vsync",c.pacing()?"--frame-pacing":"--no-frame-pacing","--no-hdr");
            ProcessBuilder builder=new ProcessBuilder(command).directory(root.toFile()).redirectErrorStream(true).redirectOutput(log.toFile());
            for (String dir:List.of("CONFIG","CACHE","DATA")) builder.environment().put("XDG_"+dir+"_HOME",root.resolve(dir.toLowerCase()).toString());
            if(cancelled.get()) throw new InterruptedException("Cancelled before launch");
            Process process=builder.start();
            return new Backend.Running() {
                public int waitFor() throws Exception { return process.waitFor(); }
                public Path logFile() { return log; }
                public String failureMessage() throws Exception { return WorkerLog.failure(log); }
                public void close() throws Exception {
                    try { if(process.isAlive()) { process.destroy(); if(!process.waitFor(2,TimeUnit.SECONDS)) {process.destroyForcibly(); process.waitFor();} } }
                    finally { delete(root); }
                }
            };
        } catch(Exception failure) { delete(root); throw failure; }
    }
    private static void delete(Path root) throws Exception { try(var paths=Files.walk(root)) { for(Path p:paths.sorted(Comparator.reverseOrder()).toList()) Files.deleteIfExists(p); } }
}
