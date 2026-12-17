# A04 — Real time and state in a banking UI: course

> Read this before EXERCISE.md. Time: about 5 hours. Workspace `angular/`. Same week as L05 and LedgerFlow M04/M05
> (payment saga, notifications), whose status page applies this lab.

## 1. Why it exists

A payment is not done when the API answers 201: it is PENDING, then BOOKED, then COMPLETED or REJECTED, seconds
or hours later. Customers want to see that happen without pressing F5, and they want to cancel while it is
still possible. That brings the hard parts of front-end engineering together: a long-lived connection that
drops, authentication for a stream the browser opens itself, events that arrive twice or late, an optimistic
UI that must be honest when the server says no, and connections that must not leak when the user leaves.

## 2. Vocabulary

| Term | Meaning |
|---|---|
| SSE | Server-Sent Events: one HTTP response that stays open; the server writes `id:`, `event:`, `data:` lines (`EventSource` in the browser) |
| WebSocket | A two-way socket (LedgerFlow M05 uses STOMP over WebSocket); SSE is enough when only the server talks |
| Stream ticket | A short-lived, single-use token for one stream; `EventSource` cannot send an `Authorization` header and access tokens must not go in URLs (logs, proxies, history) |
| `Last-Event-ID` | The last event id the client received; the server resumes after it |
| Exponential backoff with jitter | Waiting longer after each failure (500 ms, 1 s, 2 s…) plus randomness so clients do not reconnect in waves |
| At-least-once / idempotent client | Events may be delivered twice; the client ignores what it already has (by `seq`) |
| Optimistic update | Show the expected result at once, confirm or roll back when the server answers |
| SignalStore | NgRx's signal-based store: `withState`, `withComputed`, `withMethods`, `patchState` |

## 3. How it works

```mermaid
sequenceDiagram
    participant P as Tracker page
    participant S as PaymentStore
    participant API as Bank API
    P->>API: GET /payments/{id} (status and events so far)
    P->>S: load(payment)
    P->>API: POST /stream-tickets {paymentId}
    API-->>P: {ticket} (single use, 30 s)
    P->>API: GET /payments/{id}/events?ticket=...&lastEventId=1 (SSE)
    API-->>P: event BOOKED (seq 2)
    P->>S: apply(event)
    Note over P,API: connection drops
    P->>P: wait backoffDelay(0), backoffDelay(1)... (new ticket each time)
    P->>API: GET .../events?ticket=NEW&lastEventId=2
    API-->>P: event COMPLETED (seq 3), terminal: close the stream
```

### 3.1 Owning a connection

The component that opens a stream owns it: close it when the payment is terminal, when the user leaves
(`DestroyRef.onDestroy`) and before reconnecting. A forgotten `EventSource` keeps a server connection, keeps
pushing into a destroyed component, and with HTTP/1.1 eats one of the six connections the browser allows per host.

### 3.2 Reconnecting well

`EventSource` reconnects on its own with the same URL, which fails with a single-use ticket. So on error:
close it, wait `backoffDelay(attempt)`, ask for a new ticket, reconnect with `lastEventId`, and reset the attempt
counter once a connection is open. Show the user the connection state (`live`, `reconnecting`).

### 3.3 State in one place

A SignalStore provided on the page holds the payment, its events and the connection. Derived values (current
status, last seq, terminal or not) are `computed`, so they can never disagree with the events. Applying an
event is idempotent: merge by `seq`, keep order.

### 3.4 Optimistic, but honest

Cancelling sets a `cancelling` flag: the status shows CANCELLED at once. If the bank agrees, its events
confirm it. If it answers 409 (the payment was already booked), clear the flag: the status falls back to
the real one, which may have moved on meanwhile, and the user reads why.

## 4. Annotated examples

### 4.1 A store with derived state

```ts
export const PaymentStore = signalStore(
  withState(initial),
  withComputed(({ events, cancelling }) => ({
    status: computed(() => (cancelling() ? 'CANCELLED' : events().at(-1)?.status ?? null)),
  })),
  withMethods((store) => ({
    apply(event: PaymentEvent) { patchState(store, { events: mergeBySeq(store.events(), [event]) }); },
  })),
);
```

### 4.2 One connection attempt

```ts
const { ticket } = await firstValueFrom(this.http.post<{ ticket: string }>(`${api}/api/v1/stream-tickets`, { paymentId }));
const source = new EventSource(`${api}/api/v1/payments/${paymentId}/events?ticket=${ticket}&lastEventId=${store.lastSeq()}`);
source.onopen = () => { attempt = 0; store.setConnection('live'); };
source.addEventListener('status', (m) => store.apply(JSON.parse(m.data)));
source.onerror = () => { source.close(); scheduleReconnect(); };      // never let it retry with a used ticket
```

## 5. Common mistakes

| Mistake | Consequence | Fix |
|---|---|---|
| Access token in the stream URL | Token in server logs, proxies, browser history | Single-use stream ticket |
| Letting `EventSource` retry by itself | Endless 401s with a used ticket | Close on error, new ticket |
| Reconnect at once, in a loop | Thousands of clients hammer a recovering server | Backoff with jitter |
| Reconnect without `Last-Event-ID` | Missed events, or everything replayed | Send the last seq |
| Pushing events into an array | Duplicates after a reconnect | Merge by `seq` |
| Optimistic update without rollback | The UI lies when the server refuses | Flag + rollback + message |
| No cleanup on destroy | Leaked connections, updates to dead components | `DestroyRef.onDestroy` |
| Polling every second | Load and latency | SSE / WebSocket, or polling with backoff |

## 6. Interview questions

1. **SSE, WebSocket or polling?** SSE for server-to-client updates over plain HTTP; WebSocket for two-way traffic; polling when neither is possible, with backoff.
2. **How do you authenticate a stream?** A short-lived single-use ticket from an authenticated call; never the access token in a URL.
3. **What happens when the connection drops?** Backoff with jitter, new ticket, resume with `Last-Event-ID`, idempotent apply.
4. **How do you do optimistic UI for money?** Show the intent clearly, keep the real state apart, roll back with an explanation; never optimistic for creating a payment, only for reversible intents.
5. **Why a SignalStore instead of a service with signals?** Structure (state, computed, methods), `patchState` immutability, plug-ins (entities, devtools); a plain service is fine for small cases.

## 7. Further reading

1. HTML Standard, Server-sent events: https://html.spec.whatwg.org/multipage/server-sent-events.html
2. NgRx, SignalStore guide: https://ngrx.io/guide/signals/signal-store
3. AWS Architecture Blog, Exponential backoff and jitter: https://aws.amazon.com/blogs/architecture/exponential-backoff-and-jitter/
4. MDN, Using server-sent events: https://developer.mozilla.org/docs/Web/API/Server-sent_events/Using_server-sent_events
5. Angular guide, `DestroyRef` and cleanup: https://angular.dev/guide/components/lifecycle
