// A copy of packages/rpc-core-ts/src/storageScope.ts. Do not edit: run `npm run sync-template` in modules-ts.
/** A wrong scope is an error: another area would mix data that must stay apart. */
export function resolveStorageScope(rawScope         , { featureId, moduleId }               )              {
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
