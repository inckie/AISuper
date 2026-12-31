---
categories:
- skills
created: '2026-06-20T04:51:14.261146+00:00'
id: native-modules-skill
modified: '2026-12-31T08:00:00.000000+00:00'
tags:
- skills
- native-modules
- kotlin
- factory-pattern
- bridge
title: Native Module Development Skill
type: leaf
---

# Native Module Development Skill

This guide outlines the process for adding new native capabilities (modules) to the AISuper runtime, as well as bridging seamlessly between AISuper `FeatureModule`s and shared `RpcSurface`s from `packages/rpc-core`.

## 1. Architectural Overview

Native modules bridge the gap between the JavaScript execution environment and the underlying platform (JVM/Android/KMP). They are implemented as `FeatureModule`s and registered via `FeatureModuleFactory`.

### Key Components
- **`FeatureModule`**: The implementation of the module logic.
- **`FeatureModuleFactory`**: Responsible for creating module instances and describing the JS functions it exposes.
- **`FeatureModuleContext`**: Provides access to storage, UI state updates, and JS function registration.
- **`NativeCommandFeatureModule`**: (Optional) Allows the module to handle direct commands from the layout XML (e.g., via `ModuleCommand`).

## 2. Implementation Steps

### Step 1: Create the Module Class
Implement the `FeatureModule` interface. Use `attach(context)` to register your functions.

```kotlin
class MyCustomModule : FeatureModule {
    override suspend fun attach(context: FeatureModuleContext) {
        context.registerFunction("myNativeFunction") { args ->
            // Parse arguments from args: List<JsonElement>
            // Perform native work
            JsonPrimitive("Result from native")
        }

        context.registerSuspendFunction("myAsyncNativeFunction") { args ->
            // Perform async work (e.g., network, delay)
            JsonPrimitive("Async result")
        }
    }

    override fun detach() {
        // The feature ends: cancel jobs and forget the functions of its script.
        // A module at the top of applet.json is then attached to the next feature, so what must go on stays.
    }

    override fun close() {
        // The module is not used again: release players, clients and connections.
    }
}
```

### Step 2: Create and Register the Factory
Create an `object` that implements `FeatureModuleFactory`. This is where you declare the `type` string (used in `applet.json`). Describe the functions in `NativeModules.kt`, and give each one that reads private data or deletes something a `sensitivity`, see [[applet-permissions]].

```kotlin
object MyCustomModuleFactory : FeatureModuleFactory {
    override val type: String = "myCustomType"

    // IMPORTANT: Only functions described here will be available to JS
    override val methods = NativeModules.methods.getValue(type)

    override suspend fun create(definition: ModuleDefinition): FeatureModule {
        return MyCustomModule()
    }
}
```

Register the factory in `FeatureModuleFactories.kt` (or wherever your app initializes its module registry). Then update the copies for the JavaScript cores: `AISUPER_UPDATE_COPIES=1 ./gradlew :shared:jvmTest --tests "*NativeModulesCopyTest"` in `kotlin`.

### Step 3: Update TypeScript Definitions
Add the new functions to `modules-ts/types/runtime-globals.d.ts` so the AI and the build system know about them.

```typescript
// My Custom Module
declare function myNativeFunction(arg1: string): string;
declare function myAsyncNativeFunction(arg1: number): Promise<string>;
```

### Step 4: Synchronize Templates
Run the synchronization script to propagate the new type definitions to the `template/` directory and other subprojects.

```powershell
cd modules-ts
npm run sync-template
```

## 3. `RpcSurface` Interoperability (`FeatureModule` ↔ `RpcSurface`)

AISuper's `:shared` module (`com.damn.aisuper.modules.impl.rpc`) interoperates bidirectionally with `packages/rpc-core` without JVM-only reflection:

* **Reverse Bridge — Exposing `FeatureModule`s as `RpcSurface` (`FeatureModuleRpcSurface` & `DescribableFeatureModule`):**
  * `FeatureModuleHost` captures functions registered by attached `FeatureModule`s inside `FeatureModuleRpcSurface` (`commonMain`) and automatically registers them in `SurfaceRegistry`, making any AISuper native module callable over JSON-RPC 2.0 and MCP.
  * Implement optional `DescribableFeatureModule` (`methodDescriptors(surfaceName)`) on a `FeatureModule` to attach rich `MethodDescriptor` / `ParamDescriptor` schemas instead of generic fallback positional args metadata.
* **Forward Bridge — Calling `RpcSurface`s from Applets (`RpcSurfaceFeatureModule`):**
  * `RpcSurfaceFeatureModuleFactory` (`type = "rpcSurface"`) exposes `rpc_discover` and `rpc_call` to JS scripts while enforcing optional `RpcScope` permissions.
  * Supplying `"url"` (plus optional `"remoteSurfaceName"` and `"headers"` JSON) in `definition.config` automatically constructs a `KtorHttpRpcTransport` + `RemoteRpcSurface`, runs `refreshDiscovery()`, and registers the remote surface into `SurfaceRegistry`.
* **Remote MCP & HTTP RPC (`KtorHttpRpcTransport` & `McpHttpFeatureModule`):**
  * `KtorHttpRpcTransport` provides KMP `commonMain` HTTP JSON-RPC 2.0 transport via Ktor `HttpClient`.
  * `McpHttpFeatureModule` uses `KtorHttpRpcTransport` + `RemoteRpcSurface` under the hood rather than duplicating raw HTTP JSON-RPC framing.

## 4. Best Practices

- **Ponytail Discipline**: Adhere strictly to [[ponytail-skill|Ponytail AI Development Skill]]. Do NOT create abstract module hierarchies or speculative factory layers. Implement `FeatureModule` directly, keep bridge signatures minimal, and rely on standard Kotlin constructs and Coroutines.
- **Argument Parsing**: Use helper extensions like `jsonPrimitive.contentOrNull` to safely extract values from `JsonElement`.
- **State Updates**: Use `context.updateValue(id, value)` to push updates to the UI state.
- **Naming Conventions**: Prefix module-specific functions (e.g., `audioPlay`, `geoGetCurrent`) to avoid global namespace collisions.
- **Error Handling**: Catch exceptions within callbacks and return a meaningful `JsonElement` (or `JsonNull`) to the JS environment.
- **Documentation**: Update the [[ai-harness-skill|AI Harness Skill]] if the new module introduces significant new capabilities that an external AI model should be aware of.

## 5. Troubleshooting

- **"Function not found" in JS**: Ensure the function name is described in the factory's `methods`.
- **Type mismatch**: Remember that Keight converts JS types to `JsonElement`. Numbers from JS might come in as `JsonPrimitive` containing a string or a numeric type; use `doubleOrNull()` or `longOrNull()` carefully.
- **Blocking the UI**: Use `registerSuspendFunction` for any work that might take time, as these are executed in a coroutine-friendly way.