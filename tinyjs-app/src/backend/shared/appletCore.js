// A copy of packages/rpc-core-ts/src/appletCore.ts. Do not edit: run `npm run sync-template` in modules-ts.
import { PendingCalls, copyOf, messageOf,              } from './appletScript.js';
import { NATIVE_MODULES } from './nativeModules.js';
import { OS_FUNCTIONS, OsModule,                 } from './osModule.js';
import {
  AppletPermissions,
  PERMISSION_DENIED,
  describeExports,
  describeModule,
  namedArgs,

} from './permissions.js';

import { resolveStorageScope,                  } from './storageScope.js';

/** The parts of a web worker that are used here. */

/** One worker with one script, as its owner sees it. `createAppletScript` runs inside. */
export class ScriptWorker {
  worker            ;
  /** The name of the module; undefined for a feature script. */
  module                    ;
  /** A module of the applet itself, which stays when the feature changes. */
  ofApplet         ;
  exports = new Map                          ();
  calls = new PendingCalls();
  isClosed = false;
  ready                   = Promise.resolve();

  /** @param onMessage Gets what is neither an answer nor a list of exports. */
  constructor(worker            , onMessage                                              , module         , ofApplet = false) {
    this.worker = worker;
    this.module = module;
    this.ofApplet = ofApplet;
    worker.onmessage = ({ data }) => {
      if (this.isClosed || !data) return;
      if (data.type === 'answer') this.calls.settle(data);
      else if (data.type === 'exports') {
        if (module !== undefined) for (const it of describeExports(module, data.exports)) this.exports.set(it.name, it);
      } else onMessage(data, this);
    };
  }

  post(message        ) {
    if (!this.isClosed) this.worker.postMessage(message);
  }

  request(message        )               {
    return this.isClosed ? Promise.resolve(null) : this.calls.send((id) => this.post({ ...message, id }));
  }

  /** @param modules The modules whose functions this script can call. */
  load(script        , modules                 = [])                   {
    return this.request({ type: 'load', script, modules: modules.map((it) => ({ name: it.module, exports: [...it.exports.keys()] })) });
  }

  /** Calls a function of the script. Null when the script ends before it answers. */
  invoke(name        , args            = [])               {
    return this.request({ type: 'invoke', name, args });
  }

  /** Answers a message of the type `call`. */
  async answer(id        , work               ) {
    try {
      this.post({ type: 'answer', id, value: (await work()) ?? null });
    } catch (err) {
      this.post({ type: 'answer', id, error: messageOf(err) });
    }
  }

  /** @param error For those that still wait. Without it they get null. */
  close(error        ) {
    this.isClosed = true;
    this.worker.terminate();
    this.calls.end(error);
  }
}

/** Where saved values are. They are strings, also those of the functions with "Object". */

const isJsModule = ({ type }                 ) => type === 'jsModule' || type === 'js';
const has = (object                    , key        ) => object !== undefined && Object.prototype.hasOwnProperty.call(object, key);
const STORAGE_FUNCTION = /^(storage|persistentStorage)(Get|Put|Delete)(Object)?$/;

/** A function of a native module, or undefined when this version does not know it. */
export function nativeMethod(type                                     , name        )                               {
  return describeModule(type, '', NATIVE_MODULES.modules[type]).methods.find((it) => it.name === name);
}

/** What functions answer that report their failures in the result. */
export const DENIED = { success: false, error: PERMISSION_DENIED };

export          class AppletCore {
  manifest                 = { id: 'unknown', name: '', entryFeature: '', features: {} };
  permissions                   ;
  permissionStore                 ;

  currentFeatureId = '';
  currentLayout                    = null;
  values                            = {};
  themes               = [];
  currentStyleId                = null;
  frameworks          ;
  currentFramework        ;
  /** Until the feature script is loaded. */
  isLoading = true;
  error                = null;

  /** Runs the feature script. */
  script                      = null;
  modules = new Map                      ();
  /** The modules that the current feature can use, those of the applet itself first. */
  declared                    = [];
  /** Goes up with every start of a feature, so that an older one that still loads stops. */
  launches = 0;
  isClosed = false;
  /** Open dialogs, the shown one first. */
  modals                                                                                    = [];
  lastModal = 0;
  transient = new Map                ();
  os                  = null;
  /** Answers calls of the scripts instead of the real function. Only a test or a development build sets it, never a script. */
  mocks                      = null;

  constructor(permissionStore                 , frameworks          ) {
    this.permissionStore = permissionStore;
    this.permissions = this.createPermissions();
    this.frameworks = frameworks;
    this.currentFramework = frameworks[0];
  }

  // What a runtime brings.

  /** Null when there is no such layout. */

  /** Something that the user sees has changed. */

