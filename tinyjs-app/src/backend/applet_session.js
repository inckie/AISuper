/**
 * @wk-id tinyjs/applet-session
 * @wk-title TinyJS AppletSession Lifecycle & Host State (applet_session.js)
 * @wk-tags tinyjs, applet-session, lifecycle, snapshot, isolations, workers, state
 * @wk-categories tinyjs-runtime
 *
 * # AppletSession Lifecycle & Host Manager
 *
 * `AppletSession` orchestrates the complete runtime execution of an AISuper applet:
 * - Manifest loading and validation (`applet.json`).
 * - Layout parsing and theme stylesheet management (`stylesById`).
 * - Isolate management: Spawns sandboxed `Worker` threads for features (`feature_worker.js`)
 *   and for JS modules (`module_worker.js`).
 * - SharedArrayBuffer Synchronous RPC Host (`SyncRpcHost`).
 * - Native Modal Dialog lifecycle (`confirm`, `activeModal`).
 * - State snapshots emitted to the WebView UI (`getSnapshot()`).
 *
 * ## Lifecycle & Architecture
 * 1. **Initialization (`load()`)**:
 *    - Awaits persistent state storage (`await this.storage.init()`).
 *    - Reads and parses the manifest and all configured style sheets.
 *    - Launches the entry feature (`manifest.entryFeature`).
 * 2. **Feature Transitions (`launchFeature(featureId)`)**:
 *    - Resolves all pending invocations on the old feature worker before graceful termination.
 *    - Creates an isolate worker with a fresh 512 KB `SharedArrayBuffer`.
 *    - Instantiates module proxies (`${moduleName}_${fnName}`) bridging cross-isolate calls.
 *    - Starts with empty values.
 * 3. **JS Module Lifetime (`getOrCreateJsModule(moduleDef, appletLevel)`)**:
 *    - The modules of a feature end with it.
 *    - Those in `modules` of the manifest itself live as long as the applet, and keep their variables.
 *
 * It is the JavaScript core of [[law-core-contracts]], and holds the dialogs of [[law-explicit-dialogs]].
 */
import { SyncRpcBuffer, SyncRpcHost } from './sync_rpc.js';
import { StateStorage } from './storage.js';
import { HttpService } from './http_service.js';
import { OS_FUNCTIONS, OsSubscriptions, callOs } from './os_service.js';
import { savedPermissions } from './permission_file.js';
import { NATIVE_MODULES } from './shared/nativeModules.js';
import { AppletPermissions, PERMISSION_DENIED, describeExports, describeModule } from './shared/permissions.js';

/** The native modules of this core. The functions of `http` are there without a module in the manifest. */
const NATIVE_TYPES = ['http', 'os'];
const nativeMethods = new Map(NATIVE_TYPES.flatMap((type) => NATIVE_MODULES.modules[type].map((it) => [it.name, { ...it, qualifiedName: `${type}.${it.name}` }])));

/** As without a connection for `http`, like the Kotlin core. */
function denied(method) {
  if (method === 'httpRequestRaw') return JSON.stringify({ status: 0, error: PERMISSION_DENIED });
  if (method === 'httpGet' || method === 'httpPost') return `Error: ${PERMISSION_DENIED}`;
  return { success: false, error: PERMISSION_DENIED };
}

export class AppletSession {
  /**
   * @param app The app object of TinyJS, for the module `os`.
   * @param permissionStore The user's choices for all applets.
   */
  constructor(sessionId, manifestPath, onStateChange = null, app = null, permissionStore = savedPermissions()) {
    this.permissionStore = permissionStore;
    this.permissions = null; // AppletPermissions of the loaded applet
    this.app = app;
    this.osSubscriptions = new OsSubscriptions(app, (name, args) => this.invokeWorker(name, args));
    this.sessionId = sessionId;
    this.manifestPath = manifestPath;
    this.onStateChange = onStateChange;

    // Normalize baseDir with forward slashes
    const normalized = manifestPath.replace(/\\/g, '/');
    const lastSlash = normalized.lastIndexOf('/');
    this.baseDir = lastSlash >= 0 ? normalized.substring(0, lastSlash) : '.';

    this.manifest = null;
    const storageFile = typeof tjs !== 'undefined' && tjs.tmpDir
      ? `${tjs.tmpDir.replace(/\\/g, '/')}/aisuper_storage.json`
      : null;
    this.storage = new StateStorage(storageFile);
    this.http = new HttpService();
    this.values = {};
    this.stylesById = {};
    this.currentStyleId = null;
    this.currentFramework = 'Rikka';
    this.currentFeatureId = null;
    this.currentLayout = null;

    this.activeWorker = null;
    this.syncRpcHost = null;
    this.subscriptionCounter = 0;
    this.valueSubscriptions = new Map(); // key -> Array<{ id, callbackName }>
    this.pendingInvocations = new Map(); // id -> { resolve, reject }
    this.modals = []; // Open dialogs, the shown one first: { view, answer }
    this.nativeFunctions = []; // Functions of the native modules that the current feature declares
    this.jsModules = new Map(); // name -> { name, worker, exports: Map (name -> description), pendingInvocations: Map }
  }

