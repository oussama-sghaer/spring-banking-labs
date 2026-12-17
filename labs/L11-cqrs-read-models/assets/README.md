# L11 assets

Synthetic, derived from the LedgerFlow sample dataset (`data/sample/accounts.csv` and
`transactions.csv`, generator seed 42) by `make_assets.py` (Python 3, standard library only,
`random.Random(42)`). Fake people and accounts. Nothing here is real data. UTF-8, LF line endings.

| File | Rows | What |
|---|---|---|
| `events.jsonl` | 393 | The event stream as a consumer receives it: 384 unique events (20 `AccountOpened`, 352 `PaymentBooked`, 12 `PaymentReversed`) in `sequence` order, plus **9 duplicates** delivered again right after the original (same `eventId`, same content: at-least-once delivery) |
| `replay-batch.jsonl` | 50 | 50 events already in `events.jsonl`, redelivered later (a consumer restarted from an old offset) |
| `new-events.jsonl` | 2 | `EVT-000385` books 150.00 EUR "Wedding gift" from "Zoé Lambert" to ACC-000042; `EVT-000386` reverses `PAY-0000701` (a 23.51 EUR restaurant payment of ACC-000051) |
| `transactions-index.json` | | The Elasticsearch index settings and mapping for `transactions` (provided: `dynamic: strict`, standard analyzer) |
| `expected-accounts.csv` | 20 | `account_id,customer_id,iban,balance_minor,transaction_count,reversed_count` after a full rebuild |
| `expected-search.csv` | 6 | `case_id,q,account_id,total,line_ids` (line ids `;`-separated, any order) |
| `expected-monthly.csv` | 6 | `account_id,month,in_minor,out_minor,count` for ACC-000048 and ACC-000051 after a full rebuild (reversed lines excluded, month of `bookedAt` in UTC): the answer of the aggregation pipeline |
| `fixture-stats.txt` | | Counts of the fixture |
| `make_assets.py` | | The script that wrote all of the above (except `new-events.jsonl`, written by hand) |

Event shapes (`data` follows LedgerFlow's `asyncapi/payments.yaml` for `PaymentBooked` and
`PaymentReversed`, plus `description` and `counterpartyName` for search):

```json
{"eventId":"EVT-000001","sequence":1,"type":"AccountOpened","occurredAt":"2016-02-11T00:00:00Z",
 "data":{"accountId":"ACC-000056","customerId":"CUS-00042","iban":"FR51…","currency":"EUR","name":"…"}}
{"eventId":"EVT-000064","sequence":64,"type":"PaymentBooked","occurredAt":"2026-01-06T12:49:24Z",
 "data":{"paymentId":"PAY-0000701","entryId":"7e570ddf-…","debitAccount":"ACC-000051","creditAccount":"INT-CARDS",
         "amountMinor":2351,"currency":"EUR","bookedAt":"2026-01-06T12:49:24Z","description":"Restaurants purchase","counterpartyName":"Germain SARL"}}
{"eventId":"EVT-0000xx","sequence":…,"type":"PaymentReversed","occurredAt":"…","data":{"paymentId":"PAY-…","reversalEntryId":"…","reason":"clearing rejected"}}
```

Rules behind the expected files:

- Only the 20 accounts opened in the stream (ACC-000041 … ACC-000060) get views; the other side of
  a payment (`INT-*`, other customers) is ignored.
- A payment between two of the 20 accounts gives two statement lines (one per account): 352
  payments → **362 lines**. Line id = `<paymentId>:<accountId>`; amount signed for that account.
- A reversed payment keeps its line(s) with `reversed = true` (**12 lines**); they no longer count
  in `balance_minor` and `transaction_count` and are excluded from search results, but stay in the
  index (362 documents).
- Search: every word of `q` must appear in `description` or `counterpartyName` (standard analyzer:
  lower case, split on non-word characters, so `02/2026` = `02` + `2026`), optional `accountId`
  filter, reversed lines excluded. The case `rent-one-account` returns 2, not 3: one of ACC-000048's
  three rent payments is reversed.

Regenerate (same bytes):

```bash
python labs/L11-cqrs-read-models/assets/make_assets.py --data ../ledgerflow/data/sample --out labs/L11-cqrs-read-models/assets
```
