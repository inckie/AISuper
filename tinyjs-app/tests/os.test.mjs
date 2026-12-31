import assert from 'node:assert/strict';
import { mkdtemp, readFile, writeFile } from 'node:fs/promises';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { test } from 'node:test';
import { Worker as NodeWorker } from 'node:worker_threads';
import { AppletSession } from '../src/backend/applet_session.js';
import { OS_FUNCTIONS, OsSubscriptions, callOs, localeFields, networkType } from '../src/backend/os_service.js';

// OsFeatureModuleTest.kt expects the same answers from the Kotlin core.

const app = (clipboard = []) => ({
  system: {
    battery: async () => ({ percent: 85, charging: false, plugged: false }),
    locale: async () => ({ language: 'en', system: ['en-US'] }),
    isWindows: () => false,
    isMacOS: () => false
  },
  theme: { get: async () => ({ dark: true }) },
  clipboard: { write: ({ text }) => Boolean(clipboard.push(text)) }
});

const withTjs = async (tjs, action) => {
  globalThis.tjs = tjs;
  try {
    return await action();
  } finally {
    delete globalThis.tjs;
  }
};

test('answers with what the platform tells', async () => {
  const clipboard = [];
  const fake = app(clipboard);
  assert.deepEqual(await callOs(fake, 'osGetBattery'), { success: true, level: 85, charging: false, error: null });
  assert.deepEqual(await callOs(fake, 'osGetLocale'), { success: true, locale: 'en-US', language: 'en', region: 'US', error: null });
  assert.deepEqual(await callOs(fake, 'osGetTheme'), { success: true, theme: 'dark', error: null });
  assert.deepEqual(await callOs(fake, 'osSetClipboard', ['hi']), { success: true, error: null });
  assert.deepEqual(clipboard, ['hi']);

  const system = { networkInterfaces: [{ name: 'Wi-Fi', address: '10.0.0.2' }] };
  const connect = async () => ({ opened: Promise.resolve({ localAddress: '10.0.0.2' }), close() {} });
  assert.deepEqual(await withTjs({ system, connect }, () => callOs(fake, 'osGetNetwork')), { success: true, connected: true, type: 'wifi', error: null });
  const offline = async () => { throw new Error('ENETUNREACH'); };
  assert.deepEqual(await withTjs({ system, connect: offline }, () => callOs(fake, 'osGetNetwork')), { success: true, connected: false, type: 'none', error: null });
});

test('says what is not available', async () => {
  const none = 'is not available on this device';
  assert.deepEqual(await callOs(null, 'osGetBattery'), { success: false, level: null, charging: null, error: `Battery ${none}` });
  assert.deepEqual(await callOs(null, 'osGetLocale'), { success: false, locale: null, language: null, region: null, error: `Locale ${none}` });
  assert.deepEqual(await callOs(null, 'osGetTheme'), { success: false, theme: null, error: `Theme ${none}` });
  assert.deepEqual(await callOs(null, 'osSetClipboard', ['hi']), { success: false, error: `Clipboard ${none}` });
  for (const args of [[], [null], [5]]) {
    assert.deepEqual(await callOs(app(), 'osSetClipboard', args), { success: false, error: 'osSetClipboard needs a string' });
  }
});

test('calls the subscriber first and on every change', async () => {
  const fake = app();
  let percent = 85;
  fake.system.battery = async () => (percent === null ? null : { percent, plugged: false });
  const events = [];
  const subscriptions = new OsSubscriptions(fake, async (name, [answer]) => events.push([name, answer.level]), () => 5);
  const wait = () => new Promise((resolve) => setTimeout(resolve, 60));
  const done = { success: true, error: null };

  assert.deepEqual(subscriptions.subscribe('battery', 'onBattery'), done);
  assert.deepEqual(subscriptions.subscribe('battery', 'onBattery'), done); // The same one again changes nothing.
  await wait();
  assert.deepEqual(events, [['onBattery', 85]]);
  percent = 86;
  await wait();
  percent = null;
  await wait();
  assert.deepEqual(events, [['onBattery', 85], ['onBattery', 86], ['onBattery', null]]);

  assert.deepEqual(subscriptions.unsubscribe('battery'), done);
  percent = 87;
  await wait();
  assert.equal(events.length, 3);

  for (const args of [[], ['battery'], ['clipboard', 'f'], ['constructor', 'f']]) {
    assert.deepEqual(subscriptions.subscribe(...args), { success: false, error: 'osSubscribe needs battery, locale, theme or network, and the name of a function' });
  }
  assert.deepEqual(subscriptions.unsubscribe(), { success: false, error: 'osUnsubscribe needs battery, locale, theme or network' });
});

