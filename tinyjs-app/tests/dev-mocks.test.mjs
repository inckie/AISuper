import assert from 'node:assert/strict';
import { test } from 'node:test';

test('dev/mocks.json gives rules, and a change while the app runs counts', async () => {
  let text = '[{ "target": "httpGet", "result": "first" }]';
  let changed;
  const paths = [];
  globalThis.tjs = {
    readFile: async (path) => {
      paths.push(path);
      if (text === null) throw new Error('ENOENT');
      return new TextEncoder().encode(text);
    },
    watch: (_, handler) => { changed = handler; }
  };
  const settle = () => new Promise((resolve) => setTimeout(resolve, 5));
  try {
    const { mocks, watchRules } = await import('../dev/mocks.js');
    await watchRules();
    assert.match(paths[0], /[^/]\/tinyjs-app\/dev\/mocks\.json$/);
    assert.equal(mocks.resolve('httpGet', {}).result, 'first');
    for (const [next, results] of [
      ['[{ "target": "httpGet", "result": "second" }]', ['second']],
      ['[{ "target": ', ['second']], // Half written
      [null, []]
    ]) {
      text = next;
      changed('mocks.json', 'change');
      await settle();
      assert.deepEqual(mocks.list().map((it) => it.result), results);
    }
  } finally {
    delete globalThis.tjs;
  }
});
