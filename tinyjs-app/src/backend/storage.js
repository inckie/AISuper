/**
 * @wk-id tinyjs/storage
 * @wk-title Persistent Storage (storage.js)
 * @wk-tags tinyjs, storage, persistence, scoped-state
 * @wk-categories tinyjs-runtime
 *
 * # Persistent Storage
 *
 * Keeps the values of `persistentStorageGet`, `persistentStoragePut` and the like in a file, for all applets.
 * The scopes and the transient values are in the shared core (`shared/storageScope.js`, `shared/appletCore.js`).
 *
 * ## Keys (`buildKey`)
 * - `applet`: `applet:${appletId}:${key}`
 * - `feature`: `feature:${appletId}:${featureId}:${key}`
 * - `module`: `module:${appletId}:${featureId}:${moduleName}:${key}`
 * - `module.global`: `mod_global:${appletId}:${moduleName}:${key}`
 *
 * ## Persistence
 * When configured with a file path (defaults to `${tjs.tmpDir}/aisuper_storage.json`), all puts and deletes
 * write JSON to disk, while `init()` ensures existing data is fully loaded prior to applet script execution.
 */

export class StateStorage {
  constructor(persistentFilePath = null) {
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

  buildKey(appletId, { scope, ids }, key) {
    // An id with a ":" must not reach into the keys of another applet. Ordinary ids stay as they are.
    const names = [appletId, ...ids].map((id) => String(id).replace(/[%:]/g, encodeURIComponent));
    return [scope === 'module.global' ? 'mod_global' : scope, ...names, key].join(':');
  }

  /**
   * Where the key is now. Modules used to share one area named "default": a value that is still there
   * is found until the module saves or deletes its own.
   */
  locate(appletId, area, key) {
    const fullKey = this.buildKey(appletId, area, key);
    const oldKey = area.scope.startsWith('module')
      ? this.buildKey(appletId, { ...area, ids: [...area.ids.slice(0, -1), 'default'] }, key)
      : fullKey;
    return { fullKey, oldKey };
  }

  /** @param area From `resolveStorageScope`. */
  get(appletId, area, key) {
    const { fullKey, oldKey } = this.locate(appletId, area, key);
    const value = this.persistent.get(this.persistent.has(fullKey) ? fullKey : oldKey) ?? null;
    return value === null || typeof value === 'string' ? value : JSON.stringify(value); // Objects were once kept as they are.
  }

  put(appletId, area, key, value) {
    this.persistent.set(this.buildKey(appletId, area, key), value);
    this.savePersistent();
  }

  delete(appletId, area, key) {
    const { fullKey, oldKey } = this.locate(appletId, area, key);
    // null hides the old value, which another module may still need
    if (oldKey !== fullKey && this.persistent.has(oldKey)) this.persistent.set(fullKey, null);
    else this.persistent.delete(fullKey);
    this.savePersistent();
  }
}
