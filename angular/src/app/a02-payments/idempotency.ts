// Lab A02: one Idempotency-Key per payment attempt. Yours to implement; specs in idempotency.spec.ts.

/**
 * keyFor(body) returns the same key for the same request body (a retry after a timeout or a 503 must reuse it, so
 * the bank books the payment once) and a new key when the body changes; reset() after a success.
 */
export class IdempotencyKeys {
  keyFor(body: object): string {
    throw new Error(`TODO(A02): IdempotencyKeys.keyFor(${JSON.stringify(body)})`);
  }

  reset(): void {
    throw new Error('TODO(A02): IdempotencyKeys.reset');
  }
}
