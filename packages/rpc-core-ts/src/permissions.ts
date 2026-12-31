/**
 * Decides whether an applet may call a protected function, for the cores written in JavaScript.
 *
 * @wk-id applet-permission-check-ts
 * @wk-tags typescript, permissions, security
 * @wk-categories applet-permissions
 *
 * The same rules as `AppletPermissions.kt` in kotlin/shared; tests/permission-cases.json is checked against both.
 * FluentOS imports this file. TinyJS has a copy without types, made by `npm run sync-template` in modules-ts,
 * so only types that can be erased are used here. See [[applet-permissions]].
 */
import type { MethodDescriptor, ParamDescriptor, Sensitivity } from './reflection';

/** The user's choice for one permission of one applet. */
export type Grant = 'ask' | 'allow' | 'deny';

export interface ModuleDescription {
  name: string;
  description?: string;
  methods: MethodDescriptor[];
}

/** What is kept about one applet; the same JSON as `AppletRecord` in Kotlin. */
export interface AppletRecord {
  name: string;
  /** The modules that it has used, so the screen can show them without running it. */
  modules: ModuleDescription[];
  grants: Record<string, Grant>;
  /** Permissions that the user refused once. The second time is final. */
  denials: string[];
}

export interface PermissionStorage {
  get(appletId: string): Promise<AppletRecord | null | undefined>;
  put(appletId: string, record: AppletRecord): Promise<unknown>;
  ids(): Promise<string[]>;
}

export interface PermissionItem {
  id: string;
  /** Completes "The applet wants to …". */
  label: string;
  sensitivity: Sensitivity;
  grant: Grant;
  /** Qualified names of the functions that it covers. */
  methods: string[];
}

/** One applet on the permission screen. */
export interface AppletPermissionList {
  id: string;
  name: string;
  permissions: PermissionItem[];
  modules: ModuleDescription[];
}

export interface PermissionQuestion {
  title: string;
  message: string;
  confirmText: string;
  cancelText: string;
  isDestructive: boolean;
}

/** The parts of a method that decide about permissions. */
export type ProtectedMethod = Pick<MethodDescriptor, 'qualifiedName' | 'sensitivity' | 'permission'> & { description?: string };

export const PERMISSION_DENIED = 'Permission denied by the user';

const LEVELS: Sensitivity[] = ['normal', 'sensitive', 'destructive'];

/** A name that this version does not know is treated as sensitive, not as harmless. */
export function sensitivityOf(method: { sensitivity?: unknown }): Sensitivity {
  if (method.sensitivity === undefined || method.sensitivity === null) return 'normal';
  const name = String(method.sensitivity).trim().toLowerCase() as Sensitivity;
  return LEVELS.includes(name) ? name : 'sensitive';
}

/** The permission that a caller needs, or null for a method that anyone may call. */
export function requiredPermission(method: ProtectedMethod): string | null {
  if (method.permission) return method.permission;
  const sensitivity = sensitivityOf(method);
  return sensitivity === 'normal' ? null : `${method.qualifiedName.split('.')[0]}.${sensitivity}`;
}

/** Of a function that does not say what it takes. */
const ANY_ARGS: ParamDescriptor[] = [{ name: 'args', type: 'array', description: 'Positional arguments array', required: false, position: 0 }];

/** The arguments by name; those of a function that does not name them are in `args`. */
export function namedArgs({ parameters }: MethodDescriptor, args: unknown[]): Record<string, unknown> {
  if (parameters === ANY_ARGS) return { args };
  const names = [...parameters].sort((a, b) => a.position - b.position).map((it) => it.name);
  return Object.fromEntries(names.slice(0, args.length).map((name, index) => [name, args[index]]));
}

