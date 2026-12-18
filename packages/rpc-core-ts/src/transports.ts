/**
 * FluentOS Pluggable JSON-RPC 2.0 Transports for Browser / Web Workers / Node.
 *
 * @wk-id rpc-transports-ts
 * @wk-tags typescript, json-rpc, transport, websocket, http, remote-pod
 * @wk-categories native-bridge-and-rpc
 *
 * - LocalRpcTransport: direct in-process call to a TsRpcRouter
 * - HttpRpcTransport: HTTP POST JSON-RPC 2.0
 * - WebSocketRpcTransport: persistent full-duplex JSON-RPC 2.0 with auto-reconnect + push subscriptions
 * - RemoteRpcSurface: mounts a remote pod/server into a local TsSurfaceRegistry via rpc.discover
 * See [[unified-rpc-surfaces]].
 */

import {
  RPC_ERROR_CODES,
  RpcCallContext,
  RpcError,
  RpcParamsInput,
  RpcSurface,
  SurfaceDescriptor,
  SurfaceKind,
  SurfaceLocation,
  TsRpcRouter,
} from './reflection';

export type RpcNotificationHandler = (method: string, params: Record<string, any>) => void;

export interface RpcTransport {
  readonly transportName: string;
  readonly endpointDescription: string;
  call<T = unknown>(method: string, params?: RpcParamsInput): Promise<T>;
  subscribe?(handler: RpcNotificationHandler): () => void;
  close?(): void;
}

export class LocalRpcTransport implements RpcTransport {
  public readonly transportName = 'local';
  public readonly endpointDescription = 'in-process';

  constructor(
    private readonly router: TsRpcRouter,
    private readonly surfaceScope?: string
  ) {}

  async call<T = unknown>(method: string, params?: RpcParamsInput): Promise<T> {
    return (await this.router.call(method, params, this.surfaceScope, {
      transport: 'local',
    })) as T;
  }
}

export class HttpRpcTransport implements RpcTransport {
  public readonly transportName = 'http';
  public readonly endpointDescription: string;
  private reqId = 1;

  constructor(
    private readonly endpointUrl: string,
    private readonly getHeaders?: () => Record<string, string>
  ) {
    this.endpointDescription = endpointUrl;
  }

  async call<T = unknown>(method: string, params?: RpcParamsInput): Promise<T> {
    const id = this.reqId++;
    const payload: Record<string, unknown> = {
      jsonrpc: '2.0',
      id,
      method,
    };
    if (params !== undefined && params !== null) {
      payload.params = params;
    }

    const headers: Record<string, string> = {
      'Content-Type': 'application/json',
      ...(this.getHeaders ? this.getHeaders() : {}),
    };

    const resp = await fetch(this.endpointUrl, {
      method: 'POST',
      headers,
      body: JSON.stringify(payload),
    });

    if (resp.status === 401 || resp.status === 403) {
      const errBody = await resp.json().catch(() => ({}));
      throw new RpcError(
        RPC_ERROR_CODES.UNAUTHORIZED,
        errBody?.error || `HTTP ${resp.status}`,
        errBody
      );
    }

    const data = await resp.json().catch(() => null);
    if (!resp.ok && !data?.error) {
      throw new RpcError(
        RPC_ERROR_CODES.SURFACE_UNAVAILABLE,
        `HTTP ${resp.status} from ${this.endpointUrl}`
      );
    }

    if (data?.error) {
      throw new RpcError(
        Number(data.error.code ?? RPC_ERROR_CODES.INTERNAL_ERROR),
        String(data.error.message || 'Remote RPC error'),
        data.error.data
      );
    }
    return data?.result as T;
  }
}

export type WsConnectionState = 'disconnected' | 'connecting' | 'connected';

export class WebSocketRpcTransport implements RpcTransport {
  public readonly transportName = 'websocket';
  public readonly endpointDescription: string;

  private ws: WebSocket | null = null;
  private state: WsConnectionState = 'disconnected';
  private reqId = 1;
  private closedManually = false;
  private reconnectTimer: ReturnType<typeof setTimeout> | null = null;
  private reconnectAttempt = 0;

  private readonly pending = new Map<
    number,
    {
      resolve: (val: unknown) => void;
      reject: (err: Error) => void;
      timer: ReturnType<typeof setTimeout>;
    }
  >();
  private readonly notificationListeners = new Set<RpcNotificationHandler>();
  private readonly stateListeners = new Set<(state: WsConnectionState) => void>();

