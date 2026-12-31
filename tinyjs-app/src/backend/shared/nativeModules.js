// A copy of packages/rpc-core-ts/src/nativeModules.ts. Do not edit: run `npm run sync-template` in modules-ts.
// A copy of NativeModules.kt. Do not edit: run `AISUPER_UPDATE_COPIES=1 ./gradlew :shared:jvmTest --tests "*NativeModulesCopyTest"` in kotlin.
export const NATIVE_MODULES = {
    "permissionLabels": {
        "network": "connect to the internet",
        "location": "use your location",
        "calendar": "read your calendar",
        "health": "read your health data"
    },
    "modules": {
        "http": [
            {
                "name": "httpGet",
                "description": "Loads a URL",
                "exposeInMcp": true,
                "readOnly": false,
                "permission": "network",
                "returns": "The body as text",
                "parameters": [
                    {
                        "name": "url",
                        "type": "string",
                        "description": "Address",
                        "required": true,
                        "position": 0
                    },
                    {
                        "name": "headers",
                        "type": "object",
                        "description": "HTTP headers by name",
                        "required": false,
                        "position": 1
                    }
                ]
            },
            {
                "name": "httpPost",
                "description": "Sends a body to a URL",
                "exposeInMcp": true,
                "readOnly": false,
                "permission": "network",
                "returns": "The body of the answer as text",
                "parameters": [
                    {
                        "name": "url",
                        "type": "string",
                        "description": "Address",
                        "required": true,
                        "position": 0
                    },
                    {
                        "name": "body",
                        "type": "string",
                        "description": "Text to send",
                        "required": false,
                        "position": 1
                    },
                    {
                        "name": "headers",
                        "type": "object",
                        "description": "HTTP headers by name",
                        "required": false,
                        "position": 2
                    }
                ]
            },
            {
                "name": "httpRequestRaw",
                "description": "Sends an HTTP request",
                "exposeInMcp": true,
                "readOnly": false,
                "permission": "network",
                "returns": "JSON text with status, headers and body",
                "parameters": [
                    {
                        "name": "method",
                        "type": "string",
                        "description": "GET, POST, PUT and so on",
                        "required": true,
                        "position": 0
                    },
                    {
                        "name": "url",
                        "type": "string",
                        "description": "Address",
                        "required": true,
                        "position": 1
                    },
                    {
                        "name": "body",
                        "type": "string",
                        "description": "Text to send",
                        "required": false,
                        "position": 2
                    },
                    {
                        "name": "headers",
                        "type": "object",
                        "description": "HTTP headers by name",
                        "required": false,
                        "position": 3
                    }
                ]
            }
        ],
        "mcpHttp": [
            {
                "name": "mcpServerInfo",
                "description": "Name, address and allowed groups of the MCP server",
                "exposeInMcp": true,
                "readOnly": true,
                "parameters": []
            },
            {
                "name": "mcpListTools",
                "description": "Lists the tools of the MCP server",
                "exposeInMcp": true,
                "readOnly": true,
                "permission": "network",
                "parameters": [
                    {
                        "name": "group",
                        "type": "string",
                        "description": "Only this group",
                        "required": false,
                        "position": 0
                    }
                ]
            },
            {
                "name": "mcpCall",
                "description": "Calls a tool of the MCP server",
                "exposeInMcp": true,
                "readOnly": false,
                "permission": "network",
                "parameters": [
                    {
                        "name": "group",
                        "type": "string",
                        "description": "Group of the tool",
                        "required": true,
                        "position": 0
                    },
                    {
                        "name": "tool",
                        "type": "string",
                        "description": "Name of the tool",
                        "required": true,
                        "position": 1
                    },
                    {
                        "name": "args",
                        "type": "object",
                        "description": "Arguments of the tool",
                        "required": false,
                        "position": 2
                    }
                ]
            }
        ],
        "geolocation": [
            {
                "name": "geoRequestPermission",
                "description": "Asks for access to the location",
                "exposeInMcp": true,
                "readOnly": true,
                "sensitivity": "sensitive",
                "permission": "location",
                "returns": "true when it is allowed",
                "parameters": []
            },
            {
                "name": "geoGetCurrent",
                "description": "Gets the current location",
                "exposeInMcp": true,
                "readOnly": true,
                "sensitivity": "sensitive",
                "permission": "location",
                "returns": "success, latitude, longitude, source and error",
                "parameters": []
            }
        ],
        "calendar": [
            {
                "name": "calRequestPermission",
                "description": "Asks for access to the calendar",
                "exposeInMcp": true,
                "readOnly": true,
                "sensitivity": "sensitive",
                "permission": "calendar",
                "returns": "true when it is allowed",
                "parameters": []
            },
            {
                "name": "calGetAccounts",
                "description": "Lists the calendar accounts",
                "exposeInMcp": true,
                "readOnly": true,
                "sensitivity": "sensitive",
                "permission": "calendar",
                "returns": "success, accounts and error",
                "parameters": []
            },
            {
                "name": "calGetEvents",
                "description": "Lists the events in a period",
                "exposeInMcp": true,
                "readOnly": true,
                "sensitivity": "sensitive",
                "permission": "calendar",
                "returns": "success, events and error",
                "parameters": [
                    {
                        "name": "startMs",
                        "type": "integer",
                        "description": "Start, in epoch milliseconds; today when left out",
                        "required": false,
                        "position": 0
                    },
                    {
                        "name": "endMs",
                        "type": "integer",
                        "description": "End, in epoch milliseconds; 14 days after the start when left out",
                        "required": false,
                        "position": 1
                    }
                ]
            }
        ],
        "samsungHealth": [
            {
                "name": "shGetStatus",
                "description": "Tells if Samsung Health is available and what it allows",
                "exposeInMcp": true,
                "readOnly": true,
                "parameters": []
            },
            {
                "name": "shRequestPermissions",
                "description": "Asks Samsung Health for access",
                "exposeInMcp": true,
                "readOnly": true,
                "sensitivity": "sensitive",
                "permission": "health",
                "parameters": [
                    {
                        "name": "types",
                        "type": "array",
                        "description": "Kinds of data; all when left out",
                        "required": false,
                        "position": 0,
                        "itemsType": "string"
                    }
                ]
            },
            {
                "name": "shReadBloodGlucose",
                "description": "Reads blood glucose records",
                "exposeInMcp": true,
                "readOnly": true,
                "sensitivity": "sensitive",
                "permission": "health",
                "parameters": [
                    {
                        "name": "startMs",
                        "type": "integer",
                        "description": "Start, in epoch milliseconds",
                        "required": true,
                        "position": 0
                    },
                    {
                        "name": "endMs",
                        "type": "integer",
                        "description": "End, in epoch milliseconds",
                        "required": true,
                        "position": 1
                    },
                    {
                        "name": "limit",
                        "type": "integer",
                        "description": "Most records to return",
                        "required": false,
                        "position": 2
                    }
                ]
            },
            {
                "name": "shReadNutrition",
                "description": "Reads meals",
                "exposeInMcp": true,
                "readOnly": true,
                "sensitivity": "sensitive",
                "permission": "health",
                "parameters": [
                    {
                        "name": "startMs",
                        "type": "integer",
                        "description": "Start, in epoch milliseconds",
                        "required": true,
                        "position": 0
                    },
                    {
                        "name": "endMs",
                        "type": "integer",
                        "description": "End, in epoch milliseconds",
                        "required": true,
                        "position": 1
                    },
                    {
                        "name": "limit",
                        "type": "integer",
                        "description": "Most records to return",
                        "required": false,
                        "position": 2
                    }
                ]
            },
            {
                "name": "shReadSteps",
                "description": "Reads step counts",
                "exposeInMcp": true,
                "readOnly": true,
                "sensitivity": "sensitive",
                "permission": "health",
                "parameters": [
                    {
                        "name": "startMs",
                        "type": "integer",
                        "description": "Start, in epoch milliseconds",
                        "required": true,
                        "position": 0
                    },
                    {
                        "name": "endMs",
                        "type": "integer",
                        "description": "End, in epoch milliseconds",
                        "required": true,
                        "position": 1
                    },
                    {
                        "name": "groupUnit",
                        "type": "string",
                        "description": "Size of a bucket",
                        "required": false,
                        "position": 2,
                        "enum": [
                            "hourly",
                            "daily"
                        ]
                    }
                ]
            },
            {
                "name": "shReadActivitySummary",
                "description": "Reads distance, active time and calories",
                "exposeInMcp": true,
                "readOnly": true,
                "sensitivity": "sensitive",
                "permission": "health",
                "parameters": [
                    {
                        "name": "startMs",
                        "type": "integer",
                        "description": "Start, in epoch milliseconds",
                        "required": true,
                        "position": 0
                    },
                    {
                        "name": "endMs",
                        "type": "integer",
                        "description": "End, in epoch milliseconds",
                        "required": true,
                        "position": 1
                    },
                    {
                        "name": "groupUnit",
                        "type": "string",
                        "description": "Size of a bucket",
                        "required": false,
                        "position": 2,
                        "enum": [
                            "hourly",
                            "daily"
                        ]
                    }
                ]
            },
            {
                "name": "shReadExercises",
                "description": "Reads exercise sessions",
                "exposeInMcp": true,
                "readOnly": true,
                "sensitivity": "sensitive",
                "permission": "health",
                "parameters": [
                    {
                        "name": "startMs",
                        "type": "integer",
                        "description": "Start, in epoch milliseconds",
                        "required": true,
                        "position": 0
                    },
                    {
                        "name": "endMs",
                        "type": "integer",
                        "description": "End, in epoch milliseconds",
                        "required": true,
                        "position": 1
                    }
                ]
            },
            {
                "name": "shReadChanges",
                "description": "Reads what changed since a time",
                "exposeInMcp": true,
                "readOnly": true,
                "sensitivity": "sensitive",
                "permission": "health",
                "parameters": [
                    {
                        "name": "dataType",
                        "type": "string",
                        "description": "Kind of data",
                        "required": true,
                        "position": 0,
                        "enum": [
                            "blood_glucose",
                            "nutrition",
                            "exercise"
                        ]
                    },
                    {
                        "name": "sinceMs",
                        "type": "integer",
                        "description": "Time, in epoch milliseconds",
                        "required": true,
                        "position": 1
                    }
                ]
            }
        ],
        "os": [
            {
                "name": "osGetBattery",
                "description": "Battery level and charging state",
                "exposeInMcp": true,
                "readOnly": true,
                "parameters": []
            },
            {
                "name": "osGetLocale",
                "description": "Language and region of the device",
                "exposeInMcp": true,
                "readOnly": true,
                "parameters": []
            },
            {
                "name": "osGetTheme",
                "description": "Light or dark theme of the device",
                "exposeInMcp": true,
                "readOnly": true,
                "parameters": []
            },
            {
                "name": "osGetNetwork",
                "description": "Tells if the device is connected, and how",
                "exposeInMcp": true,
                "readOnly": true,
                "parameters": []
            },
            {
                "name": "osSetClipboard",
                "description": "Replaces the clipboard with a text",
                "exposeInMcp": true,
                "readOnly": false,
                "parameters": [
                    {
                        "name": "text",
                        "type": "string",
                        "description": "Text to copy",
                        "required": true,
                        "position": 0
                    }
                ]
            },
            {
                "name": "osSubscribe",
                "description": "Calls a function of the feature script on every change",
                "exposeInMcp": true,
                "readOnly": false,
                "parameters": [
                    {
                        "name": "value",
                        "type": "string",
                        "description": "What to watch",
                        "required": true,
                        "position": 0,
                        "enum": [
                            "battery",
                            "locale",
                            "theme",
                            "network"
                        ]
                    },
                    {
                        "name": "handler",
                        "type": "string",
                        "description": "Name of the function",
                        "required": true,
                        "position": 1
                    }
                ]
            },
            {
                "name": "osUnsubscribe",
                "description": "Ends subscriptions",
                "exposeInMcp": true,
                "readOnly": false,
                "parameters": [
                    {
                        "name": "value",
                        "type": "string",
                        "description": "What to watch",
                        "required": true,
                        "position": 0,
                        "enum": [
                            "battery",
                            "locale",
                            "theme",
                            "network"
                        ]
                    },
                    {
                        "name": "handler",
                        "type": "string",
                        "description": "Name of the function; all when left out",
                        "required": false,
                        "position": 1
                    }
                ]
            }
        ],
        "audioPlayer": [
            {
                "name": "getAudioPlayers",
                "description": "Names of the players",
                "exposeInMcp": true,
                "readOnly": true,
                "parameters": []
            },
            {
                "name": "audioGetState",
                "description": "State, position and title of a player",
                "exposeInMcp": true,
                "readOnly": true,
                "parameters": [
                    {
                        "name": "player",
                        "type": "string",
                        "description": "Name of the player",
                        "required": true,
                        "position": 0
                    }
                ]
            },
            {
                "name": "audioLoad",
                "description": "Loads a sound or stream",
                "exposeInMcp": true,
                "readOnly": false,
                "parameters": [
                    {
                        "name": "player",
                        "type": "string",
                        "description": "Name of the player",
                        "required": true,
                        "position": 0
                    },
                    {
                        "name": "url",
                        "type": "string",
                        "description": "Address of the sound",
                        "required": true,
                        "position": 1
                    },
                    {
                        "name": "title",
                        "type": "string",
                        "description": "Title to show",
                        "required": false,
                        "position": 2
                    },
                    {
                        "name": "subtitle",
                        "type": "string",
                        "description": "Second line to show",
                        "required": false,
                        "position": 3
                    },
                    {
                        "name": "artworkUrl",
                        "type": "string",
                        "description": "Address of a picture",
                        "required": false,
                        "position": 4
                    }
                ]
            },
            {
                "name": "audioSetMetadata",
                "description": "Changes what is shown for the sound",
                "exposeInMcp": true,
                "readOnly": false,
                "parameters": [
                    {
                        "name": "player",
                        "type": "string",
                        "description": "Name of the player",
                        "required": true,
                        "position": 0
                    },
                    {
                        "name": "title",
                        "type": "string",
                        "description": "Title to show",
                        "required": false,
                        "position": 1
                    },
                    {
                        "name": "subtitle",
                        "type": "string",
                        "description": "Second line to show",
                        "required": false,
                        "position": 2
                    },
                    {
                        "name": "artworkUrl",
                        "type": "string",
                        "description": "Address of a picture",
                        "required": false,
                        "position": 3
                    }
                ]
            },
            {
                "name": "audioPlay",
                "description": "Starts or resumes",
                "exposeInMcp": true,
                "readOnly": false,
                "parameters": [
                    {
                        "name": "player",
                        "type": "string",
                        "description": "Name of the player",
                        "required": true,
                        "position": 0
                    }
                ]
            },
            {
                "name": "audioPause",
                "description": "Pauses",
                "exposeInMcp": true,
                "readOnly": false,
                "parameters": [
                    {
                        "name": "player",
                        "type": "string",
                        "description": "Name of the player",
                        "required": true,
                        "position": 0
                    }
                ]
            },
            {
                "name": "audioStop",
                "description": "Stops",
                "exposeInMcp": true,
                "readOnly": false,
                "parameters": [
                    {
                        "name": "player",
                        "type": "string",
                        "description": "Name of the player",
                        "required": true,
                        "position": 0
                    }
                ]
            },
            {
                "name": "audioSeek",
                "description": "Jumps to a position",
                "exposeInMcp": true,
                "readOnly": false,
                "parameters": [
                    {
                        "name": "player",
                        "type": "string",
                        "description": "Name of the player",
                        "required": true,
                        "position": 0
                    },
                    {
                        "name": "positionMs",
                        "type": "integer",
                        "description": "Position in milliseconds",
                        "required": true,
                        "position": 1
                    }
                ]
            },
            {
                "name": "audioSubscribe",
                "description": "Calls a function of the feature script on every change",
                "exposeInMcp": true,
                "readOnly": false,
                "parameters": [
                    {
                        "name": "player",
                        "type": "string",
                        "description": "Name of the player",
                        "required": true,
                        "position": 0
                    },
                    {
                        "name": "handler",
                        "type": "string",
                        "description": "Name of the function",
                        "required": true,
                        "position": 1
                    }
                ]
            },
            {
                "name": "audioUnsubscribe",
                "description": "Ends subscriptions",
                "exposeInMcp": true,
                "readOnly": false,
                "parameters": [
                    {
                        "name": "player",
                        "type": "string",
                        "description": "Name of the player",
                        "required": true,
                        "position": 0
                    },
                    {
                        "name": "handler",
                        "type": "string",
                        "description": "Name of the function; all when left out",
                        "required": false,
                        "position": 1
                    }
                ]
            }
        ],
        "rpcSurface": [
            {
                "name": "rpc_discover",
                "description": "Lists surfaces and their methods",
                "exposeInMcp": true,
                "readOnly": true,
                "parameters": [
                    {
                        "name": "surface",
                        "type": "string",
                        "description": "Only this surface",
                        "required": false,
                        "position": 0
                    }
                ]
            },
            {
                "name": "rpc_call",
                "description": "Calls a method of a surface. The method's own permission is asked for too.",
                "exposeInMcp": true,
                "readOnly": false,
                "permission": "network",
                "parameters": [
                    {
                        "name": "method",
                        "type": "string",
                        "description": "Name as surface.method",
                        "required": true,
                        "position": 0
                    },
                    {
                        "name": "params",
                        "type": "object",
                        "description": "Arguments by name",
                        "required": false,
                        "position": 1
                    }
                ]
            }
        ]
    }
};
