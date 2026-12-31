// A copy of packages/rpc-core-ts/src/permissions.ts. Do not edit: run `npm run sync-template` in modules-ts.
/** The user's choice for one permission of one applet. */

/** What is kept about one applet; the same JSON as `AppletRecord` in Kotlin. */

                                      

/** One applet on the permission screen. */

/** The parts of a method that decide about permissions. */

export const PERMISSION_DENIED = 'Permission denied by the user';

const LEVELS                = ['normal', 'sensitive', 'destructive'];

/** A name that this version does not know is treated as sensitive, not as harmless. */
export function sensitivityOf(method                           )              {
  if (method.sensitivity === undefined || method.sensitivity === null) return 'normal';
  const name = String(method.sensitivity).trim().toLowerCase()               ;
  return LEVELS.includes(name) ? name : 'sensitive';
}

/** The permission that a caller needs, or null for a method that anyone may call. */
export function requiredPermission(method                 )                {
  if (method.permission) return method.permission;
  const sensitivity = sensitivityOf(method);
  return sensitivity === 'normal' ? null : `${method.qualifiedName.split('.')[0]}.${sensitivity}`;
}

/** Of a function that does not say what it takes. */
const ANY_ARGS                    = [{ name: 'args', type: 'array', description: 'Positional arguments array', required: false, position: 0 }];

/** The arguments by name; those of a function that does not name them are in `args`. */
export function namedArgs({ parameters }                  , args           )                          {
  if (parameters === ANY_ARGS) return { args };
  const names = [...parameters].sort((a, b) => a.position - b.position).map((it) => it.name);
  return Object.fromEntries(names.slice(0, args.length).map((name, index) => [name, args[index]]));
}

/** Reads the list that a JS module gives to `registerExports`: names, or objects that also describe the function. */
export function describeExports(moduleName        , exported         )                     {
  const methods = new Map                          ();
  for (const item of Array.isArray(exported) ? exported : []) {
    const spec      = item && typeof item === 'object' ? item : { name: item };
    const name = typeof spec.name === 'string' ? spec.name.trim() : '';
    if (!name) continue;
    const parameters                    = Array.isArray(spec.parameters)
      ? spec.parameters
          .filter((param     ) => param && typeof param.name === 'string')
          .map((param     , position        ) => ({ description: '', required: true, position, ...param, type: param.type || 'string' }))
      : ANY_ARGS;
    const sensitivity = sensitivityOf(spec);
    methods.set(name, {
      name,
      qualifiedName: `${moduleName}.${name}`,
      aliases: [`${moduleName}_${name}`],
      description: typeof spec.description === 'string' ? spec.description.trim() : '',
      parameters,
      ...(spec.returns ? { returns: String(spec.returns) } : {}),
      exposeInMcp: spec.exposeInMcp !== false,
      readOnly: spec.readOnly === true,
      ...(sensitivity === 'normal' ? {} : { sensitivity }),
      // With the name of the module, so that an applet cannot name its own permission "location".
      ...(typeof spec.permission === 'string' && spec.permission.trim() ? { permission: `${moduleName}.${spec.permission.trim()}` } : {}),
    });
  }
  return [...methods.values()];
}

/** The methods as those of the module with this name in the manifest. */
export function describeModule(name        , description        , methods          )                    {
  return {
    name,
    description,
    methods: (methods                      ).map((method) => ({ ...method, qualifiedName: `${name}.${method.name}` })),
  };
}

const defaultGrant = (sensitivity             )        => (sensitivity === 'normal' ? 'allow' : 'ask');
const strictest = (list               )              => LEVELS[Math.max(0, ...list.map((it) => LEVELS.indexOf(it)))];
const emptyRecord = ()               => ({ name: '', modules: [], grants: {}, denials: [] });

/** Keeps the choices of the user for all applets, outside the storage that applets can reach. */
export class PermissionStore {
  /** Goes up when the user changes a choice on the screen; a running applet then forgets what it was told. */
  revision = 0;
  storage                   ;
  labels                        ;
  last                   = Promise.resolve();

  /** @param labels By permission; completes "The applet wants to …". */
  constructor(storage                   , labels                        ) {
    this.storage = storage;
    this.labels = labels;
  }

  label(permission        , methods          )         {
    return this.labels[permission] ?? `run ${methods.join(", ")}`;
  }

  async get(appletId        )                        {
    return { ...emptyRecord(), ...(await this.storage.get(appletId)) };
  }

  /** One change at a time, so that none is lost. */
  update(appletId        , change                                        )                {
    const next = this.last.then(async () => {
      const old = await this.get(appletId);
      const changed = change(old);
      if (JSON.stringify(changed) !== JSON.stringify(old)) await this.storage.put(appletId, changed);
    });
    this.last = next.catch(() => {});
    return next;
  }

