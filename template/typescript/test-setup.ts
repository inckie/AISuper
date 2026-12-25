/**
 * Test Setup for JS Module Development
 *
 * Provides a complete test environment with polyfills for xmlParse, httpGet, etc.
 *
 * Usage in test files:
 *
 *   import { setupTestEnvironment, mockHttpGet } from "./test-setup.ts";
 *
 *   beforeEach(() => {
 *     setupTestEnvironment();
 *     // Now xmlParse, httpGet, registerExports are available globally
 *   });
 */

import { xmlParsePolyfill, httpGetPolyfill, registerExportsPolyfill } from "./polyfills.ts";

interface MockHttpResponse {
  url: string;
  body: string;
  status?: number;
}

let mockResponses: Map<string, MockHttpResponse> = new Map();

/**
 * Register a mock HTTP response for testing
 *
 * @param url - URL pattern or exact URL
 * @param body - Response body
 * @param status - HTTP status code (default 200)
 */
export function mockHttpGet(
  url: string,
  body: string,
  status: number = 200
): void {
  mockResponses.set(url, { url, body, status });
}

/**
 * Clear all mock HTTP responses
 */
export function clearMocks(): void {
  mockResponses.clear();
}

/**
 * Replace httpGet with mock version that returns registered responses
 */
function createMockHttpGet() {
  return async (url: string): Promise<string> => {
    // Try exact match first
    if (mockResponses.has(url)) {
      const response = mockResponses.get(url)!;
      if (response.status !== 200) {
        throw new Error(`HTTP ${response.status}`);
      }
      return response.body;
    }

    // Try pattern matching (for URLs with query params)
    for (const [pattern, response] of mockResponses) {
      if (url.includes(pattern)) {
        if (response.status !== 200) {
          throw new Error(`HTTP ${response.status}`);
        }
        return response.body;
      }
    }

    throw new Error(`No mock response registered for ${url}`);
  };
}

/**
 * Setup test environment with polyfills
 *
 * Call this in your test setup or beforeEach hook
 */
export function setupTestEnvironment(): void {
  // Install polyfills globally
  (globalThis as any).xmlParse = xmlParsePolyfill;
  (globalThis as any).httpGet = createMockHttpGet();
  (globalThis as any).registerExports = registerExportsPolyfill;

  // Clear previous mocks
  clearMocks();
}

/**
 * Helper to test XML parsing with local XML
 */
export function parseXmlString(xml: string): Record<string, unknown> {
  return xmlParsePolyfill(xml) as Record<string, unknown>;
}
