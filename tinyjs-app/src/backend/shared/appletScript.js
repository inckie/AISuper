// A copy of packages/rpc-core-ts/src/appletScript.ts. Do not edit: run `npm run sync-template` in modules-ts.
import { xmlParse } from './xml.js';

/** The value as JSON keeps it, so that neither side sees later changes of the other. */
export function copyOf(value         )      {
  if (typeof value === 'string' || typeof value === 'boolean') return value;
  const text = JSON.stringify(value);
  return text === undefined ? null : JSON.parse(text);
}

export const messageOf = (error     )         => error?.message ?? String(error);

/** Calls to the other side of a worker that wait for their answer. */
export class PendingCalls {
  last = 0;
  waiting = new Map                                                                               ();

  send(post                      )               {
    const id = ++this.last;
    return new Promise((resolve, reject) => {
      this.waiting.set(id, { resolve, reject });
      try {
        post(id);
      } catch (err     ) {
        this.waiting.delete(id);
        reject(err);
      }
    });
  }

  settle({ id, value, error }                                                 ) {
    const call = this.waiting.get(id);
    this.waiting.delete(id);
    if (error === undefined) call?.resolve(value);
    else call?.reject(new Error(error));
  }

  /** The other side is gone: everybody gets the error, or null without one. */
  end(error        ) {
    for (const { resolve, reject } of this.waiting.values()) error ? reject(error) : resolve(null);
    this.waiting.clear();
  }
}

/** What the session answers about themes and frameworks. A runtime can add its own fields. */

const SESSION_FUNCTIONS = [
  'launchFeature',
  ...['storage', 'persistentStorage'].flatMap((area) => ['Get', 'Put', 'Delete', 'GetObject', 'PutObject'].map((it) => area + it)),
];

const stripUseStrict = (code        ) => code.replace(/^((?:\s|\/\/[^\r\n]*|\/\*[\s\S]*?\*\/)*)["']use strict["'];?/i, '$1');

/** @param host Can still change until the message `init` is received. */
export function createAppletScript(host            )               {
  const globals = globalThis       ;
  const pending = new PendingCalls();
  let ui          = { theme: '', framework: '' };
  let isModule = false;
  let isLoaded = false;

  const request = (method        , args           ) =>
    pending.send((id) => host.post({ type: 'call', id, method, args: copyOf(args) }));
  const call = (method        , args           ) => (host.callNow ? host.callNow(method, args) : request(method, args));
  const addFunctions = (names          ) => {
    for (const name of names) globals[name] = (...args           ) => call(name, args);
  };

  const values = new Map                 ();
  const subscriptions = new Map                                           ();
  let lastSubscription = 0;
  let lastCall                   = Promise.resolve();

  /** A feature script gets one call at a time, also while one waits for a dialog. A module answers several at once. */
  function inTurn(run                     ) {
    lastCall = isModule ? run() : lastCall.then(run);
  }

  /** Calls them one after the other when the script that set the value is done. */
  function notifySubscribers(key        , value         ) {
    const called = [...subscriptions.values()].filter((it) => it.key === key);
    if (called.length === 0) return;
    setTimeout(() => {
      for (const { callback } of called) {
        inTurn(async () => {
          try {
            await globals[callback]?.(key, copyOf(value));
          } catch (err) {
            console.error(`[Applet] ${callback} failed for the value '${key}':`, err);
          }
        });
      }
    }, 0);
  }

  /** Only feature scripts have values and layouts. */
  function addValues() {
    globals.getValue = (key        ) => (host.callNow ? host.callNow('getValue', [key]) : copyOf(values.has(key) ? values.get(key) : ''));
    globals.setValue = (key        , value         ) => {
      const plain = copyOf(value);
      values.set(key, plain);
      host.post({ type: 'set_value', key, value: plain });
      notifySubscribers(key, plain);
    };
    globals.subscribeValue = (key        , callback        ) => {
      subscriptions.set(++lastSubscription, { key, callback });
      return lastSubscription;
    };
    globals.unsubscribeValue = (id        ) => void subscriptions.delete(id);
    addFunctions(['setLayout']);
  }

  /** The answer brings the new state, because a script that waits gets no messages before it goes on. */
  function changeUi(method        , id         ) {
    const apply = (answer     ) => {
      ui = answer.ui;
      return answer.done;
    };
    const answer      = call(method, [id ?? null]);
    return typeof answer?.then === 'function' ? answer.then(apply) : apply(answer);
  }

  function init(message     ) {
    isModule = message.isModule === true;
    ui = message.ui;
    if (!isModule) addValues();
    addFunctions([...SESSION_FUNCTIONS, ...message.functions]);

    globals.getFeatures = () => copyOf(message.features);
    globals.getAvailableThemes = () => copyOf(message.themes);
    globals.getCurrentTheme = () => ui.theme;
    globals.setCurrentTheme = (id                ) => changeUi('setCurrentTheme', id);
    globals.getAvailableFrameworks = () => copyOf(message.frameworks);
    globals.getCurrentFramework = () => ui.framework;
    globals.setCurrentFramework = (id        ) => changeUi('setCurrentFramework', id);

    // Never with callNow: two dialogs can be open at once.
    globals.confirm = (...args           ) => request('confirm', args);
    globals.showConfirmation = globals.confirm;
    globals.confirmation = globals.confirm;

    /** Names, or objects that also describe the function. The feature script gets what is announced here. */
    globals.registerExports = (_module        , exported         ) => host.post({ type: 'exports', exports: copyOf(exported) });

    globals.jsonParse = (text        ) => {
      try {
        return JSON.parse(text);
      } catch {
        return null;
      }
    };
    globals.xmlParse = xmlParse;
    globals.consoleLog = (...args           ) => console.log('[Applet]', ...args);
    globals.consoleError = (...args           ) => console.error('[Applet]', ...args);
  }

  /** Runs [work] and sends its result, or its error. */
  async function answer(id        , work               ) {
    try {
      const value = copyOf(await work());
      host.post({ type: 'answer', id, value });
    } catch (err) {
      console.error('[Applet]', err);
      host.post({ type: 'answer', id, error: messageOf(err) });
    }
  }

  function load({ script, modules }                                                                    ) {
    for (const { name, exports } of modules) {
      for (const it of exports) globals[`${name}_${it}`] = (...args           ) => call('callModule', [name, it, args]);
    }
    (0, eval)(stripUseStrict(script));
    isLoaded = true;
  }

  async function invoke(name        , args           ) {
    if (!isLoaded) return null;
    if (typeof globals[name] === 'function') {
      const result = await globals[name](...args);
      return isModule ? result : null; // Nobody asks what an action returned.
    }
    if (isModule) throw new Error(`'${name}' is not defined`);
    if (name !== 'initialize') console.warn(`[Applet] There is no function '${name}'`);
    return null;
  }

  function receive(message     ) {
    switch (message?.type) {
      case 'init':
        return init(message);
      case 'functions':
        return addFunctions(message.names);
      case 'load':
        return void answer(message.id, () => load(message));
      case 'invoke':
        return inTurn(() => answer(message.id, () => invoke(message.name, message.args)));
      case 'value_changed':
        values.set(message.key, message.value);
        return notifySubscribers(message.key, message.value);
      case 'ui':
        ui = message.ui;
        return;
      case 'answer':
        return pending.settle(message);
    }
  }

  return {
    receive,
    request,
    get ui() {
      return ui;
    },
  };
}