  /** Called before the scripts of a feature start. */
  prepare()                          {}

  /** Functions of native modules that scripts have now. */
  nativeFunctions()           {
    return this.declaresOs() ? OS_FUNCTIONS : [];
  }

  /** The native modules to show on the permission screen. */
  nativeModules()                    {
    return this.declared.filter((it) => it.type === 'os');
  }

  /** A function that only this runtime has. */
  callNative(method        , _args           )          {
    throw new Error(`Unknown function '${method}'`);
  }

  /** A message that only this runtime has. */
  onMessage(_message     , _script              ) {}

  /** More fields for the message `init`. */
  initFields(_script              )         {
    return {};
  }

  /** What scripts know about themes and frameworks. */
  ui()          {
    return { theme: this.currentStyleId ?? '', framework: this.currentFramework };
  }

  /** @param id A theme of the applet, or null for none. */
  chooseTheme(id               ) {
    this.currentStyleId = id;
  }

  describe(modules                     , declared          )                {
    return this.permissions.describe(modules, declared);
  }

  // The applet.

  createPermissions()                    {
    return new AppletPermissions(this.manifest.id, this.manifest.name ?? '', this.permissionStore, (question) => this.openModal(question));
  }

  open(manifest                ) {
    this.manifest = manifest;
    this.permissions = this.createPermissions();
  }

  /** In the order of the manifest. A theme without a sheet is left out. */
  setThemes(sheets                                        ) {
    this.themes = Object.entries(this.manifest.styles ?? {}).flatMap(([id, style]) => {
      const sheet = sheets[id];
      return sheet ? [{ id, name: style.name ?? sheet.name ?? id, sheet }] : [];
    });
  }

  get currentStyleSheet()                    {
    return this.themes.find((it) => it.id === this.currentStyleId)?.sheet ?? null;
  }

  declaresOs()          {
    return this.declared.some((it) => it.type === 'os');
  }

  /** Done when `initialize` of the feature is. A feature that does not exist changes nothing. */
  async launchFeature(featureId        )                {
    if (this.isClosed) return;
    if (!has(this.manifest.features, featureId)) {
      console.warn(`[AppletCore] Feature '${featureId}' not found`);
      return;
    }
    const feature = this.manifest.features[featureId];
    this.endFeature();
    const launch = ++this.launches;
    this.currentFeatureId = featureId;
    this.values = {};
    this.isLoading = true;
    this.error = null;
    const ofApplet = this.manifest.modules ?? [];
    this.declared = [...ofApplet, ...(feature.modules ?? []).filter((it) => !ofApplet.some((other) => other.name === it.name))];
    try {
      await this.runFeature(featureId, feature, () => launch !== this.launches);
    } catch (err) {
      if (launch === this.launches) this.fail(err);
    }
  }

  async runFeature(featureId        , feature                  , isOver               ) {
    const path = feature.layout || Object.values(feature.layouts ?? {})[0];
    const layout = path ? await this.readLayout(path) : null;
    if (isOver()) return;
    this.currentLayout = layout;
    this.notify(`loading:${featureId}`);

    await this.prepare();
    if (isOver()) return;
    const modules = await Promise.all(this.declared.filter(isJsModule).map((it) => this.loadModule(it)));
    if (isOver()) return;
    await this.describeModules(modules);
    const text = await this.readScript(feature.script, featureId, false);
    if (isOver()) return;

    this.script = this.startScript();
    const loaded = this.script.load(text, modules);
    // Sent at once, so that no action comes first.
    const initialized = this.script.invoke('initialize').then(() => null, (err) => ({ err }));
    await loaded;
    if (isOver()) return;
    this.isLoading = false;
    this.notify(`loaded:${featureId}`);
    const failure = await initialized;
    if (failure) throw failure.err;
    if (!isOver()) this.notify(`launch:${featureId}`);
  }

  startScript(module         , ofApplet = false)               {
    const script = new ScriptWorker(this.createWorker(), (message, from) => this.receive(message, from), module, ofApplet);
    script.worker.onerror = (event) => {
      if (!script.isClosed) this.fail(new Error(event?.message || 'Worker runtime error'));
    };
    script.post({
      type: 'init',
      isModule: module !== undefined,
      functions: this.nativeFunctions(),
      features: Object.entries(this.manifest.features).map(([id, { name }]) => ({ id, name: name ?? id })),
      themes: this.themes.map(({ id, name }) => ({ id, name })),
      frameworks: this.frameworks.map((id) => ({ id, name: id })),
      ui: this.ui(),
      ...this.initFields(script),
    });
    return script;
  }

