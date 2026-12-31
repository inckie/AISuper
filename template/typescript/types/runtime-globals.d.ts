// Core Module Registration
/** Tells users and AI tools what an exported function does. */
interface ExportedFunction {
    name: string;
    description?: string;
    parameters?: Array<{
        name: string;
        type: "string" | "number" | "integer" | "boolean" | "object" | "array";
        description?: string;
        /** True when left out. */
        required?: boolean;
        enum?: string[];
    }>;
    /** What the function answers. */
    returns?: string;
    /** True for a function that changes nothing. */
    readOnly?: boolean;
    /**
     * When the user is asked before the function runs: "sensitive" once, "destructive" every time.
     * Refused calls answer { success: false, error }.
     */
    sensitivity?: "normal" | "sensitive" | "destructive";
    /** Functions of this module with the same name here are allowed together. */
    permission?: string;
}
/** Each function by its name, or by an object that also describes it. */
declare function registerExports(moduleName: string, functions: Array<string | ExportedFunction>): void;

// HTTP Module (Native)
declare function httpGet(url: string, headers?: Record<string, string>): Promise<string>;
declare function httpPost(url: string, body?: string, headers?: Record<string, string>): Promise<string>;
declare function httpRequestRaw(method: string, url: string, body?: string, headers?: Record<string, string>): Promise<string>;

// Core Runtime Utilities
declare function jsonParse(json: string): unknown;
declare function xmlParse(xmlString: string): Record<string, unknown>;
declare function encodeURIComponent(s: string): string;
declare function consoleLog(...args: any[]): void;
declare function consoleError(...args: any[]): void;

// UI State Management
declare function getValue(key: string): any;
declare function setValue(key: string, value: any): void;
declare function subscribeValue(key: string, callbackName: string): number;
declare function unsubscribeValue(subscriptionId: number): void;
declare function setLayout(layoutPath: string): Promise<void>;

// Navigation
interface NamedItem {
    id: string;
    name: string;
}
declare function launchFeature(featureId: string): Promise<void>;
declare function getFeatures(): NamedItem[];

// Modal / Dialog Management
interface ConfirmationOptions {
    title?: string;
    message: string;
    confirmText?: string;
    cancelText?: string;
    isDestructive?: boolean;
}

declare function confirm(options: ConfirmationOptions | string, title?: string, confirmText?: string, cancelText?: string, isDestructive?: boolean): Promise<boolean>;
declare function showConfirmation(options: ConfirmationOptions | string, title?: string, confirmText?: string, cancelText?: string, isDestructive?: boolean): Promise<boolean>;
declare function confirmation(options: ConfirmationOptions | string, title?: string, confirmText?: string, cancelText?: string, isDestructive?: boolean): Promise<boolean>;

// UI Theme/Framework Management
declare function getAvailableThemes(): NamedItem[];
declare function getCurrentTheme(): string;
/** False when there is no such theme. */
declare function setCurrentTheme(themeId: string): Promise<boolean>;
declare function getAvailableFrameworks(): NamedItem[];
declare function getCurrentFramework(): string;
/** False when there is no such framework. */
declare function setCurrentFramework(frameworkId: string): Promise<boolean>;

// Storage API
type StorageScope = "applet" | "feature" | "module" | "module.global";

// Transient Storage (In-Memory)
declare function storageGet(scope: StorageScope, key: string): Promise<string | null>;
declare function storagePut(scope: StorageScope, key: string, value: string): Promise<string>;
declare function storageDelete(scope: StorageScope, key: string): Promise<void>;
declare function storageGetObject(scope: StorageScope, key: string): Promise<any | null>;
declare function storagePutObject(scope: StorageScope, key: string, value: any): Promise<any>;

