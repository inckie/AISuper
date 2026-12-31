/**
 * FluentOS TypeScript Self-Documenting JSON-RPC 2.0 Reflection & Router.
 *
 * @wk-id rpc-reflection-ts
 * @wk-tags typescript, json-rpc, decorators, reflection, discovery, router
 * @wk-categories native-bridge-and-rpc
 *
 * Uses standard TC39 decorators + Symbol.metadata (TypeScript 5.2+, ES2022 target)
 * so methods declare their schema once alongside their implementation, mirroring
 * Kotlin's @RpcService / @RpcMethod / @RpcParam on Android. See [[unified-rpc-surfaces]].
 */

// Polyfill Symbol.metadata for runtimes that haven't shipped it natively yet.
if (typeof (Symbol as any).metadata === 'undefined') {
  (Symbol as any).metadata = Symbol('Symbol.metadata');
}

export type RpcParamType = 'string' | 'number' | 'integer' | 'boolean' | 'object' | 'array';
export type SurfaceKind = 'os' | 'native_module' | 'js_pod' | 'remote_pod' | 'plugin';
export type SurfaceLocation = 'local' | 'remote';

/** How careful the host is before an applet may call a method; `Sensitivity` in Kotlin. */
export type Sensitivity = 'normal' | 'sensitive' | 'destructive';

export interface ParamDescriptor {
  name: string;
  type: RpcParamType;
  description?: string;
  required?: boolean;
  position: number;
  enum?: string[];
  itemsType?: RpcParamType;
}

export interface MethodDescriptor {
  name: string;
  qualifiedName: string;
  aliases?: string[];
  description: string;
  parameters: ParamDescriptor[];
  returnsDescription?: string;
  exposeInMcp: boolean;
  readOnly: boolean;
  /** Left out for `normal`. */
  sensitivity?: Sensitivity;
  /** The permission that covers this method. Methods with the same one are allowed together. */
  permission?: string;
}

export interface SurfaceDescriptor {
  name: string;
  description: string;
  kind: SurfaceKind;
  location: SurfaceLocation;
  version: string;
  remoteEndpoint?: string;
  methods: MethodDescriptor[];
}

export interface RpcCallContext {
  transport: string;
  callerId?: string;
  peerKeyId?: string;
}

export interface RpcErrorObject {
  code: number;
  message: string;
  data?: unknown;
}

export class RpcError extends Error {
  public readonly code: number;
  public readonly data?: unknown;

  constructor(code: number, message: string, data?: unknown) {
    super(message);
    this.name = 'RpcError';
    this.code = code;
    this.data = data;
  }
}

export const RPC_ERROR_CODES = {
  PARSE_ERROR: -32700,
  INVALID_REQUEST: -32600,
  METHOD_NOT_FOUND: -32601,
  INVALID_PARAMS: -32602,
  INTERNAL_ERROR: -32603,
  SURFACE_UNAVAILABLE: -32001,
  UNAUTHORIZED: -32002,
} as const;

export type RpcParamsInput = Record<string, unknown> | unknown[] | undefined | null;

export interface RpcSurface {
  readonly name: string;
  readonly description: string;
  readonly kind: SurfaceKind;
  readonly location: SurfaceLocation;
  descriptor(): SurfaceDescriptor;
  invoke(methodName: string, params: RpcParamsInput, context?: RpcCallContext): Promise<unknown>;
}

// -----------------------------------------------------------------------------
// TC39 Decorator Metadata Storage
// -----------------------------------------------------------------------------

interface StoredSurfaceMeta {
  name: string;
  description: string;
  kind: SurfaceKind;
  version: string;
}

interface StoredMethodMeta {
  propertyKey: string;
  name: string;
  aliases: string[];
  description: string;
  returnsDescription: string;
  exposeInMcp: boolean;
  readOnly: boolean;
  sensitivity?: Sensitivity;
  permission?: string;
  parameters?: ParamDescriptor[];
}

interface ClassRpcMetadata {
  surface?: StoredSurfaceMeta;
  methods: Record<string, StoredMethodMeta>;
  paramsByKey: Record<string, ParamDescriptor[]>;
}

const RPC_META_KEY = '__fluentos_rpc_meta__';

