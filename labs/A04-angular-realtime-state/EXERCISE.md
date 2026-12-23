# A04 — Real time and state in a banking UI: exercise

## Goal

A payment tracker at `/a04/payments/:id` that shows the status live over SSE with single-use stream tickets,
survives dropped connections (backoff, new ticket, `Last-Event-ID`, no duplicates), lets the customer cancel
optimistically with an honest rollback, and never leaves a connection open.

## Before you start

- Work on a branch, with a pull request at the end: [way of working](../../docs/WAY-OF-WORKING.md).

```bash
cd angular
npm run check:a04           # 6 unit specs + 5 browser checks; all fail on the provided code
```

To try it by hand, create a payment in the A02 form (or with the request in `e2e/a04/a04.spec.ts`), then open
`/a04/payments/<id>`. Mock hooks the checks use: `statusDelayMs`, `cancelDelayMs`, `dropStreamAfterEvents` and
`failNextTickets` in `POST http://localhost:3000/__mock/config`; `GET /__mock/state` counts open streams.

## The contract

| Where | Expected |
|---|---|
| `backoff.ts` | `backoffDelay` as in `backoff.spec.ts` (equal jitter, base 500 ms, cap 10 s) |
| `payment.store.ts` | `PaymentStore` as documented in the file and `payment.store.spec.ts` |
| API | `GET /api/v1/payments/{id}`; `POST /api/v1/stream-tickets {paymentId}` → `{ticket, expiresIn}`; `GET /api/v1/payments/{id}/events?ticket=&lastEventId=` (SSE, events named `status`, `id` = `seq`, data `{paymentId, seq, status, at}`); `POST /api/v1/payments/{id}/cancel` → the payment, or 409 problem |
| `/a04/payments/:id` | `status` (the store's status), `connection` (`connecting`, `live`, `reconnecting`, `closed`), one `event` per event in order (text contains the status), `cancel` button only while the status is PENDING, `cancel-error` with the problem's detail |
| stream | one new ticket per connection, no access token in the URL; closed when the payment is terminal (`connection` = `closed`) and when the user leaves the page |
| reconnect | on error: close, wait `backoffDelay(attempt)` (growing while tickets or streams fail), new ticket, resume with `lastEventId` = the store's `lastSeq` |
| cancel | `status` shows CANCELLED within 500 ms of the click; kept when the bank agrees; on 409 back to the real status with `cancel-error` |

## Steps

1. `backoff.ts` and `payment.store.ts` until `npx ng test --watch=false --include=src/app/a04-realtime` passes.
2. The page: provide the store on the component, load the payment, render the contract.
3. One connection attempt: ticket, `EventSource`, `open` → `live`, `status` events → `store.apply`.
4. Errors and ends: close and reconnect with backoff; close when terminal; close in `DestroyRef.onDestroy`.
5. Cancel: the button calls `store.cancel()`; show `cancel-error`.
6. Run `npm run check:a04` until everything passes. Then watch it in DevTools → Network → the `events` request
   → EventStream tab, and switch the network to Offline for a few seconds.

## Done when

- [ ] `npm run check:a04` prints `unit specs PASS, browser checks PASS`.
- [ ] README: the sequence diagram of your reconnect, why a ticket, and what the user sees during a rollback.
- [ ] Merged into `main` through your own pull request.

## Measure and record (README.md)

| Metric | How |
|---|---|
| Delays between reconnect attempts with `failNextTickets: 4` | the `at` of `POST /api/v1/stream-tickets` in `GET /__mock/requests?path=/api/v1/stream-tickets` |
| Open streams after visiting 5 payments and leaving | `GET http://localhost:3000/__mock/state` |
| Time from click to CANCELLED on screen, and to the bank's answer | DevTools Performance or `performance.now()` logs |

## Stretch goals

- Track all of the customer's pending payments on one page with `withEntities` and one stream per payment, or
  design a single multiplexed stream (and add it to the mock API).
- Pause the stream when the tab is hidden (`document.visibilitychange`) and resume with `Last-Event-ID`.
- Rewrite the connection with RxJS (`defer`, `retry({ delay })`) and compare with the imperative version.

## How to verify

Expected first output on the provided code: the 6 unit specs fail with `TODO(A04)`, and the 5 browser checks fail
waiting for `status`.
