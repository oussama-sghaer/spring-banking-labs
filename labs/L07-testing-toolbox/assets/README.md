# L07 assets

`payment-requests.csv`: 798 outgoing payment requests derived from the LedgerFlow synthetic dataset
(`data/sample/transactions.csv`, seed 42: every `SEPA_OUT` row, plus planted cases). Fake people and
accounts. Nothing here is real data.

Scheme mapping: `SCT_INST` channel → `INSTANT`, a Tunisian (`TN…`) counterparty IBAN → `SWIFT`
(Tunisia is outside SEPA), everything else → `SEPA`.

| Rows | What | Expected |
|---|---|---|
| 459 | SEPA payments | `ACCEPTED`, fee 0 |
| 183 | SEPA Instant payments at or below 15,000.00 EUR | `ACCEPTED`, fee 50 |
| 20 | planted SEPA Instant payments above 15,000.00 EUR | `REJECTED`, `INSTANT_LIMIT`, fee 0 |
| 131 | SWIFT payments (10 planted large ones reach the per-mille and maximum fee) | `ACCEPTED`, fee 500 to 2,500 |
| 5 | planted SEPA payments that cross the 50,000.00 EUR daily limit (5 accounts × 4 large payments) | `REJECTED`, `DAILY_LIMIT` |

Columns: `line,debtorAccount,creditorAccount,amountMinor,currency,scheme,expectedStatus,expectedFeeMinor,expectedReason`.
Post each row as the JSON body of `POST /api/v1/payments` (drop `line` and the three `expected…`
columns).

**The expected columns assume one replay, in file order, on an empty `payment` table, within one
UTC day** (the daily limit counts everything you sent "today"). Expected totals: 773 accepted,
25 rejected, total fees 83,162 minor units (831.62 EUR).