test('reads the locale of Windows from the registry', async () => {
  const windows = app();
  windows.system.locale = async () => null;
  windows.system.isWindows = () => true;
  windows.spawnHidden = () => ({ stdout: { text: async () => '    LocaleName    REG_SZ    de-DE\r\n' } });
  assert.equal((await callOs(windows, 'osGetLocale')).locale, 'de-DE');
});

test('splits locales and names network types like the Kotlin core', () => {
  assert.deepEqual(localeFields('zh-Hant-TW'), { locale: 'zh-Hant-TW', language: 'zh', region: 'TW' });
  assert.deepEqual(localeFields('es-419'), { locale: 'es-419', language: 'es', region: '419' });
  assert.deepEqual(localeFields('en_US.UTF-8'), { locale: 'en-US', language: 'en', region: 'US' });
  assert.equal(localeFields('C.UTF-8'), null);
  assert.deepEqual(['wlp2s0', 'enp3s0', 'Ethernet 2', 'vEthernet (WSL)'].map((name) => networkType(name, false)), ['wifi', 'ethernet', 'ethernet', null]);
  assert.equal(networkType('en0', true), null);
});

/** Runs the real worker files in threads of Node, which has another interface for them. */
class WebWorker {
  constructor(url) {
    this.thread = new NodeWorker(
      `const { parentPort } = require('node:worker_threads');
       globalThis.postMessage = (data) => parentPort.postMessage(data);
       const ready = import(${JSON.stringify(url.href)});
       parentPort.on('message', async (data) => { await ready; globalThis.onmessage({ data }); });`,
      { eval: true }
    );
    this.thread.on('message', (data) => this.onmessage({ data }));
  }
  postMessage(data) { this.thread.postMessage(data); }
  terminate() { this.thread.terminate(); }
}

test('only features that declare the module get the functions, and their JS modules too', async () => {
  const dir = await mkdtemp(join(tmpdir(), 'os-applet-'));
  const js = { type: 'jsModule', name: 'helper', script: 'helper.js' };
  await writeFile(join(dir, 'applet.json'), JSON.stringify({
    id: 'os-test',
    entryFeature: 'without',
    features: { without: { script: 'main.js', modules: [js] }, with: { script: 'main.js', modules: [{ type: 'os', name: 'os' }, js] } }
  }));
  await writeFile(join(dir, 'main.js'), `async function initialize() {
    setValue('type', typeof osGetBattery);
    setValue('level', typeof osGetBattery === 'function' ? (await osGetBattery()).level : null);
    setValue('module', await helper_theme());
    if (typeof osSubscribe === 'function') await osSubscribe('theme', 'onTheme');
  }
  function onTheme(answer) { setValue('event', answer.theme); }`);
  await writeFile(join(dir, 'helper.js'), `registerExports('helper', ['theme']);
    async function theme() { return typeof osGetTheme === 'function' ? (await osGetTheme()).theme : 'none'; }`);

  globalThis.Worker = WebWorker;
  await withTjs({ readFile: (path) => readFile(path) }, async () => {
    const session = new AppletSession('s', join(dir, 'applet.json'), null, app());
    try {
      await session.load();
      assert.deepEqual(session.values, { type: 'undefined', level: null, module: 'none' });
      for (const name of OS_FUNCTIONS) await assert.rejects(session.handleSyncRpc(name, []), /type 'os'/);
      await session.launchFeature('with');
      await new Promise((resolve) => setTimeout(resolve, 100));
      assert.deepEqual(session.values, { type: 'function', level: 85, module: 'dark', event: 'dark' });
      await session.launchFeature('without');
      assert.equal(session.osSubscriptions.stops.size, 0);
    } finally {
      session.close();
      delete globalThis.Worker;
    }
  });
});