/** Reads the list that a JS module gives to `registerExports`: names, or objects that also describe the function. */
export function describeExports(moduleName: string, exported: unknown): MethodDescriptor[] {
  const methods = new Map<string, MethodDescriptor>();
  for (const item of Array.isArray(exported) ? exported : []) {
    const spec: any = item && typeof item === 'object' ? item : { name: item };
    const name = typeof spec.name === 'string' ? spec.name.trim() : '';
    if (!name) continue;
    const parameters: ParamDescriptor[] = Array.isArray(spec.parameters)
      ? spec.parameters
          .filter((param: any) => param && typeof param.name === 'string')
          .map((param: any, position: number) => ({ description: '', required: true, position, ...param, type: param.type || 'string' }))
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
export function describeModule(name: string, description: string, methods: object[]): ModuleDescription {
  return {
    name,
    description,
    methods: (methods as MethodDescriptor[]).map((method) => ({ ...method, qualifiedName: `${name}.${method.name}` })),
  };
}

const defaultGrant = (sensitivity: Sensitivity): Grant => (sensitivity === 'normal' ? 'allow' : 'ask');
const strictest = (list: Sensitivity[]): Sensitivity => LEVELS[Math.max(0, ...list.map((it) => LEVELS.indexOf(it)))];
const emptyRecord = (): AppletRecord => ({ name: '', modules: [], grants: {}, denials: [] });

/** Keeps the choices of the user for all applets, outside the storage that applets can reach. */
export class PermissionStore {
  /** Goes up when the user changes a choice on the screen; a running applet then forgets what it was told. */
  revision = 0;
  storage: PermissionStorage;
  labels: Record<string, string>;
  last: Promise<unknown> = Promise.resolve();

  /** @param labels By permission; completes "The applet wants to …". */
  constructor(storage: PermissionStorage, labels: Record<string, string>) {
    this.storage = storage;
    this.labels = labels;
  }

  label(permission: string, methods: string[]): string {
    return this.labels[permission] ?? `run ${methods.join(", ")}`;
  }

  async get(appletId: string): Promise<AppletRecord> {
    return { ...emptyRecord(), ...(await this.storage.get(appletId)) };
  }

  /** One change at a time, so that none is lost. */
  update(appletId: string, change: (record: AppletRecord) => AppletRecord): Promise<void> {
    const next = this.last.then(async () => {
      const old = await this.get(appletId);
      const changed = change(old);
      if (JSON.stringify(changed) !== JSON.stringify(old)) await this.storage.put(appletId, changed);
    });
    this.last = next.catch(() => {});
    return next;
  }

  async setGrant(appletId: string, permission: string, grant: Grant): Promise<void> {
    if (!['ask', 'allow', 'deny'].includes(grant)) throw new Error(`Unknown grant '${grant}'`);
    await this.update(appletId, (record) => ({
      ...record,
      grants: { ...record.grants, [permission]: grant },
      denials: record.denials.filter((it) => it !== permission),
    }));
    this.revision++;
  }

  /** The applets that have run, by name. */
  async list(): Promise<AppletPermissionList[]> {
    const ids = await this.storage.ids();
    const lists = await Promise.all(ids.map(async (id) => {
      const record = await this.get(id);
      return { id, name: record.name || id, permissions: this.itemsOf(record), modules: record.modules };
    }));
    return lists.sort((a, b) => a.name.localeCompare(b.name));
  }

  itemsOf(record: AppletRecord): PermissionItem[] {
    return [...byPermission(record.modules)].map(([id, methods]) => {
      const names = methods.map((it) => it.qualifiedName);
      const sensitivity = strictest(methods.map(sensitivityOf));
      return { id, label: this.label(id, names), sensitivity, grant: record.grants[id] ?? defaultGrant(sensitivity), methods: names };
    });
  }
}

function byPermission(modules: ModuleDescription[]): Map<string, MethodDescriptor[]> {
  const groups = new Map<string, MethodDescriptor[]>();
  for (const method of modules.flatMap((it) => it.methods)) {
    const permission = requiredPermission(method);
    if (permission) groups.set(permission, [...(groups.get(permission) ?? []), method]);
  }
  return groups;
}

export class AppletPermissions {
  appletId: string;
  appletName: string;
  store: PermissionStore;
  ask: ((question: PermissionQuestion) => Promise<boolean | null>) | null;
  /** Refusals that count until the applet restarts. */
  refused = new Set<string>();
  seenRevision: number;
  /** The strictest function decides for all that share a permission. */
  sensitivities = new Map<string, Sensitivity>();
  /** One question at a time. */
  asking: Promise<unknown> = Promise.resolve();

  /**
   * @param ask Shows a dialog; null as an answer means that it was closed without one. Without `ask`, what is not
   * allowed yet is refused.
   */
  constructor(
    appletId: string,
    appletName: string,
    store: PermissionStore,
    ask: ((question: PermissionQuestion) => Promise<boolean | null>) | null
  ) {
    this.appletId = appletId;
    this.appletName = appletName;
    this.store = store;
    this.ask = ask;
    this.seenRevision = store.revision;
  }

  /** Remembers what the modules of the running feature do. `declared` names all modules in the manifest. */
  async describe(modules: ModuleDescription[], declared: string[]): Promise<void> {
    this.sensitivities = new Map([...byPermission(modules)].map(([id, methods]) => [id, strictest(methods.map(sensitivityOf))]));
    const current = modules.map((it) => it.name);
    await this.store.update(this.appletId, (record) => ({
      ...record,
      name: this.appletName,
      modules: [...record.modules.filter((it) => declared.includes(it.name) && !current.includes(it.name)), ...modules],
    }));
  }

  async authorize(method: ProtectedMethod): Promise<boolean> {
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

  async known(permission: string, sensitivity: Sensitivity): Promise<boolean | null> {
    if (this.seenRevision !== this.store.revision) {
      this.seenRevision = this.store.revision;
      this.refused.clear();
    }
    const grant = (await this.store.get(this.appletId)).grants[permission] ?? defaultGrant(sensitivity);
    if (grant !== 'ask') return grant === 'allow';
    return this.refused.has(permission) ? false : null;
  }

  async askUser(permission: string, sensitivity: Sensitivity, method: ProtectedMethod): Promise<boolean> {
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

  question(permission: string, destructive: boolean, method: ProtectedMethod): PermissionQuestion {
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
