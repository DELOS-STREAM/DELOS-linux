// SPDX-License-Identifier: GPL-3.0-or-later
// Run with JDK 17 and the packaged lib/app/* classpath in a KDE graphical session.
// This opens only a temporary test window; it never starts discovery or gameplay.
import androidx.compose.ui.awt.ComposeWindow;
import com.limelight.desktop.LinuxWindowMode;
import com.sun.jna.Native;
import java.awt.Frame;
import java.awt.Rectangle;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import javax.swing.SwingUtilities;

public class FullscreenSmoke {
    private static ComposeWindow window;
    private static LinuxWindowMode mode;
    private static String xid;
    private static final java.util.concurrent.atomic.AtomicInteger returns = new java.util.concurrent.atomic.AtomicInteger();

    public static void main(String[] args) throws Exception {
        try {
            edt(() -> {
                window = new ComposeWindow();
                window.setTitle("DELOS fullscreen regression (temporary)");
                window.addWindowListener(new java.awt.event.WindowAdapter() {
                    public void windowDeiconified(java.awt.event.WindowEvent event) { returns.incrementAndGet(); }
                });
                window.setSize(800, 600);
                window.setLocationRelativeTo(null);
                window.setContent((scope, composer, changed) -> kotlin.Unit.INSTANCE);
                mode = new LinuxWindowMode(window, true);
                window.setVisible(true);
                window.toFront();
                window.requestFocus();
                xid = "0x" + Long.toHexString(Native.getWindowID(window));
                return null;
            });
            awaitState(true, "initial fullscreen after mapping");
            Rectangle monitor = edt(() -> window.getGraphicsConfiguration().getBounds());
            await(() -> nativeBounds().equals(monitor), "fullscreen covers the monitor");
            await(() -> property("_NET_FRAME_EXTENTS").matches("(?s).* = 0, 0, 0, 0\\s*"), "no fullscreen decorations");
            edt(() -> { mode.setFullscreen(false); return null; });
            awaitState(false, "leave fullscreen");
            await(() -> edt(() -> window.getWidth() == 800 && window.getHeight() == 600), "restore floating size");
            edt(() -> { mode.setFullscreen(true); return null; });
            awaitState(true, "enter fullscreen again");
            edt(() -> { mode.onExternalStreamVisibility(true); return null; });
            await(() -> edt(() -> (window.getExtendedState() & Frame.ICONIFIED) != 0), "shell minimized for worker");
            edt(() -> { mode.onExternalStreamVisibility(false); return null; });
            await(() -> restored(), "shell restored after worker");
            awaitState(true, "fullscreen restored after worker");
            edt(() -> { mode.setFullscreen(false); return null; });
            awaitState(false, "windowed preference");
            edt(() -> { mode.onExternalStreamVisibility(true); return null; });
            await(() -> edt(() -> (window.getExtendedState() & Frame.ICONIFIED) != 0), "windowed handoff");
            edt(() -> { mode.onExternalStreamVisibility(false); return null; });
            await(() -> restored(), "windowed return");
            awaitState(false, "windowed preference restored after worker");
            for (boolean fullscreen : new boolean[] {false, true}) {
                edt(() -> { mode.setFullscreen(fullscreen); return null; });
                awaitState(fullscreen, "mode before immediate worker failure");
                int expectedReturns = returns.get() + 1;
                edt(() -> {
                    if (args.length > 0 && args[0].equals("--reproduce-immediate-restore")) {
                        // Control: restoring before KWin acknowledges iconify loses
                        // the return request. The draft adapter waits for that event.
                        window.setExtendedState(window.getExtendedState() | Frame.ICONIFIED);
                        window.setExtendedState(window.getExtendedState() & ~Frame.ICONIFIED);
                    } else {
                        mode.onExternalStreamVisibility(true);
                        mode.onExternalStreamVisibility(false);
                    }
                    return null;
                });
                await(() -> returns.get() >= expectedReturns && restored(), "immediate worker failure return");
                awaitState(fullscreen, "mode after immediate worker failure");
            }
            System.out.println("PASS: KWin fullscreen, decorations, floating size and simulated worker return");
        } finally {
            edt(() -> {
                if (mode != null) mode.close();
                if (window != null) window.dispose();
                return null;
            });
        }
    }

    private static void awaitState(boolean enabled, String label) throws Exception {
        await(() -> property("_NET_WM_STATE").contains("_NET_WM_STATE_FULLSCREEN") == enabled, label);
    }

    private static boolean restored() throws Exception {
        return edt(() -> (window.getExtendedState() & Frame.ICONIFIED) == 0)
            && property("WM_STATE").contains("Normal")
            && !property("_NET_WM_STATE").contains("_NET_WM_STATE_HIDDEN");
    }

    private static String property(String name) throws Exception {
        return property(xid, name);
    }

    private static String property(String id, String name) throws Exception {
        Process process = new ProcessBuilder("xprop", "-id", id, name).redirectErrorStream(true).start();
        String output = new String(process.getInputStream().readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
        if (process.waitFor() != 0) throw new AssertionError(output);
        return output;
    }

    private static void await(Callable<Boolean> condition, String label) throws Exception {
        long deadline = System.nanoTime() + 5_000_000_000L;
        while (!condition.call()) {
            if (System.nanoTime() >= deadline) throw new AssertionError("Timed out: " + label
                + " showing=" + edt(() -> window.isShowing()) + " " + property("_NET_WM_STATE")
                + " " + property("WM_STATE") + " xid=" + xid
                + " extended=" + edt(() -> window.getExtendedState()) + " nativeBounds=" + nativeBounds());
            Thread.sleep(25); // Poll a compositor condition, never assert from elapsed time alone.
        }
        System.out.println("PASS: " + label);
    }

    private static Rectangle nativeBounds() {
        var x = com.sun.jna.platform.unix.X11.INSTANCE;
        var d = x.XOpenDisplay(null);
        try {
            var id = new com.sun.jna.platform.unix.X11.Window(Long.decode(xid));
            var a = new com.sun.jna.platform.unix.X11.XWindowAttributes();
            if (x.XGetWindowAttributes(d, id, a) == 0) throw new AssertionError("No X11 window");
            var px = new com.sun.jna.ptr.IntByReference();
            var py = new com.sun.jna.ptr.IntByReference();
            var child = new com.sun.jna.platform.unix.X11.WindowByReference();
            if (!x.XTranslateCoordinates(d, id, a.root, 0, 0, px, py, child)) throw new AssertionError("No root coordinates");
            return new Rectangle(px.getValue(), py.getValue(), a.width, a.height);
        } finally { x.XCloseDisplay(d); }
    }

    private static <T> T edt(Callable<T> action) throws Exception {
        FutureTask<T> task = new FutureTask<>(action);
        SwingUtilities.invokeAndWait(task);
        return task.get();
    }
}
