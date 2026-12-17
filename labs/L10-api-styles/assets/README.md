# L10 assets

Synthetic, derived from the LedgerFlow sample dataset (`data/sample/accounts.csv` and
`transactions.csv`, generator seed 42) by `make_assets.py` (Python 3, standard library only). Fake
people and accounts. Nothing here is real data. UTF-8, LF line endings, comma-separated, no quoted
fields (no value contains a comma).

| File | Rows | What |
|---|---|---|
| `accounts.csv` | 10 | `account_id,customer_id,iban,currency,account_type,name` for ACC-000001 … ACC-000010 (8 customers; CUS-00001 and CUS-00004 have a current and a savings account) |
| `transactions.csv` | 192 | `transaction_id,account_id,booked_at,value_date,type,amount_minor,currency,counterparty_name,description`, one line per account touched, **signed from that account's point of view** (money in > 0), sorted by account, then `booked_at`, then id |
| `expected.csv` | 10 | The known answers: `account_id,customer_id,transaction_count,balance_minor,first_transaction_id,last_transaction_id` |
| `make_assets.py` | | The script that wrote the three files |

Balance = sum of `amount_minor` of the account's lines (every account starts at 0 before its opening
deposit). Examples the checks use:

| Account | Customer | Transactions | Balance (minor) | Used by |
|---|---|---|---|---|
| ACC-000001 | CUS-00001 | 27 | 881953 | WebFlux summary, GraphQL first page |
| ACC-000003 | CUS-00002 | 17 | 1000437 | WebFlux NDJSON stream, SOAP GetBalance |
| ACC-000004 | CUS-00003 | 22 | 832409 | JAX-RS on Open Liberty |
| ACC-000005 / ACC-000006 | CUS-00004 | 25 / 2 | 1136822 / 29897 | GraphQL pagination, `accountsByCustomer` |

`ACC-999999` does not exist: every API must say so in its own way (404, `null`, SOAP fault).

Regenerate (same bytes):

```bash
python labs/L10-api-styles/assets/make_assets.py --data ../ledgerflow/data/sample --out labs/L10-api-styles/assets
```