  async setGrant(appletId        , permission        , grant       )                {
    if (!['ask', 'allow', 'deny'].includes(grant)) throw new Error(`Unknown grant '${grant}'`);
    await this.update(appletId, (record) => ({
      ...record,
      grants: { ...record.grants, [permission]: grant },
      denials: record.denials.filter((it) => it !== permission),
    }));
    this.revision++;
  }

  /** The applets that have run, by name. */
  async list()                                  {
    const ids = await this.storage.ids();
    const lists = await Promise.all(ids.map(async (id) => {
      const record = await this.get(id);
      return { id, name: record.name || id, permissions: this.itemsOf(record), modules: record.modules };
    }));
    return lists.sort((a, b) => a.name.localeCompare(b.name));
  }

  itemsOf(record              )                   {
    return [...byPermission(record.modules)].map(([id, methods]) => {
      const names = methods.map((it) => it.qualifiedName);
      const sensitivity = strictest(methods.map(sensitivityOf));
      return { id, label: this.label(id, names), sensitivity, grant: record.grants[id] ?? defaultGrant(sensitivity), methods: names };
    });
  }
}

function byPermission(modules                     )                                  {
  const groups = new Map                            ();
  for (const method of modules.flatMap((it) => it.methods)) {
    const permission = requiredPermission(method);
    if (permission) groups.set(permission, [...(groups.get(permission) ?? []), method]);
  }
  return groups;
}

export class AppletPermissions {
  appletId        ;
  appletName        ;
  store                 ;
  ask                                                                    ;
  /** Refusals that count until the applet restarts. */
  refused = new Set        ();
  seenRevision        ;
  /** The strictest function decides for all that share a permission. */
  sensitivities = new Map                     ();
  /** One question at a time. */
  asking                   = Promise.resolve();

  /**
   * @param ask Shows a dialog; null as an answer means that it was closed without one. Without `ask`, what is not
   * allowed yet is refused.
   */
  constructor(
    appletId        ,
    appletName        ,
    store                 ,
    ask
  ) {
    this.appletId = appletId;
    this.appletName = appletName;
    this.store = store;
    this.ask = ask;
    this.seenRevision = store.revision;
  }

  /** Remembers what the modules of the running feature do. `declared` names all modules in the manifest. */
  async describe(modules                     , declared          )                {
    this.sensitivities = new Map([...byPermission(modules)].map(([id, methods]) => [id, strictest(methods.map(sensitivityOf))]));
    const current = modules.map((it) => it.name);
    await this.store.update(this.appletId, (record) => ({
      ...record,
      name: this.appletName,
      modules: [...record.modules.filter((it) => declared.includes(it.name) && !current.includes(it.name)), ...modules],
    }));
  }

  async authorize(method                 )                   {
    const permission = requiredPermission(method);
    if (!permission) return true;
    const sensitivity = strictest([sensitivityOf(method), this.sensitivities.get(permission) ?? 'normal']);
    // Outside the queue: a call that needs no question must not wait for the answer to another one.
    const known = await this.known(permission, sensitivity);
    if (known !== null) return known;
    const answer = this.asking.then(async () => (await this.known(permission, sensitivity)) ?? this.askUser(permission, sensitivity, method));
    this.asking = answer.catch(() => {});
    return answer;
  }

  async known(permission        , sensitivity             )                          {
    if (this.seenRevision !== this.store.revision) {
      this.seenRevision = this.store.revision;
      this.refused.clear();
    }
    const grant = (await this.store.get(this.appletId)).grants[permission] ?? defaultGrant(sensitivity);
    if (grant !== 'ask') return grant === 'allow';
    return this.refused.has(permission) ? false : null;
  }

  async askUser(permission        , sensitivity             , method                 )                   {
    const destructive = sensitivity === 'destructive';
    const allowed = this.ask ? await this.ask(this.question(permission, destructive, method)) : null;
    if (allowed === null) return false; // Closed without an answer.
    if (destructive) return allowed;
    if (!allowed) this.refused.add(permission);
    await this.store.update(this.appletId, (record) => {
      const refusedBefore = record.denials.includes(permission);
      const denials = record.denials.filter((it) => it !== permission);
      if (allowed) return { ...record, grants: { ...record.grants, [permission]: 'allow' }, denials };
      if (refusedBefore) return { ...record, grants: { ...record.grants, [permission]: 'deny' }, denials };
      return { ...record, denials: [...denials, permission] };
    });
    return allowed;
  }

  question(permission        , destructive         , method                 )                     {
    const label = this.store.label(permission, [method.qualifiedName]);
    const name = (this.appletName || this.appletId).slice(0, 60);
    // The words of a JS module are the applet's own, so they stay short and after ours.
    const details = label.startsWith('run ') ? (method.description ?? '').trim().slice(0, 200) : '';
    return {
      title: destructive ? 'Allow this action?' : 'Permission request',
      message: `"${name}" wants to ${label}.${details ? `\n\n${details}` : ''}`,
      confirmText: 'Allow',
      cancelText: "Don't allow",
      isDestructive: destructive,
    };
  }
}
