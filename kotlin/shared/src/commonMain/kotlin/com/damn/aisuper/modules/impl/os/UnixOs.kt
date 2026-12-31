package com.damn.aisuper.modules.impl.os

/** macOS and Linux through the tools and files that come with them. */
internal abstract class UnixOs(private val isMac: Boolean) : OsPlatform {
    /** The output of a shell command, or null when it failed. */
    protected abstract fun run(command: String): String?

    override suspend fun battery(): OsBattery? =
        if (isMac) run("pmset -g batt")?.let(::parsePmset)
        else run("cat /sys/class/power_supply/BAT*/capacity /sys/class/power_supply/BAT*/status")?.let(::parsePowerSupply)

    override suspend fun locale(): String? =
        run(if (isMac) "defaults read -g AppleLocale" else "echo \"\${LC_ALL:-\${LC_MESSAGES:-\$LANG}}\"")

    override suspend fun isDarkTheme(): Boolean? =
        // The key AppleInterfaceStyle does not exist while the theme is light.
        if (isMac) run("defaults read -g AppleInterfaceStyle || echo Light")?.contains("Dark")
        else run("gsettings get org.gnome.desktop.interface color-scheme")?.contains("dark")

    override suspend fun network(): OsNetwork? =
        if (isMac) {
            // route fails when there is no default route. The names of Wi-Fi and Ethernet are both en*.
            val route = run("route -n get default 2>/dev/null || true")
            route?.let { if ("interface:" in it) OsNetwork(true, null) else OsNetwork(false, "none") }
        } else {
            run("cat /proc/net/route")?.let(::parseRoutes)
        }
}

internal fun parsePmset(output: String): OsBattery? {
    val level = Regex("(\\d+)%").find(output)?.groupValues?.get(1)?.toInt() ?: return null
    return OsBattery(level, charging = "'AC Power'" in output)
}

/** The capacities of all batteries, then their states. The first battery counts. */
internal fun parsePowerSupply(output: String): OsBattery? {
    val lines = output.lines().map { it.trim() }.filter { it.isNotEmpty() }
    val level = lines.firstNotNullOfOrNull { it.toIntOrNull() } ?: return null
    val state = lines.firstOrNull { it.toIntOrNull() == null }
    return OsBattery(level, charging = state?.takeIf { it != "Unknown" }?.let { it != "Discharging" })
}

/** Connected means that /proc/net/route has a default route. It lists IPv4 only. */
internal fun parseRoutes(output: String): OsNetwork {
    val device = output.lines().map { it.split('\t') }
        .firstOrNull { it.getOrNull(1) == "00000000" }?.first()
        ?: return OsNetwork(false, "none")
    return OsNetwork(true, networkType(device))
}

/** The kind of network by the name of its device on Linux, or in Java on Windows. */
internal fun networkType(device: String): String? = when {
    device.startsWith("wl") || device.startsWith("wireless") -> "wifi"
    device.startsWith("ww") -> "cellular"
    device.startsWith("e") -> "ethernet"
    else -> null
}