function ensureMetaBucket(metadata: DecoratorMetadataObject | undefined): ClassRpcMetadata {
  if (!metadata) {
    throw new Error('Decorator metadata is unavailable; ensure Symbol.metadata polyfill is loaded');
  }
  const rec = metadata as Record<string, unknown>;
  let bucket = rec[RPC_META_KEY] as ClassRpcMetadata | undefined;
  if (!bucket || !Object.prototype.hasOwnProperty.call(rec, RPC_META_KEY)) {
    bucket = {
      surface: bucket?.surface,
      methods: { ...(bucket?.methods || {}) },
      paramsByKey: { ...(bucket?.paramsByKey || {}) },
    };
    rec[RPC_META_KEY] = bucket;
  }
  return bucket;
}

export interface RpcSurfaceOptions {
  name: string;
  description?: string;
  kind?: SurfaceKind;
  version?: string;
}

export interface RpcMethodOptions {
  name?: string;
  description?: string;
  aliases?: string[];
  returnsDescription?: string;
  exposeInMcp?: boolean;
  readOnly?: boolean;
  sensitivity?: Sensitivity;
  permission?: string;
}

export interface RpcParamSpec {
  name: string;
  type: RpcParamType;
  description?: string;
  required?: boolean;
  enum?: string[];
  itemsType?: RpcParamType;
}

/**
 * Class decorator marking a TypeScript class as a self-documenting RPC surface.
 */
export function rpcSurface(options: RpcSurfaceOptions) {
  return function <T extends new (...args: any[]) => any>(
    _target: T,
    context: ClassDecoratorContext<T>
  ): void {
    const bucket = ensureMetaBucket(context.metadata);
    bucket.surface = {
      name: options.name,
      description: options.description || '',
      kind: options.kind || 'js_pod',
      version: options.version || '1.0.0',
    };
  };
}

/**
 * Method decorator exposing a class method on the RPC surface.
 */
export function rpcMethod(options: RpcMethodOptions = {}) {
  return function (
    _target: (...args: any[]) => any,
    context: ClassMethodDecoratorContext
  ): void {
    const key = String(context.name);
    const bucket = ensureMetaBucket(context.metadata);
    bucket.methods[key] = {
      propertyKey: key,
      name: options.name || key,
      aliases: options.aliases || [],
      description: options.description || '',
      returnsDescription: options.returnsDescription || '',
      exposeInMcp: options.exposeInMcp !== false,
      readOnly: Boolean(options.readOnly),
      sensitivity: options.sensitivity,
      permission: options.permission,
    };
  };
}

/**
 * Method decorator attaching ordered parameter descriptors for validation and discovery.
 */
export function rpcParams(...specs: RpcParamSpec[]) {
  return function (
    _target: (...args: any[]) => any,
    context: ClassMethodDecoratorContext
  ): void {
    const key = String(context.name);
    const bucket = ensureMetaBucket(context.metadata);
    bucket.paramsByKey[key] = specs.map((s, idx) => ({
      name: s.name,
      type: s.type,
      description: s.description || '',
      required: s.required !== false,
      position: idx,
      ...(s.enum && s.enum.length > 0 ? { enum: s.enum } : {}),
      ...(s.type === 'array' ? { itemsType: s.itemsType || 'string' } : {}),
    }));
  };
}

function validateAndCoerceParam(param: ParamDescriptor, value: unknown): unknown {
  if (value === undefined || value === null) {
    if (param.required !== false) {
      throw new RpcError(
        RPC_ERROR_CODES.INVALID_PARAMS,
        `Missing required parameter '${param.name}'`
      );
    }
    return undefined;
  }

  let coerced: unknown = value;
  switch (param.type) {
    case 'string':
      if (typeof value !== 'string') {
        throw new RpcError(
          RPC_ERROR_CODES.INVALID_PARAMS,
          `Parameter '${param.name}' must be a string`
        );
      }
      break;
    case 'integer':
      if (typeof value !== 'number' || !Number.isInteger(value)) {
        throw new RpcError(
          RPC_ERROR_CODES.INVALID_PARAMS,
          `Parameter '${param.name}' must be an integer`
        );
      }
      break;
    case 'number':
      if (typeof value !== 'number' || Number.isNaN(value)) {
        throw new RpcError(
          RPC_ERROR_CODES.INVALID_PARAMS,
          `Parameter '${param.name}' must be a number`
        );
      }
      break;
    case 'boolean':
      if (typeof value !== 'boolean') {
        throw new RpcError(
          RPC_ERROR_CODES.INVALID_PARAMS,
          `Parameter '${param.name}' must be a boolean`
        );
      }
      break;
    case 'array':
      if (!Array.isArray(value)) {
        throw new RpcError(
          RPC_ERROR_CODES.INVALID_PARAMS,
          `Parameter '${param.name}' must be an array`
        );
      }
      break;
    case 'object':
      if (typeof value !== 'object' || Array.isArray(value)) {
        throw new RpcError(
          RPC_ERROR_CODES.INVALID_PARAMS,
          `Parameter '${param.name}' must be an object`
        );
      }
      break;
  }

  if (param.enum && param.enum.length > 0 && !param.enum.includes(String(coerced))) {
    throw new RpcError(
      RPC_ERROR_CODES.INVALID_PARAMS,
      `Parameter '${param.name}' must be one of [${param.enum.join(', ')}]`
    );
  }
  return coerced;
}

