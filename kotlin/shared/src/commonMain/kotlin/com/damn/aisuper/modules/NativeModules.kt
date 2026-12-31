package com.damn.aisuper.modules

import com.damn.aisuper.rpc.MethodDescriptor
import com.damn.aisuper.rpc.ParamDescriptor
import com.damn.aisuper.rpc.Sensitivity
import com.damn.aisuper.toolbox.ParameterType
import com.damn.aisuper.toolbox.ParameterType.ARRAY
import com.damn.aisuper.toolbox.ParameterType.INTEGER
import com.damn.aisuper.toolbox.ParameterType.OBJECT
import com.damn.aisuper.toolbox.ParameterType.STRING
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * What the functions of the native modules do, also of those that this platform does not have.
 *
 * @wk-id native-module-catalogue
 * @wk-tags kotlin, modules, permissions, rpc
 * @wk-categories native-modules-skill
 *
 * The permission screens, `rpc_discover` and the AI tools show it, and the permission check reads it.
 * The JavaScript cores use a copy, `packages/rpc-core-ts/src/nativeModules.ts`; `NativeModulesCopyTest` writes and checks it.
 * See [[applet-permissions]].
 */
object NativeModules {
    const val NETWORK = "network"
    const val LOCATION = "location"
    const val CALENDAR = "calendar"
    const val HEALTH = "health"

    /** By permission; completes "The applet wants to …". */
    val permissionLabels = mapOf(
        NETWORK to "connect to the internet",
        LOCATION to "use your location",
        CALENDAR to "read your calendar",
        HEALTH to "read your health data"
    )

    private val headers = optional("headers", OBJECT, "HTTP headers by name")
    private val player = param("player", STRING, "Name of the player")
    private val osValue = param("value", STRING, "What to watch", enumValues = listOf("battery", "locale", "theme", "network"))
    private val times = arrayOf(
        param("startMs", INTEGER, "Start, in epoch milliseconds"),
        param("endMs", INTEGER, "End, in epoch milliseconds")
    )
    private val limit = optional("limit", INTEGER, "Most records to return")
    private val groupUnit = optional("groupUnit", STRING, "Size of a bucket", enumValues = listOf("hourly", "daily"))

