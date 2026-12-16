# L03 assets

`payment-events.jsonl`: 10,005 lines, one `payments.requested` value per line, generated from the
LedgerFlow synthetic dataset (fake people and accounts, seed 42). Nothing here is real data.

| Lines | What | Expected result |
|---|---|---|
| 9,775 | valid payments, unique `paymentId` | `payments.booked` |
| 200 | exact re-sends of a valid payment (same `paymentId`) | nothing new (idempotency) |
| 25 | `PAY-INVALID-…`, amount 0 or negative | `payments.rejected` |
| 5 | broken lines (bad JSON, wrong types, binary), near lines 1,000, 2,000 … 5,000 | `payments.requested.DLT` |

Key each record with its `debitAccount` when you produce it. Broken lines have no account: use any
key, for example `unknown`.
