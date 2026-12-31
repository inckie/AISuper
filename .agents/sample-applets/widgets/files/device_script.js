async function initialize() {
    setValue("clipboardText", "Copied from the Widgets Demo");

    // The module is optional in applet.json, so a runtime without it still opens this screen.
    if (typeof osSubscribe !== "function") {
        var missing = "This runtime has no OS module";
        setValue("battery", missing);
        setValue("locale", missing);
        setValue("deviceTheme", missing);
        setValue("network", missing);
        return;
    }

    // Each function gets the current value now, and every change after that.
    await osSubscribe("battery", "onBattery");
    await osSubscribe("locale", "onLocale");
    await osSubscribe("theme", "onTheme");
    await osSubscribe("network", "onNetwork");
}

function onBattery(battery) {
    setValue("battery", battery.success
        ? (battery.level === null ? "Unknown level" : battery.level + "%") + (battery.charging ? ", connected to power" : "")
        : battery.error);
}

function onLocale(locale) {
    setValue("locale", locale.success
        ? locale.locale + " (language " + locale.language + ", region " + (locale.region || "not set") + ")"
        : locale.error);
}

function onTheme(theme) {
    setValue("deviceTheme", theme.success ? theme.theme : theme.error);
}

function onNetwork(network) {
    setValue("network", network.success
        ? (network.connected ? "Connected, type " + (network.type || "unknown") : "Not connected")
        : network.error);
}

async function refresh() {
    if (typeof osGetBattery !== "function") return;
    onBattery(await osGetBattery());
    onLocale(await osGetLocale());
    onTheme(await osGetTheme());
    onNetwork(await osGetNetwork());
}

async function copyText() {
    if (typeof osSetClipboard !== "function") {
        setValue("copyResult", "This runtime has no OS module");
        return;
    }
    var result = await osSetClipboard(getValue("clipboardText"));
    setValue("copyResult", result.success ? "Copied. Paste it in another app." : result.error);
}