/**
 * Wraps any class instance decorated with @rpcSurface / @rpcMethod / @rpcParams
 * into a self-documenting, validating RpcSurface.
 */
export class ReflectiveTsRpcSurface<T extends Record<string, any>> implements RpcSurface {
  public readonly name: string;
  public readonly description: string;
  public readonly kind: SurfaceKind;
  public readonly location: SurfaceLocation = 'local';

  private readonly version: string;
  private readonly instance: T;
  private readonly methodsByName = new Map<string, { descriptor: MethodDescriptor; propertyKey: string }>();
  private readonly orderedDescriptors: MethodDescriptor[] = [];

  constructor(instance: T, overrides?: Partial<RpcSurfaceOptions>) {
    this.instance = instance;
    const ctor = instance.constructor as any;
    const meta = ctor?.[(Symbol as any).metadata]?.[RPC_META_KEY] as ClassRpcMetadata | undefined;

    this.name = overrides?.name || meta?.surface?.name || ctor?.name?.toLowerCase() || 'surface';
    this.description = overrides?.description || meta?.surface?.description || '';
    this.kind = overrides?.kind || meta?.surface?.kind || 'js_pod';
    this.version = overrides?.version || meta?.surface?.version || '1.0.0';

    if (meta) {
      for (const m of Object.values(meta.methods)) {
        const params = meta.paramsByKey[m.propertyKey] || m.parameters || [];
        const desc: MethodDescriptor = {
          name: m.name,
          qualifiedName: `${this.name}.${m.name}`,
          aliases: m.aliases,
          description: m.description,
          parameters: params,
          returnsDescription: m.returnsDescription,
          exposeInMcp: m.exposeInMcp,
          readOnly: m.readOnly,
          ...(m.sensitivity && m.sensitivity !== 'normal' ? { sensitivity: m.sensitivity } : {}),
          ...(m.permission ? { permission: m.permission } : {}),
        };
        const entry = { descriptor: desc, propertyKey: m.propertyKey };
        this.orderedDescriptors.push(desc);
        this.methodsByName.set(m.name, entry);
        for (const alias of m.aliases) {
          this.methodsByName.set(alias, entry);
        }
      }
    }
  }

  descriptor(): SurfaceDescriptor {
    return {
      name: this.name,
      description: this.description,
      kind: this.kind,
      location: this.location,
      version: this.version,
      methods: this.orderedDescriptors,
    };
  }

  async invoke(
    methodName: string,
    params: RpcParamsInput,
    _context?: RpcCallContext
  ): Promise<unknown> {
    const entry = this.methodsByName.get(methodName);
    if (!entry) {
      throw new RpcError(
        RPC_ERROR_CODES.METHOD_NOT_FOUND,
        `Unknown method '${methodName}' on surface '${this.name}'`
      );
    }

    const fn = this.instance[entry.propertyKey];
    if (typeof fn !== 'function') {
      throw new RpcError(
        RPC_ERROR_CODES.INTERNAL_ERROR,
        `Bound method '${entry.propertyKey}' is not callable`
      );
    }

    const orderedParams = [...entry.descriptor.parameters].sort((a, b) => a.position - b.position);
    const args: unknown[] = [];

    if (Array.isArray(params)) {
      for (let i = 0; i < orderedParams.length; i++) {
        args.push(validateAndCoerceParam(orderedParams[i], params[i]));
      }
    } else if (params && typeof params === 'object') {
      for (const p of orderedParams) {
        args.push(validateAndCoerceParam(p, (params as Record<string, unknown>)[p.name]));
      }
    } else {
      for (const p of orderedParams) {
        args.push(validateAndCoerceParam(p, undefined));
      }
    }

    return await fn.apply(this.instance, args);
  }
}

