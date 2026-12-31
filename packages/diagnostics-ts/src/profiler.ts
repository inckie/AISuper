/**
 * Times methods: how often, how long in total, and the median and the slowest 5%.
 *
 * @wk-id profiler-ts
 * @wk-tags typescript, profiling, performance, decorators
 * @wk-categories ai-harness-skill
 *
 * Runs in a browser, Node, QuickJS and workers.
 */

export interface PerfMetricSummary {
  name: string;
  count: number;
  totalMs: number;
  minMs: number;
  avgMs: number;
  p50Ms: number;
  p95Ms: number;
  maxMs: number;
  lastMs: number;
}

interface MetricBucket {
  count: number;
  totalMs: number;
  minMs: number;
  maxMs: number;
  lastMs: number;
  samples: number[];
}

function nowMs(): number {
  return typeof performance !== 'undefined' && typeof performance.now === 'function'
    ? performance.now()
    : Date.now();
}

function round3(value: number): number {
  return Math.round(value * 1000) / 1000;
}

function isThenable(value: unknown): value is PromiseLike<unknown> {
  return (
    typeof value === 'object' &&
    value !== null &&
    typeof (value as PromiseLike<unknown>).then === 'function'
  );
}

export class JsProfiler {
  enabled = true;
  private readonly maxSamples: number;
  private buckets = new Map<string, MetricBucket>();

  constructor(maxSamples = 500) {
    this.maxSamples = maxSamples;
  }

  record(name: string, durationMs: number): void {
    if (!this.enabled) return;
    const ms = durationMs < 0 ? 0 : durationMs;
    let bucket = this.buckets.get(name);
    if (!bucket) {
      bucket = {
        count: 0,
        totalMs: 0,
        minMs: ms,
        maxMs: ms,
        lastMs: ms,
        samples: []
      };
      this.buckets.set(name, bucket);
    }
    bucket.count += 1;
    bucket.totalMs += ms;
    if (ms < bucket.minMs) bucket.minMs = ms;
    if (ms > bucket.maxMs) bucket.maxMs = ms;
    bucket.lastMs = ms;
    if (bucket.samples.length >= this.maxSamples) {
      bucket.samples.shift();
    }
    bucket.samples.push(ms);
  }

  reset(): void {
    this.buckets.clear();
  }

  getReport(): PerfMetricSummary[] {
    const rows: PerfMetricSummary[] = [];
    for (const [name, b] of this.buckets.entries()) {
      const sorted = [...b.samples].sort((a, bVal) => a - bVal);
      const p50 = sorted.length > 0 ? sorted[Math.floor((sorted.length - 1) * 0.5)]! : 0;
      const p95 = sorted.length > 0 ? sorted[Math.floor((sorted.length - 1) * 0.95)]! : 0;
      rows.push({
        name,
        count: b.count,
        totalMs: round3(b.totalMs),
        minMs: round3(b.minMs),
        avgMs: round3(b.count > 0 ? b.totalMs / b.count : 0),
        p50Ms: round3(p50),
        p95Ms: round3(p95),
        maxMs: round3(b.maxMs),
        lastMs: round3(b.lastMs)
      });
    }
    rows.sort((a, b) => b.totalMs - a.totalMs);
    return rows;
  }
}

export const defaultProfiler = new JsProfiler();

export function profile(label?: string, profiler: JsProfiler = defaultProfiler) {
  return function <This, Args extends unknown[], Return>(
    target: (this: This, ...args: Args) => Return,
    context: ClassMethodDecoratorContext<This, (this: This, ...args: Args) => Return>
  ) {
    const metricName = label ?? String(context.name);
    return function (this: This, ...args: Args): Return {
      if (!profiler.enabled) {
        return target.apply(this, args);
      }
      const t0 = nowMs();
      let result: Return;
      try {
        result = target.apply(this, args);
      } catch (err) {
        profiler.record(metricName, nowMs() - t0);
        throw err;
      }
      if (isThenable(result)) {
        return result.then(
          (value) => {
            profiler.record(metricName, nowMs() - t0);
            return value;
          },
          (err) => {
            profiler.record(metricName, nowMs() - t0);
            throw err;
          }
        ) as unknown as Return;
      }
      profiler.record(metricName, nowMs() - t0);
      return result;
    };
  };
}