  async loadModule(definition                 )                        {
    const { name, script: path } = definition;
    const running = this.modules.get(name);
    const module = running ?? this.startScript(name, (this.manifest.modules ?? []).includes(definition));
    if (running) {
      running.post({ type: 'functions', names: this.nativeFunctions() });
    } else {
      this.modules.set(name, module);
      module.ready = (async () => module.load(await this.readScript(path, name, true)))();
    }
    try {
      await module.ready;
    } catch (err) {
      this.closeModule(module);
      throw err;
    }
    return module;
  }

  closeModule(module              ) {
    module.close();
    if (this.modules.get(module.module ) === module) this.modules.delete(module.module );
  }

  describeModules(modules                )                {
    const native = this.nativeModules().map(({ name, type }) => describeModule(name, `Native module '${type}'`, NATIVE_MODULES.modules[type        ]));
    const js = modules.map(({ module, exports }) => describeModule(module , `JS module '${module}'`, [...exports.values()]));
    const declared = [this.manifest, ...Object.values(this.manifest.features)].flatMap((it) => it.modules ?? []);
    return this.describe([...native, ...js], [...this.nativeModules(), ...declared].map((it) => it.name));
  }

  fail(err         ) {
    console.error(`[AppletCore] Feature '${this.currentFeatureId}':`, err);
    this.error = messageOf(err);
    this.isLoading = false;
    this.notify('error');
  }

  /** The modules of the applet itself stay. */
  endFeature() {
    this.os?.clear();
    this.script?.close();
    this.script = null;
    for (const module of [...this.modules.values()]) if (!module.ofApplet) this.closeModule(module);
    this.closeModals();
  }

  close() {
    this.isClosed = true;
    this.launches++;
    this.endFeature();
    for (const module of [...this.modules.values()]) this.closeModule(module);
  }

  // What the user does.

  /** Done when the script is done with it. */
  async sendAction(action        , args            = [])                {
    if (!action) return;
    if (action.startsWith('launch:')) return this.launchFeature(action.slice('launch:'.length));
    await this.script?.invoke(action, args).catch(() => {}); // The worker has logged it.
  }

  setValue(key        , value           ) {
    this.values[key] = value;
    this.script?.post({ type: 'value_changed', key, value });
    this.notify(`value:${key}`);
  }

  /** The dialog that is shown. */
  get activeModal()                                  {
    return this.modals[0]?.view ?? null;
  }

  /**
   * Dialogs wait for each other: an applet cannot close a permission question by opening a dialog of its own.
   * The answer is null when the dialog closes because its script ends.
   */
  openModal(view                                      )                          {
    if (this.isClosed) return Promise.resolve(null);
    return new Promise((answer) => {
      this.modals.push({ view: { id: `modal_${Date.now()}_${++this.lastModal}`, ...view }, answer });
      this.notify('modal_request');
    });
  }

  closeModals() {
    for (const { answer } of this.modals.splice(0)) answer(null);
  }

  /** False when another dialog or none is shown. */
  respondToModal(id        , confirmed         )          {
    if (this.activeModal?.id !== id) return false;
    this.modals.shift() .answer(Boolean(confirmed));
    this.notify('modal_response');
    return true;
  }

  /**
   * Runs a function that scripts call, or answers it from a mock rule. Comes after the permission question,
   * which no rule answers.
   */
  async mocked(target        , args                         , work               )                   {
    const rule = this.mocks?.resolve(target, args);
    if (!rule) return work();
    if (rule.error !== undefined) throw new Error(rule.error);
    return rule.result ?? null;
  }

  /** `mocked` for a native function. A runtime calls it for each one that reaches the device or the network. */
  async callDevice(type                                     , name        , args           , work               )                   {
    const method = nativeMethod(type, name);
    return this.mocked(name, method ? namedArgs(method, args) : {}, work);
  }

  // What scripts do.

  receive(message     , script              ) {
    if (message.type === 'call') {
      void script.answer(message.id, () => this.call(message.method, message.args, script.module));
    } else if (message.type === 'set_value') {
      if (script !== this.script) return;
      this.values[message.key] = message.value;
      this.notify(`value:${message.key}`);
    } else {
      this.onMessage(message, script);
    }
  }

