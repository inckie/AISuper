async function search(stationApiBase, stationLimit, query) {
    if (query == undefined || query == null || query == "") {
        return {
            "ok": false,
            "error": "Please enter station name",
            "stations": []
        };
    }

    var url = stationApiBase + encodeURIComponent(query) + "?limit=" + stationLimit;
    var body = await httpGet(url);

    if (body == undefined || body == null || body == "") {
        return {
            "ok": false,
            "error": "Empty response",
            "stations": []
        };
    }

    if (body.indexOf("Error:") == 0) {
        return {
            "ok": false,
            "error": body,
            "stations": []
        };
    }

    var stationsRaw = jsonParse(body);
    if (stationsRaw == undefined || stationsRaw == null) {
        return {
            "ok": false,
            "error": "Invalid response",
            "stations": []
        };
    }

    var httpsStations = [];
    var httpStations = [];
    for (var i = 0; i < stationsRaw.length; i = i + 1) {
        var s = stationsRaw[i];
        var name = trimStr(s.name);
        if (name == "") {
            name = "Unnamed station";
        }

        var resolvedUrl = trimStr(s.url_resolved);
        var rawUrl = trimStr(s.url);
        var streamUrl = resolvedUrl;
        if (streamUrl == "") {
            streamUrl = rawUrl;
        } else if (streamUrl.toLowerCase().indexOf("http://") == 0 && rawUrl.toLowerCase().indexOf("https://") == 0) {
            streamUrl = rawUrl;
        }

        if (streamUrl == "") {
            continue;
        }

        var isHttps = streamUrl.toLowerCase().indexOf("https://") == 0;
        var country = trimStr(s.country);
        var codec = trimStr(s.codec);
        var parts = [];
        if (country != "") parts.push(country);
        if (codec != "") parts.push(codec);
        if (!isHttps) parts.push("HTTP");
        var subtitle = parts.join(" • ");

        var station = {
            "name": name,
            "subtitle": subtitle,
            "streamUrl": streamUrl,
            "favicon": trimStr(s.favicon),
            "isHttps": isHttps
        };

        if (isHttps) {
            httpsStations.push(station);
        } else {
            httpStations.push(station);
        }
    }

    var stations = httpsStations.concat(httpStations);
    return {
        "ok": true,
        "stations": stations,
        "total": stations.length
    };
}

function trimStr(value) {
    if (value == undefined || value == null) return "";
    return ("" + value).replace(/^\s+|\s+$/g, "");
}

// Declare exported functions to the host runtime
registerExports("onlineRadioBrowser", ["search"]);
