// A copy of packages/diagnostics-ts/src/mocking.ts. Do not edit: run `npm run sync-template` in modules-ts.
/** `error` of a rule. The code tells it from a real failure. */
export class MockError extends Error {
           code = -5;
  constructor(message        ) {
    super(message);
    this.name = 'MockError';
  }
}

const isRecord = (value         )                                   =>
  typeof value === 'object' && value !== null && !Array.isArray(value);

/** Whether everything in [pattern] is in [actual]. An array matches by its first elements. */
export function matchesSubset(pattern         , actual         )          {
  if (pattern === undefined || pattern === actual) return true;
  if (Array.isArray(pattern)) {
    return Array.isArray(actual) && actual.length >= pattern.length && pattern.every((it, index) => matchesSubset(it, actual[index]));
  }
  return isRecord(pattern) && isRecord(actual) && Object.entries(pattern).every(([key, it]) => matchesSubset(it, actual[key]));
}

export class MockRegistry {
          rules                 = [];
          counter = 0;

  inject(rule          )               {
    const added = { ...rule, id: rule.id ?? `mock_${++this.counter}`, once: rule.once === true, hits: 0 };
    this.rules = [...this.rules.filter((it) => it.id !== added.id), added];
    return { ...added };
  }

  remove(id        )          {
    const before = this.rules.length;
    this.rules = this.rules.filter((it) => it.id !== id);
    return this.rules.length < before;
  }

  /** Returns how many rules it removed. */
  clear(target         )         {
    const before = this.rules.length;
    this.rules = target === undefined ? [] : this.rules.filter((it) => it.target !== target);
    return before - this.rules.length;
  }

  list(target         )                 {
    return this.rules.filter((it) => target === undefined || it.target === target).map((it) => ({ ...it }));
  }

  /** The rule for this call, or null for a real call. The newest one that matches wins. */
  resolve(target        , args                         )                      {
    const rule = this.rules.filter((it) => it.target === target && matchesSubset(it.match, args)).pop();
    if (!rule) return null;
    rule.hits++;
    if (rule.once) this.remove(rule.id);
    return rule;
  }
}

export const defaultMockRegistry = new MockRegistry();

/** Method decorator: answers from the rules in `this.mocks`, `this.options.mocks` or [defaultMockRegistry]. */
export function mock(options                       = {}) {
  const { target, paramNames, async: isAsync }              = typeof options === 'string' ? { target: options } : options;

  return function                                       (
    method                                       ,
    context
  ) {
    return function (            ...args      )         {
      const self = this                                                                                                   ;
      const own = self?.mocks ?? self?.options?.mocks;
      const registry = own instanceof MockRegistry ? own : defaultMockRegistry;
      const named = paramNames?.length
        ? Object.fromEntries(paramNames.slice(0, args.length).map((name, index) => [name, args[index]]))
        : args.length === 1 && isRecord(args[0]) ? args[0] : { args };

      const rule = registry.resolve(target ?? `${self?.constructor?.name ?? 'Class'}.${String(context.name)}`, named);
      if (!rule) return method.apply(this, args);
      if (rule.error !== undefined) {
        const error = new MockError(rule.error);
        if (isAsync) return Promise.reject(error)          ;
        throw error;
      }
      return (isAsync ? Promise.resolve(rule.result) : rule.result)          ;
    };
  };
}
