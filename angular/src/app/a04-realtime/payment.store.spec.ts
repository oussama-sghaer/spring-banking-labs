import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { Payment, PaymentEvent, PaymentStatus } from '../core/models';
import { PaymentStore } from './payment.store';

// Lab A04, provided.
const event = (seq: number, status: PaymentStatus): PaymentEvent => ({ seq, status, at: `2026-12-17T10:00:0${seq}Z` });
const payment = (events: PaymentEvent[]): Payment => ({
  id: 'PAY-0000ABCD', createdAt: '2026-12-17T10:00:00Z', status: events.at(-1)!.status, events,
  debitAccountId: 'ACC-000001', creditorIban: 'GB82WEST12345698765432', creditorName: 'Amelia Clarke',
  amountMinor: 1234, currency: 'EUR', reference: 'Invoice',
});

describe('A04 PaymentStore', () => {
  let store: InstanceType<typeof PaymentStore>;
  let backend: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [PaymentStore, provideHttpClient(), provideHttpClientTesting()] });
    store = TestBed.inject(PaymentStore);
    backend = TestBed.inject(HttpTestingController);
  });

  it('applies events once and in order', () => {
    store.load(payment([event(1, 'PENDING')]));
    store.apply(event(1, 'PENDING'));
    store.apply(event(3, 'COMPLETED'));
    store.apply(event(2, 'BOOKED'));
    store.apply(event(3, 'COMPLETED'));
    expect(store.events().map((e) => e.seq)).toEqual([1, 2, 3]);
    expect(store.status()).toBe('COMPLETED');
    expect(store.lastSeq()).toBe(3);
    expect(store.terminal()).toBe(true);
  });

  it('cancels optimistically and keeps it when the bank agrees', async () => {
    store.load(payment([event(1, 'PENDING')]));
    expect(store.terminal()).toBe(false);
    const done = store.cancel();
    expect(store.status()).toBe('CANCELLED');
    const request = backend.expectOne('http://localhost:3000/api/v1/payments/PAY-0000ABCD/cancel');
    expect(request.request.method).toBe('POST');
    request.flush(payment([event(1, 'PENDING'), event(2, 'CANCELLED')]));
    await done;
    expect(store.status()).toBe('CANCELLED');
    expect(store.events().map((e) => e.status)).toEqual(['PENDING', 'CANCELLED']);
    expect(store.cancelError()).toBeNull();
  });

  it('rolls back when the bank refuses', async () => {
    store.load(payment([event(1, 'PENDING')]));
    const done = store.cancel();
    expect(store.status()).toBe('CANCELLED');
    store.apply(event(2, 'BOOKED'));
    backend.expectOne('http://localhost:3000/api/v1/payments/PAY-0000ABCD/cancel').flush(
      { title: 'Conflict', status: 409, detail: 'The payment is already BOOKED and can no longer be cancelled' },
      { status: 409, statusText: 'Conflict' });
    await done;
    expect(store.status()).toBe('BOOKED');
    expect(store.cancelError()).toContain('already BOOKED');
  });
});
