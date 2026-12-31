/**
 * Structured logs without log calls in the code: decorated methods report to a collector.
 *
 * @wk-id observability-ts
 * @wk-tags typescript, logging, trace, errors, decorators
 * @wk-categories ai-harness-skill
 *
 * - `@log()` reports the start, the end and a failure of a method to `this.collector` or `this.options.collector`.
 *   Without a collector it only calls the method.
 * - `@fails(code)` gives every failure of a method an error code.
 * - `Trace` is a collector that keeps the events in memory.
 *
 * Secrets are left out by the names of their fields, and URLs lose their query. `createLog` adds short descriptions for
 * the types of an app.
 */

export interface LogEvent {
  seq?: number;
  /** The same for all events of one call. */
  call: number;
  name: string;
  phase: 'enter' | 'exit' | 'throw';
  kinds: string[];
  ms?: number;
  depth?: number;
  /** A short description that is safe to keep. */
  data?: unknown;
  /** The real value, for the collector only. */
  value?: unknown;
}

export interface Collector {
  collect(event: LogEvent): void;
}

export interface ErrorReport {
  error: unknown;
  at: string;
  path: string[];
  input: unknown;
}

/** An app adds its own codes. */
export const UNKNOWN_ERROR = 0;

export class AppError extends Error {
  readonly code: number;
  readonly status?: number;
  readonly cause?: unknown;

  constructor({ code = UNKNOWN_ERROR, message, status, cause }: { code?: number; message: string; status?: number; cause?: unknown }) {
    super(message);
    this.name = 'AppError';
    this.code = code;
    this.status = status;
    this.cause = cause;
  }

  /** An error that has a code already keeps it, such as a `MockError`. */
  static from(error: unknown, code: number): AppError {
    if (error instanceof AppError && error.code !== UNKNOWN_ERROR) return error;
    const known = error as { code?: unknown; status?: unknown } | null | undefined;
    return new AppError({
      code: typeof known?.code === 'number' && known.code !== UNKNOWN_ERROR ? known.code : code,
      message: error instanceof Error ? error.message : String(error),
      status: typeof known?.status === 'number' ? known.status : undefined,
      cause: error,
    });
  }
}

/** The value, or an `AppError` when there is none. */
export function ensure<T>(value: T | null | undefined, code: number, message: string): T {
  if (value === null || value === undefined || value === '') throw new AppError({ code, message });
  return value;
}

export function ensureCondition(condition: boolean, code: number, message: string): void {
  if (!condition) throw new AppError({ code, message });
}

const SECRET_KEY = /token|receipt|password|secret|signature|authorization|bearer|cookie|username|email|^ctx$/i;
const MAX_STRING = 64;
const MAX_DEPTH = 3;
const MAX_ITEMS = 10;

