import { IdempotencyKeys } from './idempotency';

// Lab A02, provided.
describe('A02 IdempotencyKeys', () => {
  it('reuses the key for the same request and changes it for a different one', () => {
    const keys = new IdempotencyKeys();
    const first = keys.keyFor({ amountMinor: 1234, creditorIban: 'GB82WEST12345698765432' });
    expect(first).toMatch(/^[0-9a-f-]{36}$/);
    expect(keys.keyFor({ amountMinor: 1234, creditorIban: 'GB82WEST12345698765432' })).toBe(first);
    const second = keys.keyFor({ amountMinor: 1235, creditorIban: 'GB82WEST12345698765432' });
    expect(second).not.toBe(first);
    keys.reset();
    expect(keys.keyFor({ amountMinor: 1235, creditorIban: 'GB82WEST12345698765432' })).not.toBe(second);
  });
});
