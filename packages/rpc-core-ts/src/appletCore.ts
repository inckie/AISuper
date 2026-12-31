/**
 * Runs an applet, for the cores written in JavaScript.
 *
 * @wk-id applet-core-ts
 * @wk-tags typescript, applet-session, lifecycle, workers, permissions, modal
 * @wk-categories applet-lifecycle
 *
 * The features, JS modules, values, layouts, themes, dialogs and storage scopes of an applet, with the rules of
 * [[law-core-contracts]] and the dialogs of [[law-explicit-dialogs]]. `Applet.kt` and `Feature.kt` are the reference,
 * and `tests/core-cases.json` is checked against both.
 *
 * TinyJS and FluentOS extend `AppletCore`. They bring what differs: how a worker starts, where files and saved values
 * are, and what the device can do. `appletScript.ts` is the other end, in the worker. TinyJS has a copy without types,
 * see `sync-template` in modules-ts, so only types that can be erased are used here.
 */
import type {
  AppletFeatureDef,
  AppletManifest,
  AppletModuleDef,
  ConfirmationModalRequest,
  JsonValue,
  LayoutRoot,
  StyleSheet,
} from '../../applet-web-runtime/src/types';
import type { MockRegistry } from '../../diagnostics-ts/src/mocking';
import { PendingCalls, copyOf, messageOf, type UiState } from './appletScript';
import { NATIVE_MODULES } from './nativeModules';
import { OS_FUNCTIONS, OsModule, type OsProvider } from './osModule';
import {
  AppletPermissions,
  PERMISSION_DENIED,
  describeExports,
  describeModule,
  namedArgs,
  type ModuleDescription,
  type PermissionStore,
} from './permissions';
import type { MethodDescriptor } from './reflection';
import { resolveStorageScope, type StorageArea } from './storageScope';

/** The parts of a web worker that are used here. */
export interface WorkerLike {
  onmessage: ((event: any) => void) | null;
  onerror: ((event: any) => void) | null;
  postMessage(message: any): void;
  terminate(): void;
}

/** One worker with one script, as its owner sees it. `createAppletScript` runs inside. */
export class ScriptWorker {
  worker: WorkerLike;
  /** The name of the module; undefined for a feature script. */
  module: string | undefined;
  /** A module of the applet itself, which stays when the feature changes. */
  ofApplet: boolean;
  exports = new Map<string, MethodDescriptor>();
  calls = new PendingCalls();
  isClosed = false;
  ready: Promise<unknown> = Promise.resolve();

  /** @param onMessage Gets what is neither an answer nor a list of exports. */
  constructor(worker: WorkerLike, onMessage: (message: any, script: ScriptWorker) => void, module?: string, ofApplet = false) {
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

  post(message: object) {
    if (!this.isClosed) this.worker.postMessage(message);
  }

  request(message: object): Promise<any> {
    return this.isClosed ? Promise.resolve(null) : this.calls.send((id) => this.post({ ...message, id }));
  }

  /** @param modules The modules whose functions this script can call. */
  load(script: string, modules: ScriptWorker[] = []): Promise<unknown> {
    return this.request({ type: 'load', script, modules: modules.map((it) => ({ name: it.module, exports: [...it.exports.keys()] })) });
  }

  /** Calls a function of the script. Null when the script ends before it answers. */
  invoke(name: string, args: unknown[] = []): Promise<any> {
    return this.request({ type: 'invoke', name, args });
  }

  /** Answers a message of the type `call`. */
  async answer(id: number, work: () => unknown) {
    try {
      this.post({ type: 'answer', id, value: (await work()) ?? null });
    } catch (err) {
      this.post({ type: 'answer', id, error: messageOf(err) });
    }
  }

  /** @param error For those that still wait. Without it they get null. */
  close(error?: Error) {
    this.isClosed = true;
    this.worker.terminate();
    this.calls.end(error);
  }
}

/** Where saved values are. They are strings, also those of the functions with "Object". */
export interface AppletStorage {
  get(area: StorageArea, key: string, moduleId?: string): Promise<string | null> | string | null;
  put(area: StorageArea, key: string, value: string, moduleId?: string): Promise<unknown> | unknown;
  delete(area: StorageArea, key: string, moduleId?: string): Promise<unknown> | unknown;
}

export interface NamedTheme {
  id: string;
  name: string;
  sheet: StyleSheet;
}

const isJsModule = ({ type }: AppletModuleDef) => type === 'jsModule' || type === 'js';
const has = (object: object | undefined, key: string) => object !== undefined && Object.prototype.hasOwnProperty.call(object, key);
const STORAGE_FUNCTION = /^(storage|persistentStorage)(Get|Put|Delete)(Object)?$/;

/** A function of a native module, or undefined when this version does not know it. */
export function nativeMethod(type: keyof typeof NATIVE_MODULES.modules, name: string): MethodDescriptor | undefined {
  return describeModule(type, '', NATIVE_MODULES.modules[type]).methods.find((it) => it.name === name);
}

/** What functions answer that report their failures in the result. */
export const DENIED = { success: false, error: PERMISSION_DENIED };

export abstract class AppletCore {
  manifest: AppletManifest = { id: 'unknown', name: '', entryFeature: '', features: {} };
  permissions: AppletPermissions;
  permissionStore: PermissionStore;

