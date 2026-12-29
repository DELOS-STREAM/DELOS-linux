package com.limelight.xbox

/**
 * The fixed values of the Xbox streaming service, from the specification DELOS is written after (2026-12-27; its section numbers are in
 * brackets). The client id, the scopes, the declared identity and the control channel's access key are those of Microsoft's web client:
 * interoperability needs them, and they are the first thing to update when Microsoft changes the service.
 */
internal object XboxConstants {
    // Sign-in (2.1)
    const val CLIENT_ID = "1f907974-e22b-4810-a9de-d9647380c97e"
    const val SCOPE = "xboxlive.signin openid profile offline_access"
    const val TRANSFER_SCOPE = "service::http://Passport.NET/purpose::PURPOSE_XBOX_CLOUD_CONSOLE_TRANSFER_TOKEN"
    const val STREAMING_CLIENT = "XboxComBrowser"

    // Addresses (2.2, 4.1, 4.4)
    const val DEVICE_CODE_URL = "https://login.microsoftonline.com/consumers/oauth2/v2.0/devicecode"
    const val TOKEN_URL = "https://login.microsoftonline.com/consumers/oauth2/v2.0/token"
    const val USER_TOKEN_URL = "https://user.auth.xboxlive.com/user/authenticate"
    const val XSTS_URL = "https://xsts.auth.xboxlive.com/xsts/authorize"
    const val TRANSFER_TOKEN_URL = "https://login.live.com/oauth20_token.srf"
    const val DEVICE_LIST_URL = "https://xccs.xboxlive.com/lists/devices?queryCurrentDevice=false&includeStorageDevices=true"

    // The public catalogue (4.3), without an account: names, publisher and two pictures. The full set (RemoteHighSapphire0) takes 10 to 20 s
    // for 100 products or is given up, this one about 1 s (measured 2026-12-28)
    fun catalogUrl(market: String, locale: String, hydration: String) = "https://catalog.gamepass.com/v3/products?market=$market&language=$locale&hydration=$hydration"
    val CATALOG_HEADERS: Map<String, String> get() = mapOf("ms-cv" to "${java.util.UUID.randomUUID().toString().replace("-", "").take(22)}.0",
        "calling-app-name" to "Xbox Cloud Gaming Web", "calling-app-version" to "26.1.97")

    // Commands to a console (4.2)
    const val COMMANDS_URL = "https://xccs.xboxlive.com/commands"
    const val INSTALLED_URL = "https://xccs.xboxlive.com/lists/installedApps"
    val COMMAND_HEADERS = mapOf("x-xbl-contract-version" to "4", "skillplatform" to "RemoteManagement", "x-xbl-client-name" to "XboxApp",
        "x-xbl-client-type" to "UWA", "x-xbl-client-version" to "39.39.22001.0")

    /** The signed-in player's own profile (4.4). */
    const val PROFILE_URL = "https://profile.xboxlive.com/users/me/profile/settings?settings=GameDisplayPicRaw,Gamerscore,Gamertag,GameDisplayName"

    /** His own name for himself, asked for alone: Microsoft does not document this setting, and a refusal must not cost him the rest. */
    const val PROFILE_NAME_URL = "https://profile.xboxlive.com/users/me/profile/settings?settings=RealName"

    // Relying parties (2.2): the slash is part of the first, and missing from the second
    const val STREAMING_PARTY = "http://gssv.xboxlive.com/"
    const val WEB_PARTY = "http://xboxlive.com"
    /** The Store's, for the plan's play time (4.3). */
    const val STORE_PARTY = "http://mp.microsoft.com/"

    /** The key of the first message on the control channel (8.2). */
    const val CONTROL_ACCESS_KEY = "4BDB3609-C1F1-4195-9B37-FEFF45DA8B8E"
}

/**
 * The device DELOS declares to the service (3): [os] selects the service's quality tier and is sent in two places that must agree. The
 * owner's decision is [WINDOWS]; [ANDROID] exists for the comparison the first console test asks for (3.3).
 */
internal enum class XboxIdentity(val os: String, val bitsPerSecond: Int) {
    WINDOWS("windows", 20_000_000),
    ANDROID("android", 10_000_000);

    /** The value of the `X-MS-Device-Info` header (3.2). */
    val deviceInfo: String = json(
        "appInfo" to json("env" to json(
            "clientAppId" to "www.xbox.com", "clientAppType" to "browser", "clientAppVersion" to "26.1.97", "clientSdkVersion" to "10.3.7",
            "httpEnvironment" to "prod", "sdkInstallId" to "")),
        "dev" to json(
            "hw" to json("make" to "Microsoft", "model" to "unknown", "sdktype" to "web"),
            "os" to json("name" to os, "ver" to "22631.2715", "platform" to "desktop"),
            "displayInfo" to json(
                "dimensions" to json("widthInPixels" to 1920, "heightInPixels" to 1080),
                "pixelDensity" to json("dpiX" to 1, "dpiY" to 1)),
            "browser" to json("browserName" to "chrome", "browserVersion" to "143.0.0.0")),
    ).toString()
}
