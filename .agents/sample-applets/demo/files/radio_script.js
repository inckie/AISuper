var playerName = "radioMain";
var stationApiBase = "https://de1.api.radio-browser.info/json/stations/byname/";
var stationLimit = 20;
var currentStationName = "";
var defaultStationSvg = "data:image/svg+xml;base64,PHN2ZyB4bWxucz0iaHR0cDovL3d3dy53My5vcmcvMjAwMC9zdmciIHdpZHRoPSIyNCIgaGVpZ2h0PSIyNCIgdmlld0JveD0iMCAwIDI0IDI0IiBmaWxsPSJub25lIiBzdHJva2U9ImdyYXkiIHN0cm9rZS13aWR0aD0iMiIgc3Ryb2tlLWxpbmVjYXA9InJvdW5kIiBzdHJva2UtbGluZWpvaW49InJvdW5kIj48cmVjdCB4PSIyIiB5PSI4IiB3aWR0aD0iMjAiIGhlaWdodD0iMTAiIHJ4PSIyIj48L3JlY3Q+PHBhdGggZD0iTTEyIDEyaC4wMSI+PC9wYXRoPjxwYXRoIGQ9Ik0xNSAxMmguMDEiPjwvcGF0aD48cGF0aCBkPSJNMTggMTJoLjAxIj48L3BhdGg+PHBhdGggZD0iTT0gMTJoNCI+PC9wYXRoPjxwYXRoIGQ9Ik0xMiA0djQiPjwvcGF0aD48L3N2Zz4=";

function initialize() {
    audioSubscribe(playerName, "onAudioEvent");
    setValue("search_query", "nightwave");
    setValue("status_text", "Type a station name and press Find");
    setValue("stationList", []);
    setValue("playerPanel", []);
    setValue("search_spinner_visible", false);
}

async function findStations() {
    var query = getValue("search_query");
    setValue("status_text", "Searching for: " + query);
    setValue("search_spinner_visible", true);

    try {
        var result = await onlineRadioBrowser_search(stationApiBase, stationLimit, query);
        if (!result.ok) {
            setValue("status_text", result.error || "Search failed");
            setValue("stationList", []);
            setValue("search_spinner_visible", false);
            return;
        }

        var stations = result.stations;
        var widgets = [];

        for (var i = 0; i < stations.length; i = i + 1) {
            var s = stations[i];
            var imageUrl = s.favicon;
            if (!imageUrl || imageUrl === "") {
                imageUrl = defaultStationSvg;
            }

            var infoChildren = [
                { "type": "Text", "text": s.name, "maxLines": 1 }
            ];
            if (s.subtitle != "") {
                infoChildren.push({ "type": "Text", "text": s.subtitle, "classes": ["small_text"], "maxLines": 1 });
            }

            widgets.push({
                "type": "Row",
                "fillMaxWidth": true,
                "classes": ["echo_bubble"],
                "children": [
                    {
                        "type": "Image",
                        "url": imageUrl,
                        "description": s.name,
                        "height": 48
                    },
                    {
                        "type": "Column",
                        "weight": 1,
                        "children": infoChildren
                    },
                    {
                        "type": "Button",
                        "text": "Play",
                        "action": "playStation",
                        "actionArgs": [s.streamUrl, s.name, s.subtitle, imageUrl]
                    }
                ]
            });
        }

        setValue("stationList", widgets);
        setValue("status_text", "Found " + result.total + " stations");
        setValue("search_spinner_visible", false);
    } catch (e) {
        consoleError("findStations failed", e);
        setValue("status_text", "Search failed: " + e);
        setValue("stationList", []);
        setValue("search_spinner_visible", false);
    }
}

function playStation(url, name, subtitle, artworkUrl) {
    if (url == undefined || url == null || url == "") {
        setValue("status_text", "Invalid stream URL");
        return;
    }

    currentStationName = name || "Radio";
    var safeArtwork = (artworkUrl && artworkUrl.indexOf("http") === 0) ? artworkUrl : "";
    audioLoad(playerName, url, currentStationName, subtitle || "", safeArtwork);
    audioPlay(playerName);

    setValue("status_text", "Connecting to " + currentStationName + "…");
    setValue("playerPanel", [
        {
            "type": "AudioPlayer",
            "player": playerName,
            "title": currentStationName,
            "fillMaxWidth": true
        }
    ]);
}

function onAudioEvent(event) {
    if (event == undefined || event == null) {
        return;
    }

    var state = event.state;
    var label = event.title || currentStationName || "Radio";
    if (state === "error") {
        setValue("status_text", "Error: " + (event.error || "Playback failed"));
    } else if (state === "loading") {
        setValue("status_text", "Connecting to " + label + "…");
    } else if (state === "playing") {
        setValue("status_text", "Playing: " + label);
    } else if (state === "paused") {
        setValue("status_text", "Paused: " + label);
    } else if (state === "ready" || state === "idle") {
        setValue("status_text", "Stopped");
    }
}
