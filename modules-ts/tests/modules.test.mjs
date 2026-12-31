// Loads the real modules the way the host does: as plain scripts that share one global scope.
import assert from "node:assert/strict";
import { readdirSync, readFileSync } from "node:fs";
import { test } from "node:test";
import vm from "node:vm";
import { transformSync } from "esbuild";
import { mockHttpGet, parseXmlString, setupTestEnvironment } from "../test-setup.ts";

const modulesDir = new URL("../modules/", import.meta.url);

function loadModule(name) {
  const config = JSON.parse(readFileSync(new URL(`${name}/module.config.json`, modulesDir), "utf8"));
  const source = readFileSync(new URL(`${name}/${config.entry}`, modulesDir), "utf8");
  const exported = [];
  const scope = vm.createContext({
    httpGet: (...args) => globalThis.httpGet(...args),
    registerExports: (_module, names) => exported.push(...names.map((it) => it.name ?? it)),
  });
  vm.runInContext(transformSync(source, { loader: "ts", target: "es2019" }).code, scope);
  return { scope, exported };
}

for (const name of readdirSync(modulesDir)) {
  test(`${name}: every registered export is a function`, () => {
    const { scope, exported } = loadModule(name);
    assert.ok(exported.length > 0, "registerExports was not called");
    for (const fn of exported) assert.equal(typeof scope[fn], "function", fn);
  });
}

test("weather: reads the daily forecast and rejects bad coordinates", async () => {
  setupTestEnvironment();
  mockHttpGet("latitude=25.7&longitude=-80.1", JSON.stringify({
    latitude: 25.7, longitude: -80.1, timezone: "America/New_York",
    daily: { time: ["2026-01-01"], temperature_2m_max: [27.5], temperature_2m_min: [19] },
  }));
  const { scope } = loadModule("weather");
  const { timezone, daily } = await scope.get_daily_forecast(25.7, -80.1);
  assert.equal(timezone, "America/New_York");
  assert.equal(daily.length, 1);
  assert.equal(daily[0].temperature_2m_max, 27.5);
  await assert.rejects(scope.get_daily_forecast(91, 0), /Invalid latitude/);
});

test("xmlParse polyfill keeps the documented output shape", () => {
  assert.deepEqual(parseXmlString('<a><b id="1">x &amp; y</b><b/></a>').a.b[0], {
    "@attributes": { id: "1" }, "#text": "x & y",
  });
});
