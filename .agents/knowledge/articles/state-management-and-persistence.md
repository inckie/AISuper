---
categories:
- architecture
- system-overview
created: '2026-11-14T03:00:05.561874+00:00'
id: state-management-and-persistence
modified: '2026-12-31T19:00:00.000000+00:00'
tags:
- architecture
- storage
- persistence
- state-management
- kotlin
- runtime
title: State Management and Persistence
type: leaf
---

# State Management and Persistence

AISuper provides a **type-safe, scope-isolated dual-storage system** for sharing and persisting data across applets, features, modules, and headless pods.

The core contracts and enforcement engine (`StateStorage`, `ScopedStateStorage`, `InMemoryStateStorage`, `StorageScope`, `StorageContext`, `makeScopedKey`) live in the shared **`packages/rpc-core`** (`:rpc-core`, `commonMain`) KMP package so AISuper and host shells (such as FluentOS) share identical scope isolation semantics.

## 1. Dual-Storage Model

Every execution context has access to two distinct storage backends (`StateStorage`):
* **Transient Storage (`context.storage` / `InMemoryStateStorage`)**: Fast, in-memory storage cleared when the applet/app exits. Ideal for temporary UI state, pagination, loading flags, and hot TTL caches.
* **Persistent Storage (`context.persistentStorage` / `PersistentStateStorage`)**: Durable storage backed by platform-specific `KStorage` implementations:
  * **Android**: `SharedPreferences`
  * **iOS**: `UserDefaults`
  * **Desktop / JVM**: File-based properties store
  * **Web (Compose)**: `LocalStorage`
  * **TinyJS**: File-backed JSON store (`aisuper_storage.json`)
  * **FluentOS Host Integration**: `AppletStateStorageBackend` + dedicated `state_storage` `RpcSurface` (exposing `get`, `put`, `delete`, `keys`, `clearScope` with ACL enforcement cleanly separated from filesystem I/O).

Choosing between transient and persistent storage is done per operation or per context—not automatically by scope.

---

## 2. Scope Hierarchy and Access Control

Access is enforced by `ScopedStateStorage`, which validates permissions (`maxScope`), parses scope strings via `StorageScope.fromKey(raw)`, and builds flat backend keys via public `makeScopedKey(scope, key)`:

| Scope | Key String | Visibility | Namespaced Key (`makeScopedKey`) | Typical Use Cases |
|---|---|---|---|---|
| `StorageScope.Applet` | `"applet"` | All features and modules in the applet | `applet:{appletId}/{key}` | Auth tokens, global theme, user preferences |
| `StorageScope.Feature` | `"feature"` | Active feature script + modules attached to that feature | `feature:{appletId}/{featureId}/{key}` | Feature settings, cached lists, last refresh timestamps |
| `StorageScope.Module` | `"module"` | Module-private, isolated to a single feature instance | `module:{appletId}/{featureId}/{moduleName}/{key}` | Parsing buffers, pagination state, loading state |
| `StorageScope.ModuleGlobal` | `"module.global"` | Module-private, shared across all features for the same module type | `module.global:{appletId}/{moduleName}/{key}` | Cross-feature module caches or configuration |
| `StorageScope.Pod` | `"pod"` | Headless Pod-private storage isolated to a specific pod/app ID | `pod:{appletId}/{podId}/{key}` | Background app/pod backend state (e.g., FluentOS `AppBackendManager` QuickJS pods) |

### Access Enforcement Rules
* **Feature scripts** (`maxScope = StorageScope.Feature`): Can access `Applet` and `Feature` scopes (exposed to JS via `"applet"` and `"feature"` scope strings).
* **Native and JS modules** (`maxScope = StorageScope.ModuleGlobal`, with `moduleName` set): Can access `Applet`, `Feature`, `Module`, and `ModuleGlobal`. `Module` and `ModuleGlobal` require `moduleName` in `StorageContext`.
* **Headless pods** (`maxScope = StorageScope.Pod`): Can access only their own isolated `Pod` namespace (`pod:{appletId}/{podId}/{key}`, where `podId` resolves from `moduleName`), preventing cross-scope access into applet/feature/module storage.

**An unknown scope is always an error, never a default.** A mistyped `"aplet"` must fail and name the valid scopes. If it fell back to a shared area, two applets that both store `token` would read each other's value. The JavaScript cores (`packages/rpc-core-ts/src/storageScope.ts`) and the harness tools follow the same rule.

**Names that are stored must not follow the code.** Kotlin saves the class name of a sealed type by default, so moving a class breaks data on the phone. Give such types a fixed `@SerialName`, as `AndroidAppletRef` does: pinned shortcuts and home screen widgets keep its text.

---

## 3. Type-Safe, Null-Safe API

All storage operations are `suspend` functions safe to call from coroutines. Missing keys always return `null` (never throw exceptions):

* **Primitives**: `getString`/`putString`, `getInt`/`putInt`, `getLong`/`putLong`, `getDouble`/`putDouble`, `getBoolean`/`putBoolean`
* **Structured JSON**: `getObject`/`putObject` (`JsonElement`)
* **Management**: `contains(scope, key)`, `keys(scope)`, `delete(scope, key)`, `clearScope(scope)`

---

## 4. Common Usage Patterns & Best Practices

### Dual-Storage Caching (Transient + Persistent Fallback)
1. Check `context.storage` (transient) first for fast memory hits.
2. On miss, check `context.persistentStorage` (durable). If found, hydrate transient storage and return.
3. On full miss, fetch fresh data, then write to both transient (with TTL timestamp) and persistent storage.

### Cascading Preferences
Look up settings from most-specific to least-specific scope: `Module` → `Feature` → `Applet`.

### Performance & Reliability Guidelines
* **Batch writes**: Store arrays/objects as a single `JsonArray`/`JsonObject` rather than writing keys in a loop.
* **Cache hot persistent data in memory**: Avoid repeated reads/writes to `PersistentStateStorage` in tight loops (writes to `KStorage` may block).
* **Version persistent keys**: Include schema version suffixes when storing serialized objects that may evolve.
* **Clear transient state on logout**: Explicitly clear session-scoped transient keys when authentication state resets.

---

## 5. Backup and Restore

In the Android app, **⋮ > Back up data** and **⋮ > Restore data** in the applet list save and restore the persistent data of one applet as a file ([[src:internals/applet-data-backup]]).

* The file has the `applet-data` format of the FluentOS data export, so either app reads the files of the other. From a file with several applets, only the entries of the chosen applet are used. One exception: FluentOS does not separate the `module` scope by feature, so it refuses a backup in which two features have a module with the same name and key.
* A restore makes the data exactly what the file contains: later values are removed. A damaged file, a file of a newer version, or one without data of this applet changes nothing.
* The applet has to be closed for a restore, and its widgets start again.
* The file is not encrypted and contains whatever the applet stored, including keys and tokens.
* The theme and UI framework are not included, because all applets share that choice.
