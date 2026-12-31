/**
 * The module `os`, for the cores written in JavaScript.
 *
 * @wk-id applet-os-module-ts
 * @wk-tags typescript, os, battery, locale, theme, network, clipboard
 * @wk-categories applet-lifecycle
 *
 * The answers are those of `OsFeatureModule.kt`, see [[law-core-contracts]]. Each runtime brings its own OsProvider.
 * The clipboard can be written, but not read.
 */

/** The names are those that applets use in osSubscribe. */
export type OsValue = 'battery' | 'locale' | 'theme' | 'network';

/** What a runtime can tell about the device that shows the applet. */
export interface OsProvider {
  /** The fields of the answer, or null when the device does not tell. */
  read(value: OsValue): Promise<object | null>;
  /** Calls [onChange] when the value may have changed, until the returned function is called. */
  watch(value: OsValue, onChange: () => void): () => void;
  setClipboard(text: string): Promise<boolean>;
}

export const OS_FUNCTIONS = ['osGetBattery', 'osGetLocale', 'osGetTheme', 'osGetNetwork', 'osSetClipboard', 'osSubscribe', 'osUnsubscribe'];

/** By value: how a failure calls it, and the fields of every answer. */
const VALUES: Record<OsValue, [string, string[]]> = {
  battery: ['Battery', ['level', 'charging']],
  locale: ['Locale', ['locale', 'language', 'region']],
  theme: ['Theme', ['theme']],
  network: ['Network state', ['connected', 'type']],
};
const GETTERS: Record<string, OsValue> = { osGetBattery: 'battery', osGetLocale: 'locale', osGetTheme: 'theme', osGetNetwork: 'network' };

const failure = (error: string, fields: string[] = []) => ({ success: false, ...Object.fromEntries(fields.map((it) => [it, null])), error });
const isOsValue = (value: unknown): value is OsValue => typeof value === 'string' && Object.keys(VALUES).includes(value);

/** Null for a locale without a language, such as C or POSIX. */
export function localeFields(raw: string | null | undefined) {
  const [language, ...rest] = (raw ?? '').trim().split(/[.@]/)[0].split(/[-_]/);
  if (!/^[a-z]{2,3}$/i.test(language) || language.toLowerCase() === 'und') return null;
  const region = rest.find((part) => /^([a-z]{2}|\d{3})$/i.test(part));
  return { locale: [language.toLowerCase(), ...rest].join('-'), language: language.toLowerCase(), region: region?.toUpperCase() ?? null };
}

export class OsModule {
  os: OsProvider;
  callScript: (name: string, answer: object) => unknown;
  /** Of the current feature, by value and name of the function. */
  stops = new Map<string, () => void>();

  /** @param callScript Calls a function of the feature script. */
  constructor(os: OsProvider, callScript: (name: string, answer: object) => unknown) {
    this.os = os;
    this.callScript = callScript;
  }

  async call(name: string, [first, second]: unknown[]): Promise<object> {
    if (GETTERS[name]) return this.read(GETTERS[name]);
    switch (name) {
      case 'osSetClipboard': {
        if (typeof first !== 'string') return failure('osSetClipboard needs a string');
        const done = await this.os.setClipboard(first).catch(() => false);
        return done ? { success: true, error: null } : failure('Clipboard is not available on this device');
      }
      case 'osSubscribe':
        if (!isOsValue(first) || typeof second !== 'string' || !second) {
          return failure('osSubscribe needs battery, locale, theme or network, and the name of a function');
        }
        this.subscribe(first, second);
        return { success: true, error: null };
      case 'osUnsubscribe':
        if (!isOsValue(first)) return failure('osUnsubscribe needs battery, locale, theme or network');
        for (const [key, stop] of this.stops) {
          if (typeof second === 'string' ? key === `${first} ${second}` : key.startsWith(`${first} `)) stop();
        }
        return { success: true, error: null };
      default:
        throw new Error(`Unknown function '${name}'`);
    }
  }

  clear() {
    for (const stop of this.stops.values()) stop();
  }

  async read(value: OsValue): Promise<object> {
    const [what, fields] = VALUES[value];
    const values = await this.os.read(value).catch(() => null);
    return values ? { success: true, ...values, error: null } : failure(`${what} is not available on this device`, fields);
  }

  /** Calls the function with the current answer, and again with each answer that differs from the last. */
  subscribe(value: OsValue, handler: string) {
    const key = `${value} ${handler}`;
    if (this.stops.has(key)) return;
    let last = '';
    let reading = Promise.resolve();
    const check = () => {
      reading = reading.then(async () => {
        const answer = await this.read(value);
        const text = JSON.stringify(answer);
        if (text === last || this.stops.get(key) !== stop) return;
        last = text;
        this.callScript(handler, answer);
      });
    };
    const unwatch = this.os.watch(value, check);
    const stop = () => {
      this.stops.delete(key);
      unwatch();
    };
    this.stops.set(key, stop);
    check();
  }
}
