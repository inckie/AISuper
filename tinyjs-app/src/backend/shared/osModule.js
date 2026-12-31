// A copy of packages/rpc-core-ts/src/osModule.ts. Do not edit: run `npm run sync-template` in modules-ts.
/** The names are those that applets use in osSubscribe. */

/** What a runtime can tell about the device that shows the applet. */

export const OS_FUNCTIONS = ['osGetBattery', 'osGetLocale', 'osGetTheme', 'osGetNetwork', 'osSetClipboard', 'osSubscribe', 'osUnsubscribe'];

/** By value: how a failure calls it, and the fields of every answer. */
const VALUES                                      = {
  battery: ['Battery', ['level', 'charging']],
  locale: ['Locale', ['locale', 'language', 'region']],
  theme: ['Theme', ['theme']],
  network: ['Network state', ['connected', 'type']],
};
const GETTERS                          = { osGetBattery: 'battery', osGetLocale: 'locale', osGetTheme: 'theme', osGetNetwork: 'network' };

const failure = (error        , fields           = []) => ({ success: false, ...Object.fromEntries(fields.map((it) => [it, null])), error });
const isOsValue = (value         )                   => typeof value === 'string' && Object.keys(VALUES).includes(value);

/** Null for a locale without a language, such as C or POSIX. */
export function localeFields(raw                           ) {
  const [language, ...rest] = (raw ?? '').trim().split(/[.@]/)[0].split(/[-_]/);
  if (!/^[a-z]{2,3}$/i.test(language) || language.toLowerCase() === 'und') return null;
  const region = rest.find((part) => /^([a-z]{2}|\d{3})$/i.test(part));
  return { locale: [language.toLowerCase(), ...rest].join('-'), language: language.toLowerCase(), region: region?.toUpperCase() ?? null };
}

export class OsModule {
  os            ;
  callScript                                           ;
  /** Of the current feature, by value and name of the function. */
  stops = new Map                    ();

  /** @param callScript Calls a function of the feature script. */
  constructor(os            , callScript                                           ) {
    this.os = os;
    this.callScript = callScript;
  }

  async call(name        , [first, second]           )                  {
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

  async read(value         )                  {
    const [what, fields] = VALUES[value];
    const values = await this.os.read(value).catch(() => null);
    return values ? { success: true, ...values, error: null } : failure(`${what} is not available on this device`, fields);
  }

  /** Calls the function with the current answer, and again with each answer that differs from the last. */
  subscribe(value         , handler        ) {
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
