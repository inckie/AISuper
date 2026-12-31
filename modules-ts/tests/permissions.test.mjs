import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import test from "node:test";
import { NATIVE_MODULES } from "../../tinyjs-app/src/backend/shared/nativeModules.js";
import { AppletPermissions, PermissionStore, describeExports, describeModule } from "../../tinyjs-app/src/backend/shared/permissions.js";

// The copy is what TinyJS runs; `sync-template --check` says when it differs from packages/rpc-core-ts/src/permissions.ts.

const { methods, cases } = JSON.parse(readFileSync(new URL("../../packages/rpc-core-ts/tests/permission-cases.json", import.meta.url), "utf8"));

function memoryStore() {
  const records = new Map();
  const storage = { get: async (id) => records.get(id), put: async (id, record) => records.set(id, record), ids: async () => [...records.keys()] };
  return new PermissionStore(storage, NATIVE_MODULES.permissionLabels);
}

// AppletPermissionsTest.kt runs the same cases.
for (const { name, steps } of cases) {
  test(name, async () => {
    const store = memoryStore();
    const used = [...new Set(steps.filter((it) => it.call).map((it) => it.call))].map((it) => methods[it]);
    let questions = [];
    let answer = null;
    const start = async () => {
      const permissions = new AppletPermissions("test", "Test", store, async (question) => (questions.push(question), answer));
      await permissions.describe([describeModule("m", "", used)], ["m"]);
      return permissions;
    };
    let permissions = await start();
    for (const [index, step] of steps.entries()) {
      if (step.restart) permissions = await start();
      else if (step.set) await store.setGrant("test", step.set, step.grant);
      else {
        questions = [];
        answer = step.answer ?? null;
        assert.equal(await permissions.authorize(methods[step.call]), step.allowed, `step ${index}`);
        assert.equal(questions.length, "answer" in step ? 1 : 0, `questions in step ${index}`);
        if (step.message) assert.equal(questions[0].message, step.message);
      }
    }
  });
}

test("calls at the same time ask once, and the answer to one does not hold up the others", async () => {
  const store = memoryStore();
  let reply;
  let asked = 0;
  const permissions = new AppletPermissions("test", "Test", store, () => (asked++, new Promise((resolve) => (reply = resolve))));
  const both = [permissions.authorize(methods.location), permissions.authorize(methods.location)];
  while (!reply) await new Promise((resolve) => setTimeout(resolve));
  assert.equal(await permissions.authorize(methods.network), true);
  reply(true);
  assert.deepEqual(await Promise.all(both), [true, true]);
  assert.equal(asked, 1);
});

test("a module describes its functions, but cannot take the permission of another", () => {
  const [plain, described] = describeExports("files", ["list", { name: "remove", description: "Deletes", sensitivity: "destructive", permission: "location" }, {}, null, 5]);
  assert.equal(plain.qualifiedName, "files.list");
  assert.equal(plain.sensitivity, undefined);
  assert.equal(described.permission, "files.location");
  assert.deepEqual(described.aliases, ["files_remove"]);
});

test("the screen lists applets with their choices, and forgets modules that left the manifest", async () => {
  const store = memoryStore();
  const permissions = new AppletPermissions("test", "Test", store, null);
  await permissions.describe([describeModule("old", "", [methods.location])], ["old", "net"]);
  await permissions.describe([describeModule("net", "", NATIVE_MODULES.modules.http)], ["net"]);
  const [applet] = await store.list();
  assert.equal(applet.name, "Test");
  assert.deepEqual(applet.permissions, [
    { id: "network", label: "connect to the internet", sensitivity: "normal", grant: "allow", methods: ["net.httpGet", "net.httpPost", "net.httpRequestRaw"] }
  ]);
});