  /** The dialog that is shown: { id, title, message, confirmText, cancelText, isDestructive } */
  get activeModal() {
    return this.modals[0]?.view ?? null;
  }

  /** Dialogs wait for each other: an applet cannot close a permission question by opening a dialog of its own. */
  openModal(view, answer) {
    this.modals.push({ view, answer });
    this.notifyStateChange('modal_request');
  }

  /** The scripts that wait for these dialogs end. */
  closeModals() {
    for (const { answer } of this.modals.splice(0)) answer(null);
  }

  askPermission(question) {
    const id = `permission_${Date.now()}_${Math.random().toString(36).substring(2, 6)}`;
    return new Promise((resolve) => this.openModal({ id, ...question }, resolve));
  }

  resolvePath(relativePath) {
    if (!relativePath) return '';
    const clean = relativePath.replace(/\\/g, '/');
    if (clean.startsWith('/') || /^[a-zA-Z]:\//.test(clean)) {
      return clean;
    }
    return `${this.baseDir}/${clean}`;
  }

  async readTextFile(path) {
    const fullPath = this.resolvePath(path);
    const bytes = await tjs.readFile(fullPath);
    return new TextDecoder().decode(bytes);
  }

  async load() {
    // 0. Ensure persistent storage is fully loaded
    await this.storage.init();

    // 1. Read and parse manifest
    const manifestJson = await this.readTextFile(this.manifestPath);
    this.manifest = JSON.parse(manifestJson);
    this.permissions = new AppletPermissions(
      this.manifest.id, this.manifest.name || '', this.permissionStore, (question) => this.askPermission(question)
    );

    // 2. Load all style sheets
    this.stylesById = {};
    if (this.manifest.styles) {
      for (const [styleId, styleDef] of Object.entries(this.manifest.styles)) {
        try {
          const styleText = await this.readTextFile(styleDef.file);
          const sheet = JSON.parse(styleText);
          const name = styleDef.name || sheet.name || styleId;
          this.stylesById[styleId] = { id: styleId, name, sheet };
        } catch (err) {
          console.error(`[AppletSession] Failed to load style '${styleId}':`, err);
        }
      }
    }

    // 3. Set default style
    const defaultStyle = this.manifest.defaultStyle;
    if (defaultStyle && this.stylesById[defaultStyle]) {
      this.currentStyleId = defaultStyle;
    } else {
      const firstStyle = Object.keys(this.stylesById)[0];
      this.currentStyleId = firstStyle || null;
    }

    // 4. Launch entry feature
    const entryFeature = this.manifest.entryFeature;
    if (entryFeature) {
      await this.launchFeature(entryFeature);
    }
  }