  constructor(
    private readonly urlProvider: () => string,
    private readonly requestTimeoutMs: number = 25000
  ) {
    this.endpointDescription = urlProvider();
  }

  getState(): WsConnectionState {
    return this.state;
  }

  onStateChange(listener: (state: WsConnectionState) => void): () => void {
    this.stateListeners.add(listener);
    return () => this.stateListeners.delete(listener);
  }

  subscribe(handler: RpcNotificationHandler): () => void {
    this.notificationListeners.add(handler);
    this.ensureConnected();
    return () => {
      this.notificationListeners.delete(handler);
    };
  }

  private setState(next: WsConnectionState): void {
    if (this.state === next) return;
    this.state = next;
    for (const listener of this.stateListeners) {
      try {
        listener(next);
      } catch {
        // Ignore listener errors
      }
    }
  }

  ensureConnected(): void {
    if (this.closedManually || typeof WebSocket === 'undefined') return;
    if (
      this.ws &&
      (this.ws.readyState === WebSocket.OPEN || this.ws.readyState === WebSocket.CONNECTING)
    ) {
      return;
    }

    const url = this.urlProvider();
    this.setState('connecting');
    try {
      const socket = new WebSocket(url);
      this.ws = socket;

      socket.onopen = () => {
        this.reconnectAttempt = 0;
        this.setState('connected');
      };

      socket.onmessage = (ev) => {
        if (typeof ev.data !== 'string') return;
        let msg: any;
        try {
          msg = JSON.parse(ev.data);
        } catch {
          return;
        }
        const items = Array.isArray(msg) ? msg : [msg];
        for (const item of items) {
          if (!item || typeof item !== 'object') continue;
          const hasId = Object.prototype.hasOwnProperty.call(item, 'id') && item.id !== null;
          if (hasId && typeof item.id === 'number' && this.pending.has(item.id)) {
            const waiter = this.pending.get(item.id)!;
            this.pending.delete(item.id);
            clearTimeout(waiter.timer);
            if (item.error) {
              waiter.reject(
                new RpcError(
                  Number(item.error.code ?? RPC_ERROR_CODES.INTERNAL_ERROR),
                  String(item.error.message || 'RPC error'),
                  item.error.data
                )
              );
            } else {
              waiter.resolve(item.result);
            }
          } else if (typeof item.method === 'string') {
            const paramsObj =
              item.params && typeof item.params === 'object' ? item.params : {};
            for (const handler of this.notificationListeners) {
              try {
                handler(item.method, paramsObj);
              } catch {
                // Ignore subscriber errors
              }
            }
          }
        }
      };

      socket.onclose = () => {
        if (this.ws === socket) {
          this.ws = null;
        }
        this.setState('disconnected');
        this.rejectAllPending('WebSocket connection closed');
        if (!this.closedManually && this.notificationListeners.size > 0) {
          this.scheduleReconnect();
        }
      };

      socket.onerror = () => {
        // onclose will follow and handle cleanup/reconnect
      };
    } catch {
      this.setState('disconnected');
      if (!this.closedManually && this.notificationListeners.size > 0) {
        this.scheduleReconnect();
      }
    }
  }

  private scheduleReconnect(): void {
    if (this.reconnectTimer !== null || this.closedManually) return;
    const delayMs = Math.min(15000, 1000 * Math.pow(1.6, this.reconnectAttempt));
    this.reconnectAttempt += 1;
    this.reconnectTimer = setTimeout(() => {
      this.reconnectTimer = null;
      if (!this.closedManually && this.notificationListeners.size > 0) {
        this.ensureConnected();
      }
    }, delayMs);
  }

  private rejectAllPending(reason: string): void {
    for (const [id, waiter] of this.pending.entries()) {
      clearTimeout(waiter.timer);
      waiter.reject(new RpcError(RPC_ERROR_CODES.SURFACE_UNAVAILABLE, reason));
      this.pending.delete(id);
    }
  }

