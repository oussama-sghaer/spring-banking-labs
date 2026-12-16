# L04 assets

`transfers.csv`: 1,000 transfers between EUR accounts of the LedgerFlow synthetic dataset (fake
people and accounts, seed 42). Nothing here is real data.

| Rows | What | Simulator reply | Expected final state |
|---|---|---|---|
| 900 | normal amounts between existing accounts | DEBIT OK, CREDIT OK | `COMPLETED` |
| 50 | amount 990,000.00 EUR | DEBIT FAILED (above 50,000.00) | `REJECTED` |
| 50 | credit account `ACC-CLOSED-…` | DEBIT OK, CREDIT FAILED, REFUND OK | `COMPENSATED` |

Columns: `line,fromAccount,toAccount,amountMinor,currency,expectedState`. Post each row as the JSON
body of `POST /api/v1/transfers` (drop `line` and `expectedState`).
