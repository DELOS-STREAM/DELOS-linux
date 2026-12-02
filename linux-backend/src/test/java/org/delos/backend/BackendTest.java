// SPDX-License-Identifier: GPL-3.0-or-later
package org.delos.backend;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;

public final class BackendTest {
    static int passed;
    interface Check { void run() throws Exception; }
    static void test(String name, Check check) throws Exception { check.run(); passed++; System.out.println("PASS "+name); }
    static void require(boolean condition) { if(!condition) throw new AssertionError(); }
    static Backend.Request request(String codec) { return new Backend.Request(1,"fixture.invalid",47989,42,"Fixture",new Backend.Configuration(1920,1080,60,20000,codec,false,true,true,2)); }
    static final class Fake implements Backend.Driver {
        AtomicInteger closed=new AtomicInteger(); CountDownLatch launched=new CountDownLatch(1), release=new CountDownLatch(1);
        boolean failLaunch, failCleanup; int status; String diagnostic;
        public Backend.Capabilities capabilities(){return Backend.legacyCapabilities();}
        public Backend.Running launch(Backend.Request r, AtomicBoolean cancelled) throws Exception {
            if(failLaunch) throw new IllegalStateException("private-token-never-in-event");
            launched.countDown();
            return new Backend.Running() {
                public int waitFor() throws Exception {release.await(); return status;}
                public Path logFile(){return Path.of("fixture.log");}
                public String failureMessage(){return diagnostic;}
                public void close() throws Exception {closed.incrementAndGet(); if(failCleanup) throw new Exception("fixture");}
            };
        }
    }
    static Backend.Result await(Backend.Session session) throws Exception {return CompletableFuture.supplyAsync(() -> {try{return session.await();}catch(Exception e){throw new CompletionException(e);}}).get(3,TimeUnit.SECONDS);}
    public static void main(String[] args) throws Exception {
        test("normal lifecycle and ordered events",()->{Fake f=new Fake();try(Backend b=new Backend(f)){var s=b.start(request("H264"));s.awaitStarted();f.release.countDown();require(await(s).error()==null);require(s.events().stream().map(Backend.Event::state).toList().equals(List.of(Backend.State.VALIDATING,Backend.State.CONNECTING,Backend.State.STOPPING,Backend.State.ENDED)));for(int i=0;i<s.events().size();i++) require(s.events().get(i).sequence()==i+1);require(f.closed.get()==1);}});
        test("cancellation closes resources",()->{Fake f=new Fake();try(Backend b=new Backend(f)){var s=b.start(request("H264"));s.awaitStarted();s.close();s.close();require(await(s).cancelled());require(f.closed.get()==1);}});
        test("launch failure redacts details",()->{Fake f=new Fake();f.failLaunch=true;try(Backend b=new Backend(f)){var s=b.start(request("H264"));require(await(s).error().code()==Backend.Code.START_FAILED);require(!s.events().toString().contains("private-token"));}});
        test("nonzero worker exit",()->{Fake f=new Fake();f.status=7;f.release.countDown();try(Backend b=new Backend(f)){require(await(b.start(request("HEVC"))).error().code()==Backend.Code.WORKER_FAILED);}});
        test("error marker with zero exit",()->{Fake f=new Fake();f.diagnostic="fixture failure";f.release.countDown();try(Backend b=new Backend(f)){require(await(b.start(request("H264"))).error()!=null);}});
        test("cleanup failure surfaced",()->{Fake f=new Fake();f.failCleanup=true;f.release.countDown();try(Backend b=new Backend(f)){require(await(b.start(request("H264"))).error().code()==Backend.Code.CLEANUP_FAILED);}});
        test("unsupported codec rejected before launch",()->{Fake f=new Fake();try(Backend b=new Backend(f)){try{b.start(request("AV1"));throw new AssertionError();}catch(UnsupportedOperationException expected){}require(f.launched.getCount()==1);}});
        test("duplicate session rejected and restart allowed",()->{Fake f=new Fake();try(Backend b=new Backend(f)){var s=b.start(request("H264"));s.awaitStarted();try{b.start(request("H264"));throw new AssertionError();}catch(IllegalStateException expected){}s.close();await(s);f.release.countDown();require(await(b.start(request("H264"))).error()==null);}});
        test("unsupported controls and remote quit explicit",()->{try(Backend b=new Backend(new Fake())){require(b.liveControl("bitrate",100).code()==Backend.Code.UNSUPPORTED);try{b.quitRemoteApp(request("H264"));throw new AssertionError();}catch(UnsupportedOperationException expected){}}});
        test("backend shutdown cancels session",()->{Fake f=new Fake();Backend b=new Backend(f);var s=b.start(request("H264"));s.awaitStarted();b.close();require(await(s).cancelled());try{b.start(request("H264"));throw new AssertionError();}catch(IllegalStateException expected){}});
        test("cancel while driver launches owns late resource",()->{CountDownLatch gate=new CountDownLatch(1);AtomicInteger closed=new AtomicInteger();Backend.Driver d=new Backend.Driver(){public Backend.Capabilities capabilities(){return Backend.legacyCapabilities();}public Backend.Running launch(Backend.Request r,AtomicBoolean c){gate.countDown();while(!c.get())Thread.onSpinWait();Thread.interrupted();return new Backend.Running(){public int waitFor(){throw new AssertionError();}public Path logFile(){return null;}public void close(){closed.incrementAndGet();}};}};try(Backend b=new Backend(d)){var s=b.start(request("H264"));require(gate.await(2,TimeUnit.SECONDS));s.close();require(await(s).cancelled());require(closed.get()==1);}});
        test("invalid API and configuration",()->{try{new Backend.Request(2,"host",47989,42,"title",request("H264").configuration());throw new AssertionError();}catch(IllegalArgumentException expected){}try{new Backend.Configuration(0,1080,60,20000,"H264",false,true,true,2);throw new AssertionError();}catch(IllegalArgumentException expected){}});
        test("log tail recognises marker without exposing secrets",()->{Path log=Files.createTempFile("backend-log-test", ".log");try{Files.writeString(log,"x".repeat(1100000)+"DELOS_STREAM_ERROR:secret-session-url\n");require(WorkerLog.failure(log)!=null);require(!WorkerLog.failure(log).contains("secret"));}finally{Files.delete(log);}});
        test("worker digest rejects changed binary",()->{Path worker=Files.createTempFile("backend-worker-test", "");try{require(!LegacyWorkerDriver.digest(worker).equals(LegacyWorkerDriver.SHA256));}finally{Files.delete(worker);}});
        test("real child cancelled and reaped",()->{
            AtomicReference<Process> child=new AtomicReference<>();
            Backend.Driver d=new Backend.Driver(){
                public Backend.Capabilities capabilities(){return Backend.legacyCapabilities();}
                public Backend.Running launch(Backend.Request r,AtomicBoolean cancelled) throws Exception {
                    Process p=new ProcessBuilder("/usr/bin/sleep","30").start();child.set(p);
                    return new Backend.Running(){
                        public int waitFor() throws Exception{return p.waitFor();}
                        public Path logFile(){return null;}
                        public void close() throws Exception{p.destroy();if(!p.waitFor(1,TimeUnit.SECONDS)){p.destroyForcibly();p.waitFor();}}
                    };
                }
            };
            try(Backend b=new Backend(d)){var session=b.start(request("H264"));session.awaitStarted();session.close();require(await(session).cancelled());require(!child.get().isAlive());}
        });
        for(int phase=0;phase<3;phase++) {
            final int target=phase;
            test("LinkageError phase "+phase+" cannot report success",()->{
                Backend.Driver d=new Backend.Driver(){
                    public Backend.Capabilities capabilities(){return Backend.legacyCapabilities();}
                    public Backend.Running launch(Backend.Request r,AtomicBoolean c){
                        if(target==0)throw new LinkageError("private fixture");
                        return new Backend.Running(){public int waitFor(){if(target==1)throw new LinkageError("private fixture");return 0;}public Path logFile(){return null;}public void close(){if(target==2)throw new LinkageError("private fixture");}};
                    }
                };
                try(Backend b=new Backend(d)){require(await(b.start(request("H264"))).error()!=null);}
            });
        }
        System.out.println("Tests: "+passed+", failures: 0");
    }
}