  currentFeatureId = '';
  currentLayout: LayoutRoot | null = null;
  values: Record<string, JsonValue> = {};
  themes: NamedTheme[] = [];
  currentStyleId: string | null = null;
  frameworks: string[];
  currentFramework: string;
  /** Until the feature script is loaded. */
  isLoading = true;
  error: string | null = null;

  /** Runs the feature script. */
  script: ScriptWorker | null = null;
  modules = new Map<string, ScriptWorker>();
  /** The modules that the current feature can use, those of the applet itself first. */
  declared: AppletModuleDef[] = [];
  /** Goes up with every start of a feature, so that an older one that still loads stops. */
  launches = 0;
  isClosed = false;
  /** Open dialogs, the shown one first. */
  modals: { view: ConfirmationModalRequest; answer: (confirmed: boolean | null) => void }[] = [];
  lastModal = 0;
  transient = new Map<string, string>();
  os: OsModule | null = null;
  /** Answers calls of the scripts instead of the real function. Only a test or a development build sets it, never a script. */
  mocks: MockRegistry | null = null;

  constructor(permissionStore: PermissionStore, frameworks: string[]) {
    this.permissionStore = permissionStore;
    this.permissions = this.createPermissions();
    this.frameworks = frameworks;
    this.currentFramework = frameworks[0];
  }

  // What a runtime brings.

  abstract createWorker(): WorkerLike;
  abstract readScript(path: string | undefined, name: string, isModule: boolean): Promise<string> | string;
  /** Null when there is no such layout. */
  abstract readLayout(path: string): Promise<LayoutRoot | null> | LayoutRoot | null;
  abstract persistentStorage: AppletStorage;
  abstract osProvider(): Promise<OsProvider> | OsProvider;
  /** Something that the user sees has changed. */
  abstract notify(reason: string): void;

  /** Called before the scripts of a feature start. */
  prepare(): Promise<unknown> | void {}

  /** Functions of native modules that scripts have now. */
  nativeFunctions(): string[] {
    return this.declaresOs() ? OS_FUNCTIONS : [];
  }

  /** The native modules to show on the permission screen. */
  nativeModules(): AppletModuleDef[] {
    return this.declared.filter((it) => it.type === 'os');
  }

  /** A function that only this runtime has. */
  callNative(method: string, _args: unknown[]): unknown {
    throw new Error(`Unknown function '${method}'`);
  }

  /** A message that only this runtime has. */
  onMessage(_message: any, _script: ScriptWorker) {}

  /** More fields for the message `init`. */
  initFields(_script: ScriptWorker): object {
    return {};
  }

  /** What scripts know about themes and frameworks. */
  ui(): UiState {
    return { theme: this.currentStyleId ?? '', framework: this.currentFramework };
  }

  /** @param id A theme of the applet, or null for none. */
  chooseTheme(id: string | null) {
    this.currentStyleId = id;
  }

  describe(modules: ModuleDescription[], declared: string[]): Promise<void> {
    return this.permissions.describe(modules, declared);
  }

  // The applet.

  createPermissions(): AppletPermissions {
    return new AppletPermissions(this.manifest.id, this.manifest.name ?? '', this.permissionStore, (question) => this.openModal(question));
  }

  open(manifest: AppletManifest) {
    this.manifest = manifest;
    this.permissions = this.createPermissions();
  }

  /** In the order of the manifest. A theme without a sheet is left out. */
  setThemes(sheets: Record<string, StyleSheet | undefined>) {
    this.themes = Object.entries(this.manifest.styles ?? {}).flatMap(([id, style]) => {
      const sheet = sheets[id];
      return sheet ? [{ id, name: style.name ?? sheet.name ?? id, sheet }] : [];
    });
  }

  get currentStyleSheet(): StyleSheet | null {
    return this.themes.find((it) => it.id === this.currentStyleId)?.sheet ?? null;
  }

  declaresOs(): boolean {
    return this.declared.some((it) => it.type === 'os');
  }

