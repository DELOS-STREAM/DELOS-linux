package com.limelight.diag

import com.limelight.shell.platform.Context
import com.limelight.BuildConfig
import com.limelight.shell.data.ProfileStore
import com.limelight.shell.settings.SettingsCatalog
import java.time.Instant
import java.time.ZoneId
import java.util.Locale

/** What the system says about itself for [DeviceInfo]: the device, the system, the chip, the GPU, the screen and the network kind. */
internal class SystemFacts(
    val manufacturer: String,
    val model: String,
    val device: String,
    val release: String,
    val sdk: Int,
    val securityPatch: String,
    val buildId: String,
    val soc: String,
    val abi: String,
    val gpu: String,
    val screen: String,
    val network: String,
    val system: String,
)

/**
 * Reads the facts of [DeviceInfo] from the system ([systemFacts]). Everything is read-only and needs no permission beyond
 * network state.
 */
object DeviceInfoCollector {
    fun collect(context: Context): DeviceInfo {
        val app = context.applicationContext
        val defaults = SettingsCatalog(app).all.filter { it.key in StreamSettingsSnapshot.KEYS }.associate { it.key to it.default }
        val facts = systemFacts(app)
        return DeviceInfo(
            delosVersion = BuildConfig.VERSION_NAME,
            buildType = BuildConfig.BUILD_TYPE,
            versionCode = BuildConfig.VERSION_CODE,
            manufacturer = facts.manufacturer,
            model = facts.model,
            device = facts.device,
            androidRelease = facts.release,
            sdk = facts.sdk,
            securityPatch = facts.securityPatch,
            buildId = facts.buildId,
            soc = facts.soc,
            abi = facts.abi,
            gpu = facts.gpu,
            screen = facts.screen,
            network = facts.network,
            locale = Locale.getDefault().toLanguageTag(),
            // Only the offset, which is what reading the log's times needs; the region would say where the user lives
            timeZone = "UTC" + ZoneId.systemDefault().rules.getOffset(Instant.now()).id.replace("Z", "+00:00"),
            settings = StreamSettingsSnapshot.read(ProfileStore.currentSettings(app).all, defaults),
            system = facts.system,
        )
    }
}
