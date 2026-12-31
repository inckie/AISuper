package com.damn.aisuper.engine.quickjs

import com.dokar.quickjs.QuickJs
import kotlinx.serialization.json.JsonPrimitive

/*
 * quickjs-kt (seen in 1.1.4 and 1.1.5) writes 8 bytes past an allocation on Kotlin/Native whenever it
 * converts a plain JS object to Kotlin: jsObjectToKtJsObject() passes allocArrayOfPointersTo() without
 * elements, a zero-length array, as an out parameter. Its conversion of a JS Map has no such bug, so
 * objects cross as Maps. Remove this file once the library is fixed.
 *
 * Not covered: a plain object thrown while a script loads, as in `throw { code: 1 }`. The library converts
 * the reason itself.
 */

/** Defines `_toHost`, which turns plain objects into Maps and leaves other values as they are. */
internal suspend fun QuickJs.defineToHost() {
    evaluate<Any?>(
        """
        function _toHost(value) {
            if (value === null || (typeof value !== 'object' && typeof value !== 'function')) return value;
            if (Array.isArray(value)) return Array.from(value, (item) => _toHost(item));
            if (value instanceof Error || value instanceof Promise ||
                value instanceof Uint8Array || value instanceof Int8Array) return value;
            if (value instanceof Set) return new Set(Array.from(value, (item) => _toHost(item)));
            if (value instanceof Map) return new Map(Array.from(value, ([k, v]) => [_toHost(k), _toHost(v)]));
            JSON.stringify(value); // throws on a circular reference, as the library does
            return new Map(Reflect.ownKeys(value).filter((key) => typeof key === 'string').map((key) => {
                const item = value[key];
                return [key, typeof item === 'function' ? '[Function]' : _toHost(item)];
            }));
        }
        """.trimIndent(),
        filename = "toHost.js"
    )
}

/** Makes the registered function [name] receive its arguments through `_toHost`. */
internal suspend fun QuickJs.passObjectsAsMaps(name: String) {
    val key = JsonPrimitive(name)
    evaluate<Any?>(
        """
        {
            const host = globalThis[$key];
            Object.defineProperty(globalThis, $key, {
                value: (...args) => host(...args.map((arg) => _toHost(arg))),
                configurable: true
            });
        }
        undefined;
        """.trimIndent(),
        filename = "toHost.js"
    )
}
