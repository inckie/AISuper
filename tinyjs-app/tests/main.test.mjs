import assert from 'node:assert/strict';
import { mkdtemp, readFile, stat, writeFile } from 'node:fs/promises';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { test } from 'node:test';

test('an applet passed on startup is started once', async () => {
  const dir = await mkdtemp(join(tmpdir(), 'main-'));
  await writeFile(join(dir, 'applet.json'), JSON.stringify({ id: 'once', name: 'Once', features: {} }));
  globalThis.tjs = {
    args: ['aisuper.exe', dir],
    readFile,
    stat: async (path) => ({ isDirectory: (await stat(path)).isDirectory() }),
    watch: () => {}
  };
  try {
    const { init, onOpenFiles } = await import('../src/backend/main.js');
    const created = [];
    const app = { push: (name, payload) => { if (name === 'session_created') created.push(payload.id); } };
    // What TinyJS does with a path on its command line.
    init(app);
    await onOpenFiles([dir], app);
    await new Promise((resolve) => setTimeout(resolve, 100));
    assert.equal(created.length, 1);
  } finally {
    delete globalThis.tjs;
  }
});
