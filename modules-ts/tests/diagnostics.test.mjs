import assert from "node:assert/strict";
import test from "node:test";
import { MockError, MockRegistry, mock } from "../../packages/diagnostics-ts/src/mocking.ts";
import { AppError, Trace, createLog, fails, log } from "../../packages/diagnostics-ts/src/observability.ts";
import { JsProfiler, profile } from "../../packages/diagnostics-ts/src/profiler.ts";

/** Node cannot read `@decorator` yet, so this applies them to a method as TypeScript does: the last one first. */
function decorate(Class, name, ...decorators) {
  for (const decorator of decorators.reverse()) Class.prototype[name] = decorator(Class.prototype[name], { kind: "method", name });
}

test("rules match a part of the arguments, the newest first", () => {
  const mocks = new MockRegistry();
  mocks.inject({ target: "f", result: "any" });
  mocks.inject({ target: "f", match: { a: { b: [1] } }, result: "deep" });
  assert.equal(mocks.resolve("f", { a: { b: [1, 2], c: 3 } }).result, "deep");
  assert.equal(mocks.resolve("f", { a: { b: [] } }).result, "any");
  assert.equal(mocks.resolve("g", {}), null);
  assert.deepEqual(mocks.list().map((it) => it.hits), [1, 1]);

  mocks.inject({ id: "x", target: "f", result: 1 });
  mocks.inject({ id: "x", target: "f", result: 2, once: true });
  assert.equal(mocks.resolve("f", {}).result, 2);
  assert.equal(mocks.resolve("f", {}).result, "any");
  assert.equal(mocks.clear("f"), 2);
});

test("@mock answers with a value, a Promise or an error", async () => {
  class Dao {
    mocks = new MockRegistry();
    read(key) { return `real ${key}`; }
    async load(key) { return `real ${key}`; }
  }
  decorate(Dao, "read", mock());
  decorate(Dao, "load", mock({ target: "dao.load", paramNames: ["key"], async: true }));
  const dao = new Dao();
  assert.equal(dao.read("a"), "real a");
  dao.mocks.inject({ target: "Dao.read", match: { args: ["a"] }, error: "Broken" });
  dao.mocks.inject({ target: "dao.load", match: { key: "a" }, result: "mocked" });
  assert.throws(() => dao.read("a"), MockError);
  assert.equal(dao.read("b"), "real b");
  assert.equal(await dao.load("a"), "mocked");
  assert.equal(await dao.load("b"), "real b");
});

test("@log describes calls without secrets, and @fails gives an error a code", async () => {
  class Service {
    collector = new Trace();
    async inner() { throw new Error("No answer from https://a.test/x?key=1"); }
    async load() { return this.inner(); }
    list() { return [{ id: 1, large: "x" }]; }
  }
  const feeds = createLog({ feed: (it) => ({ id: it.id }) }, { source: "feed" });
  decorate(Service, "inner", log(), fails(-3));
  decorate(Service, "load", log());
  decorate(Service, "list", feeds.log(["feed"]));
  const service = new Service();

  service.list({ source: { id: 7, large: "x" }, url: "https://me:pw@a.test/x?key=1", accessToken: "secret", text: "x".repeat(100) });
  const [enter, exit] = service.collector.events;
  assert.deepEqual(enter.data, { source: { id: 7 }, url: "https://a.test/x", accessToken: "<redacted>", text: "<string 100>" });
  assert.deepEqual(exit.data, [{ id: 1 }]);
  assert.ok(!("value" in exit));

  await assert.rejects(service.load(), (error) => error instanceof AppError && error.code === -3);
  assert.equal(service.collector.errors.length, 1, "an error is reported once, where it started");
  assert.deepEqual(service.collector.errors[0].path, ["Service.load", "Service.inner"]);
  assert.ok(!JSON.stringify(service.collector.errors).includes("key=1"));
  assert.equal(AppError.from(new MockError("m"), -3).code, -5);
});

test("@profile counts calls, also those that fail", async () => {
  const profiler = new JsProfiler();
  class Service {
    now() {}
    async later() { throw new Error("Expected"); }
  }
  decorate(Service, "now", profile("now", profiler));
  decorate(Service, "later", profile(undefined, profiler));
  const service = new Service();
  service.now();
  service.now();
  await assert.rejects(service.later());
  assert.deepEqual(Object.fromEntries(profiler.getReport().map((it) => [it.name, it.count])), { now: 2, later: 1 });
});
