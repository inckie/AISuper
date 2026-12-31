import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { test } from 'node:test';
import { MockRegistry } from '../../packages/diagnostics-ts/src/mocking.ts';
import { AppletSession } from '../src/backend/applet_session.js';
import { WebWorker } from './web_worker.mjs';

// CoreCasesTest.kt expects the same from the Kotlin core.
const cases = ['core-cases', 'mock-cases'].flatMap((file) =>
  JSON.parse(readFileSync(new URL(`../../packages/rpc-core-ts/tests/${file}.json`, import.meta.url), 'utf8')).cases);

const until = async (check) => {
  for (let i = 0; i < 300 && !check(); i++) await new Promise((resolve) => setTimeout(resolve, 10));
};

for (const { name, modules, features, files, mocks, steps } of cases) {
  test(name, async () => {
    const texts = { 'applet.json': JSON.stringify({ id: 'core', name: 'Core', entryFeature: 'main', modules, features }) };
    for (const [file, lines] of Object.entries(files)) texts[file] = lines.join('\n');
    globalThis.Worker = WebWorker;
    globalThis.tjs = { readFile: async (path) => new TextEncoder().encode(texts[path.replace(/^\.\//, '')]) };
    const session = new AppletSession('s', 'applet.json');
    if (mocks) {
      session.mocks = new MockRegistry();
      for (const rule of mocks) session.mocks.inject(rule);
    }
    try {
      await session.load();
      for (const step of steps) {
        if (step.action) void session.sendAction(step.action, step.args);
        else if (step.set) await session.setValue(step.set, step.value);
        else if (step.answers) {
          for (const left = { ...step.answers }; Object.keys(left).length > 0; ) {
            await until(() => session.activeModal);
            const { id, message } = session.activeModal ?? {};
            assert.ok(message in left, `Dialog '${message}', but expected ${Object.keys(left)}`);
            session.respondToModal(id, left[message]);
            delete left[message];
          }
        } else if ('layout' in step) {
          const seen = () => session.currentLayout?.layout.text ?? null;
          await until(() => seen() === step.layout);
          assert.equal(seen(), step.layout);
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
