import assert from 'node:assert/strict';
import { test } from 'node:test';
import { AppletSession } from '../src/backend/applet_session.js';
import { resolveStorageScope } from '../src/backend/shared/storageScope.js';
import { StateStorage } from '../src/backend/storage.js';

const area = (scope, featureId = 'f', moduleId = 'm') => resolveStorageScope(scope, { featureId, moduleId });

test('no scope lets an applet read the values of another', () => {
  const scopes = ['applet', 'feature', 'module', 'module.global', 'Applet'];
  for (const [a, b] of [['mail', 'game'], ['a:b', 'a'], ['a', 'a:b']]) {
    const storage = new StateStorage();
    for (const scope of scopes) storage.put(a, area(scope), 'token', 'secret');
    for (const scope of scopes) {
      for (const key of ['token', 'b:token', 'b:f:token', 'f:token', 'f:m:token']) {
        assert.equal(storage.get(b, area(scope), key), null, `${b} read ${key} of ${a} with scope ${scope}`);
      }
    }
  }
});

test('an unknown scope is an error that names the valid ones', () => {
  for (const scope of ['global', 'aplet', '', undefined, null, 'constructor']) {
    assert.throws(() => area(scope), /applet, feature, module, module\.global/);
  }
});

test('data saved before the changes is found until the module changes it', () => {
  const storage = new StateStorage();
  storage.persistent.set('module:a:f:default:page', '7');
  storage.persistent.set('mod_global:a:default:token', 'old');
  storage.persistent.set('feature:a:f:tasks', [{ id: 1 }]);
  const [own, global] = [area('module', 'f', 'one'), area('module.global', 'f', 'one')];

  assert.equal(storage.get('a', own, 'page'), '7');
  assert.equal(storage.get('a', global, 'token'), 'old');
  assert.equal(storage.get('a', area('feature'), 'tasks'), '[{"id":1}]');
  storage.put('a', own, 'page', '8');
  assert.equal(storage.get('a', own, 'page'), '8');
  storage.delete('a', global, 'token');
  assert.equal(storage.get('a', global, 'token'), null);
  assert.equal(storage.get('a', area('module.global', 'f', 'two'), 'token'), 'old');
});

test('the session gives every module its own area, and none to the feature script', async () => {
  const session = new AppletSession('s', 'applet.json', () => {});
  session.currentFeatureId = 'f';
  for (const [scope, name] of ['module', 'module.global'].flatMap((it) => [[it, 'storage'], [it, 'persistentStorage']])) {
    await session.call(`${name}Put`, [scope, 'k', 'of one'], 'one');
    assert.equal(await session.call(`${name}Get`, [scope, 'k'], 'one'), 'of one');
    assert.equal(await session.call(`${name}Get`, [scope, 'k'], 'two'), null);
    await assert.rejects(session.call(`${name}Get`, [scope, 'k']), /only for modules/);
  }
});
