/**
 * Mock rules: a chosen result or error instead of a real call, when the arguments match.
 *
 * @wk-id mock-rules-ts
 * @wk-tags typescript, mocks, decorators, testing
 * @wk-categories ai-harness-skill
 *
 * `AppletCore` answers calls of the scripts from these rules when a test or a development build gives it a registry, and `@mock` does the same for a
 * method of any class. `MockRegistry.kt` has the same rules for the Kotlin core, and `mock-cases.json` in
 * packages/rpc-core-ts is checked against both.
 *
 * Without imports, and only with types that can be erased, so that Node runs it as it is.
 */

export interface MockRule {
  /** Made up when it is left out. A new rule replaces the one with the same id. */
  id?: string;
  /** What to answer: a native function such as `httpGet`, `<module>.<function>` of a JS module, or the target of `@mock`. */
  target: string;
  /** The arguments by name. Those that the rule leaves out can be anything. */
  match?: Record<string, unknown>;
  result?: unknown;
  /** Fails with this message, instead of giving the result. */
  error?: string;
  /** Goes away after its first call. */
  once?: boolean;
}

export interface MockRuleInfo extends MockRule {
  id: string;
  once: boolean;
  /** How many calls it has answered. */
  hits: number;
}

/** `error` of a rule. The code tells it from a real failure. */
export class MockError extends Error {
  readonly code = -5;
  constructor(message: string) {
    super(message);
    this.name = 'MockError';
  }
}

const isRecord = (value: unknown): value is Record<string, unknown> =>
  typeof value === 'object' && value !== null && !Array.isArray(value);

/** Whether everything in [pattern] is in [actual]. An array matches by its first elements. */
export function matchesSubset(pattern: unknown, actual: unknown): boolean {
  if (pattern === undefined || pattern === actual) return true;
  if (Array.isArray(pattern)) {
    return Array.isArray(actual) && actual.length >= pattern.length && pattern.every((it, index) => matchesSubset(it, actual[index]));
  }
  return isRecord(pattern) && isRecord(actual) && Object.entries(pattern).every(([key, it]) => matchesSubset(it, actual[key]));
}

export class MockRegistry {
  private rules: MockRuleInfo[] = [];
  private counter = 0;

  inject(rule: MockRule): MockRuleInfo {
    const added = { ...rule, id: rule.id ?? `mock_${++this.counter}`, once: rule.once === true, hits: 0 };
    this.rules = [...this.rules.filter((it) => it.id !== added.id), added];
    return { ...added };
  }

  remove(id: string): boolean {
    const before = this.rules.length;
    this.rules = this.rules.filter((it) => it.id !== id);
    return this.rules.length < before;
  }

  /** Returns how many rules it removed. */
  clear(target?: string): number {
    const before = this.rules.length;
    this.rules = target === undefined ? [] : this.rules.filter((it) => it.target !== target);
    return before - this.rules.length;
  }

  list(target?: string): MockRuleInfo[] {
    return this.rules.filter((it) => target === undefined || it.target === target).map((it) => ({ ...it }));
  }

  /** The rule for this call, or null for a real call. The newest one that matches wins. */
  resolve(target: string, args: Record<string, unknown>): MockRuleInfo | null {
    const rule = this.rules.filter((it) => it.target === target && matchesSubset(it.match, args)).pop();
    if (!rule) return null;
    rule.hits++;
    if (rule.once) this.remove(rule.id);
    return rule;
  }
}

export const defaultMockRegistry = new MockRegistry();

export interface MockOptions {
  /** `Class.method` when it is left out. Give it where a bundler shortens class names, or where subclasses share it. */
  target?: string;
  /** Names for the arguments, in their order. Without them, `match` compares a single object, or `{ args }`. */
  paramNames?: string[];
  /** Answers with a Promise. */
  async?: boolean;
}

/** Method decorator: answers from the rules in `this.mocks`, `this.options.mocks` or [defaultMockRegistry]. */
export function mock(options: string | MockOptions = {}) {
  const { target, paramNames, async: isAsync }: MockOptions = typeof options === 'string' ? { target: options } : options;

  return function <This, Args extends unknown[], Return>(
    method: (this: This, ...args: Args) => Return,
    context: ClassMethodDecoratorContext<This, (this: This, ...args: Args) => Return>
  ) {
    return function (this: This, ...args: Args): Return {
      const self = this as { mocks?: unknown; options?: { mocks?: unknown }; constructor?: { name?: string } } | undefined;
      const own = self?.mocks ?? self?.options?.mocks;
      const registry = own instanceof MockRegistry ? own : defaultMockRegistry;
      const named = paramNames?.length
        ? Object.fromEntries(paramNames.slice(0, args.length).map((name, index) => [name, args[index]]))
        : args.length === 1 && isRecord(args[0]) ? args[0] : { args };

      const rule = registry.resolve(target ?? `${self?.constructor?.name ?? 'Class'}.${String(context.name)}`, named);
      if (!rule) return method.apply(this, args);
      if (rule.error !== undefined) {
        const error = new MockError(rule.error);
        if (isAsync) return Promise.reject(error) as Return;
        throw error;
      }
      return (isAsync ? Promise.resolve(rule.result) : rule.result) as Return;
    };
  };
}
