import assert from 'node:assert/strict';
import { test } from 'node:test';
import { AppletSession } from '../src/backend/applet_session.js';
import { StateStorage } from '../src/backend/storage.js';

const scopes = ['applet', 'feature', 'module', 'module.global', 'Applet', 'global', 'aplet', '', undefined, 'constructor'];
const attempt = (action) => {
  try {
    return action();
  } catch {
    return null;
  }
};

test('no scope lets an applet read the values of another', () => {
  for (const persistent of [true, false]) {
    for (const [a, b] of [['mail', 'game'], ['a:b', 'a'], ['a', 'a:b']]) {
      const storage = new StateStorage();
      for (const scope of scopes) {
        attempt(() => storage.putString(persistent, scope, { appletId: a, featureId: 'f', moduleName: 'm' }, 'token', 'secret'));
      }
      for (const scope of scopes) {
        for (const key of ['token', 'b:token', 'b:f:token', 'f:token', 'f:m:token']) {
          const read = attempt(() => storage.getString(persistent, scope, { appletId: b, featureId: 'f', moduleName: 'm' }, key));
          assert.equal(read, null, `${b} read ${key} of ${a} with scope ${scope}`);
        }
      }
    }
  }
});

test('an unknown scope is an error that names the valid ones and writes nothing', () => {
  const storage = new StateStorage();
  assert.throws(() => storage.putString(true, 'aplet', { appletId: 'a' }, 'k', 'v'), /applet, feature, module, module\.global/);
  assert.equal(storage.persistent.size, 0);
});

test('module data saved before the change is found until the module changes it', () => {
  const storage = new StateStorage();
  storage.persistent.set('module:a:f:default:page', '7');
  storage.persistent.set('mod_global:a:default:token', 'old');
  const one = { appletId: 'a', featureId: 'f', moduleName: 'one' };

  assert.equal(storage.getString(true, 'module', one, 'page'), '7');
  assert.equal(storage.getString(true, 'module.global', one, 'token'), 'old');
  storage.putString(true, 'module', one, 'page', '8');
  assert.equal(storage.getString(true, 'module', one, 'page'), '8');
  storage.delete(true, 'module.global', one, 'token');
  assert.equal(storage.getString(true, 'module.global', one, 'token'), null);
  assert.equal(storage.getString(true, 'module.global', { ...one, moduleName: 'two' }, 'token'), 'old');
});

test('the session gives every module its own area, and none to the feature script', async () => {
  const session = new AppletSession('s', 'applet.json', () => {});
  session.manifest = { id: 'a' };
  session.currentFeatureId = 'f';
  for (const scope of ['module', 'module.global']) {
    await session.handleSyncRpc('storagePut', [scope, 'k', 'of one'], 'one');
    assert.equal(await session.handleSyncRpc('storageGet', [scope, 'k'], 'one'), 'of one');
    assert.equal(await session.handleSyncRpc('storageGet', [scope, 'k'], 'two'), null);
    await assert.rejects(session.handleSyncRpc('storageGet', [scope, 'k']), /only for modules/);
  }
});
