// Lab A04: the state of one tracked payment, as an NgRx SignalStore. Yours to implement; specs in payment.store.spec.ts.
import { computed } from '@angular/core';
import { patchState, signalStore, withComputed, withMethods, withState } from '@ngrx/signals';
import { Payment, PaymentEvent, PaymentStatus } from '../core/models';

export type Connection = 'connecting' | 'live' | 'reconnecting' | 'closed';

interface PaymentState {
  payment: Payment | null;
  events: PaymentEvent[];
  connection: Connection;
  cancelling: boolean;           // an optimistic cancel is in flight
  cancelError: string | null;
}

const initial: PaymentState = { payment: null, events: [], connection: 'closed', cancelling: false, cancelError: null };

/**
 * Provide it on the page component (`providers: [PaymentStore]`) so that each page has its own.
 *  - status: CANCELLED while an optimistic cancel is in flight, otherwise the status of the last event.
 *  - lastSeq: the highest event seq seen (0 when none), for Last-Event-ID.
 *  - terminal: COMPLETED, REJECTED or CANCELLED (the stream can be closed).
 *  - load(payment): takes the payment and its events.
 *  - apply(event): adds an event once, in seq order (duplicates and older events are ignored).
 *  - cancel(): optimistic: status() is CANCELLED at once; POST /api/v1/payments/{id}/cancel; on success apply the
 *    returned events; on failure go back to the real status and set cancelError to the problem's detail.
 */
export const PaymentStore = signalStore(
  withState(initial),
  withComputed(({ events }) => ({
    status: computed<PaymentStatus | null>(() => { throw new Error(`TODO(A04): status (${events().length})`); }),
    lastSeq: computed(() => { throw new Error('TODO(A04): lastSeq'); }),
    terminal: computed(() => { throw new Error('TODO(A04): terminal'); }),
  })),
  withMethods((store) => ({
    load(payment: Payment): void {
      throw new Error(`TODO(A04): load(${payment.id})`);
    },
    apply(event: PaymentEvent): void {
      throw new Error(`TODO(A04): apply(${event.seq})`);
    },
    setConnection(connection: Connection): void {
      patchState(store, { connection });
    },
    async cancel(): Promise<void> {
      throw new Error('TODO(A04): cancel');
    },
  })),
);