    /** Functions by module type. */
    val methods: Map<String, List<MethodDescriptor>> = mapOf(
        "http" to listOf(
            network("httpGet", "Loads a URL", param("url", STRING, "Address"), headers, returns = "The body as text"),
            network(
                "httpPost", "Sends a body to a URL", param("url", STRING, "Address"),
                optional("body", STRING, "Text to send"), headers, returns = "The body of the answer as text"
            ),
            network(
                "httpRequestRaw", "Sends an HTTP request", param("method", STRING, "GET, POST, PUT and so on"),
                param("url", STRING, "Address"), optional("body", STRING, "Text to send"), headers,
                returns = "JSON text with status, headers and body"
            )
        ),
        "mcpHttp" to listOf(
            read("mcpServerInfo", "Name, address and allowed groups of the MCP server"),
            network("mcpListTools", "Lists the tools of the MCP server", optional("group", STRING, "Only this group"), readOnly = true),
            network(
                "mcpCall", "Calls a tool of the MCP server", param("group", STRING, "Group of the tool"),
                param("tool", STRING, "Name of the tool"), optional("args", OBJECT, "Arguments of the tool")
            )
        ),
        "geolocation" to listOf(
            private(LOCATION, "geoRequestPermission", "Asks for access to the location", returns = "true when it is allowed"),
            private(LOCATION, "geoGetCurrent", "Gets the current location", returns = "success, latitude, longitude, source and error")
        ),
        "calendar" to listOf(
            private(CALENDAR, "calRequestPermission", "Asks for access to the calendar", returns = "true when it is allowed"),
            private(CALENDAR, "calGetAccounts", "Lists the calendar accounts", returns = "success, accounts and error"),
            private(
                CALENDAR, "calGetEvents", "Lists the events in a period",
                optional("startMs", INTEGER, "Start, in epoch milliseconds; today when left out"),
                optional("endMs", INTEGER, "End, in epoch milliseconds; 14 days after the start when left out"),
                returns = "success, events and error"
            )
        ),
        "samsungHealth" to listOf(
            read("shGetStatus", "Tells if Samsung Health is available and what it allows"),
            private(
                HEALTH, "shRequestPermissions", "Asks Samsung Health for access",
                optional("types", ARRAY, "Kinds of data; all when left out")
            ),
            private(HEALTH, "shReadBloodGlucose", "Reads blood glucose records", *times, limit),
            private(HEALTH, "shReadNutrition", "Reads meals", *times, limit),
            private(HEALTH, "shReadSteps", "Reads step counts", *times, groupUnit),
            private(HEALTH, "shReadActivitySummary", "Reads distance, active time and calories", *times, groupUnit),
            private(HEALTH, "shReadExercises", "Reads exercise sessions", *times),
            private(
                HEALTH, "shReadChanges", "Reads what changed since a time",
                param("dataType", STRING, "Kind of data", enumValues = listOf("blood_glucose", "nutrition", "exercise")),
                param("sinceMs", INTEGER, "Time, in epoch milliseconds")
            )
        ),
        "os" to listOf(
            read("osGetBattery", "Battery level and charging state"),
            read("osGetLocale", "Language and region of the device"),
            read("osGetTheme", "Light or dark theme of the device"),
            read("osGetNetwork", "Tells if the device is connected, and how"),
            method("osSetClipboard", "Replaces the clipboard with a text", param("text", STRING, "Text to copy")),
            method("osSubscribe", "Calls a function of the feature script on every change", osValue, param("handler", STRING, "Name of the function")),
            method("osUnsubscribe", "Ends subscriptions", osValue, optional("handler", STRING, "Name of the function; all when left out"))
        ),
        "audioPlayer" to listOf(
            read("getAudioPlayers", "Names of the players"),
            read("audioGetState", "State, position and title of a player", player),
            method(
                "audioLoad", "Loads a sound or stream", player, param("url", STRING, "Address of the sound"),
                optional("title", STRING, "Title to show"), optional("subtitle", STRING, "Second line to show"),
                optional("artworkUrl", STRING, "Address of a picture")
            ),
            method(
                "audioSetMetadata", "Changes what is shown for the sound", player, optional("title", STRING, "Title to show"),
                optional("subtitle", STRING, "Second line to show"), optional("artworkUrl", STRING, "Address of a picture")
            ),
            method("audioPlay", "Starts or resumes", player),
            method("audioPause", "Pauses", player),
            method("audioStop", "Stops", player),
            method("audioSeek", "Jumps to a position", player, param("positionMs", INTEGER, "Position in milliseconds")),
            method("audioSubscribe", "Calls a function of the feature script on every change", player, param("handler", STRING, "Name of the function")),
            method("audioUnsubscribe", "Ends subscriptions", player, optional("handler", STRING, "Name of the function; all when left out"))
        ),
        "rpcSurface" to listOf(
            read("rpc_discover", "Lists surfaces and their methods", optional("surface", STRING, "Only this surface")),
            network(
                "rpc_call", "Calls a method of a surface. The method's own permission is asked for too.",
                param("method", STRING, "Name as surface.method"), optional("params", OBJECT, "Arguments by name")
            )
        )
    )

    /** The catalogue as the JavaScript cores read it. */
    fun toJson(): JsonObject = JsonObject(
        mapOf(
            "permissionLabels" to JsonObject(permissionLabels.mapValues { JsonPrimitive(it.value) }),
            "modules" to JsonObject(methods.mapValues { (_, list) ->
                // A module gets its own name in the manifest, so there is no qualified name yet.
                JsonArray(list.map { JsonObject(it.toJson() - "qualifiedName") })
            })
        )
    )

    private fun method(
        name: String,
        description: String,
        vararg params: ParamDescriptor,
        returns: String? = null,
        readOnly: Boolean = false,
        sensitivity: Sensitivity = Sensitivity.NORMAL,
        permission: String? = null
    ) = MethodDescriptor(
        name = name,
        qualifiedName = name,
        description = description,
        parameters = params.mapIndexed { index, param -> param.copy(position = index) },
        returnsDescription = returns,
        readOnly = readOnly,
        sensitivity = sensitivity,
        permission = permission
    )

    private fun read(name: String, description: String, vararg params: ParamDescriptor) =
        method(name, description, *params, readOnly = true)

    private fun network(name: String, description: String, vararg params: ParamDescriptor, returns: String? = null, readOnly: Boolean = false) =
        method(name, description, *params, returns = returns, readOnly = readOnly, permission = NETWORK)

    private fun private(permission: String, name: String, description: String, vararg params: ParamDescriptor, returns: String? = null) =
        method(name, description, *params, returns = returns, readOnly = true, sensitivity = Sensitivity.SENSITIVE, permission = permission)

    private fun param(name: String, type: ParameterType, description: String, enumValues: List<String>? = null) =
        ParamDescriptor(name, type, description, enumValues = enumValues)

    private fun optional(name: String, type: ParameterType, description: String, enumValues: List<String>? = null) =
        ParamDescriptor(name, type, description, required = false, enumValues = enumValues)
}