// -----------------------------------------------------------------------------
// Surface Registry & JSON-RPC 2.0 Router
// -----------------------------------------------------------------------------

export class TsSurfaceRegistry {
  private readonly surfaces = new Map<string, RpcSurface>();
  private revision = 0;

  register(surface: RpcSurface): void {
    this.surfaces.set(surface.name, surface);
    this.revision += 1;
  }

  unregister(name: string): boolean {
    const deleted = this.surfaces.delete(name);
    if (deleted) this.revision += 1;
    return deleted;
  }

  find(name: string): RpcSurface | undefined {
    return this.surfaces.get(name);
  }

  list(): RpcSurface[] {
    return Array.from(this.surfaces.values());
  }

  descriptors(surfaceFilter?: string): SurfaceDescriptor[] {
    if (surfaceFilter) {
      const target = this.surfaces.get(surfaceFilter);
      return target ? [target.descriptor()] : [];
    }
    return this.list().map((s) => s.descriptor());
  }

  toDiscoveryPayload(options?: { baseUrl?: string; surfaceFilter?: string; mcpEnabled?: boolean }) {
    const cleanBase = (options?.baseUrl || '').replace(/\/+$/, '');
    const descs = this.descriptors(options?.surfaceFilter);
    return {
      protocol: 'jsonrpc-2.0',
      discoveryVersion: '1.0',
      mcpEnabled: options?.mcpEnabled ?? true,
      revision: this.revision,
      endpoints: {
        rpc: cleanBase ? `${cleanBase}/api/rpc` : '/api/rpc',
        discover: cleanBase ? `${cleanBase}/api/rpc/discover` : '/api/rpc/discover',
        mcp: cleanBase ? `${cleanBase}/api/mcp` : '/api/mcp',
      },
      totalSurfaces: descs.length,
      totalMethods: descs.reduce((sum, s) => sum + s.methods.length, 0),
      totalTools: descs.reduce((sum, s) => sum + s.methods.filter((m) => m.exposeInMcp).length, 0),
      surfaces: descs.map((s) => ({
        ...s,
        rpcEndpoint: cleanBase ? `${cleanBase}/api/rpc/${s.name}` : `/api/rpc/${s.name}`,
        mcpEndpoint: cleanBase ? `${cleanBase}/api/mcp/${s.name}` : `/api/mcp/${s.name}`,
        methodCount: s.methods.length,
        mcpToolCount: s.methods.filter((m) => m.exposeInMcp).length,
      })),
      methods: descs.flatMap((s) => s.methods),
    };
  }
}

export class TsRpcRouter {
  public readonly registry: TsSurfaceRegistry;

  constructor(registry: TsSurfaceRegistry = new TsSurfaceRegistry()) {
    this.registry = registry;
  }

