/**
 * Polyfills for JS Module Development and Testing
 *
 * Provides xmlParse and httpGet functions for local development/testing
 * In production, these are provided by the Kotlin JS engine.
 */
import { xmlParse as xmlParsePolyfill } from "../packages/rpc-core-ts/src/xml.ts";

/**
 * Simple HTTP GET - matches Kotlin httpGet signature
 *
 * In Node.js test environment, uses node-fetch
 * In browser, uses fetch API
 *
 * Returns raw response body as string
 */
async function httpGetPolyfill(url: string): Promise<string> {
  try {
    // Try Node.js fetch (if available)
    if (typeof fetch !== "undefined") {
      const response = await fetch(url);
      if (!response.ok) {
        throw new Error(`HTTP ${response.status}: ${response.statusText}`);
      }
      return await response.text();
    }

    // Fallback for older Node.js versions
    if (typeof require !== "undefined") {
      const https = require("https");
      const http = require("http");

      return new Promise((resolve, reject) => {
        const client = url.startsWith("https") ? https : http;
        client.get(url, (response: any) => {
          let data = "";
          response.on("data", (chunk: any) => {
            data += chunk;
          });
          response.on("end", () => resolve(data));
          response.on("error", reject);
        }).on("error", reject);
      });
    }

    throw new Error("fetch is not available");
  } catch (error) {
    throw new Error(`httpGet failed for ${url}: ${error}`);
  }
}

/**
 * Mock implementation of registerExports for testing
 *
 * In production, this is provided by the Kotlin JS engine
 */
function registerExportsPolyfill(
  moduleName: string,
  functions: unknown[]
): void {
  console.log(`[Mock] Registered module "${moduleName}" with functions:`, functions);
}

const mockValues: Record<string, any> = {};

function getValuePolyfill(key: string): any {
  return mockValues[key];
}

function setValuePolyfill(key: string, value: any): void {
  mockValues[key] = value;
  console.log(`[Mock] setValue: ${key} =`, value);
}

// Export for use in tests and development
export {
  xmlParsePolyfill,
  httpGetPolyfill,
  registerExportsPolyfill,
  getValuePolyfill,
  setValuePolyfill
};

// Make available globally if needed
if (typeof globalThis !== "undefined") {
  if (!globalThis.xmlParse) {
    (globalThis as any).xmlParse = xmlParsePolyfill;
  }
  if (!globalThis.httpGet) {
    (globalThis as any).httpGet = httpGetPolyfill;
  }
  if (!globalThis.registerExports) {
    (globalThis as any).registerExports = registerExportsPolyfill;
  }
  if (!globalThis.getValue) {
    (globalThis as any).getValue = getValuePolyfill;
  }
  if (!globalThis.setValue) {
    (globalThis as any).setValue = setValuePolyfill;
  }
  if (!globalThis.consoleLog) {
    (globalThis as any).consoleLog = console.log;
  }
  if (!globalThis.consoleError) {
    (globalThis as any).consoleError = console.error;
  }
  if (!globalThis.jsonParse) {
    (globalThis as any).jsonParse = JSON.parse;
  }
}

