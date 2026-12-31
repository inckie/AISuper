async function initialize() {
    setValue("clipboardText", "Copied from the Widgets Demo");
    await refresh();
}

async function refresh() {
    // The module is optional in applet.json, so a runtime without it still opens this screen.
    if (typeof osGetBattery !== "function") {
        var missing = "This runtime has no OS module";
        setValue("battery", missing);
        setValue("locale", missing);
        setValue("deviceTheme", missing);
        setValue("network", missing);
        return;
    }

    var battery = await osGetBattery();
    setValue("battery", battery.success
        ? (battery.level === null ? "Unknown level" : battery.level + "%") + (battery.charging ? ", connected to power" : "")
        : battery.error);

    var locale = await osGetLocale();
    setValue("locale", locale.success
        ? locale.locale + " (language " + locale.language + ", region " + (locale.region || "not set") + ")"
        : locale.error);

    var theme = await osGetTheme();
    setValue("deviceTheme", theme.success ? theme.theme : theme.error);

    var network = await osGetNetwork();
    setValue("network", network.success
        ? (network.connected ? "Connected, type " + (network.type || "unknown") : "Not connected")
        : network.error);
}

async function copyText() {
    if (typeof osSetClipboard !== "function") {
        setValue("copyResult", "This runtime has no OS module");
        return;
    }
    var result = await osSetClipboard(getValue("clipboardText"));
    setValue("copyResult", result.success ? "Copied. Paste it in another app." : result.error);
}