// Persistent Storage (Disk)
declare function persistentStorageGet(scope: StorageScope, key: string): Promise<string | null>;
declare function persistentStoragePut(scope: StorageScope, key: string, value: string): Promise<string>;
declare function persistentStorageDelete(scope: StorageScope, key: string): Promise<void>;
declare function persistentStorageGetObject(scope: StorageScope, key: string): Promise<any | null>;
declare function persistentStoragePutObject(scope: StorageScope, key: string, value: any): Promise<any>;

// Geolocation Module (Native)
declare function geoRequestPermission(): Promise<boolean>;
declare function geoGetCurrent(): Promise<{
    success: boolean;
    latitude?: number;
    longitude?: number;
    source?: string;
    error?: string;
}>;

// OS Module (Native). What a device does not tell: success is false, error says why, and the other fields are null.
declare function osGetBattery(): Promise<{
    success: boolean;
    /** 0 to 100. */
    level: number | null;
    /** True while the device is connected to power. */
    charging: boolean | null;
    error: string | null;
}>;
/** Like { locale: "en-US", language: "en", region: "US" }. */
declare function osGetLocale(): Promise<{
    success: boolean;
    locale: string | null;
    language: string | null;
    region: string | null;
    error: string | null;
}>;
/** The theme of the device, not of the applet: see getCurrentTheme. */
declare function osGetTheme(): Promise<{
    success: boolean;
    theme: "light" | "dark" | null;
    error: string | null;
}>;
/** Connected to a network, which may still have no internet. The type is null when the device does not tell it. */
declare function osGetNetwork(): Promise<{
    success: boolean;
    connected: boolean | null;
    type: "wifi" | "cellular" | "ethernet" | "other" | "none" | null;
    error: string | null;
}>;
/** Applets can write the clipboard, but not read it. */
declare function osSetClipboard(text: string): Promise<{ success: boolean; error: string | null }>;
/**
 * Calls a function of the feature script with the current answer, and again after every change. The answer is that of
 * osGetBattery, osGetLocale, osGetTheme or osGetNetwork. Changes can take 5 seconds to arrive, and 30 for battery and
 * locale. The subscription ends with the feature.
 */
declare function osSubscribe(value: "battery" | "locale" | "theme" | "network", handlerName: string): Promise<{ success: boolean; error: string | null }>;
/** Without a name, all functions for this value are unsubscribed. */
declare function osUnsubscribe(value: "battery" | "locale" | "theme" | "network", handlerName?: string): Promise<{ success: boolean; error: string | null }>;

// Calendar Module (Native, Android, read-only)
declare function calRequestPermission(): Promise<boolean>;
declare function calGetAccounts(): Promise<{
    success: boolean;
    accounts?: Array<{
        name: string;
        type: string;
        calendarCount: number;
        calendarNames: string[];
        color: string;
    }>;
    error?: string;
}>;
/** Occurrences overlapping [startMs, endMs). Defaults: start of today, and 14 days after startMs. */
declare function calGetEvents(startMs?: number, endMs?: number): Promise<{
    success: boolean;
    events?: Array<{
        id: string;
        calendarId: string;
        calendarName: string;
        calendarColor: string;
        accountName: string;
        title: string;
        description: string | null;
        location: string | null;
        startIso: string;
        endIso: string;
        startEpochMs: number;
        endEpochMs: number;
        isAllDay: boolean;
        formattedDate: string;
        formattedTime: string;
        organizer: string;
        responseStatus: "accepted" | "declined" | "tentative" | "needsAction" | "";
        needsRsvp: boolean;
        meetLink: string | null;
        status: "confirmed" | "tentative";
    }>;
    error?: string;
}>;

// Audio Player Module (Native)
declare function getAudioPlayers(): string[];
declare function audioGetState(playerName: string): any;
declare function audioLoad(playerName: string, url: string, title?: string, subtitle?: string, artworkUrl?: string): void;
declare function audioSetMetadata(playerName: string, title?: string, subtitle?: string, artworkUrl?: string): void;
declare function audioPlay(playerName: string): void;
declare function audioPause(playerName: string): void;
declare function audioStop(playerName: string): void;
declare function audioSeek(playerName: string, positionMs: number): void;
declare function audioSubscribe(playerName: string, handlerName: string): void;
declare function audioUnsubscribe(playerName: string, handlerName?: string): void;

