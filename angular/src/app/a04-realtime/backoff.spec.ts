import { backoffDelay } from './backoff';

// Lab A04, provided.
describe('A04 backoffDelay', () => {
  it('doubles from the base and stops at the cap (random = 1: the upper bound)', () => {
    const delays = [0, 1, 2, 3, 4, 5, 6, 10].map((attempt) => backoffDelay(attempt, { random: () => 1 }));
    expect(delays).toEqual([500, 1000, 2000, 4000, 8000, 10_000, 10_000, 10_000]);
  });

  it('keeps at least half of the delay (random = 0: the lower bound)', () => {
    expect([0, 1, 5].map((attempt) => backoffDelay(attempt, { random: () => 0 }))).toEqual([250, 500, 5000]);
    expect(backoffDelay(2, { baseMs: 100, maxMs: 300, random: () => 0.5 })).toBe(225);
  });

  it('spreads clients out', () => {
    const delays = new Set(Array.from({ length: 50 }, () => backoffDelay(3)));
    expect(delays.size).toBeGreaterThan(40);
    for (const d of delays) expect(d).toBeGreaterThanOrEqual(2000);
    for (const d of delays) expect(d).toBeLessThanOrEqual(4000);
  });
});
