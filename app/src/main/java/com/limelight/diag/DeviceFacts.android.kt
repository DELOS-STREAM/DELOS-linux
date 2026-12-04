package com.limelight.diag

import android.annotation.SuppressLint
import android.hardware.display.DisplayManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.provider.Settings
import android.view.Display
import com.limelight.preferences.GlPreferences
import com.limelight.shell.platform.Context
import java.util.Locale

/** The Android device's facts for [DeviceInfoCollector]. */
internal fun systemFacts(app: Context): SystemFacts = SystemFacts(
    manufacturer = Build.MANUFACTURER,
    model = Build.MODEL,
    device = Build.DEVICE,
    release = Build.VERSION.RELEASE,
    sdk = Build.VERSION.SDK_INT,
    securityPatch = Build.VERSION.SECURITY_PATCH.orEmpty(),
    buildId = Build.ID,
    soc = soc(),
    abi = Build.SUPPORTED_ABIS.firstOrNull().orEmpty(),
    gpu = GlPreferences.readPreferences(app).glRenderer.ifBlank { "unknown (no stream started yet)" },
    screen = screen(app),
    network = network(app),
    system = "Android",
)

private fun soc(): String {
    val name = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) "${Build.SOC_MANUFACTURER} ${Build.SOC_MODEL}".trim() else ""
    return name.ifBlank { Build.HARDWARE }
}

/** The default display's mode: size, refresh rate and density, as the stream sees it. */
private fun screen(context: Context): String {
    val display = (context.getSystemService(Context.DISPLAY_SERVICE) as DisplayManager).getDisplay(Display.DEFAULT_DISPLAY)
        ?: return "unknown"
    val mode = display.mode
    return String.format(Locale.ROOT, "%dx%d at %.1f Hz, %d dpi", mode.physicalWidth, mode.physicalHeight, mode.refreshRate,
        context.resources.displayMetrics.densityDpi)
}

/** The kind of the active network; never its name (the Wi-Fi name is personal data). */
private fun network(context: Context): String {
    val manager = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return "unknown"
    val capabilities = manager.getNetworkCapabilities(manager.activeNetwork ?: return "none") ?: return "none"
    return when {
        capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "Wi-Fi"
        capabilities.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "Ethernet"
        capabilities.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "Cellular"
        capabilities.hasTransport(NetworkCapabilities.TRANSPORT_VPN) -> "VPN"
        else -> "other"
    }
}

/**
 * The device's own identifiers and names that [ScrubContextCollector] must remove: the Android id and the device name. The
 * Android id is read only to be removed from reports (the scrubber replaces it), never stored or sent.
 */
@SuppressLint("HardwareIds")
internal fun systemScrubValues(app: Context): ScrubSystemValues = ScrubSystemValues(
    identifiers = listOfNotNull(Settings.Secure.getString(app.contentResolver, Settings.Secure.ANDROID_ID)),
    names = listOfNotNull(runCatching { Settings.Global.getString(app.contentResolver, Settings.Global.DEVICE_NAME) }.getOrNull()),
)
