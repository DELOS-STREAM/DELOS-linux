// SPDX-License-Identifier: GPL-3.0-or-later
package org.delos.backend;
import java.nio.file.*;
import java.util.*;
public final class Client {
    public static void main(String[] args) throws Exception {
        if(args.length==1 && args[0].equals("capabilities")) {
            System.out.println("{\"major\":1,\"engine\":\"pinned-legacy-worker\",\"codecs\":[\"H264\",\"HEVC\"],\"verifiedHardwareApis\":[],\"readiness\":false,\"statistics\":false,\"liveControls\":[],\"remoteQuit\":false}"); return;
        }
        if(args.length==2 && args[0].equals("verify-worker")) {String hash=LegacyWorkerDriver.digest(Path.of(args[1])); System.out.println(hash); if(!hash.equals(LegacyWorkerDriver.SHA256)) System.exit(1); return;}
        if(args.length==0 || !args[0].equals("stream")) {
            System.out.println("capabilities | verify-worker PATH | stream --worker PATH --profile PRIVATE_CONF --logs DIR --host HOST --app-id ID --title TITLE [--port 47989 --width 1920 --height 1080 --fps 60 --bitrate 20000 --codec H264]"); return;
        }
        Map<String,String> options=new HashMap<>();
        for(int i=1;i<args.length;i+=2) { if(i+1>=args.length || !args[i].startsWith("--") || options.put(args[i].substring(2),args[i+1])!=null) throw new IllegalArgumentException("Invalid options"); }
        var config=new Backend.Configuration(number(options,"width",1920),number(options,"height",1080),number(options,"fps",60),number(options,"bitrate",20000),options.getOrDefault("codec","H264"),false,true,true,2);
        var request=new Backend.Request(1,required(options,"host"),number(options,"port",47989),Integer.parseInt(required(options,"app-id")),required(options,"title"),config);
        try(var backend=new Backend(new LegacyWorkerDriver(Path.of(required(options,"worker")),Path.of(required(options,"profile")),Path.of(required(options,"logs"))))) {
            var session=backend.start(request);
            Thread hook=new Thread(() -> { session.close(); try {session.await();} catch(Exception ignored) {} });
            Runtime.getRuntime().addShutdownHook(hook);
            try {
                int emitted=0;
                do {
                    var events=session.events();
                    for(;emitted<events.size();emitted++) {
                        var event=events.get(emitted);
                        System.out.printf(Locale.ROOT,"{\"major\":1,\"sequence\":%d,\"monotonicNanos\":%d,\"state\":\"%s\",\"errorCode\":%s}%n",event.sequence(),event.monotonicNanos(),event.state(),event.error()==null?"null":"\""+event.error().code()+"\"");
                    }
                    if(session.isDone() && emitted==session.events().size()) break;
                    Thread.sleep(100);
                } while(true);
                var result=session.await();
                if(result.error()!=null) System.exit(1);
            } finally { Runtime.getRuntime().removeShutdownHook(hook); }
        }
    }
    private static String required(Map<String,String> options,String key) {return Objects.requireNonNull(options.get(key),"Missing --"+key);}
    private static int number(Map<String,String> options,String key,int value) {return Integer.parseInt(options.getOrDefault(key,""+value));}
}