  /** Done when `initialize` of the feature is. A feature that does not exist changes nothing. */
  async launchFeature(featureId: string): Promise<void> {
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

  async runFeature(featureId: string, feature: AppletFeatureDef, isOver: () => boolean) {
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

  startScript(module?: string, ofApplet = false): ScriptWorker {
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

  async loadModule(definition: AppletModuleDef): Promise<ScriptWorker> {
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

  closeModule(module: ScriptWorker) {
    module.close();
    if (this.modules.get(module.module!) === module) this.modules.delete(module.module!);
  }

  describeModules(modules: ScriptWorker[]): Promise<void> {
    const native = this.nativeModules().map(({ name, type }) => describeModule(name, `Native module '${type}'`, NATIVE_MODULES.modules[type as 'os']));
    const js = modules.map(({ module, exports }) => describeModule(module!, `JS module '${module}'`, [...exports.values()]));
    const declared = [this.manifest, ...Object.values(this.manifest.features)].flatMap((it) => it.modules ?? []);
    return this.describe([...native, ...js], [...this.nativeModules(), ...declared].map((it) => it.name));
  }

  fail(err: unknown) {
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
  async sendAction(action: string, args: unknown[] = []): Promise<void> {
    if (!action) return;
    if (action.startsWith('launch:')) return this.launchFeature(action.slice('launch:'.length));
    await this.script?.invoke(action, args).catch(() => {}); // The worker has logged it.
  }

  setValue(key: string, value: JsonValue) {
    this.values[key] = value;
    this.script?.post({ type: 'value_changed', key, value });
    this.notify(`value:${key}`);
  }

  /** The dialog that is shown. */
  get activeModal(): ConfirmationModalRequest | null {
    return this.modals[0]?.view ?? null;
  }

  /**
   * Dialogs wait for each other: an applet cannot close a permission question by opening a dialog of its own.
   * The answer is null when the dialog closes because its script ends.
   */
  openModal(view: Omit<ConfirmationModalRequest, 'id'>): Promise<boolean | null> {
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
  respondToModal(id: string, confirmed: boolean): boolean {
    if (this.activeModal?.id !== id) return false;
    this.modals.shift()!.answer(Boolean(confirmed));
    this.notify('modal_response');
    return true;
  }

  /**
   * Runs a function that scripts call, or answers it from a mock rule. Comes after the permission question,
   * which no rule answers.
   */
  async mocked(target: string, args: Record<string, unknown>, work: () => unknown): Promise<unknown> {
    const rule = this.mocks?.resolve(target, args);
    if (!rule) return work();
    if (rule.error !== undefined) throw new Error(rule.error);
    return rule.result ?? null;
  }

  /** `mocked` for a native function. A runtime calls it for each one that reaches the device or the network. */
  async callDevice(type: keyof typeof NATIVE_MODULES.modules, name: string, args: unknown[], work: () => unknown): Promise<unknown> {
    const method = nativeMethod(type, name);
    return this.mocked(name, method ? namedArgs(method, args) : {}, work);
  }

  // What scripts do.

  receive(message: any, script: ScriptWorker) {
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
  async call(method: string, args: any[], moduleId?: string): Promise<unknown> {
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
        const id: string | null = args[0] || null;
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

  changeUi(done: boolean, reason: string, change: () => void) {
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
  async setLayout(nameOrPath: string): Promise<null> {
    const launch = this.launches;
    const layouts = this.manifest.features[this.currentFeatureId]?.layouts;
    const layout = await this.readLayout((has(layouts, nameOrPath) && layouts![nameOrPath]) || nameOrPath);
    if (layout && launch === this.launches) {
      this.currentLayout = layout;
      this.notify(`setLayout:${nameOrPath}`);
    } else if (!layout) {
      console.warn(`[AppletCore] Layout '${nameOrPath}' not found`);
    }
    return null;
  }

  async callModule(name: string, functionName: string, args: unknown[]): Promise<unknown> {
    const module = this.modules.get(name);
    const method = module?.exports.get(functionName);
    if (!module || !method) throw new Error(`Module '${name}' has no exported function '${functionName}'`);
    if (!(await this.permissions.authorize(method))) return DENIED;
    return this.mocked(method.qualifiedName, namedArgs(method, args), () => module.invoke(functionName, args));
  }

  /** Checked here too, because a script can send any name. */
  async callOs(name: string, args: unknown[]): Promise<unknown> {
    if (!this.declaresOs()) throw new Error(`${name} needs a module with the type 'os'`);
    const launch = this.launches;
    if (!(await this.permissions.authorize(nativeMethod('os', name)!))) return DENIED;
    const provider = await this.osProvider();
    if (name === 'osSubscribe' && launch !== this.launches) return null; // Its feature has ended.
    this.os ??= new OsModule(provider, (handler, answer) => this.sendAction(handler, [answer]));
    const os = this.os;
    return this.callDevice('os', name, args, () => os.call(name, args));
  }

  async callStorage(name: string, [scope, rawKey, value]: any[], moduleId?: string): Promise<unknown> {
    const [, kind, operation, isObject] = STORAGE_FUNCTION.exec(name)!;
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
  transientStorage: AppletStorage = {
    get: (area, key) => this.transient.get(JSON.stringify([area, key])) ?? null,
    put: (area, key, value) => this.transient.set(JSON.stringify([area, key]), value),
    delete: (area, key) => this.transient.delete(JSON.stringify([area, key])),
  };
}

/** The options as an object, or one by one, starting with the message. */
function confirmView([first, title, confirmText, cancelText, isDestructive]: any[]) {
  const options = first !== null && typeof first === 'object' ? first : { message: first, title, confirmText, cancelText, isDestructive };
  return {
    title: String(options.title ?? 'Confirmation'),
    message: String(options.message ?? ''),
    confirmText: String(options.confirmText ?? 'Confirm'),
    cancelText: String(options.cancelText ?? 'Cancel'),
    isDestructive: Boolean(options.isDestructive),
  };
}

function parseOrNull(text: string): unknown {
  try {
    return JSON.parse(text);
  } catch {
    return null;
  }
}
