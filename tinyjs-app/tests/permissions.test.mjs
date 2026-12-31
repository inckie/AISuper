import assert from 'node:assert/strict';
import { mkdir, mkdtemp, readFile, writeFile } from 'node:fs/promises';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { test } from 'node:test';
import { AppletSession } from '../src/backend/applet_session.js';
import { PermissionFile } from '../src/backend/permission_file.js';
import { NATIVE_MODULES } from '../src/backend/shared/nativeModules.js';
import { PermissionStore } from '../src/backend/shared/permissions.js';
import { WebWorker } from './web_worker.mjs';

// ProtectedModulesTest.kt expects the same from the Kotlin core.

const until = async (check) => {
  for (let i = 0; i < 200; i++) {
    const value = check();
    if (value) return value;
    await new Promise((resolve) => setTimeout(resolve, 10));
  }
  throw new Error(`Never happened: ${check}`);
};

test('protected functions ask first, also while the applet starts', async () => {
  const dir = await mkdtemp(join(tmpdir(), 'permissions-'));
  const refused = '{"success":false,"error":"Permission denied by the user"}';
  await writeFile(join(dir, 'applet.json'), JSON.stringify({
    id: 'files', name: 'Files', entryFeature: 'main',
    features: { main: { script: 'main.js', modules: [{ type: 'jsModule', name: 'files', script: 'files.js' }] } }
  }));
  await writeFile(join(dir, 'files.js'), `
    registerExports('files', ['list', { name: 'remove', description: 'Deletes a file', sensitivity: 'destructive' }]);
    var left = ['a', 'b'];
    function list() { return left; }
    function secret() { return 'secret'; }
    function remove(path) { left = left.filter((it) => it !== path); return left.length; }`);
  await writeFile(join(dir, 'main.js'), `
    async function remove() { var mine = confirm('Mine'); setValue('out', JSON.stringify(await files_remove('a'))); setValue('mine', await mine); }
    async function list() { setValue('list', await files_list()); }
    async function load() { setValue('http', await httpRequestRaw('GET', 'http://127.0.0.1:1/')); }
    async function initialize() { await remove(); }`);

  const store = new PermissionStore(new PermissionFile(), NATIVE_MODULES.permissionLabels);
  globalThis.Worker = WebWorker;
  globalThis.tjs = { readFile: (path) => readFile(path) };
  const session = new AppletSession('s', join(dir, 'applet.json'), null, null, store);
  try {
    // The script cannot close the question with a dialog of its own: both wait for their answers.
    const answer = async (confirmed) => {
      const { id, message } = await until(() => session.activeModal);
      session.respondToModal(id, confirmed);
      return message;
    };
    const loading = session.load();
    assert.deepEqual(new Set([await answer(false), await answer(false)]), new Set(['Mine', '"Files" wants to run files.remove.\n\nDeletes a file']));
    await loading;
    assert.equal(session.values.out, refused);
    assert.equal(session.values.mine, false);
    await session.sendAction('list');
    assert.deepEqual(session.values.list, ['a', 'b']);

    const again = session.sendAction('remove');
    await answer(true);
    await answer(true);
    await again;
    assert.equal(session.values.out, '1');

    await assert.rejects(session.handleSyncRpc('callModule', ['files', 'secret', []]), /no exported function/);
    await store.setGrant('files', 'network', 'deny');
    await session.sendAction('load');
    assert.deepEqual(JSON.parse(session.values.http), { status: 0, error: 'Permission denied by the user' });
    assert.deepEqual((await store.list())[0].permissions.map((it) => [it.id, it.grant]), [['network', 'deny'], ['files.destructive', 'ask']]);
  } finally {
    session.close();
    delete globalThis.Worker;
    delete globalThis.tjs;
  }
});

test('choices survive a restart', async () => {
  const dir = join(await mkdtemp(join(tmpdir(), 'permissions-')), '.aisuper');
  globalThis.tjs = { readFile: (path) => readFile(path), writeFile: (path, data) => writeFile(path, data), makeDir: (path, options) => mkdir(path, options) };
  try {
    const store = () => new PermissionStore(new PermissionFile(dir), {});
    await store().setGrant('a', 'location', 'deny');
    assert.deepEqual((await store().get('a')).grants, { location: 'deny' });
  } finally {
    delete globalThis.tjs;
  }
});