  async getOrCreateJsModule(moduleDef, appletLevel) {
    const name = moduleDef.name;
    if (this.jsModules.has(name)) {
      return this.jsModules.get(name);
    }

    if (!moduleDef.script) {
      throw new Error(`[AppletSession] Module '${name}' has no script defined.`);
    }

    const scriptContent = await this.readTextFile(moduleDef.script);
    const workerUrl = new URL('./workers/module_worker.js', import.meta.url);
    const worker = new Worker(workerUrl);

    const modRecord = {
      name,
      worker,
      appletLevel,
      closed: false,
      exports: new Map(),
      pendingInvocations: new Map()
    };

    let resolveInit, rejectInit;
    const initPromise = new Promise((res, rej) => { resolveInit = res; rejectInit = rej; });

    let resolveScript, rejectScript;
    const scriptPromise = new Promise((res, rej) => { resolveScript = res; rejectScript = rej; });

    worker.onmessage = (e) => {
      const msg = e.data;
      if (!msg) return;

      if (msg.type === 'initialized') {
        resolveInit();
        return;
      }

      if (msg.type === 'exports_registered') {
        for (const method of describeExports(name, msg.exports)) modRecord.exports.set(method.name, method);
        return;
      }

      if (msg.type === 'scriptLoaded') {
        if (msg.success) {
          resolveScript();
        } else {
          rejectScript(new Error(msg.error || 'Failed to load module script'));
        }
        return;
      }

      if (msg.type === 'invoke_result' || msg.type === 'invoke_error') {
        const pending = modRecord.pendingInvocations.get(msg.id);
        if (pending) {
          modRecord.pendingInvocations.delete(msg.id);
          if (msg.type === 'invoke_error') {
            pending.reject(new Error(msg.error));
          } else {
            pending.resolve(msg.result);
          }
        }
        return;
      }

      if (msg.type === 'host_rpc') {
        const { id, method, args } = msg;
        try {
          const result = this.handleSyncRpc(method, args, name);
          Promise.resolve(result).then(res => {
            if (!modRecord.closed) worker.postMessage({ type: 'host_rpc_result', id, result: res !== undefined ? res : null });
          }).catch(err => {
            if (!modRecord.closed) worker.postMessage({ type: 'host_rpc_error', id, error: err.message });
          });
        } catch (err) {
          worker.postMessage({ type: 'host_rpc_error', id, error: err.message });
        }
        return;
      }
    };

    worker.postMessage({
      type: 'init',
      appletId: this.manifest?.id || 'unknown',
      moduleName: name
    });

    await initPromise;

    worker.postMessage({
      type: 'loadScript',
      script: scriptContent
    });

    await scriptPromise;
    await new Promise(r => setTimeout(r, 20));

    this.jsModules.set(name, modRecord);
    return modRecord;
  }

  closeModule(mod) {
    mod.closed = true;
    try {
      mod.worker.terminate();
    } catch (_) {}
    for (const { resolve } of mod.pendingInvocations.values()) resolve(null);
    this.jsModules.delete(mod.name);
  }

  async invokeModule(mod, name, args = []) {
    if (!mod || !mod.worker) {
      throw new Error(`Module '${mod?.name}' is not available`);
    }
    const id = `inv_${Date.now()}_${Math.random().toString(36).substring(2, 7)}`;
    return new Promise((resolve, reject) => {
      mod.pendingInvocations.set(id, { resolve, reject });
      mod.worker.postMessage({
        type: 'invoke',
        id,
        name,
        args
      });
    });
  }

