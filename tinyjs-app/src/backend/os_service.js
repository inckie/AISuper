/**
 * @wk-id tinyjs/os-service
 * @wk-title Device Information & Clipboard (os_service.js)
 * @wk-tags tinyjs, os, battery, locale, theme, network, clipboard
 * @wk-categories tinyjs-runtime
 *
 * # Device Information & Clipboard
 *
 * What TinyJS knows about the device, for the module `os`. The functions and their answers are in the shared
 * `osModule.js`.
 * There are no events for changes, so subscriptions ask every few seconds.
 */
import { localeFields } from './shared/osModule.js';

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

export class TinyOsProvider {
  /**
   * @param app The app object of TinyJS, or null in tests without a window.
   * @param interval Milliseconds between two reads of a value. Reading the locale starts a program on Windows.
   */
  constructor(app, interval = (value) => (value === 'theme' || value === 'network' ? 5000 : 30000)) {
    Object.assign(this, { app, interval });
  }

  async read(value) {
    return { battery, locale, theme, network }[value](this.app);
  }

  watch(value, onChange) {
    const timer = setInterval(onChange, this.interval(value));
    return () => clearInterval(timer);
  }

  async setClipboard(text) {
    return this.app.clipboard.write({ text });
  }
}
