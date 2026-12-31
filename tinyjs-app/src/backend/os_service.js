/**
 * @wk-id tinyjs/os-service
 * @wk-title Device Information & Clipboard (os_service.js)
 * @wk-tags tinyjs, os, battery, locale, theme, network, clipboard
 * @wk-categories tinyjs-runtime
 *
 * # Device Information & Clipboard
 *
 * The functions of the module `os`. Applets get them only when the manifest lists a module with this type.
 * The answers have the same fields as those of `OsFeatureModule.kt`, see [[law-core-contracts]].
 * The clipboard can be written, but not read.
 * Subscriptions ask every few seconds and call the function of the feature script when the answer differs.
 */

export const OS_FUNCTIONS = ['osGetBattery', 'osGetLocale', 'osGetTheme', 'osGetNetwork', 'osSetClipboard', 'osSubscribe', 'osUnsubscribe'];

/** Null for a locale without a language, such as C or POSIX. */
export function localeFields(raw) {
  const [language, ...rest] = (raw || '').trim().split(/[.@]/)[0].split(/[-_]/);
  if (!/^[a-z]{2,3}$/i.test(language) || language.toLowerCase() === 'und') return null;
  const region = rest.find((part) => /^([a-z]{2}|\d{3})$/i.test(part));
  return {
    locale: [language.toLowerCase(), ...rest].join('-'),
    language: language.toLowerCase(),
    region: region ? region.toUpperCase() : null
  };
}

/** By the name of the network adapter. macOS calls both Wi-Fi and Ethernet en*. */
export function networkType(name, isMac) {
  if (/^wl|^wi-?fi|^wireless/i.test(name)) return 'wifi';
  if (/^ww|^cellular/i.test(name)) return 'cellular';
  if (/^e/i.test(name) && !isMac) return 'ethernet';
  return null;
}

async function battery(app) {
  const state = await app.system.battery();
  return state && { level: state.percent === null ? null : Math.round(state.percent), charging: state.plugged };
}

async function locale(app) {
  const known = await app.system.locale(); // null on Windows and Linux
  if (known) return localeFields(known.system[0] || known.language);
  if (!app.system.isWindows()) return localeFields(tjs.env.LC_ALL || tjs.env.LC_MESSAGES || tjs.env.LANG);
  const query = app.spawnHidden(['reg', 'query', 'HKCU\\Control Panel\\International', '/v', 'LocaleName'], { stdout: 'pipe', stderr: 'ignore' });
  const output = await query.stdout.text();
  return localeFields(output.match(/REG_SZ\s+(\S+)/)?.[1]);
}

async function theme(app) {
  const state = await app.theme.get();
  return state && { theme: state.dark ? 'dark' : 'light' };
}

/** Virtual adapters are always up, so this looks for a route instead. Connecting a UDP socket sends nothing. */
async function network(app) {
  for (const address of ['8.8.8.8', '2001:4860:4860::8888']) {
    try {
      const socket = await tjs.connect('udp', address, 53);
      const { localAddress } = await socket.opened;
      socket.close();
      const adapter = tjs.system.networkInterfaces.find((it) => it.address === localAddress);
      return { connected: true, type: adapter ? networkType(adapter.name, app.system.isMacOS()) : null };
    } catch (_) {
      // No route to this address.
    }
  }
  return { connected: false, type: 'none' };
}

const readers = {
  osGetBattery: ['Battery', ['level', 'charging'], battery],
  osGetLocale: ['Locale', ['locale', 'language', 'region'], locale],
  osGetTheme: ['Theme', ['theme'], theme],
  osGetNetwork: ['Network state', ['connected', 'type'], network],
  osSetClipboard: ['Clipboard', [], async (app, text) => (app.clipboard.write({ text }) ? {} : null)]
};

const getters = { battery: 'osGetBattery', locale: 'osGetLocale', theme: 'osGetTheme', network: 'osGetNetwork' };

/** The subscriptions of the current feature. */
export class OsSubscriptions {
  /**
   * @param call Calls a function of the feature script: (name, args) => Promise
   * @param interval Milliseconds between two reads of a value. Reading the locale starts a program on Windows.
   */
  constructor(app, call, interval = (value) => (value === 'theme' || value === 'network' ? 5000 : 30000)) {
    Object.assign(this, { app, call, interval, stops: new Map() }); // value and function -> stop
  }

  subscribe(value, handler) {
    if (!Object.hasOwn(getters, value) || typeof handler !== 'string' || !handler) {
      return { success: false, error: 'osSubscribe needs battery, locale, theme or network, and the name of a function' };
    }
    const key = `${value} ${handler}`;
    if (!this.stops.has(key)) {
      let timer = null;
      let stopped = false;
      let last = null;
      const read = async () => {
        const answer = await callOs(this.app, getters[value]);
        if (stopped) return;
        const text = JSON.stringify(answer);
        if (text !== last) {
          last = text;
          await Promise.resolve(this.call(handler, [answer])).catch((err) => console.error(`[OsModule] ${handler} failed:`, err));
        }
        if (!stopped) timer = setTimeout(read, this.interval(value));
      };
      this.stops.set(key, () => {
        stopped = true;
        clearTimeout(timer);
      });
      timer = setTimeout(read, 0);
    }
    return { success: true, error: null };
  }

  unsubscribe(value, handler) {
    if (!Object.hasOwn(getters, value)) {
      return { success: false, error: 'osUnsubscribe needs battery, locale, theme or network' };
    }
    for (const [key, stop] of this.stops) {
      if (typeof handler === 'string' ? key === `${value} ${handler}` : key.startsWith(`${value} `)) {
        stop();
        this.stops.delete(key);
      }
    }
    return { success: true, error: null };
  }

  clear() {
    for (const stop of this.stops.values()) stop();
    this.stops.clear();
  }
}

/** @param app The app object of TinyJS, or null in tests without a window. */
export async function callOs(app, name, args = []) {
  if (name === 'osSetClipboard' && typeof args[0] !== 'string') {
    return { success: false, error: 'osSetClipboard needs a string' };
  }
  const [what, fields, read] = readers[name];
  const values = await Promise.resolve().then(() => read(app, args[0])).catch(() => null);
  if (values) return { success: true, ...values, error: null };
  return {
    success: false,
    ...Object.fromEntries(fields.map((field) => [field, null])),
    error: `${what} is not available on this device`
  };
}
