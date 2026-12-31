import assert from 'node:assert/strict';
import { test } from 'node:test';
import { AppletSession } from '../src/backend/applet_session.js';

// PathInsideAppletTest.kt checks the same paths.
test('an applet stays inside its folder', () => {
  const session = new AppletSession('s', '/apps/mine/applet.json');
  for (const path of ['files/main.js', './files/main.js', '/files/main.js', 'files\\main.js', 'files/styles/../main.js']) {
    assert.equal(session.resolvePath(path), '/apps/mine/files/main.js', path);
  }
  for (const path of ['../main.js', 'files/../../main.js', '..\\main.js', '/../main.js', 'C:/main.js', 'C:\\main.js', '/C:/main.js']) {
    assert.throws(() => session.resolvePath(path), /outside/, path);
  }
});
