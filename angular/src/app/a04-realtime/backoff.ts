// Lab A04: reconnect delays. Yours to implement; specs in backoff.spec.ts.

export interface BackoffOptions {
  baseMs?: number;          // default 500
  maxMs?: number;           // default 10 000
  random?: () => number;    // default Math.random, injectable for tests
}

/**
 * Delay before reconnect attempt `attempt` (0 = first retry): exponential (base * 2^attempt) capped at maxMs, with
 * "equal jitter" (half fixed, half random) so that thousands of clients dropped at once do not come back together.
 */
export function backoffDelay(attempt: number, options: BackoffOptions = {}): number {
  throw new Error(`TODO(A04): backoffDelay(${attempt}, ${JSON.stringify(options)})`);
}