  async launchFeature(featureId) {
    const featureDef = this.manifest?.features?.[featureId];
    if (!featureDef) {
      console.warn(`[AppletSession] Feature '${featureId}' not found in manifest.`);
      return;
    }

    this.osSubscriptions.clear();

    // Terminate existing worker
    if (this.activeWorker) {
      try {
        this.activeWorker.terminate();
      } catch (_) {}
      this.activeWorker = null;
      this.syncRpcHost = null;
      for (const { resolve } of this.pendingInvocations.values()) {
        resolve(null);
      }
      this.pendingInvocations.clear();
    }

    for (const mod of [...this.jsModules.values()]) if (!mod.appletLevel) this.closeModule(mod);

    this.currentFeatureId = featureId;
    this.values = {};
    this.valueSubscriptions.clear();
    this.closeModals();

    // Load initial layout for feature
    const initialLayoutPath = featureDef.layout || (featureDef.layouts ? Object.values(featureDef.layouts)[0] : null);
    if (initialLayoutPath) {
      try {
        const layoutText = await this.readTextFile(initialLayoutPath);
        const parsed = JSON.parse(layoutText);
        // Expecting { layout: Widget } or direct Widget
        this.currentLayout = parsed.layout ? parsed : { layout: parsed };
      } catch (err) {
        console.error(`[AppletSession] Failed to load layout '${initialLayoutPath}':`, err);
        this.currentLayout = null;
      }
    } else {
      this.currentLayout = null;
    }

    // Attach modules declared for this feature
    const activeModuleProxies = [];
    const appletModuleDefs = Array.isArray(this.manifest?.modules) ? this.manifest.modules : [];
    const allModuleDefs = [
      ...appletModuleDefs,
      ...(Array.isArray(featureDef.modules) ? featureDef.modules : [])
    ];

    this.nativeFunctions = allModuleDefs.some((it) => it.type === 'os') ? OS_FUNCTIONS : [];

    const native = allModuleDefs.filter((it) => NATIVE_TYPES.includes(it.type));
    if (!native.some((it) => it.type === 'http')) native.push({ type: 'http', name: 'http' });
    const descriptions = native.map((it) => describeModule(it.name, `Native module '${it.type}'`, NATIVE_MODULES.modules[it.type]));

    for (const modDef of allModuleDefs) {
      if (modDef.type === 'jsModule' || modDef.type === 'js') {
        try {
          const modRecord = await this.getOrCreateJsModule(modDef, appletModuleDefs.includes(modDef));
          modRecord.worker.postMessage({ type: 'nativeFunctions', names: this.nativeFunctions });
          activeModuleProxies.push({
            name: modRecord.name,
            exports: Array.from(modRecord.exports.keys())
          });
          descriptions.push(describeModule(modRecord.name, `JS module '${modRecord.name}'`, [...modRecord.exports.values()]));
        } catch (err) {
          console.error(`[AppletSession] Failed to load module '${modDef.name}':`, err);
        }
      }
    }

    const declared = [this.manifest, ...Object.values(this.manifest.features)].flatMap((it) => (Array.isArray(it.modules) ? it.modules : []));
    await this.permissions.describe(descriptions, ['http', ...declared.map((it) => it.name)]);

    // Allocate SharedArrayBuffer (512 KB) and setup sync RPC host
    const sab = SyncRpcBuffer.create(512 * 1024);
    this.syncRpcHost = new SyncRpcHost(sab, (method, args) => this.handleSyncRpc(method, args));

    // Spawn Feature Worker Isolate
    const workerUrl = new URL('./workers/feature_worker.js', import.meta.url);
    this.activeWorker = new Worker(workerUrl);

    this.activeWorker.onmessage = (e) => {
      const msg = e.data;
      if (!msg) return;

      if (msg.type === '__sync_rpc__') {
        this.syncRpcHost.handleRpc();
        return;
      }

      if (msg.type === 'modal_request') {
        const worker = this.activeWorker;
        this.openModal({ id: msg.id, ...msg.options }, (confirmed) => {
          worker?.postMessage({ type: 'modal_response', id: msg.id, confirmed: confirmed === true });
        });
        return;
      }

      if (msg.type === 'invoke_result' || msg.type === 'invoke_error') {
        const pending = this.pendingInvocations.get(msg.id);
        if (pending) {
          this.pendingInvocations.delete(msg.id);
          if (msg.type === 'invoke_error') {
            pending.reject(new Error(msg.error));
          } else {
            pending.resolve(msg.result);
          }
        }
        return;
      }
    };

    // Initialize worker isolate with module proxies
    this.activeWorker.postMessage({
      type: 'init',
      sab,
      appletId: this.manifest.id,
      featureId,
      moduleProxies: activeModuleProxies,
      nativeFunctions: this.nativeFunctions
    });

    // Load and evaluate script
    if (featureDef.script) {
      try {
        const scriptContent = await this.readTextFile(featureDef.script);
        this.activeWorker.postMessage({
          type: 'loadScript',
          script: scriptContent
        });

        // Call initialize()
        await this.invokeWorker('initialize', []);
      } catch (err) {
        console.error(`[AppletSession] Failed to load script for feature '${featureId}':`, err);
      }
    }

    this.notifyStateChange(`launch:${featureId}`);
  }

