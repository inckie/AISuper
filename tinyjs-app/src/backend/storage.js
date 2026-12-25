/**
 * @wk-id tinyjs/storage
 * @wk-title Scoped Transient and Persistent Storage (storage.js)
 * @wk-tags tinyjs, storage, persistence, scoped-state
 * @wk-categories tinyjs-runtime
 *
 * # Scoped Transient and Persistent Storage
 *
 * Implements the AISuper storage contract supporting both in-memory transient storage
 * (`storageGet`, `storagePut`) and file-backed persistent storage (`persistentStorageGet`, `persistentStoragePut`).
 *
 * ## Scoping Rules (`buildKey`)
 * - `applet`: Scoped across the entire applet (`applet:${appletId}:${key}`). Used for auth sessions and tokens.
 * - `feature`: Scoped to a specific feature (`feature:${appletId}:${featureId}:${key}`).
 * - `module`: Scoped to a feature's module (`module:${appletId}:${featureId}:${moduleName}:${key}`).
 * - `module.global`: Shared across features for a given module (`mod_global:${appletId}:${moduleName}:${key}`).
 * - Any other scope is an error, and so is a module scope in a feature script, as in the Kotlin core.
 *
 * ## Persistence
 * When configured with a file path (defaults to `${tjs.tmpDir}/aisuper_storage.json`), all persistent puts/deletes
 * write JSON to disk, while `init()` ensures existing data is fully loaded prior to applet script execution.
 */

export class StateStorage {
  constructor(persistentFilePath = null) {
    this.memory = new Map();
    this.persistent = new Map();
    this.persistentFilePath = persistentFilePath;
    this.loadPersistent();
  }

  async init() {
    if (!this.persistentFilePath || typeof tjs === 'undefined') return;
    try {
      const data = await tjs.readFile(this.persistentFilePath);
      const str = new TextDecoder().decode(data);
      const obj = JSON.parse(str);
      for (const [k, v] of Object.entries(obj)) {
        this.persistent.set(k, v);
      }
    } catch (_) {}
  }

  loadPersistent() {
    this.init().catch(() => {});
  }

  savePersistent() {
    if (!this.persistentFilePath || typeof tjs === 'undefined') return;
    try {
      const obj = {};
      for (const [k, v] of this.persistent.entries()) {
        obj[k] = v;
      }
      const data = new TextEncoder().encode(JSON.stringify(obj, null, 2));
      tjs.writeFile(this.persistentFilePath, data).catch(() => {});
    } catch (_) {}
  }

  buildKey(scope, appletId, featureId, moduleName, key) {
    // An id with a ":" must not reach into the keys of another applet. Ordinary ids stay as they are.
    const [applet, feature, module] = [appletId, featureId, moduleName].map((id) => String(id ?? '').replace(/[%:]/g, encodeURIComponent));
    const name = String(scope).trim().toLowerCase();
    if ((name === 'module' || name === 'module.global') && !module) {
      throw new Error(`'${name}' scope is only for modules`);
    }
    switch (name) {
      case 'applet':
        return `applet:${applet}:${key}`;
      case 'feature':
        return `feature:${applet}:${feature}:${key}`;
      case 'module':
        return `module:${applet}:${feature}:${module}:${key}`;
      case 'module.global':
        return `mod_global:${applet}:${module}:${key}`;
      default:
        throw new Error(`Invalid 'scope' value: '${scope}'. Valid scopes are: applet, feature, module, module.global`);
    }
  }

  /**
   * Where the key is now. Modules used to share one area named "default": a value that is still there
   * is found until the module saves or deletes its own.
   */
  locate(isPersistent, scope, ctx, key) {
    const store = isPersistent ? this.persistent : this.memory;
    const fullKey = this.buildKey(scope, ctx.appletId, ctx.featureId, ctx.moduleName, key);
    const oldKey = isPersistent && fullKey.startsWith('mod')
      ? this.buildKey(scope, ctx.appletId, ctx.featureId, 'default', key)
      : fullKey;
    return { store, fullKey, oldKey };
  }

  getString(isPersistent, scope, ctx, key) {
    const val = this.getObject(isPersistent, scope, ctx, key);
    return typeof val === 'string' ? val : (val != null ? JSON.stringify(val) : null);
  }

  putString(isPersistent, scope, ctx, key, value) {
    this.putObject(isPersistent, scope, ctx, key, String(value));
    return value;
  }

  delete(isPersistent, scope, ctx, key) {
    const { store, fullKey, oldKey } = this.locate(isPersistent, scope, ctx, key);
    // null hides the old value, which another module may still need
    if (oldKey !== fullKey && store.has(oldKey)) store.set(fullKey, null);
    else store.delete(fullKey);
    if (isPersistent) this.savePersistent();
  }

  getObject(isPersistent, scope, ctx, key) {
    const { store, fullKey, oldKey } = this.locate(isPersistent, scope, ctx, key);
    return store.get(store.has(fullKey) ? fullKey : oldKey) ?? null;
  }

  putObject(isPersistent, scope, ctx, key, value) {
    const { store, fullKey } = this.locate(isPersistent, scope, ctx, key);
    store.set(fullKey, value);
    if (isPersistent) this.savePersistent();
    return value;
  }
}