  async call<T = unknown>(method: string, params?: RpcParamsInput): Promise<T> {
    this.ensureConnected();
    const socket = this.ws;
    if (!socket || socket.readyState !== WebSocket.OPEN) {
      throw new RpcError(RPC_ERROR_CODES.SURFACE_UNAVAILABLE, 'WebSocket is not connected');
    }

    const id = this.reqId++;
    const payload: Record<string, unknown> = {
      jsonrpc: '2.0',
      id,
      method,
    };
    if (params !== undefined && params !== null) {
      payload.params = params;
    }

    return await new Promise<T>((resolve, reject) => {
      const timer = setTimeout(() => {
        this.pending.delete(id);
        reject(new RpcError(RPC_ERROR_CODES.SURFACE_UNAVAILABLE, `RPC call '${method}' timed out`));
      }, this.requestTimeoutMs);

      this.pending.set(id, {
        resolve: resolve as (val: unknown) => void,
        reject,
        timer,
      });

      try {
        socket.send(JSON.stringify(payload));
      } catch (err: any) {
        clearTimeout(timer);
        this.pending.delete(id);
        reject(new RpcError(RPC_ERROR_CODES.SURFACE_UNAVAILABLE, err?.message || 'WS send failed'));
      }
    });
  }

  close(): void {
    this.closedManually = true;
    if (this.reconnectTimer !== null) {
      clearTimeout(this.reconnectTimer);
      this.reconnectTimer = null;
    }
    this.rejectAllPending('WebSocket transport closed');
    try {
      this.ws?.close();
    } catch {
      // Ignore close error
    }
    this.ws = null;
    this.setState('disconnected');
  }
}

export class RemoteRpcSurface implements RpcSurface {
  public readonly name: string;
  public readonly kind: SurfaceKind = 'remote_pod';
  public readonly location: SurfaceLocation = 'remote';

  private cachedDescriptor: SurfaceDescriptor;

  constructor(
    name: string,
    private readonly transport: RpcTransport,
    private readonly remoteSurfaceName?: string,
    initialDescription: string = ''
  ) {
    this.name = name;
    this.cachedDescriptor = {
      name,
      description: initialDescription || `Remote RPC surface at ${transport.endpointDescription}`,
      kind: 'remote_pod',
      location: 'remote',
      version: '1.0.0',
      remoteEndpoint: transport.endpointDescription,
      methods: [],
    };
  }

  get description(): string {
    return this.cachedDescriptor.description;
  }

  descriptor(): SurfaceDescriptor {
    return this.cachedDescriptor;
  }

  async refreshDiscovery(): Promise<SurfaceDescriptor> {
    const discoverParams = this.remoteSurfaceName ? { surface: this.remoteSurfaceName } : undefined;
    const result = (await this.transport.call<any>('rpc.discover', discoverParams)) || {};
    const surfaces: any[] = Array.isArray(result.surfaces) ? result.surfaces : [];
    const target =
      (this.remoteSurfaceName
        ? surfaces.find((s) => s?.name === this.remoteSurfaceName)
        : surfaces[0]) || surfaces[0];

    if (!target) {
      throw new RpcError(
        RPC_ERROR_CODES.SURFACE_UNAVAILABLE,
        `Remote endpoint '${this.transport.endpointDescription}' returned no matching surfaces`
      );
    }

    const methods = (Array.isArray(target.methods) ? target.methods : []).map((m: any) => ({
      name: String(m.name || ''),
      qualifiedName: `${this.name}.${m.name}`,
      aliases: Array.isArray(m.aliases) ? m.aliases : [],
      description: String(m.description || ''),
      parameters: Array.isArray(m.parameters) ? m.parameters : [],
      returnsDescription: String(m.returnsDescription || ''),
      exposeInMcp: m.exposeInMcp !== false,
      readOnly: Boolean(m.readOnly),
    }));

    this.cachedDescriptor = {
      name: this.name,
      description: String(target.description || this.cachedDescriptor.description),
      kind: 'remote_pod',
      location: 'remote',
      version: String(target.version || '1.0.0'),
      remoteEndpoint: this.transport.endpointDescription,
      methods,
    };
    return this.cachedDescriptor;
  }

  async invoke(
    methodName: string,
    params: RpcParamsInput,
    _context?: RpcCallContext
  ): Promise<unknown> {
    const targetMethod = this.remoteSurfaceName
      ? `${this.remoteSurfaceName}.${methodName}`
      : methodName;
    return await this.transport.call(targetMethod, params);
  }
}