  async call(
    method: string,
    params?: RpcParamsInput,
    surfaceScope?: string,
    context: RpcCallContext = { transport: 'local' }
  ): Promise<unknown> {
    const trimmed = String(method || '').trim();
    if (!trimmed) {
      throw new RpcError(RPC_ERROR_CODES.INVALID_REQUEST, 'Method name must be non-empty');
    }

    if (trimmed === 'rpc.discover') {
      const requestedSurface =
        surfaceScope ||
        (params && !Array.isArray(params) && typeof params === 'object'
          ? String((params as Record<string, unknown>).surface || '').trim() || undefined
          : Array.isArray(params) && typeof params[0] === 'string'
            ? params[0].trim() || undefined
            : undefined);
      return this.registry.toDiscoveryPayload({ surfaceFilter: requestedSurface });
    }

    if (trimmed === 'rpc.listSurfaces' || trimmed === 'rpc.list_surfaces') {
      return {
        surfaces: this.registry.descriptors(surfaceScope).map((s) => ({
          name: s.name,
          description: s.description,
          kind: s.kind,
          location: s.location,
          methodCount: s.methods.length,
        })),
      };
    }

    if (trimmed === 'rpc.ping') {
      return { ok: true, timestamp: Date.now(), ...(surfaceScope ? { surface: surfaceScope } : {}) };
    }

    let targetName: string;
    let localMethod: string;
    if (surfaceScope) {
      if (trimmed.includes('.')) {
        const dot = trimmed.indexOf('.');
        const prefix = trimmed.slice(0, dot);
        if (prefix !== surfaceScope) {
          throw new RpcError(
            RPC_ERROR_CODES.METHOD_NOT_FOUND,
            `Method '${trimmed}' is outside scoped surface '${surfaceScope}'`
          );
        }
        targetName = surfaceScope;
        localMethod = trimmed.slice(dot + 1);
      } else {
        targetName = surfaceScope;
        localMethod = trimmed;
      }
    } else {
      const dot = trimmed.indexOf('.');
      if (dot <= 0) {
        throw new RpcError(
          RPC_ERROR_CODES.METHOD_NOT_FOUND,
          `Method '${trimmed}' must be qualified as '<surface>.<method>'`
        );
      }
      targetName = trimmed.slice(0, dot);
      localMethod = trimmed.slice(dot + 1);
    }

    const surface = this.registry.find(targetName);
    if (!surface) {
      throw new RpcError(RPC_ERROR_CODES.METHOD_NOT_FOUND, `Unknown RPC surface '${targetName}'`);
    }
    return await surface.invoke(localMethod, params, context);
  }

  async handleJsonRpc(
    rawJson: string,
    surfaceScope?: string,
    context: RpcCallContext = { transport: 'http' }
  ): Promise<string | null> {
    let parsed: unknown;
    try {
      parsed = JSON.parse(rawJson);
    } catch (err: any) {
      return JSON.stringify({
        jsonrpc: '2.0',
        id: null,
        error: {
          code: RPC_ERROR_CODES.PARSE_ERROR,
          message: `Parse error: ${err?.message || 'Invalid JSON'}`,
        },
      });
    }

    if (Array.isArray(parsed)) {
      if (parsed.length === 0) {
        return JSON.stringify({
          jsonrpc: '2.0',
          id: null,
          error: { code: RPC_ERROR_CODES.INVALID_REQUEST, message: 'Empty batch request' },
        });
      }
      const replies: unknown[] = [];
      for (const item of parsed) {
        const rep = await this.handleSingleObject(item, surfaceScope, context);
        if (rep !== null) replies.push(rep);
      }
      return replies.length > 0 ? JSON.stringify(replies) : null;
    }

    const reply = await this.handleSingleObject(parsed, surfaceScope, context);
    return reply !== null ? JSON.stringify(reply) : null;
  }

  private async handleSingleObject(
    req: unknown,
    surfaceScope?: string,
    context?: RpcCallContext
  ): Promise<Record<string, unknown> | null> {
    if (!req || typeof req !== 'object' || Array.isArray(req)) {
      return {
        jsonrpc: '2.0',
        id: null,
        error: { code: RPC_ERROR_CODES.INVALID_REQUEST, message: 'Request must be a JSON object' },
      };
    }

    const obj = req as Record<string, unknown>;
    const hasId = Object.prototype.hasOwnProperty.call(obj, 'id') && obj.id !== undefined;
    const id = hasId ? obj.id : null;
    const method = typeof obj.method === 'string' ? obj.method.trim() : '';

    if (!method) {
      if (!hasId) return null;
      return {
        jsonrpc: '2.0',
        id,
        error: { code: RPC_ERROR_CODES.INVALID_REQUEST, message: "Missing 'method' field" },
      };
    }

    try {
      const result = await this.call(method, obj.params as RpcParamsInput, surfaceScope, context);
      if (!hasId) return null;
      return {
        jsonrpc: '2.0',
        id,
        result: result === undefined ? null : result,
      };
    } catch (err: any) {
      if (!hasId) return null;
      if (err instanceof RpcError) {
        return {
          jsonrpc: '2.0',
          id,
          error: {
            code: err.code,
            message: err.message,
            ...(err.data !== undefined ? { data: err.data } : {}),
          },
        };
      }
      return {
        jsonrpc: '2.0',
        id,
        error: {
          code: RPC_ERROR_CODES.INTERNAL_ERROR,
          message: err?.message || 'Internal error',
        },
      };
    }
  }
}
