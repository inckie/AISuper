function initialize() {
    var themes = getAvailableThemes();
    var currentTheme = getCurrentTheme();

    var themeOptions = [];
    for (var t = 0; t < themes.length; t++) {
        var theme = themes[t];
        themeOptions.push({
            "value": theme.id,
            "label": theme.name
        });
    }

    setValue("themeOptions", themeOptions);
    setValue("themePicker", currentTheme);

    var frameworks = getAvailableFrameworks();
    var currentFramework = getCurrentFramework();

    var frameworkOptions = [];
    for (var f = 0; f < frameworks.length; f++) {
        var framework = frameworks[f];
        frameworkOptions.push({
            "value": framework.id,
            "label": framework.name
        });
    }

    setValue("frameworkOptions", frameworkOptions);
    setValue("frameworkPicker", currentFramework);

    var features = getFeatures();

    var widgets = [];
    for (var i = 0; i < features.length; i++) {
        var f = features[i];
        if (f.id === "menu") continue;

        var buttonText = f.name;

        widgets.push({
            "type": "Button",
            "text": buttonText,
            "action": "launch:" + f.id,
            "fillMaxWidth": true,
            "classes": ["menu_button"]
        });
    }

    setValue("menuButtons", widgets);
}

async function changeTheme(themeId) {
    if (themeId == undefined || themeId == null || themeId == "") {
        return;
    }

    var applied = await setCurrentTheme(themeId);
    if (applied) {
        setValue("themePicker", themeId);
    }
}

async function changeFramework(frameworkId) {
    if (frameworkId == undefined || frameworkId == null || frameworkId == "") {
        return;
    }

    var applied = await setCurrentFramework(frameworkId);
    if (applied) {
        setValue("frameworkPicker", frameworkId);
    }
}