  /** @param moduleName The module that calls; left out for the feature script. */
  async handleSyncRpc(method, args, moduleName) {
    const ctx = {
      appletId: this.manifest?.id || 'unknown',
      featureId: this.currentFeatureId || 'unknown',
      moduleName
    };

    if (method === 'callModule') {
      const exported = this.jsModules.get(args[0])?.exports.get(args[1]);
      if (!exported) throw new Error(`Module '${args[0]}' has no exported function '${args[1]}'`);
      if (!(await this.permissions.authorize(exported))) return denied(method);
    } else if (nativeMethods.has(method) && this.permissions && !(await this.permissions.authorize(nativeMethods.get(method)))) {
      return denied(method);
    }

    // Checked here too, because a script can send any method name.
    if (OS_FUNCTIONS.includes(method)) {
      if (!this.nativeFunctions.includes(method)) throw new Error(`${method} needs a module with the type 'os'`);
      if (method === 'osSubscribe') return this.osSubscriptions.subscribe(...args);
      if (method === 'osUnsubscribe') return this.osSubscriptions.unsubscribe(...args);
      return callOs(this.app, method, args);
    }

    switch (method) {
      case 'callModule': {
        const [modName, fnName, fnArgs] = args;
        const mod = this.jsModules.get(modName);
        if (!mod) {
          throw new Error(`Module '${modName}' is not loaded or not attached to feature '${this.currentFeatureId}'`);
        }
        return await this.invokeModule(mod, fnName, fnArgs);
      }

      case 'httpGet': {
        const [url, headers] = args;
        return await this.http.get(url, headers || {});
      }

      case 'httpPost': {
        const [url, body, headers] = args;
        return await this.http.post(url, body, headers || {});
      }

      case 'httpRequestRaw': {
        const [method, url, body, headers] = args;
        return await this.http.requestRaw(method, url, body, headers || {});
      }

      case 'getValue': {
        const key = args[0];
        return this.values[key] !== undefined ? this.values[key] : '';
      }

      case 'setValue': {
        const key = args[0];
        const val = args[1];
        this.updateValueInternal(key, val);
        return true;
      }

      case 'subscribeValue': {
        const [key, callbackName] = args;
        const subId = ++this.subscriptionCounter;
        if (!this.valueSubscriptions.has(key)) {
          this.valueSubscriptions.set(key, []);
        }
        this.valueSubscriptions.get(key).push({ id: subId, callbackName });
        return subId;
      }

      case 'unsubscribeValue': {
        const [subId] = args;
        for (const [key, subs] of this.valueSubscriptions.entries()) {
          const idx = subs.findIndex(s => s.id === subId);
          if (idx >= 0) {
            subs.splice(idx, 1);
            break;
          }
        }
        return true;
      }

      case 'getAvailableThemes': {
        return Object.values(this.stylesById).map(s => ({ id: s.id, name: s.name }));
      }

      case 'getCurrentTheme': {
        return this.currentStyleId || '';
      }

      case 'setCurrentTheme': {
        const [themeId] = args;
        if (themeId && this.stylesById[themeId]) {
          this.currentStyleId = themeId;
          this.notifyStateChange(`theme:${themeId}`);
          return true;
        }
        return false;
      }

      case 'getAvailableFrameworks': {
        return [
          { id: 'Rikka', name: 'Rikka' },
          { id: 'Material3', name: 'Material3' }
        ];
      }

      case 'getCurrentFramework': {
        return this.currentFramework;
      }

      case 'setCurrentFramework': {
        const [frameworkId] = args;
        if (frameworkId) {
          this.currentFramework = frameworkId;
          this.notifyStateChange(`framework:${frameworkId}`);
          return true;
        }
        return false;
      }

      case 'getFeatures': {
        if (!this.manifest?.features) return [];
        return Object.entries(this.manifest.features).map(([id, def]) => ({
          id,
          name: def.name || id
        }));
      }

      case 'launchFeature': {
        const [featureId] = args;
        setTimeout(() => this.launchFeature(featureId), 0);
        return true;
      }

      case 'setLayout': {
        const [layoutKeyOrPath] = args;
        const featureDef = this.manifest?.features?.[this.currentFeatureId];
        const actualPath = featureDef?.layouts?.[layoutKeyOrPath] || layoutKeyOrPath;
        if (actualPath) {
          setTimeout(async () => {
            try {
              const layoutText = await this.readTextFile(actualPath);
              const parsed = JSON.parse(layoutText);
              this.currentLayout = parsed.layout ? parsed : { layout: parsed };
              this.notifyStateChange(`setLayout:${layoutKeyOrPath}`);
            } catch (err) {
              console.error(`[AppletSession] setLayout error:`, err);
            }
          }, 0);
        }
        return true;
      }

      // Storage bindings
      case 'storageGet':
        return this.storage.getString(false, args[0], ctx, args[1]);
      case 'storagePut':
        return this.storage.putString(false, args[0], ctx, args[1], args[2]);
      case 'storageDelete':
        this.storage.delete(false, args[0], ctx, args[1]);
        return true;
      case 'storageGetObject':
        return this.storage.getObject(false, args[0], ctx, args[1]);
      case 'storagePutObject':
        return this.storage.putObject(false, args[0], ctx, args[1], args[2]);

      case 'persistentStorageGet':
        return this.storage.getString(true, args[0], ctx, args[1]);
      case 'persistentStoragePut':
        return this.storage.putString(true, args[0], ctx, args[1], args[2]);
      case 'persistentStorageDelete':
        this.storage.delete(true, args[0], ctx, args[1]);
        return true;
      case 'persistentStorageGetObject':
        return this.storage.getObject(true, args[0], ctx, args[1]);
      case 'persistentStoragePutObject':
        return this.storage.putObject(true, args[0], ctx, args[1], args[2]);

      case 'consoleLog':
        console.log('[AppletLog]', ...(args || []));
        return null;
      case 'consoleError':
        console.error('[AppletError]', ...(args || []));
        return null;

      default:
        console.warn(`[AppletSession] Unhandled sync RPC method: ${method}`);
        return null;
    }
  }

