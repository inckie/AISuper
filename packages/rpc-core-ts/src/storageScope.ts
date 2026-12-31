/**
 * Which storage area a script reaches, for the cores written in JavaScript.
 *
 * @wk-id applet-storage-scope-ts
 * @wk-tags typescript, storage, scoped-state
 * @wk-categories applet-lifecycle
 *
 * The same rules as `ScopedStateStorage.kt`. TinyJS has a copy without types, see `sync-template` in modules-ts.
 */
export interface StorageCaller {
  featureId: string;
  /** The module that calls; left out for the feature script. */
  moduleId?: string | null;
}

export interface StorageArea {
  scope: 'applet' | 'feature' | 'module' | 'module.global';
  /** Names the area inside the applet: none for `applet`, then the feature, the module or both. */
  ids: string[];
}

/** A wrong scope is an error: another area would mix data that must stay apart. */
export function resolveStorageScope(rawScope: unknown, { featureId, moduleId }: StorageCaller): StorageArea {
  const scope = String(rawScope).trim().toLowerCase();
  switch (scope) {
    case 'applet':
      return { scope, ids: [] };
    case 'feature':
      return { scope, ids: [featureId] };
    case 'module':
    case 'module.global':
      if (!moduleId) throw new Error(`'${scope}' scope is only for modules`);
      return { scope, ids: scope === 'module' ? [featureId, moduleId] : [moduleId] };
    default:
      throw new Error(`Invalid 'scope' value: '${rawScope}'. Valid scopes are: applet, feature, module, module.global`);
  }
}