// MCP Module (Native)
declare function mcpServerInfo(): { name: string; url: string; groups: string[] };
declare function mcpListTools(group?: string): Promise<any[]>;
declare function mcpCall(group: string, tool: string, args: Record<string, any>): Promise<any>;

// Samsung Health Module (Native, Android)
declare function shGetStatus(): Promise<{
    ok: boolean;
    available?: boolean;
    sdkVersion?: string;
    permissionsGranted?: string[];
    permissionsMissing?: string[];
    error?: string;
    code?: string | null;
}>;
declare function shRequestPermissions(types?: string[] | string): Promise<{
    ok: boolean;
    available?: boolean;
    granted?: string[];
    denied?: string[];
    error?: string;
    code?: string | null;
}>;
declare function shReadBloodGlucose(startMs: number, endMs: number, limit?: number): Promise<{
    ok: boolean;
    available?: boolean;
    records?: Array<{
        uid: string;
        startTimeMs: number;
        endTimeMs: number;
        updateTimeMs: number;
        zoneOffsetSec: number | null;
        glucoseMmol: number | null;
        glucoseMgdl: number | null;
        insulinInjectedU: number | null;
        mealStatus: string | null;
        mealTimeMs: number | null;
        measurementType: string | null;
        sampleSourceType: string | null;
        medicationTaken: boolean | null;
        series: Array<{ glucoseMmol: number; glucoseMgdl: number; timestampMs: number }>;
    }>;
    error?: string;
    code?: string | null;
}>;
declare function shReadNutrition(startMs: number, endMs: number, limit?: number): Promise<{
    ok: boolean;
    available?: boolean;
    records?: Array<{
        uid: string;
        startTimeMs: number;
        endTimeMs: number;
        updateTimeMs: number;
        zoneOffsetSec: number | null;
        mealType: string | null;
        title: string | null;
        calories: number | null;
        carbsG: number | null;
        fiberG: number | null;
        sugarG: number | null;
        proteinG: number | null;
        fatG: number | null;
    }>;
    error?: string;
    code?: string | null;
}>;
declare function shReadSteps(startMs: number, endMs: number, groupUnit?: "hourly" | "daily"): Promise<{
    ok: boolean;
    available?: boolean;
    groupUnit?: string;
    buckets?: Array<{ startTimeMs: number; endTimeMs: number; steps: number }>;
    error?: string;
    code?: string | null;
}>;
declare function shReadActivitySummary(startMs: number, endMs: number, groupUnit?: "hourly" | "daily"): Promise<{
    ok: boolean;
    available?: boolean;
    groupUnit?: string;
    buckets?: Array<{
        startTimeMs: number;
        endTimeMs: number;
        distanceM: number;
        activeTimeMin: number;
        activeCalories: number;
    }>;
    error?: string;
    code?: string | null;
}>;
declare function shReadExercises(startMs: number, endMs: number): Promise<{
    ok: boolean;
    available?: boolean;
    sessions?: Array<{
        uid: string;
        startTimeMs: number;
        endTimeMs: number;
        durationMin: number;
        exerciseType: string;
        customTitle: string;
        distanceM: number | null;
        calories: number | null;
        meanHeartRate: number | null;
        comment: string;
    }>;
    error?: string;
    code?: string | null;
}>;
declare function shReadChanges(dataType: "blood_glucose" | "nutrition" | "exercise", sinceMs: number): Promise<{
    ok: boolean;
    available?: boolean;
    changes?: Array<{
        changeType: "UPSERT" | "DELETE";
        uid: string;
        changeTimeMs: number;
        data: any;
    }>;
    error?: string;
    code?: string | null;
}>;
