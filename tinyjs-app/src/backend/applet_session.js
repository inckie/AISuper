/**
 * @wk-id tinyjs/applet-session
 * @wk-title TinyJS AppletSession Lifecycle & Host State (applet_session.js)
 * @wk-tags tinyjs, applet-session, lifecycle, snapshot, isolations, workers, state
 * @wk-categories tinyjs-runtime
 *
 * # AppletSession Lifecycle & Host Manager
 *
 * Features, JS modules, values, layouts, themes, dialogs and storage scopes come from the shared `AppletCore`
 * (`shared/appletCore.js`). This class adds what only TinyJS has:
 * - The manifest, layouts, styles and scripts are files, read when they are needed.
 * - Workers are isolates of txiki.js (`applet_worker.js`). A feature script gets a fresh 512 KB `SharedArrayBuffer`,
 *   so its calls answer without a Promise (`SyncRpcHost`).
 * - The native modules are `http` and `os`. The functions of `http` are there without a module in the manifest.
 * - Persistent values are in a file (`storage.js`).
 * - Snapshots for the WebView UI (`getSnapshot()`).
 *
 * It is the JavaScript core of [[law-core-contracts]], and holds the dialogs of [[law-explicit-dialogs]].
 */
import { SyncRpcBuffer, SyncRpcHost } from './sync_rpc.js';
import { StateStorage } from './storage.js';
import { HttpService } from './http_service.js';
import { TinyOsProvider } from './os_service.js';
import { savedPermissions } from './permission_file.js';
import { AppletCore, nativeMethod } from './shared/appletCore.js';
import { PERMISSION_DENIED } from './shared/permissions.js';

const HTTP_FUNCTIONS = ['httpGet', 'httpPost', 'httpRequestRaw'];

export class AppletSession extends AppletCore {
  /**
   * @param app The app object of TinyJS, for the module `os`.
   * @param permissionStore The user's choices for all applets.
   */
  constructor(sessionId, manifestPath, onStateChange = null, app = null, permissionStore = savedPermissions()) {
    super(permissionStore, ['Rikka', 'Material3']);
    this.app = app;
    this.sessionId = sessionId;
    this.manifestPath = manifestPath;
    this.onStateChange = onStateChange;

    // Normalize baseDir with forward slashes
    const normalized = manifestPath.replace(/\\/g, '/');
    const lastSlash = normalized.lastIndexOf('/');
    this.baseDir = lastSlash >= 0 ? normalized.substring(0, lastSlash) : '.';

    const storageFile = typeof tjs !== 'undefined' && tjs.tmpDir
      ? `${tjs.tmpDir.replace(/\\/g, '/')}/aisuper_storage.json`
      : null;
    this.savedValues = new StateStorage(storageFile);
    this.persistentStorage = {
      get: (area, key) => this.savedValues.get(this.manifest.id, area, key),
      put: (area, key, value) => this.savedValues.put(this.manifest.id, area, key, value),
      delete: (area, key) => this.savedValues.delete(this.manifest.id, area, key)
    };
    this.http = new HttpService();
  }

  /** Throws when the path leads outside the folder of the applet. The same as `pathInsideApplet` in Kotlin. */
  resolvePath(path) {
    const outside = () => new Error(`Path is outside of the applet folder: ${path}`);
    const parts = [];
    for (const part of path.replace(/\\/g, '/').split('/')) {
      if (part === '' || part === '.') continue;
      if (part !== '..') parts.push(part);
      else if (parts.pop() === undefined) throw outside();
    }
    if (parts[0]?.includes(':')) throw outside(); // C:/
    return `${this.baseDir}/${parts.join('/')}`;
  }

  async readTextFile(path) {
    const fullPath = this.resolvePath(path);
    const bytes = await tjs.readFile(fullPath);
    return new TextDecoder().decode(bytes);
  }

  async load() {
    await this.savedValues.init();
    this.open(JSON.parse(await this.readTextFile(this.manifestPath.split(/[\\/]/).pop())));

    const sheets = {};
    for (const [id, { file }] of Object.entries(this.manifest.styles ?? {})) {
      try {
        sheets[id] = JSON.parse(await this.readTextFile(file));
      } catch (err) {
        console.error(`[AppletSession] Failed to load style '${id}':`, err);
      }
    }
    this.setThemes(sheets);
    this.currentStyleId = (this.themes.find((it) => it.id === this.manifest.defaultStyle) ?? this.themes[0])?.id ?? null;

    if (this.manifest.entryFeature) await this.launchFeature(this.manifest.entryFeature);
  }

  createWorker() {
    return new Worker(new URL('./workers/applet_worker.js', import.meta.url));
  }

  initFields(script) {
    if (script.module !== undefined) return {};
    const sab = SyncRpcBuffer.create(512 * 1024);
    this.syncRpcHost = new SyncRpcHost(sab, (method, args) => this.call(method, args));
    return { sab };
  }

  onMessage(message, script) {
    if (message.type === '__sync_rpc__' && script === this.script) this.syncRpcHost.handleRpc();
  }

  async readScript(path, name, isModule) {
    if (path) return this.readTextFile(path);
    if (isModule) throw new Error(`Module '${name}' has no script`);
    return '';
  }

  /** The file has { layout: Widget }, or the widget itself. */
  async readLayout(path) {
    try {
      const parsed = JSON.parse(await this.readTextFile(path));
      return parsed.layout ? parsed : { layout: parsed };
    } catch (err) {
      console.error(`[AppletSession] Failed to load layout '${path}':`, err);
      return null;
    }
  }

  osProvider() {
    return new TinyOsProvider(this.app);
  }

  nativeFunctions() {
    return [...HTTP_FUNCTIONS, ...super.nativeFunctions()];
  }

  nativeModules() {
    const modules = this.declared.filter((it) => it.type === 'http' || it.type === 'os');
    return modules.some((it) => it.type === 'http') ? modules : [...modules, { type: 'http', name: 'http' }];
  }

  async callNative(method, args) {
    if (!HTTP_FUNCTIONS.includes(method)) return super.callNative(method, args);
    if (!(await this.permissions.authorize(nativeMethod('http', method)))) {
      // As without a connection, like the Kotlin core.
      return method === 'httpRequestRaw' ? JSON.stringify({ status: 0, error: PERMISSION_DENIED }) : `Error: ${PERMISSION_DENIED}`;
    }
    return this.callDevice('http', method, args, () => {
      switch (method) {
        case 'httpRequestRaw':
          return this.http.requestRaw(args[0], args[1], args[2] ?? '', args[3] ?? {});
        case 'httpGet':
          return this.http.get(args[0], args[1] ?? {});
        case 'httpPost':
          return this.http.post(args[0], args[1] ?? '', args[2] ?? {});
      }
    });
  }

  notify(reason) {
    this.onStateChange?.(this.getSnapshot(reason));
  }

  getSnapshot(reason = 'state') {
    return {
      sessionId: this.sessionId,
      reason,
      featureId: this.currentFeatureId || undefined,
      values: { ...this.values },
      layout: this.currentLayout,
      styleSheet: this.currentStyleSheet,
      framework: this.currentFramework,
      modal: this.activeModal ? { ...this.activeModal } : null
    };
  }
}