/** Without user name, password, query and fragment. */
export const safeUrl = (url: string): string => url.replace(/\/\/[^/@?#]*@/, '//').split(/[?#]/)[0] ?? url;

const isThenable = (value: unknown): value is Promise<unknown> =>
  typeof value === 'object' && value !== null && typeof (value as { then?: unknown }).then === 'function';

const collectorOf = (self: unknown): Collector | null => {
  const { collector, options } = (self ?? {}) as { collector?: unknown; options?: { collector?: unknown } };
  const candidate = (collector ?? options?.collector) as Collector | null | undefined;
  return typeof candidate?.collect === 'function' ? candidate : null;
};

const describeList = (items: unknown[], one: (item: unknown) => unknown): unknown => {
  const first = items.slice(0, MAX_ITEMS).map(one);
  return items.length > MAX_ITEMS ? { count: items.length, first } : first;
};

let callCounter = 0;

/**
 * Makes `log` for the types of an app.
 *
 * @param kinds A short description for each type, by a name that `@log(['name'])` uses for the result.
 * @param fields Which kind an argument has, by the name of its field.
 */
export function createLog<Kinds extends Record<string, (value: any) => unknown>>(
  kinds: Kinds,
  fields: Record<string, keyof Kinds & string> = {}
) {
  type Kind = keyof Kinds & string;

  const describeAs = (kind: Kind, value: unknown): unknown => {
    if (value === null || value === undefined) return value;
    return Array.isArray(value) ? describeList(value, kinds[kind]) : kinds[kind](value);
  };

  const describe = (value: unknown, depth = 0): unknown => {
    if (value === null || value === undefined || typeof value === 'number' || typeof value === 'boolean') return value;
    if (typeof value === 'string') {
      if (/^https?:\/\//i.test(value)) return safeUrl(value);
      return value.length > MAX_STRING ? `<string ${value.length}>` : value;
    }
    if (typeof value === 'function') return '<function>';
    if (typeof value !== 'object') return String(value);
    if (Array.isArray(value)) return describeList(value, (item) => describe(item, depth + 1));

    const object = value as Record<string, unknown>;
    if (typeof object.toLog === 'function') return object.toLog();
    if (value instanceof Error) {
      return { error: value.message.replace(/\?\S*/g, ''), code: object.code, status: object.status };
    }
    if (depth >= MAX_DEPTH) return '<object>';
    return Object.fromEntries(
      Object.entries(object).map(([key, item]) => {
        if (SECRET_KEY.test(key) && item !== null && item !== undefined) return [key, '<redacted>'];
        const kind = depth === 0 && Object.prototype.hasOwnProperty.call(fields, key) ? fields[key] : undefined;
        return [key, kind ? describeAs(kind, item) : describe(item, depth + 1)];
      })
    );
  };

  /** Method decorator. The kind describes the result; without one, the result is described by its fields. */
  const log = (resultKinds: Kind[] = []) =>
    function <This, Args extends unknown[], Return>(
      method: (this: This, ...args: Args) => Return,
      context: ClassMethodDecoratorContext<This, (this: This, ...args: Args) => Return>
    ) {
      return function (this: This, ...args: Args): Return {
        const collector = collectorOf(this);
        if (!collector) return method.apply(this, args);

        const call = ++callCounter;
        const started = Date.now();
        const owner = (this as { constructor?: { name?: string } }).constructor?.name ?? 'Class';
        const event = { call, name: `${owner}.${String(context.name)}`, kinds: resultKinds };
        const input = args.length > 1 ? args : args[0];
        const succeed = (value: unknown) => {
          const data = resultKinds.length ? describeAs(resultKinds[0], value) : describe(value);
          collector.collect({ ...event, phase: 'exit', ms: Date.now() - started, data, value });
        };
        const fail = (error: unknown): never => {
          collector.collect({ ...event, phase: 'throw', ms: Date.now() - started, data: describe(error), value: error });
          throw error;
        };

        collector.collect({ ...event, phase: 'enter', data: describe(input), value: input });
        let result: Return;
        try {
          result = method.apply(this, args);
        } catch (error) {
          return fail(error);
        }
        if (isThenable(result)) return result.then((value) => (succeed(value), value), fail) as Return;
        succeed(result);
        return result;
      };
    };

  return { log, describe, describeAs };
}

export const { log, describe } = createLog({});

/** Method decorator: a failure becomes an `AppError` with this code. */
export function fails(code: number | ((firstArg: unknown) => number)) {
  return function <This, Args extends unknown[], Return>(
    method: (this: This, ...args: Args) => Return,
    _context: ClassMethodDecoratorContext<This, (this: This, ...args: Args) => Return>
  ) {
    return function (this: This, ...args: Args): Return {
      const recode = (error: unknown): never => {
        throw AppError.from(error, typeof code === 'function' ? code(args[0]) : code);
      };
      try {
        const result = method.apply(this, args);
        return isThenable(result) ? (result.then(undefined, recode) as Return) : result;
      } catch (error) {
        return recode(error);
      }
    };
  };
}

/** Keeps the last events in memory, and each error once with the methods it came through. */
export class Trace implements Collector {
  readonly options: { maxEvents: number };
  events: LogEvent[] = [];
  errors: ErrorReport[] = [];

  private open: LogEvent[] = [];
  private reported = new WeakSet<object>();
  private seqCounter = 0;

  constructor(options: { maxEvents?: number } = {}) {
    this.options = { maxEvents: options.maxEvents ?? 500 };
  }

  collect({ value, ...event }: LogEvent): void {
    if (event.phase === 'enter') {
      this.open.push(event);
    }

    const depth = this.open.length;

    if (event.phase === 'throw') {
      this.recordError(event, value);
    }

    if (event.phase !== 'enter') {
      this.open = this.open.filter((entry) => entry.call !== event.call);
    }

    this.seqCounter += 1;
    this.events.push({ seq: this.seqCounter, ...event, depth });
    if (this.events.length > this.options.maxEvents) {
      this.events.shift();
    }
  }

  query(filter: {
    limit?: number;
    phase?: LogEvent['phase'];
    nameContains?: string;
  } = {}): LogEvent[] {
    let items = this.events;
    if (filter.phase) {
      items = items.filter((e) => e.phase === filter.phase);
    }
    if (filter.nameContains) {
      const needle = filter.nameContains.toLowerCase();
      items = items.filter((e) => e.name.toLowerCase().includes(needle));
    }
    const limit = filter.limit ?? 100;
    return items.slice(Math.max(0, items.length - limit));
  }

  clear(): void {
    this.events = [];
    this.errors = [];
    this.open = [];
    this.seqCounter = 0;
  }

  private recordError(event: LogEvent, error: unknown): void {
    if (typeof error !== 'object' || error === null) return;
    const cause = (error as { cause?: unknown }).cause;
    const isRepeat =
      this.reported.has(error) ||
      (typeof cause === 'object' && cause !== null && this.reported.has(cause));
    this.reported.add(error);
    if (isRepeat) return;

    this.errors.push({
      error: event.data,
      at: event.name,
      path: this.open.map((entry) => entry.name),
      input: this.open.find((entry) => entry.call === event.call)?.data
    });
  }
}