  updateValueInternal(key, value) {
    this.values[key] = value;

    // Trigger value subscriptions asynchronously in worker
    const subs = this.valueSubscriptions.get(key);
    if (subs && subs.length > 0 && this.activeWorker) {
      for (const { callbackName } of subs) {
        this.invokeWorker(callbackName, [key, value]).catch(() => {});
      }
    }

    this.notifyStateChange(`value:${key}`);
  }

  async invokeWorker(name, args = []) {
    if (!this.activeWorker) return null;
    const id = `${Date.now()}_${Math.random().toString(36).substring(2, 7)}`;
    return new Promise((resolve, reject) => {
      this.pendingInvocations.set(id, { resolve, reject });
      this.activeWorker.postMessage({
        type: 'invoke',
        id,
        name,
        args
      });
    });
  }

  async sendAction(action, args = []) {
    if (!action) return this.getSnapshot('empty_action');

    if (action.startsWith('launch:')) {
      const targetFeature = action.substring('launch:'.length);
      await this.launchFeature(targetFeature);
      return this.getSnapshot(`action:${action}`);
    }

    try {
      await this.invokeWorker(action, args);
    } catch (err) {
      console.error(`[AppletSession] Action execution failed for '${action}':`, err);
    }

    return this.getSnapshot(`action:${action}`);
  }

  async setValue(id, value) {
    this.updateValueInternal(id, value);
    return this.getSnapshot(`setValue:${id}`);
  }

  respondToModal(id, confirmed) {
    if (this.activeModal?.id === id) {
      this.modals.shift().answer(Boolean(confirmed));
      this.notifyStateChange('modal_response');
      return true;
    }
    return false;
  }

  notifyStateChange(reason) {
    if (this.onStateChange) {
      this.onStateChange(this.getSnapshot(reason));
    }
  }

  getSnapshot(reason = 'state') {
    const activeStyle = this.stylesById[this.currentStyleId]?.sheet || null;
    return {
      sessionId: this.sessionId,
      reason,
      featureId: this.currentFeatureId || undefined,
      values: { ...this.values },
      layout: this.currentLayout,
      styleSheet: activeStyle,
      framework: this.currentFramework,
      modal: this.activeModal ? { ...this.activeModal } : null
    };
  }

  close() {
    this.osSubscriptions.clear();
    if (this.activeWorker) {
      try {
        this.activeWorker.terminate();
      } catch (_) {}
      this.activeWorker = null;
    }
    for (const mod of [...this.jsModules.values()]) this.closeModule(mod);
    this.closeModals();
    this.pendingInvocations.clear();
    this.valueSubscriptions.clear();
  }
}
