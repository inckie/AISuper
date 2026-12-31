/**
 * @wk-id tinyjs/permission-file
 * @wk-title Saved Permissions (permission_file.js)
 * @wk-tags tinyjs, permissions, persistence
 * @wk-categories tinyjs-runtime, applet-permissions
 *
 * # Saved Permissions
 *
 * Keeps the user's choices of [[applet-permissions]] in `~/.aisuper/tinyjs-permissions.json`, apart from the storage of
 * the applets, which they can write.
 */
import { NATIVE_MODULES } from './shared/nativeModules.js';
import { PermissionStore } from './shared/permissions.js';

/** One JSON file with all records. Without a path, or outside TinyJS, they last as long as the process. */
export class PermissionFile {
  constructor(dir = null) {
    this.dir = dir;
    this.records = null;
  }

  async load() {
    if (this.records) return this.records;
    let saved = {};
    if (this.dir) {
      try {
        saved = JSON.parse(new TextDecoder().decode(await tjs.readFile(`${this.dir}/tinyjs-permissions.json`)));
      } catch (_) {} // Not there yet
    }
    return (this.records ??= new Map(Object.entries(saved)));
  }

  async get(id) {
    return (await this.load()).get(id);
  }

  async ids() {
    return [...(await this.load()).keys()];
  }

  async put(id, record) {
    const records = await this.load();
    records.set(id, record);
    if (!this.dir) return;
    try {
      await tjs.makeDir(this.dir, { recursive: true });
      await tjs.writeFile(`${this.dir}/tinyjs-permissions.json`, new TextEncoder().encode(JSON.stringify(Object.fromEntries(records), null, 2)));
    } catch (err) {
      console.error('[Permissions] Not saved:', err);
    }
  }
}

let store = null;

/** The store of this installation. */
export function savedPermissions() {
  const home = typeof tjs !== 'undefined' && tjs.homeDir;
  return (store ??= new PermissionStore(new PermissionFile(home ? `${home.replace(/\\/g, '/')}/.aisuper` : null), NATIVE_MODULES.permissionLabels));
}