  /** @param moduleId The module that calls; left out for the feature script. */
  async call(method        , args       , moduleId         )                   {
    if (OS_FUNCTIONS.includes(method)) return this.callOs(method, args);
    if (STORAGE_FUNCTION.test(method)) {
      const [scope, key, value] = args;
      return this.mocked(method, { scope, key, value }, () => this.callStorage(method, args, moduleId));
    }
    switch (method) {
      case 'getValue':
        return has(this.values, args[0]) ? this.values[args[0]] : '';
      case 'callModule':
        return this.callModule(args[0], args[1], args[2]);
      case 'confirm': {
        const view = confirmView(args);
        return (await this.mocked(method, view, () => this.openModal(view))) === true;
      }
      case 'launchFeature':
        // Later, because it ends the worker that waits for this answer.
        setTimeout(() => void this.launchFeature(String(args[0])), 0);
        return null;
      case 'setLayout':
        return this.setLayout(String(args[0]));
      case 'setCurrentTheme': {
        const id                = args[0] || null;
        const known = id === null || this.themes.some((it) => it.id === id);
        return this.changeUi(known, `theme:${id}`, () => this.chooseTheme(id));
      }
      case 'setCurrentFramework':
        return this.changeUi(this.frameworks.includes(args[0]), `framework:${args[0]}`, () => {
          this.currentFramework = args[0];
        });
      default:
        return this.callNative(method, args);
    }
  }

  changeUi(done         , reason        , change            ) {
    if (done) {
      change();
      this.postUi();
      this.notify(reason);
    }
    return { done, ui: this.ui() };
  }

  postUi() {
    for (const script of [this.script, ...this.modules.values()]) script?.post({ type: 'ui', ui: this.ui() });
  }

  /** Takes a name from `layouts` or a path. An unknown one changes nothing. */
  async setLayout(nameOrPath        )                {
    const launch = this.launches;
    const layouts = this.manifest.features[this.currentFeatureId]?.layouts;
    const layout = await this.readLayout((has(layouts, nameOrPath) && layouts [nameOrPath]) || nameOrPath);
    if (layout && launch === this.launches) {
      this.currentLayout = layout;
      this.notify(`setLayout:${nameOrPath}`);
    } else if (!layout) {
      console.warn(`[AppletCore] Layout '${nameOrPath}' not found`);
    }
    return null;
  }

  async callModule(name        , functionName        , args           )                   {
    const module = this.modules.get(name);
    const method = module?.exports.get(functionName);
    if (!module || !method) throw new Error(`Module '${name}' has no exported function '${functionName}'`);
    if (!(await this.permissions.authorize(method))) return DENIED;
    return this.mocked(method.qualifiedName, namedArgs(method, args), () => module.invoke(functionName, args));
  }

  /** Checked here too, because a script can send any name. */
  async callOs(name        , args           )                   {
    if (!this.declaresOs()) throw new Error(`${name} needs a module with the type 'os'`);
    const launch = this.launches;
    if (!(await this.permissions.authorize(nativeMethod('os', name) ))) return DENIED;
    const provider = await this.osProvider();
    if (name === 'osSubscribe' && launch !== this.launches) return null; // Its feature has ended.
    this.os ??= new OsModule(provider, (handler, answer) => this.sendAction(handler, [answer]));
    const os = this.os;
    return this.callDevice('os', name, args, () => os.call(name, args));
  }

  async callStorage(name        , [scope, rawKey, value]       , moduleId         )                   {
    const [, kind, operation, isObject] = STORAGE_FUNCTION.exec(name) ;
    const area = resolveStorageScope(scope, { featureId: this.currentFeatureId, moduleId });
    if (rawKey === null || rawKey === undefined) throw new Error(`${name} needs a key`);
    const key = String(rawKey);
    const storage = kind === 'persistentStorage' ? this.persistentStorage : this.transientStorage;
    if (operation === 'Delete') {
      await storage.delete(area, key, moduleId);
      return null;
    }
    if (operation === 'Get') {
      const text = await storage.get(area, key, moduleId);
      return isObject && text !== null ? parseOrNull(text) : text;
    }
    if (!isObject && (value === null || value === undefined || typeof value === 'object')) throw new Error(`${name} needs a string as its value`);
    const text = isObject ? JSON.stringify(value ?? null) : String(value);
    await storage.put(area, key, text, moduleId);
    return isObject ? copyOf(value) : text;
  }

  /** Ends with the applet. */
  transientStorage                = {
    get: (area, key) => this.transient.get(JSON.stringify([area, key])) ?? null,
    put: (area, key, value) => this.transient.set(JSON.stringify([area, key]), value),
    delete: (area, key) => this.transient.delete(JSON.stringify([area, key])),
  };
}

/** The options as an object, or one by one, starting with the message. */
function confirmView([first, title, confirmText, cancelText, isDestructive]       ) {
  const options = first !== null && typeof first === 'object' ? first : { message: first, title, confirmText, cancelText, isDestructive };
  return {
    title: String(options.title ?? 'Confirmation'),
    message: String(options.message ?? ''),
    confirmText: String(options.confirmText ?? 'Confirm'),
    cancelText: String(options.cancelText ?? 'Cancel'),
    isDestructive: Boolean(options.isDestructive),
  };
}

function parseOrNull(text        )          {
  try {
    return JSON.parse(text);
  } catch {
    return null;
  }
}
