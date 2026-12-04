package com.limelight.utils

import com.limelight.diag.DiagLog
import com.limelight.shell.platform.Activity
import com.limelight.shell.platform.Context
import com.limelight.shell.platform.Handler
import com.limelight.shell.platform.Log
import com.limelight.shell.platform.Looper

/**
 * DELOS for Linux twin of app/src/main/java/com/limelight/utils/DelosToast.kt: every toast goes to the Delos host of the
 * window ([register]). DELOS for Linux has one window whose host lives as long as it does, so a host is started when it
 * registers; without one (before the window exists) the toast is only logged, as the desktop has no system toast.
 */
object DelosToast {
    const val SHORT = 0
    const val LONG = 1

    private val main = Handler(Looper.getMainLooper())
    private val routing = ToastRouting<Host>()

    /** The routing keeps hosts weakly (Android's lifecycle keeps them); here the window's registration does. */
    private val hosts = mutableListOf<Host>()

    @JvmStatic
    fun show(context: Context, text: CharSequence) = show(context, text, SHORT)

    @JvmStatic
    fun show(context: Context, text: Int) = show(context, text, SHORT)

    @JvmStatic
    fun show(context: Context, text: Int, duration: Int) = show(context, text, duration, ToastKind.INFO)

    @JvmStatic
    fun show(context: Context, text: CharSequence, duration: Int) = show(context, text, duration, ToastKind.INFO)

    /** [kind] picks the colour, word and icon of the toast (a toast says INFO unless its caller knows better). */
    @JvmStatic
    fun show(context: Context, text: Int, duration: Int, kind: ToastKind) {
        dispatch(context, duration, kind) { it.getText(text).toString() }
    }

    @JvmStatic
    fun show(context: Context, text: CharSequence, duration: Int, kind: ToastKind) {
        val message = text.toString()
        dispatch(context, duration, kind) { message }
    }

    private fun dispatch(context: Context, duration: Int, kind: ToastKind, message: (Context) -> String) {
        val deliver = Runnable {
            val host = routing.select { it.activity === context.applicationContext }
            val text = message(context)
            DiagLog.logToast(kind, text)
            if (host != null) host.show(text, toastDurationMs(duration), kind)
            else Log.i("DelosToast", text)
        }
        if (Looper.myLooper() == Looper.getMainLooper()) deliver.run() else main.post(deliver)
    }

    /** The window's host; it shows toasts until DELOS for Linux calls [unregister] when the window closes. */
    internal fun register(
        activity: Activity,
        show: (String, Long, ToastKind) -> Unit,
        onStart: () -> Unit = {},
        onStop: () -> Unit = {},
        onDestroy: () -> Unit = {},
    ) {
        val host = Host(activity.applicationContext, show, onStop, onDestroy)
        hosts += host
        routing.register(host)
        routing.start(host)
        routing.resume(host)
        onStart()
    }

    /** The window of [activity] closes: its host stops showing toasts. */
    internal fun unregister(activity: Activity) {
        hosts.filter { it.activity === activity.applicationContext }.forEach { host ->
            hosts -= host
            routing.stop(host)
            host.stopped()
            routing.remove(host)
            host.destroyed()
        }
    }

    private class Host(
        val activity: Context,
        val show: (String, Long, ToastKind) -> Unit,
        val stopped: () -> Unit,
        val destroyed: () -> Unit,
    )
}
