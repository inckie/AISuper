import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { test } from 'node:test';
import { AppletSession } from '../src/backend/applet_session.js';
import { WebWorker } from './web_worker.mjs';

// CoreCasesTest.kt expects the same from the Kotlin core.
const { cases } = JSON.parse(readFileSync(new URL('../../packages/rpc-core-ts/tests/core-cases.json', import.meta.url), 'utf8'));

const until = async (check) => {
  for (let i = 0; i < 300 && !check(); i++) await new Promise((resolve) => setTimeout(resolve, 10));
};

for (const { name, features, files, steps } of cases) {
  test(name, async () => {
    const texts = { 'applet.json': JSON.stringify({ id: 'core', entryFeature: 'main', features }) };
    for (const [file, lines] of Object.entries(files)) texts[file] = lines.join('\n');
    globalThis.Worker = WebWorker;
    globalThis.tjs = { readFile: async (path) => new TextEncoder().encode(texts[path.replace(/^\.\//, '')]) };
    const session = new AppletSession('s', 'applet.json');
    try {
      await session.load();
      for (const step of steps) {
        if (step.action) void session.sendAction(step.action, step.args);
        else if (step.set) await session.setValue(step.set, step.value);
        else if (step.message) {
          await until(() => session.activeModal);
          assert.equal(session.activeModal?.message, step.message);
          session.respondToModal(session.activeModal.id, step.answer);
        } else {
          const seen = () => Object.fromEntries(Object.keys(step.values).map((key) => [key, session.values[key]]));
          await until(() => JSON.stringify(seen()) === JSON.stringify(step.values));
          assert.deepEqual(seen(), step.values);
        }
      }
    } finally {
      session.close();
      delete globalThis.Worker;
      delete globalThis.tjs;
    }
  });
}
